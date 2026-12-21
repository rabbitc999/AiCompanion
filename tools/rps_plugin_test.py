#!/usr/bin/env python3
"""桌面 Lua 里跑石头剪刀布插件状态机的完整钩子流程。

用 App 注入的同一份 json/rps，host_chat_* 用会话隔离桩，验证：
idle 完全静默（含「我今天被石头绊倒了」照原样发）→ rps_start 开局 → 用户出拳脱敏+暂存
→ rps_play 判胜负 → 回 idle；用户说「不玩了 / 停」或调用 rps_stop 都能回到 idle；
矛盾文案只提示「不坚定」、不二次中转；重复开局清掉旧拳；会话之间互不串数据。
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "plugins/rps"
JSON_LIB = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
LUA_EXE = ROOT / "android-lua/target/release/lua54.exe"

HARNESS = r"""
local plugin_dir, json_lib = ...
dofile(json_lib)
package.path = plugin_dir .. '/?.lua;' .. package.path

local chat = {}
local session = '-1'
function __set_session(id) session = tostring(id) end
function host_chat_get(k) return chat[session .. '|' .. k] or '' end
function host_chat_set(k, v) chat[session .. '|' .. k] = v end
function host_setting(k) return '' end
function host_log(...) end
function host_debug(...) end
function host_info(...) end
function host_warn(...) end
function host_error(...) end
function host_millis() return '1765000000000' end

dofile(plugin_dir .. '/main.lua')

local seq_file = os.getenv('RPS_TEST_SEQ')
local f = assert(io.open(seq_file, 'r'))
local steps = json.decode(f:read('*a')); f:close()

for _, step in ipairs(steps) do
  if step.session then __set_session(step.session) end
  local out = ''
  if step.hook == 'on_outbound' then
    -- 宿主语义：插件返回空串表示不接管，继续把原文发给 AI。
    local rewritten = on_outbound(json.encode({ text = step.text or '', conversation_id = 12 })) or ''
    out = (rewritten == '') and (step.text or '') or rewritten
  elseif step.hook == 'on_prompt' then
    out = on_prompt(json.encode({ conversation_id = 12, text = step.text or '' })) or ''
  elseif step.hook == 'handle_tool' then
    out = handle_tool(step.name or 'rps_play', json.encode(step.args or {})) or ''
  elseif step.hook == 'specs' then
    out = specs() or ''
  end
  local summary = { hook = step.hook, name = step.name or '', out = out }
  if step.hook == 'handle_tool' then
    local ok, res = pcall(json.decode, out)
    if ok and type(res) == 'table' then
      summary.has_svg = type(res.direct_reply) == 'table' and type(res.direct_reply.svg) == 'string'
        and #res.direct_reply.svg > 100
      summary.svg = res.direct_reply and res.direct_reply.svg or ''
      summary.flow_guide = res.flow_guide or false
      summary.guidance = res.guidance or ''
      summary.panel_buttons = (type(res.panel) == 'table' and type(res.panel.buttons) == 'table')
        and res.panel.buttons or {}
      summary.panel_done = type(res.panel) == 'table' and res.panel.done or false
      summary.result = res.result or ''
    end
  end
  print('STEP', json.encode(summary))
end
"""


def run(steps: list[dict], tmp: Path) -> list[dict]:
    """用桌面 Lua 解释器执行猜拳插件的测试步骤序列，返回每步 STEP 结果列表。"""
    json_lib = tmp / "json_lib.lua"
    json_lib.write_text(JSON_LIB.read_text(encoding="utf-8"), encoding="utf-8")
    harness = tmp / "rps_harness.lua"
    harness.write_text(HARNESS, encoding="utf-8")
    seq = tmp / "rps_seq.json"
    seq.write_text(json.dumps(steps, ensure_ascii=False), encoding="utf-8")
    env = dict(os.environ)
    env["RPS_TEST_SEQ"] = str(seq)
    r = subprocess.run(
        [str(LUA_EXE), str(harness), str(PLUGIN), str(json_lib)],
        capture_output=True, text=True, encoding="utf-8", errors="replace", env=env,
    )
    if r.returncode != 0:
        raise RuntimeError(f"RPS 脚本失败：\n{r.stdout}\n{r.stderr}")
    out = []
    for line in r.stdout.splitlines():
        if line.startswith("STEP") and "\t" in line:
            out.append(json.loads(line.split("\t", 1)[1]))
    return out


def expect(failures: list[str], ok: bool, message: str) -> None:
    """断言 ok 为真，否则把 message 追加到 failures 列表。"""
    if not ok:
        failures.append(message)


def main() -> int:
    """运行猜拳插件回归测试，全部通过返回 0，缺解释器返回 2，否则返回 1。"""
    if not LUA_EXE.is_file():
        print(f"缺少 Lua 解释器：{LUA_EXE}", file=sys.stderr)
        return 2
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as td:
        tmp = Path(td)

        # 1. idle 状态：普通聊天完全静默；明确想玩时只给模型开局指引，不自己改状态。
        idle = run([
            {"hook": "on_outbound", "text": "我出剪刀"},
            {"hook": "on_outbound", "text": "我今天被石头绊倒了"},
            {"hook": "on_prompt", "text": "我想和你玩石头，剪刀，布"},
            {"hook": "on_prompt"},
            {"hook": "on_prompt", "text": "我今天被石头绊倒了"},
            {"hook": "on_prompt", "text": "我不想玩石头剪刀布了"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
        ], tmp)
        expect(failures, len(idle) == 7, f"idle 步数应为 7，实际 {len(idle)}")
        if len(idle) == 7:
            expect(failures, idle[0]["out"] == "我出剪刀",
                   f"idle 时用户拳名也应原文照发：{idle[0]['out']}")
            expect(failures, idle[1]["out"] == "我今天被石头绊倒了",
                   f"idle 时普通聊天应原文照发：{idle[1]['out']}")
            hint = json.loads(idle[2]["out"])
            expect(failures, hint.get("inject_skill") is True and "rps_start" in hint.get("fragment", ""),
                   f"明确想玩时应提示模型开局：{hint}")
            for idx in (3, 4, 5):
                p = json.loads(idle[idx]["out"])
                expect(failures, p.get("inject_skill") is False and p.get("fragment") == "",
                       f"非开局意图时 idle 不应注入提示：{p}")
            res = json.loads(idle[6]["out"])
            expect(failures, not res.get("ok"), f"未开局时 rps_play 应失败：{res}")

        # 2. specs 必须公开两个工具，且说明里写清显式开局 / 非对局失败。
        spec = run([{"hook": "specs"}], tmp)
        expect(failures, len(spec) == 1, "specs 应返回一条结果")
        if spec:
            tools = json.loads(spec[0]["out"])
            names = [t.get("name") for t in tools]
            expect(failures, names == ["rps_start", "rps_play", "rps_stop"], f"工具声明错误：{names}")
            start_desc = next((t.get("description", "") for t in tools if t.get("name") == "rps_start"), "")
            play_desc = next((t.get("description", "") for t in tools if t.get("name") == "rps_play"), "")
        expect(failures, "用户明确" in start_desc, "rps_start 说明应强调用户明确想玩")
        expect(failures, "对局进行中" in start_desc and "拒绝" in start_desc,
               f"rps_start 说明应强调对局中会被拒绝：{start_desc}")
        expect(failures, "非对局状态" in play_desc, "rps_play 说明应强调非对局状态会失败")

        # 3. 正常一局：开局 → 等用户 → 用户拳脱敏 → 提示 AI 出拳 → 判定 → 回 idle。
        flow = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_prompt"},
            {"hook": "on_outbound", "text": "我出剪刀"},
            {"hook": "on_prompt"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
        ], tmp)
        expect(failures, len(flow) == 6, f"正常流程步数应为 6，实际 {len(flow)}")
        if len(flow) == 6:
            started = json.loads(flow[0]["out"])
            expect(failures, started.get("ok") is True, f"rps_start 应成功：{started}")
            expect(failures, flow[0].get("has_svg") is True, "rps_start 应返回开局三手势 SVG")
            expect(failures, "<svg" in flow[0].get("svg", "") and "剪刀" in flow[0].get("svg", ""),
                   "开局 SVG 应含三个手势标签")
            wait_prompt = json.loads(flow[1]["out"])
            expect(failures, "等用户出拳" in wait_prompt.get("fragment", "")
                   and "别自己先出" in wait_prompt.get("fragment", ""),
                   f"await_user 应提示等用户、别出拳：{wait_prompt}")
            masked = flow[2]["out"]
            expect(failures, "剪刀" not in masked, f"on_outbound 未隐藏拳名：{masked}")
            expect(failures, "rps_play" in masked, "on_outbound 应提示 AI 调用 rps_play")
            ai_prompt = json.loads(flow[3]["out"])
            expect(failures, "rps_play" in ai_prompt.get("fragment", ""),
                   f"await_ai 应提示出拳：{ai_prompt}")
            res = json.loads(flow[4]["out"])
            expect(failures,
                   res.get("ok") is True and res.get("result") == "win" and res.get("user") == "scissors",
                   f"rps_play 判定错误：{res}")
            expect(failures, flow[4].get("has_svg") is True, "rps_play 应返回双方对拳 SVG")
            expect(failures, "<svg" in flow[4].get("svg", "") and "VS" in flow[4].get("svg", ""),
                   "判负 SVG 应含双方手势与 VS")
            again = json.loads(flow[5]["out"])
            expect(failures, not again.get("ok"), f"判完应回 idle，二次调用失败：{again}")

        # 3b. 参数别名：真实模型常写 choice，必须和 ai 等价，不能判调用失败。
        alias = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "我出石头"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"choice": "scissors"}},
        ], tmp)
        expect(failures, len(alias) == 3, f"参数别名步数应为 3，实际 {len(alias)}")
        if len(alias) == 3:
            aliased = json.loads(alias[2]["out"])
            expect(failures, aliased.get("ok") is True and aliased.get("user") == "rock"
                   and aliased.get("result") == "lose", f"choice 应等价于 ai：{aliased}")

        # 4. 对局中误调 start：拒绝重开、不重发开局 SVG、不清掉已暂存的用户拳。
        dup = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "我出布"},
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "我出石头"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "paper"}},
        ], tmp)
        expect(failures, len(dup) == 7, f"误调开局流程步数应为 7，实际 {len(dup)}")
        if len(dup) == 7:
            rejected = json.loads(dup[2]["out"])
            expect(failures, rejected.get("ok") is False and rejected.get("already_started") is True,
                   f"await_ai 时 rps_start 应拒绝重开：{rejected}")
            expect(failures, rejected.get("state") == "await_ai",
                   f"拒绝分支应带当前状态：{rejected}")
            expect(failures, dup[2].get("has_svg") is False, "拒绝重开不能返回开局 SVG")
            expect(failures, dup[2].get("flow_guide") is True and "rps_play" in dup[2].get("guidance", ""),
                   f"await_ai 拒绝重开应给出 rps_play 流程引导：{dup[2]}")
            # 未被 reset：仍能用刚暂存的用户拳判定。
            kept = json.loads(dup[3]["out"])
            expect(failures, kept.get("ok") is True and kept.get("user") == "paper"
                   and kept.get("result") == "lose", f"误调 start 不应清掉用户拳：{kept}")
            # 判完回 idle，这时才允许重新开局。
            fresh = json.loads(dup[4]["out"])
            expect(failures, fresh.get("ok") is True and dup[4].get("has_svg") is True,
                   f"idle 时 rps_start 应允许重开：{fresh}")
            next_game = json.loads(dup[6]["out"])
            expect(failures, next_game.get("ok") is True and next_game.get("user") == "rock"
                   and next_game.get("result") == "win", f"重开后应按新拳判定：{next_game}")

        # 4b. await_user 时误调 start：同样拒绝，等用户出拳后仍能正常判定。
        early = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_prompt"},
            {"hook": "on_outbound", "text": "我出剪刀"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
        ], tmp)
        expect(failures, len(early) == 5, f"await_user 误调开局步数应为 5，实际 {len(early)}")
        if len(early) == 5:
            rejected_early = json.loads(early[1]["out"])
            expect(failures, rejected_early.get("ok") is False
                   and rejected_early.get("state") == "await_user"
                   and "等用户出拳" in rejected_early.get("content", ""),
                   f"await_user 时应提示等用户出拳：{rejected_early}")
            expect(failures, early[1].get("has_svg") is False, "await_user 拒绝重开不能返回开局 SVG")
            expect(failures, early[1].get("flow_guide") is True
                   and "不要调用任何工具" in early[1].get("guidance", ""),
                   f"await_user 拒绝重开应引导等待、不调工具：{early[1]}")
            wait_prompt = json.loads(early[2]["out"])
            expect(failures, "不要调用 rps_start" in wait_prompt.get("fragment", ""),
                   f"await_user 提示应明确不要调 start：{wait_prompt}")
            resumed = json.loads(early[4]["out"])
            expect(failures, resumed.get("ok") is True and resumed.get("user") == "scissors",
                   f"await_user 拒绝重开后应能继续判定：{resumed}")

        # 5. 用户可结束：文本收尾 / await_ai 收尾 / rps_stop 工具收尾，之后都回 idle。
        stop = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "不玩了，结束吧"},
            {"hook": "on_prompt"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "我出布"},
            {"hook": "on_outbound", "text": "停"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "handle_tool", "name": "rps_stop"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
        ], tmp)
        expect(failures, len(stop) == 11, f"结束流程步数应为 11，实际 {len(stop)}")
        if len(stop) == 11:
            expect(failures, "结束" in stop[1]["out"], f"用户说不玩了应收尾：{stop[1]['out']}")
            stopped_prompt = json.loads(stop[2]["out"])
            expect(failures, stopped_prompt.get("fragment") == "",
                   f"结束后 on_prompt 应静默：{stopped_prompt}")
            after_text = json.loads(stop[3]["out"])
            expect(failures, not after_text.get("ok"), f"文本结束后 rps_play 应失败：{after_text}")
            expect(failures, "结束" in stop[6]["out"], f"await_ai 也能文本结束：{stop[6]['out']}")
            after_ai = json.loads(stop[7]["out"])
            expect(failures, not after_ai.get("ok"), f"await_ai 结束后 rps_play 应失败：{after_ai}")
            tool_stop = json.loads(stop[9]["out"])
            expect(failures, tool_stop.get("ok") is True and tool_stop.get("stopped") is True,
                   f"rps_stop 应成功：{tool_stop}")
            after_tool = json.loads(stop[10]["out"])
            expect(failures, not after_tool.get("ok"), f"工具结束后 rps_play 应失败：{after_tool}")

        # 6. 矛盾文案：只提示不坚定、不二次中转；用户重新出拳后还能继续。
        inc = run([
            {"hook": "handle_tool", "name": "rps_start"},
            {"hook": "on_outbound", "text": "我本来想出剪刀，但是我现在想出布"},
            {"hook": "on_prompt"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
            {"hook": "on_outbound", "text": "我出布"},
            {"hook": "on_prompt"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}},
        ], tmp)
        expect(failures, len(inc) == 7, f"矛盾流程步数应为 7，实际 {len(inc)}")
        if len(inc) == 7:
            expect(failures, "不坚定" in inc[1]["out"], f"矛盾文案应提示不坚定：{inc[1]['out']}")
            inc_prompt = json.loads(inc[2]["out"])
            expect(failures, "不坚定" in inc_prompt.get("fragment", "")
                   and "rps_play" not in inc_prompt.get("fragment", ""),
                   f"矛盾时 on_prompt 应只说不坚定：{inc_prompt}")
            blocked = json.loads(inc[3]["out"])
            expect(failures, not blocked.get("ok"), f"矛盾文案不应触发 rps_play：{blocked}")
            expect(failures, "布" not in inc[4]["out"], f"重新出拳也要脱敏：{inc[4]['out']}")
            resumed = json.loads(inc[6]["out"])
            expect(failures, resumed.get("ok") is True and resumed.get("user") == "paper"
                   and resumed.get("result") == "lose", f"矛盾后应能继续判胜负：{resumed}")

        # 7. 会话隔离：会话1 的棋/拳不能被会话2 读到；两边各自开局各自判定。
        iso = run([
            {"hook": "handle_tool", "name": "rps_start", "session": "1"},
            {"hook": "on_outbound", "text": "我出剪刀", "session": "1"},
            {"hook": "on_prompt", "session": "2"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}, "session": "2"},
            {"hook": "handle_tool", "name": "rps_start", "session": "2"},
            {"hook": "on_outbound", "text": "我出布", "session": "2"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}, "session": "1"},
            {"hook": "handle_tool", "name": "rps_play", "args": {"ai": "rock"}, "session": "2"},
        ], tmp)
        expect(failures, len(iso) == 8, f"会话隔离步数应为 8，实际 {len(iso)}")
        if len(iso) == 8:
            other_prompt = json.loads(iso[2]["out"])
            expect(failures, other_prompt.get("fragment") == "",
                   f"会话2 未开局时应静默：{other_prompt}")
            other_play = json.loads(iso[3]["out"])
            expect(failures, not other_play.get("ok"), f"会话2 不该读到会话1 的拳：{other_play}")
            first = json.loads(iso[6]["out"])
            second = json.loads(iso[7]["out"])
            expect(failures, first.get("ok") is True and first.get("user") == "scissors",
                   f"会话1 判定错误：{first}")
            expect(failures, second.get("ok") is True and second.get("user") == "paper"
                   and second.get("result") == "lose", f"会话2 判定错误：{second}")

        # 画布选择页：mode=canvas 开局产出三拳按钮（带自定义 choice args + icon），点选即判定。
        canvas = run([
            {"hook": "handle_tool", "name": "rps_start", "args": {"mode": "canvas"}},
            {"hook": "handle_tool", "name": "rps_start", "args": {"mode": "canvas", "choice": "rock"}},
        ], tmp)
        expect(failures, len(canvas) == 2, f"画布测试步数应为 2，实际 {len(canvas)}")
        if len(canvas) == 2:
            cb = canvas[0]["panel_buttons"]
            expect(failures, canvas[0]["has_svg"] and len(cb) >= 3,
                   f"画布开局应有选择 SVG 与三拳按钮：{canvas[0]}")
            expect(failures, any(b.get("args") and "choice" in b.get("args", "") and b.get("icon")
                                 for b in cb),
                   f"三拳按钮应带 choice args 与 icon：{cb}")
            played = json.loads(canvas[1]["out"])
            expect(failures, played.get("ok") is True and played.get("user") == "rock"
                   and played.get("result") in ("win", "lose", "draw")
                   and canvas[1]["has_svg"],
                   f"点选出拳应随机判定并出结果 SVG：{canvas[1]}")
            expect(failures, canvas[0]["panel_done"] is False and canvas[1]["panel_done"] is False,
                   "画布猜拳不应标记终局")

    if failures:
        for f in failures:
            print("FAIL", f)
        print(f"RPS 插件测试失败：{len(failures)} 项")
        return 1
    print("RPS 插件状态机测试全部通过（idle 静默 / 正常一局 / 重复开局 / 用户结束 / 矛盾文案 / 会话隔离）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
