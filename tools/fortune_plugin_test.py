#!/usr/bin/env python3
"""桌面 Lua 里跑每日运势插件：一天一抽稳定 / 日期种子 / 三主题 / 会话隔离 / 塔罗读取。"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "app/src/main/assets/plugins/daily-fortune"
JSON_LIB_LUA = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
LUA_EXE = ROOT / "third_party/LUA-HAL/build-jni/lua.exe"

HARNESS = r"""
local plugin_dir, json_lib = ...
dofile(json_lib)

local chat = {}
local __session = '1'
local __today = '2026-12-19'
function __set_session(id) __session = tostring(id) end
function __set_today(d) __today = d end
function host_chat_get(k) return chat[__session .. '|' .. k] or '' end
function host_chat_set(k, v) chat[__session .. '|' .. k] = v end
function host_today() return __today end
function host_millis() return '1765000000000' end
function host_now() return __today .. 'T02:00:00Z' end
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

dofile(plugin_dir .. '/main.lua')

local seq_file = os.getenv('FORTUNE_TEST_SEQ')
local f = assert(io.open(seq_file, 'r'))
local seq = json.decode(f:read('*a')); f:close()
for _, step in ipairs(seq) do
  if step.session then __set_session(step.session) end
  if step.today then __set_today(step.today) end
  local raw = handle_tool('daily_fortune', json.encode(step.args or {}))
  local res = json.decode(raw)
  local data = res.data or {}
  print('STEP', json.encode({
    ok = res.ok, error = res.error or '', cached = res.cached or false,
    theme = res.theme or '', date = res.date or '',
    stars = data.stars or 0, color = data.color or '', number = data.number or 0,
    card = data.name or '', upright = data.upright or false, streak = data.streak or 0,
    total = res.total or 0,
    has_svg = type(res.direct_reply) == 'table' and type(res.direct_reply.svg) == 'string' and #res.direct_reply.svg > 80,
  }))
end
"""


def run(steps: list[dict], tmp: Path) -> list[dict]:
    jl = tmp / "json_lib.lua"
    jl.write_text(JSON_LIB_LUA.read_text(encoding="utf-8"), encoding="utf-8")
    h = tmp / "harness_fortune.lua"
    h.write_text(HARNESS, encoding="utf-8")
    sf = tmp / "seq_fortune.json"
    sf.write_text(json.dumps(steps, ensure_ascii=False), encoding="utf-8")
    import os
    env = dict(os.environ)
    env["FORTUNE_TEST_SEQ"] = str(sf)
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

        # 同一天同一主题：第一次生成、第二次 cached=true 且结果一致。
        r = run([
            {"args": {"theme": "general"}},
            {"args": {"theme": "general"}},
        ], tmp)
        check(len(r) == 2 and r[0]["ok"] and r[1]["ok"], "两步都应成功", failures)
        check(not r[0]["cached"] and r[1]["cached"], "首次生成、再次应命中缓存", failures)
        check(r[0]["stars"] == r[1]["stars"] and r[0]["color"] == r[1]["color"]
              and r[0]["number"] == r[1]["number"], "同一天综合运势应稳定", failures)
        check(1 <= r[0]["stars"] <= 5 and r[0]["color"] and r[0]["has_svg"], "综合运势字段与 SVG", failures)

        # 三个主题各有结果；塔罗牌应来自牌库且 SVG 存在。
        themes = run([
            {"args": {"theme": "general"}},
            {"args": {"theme": "tarot"}},
            {"args": {"theme": "checkin"}},
            {"args": {"theme": "unknown"}},
        ], tmp)
        check(themes[0]["ok"] and themes[1]["ok"] and themes[2]["ok"], "三主题都应成功", failures)
        check(themes[1]["card"] != "" and themes[1]["has_svg"], "塔罗应抽到牌并有 SVG", failures)
        check(themes[2]["streak"] >= 1 and themes[2]["has_svg"], "签到应有连续天数与 SVG", failures)
        check(not themes[3]["ok"], "未知主题应失败", failures)

        # 换一天应出新的（非缓存）；不同日期结果可不同但不强求。
        next_day = run([
            {"today": "2026-12-19", "args": {"theme": "general"}},
            {"today": "2026-12-20", "args": {"theme": "general"}},
        ], tmp)
        check(not next_day[0]["cached"] and not next_day[1]["cached"], "不同日期各自首次生成", failures)
        check(next_day[0]["date"] == "2026-12-19" and next_day[1]["date"] == "2026-12-20", "日期字段正确", failures)

        # 会话隔离：会话1 抽过，会话2 同日同主题应仍是首次生成。
        iso = run([
            {"session": "1", "args": {"theme": "tarot"}},
            {"session": "1", "args": {"theme": "tarot"}},
            {"session": "2", "args": {"theme": "tarot"}},
        ], tmp)
        check(not iso[0]["cached"] and iso[1]["cached"], "会话1 首次+缓存", failures)
        check(not iso[2]["cached"], "会话2 应独立首次生成", failures)

    if failures:
        print(f"\n{len(failures)} 项失败")
        return 1
    print("每日运势插件测试全部通过（一天一抽/日期种子/三主题/会话隔离/塔罗牌库）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
