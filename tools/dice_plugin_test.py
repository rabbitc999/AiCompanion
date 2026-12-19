#!/usr/bin/env python3
"""桌面 Lua 里跑 TRPG 骰子插件：骰式解析 / 范围 / 取高取低 / 优势劣势 / 历史会话隔离。

不需要模拟器：注入 json/util 与 host_* 桩，用固定 seed 让掷骰结果可复现，
断言由 Python 侧做。骰面 SVG 只验结构，不比对像素。
"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "plugins/dice"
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

dofile(plugin_dir .. '/main.lua')

local seq_file = os.getenv('DICE_TEST_SEQ')
local f = assert(io.open(seq_file, 'r'))
local seq = json.decode(f:read('*a')); f:close()
for _, step in ipairs(seq) do
  if step.session then __set_session(step.session) end
  local raw = handle_tool(step.name or 'roll_dice', json.encode(step.args or {}))
  local res = json.decode(raw)
  print('STEP', json.encode({
    ok = res.ok,
    error = res.error or '',
    notation = res.notation or '',
    total = res.total or 0,
    rolls = res.rolls or {},
    kept = res.kept or {},
    modifier = res.modifier or 0,
    count = res.count or 0,
    action = res.action or '',
    has_svg = type(res.direct_reply) == 'table' and type(res.direct_reply.svg) == 'string' and #res.direct_reply.svg > 80,
    panel_buttons = (type(res.panel) == 'table' and type(res.panel.buttons) == 'table') and res.panel.buttons or {},
    panel_done = type(res.panel) == 'table' and res.panel.done or false,
  }))
end
"""


def run(steps: list[dict], tmp: Path) -> list[dict]:
    json_lib = tmp / "json_lib.lua"
    json_lib.write_text(JSON_LIB_LUA.read_text(encoding="utf-8"), encoding="utf-8")
    harness = tmp / "harness_dice.lua"
    harness.write_text(HARNESS, encoding="utf-8")
    seq_file = tmp / "seq_dice.json"
    seq_file.write_text(json.dumps(steps, ensure_ascii=False), encoding="utf-8")
    import os
    env = dict(os.environ)
    env["DICE_TEST_SEQ"] = str(seq_file)
    proc = subprocess.run(
        [str(LUA_EXE), str(harness), str(PLUGIN), str(json_lib)],
        capture_output=True, text=True, encoding="utf-8", env=env, timeout=30,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"lua failed: {proc.stderr}\n{proc.stdout}")
    out = []
    for line in proc.stdout.splitlines():
        # Lua 的 print('STEP', x) 用 tab 分隔，不是空格
        parts = line.split("\t", 1)
        if parts[0] == "STEP" and len(parts) == 2:
            out.append(json.loads(parts[1]))
    return out


def check(cond: bool, msg: str, failures: list[str]):
    if not cond:
        failures.append(msg)
        print(f"  FAIL: {msg}")


def main() -> int:
    failures: list[str] = []
    with tempfile.TemporaryDirectory() as td:
        tmp = Path(td)

        # 固定 seed 让结果可复现：d20 单次取值应在 1..20，合计含加值。
        r = run([
            {"name": "roll_dice", "args": {"notation": "d20", "seed": 42}},
            {"name": "roll_dice", "args": {"notation": "2d6+3", "seed": 7}},
            {"name": "roll_dice", "args": {"notation": "4d6kh3", "seed": 99}},
            {"name": "roll_dice", "args": {"notation": "2d20dis", "seed": 123}},
        ], tmp)
        check(len(r) == 4, "应返回 4 步", failures)
        check(r[0]["ok"] and 1 <= r[0]["total"] <= 20 and len(r[0]["rolls"]) == 1 and r[0]["has_svg"],
              f"d20 应在 1..20 且有骰面 SVG：{r[0]}", failures)
        check(r[1]["ok"] and len(r[1]["rolls"]) == 2 and r[1]["modifier"] == 3
              and r[1]["total"] == sum(r[1]["rolls"]) + 3,
              f"2d6+3 应为两骰加值：{r[1]}", failures)
        check(r[2]["ok"] and len(r[2]["rolls"]) == 4 and len(r[2]["kept"]) == 3,
              f"4d6kh3 应掷四取三：{r[2]}", failures)
        if len(r[2]["rolls"]) == 4 and len(r[2]["kept"]) == 3:
            check(max(r[2]["kept"]) <= max(r[2]["rolls"]) and sum(r[2]["kept"]) <= sum(r[2]["rolls"]),
                  "取高三颗的合计不应超过全部四颗", failures)
        check(r[3]["ok"] and len(r[3]["rolls"]) == 2 and len(r[3]["kept"]) == 1
              and r[3]["kept"][0] == min(r[3]["rolls"]),
              f"2d20dis 应掷二取低：{r[3]}", failures)

        # 坏骰式应给出说明性失败，不崩。
        bad = run([{"name": "roll_dice", "args": {"notation": "abc"}}], tmp)
        check(not bad[0]["ok"] and "NdM" in bad[0]["error"], "坏骰式应返回说明", failures)

        # 历史按会话隔离：会话1 掷两次，会话2 查历史应为空；会话1 查应有 2 条。
        hist = run([
            {"session": "1", "name": "roll_dice", "args": {"notation": "d6", "seed": 1}},
            {"session": "1", "name": "roll_dice", "args": {"notation": "d6", "seed": 2}},
            {"session": "1", "name": "roll_dice", "args": {"action": "history"}},
            {"session": "2", "name": "roll_dice", "args": {"action": "history"}},
        ], tmp)
        check(hist[2]["count"] == 2, f"会话1 历史应有 2 条：{hist[2]}", failures)
        check(hist[3]["count"] == 0, f"会话2 历史应为空：{hist[3]}", failures)

        # 上限校验：面数 1 / 颗数 21 应被拒。
        edge = run([
            {"name": "roll_dice", "args": {"notation": "1d1", "seed": 1}},
            {"name": "roll_dice", "args": {"notation": "21d6", "seed": 1}},
        ], tmp)
        check(not edge[0]["ok"] and not edge[1]["ok"], "越界面数/颗数应被拒", failures)

        # 画布选择页：panel 应给出带自定义 args（notation）与 icon 的骰式按钮；掷骰后给再掷/换骰式/退出。
        panel = run([
            {"name": "roll_dice", "args": {"action": "panel"}},
            {"name": "roll_dice", "args": {"notation": "d20", "seed": 5}},
        ], tmp)
        pbuttons = panel[0]["panel_buttons"]
        check(panel[0]["ok"] and panel[0]["has_svg"] and len(pbuttons) >= 6,
              f"panel 应产出骰式选择按钮：{panel[0]}", failures)
        check(any(b.get("args") and "notation" in b.get("args", "") and b.get("icon")
                  for b in pbuttons),
              "骰式按钮应带自定义 args(notation) 与 icon", failures)
        check(any(b.get("exit") for b in pbuttons), "panel 应有退出按钮", failures)
        rbuttons = panel[1]["panel_buttons"]
        check(panel[1]["ok"] and any(b.get("id") == "again" for b in rbuttons)
              and any(b.get("action") == "panel" for b in rbuttons),
              f"掷骰结果应带再掷一次/换骰式按钮：{panel[1]}", failures)
        check(panel[0]["panel_done"] is False and panel[1]["panel_done"] is False,
              "画布选择页不应标记终局", failures)

    if failures:
        print(f"\n{len(failures)} 项失败")
        return 1
    print("骰子插件测试全部通过（骰式/取高取低/优势劣势/会话隔离/边界）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
