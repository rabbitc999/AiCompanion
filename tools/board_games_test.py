#!/usr/bin/env python3
"""桌面 Lua 解释器里跑棋类插件（五子棋 / 象棋 / 围棋）的完整对弈流程。

不需要模拟器：用 App 注入的同一份 json / util，给 host_* 提供桩函数，
验证 idle 静默 → new → move → SVG 输出 → 胜负判定 → stop 回 idle → 会话隔离。
和猜拳不同，这里用户走子文本对 AI 可见；用途：改棋类规则 / 状态机后先跑这个。
"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGINS = ROOT / "plugins"
JSON_LIB_LUA = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
UTIL_LUA = ROOT / "app/src/main/assets/lua/plugin_util.lua"
LUA_EXE = ROOT / "android-lua/target/release/lua54.exe"

# 给插件提供的 host_* 桩 + 驱动：按脚本里传进来的动作序列调用 handle_tool，
# 每一步打印关键字段，断言由 Python 侧做。
HARNESS = r"""
local plugin_dir, json_lib, util_lib = ...
dofile(json_lib)
if util_lib then dofile(util_lib) end

local kv = {}
local chat = {}
local settings = {}
local __session = '1'
function __set_session(id) __session = tostring(id) end
function host_setting(k) return settings[k] or '' end
function host_chat_get(k) return chat[__session .. '|' .. k] or '' end
function host_chat_set(k, v) chat[__session .. '|' .. k] = v end
function host_kv_get(k) return kv[k] or '' end
function host_kv_set(k, v) kv[k] = v end
function host_millis() return '1765000000000' end
function host_now() return '2026-12-18T00:00:00Z' end
function host_log(...) end
function host_debug(...) end
function host_info(...) end
function host_warn(...) end
function host_error(...) end
function host_read_asset(rel)
  local f = io.open(plugin_dir .. '/' .. rel, 'r')
  if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
local __modules = {}
function require(name)
  if __modules[name] ~= nil then return __modules[name] end
  local rel = name:gsub('%.', '/')
  local source = host_read_asset(rel .. '.lua') or host_read_asset(rel .. '/init.lua')
  if not source then error('module not found: ' .. name) end
  local chunk = assert(load(source, '@' .. rel))
  local module = chunk(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end

dofile(plugin_dir .. '/main.lua')

-- 从环境变量读动作序列（JSON 数组：每项 {name, args}），逐条执行并打印结果
local seq_file = os.getenv('BOARD_TEST_SEQ')
local f = assert(io.open(seq_file, 'r'))
local seq_text = f:read('*a'); f:close()
local seq = json.decode(seq_text)
for _, step in ipairs(seq) do
  if step.session then __set_session(step.session) end
  if step.settings then
    for k, v in pairs(step.settings) do settings[k] = tostring(v) end
  end
  local summary
  if step.hook == 'on_outbound' then
    -- 宿主语义：插件返回空串表示不接管，继续把原文发给 AI（棋类状态对 AI 可见）。
    local rewritten = on_outbound(json.encode({ text = step.text or '', conversation_id = 12 })) or ''
    summary = {
      hook = 'on_outbound',
      out = (rewritten == '') and (step.text or '') or rewritten,
    }
  elseif step.hook == 'on_prompt' then
    summary = {
      hook = 'on_prompt',
      out = on_prompt(json.encode({ text = step.text or '', conversation_id = 12 })) or '',
    }
  else
    local raw = handle_tool(step.name, json.encode(step.args or {}))
    local res = json.decode(raw)
    summary = {
      hook = 'handle_tool',
      ok = res.ok,
      stopped = res.stopped or false,
      error = res.error or '',
      winner = res.winner or '',
      status = res.status or '',
      passes = res.passes or 0,
      has_result = type(res.result) == 'table',
      result_text = (function()
        if type(res.result) ~= 'table' then return '' end
        local r = res.result
        return '黑' .. tostring(r.black) .. '/白' .. tostring(r.white) .. '/winner' .. tostring(r.winner)
      end)(),
      has_svg = type(res.direct_reply) == 'table' and type(res.direct_reply.svg) == 'string' and #res.direct_reply.svg > 100,
      text = type(res.direct_reply) == 'table' and res.direct_reply.text or '',
      review = res.review or '',
      has_panel = type(res.panel) == 'table' and type(res.panel.buttons) == 'table',
      buttons = (function()
        local ids = {}
        if type(res.panel) == 'table' and type(res.panel.buttons) == 'table' then
          for _, b in ipairs(res.panel.buttons) do ids[#ids + 1] = b.id or '' end
        end
        return table.concat(ids, ',')
      end)(),
      record = (type(res.panel) == 'table' and res.panel.record) or false,
    }
  end
  print('STEP', json.encode(summary))
end
"""


def run(plugin_id: str, steps: list[dict], tmp: Path) -> list[dict]:
    """用桌面 Lua 解释器执行指定插件的测试步骤序列，返回每步 STEP 结果列表。"""
    json_lib = tmp / "json_lib.lua"
    if not json_lib.exists():
        json_lib.write_text(JSON_LIB_LUA.read_text(encoding="utf-8"), encoding="utf-8")
    harness = tmp / f"harness_{plugin_id}.lua"
    harness.write_text(HARNESS, encoding="utf-8")
    seq_file = tmp / f"seq_{plugin_id}.json"
    seq_file.write_text(json.dumps(steps, ensure_ascii=False), encoding="utf-8")
    import os
    env = dict(os.environ)
    env["BOARD_TEST_SEQ"] = str(seq_file)
    result = subprocess.run(
        [str(LUA_EXE), str(harness), str(PLUGINS / plugin_id), str(json_lib), str(UTIL_LUA)],
        capture_output=True, text=True, encoding="utf-8", errors="replace", env=env,
    )
    if result.returncode != 0:
        raise RuntimeError(f"{plugin_id} 脚本失败：\n{result.stdout}\n{result.stderr}")
    out = []
    for line in result.stdout.splitlines():
        if line.startswith("STEP") and "\t" in line:
            # Lua print 用 tab 分隔：STEP\t{json}
            out.append(json.loads(line.split("\t", 1)[1]))
    return out


def check(cond: bool, msg: str, failures: list[str]) -> None:
    """条件不满足时把失败信息追加到 failures 列表。"""
    if not cond:
        failures.append(msg)


def main() -> int:
    """运行五子棋/象棋/围棋等棋类插件回归测试，全部通过返回 0，否则返回 1 或 2。"""
    if not LUA_EXE.is_file():
        print(f"缺少 Lua 解释器：{LUA_EXE}", file=sys.stderr)
        return 2
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as td:
        tmp = Path(td)

        # ---- 五子棋：idle 静默 → 新局 → 落子 → SVG → stop 回 idle → 会话隔离 ----
        g_idle = run("gomoku", [
            {"hook": "on_outbound", "text": "我今天被棋子绊倒了"},
            {"hook": "on_prompt", "text": "我想和你下一局五子棋"},
            {"hook": "on_prompt"},
            {"hook": "on_prompt", "text": "我不想下五子棋了"},
            {"name": "gomoku", "args": {"action": "status"}},
        ], tmp)
        check(len(g_idle) == 5, f"五子棋 idle 步数应为 5，实际 {len(g_idle)}", failures)
        if len(g_idle) == 5:
            check(g_idle[0]["out"] == "我今天被棋子绊倒了",
                  f"五子棋 idle 应原文照发：{g_idle[0]['out']}", failures)
            hint = json.loads(g_idle[1]["out"])
            check(hint.get("inject_skill") is True and "action=new" in hint.get("fragment", ""),
                  f"五子棋明确想玩时应提示开局：{hint}", failures)
            for idx in (2, 3):
                check(json.loads(g_idle[idx]["out"]).get("fragment") == "",
                      f"五子棋非开局意图时 idle 应静默：{g_idle[idx]}", failures)
            check(not g_idle[4]["ok"], "五子棋未开局查棋面应失败", failures)

        g = run("gomoku", [
            {"name": "gomoku", "args": {"action": "new", "side": "black", "difficulty": "hard"}},
            {"name": "gomoku", "args": {"action": "move", "row": 8, "col": "H"}},
            {"name": "gomoku", "args": {"action": "status"}},
            {"name": "gomoku", "args": {"action": "undo"}},
            {"name": "gomoku", "args": {"action": "stop"}},
            {"hook": "on_prompt"},
            {"name": "gomoku", "args": {"action": "status"}},
        ], tmp)
        check(len(g) == 7, f"五子棋步数应为 7，实际 {len(g)}", failures)
        if len(g) == 7:
            check(g[0]["ok"] and g[0]["has_svg"], "五子棋 new 应有 SVG", failures)
            check(g[1]["ok"] and g[1]["has_svg"], "五子棋 move 应有 SVG", failures)
            check(g[2]["ok"] and g[2]["has_svg"], "五子棋 status 应有 SVG", failures)
            check(g[3]["ok"], "五子棋 undo 应成功", failures)
            check(g[4]["ok"] and g[4]["stopped"], "五子棋 stop 应成功", failures)
            check(json.loads(g[5]["out"]).get("fragment") == "",
                  "五子棋 stop 后 on_prompt 应静默", failures)
            check(not g[6]["ok"], "五子棋 stop 后查棋面应失败", failures)

        g_stop_text = run("gomoku", [
            {"name": "gomoku", "args": {"action": "new"}},
            {"hook": "on_outbound", "text": "不玩了，停"},
            {"hook": "on_prompt"},
            {"hook": "on_outbound", "text": "我今天被棋子绊倒了"},
        ], tmp)
        check(len(g_stop_text) == 4, f"五子棋文本结束步数应为 4，实际 {len(g_stop_text)}", failures)
        if len(g_stop_text) == 4:
            check("结束" in g_stop_text[1]["out"],
                  f"五子棋用户说停应收尾：{g_stop_text[1]['out']}", failures)
            check(json.loads(g_stop_text[2]["out"]).get("fragment") == "",
                  "五子棋文本结束后应静默", failures)
            check(g_stop_text[3]["out"] == "我今天被棋子绊倒了",
                  f"回到 idle 后应原文照发：{g_stop_text[3]['out']}", failures)

        # 原生棋盘点击 tap：0~1 相对坐标换算格点落子（BOARD_PX=616, margin=42, cell=38）
        def g_xy(col: int, row: int):
            """把棋盘格点 (col,row) 换算成 0~1 相对坐标（棋盘 616px，边距 42，格宽 38）。"""
            return (42 + col * 38) / 616, (42 + row * 38) / 616

        gx, gy = g_xy(7, 7)
        g_tap = run("gomoku", [
            {"name": "gomoku", "args": {"action": "new"}},
            {"name": "gomoku", "args": {"action": "tap", "nx": gx, "ny": gy}},
            {"name": "gomoku", "args": {"action": "tap", "nx": gx, "ny": gy}},
        ], tmp)
        check(len(g_tap) == 3 and all(s["ok"] for s in g_tap[:2]),
              f"五子棋 tap 点击应成功落子：{g_tap[:2]}", failures)
        check(not g_tap[2]["ok"] and "已经有子" in g_tap[2]["error"],
              "五子棋 tap 重复落同一格应失败", failures)
        check(g_tap[0]["has_panel"], "五子棋 new 应带 panel.buttons 供画布页渲染", failures)
        check(g_tap[0]["record"] is False,
              f"五子棋必须声明 panel.record=false，禁止棋盘落库到对话：{g_tap[0]['record']}", failures)

        # 棋谱 review：对局结束后取完整棋谱供 AI 评价，含「棋谱」关键词（不触发开局提示）
        g_review = run("gomoku", [
            {"name": "gomoku", "args": {"action": "new"}},
            {"name": "gomoku", "args": {"action": "move", "row": 8, "col": "H"}},
            {"name": "gomoku", "args": {"action": "review"}},
        ], tmp)
        check(len(g_review) == 3 and "完整棋谱" in g_review[2]["review"]
              and "第1手" in g_review[2]["review"],
              f"五子棋 review 应返回完整棋谱：{g_review[2].get('review', '')[:80]}", failures)
        check("不要报出任何棋盘坐标" in g_review[2]["review"]
              and "别讲出来" in g_review[2]["review"],
              "五子棋 review 应自带「禁念坐标」的复盘要求", failures)
        # 胜负分明：材料用绝对角色「AI / 玩家」+ 明确的「本局结果」，不让 AI 把输赢说反
        check("角色约定" in g_review[2]["review"]
              and "AI 执" in g_review[2]["review"]
              and "玩家执" in g_review[2]["review"]
              and "本局结果" in g_review[2]["review"],
              f"五子棋 review 应分清角色与胜负：{g_review[2].get('review', '')[:120]}", failures)
        # 评价文本含「五子棋」但也被「棋谱」短路，不应误触开局提示（新会话无棋局）
        g_review_prompt = run("gomoku", [
            {"hook": "on_prompt", "text": g_review[2]["review"], "session": "review"},
        ], tmp)
        check(json.loads(g_review_prompt[0]["out"]).get("inject_skill") is False,
              "五子棋棋谱点评文本不应误触开局提示", failures)

        # 会话隔离：会话2 独立开局，不读会话1 的棋局
        g2 = run("gomoku", [
            {"name": "gomoku", "args": {"action": "new"}, "session": "2"},
        ], tmp)
        check(g2 and g2[0]["ok"], "五子棋会话2应能独立开局", failures)

        # ---- 象棋：idle 静默 → 新局 → 走子 → SVG → 悔棋 → stop 回 idle ----
        x_idle = run("xiangqi", [
            {"hook": "on_outbound", "text": "我今天被棋盘绊倒了"},
            {"hook": "on_prompt", "text": "来，我们下一盘中国象棋"},
            {"hook": "on_prompt"},
            {"hook": "on_prompt", "text": "不下了"},
            {"name": "xiangqi", "args": {"action": "status"}},
        ], tmp)
        check(len(x_idle) == 5, f"象棋 idle 步数应为 5，实际 {len(x_idle)}", failures)
        if len(x_idle) == 5:
            check(x_idle[0]["out"] == "我今天被棋盘绊倒了",
                  f"象棋 idle 应原文照发：{x_idle[0]['out']}", failures)
            hint = json.loads(x_idle[1]["out"])
            check(hint.get("inject_skill") is True and "action=new" in hint.get("fragment", ""),
                  f"象棋明确想玩时应提示开局：{hint}", failures)
            for idx in (2, 3):
                check(json.loads(x_idle[idx]["out"]).get("fragment") == "",
                      f"象棋非开局意图时 idle 应静默：{x_idle[idx]}", failures)
            check(not x_idle[4]["ok"], "象棋未开局查棋面应失败", failures)

        x = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red", "difficulty": "medium"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "h7", "to": "h4"}},
            {"name": "xiangqi", "args": {"action": "status"}},
            {"name": "xiangqi", "args": {"action": "undo"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "b7", "to": "b4"}},
            {"name": "xiangqi", "args": {"action": "stop"}},
            {"hook": "on_prompt"},
            {"name": "xiangqi", "args": {"action": "status"}},
        ], tmp)
        check(len(x) == 8, f"象棋步数应为 8，实际 {len(x)}", failures)
        if len(x) == 8:
            check(x[0]["ok"] and x[0]["has_svg"], "象棋 new 应有 SVG", failures)
            check(x[1]["ok"] and x[1]["has_svg"], f"象棋 move 应成功有 SVG：{x[1]}", failures)
            check(x[2]["ok"] and x[2]["has_svg"], "象棋 status 应有 SVG", failures)
            check(x[3]["ok"], "象棋 undo 应成功", failures)
            check(x[4]["ok"], f"象棋 undo 后再走应成功：{x[4]}", failures)
            check(x[5]["ok"] and x[5]["stopped"], "象棋 stop 应成功", failures)
            check(json.loads(x[6]["out"]).get("fragment") == "",
                  "象棋 stop 后 on_prompt 应静默", failures)
            check(not x[7]["ok"], "象棋 stop 后查棋面应失败", failures)

        # 原生棋盘点击 tap：两段式（先点己方子选中，再点目标落子）。
        # 红方在下（row6 起），中兵 col4 row6 → row5。SVG_W=460 SVG_H=506 margin/cell=46
        def x_xy(col: int, row: int):
            """把象棋格点 (col,row) 换算成 0~1 相对坐标（画布 460x506，边距/格宽 46）。"""
            return (46 + col * 46) / 460, (46 + row * 46) / 506

        sx, sy = x_xy(4, 6)
        tx, ty = x_xy(4, 5)
        enemy_x, enemy_y = x_xy(4, 3)
        x_tap = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
            {"name": "xiangqi", "args": {"action": "tap", "nx": enemy_x, "ny": enemy_y}},
            {"name": "xiangqi", "args": {"action": "tap", "nx": sx, "ny": sy}},
            {"name": "xiangqi", "args": {"action": "tap", "nx": tx, "ny": ty}},
        ], tmp)
        check(len(x_tap) == 4, f"象棋 tap 步数应为 4，实际 {len(x_tap)}", failures)
        if len(x_tap) == 4:
            check(not x_tap[1]["ok"] and "自己的棋子" in x_tap[1]["error"],
                  f"象棋 tap 不能选对方子：{x_tap[1]}", failures)
            check(x_tap[2]["ok"] and "选中" in x_tap[2]["text"],
                  f"象棋 tap 点己方子应选中：{x_tap[2]}", failures)
            check(x_tap[3]["ok"], f"象棋 tap 点目标应走子：{x_tap[3]}", failures)
            check(x_tap[0]["has_panel"], "象棋 new 应带 panel.buttons 供画布页渲染", failures)
            check(x_tap[0]["record"] is False,
                  f"象棋必须声明 panel.record=false，禁止棋盘落库到对话：{x_tap[0]['record']}", failures)

        x_review = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "h7", "to": "h4"}},
            {"name": "xiangqi", "args": {"action": "review"}},
        ], tmp)
        check(len(x_review) == 3 and "完整棋谱" in x_review[2]["review"]
              and "第1手" in x_review[2]["review"],
              f"象棋 review 应返回完整棋谱：{x_review[2].get('review', '')[:80]}", failures)
        check("不要报出任何棋盘坐标" in x_review[2]["review"]
              and "别讲出来" in x_review[2]["review"],
              "象棋 review 应自带「禁念坐标」的复盘要求", failures)
        # 胜负分明：材料用绝对角色「AI / 玩家」+ 明确的「本局结果」，不让 AI 把输赢说反
        check("角色约定" in x_review[2]["review"]
              and "AI 执" in x_review[2]["review"]
              and "玩家执" in x_review[2]["review"]
              and "本局结果" in x_review[2]["review"],
              f"象棋 review 应分清角色与胜负：{x_review[2].get('review', '')[:120]}", failures)

        x_stop_text = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new"}},
            {"hook": "on_outbound", "text": "不玩了，结束"},
            {"hook": "on_prompt"},
            {"hook": "on_outbound", "text": "我今天被棋盘绊倒了"},
        ], tmp)
        check(len(x_stop_text) == 4, f"象棋文本结束步数应为 4，实际 {len(x_stop_text)}", failures)
        if len(x_stop_text) == 4:
            check("结束" in x_stop_text[1]["out"],
                  f"象棋用户说结束应收尾：{x_stop_text[1]['out']}", failures)
            check(json.loads(x_stop_text[2]["out"]).get("fragment") == "",
                  "象棋文本结束后应静默", failures)
            check(x_stop_text[3]["out"] == "我今天被棋盘绊倒了",
                  f"回到 idle 后应原文照发：{x_stop_text[3]['out']}", failures)

        # 求和 / 认输：画布按钮声明了两个入口，对局中回传 draw / resign 结束棋局。
        x_buttons = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
        ], tmp)
        check(x_buttons and "draw" in x_buttons[0]["buttons"]
              and "resign" in x_buttons[0]["buttons"],
              f"象棋对局中应有求和 / 认输按钮：{x_buttons[0]['buttons'] if x_buttons else ''}", failures)

        x_draw = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "h7", "to": "h4"}},
            {"name": "xiangqi", "args": {"action": "draw"}},
            {"name": "xiangqi", "args": {"action": "review"}},
        ], tmp)
        check(len(x_draw) == 4, f"象棋求和步数应为 4，实际 {len(x_draw)}", failures)
        if len(x_draw) == 4:
            check(x_draw[2]["ok"] and x_draw[2]["winner"] == "draw"
                  and "和棋" in x_draw[2]["text"],
                  f"象棋求和应判和棋：{x_draw[2]}", failures)
            check(x_draw[2]["has_panel"] and "draw" not in x_draw[2]["buttons"]
                  and "resign" not in x_draw[2]["buttons"],
                  f"求和终局应撤下求和 / 认输按钮：{x_draw[2]['buttons']}", failures)
            check("玩家主动求和" in x_draw[3]["review"],
                  f"复盘材料应写明玩家求和：{x_draw[3]['review'][:120]}", failures)
            # 终局后再求和不应改变结果
            x_draw_again = run("xiangqi", [
                {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
                {"name": "xiangqi", "args": {"action": "draw"}},
                {"name": "xiangqi", "args": {"action": "resign"}},
            ], tmp)
            check(x_draw_again[2]["ok"] and x_draw_again[2]["winner"] == "draw",
                  "终局后认输不应覆盖已有和棋结果", failures)

        x_resign = run("xiangqi", [
            {"name": "xiangqi", "args": {"action": "new", "side": "red"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "h7", "to": "h4"}},
            {"name": "xiangqi", "args": {"action": "resign"}},
            {"name": "xiangqi", "args": {"action": "review"}},
            {"name": "xiangqi", "args": {"action": "undo"}},
        ], tmp)
        check(len(x_resign) == 5, f"象棋认输步数应为 5，实际 {len(x_resign)}", failures)
        if len(x_resign) == 5:
            # 玩家执红、AI 执黑：认输后 AI 执黑获胜。
            check(x_resign[2]["ok"] and x_resign[2]["winner"] == "black"
                  and "认输" in x_resign[2]["text"],
                  f"象棋认输应判 AI 执黑获胜：{x_resign[2]}", failures)
            check("玩家主动认输" in x_resign[3]["review"]
                  and "AI（你自己）" in x_resign[3]["review"],
                  f"复盘材料应写明玩家认输、AI 获胜：{x_resign[3]['review'][:120]}", failures)
            check(x_resign[4]["ok"] and "draw" in x_resign[4]["buttons"]
                  and "resign" in x_resign[4]["buttons"],
                  f"悔棋应撤销认终局、恢复求和 / 认输按钮：{x_resign[4]}", failures)

        # ---- 设置驱动：AI 引擎 / 难度 / 执棋方 / 禁手 / 复盘开关 ----
        # 五子棋：经典引擎三档难度都能 new + move（难度来自设置，不在参数里传）
        for diff in ("easy", "medium", "hard"):
            steps = [
                {"settings": {"ai_engine": "classic", "difficulty": diff}},
                {"name": "gomoku", "args": {"action": "new"}},
                {"name": "gomoku", "args": {"action": "move", "row": 8, "col": "H"}},
            ]
            out = run("gomoku", steps, tmp)[1:]
            check(len(out) == 2 and all(s["ok"] and s["has_svg"] for s in out),
                  f"五子棋经典引擎难度 {diff} 应能落子", failures)

        # 五子棋：强化学习引擎三档难度都能 new + move（权重从 data/rl-weights.json 读）
        for diff in ("easy", "medium", "hard"):
            steps = [
                {"settings": {"ai_engine": "rl", "difficulty": diff}},
                {"name": "gomoku", "args": {"action": "new"}},
                {"name": "gomoku", "args": {"action": "move", "row": 8, "col": "H"}},
            ]
            out = run("gomoku", steps, tmp)[1:]
            check(len(out) == 2 and all(s["ok"] and s["has_svg"] for s in out),
                  f"五子棋强化学习引擎难度 {diff} 应能落子：{out}", failures)

        # 五子棋：玩家执白时 AI（黑）先手落子
        g_white = run("gomoku", [
            {"settings": {"player_side": "white"}},
            {"name": "gomoku", "args": {"action": "new"}},
            {"name": "gomoku", "args": {"action": "status"}},
        ], tmp)[1:]
        check("你执白" in g_white[0]["text"],
              f"五子棋玩家执白应提示：{g_white[0]['text']}", failures)

        # 五子棋：复盘开关关掉后 review 返回空串
        g_no_review = run("gomoku", [
            {"settings": {"review_enabled": "false"}},
            {"name": "gomoku", "args": {"action": "new"}},
            {"name": "gomoku", "args": {"action": "move", "row": 8, "col": "H"}},
            {"name": "gomoku", "args": {"action": "review"}},
        ], tmp)[1:]
        check(g_no_review[2]["ok"] and g_no_review[2]["review"] == "",
              f"五子棋关掉复盘后 review 应为空：{g_no_review[2]['review'][:80]}", failures)

        # 象棋：强化学习引擎 + 三档难度都能 new + move
        for diff in ("easy", "medium", "hard"):
            steps = [
                {"settings": {"ai_engine": "rl", "difficulty": diff}},
                {"name": "xiangqi", "args": {"action": "new"}},
                {"name": "xiangqi", "args": {"action": "move", "from": "h7", "to": "h4"}},
            ]
            out = run("xiangqi", steps, tmp)[1:]
            check(len(out) == 2 and all(s["ok"] and s["has_svg"] for s in out),
                  f"象棋强化学习引擎难度 {diff} 应能走子：{out}", failures)

        # 象棋：复盘开关关掉后 review 返回空串
        x_no_review = run("xiangqi", [
            {"settings": {"review_enabled": "false"}},
            {"name": "xiangqi", "args": {"action": "new"}},
            {"name": "xiangqi", "args": {"action": "move", "from": "e7", "to": "e4"}},
            {"name": "xiangqi", "args": {"action": "review"}},
        ], tmp)[1:]
        check(x_no_review[2]["ok"] and x_no_review[2]["review"] == "",
              f"象棋关掉复盘后 review 应为空：{x_no_review[2]['review'][:80]}", failures)

        # 禁手模块单测：空棋盘中心不是禁手；构造的黑棋双三点是三三禁手
        forbid_lua = tmp / "forbid_test.lua"
        forbid_lua.write_text(r'''
local plugin_dir, json_lib = ...
dofile(json_lib)
function host_read_asset() return nil end
local M = dofile(plugin_dir .. '/modules/forbidden.lua')
local EMPTY, BLACK, WHITE = 0, 1, 2
local function idx(r, c) return r * 15 + c + 1 end
local function fresh() local b = {} for i = 1, 225 do b[i] = EMPTY end return b end
local checks = 0
-- 空盘中心不是禁手
local b = fresh()
assert(not M.is_forbidden(b, idx(7, 7), BLACK))
checks = checks + 1
-- 白方永不禁手（即便长连）
local b2 = fresh()
for c = 3, 7 do b2[idx(7, c)] = WHITE end
assert(not M.is_forbidden(b2, idx(7, 8), WHITE))
checks = checks + 1
-- 黑方长连禁手：横向已有 5 子，再落第 6 子
local b3 = fresh()
for c = 3, 7 do b3[idx(7, c)] = BLACK end
assert(M.kind(b3, idx(7, 8), BLACK) == 'overline')
checks = checks + 1
-- 黑方三三禁手：横、竖各一个活三，交叉点落子形成双三
local b4 = fresh()
b4[idx(7, 6)] = BLACK; b4[idx(7, 8)] = BLACK
b4[idx(6, 7)] = BLACK; b4[idx(8, 7)] = BLACK
assert(M.kind(b4, idx(7, 7), BLACK) == 'double-three')
checks = checks + 1
print('FORBID_OK\t' .. checks)
''', encoding="utf-8")
        fresult = subprocess.run(
            [str(LUA_EXE), str(forbid_lua), str(PLUGINS / "gomoku"), str(JSON_LIB_LUA)],
            capture_output=True, text=True, encoding="utf-8", errors="replace",
        )
        check(fresult.returncode == 0 and "FORBID_OK\t4" in fresult.stdout,
              f"五子棋禁手模块单测失败：{fresult.stdout}\n{fresult.stderr}", failures)

        # ==================== 围棋 ====================
        # idle 静默：普通聊天不触发开局；明确想下围棋才注入开局提示
        o_idle = run("go", [
            {"hook": "on_outbound", "text": "我今天被棋子绊倒了"},
            {"hook": "on_prompt", "text": "我今天被棋子绊倒了"},
        ], tmp)
        check(o_idle[0]["out"] == "我今天被棋子绊倒了",
              f"围棋 idle 时 on_outbound 不改写原文：{o_idle[0]}", failures)
        check('"inject_skill":false' in o_idle[1]["out"].replace(' ', ''),
              f"围棋 idle 时 on_prompt 不注入：{o_idle[1]}", failures)
        o_start = run("go", [{"hook": "on_prompt", "text": "我们来下围棋吧"}], tmp)
        check('"inject_skill":true' in o_start[0]["out"].replace(' ', ''),
              f"围棋明确想下时应注入开局提示：{o_start[0]}", failures)

        # 新局 → 落子 → SVG → 状态 → stop 回 idle → 会话隔离
        g_flow = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
            {"name": "go", "args": {"action": "status"}},
            {"name": "go", "args": {"action": "stop"}},
            {"name": "go", "args": {"action": "status"}},
        ], tmp)
        check(len(g_flow) == 5, f"围棋流程步数应为 5，实际 {len(g_flow)}", failures)
        if len(g_flow) == 5:
            check(g_flow[0]["ok"] and g_flow[0]["has_svg"] and "你执黑" in g_flow[0]["text"],
                  f"围棋新局应回 SVG 且玩家默认执黑：{g_flow[0]}", failures)
            check("pass" in g_flow[0]["buttons"],
                  f"围棋对弈页应有虚着按钮：{g_flow[0]['buttons']}", failures)
            check(g_flow[1]["ok"] and g_flow[1]["has_svg"],
                  f"围棋落子应回 SVG：{g_flow[1]}", failures)
            check(g_flow[2]["ok"] and g_flow[2]["has_svg"],
                  f"围棋 status 应回棋面：{g_flow[2]}", failures)
            check(g_flow[3]["ok"] and g_flow[3]["stopped"],
                  f"围棋 stop 应结束棋局：{g_flow[3]}", failures)
            check(not g_flow[4]["ok"] and "还没有棋局" in g_flow[4]["error"],
                  f"围棋 stop 后查状态应提示未开局：{g_flow[4]}", failures)

        # 坐标合法性：列用 A~T 跳过 I（I 非法），越界拒绝
        g_badcol = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 5, "col": "I"}},
            {"name": "go", "args": {"action": "move", "row": 20, "col": "A"}},
        ], tmp)
        check(not g_badcol[1]["ok"] and not g_badcol[2]["ok"],
              f"围棋非法列 I / 越界行应拒绝：{g_badcol}", failures)
        # T 列合法（第 19 列）
        g_tcol = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 19, "col": "T"}},
        ], tmp)
        check(g_tcol[1]["ok"], f"围棋 T 列（第 19 列）应合法：{g_tcol[1]}", failures)

        # 双 pass 终局：数子结算，回 result（白贴目 6.5）
        g_pass = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "pass"}},
            {"name": "go", "args": {"action": "pass"}},
        ], tmp)
        check(g_pass[2]["ok"] and g_pass[2]["has_result"],
              f"围棋双方连续虚着应终局结算：{g_pass[2]}", failures)
        if g_pass[2]["has_result"]:
            check("6.5" in g_pass[2]["result_text"],
                  f"围棋数子应含白贴目 6.5：{g_pass[2]['result_text']}", failures)
        check("new" in g_pass[2]["buttons"] and "pass" not in g_pass[2]["buttons"],
              f"围棋终局后应撤下虚着按钮：{g_pass[2]['buttons']}", failures)

        # 终局后标记死子：对空点标记应被拒
        g_dead = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "pass"}},
            {"name": "go", "args": {"action": "pass"}},
            {"name": "go", "args": {"action": "dead", "row": 5, "col": "E"}},
        ], tmp)
        check(not g_dead[3]["ok"] and "没有棋子" in g_dead[3]["error"],
              f"围棋终局标记空点为死子应被拒：{g_dead[3]}", failures)
        # 未终局标记死子应被拒
        g_dead_early = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
            {"name": "go", "args": {"action": "dead", "row": 4, "col": "D"}},
        ], tmp)
        check(not g_dead_early[2]["ok"] and "还没结束" in g_dead_early[2]["error"],
              f"围棋未终局标记死子应被拒：{g_dead_early[2]}", failures)

        # 悔棋：落子后撤回，回到可进行状态
        g_undo = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
            {"name": "go", "args": {"action": "undo"}},
        ], tmp)
        check(g_undo[2]["ok"] and "已悔棋" in g_undo[2]["text"],
              f"围棋悔棋应成功：{g_undo[2]}", failures)

        # 设置驱动：两套引擎 × 三档难度都能 new + move（难度来自设置）
        for engine in ("classic", "rl"):
            for diff in ("easy", "medium", "hard"):
                steps = [
                    {"settings": {"ai_engine": engine, "difficulty": diff}},
                    {"name": "go", "args": {"action": "new"}},
                    {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
                ]
                out = run("go", steps, tmp)[1:]
                check(len(out) == 2 and all(s["ok"] and s["has_svg"] for s in out),
                      f"围棋 {engine} 引擎难度 {diff} 应能落子：{out}", failures)

        # 玩家执白：提示语应写明
        g_white = run("go", [
            {"settings": {"player_side": "white"}},
            {"name": "go", "args": {"action": "new"}},
        ], tmp)[1:]
        check("你执白" in g_white[0]["text"],
              f"围棋玩家执白应提示：{g_white[0]['text']}", failures)

        # 复盘开关：关掉后 review 返回空串
        g_no_review = run("go", [
            {"settings": {"review_enabled": "false"}},
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
            {"name": "go", "args": {"action": "review"}},
        ], tmp)
        check(g_no_review[3]["ok"] and g_no_review[3]["review"] == "",
              f"围棋关掉复盘后 review 应为空：{g_no_review[3]['review'][:80]}", failures)
        g_review = run("go", [
            {"name": "go", "args": {"action": "new"}},
            {"name": "go", "args": {"action": "move", "row": 4, "col": "D"}},
            {"name": "go", "args": {"action": "review"}},
        ], tmp)
        check("AI" in g_review[2]["review"] and "玩家" in g_review[2]["review"],
              f"围棋复盘材料应用绝对角色：{g_review[2]['review'][:80]}", failures)

        # 规则模块单测：提子 / 禁自杀 / 简单劫 / 数子 / 8 维特征
        go_rules_lua = tmp / "go_rules_test.lua"
        go_rules_lua.write_text(r'''
local plugin_dir, json_lib = ...
dofile(json_lib)
function host_read_asset() return nil end
local R = dofile(plugin_dir .. '/modules/rules.lua')
local E, B, W = R.EMPTY, R.BLACK, R.WHITE
local function fresh() local b = {} for i = 1, 361 do b[i] = E end return b end
local checks = 0

-- 提子：白一子被黑四邻围住，黑补最后一气提掉它
local b1 = fresh()
local wp = R.idx(9, 9)
b1[wp] = W
b1[R.idx(8, 9)] = B; b1[R.idx(10, 9)] = B
b1[R.idx(9, 8)] = B
local res = R.play_move(b1, R.idx(9, 10), B)
assert(res ~= nil)
local captured = 0
for _, p in ipairs(res.captured) do if p == wp then captured = captured + 1 end end
assert(captured == 1, '提子失败')
assert(res.board[wp] == E, '被提位置应清空')
checks = checks + 1

-- 禁自杀：落点四邻全黑、黑子自身都有气（不触发提子），白填进去无气 → 非法
local b2 = fresh()
b2[R.idx(8, 9)] = B; b2[R.idx(10, 9)] = B; b2[R.idx(9, 8)] = B; b2[R.idx(9, 10)] = B
local suicide = R.play_move(b2, R.idx(9, 9), W)
assert(suicide == nil, '禁自杀应返回 nil')
checks = checks + 1

-- 虚着合法，返回原棋盘副本
local b3 = fresh()
b3[R.idx(9, 9)] = B
local pv = R.play_move(b3, R.PASS, W)
assert(pv ~= nil and pv.board[R.idx(9, 9)] == B and #pv.captured == 0)
checks = checks + 1

-- 数子：只有黑子、盘面空点只接触黑 → 全归黑；白仍计贴目 6.5
local b4 = fresh()
b4[R.idx(9, 9)] = B
local sc = R.score_board(b4, {})
assert(sc.black == 361 and math.abs(sc.white - 6.5) < 1e-9 and sc.winner == B,
       '数子贴目计算错误 black=' .. sc.black .. ' white=' .. sc.white)
checks = checks + 1

-- 死子标记：黑子标死后不计入黑的目数
local sc2 = R.score_board(b4, { [R.idx(9,9)] = true })
assert(sc2.black == 0, '死子不应计入活子')
checks = checks + 1

-- 8 维特征：长度 8，数值有限
local b5 = fresh()
b5[R.idx(9, 9)] = B
local mv = R.play_move(b5, R.idx(9, 10), W)
local f = R.features(b5, W, R.idx(9, 10), mv)
assert(#f == 8, '特征维度应为 8')
for i = 1, 8 do assert(f[i] == f[i], '特征不应为 NaN') end
checks = checks + 1

print('GO_RULES_OK\t' .. checks)
''', encoding="utf-8")
        grresult = subprocess.run(
            [str(LUA_EXE), str(go_rules_lua), str(PLUGINS / "go"), str(JSON_LIB_LUA)],
            capture_output=True, text=True, encoding="utf-8", errors="replace",
        )
        check(grresult.returncode == 0 and "GO_RULES_OK\t6" in grresult.stdout,
              f"围棋规则模块单测失败：{grresult.stdout}\n{grresult.stderr}", failures)

        # RL 模块单测：权重从 JSON 读到 8 维、三档难度存在、空盘 RL 能选点或 pass
        go_rl_lua = tmp / "go_rl_test.lua"
        go_rl_lua.write_text(r'''
local plugin_dir, json_lib = ...
dofile(json_lib)
local asset_dir = plugin_dir .. '/data/'
function host_read_asset(rel)
  if rel:match('^data/') then
    local f = io.open(asset_dir .. rel:sub(6), 'r')
    if not f then return nil end
    local s = f:read('*a'); f:close(); return s
  end
  return nil
end
local R = dofile(plugin_dir .. '/modules/rules.lua')
package.preload['modules.rules'] = function() return R end
local old_require = require
function require(name)
  if name == 'modules.rules' then return R end
  return old_require(name)
end
local M = dofile(plugin_dir .. '/modules/rl.lua')
local w = M.weights()
assert(#w == 8, 'RL 权重应为 8 维，实际 ' .. #w)
assert(M.LEVELS.easy and M.LEVELS.medium and M.LEVELS.hard, '三档难度应齐全')
local b = R.empty_board()
for _, diff in ipairs({'easy', 'medium', 'hard'}) do
  local pos = M.choose(b, R.BLACK, diff, 12345)
  assert(pos == R.PASS or (pos >= 1 and pos <= 361), 'RL 选点越界：' .. tostring(pos))
end
print('GO_RL_OK\t4')
''', encoding="utf-8")
        grlresult = subprocess.run(
            [str(LUA_EXE), str(go_rl_lua), str(PLUGINS / "go"), str(JSON_LIB_LUA)],
            capture_output=True, text=True, encoding="utf-8", errors="replace",
        )
        check(grlresult.returncode == 0 and "GO_RL_OK\t4" in grlresult.stdout,
              f"围棋 RL 模块单测失败：{grlresult.stdout}\n{grlresult.stderr}", failures)

    if failures:
        for f in failures:
            print("FAIL", f)
        print(f"棋类测试失败：{len(failures)} 项")
        return 1
    print("棋类测试全部通过（五子棋 + 象棋 + 围棋）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
