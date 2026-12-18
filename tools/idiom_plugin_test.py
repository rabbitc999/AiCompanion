#!/usr/bin/env python3
"""桌面 Lua 里跑成语接龙：状态机 / 首尾字相接 / 防重复 / 词库外成语 / 会话隔离 / 意图识别。"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "app/src/main/assets/plugins/idiom-chain"
JSON_LIB_LUA = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
LUA_EXE = ROOT / "third_party/LUA-HAL/build-jni/lua.exe"

HARNESS = r"""
local plugin_dir, json_lib = ...
dofile(json_lib)

local chat = {}
local __session = '1'
function __set_session(id) __session = tostring(id) end
function host_chat_get(k) return chat[__session .. '|' .. k] or '' end
function host_chat_set(k, v) chat[__session .. '|' .. k] = v end
function host_millis() return '1765000000000' end
function host_now() return '2026-12-19T02:00:00Z' end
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
  local source = host_read_asset(rel .. '.lua')
  if not source then error('module not found: ' .. name) end
  local chunk = assert(load(source, '@' .. rel))
  local module = chunk(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end

dofile(plugin_dir .. '/main.lua')

local seq_file = os.getenv('IDIOM_TEST_SEQ')
local f = assert(io.open(seq_file, 'r'))
local seq = json.decode(f:read('*a')); f:close()
for _, step in ipairs(seq) do
  if step.session then __set_session(step.session) end
  local summary
  if step.hook == 'outbound' then
    local rewritten = on_outbound(json.encode({ text = step.text or '', conversation_id = 12 })) or ''
    -- 宿主语义：插件返回空串表示不接管，原文照发
    summary = { hook = 'outbound', out = (rewritten == '') and (step.text or '') or rewritten }
  elseif step.hook == 'prompt' then
    local raw = on_prompt(json.encode({ text = step.text or '', conversation_id = 12 })) or ''
    local ok, obj = pcall(json.decode, raw)
    summary = { hook = 'prompt', inject_skill = (ok and obj.inject_skill) or false,
                fragment = (ok and obj.fragment) or '' }
  else
    local raw = handle_tool(step.name, json.encode(step.args or {}))
    local res = json.decode(raw)
    summary = { hook = 'tool', ok = res.ok, error = res.error or '', reason = res.reason or '',
      chain_len = res.chain_len or 0, next_char = res.next_char or '',
      state = res.state or '', already_started = res.already_started or false,
      flow_guide = res.flow_guide or false, guidance = res.guidance or '',
      content = res.content or '',
      has_svg = type(res.direct_reply) == 'table' and type(res.direct_reply.svg) == 'string' and #res.direct_reply.svg > 80 }
  end
  print('STEP', json.encode(summary))
end
"""


def run(steps: list[dict], tmp: Path) -> list[dict]:
    jl = tmp / "json_lib.lua"
    jl.write_text(JSON_LIB_LUA.read_text(encoding="utf-8"), encoding="utf-8")
    h = tmp / "harness_idiom.lua"
    h.write_text(HARNESS, encoding="utf-8")
    sf = tmp / "seq_idiom.json"
    sf.write_text(json.dumps(steps, ensure_ascii=False), encoding="utf-8")
    import os
    env = dict(os.environ)
    env["IDIOM_TEST_SEQ"] = str(sf)
    p = subprocess.run(
        [str(LUA_EXE), str(h), str(PLUGIN), str(jl)],
        capture_output=True, text=True, encoding="utf-8", env=env, timeout=30,
    )
    if p.returncode != 0:
        raise RuntimeError(f"lua failed: {p.stderr}\n{p.stdout}")
    out = []
    for line in p.stdout.splitlines():
        parts = line.split("\t", 1)
        if parts[0] == "STEP" and len(parts) == 2:
            out.append(json.loads(parts[1]))
    return out


def check(cond, msg, failures):
    if not cond:
        failures.append(msg)
        print(f"  FAIL: {msg}")


def main() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as td:
        tmp = Path(td)

        # idle 静默：普通聊天不触发；想玩时注入 SKILL 并引导开局。
        idle = run([
            {"hook": "prompt", "text": "这个成语真美"},
            {"hook": "prompt", "text": "我们玩成语接龙吧"},
            {"hook": "outbound", "text": "这个成语真美"},
        ], tmp)
        check(not idle[0]["inject_skill"] and idle[0]["fragment"] == "", "idle 普通聊天应静默", failures)
        check(idle[1]["inject_skill"] and "idiom_start" in idle[1]["fragment"], "明确想玩应引导开局", failures)
        check(idle[2]["out"] == "这个成语真美", "idle 出站不改写原文", failures)

        # 未开局直接 play 应失败。
        pre = run([{"hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}}], tmp)
        check(not pre[0]["ok"], "未开局 play 应失败", failures)

        # 完整一局：开局 → 用户出「一心一意」→ AI 接「意气风发」→ 链长 2、下个字「发」。
        game = run([
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "outbound", "text": "我出一心一意"},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}},
        ], tmp)
        check(game[0]["ok"], "开局应成功", failures)
        check("一心一意" in game[1]["out"] and "意" in game[1]["out"], "出站应暂存用户成语并提示接「意」", failures)
        check(game[2]["ok"] and game[2]["chain_len"] == 2 and game[2]["next_char"] == "发" and game[2]["has_svg"],
              f"接龙应成功且链长2/下字发/SVG：{game[2]}", failures)

        # 对局中误调 start：拒绝重开、不重发开局提示、不清掉当前接龙链。
        restart = run([
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "outbound", "text": "一心一意"},
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}},
            {"hook": "prompt"},
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "发扬光大"}},
            {"hook": "tool", "name": "idiom_stop", "args": {}},
            {"hook": "tool", "name": "idiom_start", "args": {}},
        ], tmp)
        check(not restart[2]["ok"] and restart[2]["already_started"]
              and restart[2]["state"] == "await_ai" and not restart[2]["has_svg"]
              and restart[2]["flow_guide"] and "idiom_play" in restart[2]["guidance"],
              f"await_ai 时 idiom_start 应拒绝重开并给出 idiom_play 引导：{restart[2]}", failures)
        check(restart[3]["ok"] and restart[3]["chain_len"] == 2 and restart[3]["next_char"] == "发",
              f"误调 start 不应清掉接龙链：{restart[3]}", failures)
        check("不要调用 idiom_start" in restart[4]["fragment"],
              f"await_user 提示应明确不要调 start：{restart[4]}", failures)
        check(not restart[5]["ok"] and restart[5]["already_started"]
              and restart[5]["state"] == "await_user" and not restart[5]["has_svg"]
              and restart[5]["flow_guide"] and "不要调用任何工具" in restart[5]["guidance"],
              f"await_user 时 idiom_start 应拒绝重开并引导等待：{restart[5]}", failures)
        check(not restart[6]["ok"] and "还没出成语" in restart[6]["content"],
              f"用户没出成语时 idiom_play 应给出分支原因：{restart[6]}", failures)
        check(restart[8]["ok"], f"停止后 idiom_start 才能重新开局：{restart[8]}", failures)

        # specs 必须把「对局中 start 会被拒绝」写进工具说明，降低模型误调概率。
        source = (PLUGIN / "main.lua").read_text(encoding="utf-8")
        check("对局进行中" in source and "调用会被拒绝" in source
              and "不会重发开局提示" in source,
              "idiom_start 说明应明确对局中会被拒绝", failures)

        # 接错首字应失败并给原因。
        bad = run([
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "outbound", "text": "一心一意"},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "马到成功"}},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "一二三四"}},
        ], tmp)
        check(not bad[2]["ok"] and bad[2]["reason"] == "not_linked", "首字接不上应失败", failures)
        check(not bad[3]["ok"] and bad[3]["reason"] == "not_linked", "一二三四字形合格但首字接不上「意」，应判 not_linked", failures)

        # 防重复：用户出「一心一意」，AI 接「意气风发」；下一轮用户出「意气风发」应被拦（已用过）。
        dup = run([
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "outbound", "text": "一心一意"},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}},
            {"hook": "outbound", "text": "意气风发"},
        ], tmp)
        check("已经用过" in dup[3]["out"], "重复成语应被提示", failures)

        # 会话隔离：会话1 开局接龙，会话2 直接 play 应失败。
        iso = run([
            {"session": "1", "hook": "tool", "name": "idiom_start", "args": {}},
            {"session": "1", "hook": "outbound", "text": "一心一意"},
            {"session": "2", "hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}},
        ], tmp)
        check(not iso[2]["ok"], "会话2 不应看到会话1 的对局", failures)

        # 用户想结束：出站自动收尾回 idle，再 play 应失败。
        stop = run([
            {"hook": "tool", "name": "idiom_start", "args": {}},
            {"hook": "outbound", "text": "我不玩了"},
            {"hook": "tool", "name": "idiom_play", "args": {"word": "意气风发"}},
        ], tmp)
        check("结束" in stop[1]["out"], "用户说结束应自动收尾", failures)
        check(not stop[2]["ok"], "结束后 play 应失败", failures)

    if failures:
        print(f"\n{len(failures)} 项失败")
        return 1
    print("成语接龙插件测试全部通过（状态机/首尾字/防重复/会话隔离/意图识别）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
