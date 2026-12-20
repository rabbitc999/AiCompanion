#!/usr/bin/env python3
"""location-weather 插件回归测试（桌面 Lua，无需模拟器）。

验证：
1. geo 模块解析 data/cities.json + districts.json 并正确最近邻反查；
2. weather 模块解析 Open-Meteo 响应，渲染出和 Kotlin 口径一致的天气块；
3. on_timer 位移/TTL 触发逻辑：没动就跳过、移动超阈值才刷新并写 KV；
4. on_prompt 只读缓存：位置现算 + 天气块，零网络调用。

用法：python tools/location_weather_test.py
"""
from __future__ import annotations

import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LUA = ROOT / "android-lua/target/release/lua54.exe"
JSON_LIB = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"
UTIL_LIB = ROOT / "app/src/main/assets/lua/plugin_util.lua"
PLUGIN = ROOT / "plugins/location-weather"

HARNESS = r"""
local plugin_dir, json_lib, util_lib = ...
local function read_file(p)
  local f = io.open(p, 'r'); if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
assert(load(read_file(json_lib), '@json_lib'))()
assert(load(read_file(util_lib), '@util_lib'))()

local kv = {}
local __lat, __lon = 39.9842, 116.3265
local __ms = 1765000000000
local __http_calls = 0
local __weather_body = [[{
  "current":{"time":"2026-12-20T16:00","weather_code":0,"temperature_2m":12.4,
    "apparent_temperature":10.8,"relative_humidity_2m":45,"wind_speed_10m":3.2,
    "wind_direction_10m":45},
  "daily":{"time":["2026-12-20","2026-12-21","2026-12-22"],
    "weather_code":[0,2,61],"temperature_2m_max":[14,11,9],
    "temperature_2m_min":[6,4,3],"precipitation_probability_max":[10,30,80]},
  "timezone":"Asia/Shanghai"
}]]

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
  local module = assert(load(source, '@' .. rel))(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end
function host_setting(k) return '' end
function host_today() return '2026-12-20' end
function host_now() return '2026-12-20T16:00:00+08:00' end
function host_time() return '16:00:00' end
function host_millis() return tostring(__ms) end
function host_location() return '北京市海淀区' end
function host_location_json()
  return string.format('{"has_location":true,"lat":%.6f,"lon":%.6f,"description":"北京市海淀区"}', __lat, __lon)
end
function host_kv_get(k) return kv[k] or '' end
function host_kv_set(k, v) kv[k] = v end
function host_http(req)
  __http_calls = __http_calls + 1
  return json.encode({ ok = true, status = 200, body = __weather_body })
end
function host_log(...) end
function __http_count() return __http_calls end
function __set_pos(lat, lon) __lat, __lon = lat, lon end
function __advance(ms) __ms = __ms + ms end

assert(loadfile(plugin_dir .. '/main.lua'))()

local geo = require('modules.geo')
local weather = require('modules.weather')

-- 1. geo 最近邻：北京坐标应命中北京，且区县合理。
local r = geo.resolve(39.9042, 116.4074)
assert(r.found, 'geo 应找到城市')
assert(r.city == '北京', '北京坐标应反查到北京，实际 ' .. tostring(r.city))
assert(r.description ~= '', '应有描述')
print('GEO_OK\t' .. r.city .. '\t' .. tostring(r.description) .. '\t中心=' .. string.format('%.4f,%.4f', r.city_lat, r.city_lon))

-- 2. weather 解析：天气块应含关键字段和反幻觉提示。
local snap = weather.fetch(39.9042, 116.4074, '北京', __ms)
assert(snap and snap.ok, 'weather.fetch 应成功')
assert(snap.block:find('【天气】', 1, true), '块应含【天气】')
assert(snap.block:find('数据获取于', 1, true), '块应含数据获取于')
assert(snap.block:find('晴', 1, true), '块应含天气描述')
assert(snap.block:find('今天', 1, true), '块应含今天')
assert(snap.block:find('不要凭印象编', 1, true), '块应含反幻觉提示')
print('WEATHER_OK\t' .. #snap.block .. ' chars')

-- 3. on_timer：首次应抓取并写 KV；原地再触发应跳过（无新 HTTP）。
local base = __http_count()
on_timer('weather')
assert(__http_count() == base + 1, '首次应请求一次天气，实际 ' .. (__http_count() - base))
assert(kv['wx_block'] and kv['wx_block'] ~= '', '应写天气块缓存')
assert(kv['wx_at'], '应写时间戳')
on_timer('weather')
assert(__http_count() == base + 1, '原地不应重复请求，实际多出 ' .. (__http_count() - base))
print('TIMER_KV_OK\t首次抓取+原地跳过')

-- 位移超过 5km：深圳坐标，应重新抓取。
__set_pos(22.5431, 114.0579)
on_timer('weather')
assert(__http_count() == base + 2, '位移超阈值应重新请求，实际多出 ' .. (__http_count() - base))
print('TIMER_MOVE_OK\t位移触发刷新')

-- 4. on_prompt：只读缓存，不发起 HTTP。
local before = __http_count()
local out = json.decode(on_prompt('{}'))
assert(out.inject_skill == false, '不应注入 SKILL')
assert(out.fragment:find('用户当前所在位置：', 1, true), '应含位置')
assert(out.fragment:find('【天气】', 1, true), '应含天气块')
assert(__http_count() == before, 'on_prompt 不应联网')
print('PROMPT_OK\t' .. #out.fragment .. ' chars\t零网络')

-- 5. 合并的 city_weather 工具：spec/handle 应可用。
local spec = json.decode(spec())
assert(spec.name == 'city_weather', '工具名应为 city_weather')
local tool = json.decode(handle('{"city":"上海","days":3}'))
assert(tool.ok == false, '桩里没有城市搜索响应，应返回说明性失败而非崩溃')
assert(tool.error and tool.error ~= '', '失败应带 error 说明')
print('TOOL_OK\t' .. spec.name .. '\t失败路径正常')

print('ALL_OK')
"""

with __import__("tempfile").NamedTemporaryFile("w", suffix=".lua", delete=False, encoding="utf-8") as f:
    f.write(HARNESS)
    harness = f.name

try:
    r = subprocess.run(
        [str(LUA), harness, str(PLUGIN), str(JSON_LIB), str(UTIL_LIB)],
        capture_output=True, text=True, encoding="utf-8",
    )
    print(r.stdout)
    if r.stderr:
        print("STDERR:", r.stderr)
    raise SystemExit(r.returncode)
finally:
    Path(harness).unlink(missing_ok=True)
