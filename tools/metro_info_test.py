#!/usr/bin/env python3
"""地铁信息查询工具 metro_info 的桌面回归测试。

用 android-lua 的 lua54 直接加载 navigation-service/main.lua，挂上 host_* 桩与真实紧凑数据，
验证 specs 声明、线路/站点/线网三种查询、鸦岗端点、以及输出不含 http 链接。

用法：python tools/metro_info_test.py
"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LUA = ROOT / "android-lua/target/release/lua54.exe"
JSON_LIB = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
UTIL_LIB = ROOT / "app/src/main/assets/lua/plugin_util.lua"
PLUGIN = ROOT / "plugins/navigation-service"

# harness 复用 lua_plugin_smoke 的桩：plugin_dir / json_lib / util_lib 由 argv 传入。
HARNESS = r"""
local plugin_dir, json_lib_path, util_lib_path = ...
local function read_file(p)
  local f = io.open(p, 'r'); if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
assert(load(read_file(json_lib_path), '@json_lib'))()
assert(load(read_file(util_lib_path), '@util_lib'))()

function host_read_asset(rel)
  local f = io.open(plugin_dir .. '/' .. rel, 'r')
  if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
local __modules = {}
function require(name)
  if __modules[name] ~= nil then return __modules[name] end
  local provider, module_name = name:match('^([^:]+):(.+)$')
  if not provider then module_name = name end
  local rel = module_name:gsub('%.', '/')
  local source = host_read_asset(rel .. '.lua') or host_read_asset(rel .. '/init.lua')
  if not source then source = host_read_asset('../' .. provider .. '/' .. rel .. '.lua') end
  if not source then error('module not found: ' .. name) end
  local module = assert(load(source, '@' .. rel))(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end
function host_setting(k) return '广州' end
function host_today() return '2026-12-19' end
function host_time() return '12:00:00' end
function host_location() return '' end
function host_location_json() return '{"has_location":false}' end
function host_log(...) end
function host_read(k) return '' end
function host_write(k,v) end
function host_has(k) return false end
function host_http(req) return '' end
function host_notify(...) end
function host_open_url(...) end
function host_launch_app(...) return true end

assert(loadfile(plugin_dir .. '/main.lua'))()
local function call(name, args) return handle_tool(name, json.encode(args)) end

local specs_arr = json.decode(specs())
local names = {}
for _, sp in ipairs(specs_arr) do names[#names+1] = sp.name end
print('SPECS', table.concat(names, ','))

local line = json.decode(call('metro_info', { city='广州', kind='line', query='13号线' }))
print('LINE', json.encode({
  ok=line.ok, formation=line.formation, year=line.year, open=line.open,
  terminals=line.terminals, crowd_n=(line.crowd and #line.crowd or 0),
  has_link=(line.text:find('http') ~= nil),
}))

local st = json.decode(call('metro_info', { city='广州', kind='station', query='客村' }))
print('STATION', json.encode({
  ok=st.ok, name=st.name, transfer=st.transfer, lines=st.lines,
  has_link=(st.text:find('http') ~= nil),
}))

local net = json.decode(call('metro_info', { city='广州', kind='network' }))
print('NETWORK', json.encode({ ok=net.ok, line_count=net.line_count,
  has_link=(net.text:find('http') ~= nil) }))

local auto = json.decode(call('metro_info', { city='广州', query='客村' }))
print('AUTO_KIND', json.encode({ kind=auto.kind }))
"""


def check(cond: bool, msg: str, failures: list[str]) -> None:
    """条件不满足时把失败信息追加到 failures 列表。"""
    if not cond:
        failures.append(msg)


def main() -> int:
    """运行 HARNESS 校验地铁工具输出，全部通过返回 0，否则打印失败并返回 1。"""
    failures: list[str] = []
    with tempfile.NamedTemporaryFile("w", suffix=".lua", delete=False, encoding="utf-8") as f:
        f.write(HARNESS)
        script = Path(f.name)
    try:
        proc = subprocess.run(
            [str(LUA), str(script), str(PLUGIN), str(JSON_LIB), str(UTIL_LIB)],
            capture_output=True, text=True, cwd=ROOT,
        )
        if proc.returncode != 0:
            print(proc.stdout)
            print(proc.stderr, file=sys.stderr)
            print("metro_info harness 运行失败", file=sys.stderr)
            return 1
        out: dict[str, dict] = {}
        for ln in proc.stdout.splitlines():
            parts = ln.split("\t", 1)
            if len(parts) != 2:
                continue
            if parts[0] == "SPECS":
                out["SPECS"] = {"names": parts[1]}
            else:
                out[parts[0]] = json.loads(parts[1])
        specs = out.get("SPECS", {}).get("names", "")
        check("metro_info" in specs and "metro_route" in specs, f"应声明地铁工具：{specs}", failures)
        line = out.get("LINE", {})
        check(line.get("ok") is True, f"线路查询应成功：{line}", failures)
        check(line.get("formation") == "8A", f"13号线编组应为 8A：{line}", failures)
        check(line.get("year") == 2017, f"13号线开通年份应为 2017：{line}", failures)
        check(line.get("open") == ["06:00", "23:05"], f"运营时间不符：{line.get('open')}", failures)
        check(line.get("crowd_n", 0) > 0, f"应含拥挤时段：{line}", failures)
        terms = line.get("terminals") or []
        check(any("鸦岗" in t for t in terms), f"13号线端点应含鸦岗：{terms}", failures)
        check(not any("朝阳" in t for t in terms), f"不应再出现朝阳：{terms}", failures)
        check(line.get("has_link") is False, "线路文本不应含链接", failures)
        st = out.get("STATION", {})
        check(st.get("ok") is True and st.get("name") == "客村", f"站点查询失败：{st}", failures)
        check(st.get("transfer") is True, f"客村应为换乘站：{st}", failures)
        check(st.get("has_link") is False, "站点文本不应含链接", failures)
        net = out.get("NETWORK", {})
        check(net.get("ok") is True and net.get("line_count", 0) > 0, f"网络概览失败：{net}", failures)
        check(net.get("has_link") is False, "概览文本不应含链接", failures)
        check(out.get("AUTO_KIND", {}).get("kind") == "station", "auto 应识别站点查询", failures)
    finally:
        script.unlink(missing_ok=True)
    if failures:
        for f in failures:
            print("FAIL", f)
        return 1
    print("metro_info 测试全部通过（线路/站点/概览/无链接/鸦岗端点）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
