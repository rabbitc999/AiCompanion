#!/usr/bin/env python3
"""在桌面 Lua 解释器里冒烟测试内置插件脚本。

不需要模拟器：用 App 注入的同一份 LuaJsonLib（assets 里的 .lua），
给插件提供 host_* 桩函数，逐个加载 main.lua 并调用 spec()/handle()/on_prompt()，
确认脚本能跑通。用途：改插件脚本后先跑这个，再跑 Gradle 单测。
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

HARNESS = r"""
local plugin_dir, json_lib, util_lib = ...
ROOT_DIR = plugin_dir:match('^(.*)/[^/]+$') or '.'
dofile(json_lib)
-- 与 App 注入一致：公共工具库在插件脚本之前加载，插件可直接用 util.*。
if util_lib then dofile(util_lib) end

local settings = {
  amap_key = '', greeting = '你好', enabled = 'true', intensity = '3',
  style = '温柔', language = '中文', inject = 'true', detail = 'true',
  city = '北京', prefer = '时间最短', transfer_penalty = '4',
  include_time = 'true', fallback = '未获取到位置', default_app = 'amap',
  use_current_as_start = 'false', nearest_radius_m = '3000',
  use_amap = 'true', use_fallback = 'true', inject_source = '自动', inject = 'true',
}
local kv = {}
-- 会话隔离存储桩：按 "会话|业务key" 分区，模拟 App 的 host_chat_get/set。
local chat_store = {}
local __session_id = '-1'
function __set_session(id) __session_id = tostring(id or '-1') end
function host_chat_get(k) return chat_store[__session_id .. '|' .. k] or '' end
function host_chat_set(k, v) chat_store[__session_id .. '|' .. k] = v end
function host_setting(k) return settings[k] or '' end
function host_today() return '2026-12-08' end
function host_now() return '2026-12-08T15:00:00Z' end
function host_time() return '23:00:00' end
local __ms = 1765000000000
function host_millis() __ms = __ms + 2000; return tostring(__ms) end
function host_location() return '北京市海淀区中关村' end
function host_location_json() return '{"has_location":true,"description":"北京市海淀区中关村","city":"北京","kind":"gps","lat":39.9842,"lon":116.3265,"updated_at":1765000000000}' end
function host_weather() return '【天气】北京（数据获取于 2026-12-08 15:00，来源 Open-Meteo）\n实况：晴，12°C\n今天 12-08：晴，8~14°C\n天气只依据本块。' end
function host_kv_get(k) return kv[k] or '' end
function host_kv_set(k, v) kv[k] = v end
function host_secret_get(k) return settings[k] or '' end
-- 与 HostApi 一致：支持多参数与 debug/info/warn/error 便捷函数。
function host_log(...) local a = {...}; print('LOG', table.concat(a, ' ')) end
function host_debug(...) host_log('debug', ...) end
function host_info(...) host_log('info', ...) end
function host_warn(...) host_log('warn', ...) end
function host_error(...) host_log('error', ...) end
function host_read_asset(rel)
  local f = io.open(plugin_dir .. '/' .. rel, 'r')
  if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
-- 与 App 内 LuaModuleLoader 等价的测试桩：只从当前插件目录 require。
local __modules = {}
function host_read_module(provider, rel)
  local f = io.open(ROOT_DIR .. '/' .. provider .. '/' .. rel, 'r')
  if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
function require(name)
  if __modules[name] ~= nil then return __modules[name] end
  local provider, module_name = name:match('^([^:]+):(.+)$')
  if not provider then module_name = name end
  local rel = module_name:gsub('%.', '/')
  local source
  if provider then
    source = host_read_module(provider, rel .. '.lua') or host_read_module(provider, rel .. '/init.lua')
  else
    source = host_read_asset(rel .. '.lua') or host_read_asset(rel .. '/init.lua')
  end
  if not source then error('module not found: ' .. name) end
  local chunk = assert(load(source, '@' .. rel))
  local module = chunk(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end
function host_http(req)
  local parsed = json.decode(req or '{}')
  local url = type(parsed) == 'table' and parsed.url or ''
  if url:find('nominatim.openstreetmap.org', 1, true) then
    return json.encode({
      ok = true, status = 200,
      body = json.encode({
        display_name = '北京市海淀区中关村',
        address = { state = '北京市', city = '北京市', district = '海淀区' }
      })
    })
  end
  if url:find('geocoding-api.open-meteo.com', 1, true) then
    return json.encode({
      ok = true, status = 200,
      body = json.encode({
        results = {
          {
            name = '上海', latitude = 31.22222, longitude = 121.45806,
            country = '中国', admin1 = '上海市', timezone = 'Asia/Shanghai'
          }
        }
      })
    })
  end
  if url:find('api.open-meteo.com', 1, true) then
    return json.encode({
      ok = true, status = 200,
      body = json.encode({
        timezone = 'Asia/Shanghai',
        current = {
          time = '2026-12-13T02:15', temperature_2m = 11.2,
          relative_humidity_2m = 94, apparent_temperature = 9.6,
          weather_code = 51, wind_speed_10m = 11.7, precipitation = 0.0
        },
        daily = {
          time = { '2026-12-13', '2026-12-14', '2026-12-15' },
          weather_code = { 81, 51, 80 },
          temperature_2m_max = { 13.6, 9.6, 7.3 },
          temperature_2m_min = { 9.6, 5.8, 4.8 },
          precipitation_probability_max = { 100, 90, 65 }
        }
      })
    })
  end
  return '{"ok":false,"error":"测试环境无网络"}'
end
function host_web_search(req)
  local parsed = json.decode(req or '{}')
  return json.encode({
    ok = true, backend = parsed.backend or 'bing',
    results = {
      { title = '测试标题一', url = 'https://example.com/1', snippet = '测试摘要一' },
      { title = '测试标题二', url = 'https://example.com/2', snippet = '测试摘要二' }
    }
  })
end
function host_open_uri(uri) print('URI', uri); return true end
function host_launch_app(pkg) print('LAUNCH', pkg); return true end

local plugin = arg and arg[1] or nil
local main = plugin_dir .. '/main.lua'
assert(loadfile(main))()
local sample_file = os.getenv('SMOKE_SAMPLE_FILE')
local function sample_for(name)
  if sample_file then
    local f = io.open(sample_file, 'r'); if f then local s = f:read('*a'); f:close(); return s end
  end
  if name == 'metro_route' then return '{"from":"西直门","to":"国贸","city":"北京"}' end
  if name == 'metro_info' then return '{"city":"广州","kind":"line","query":"13号线"}' end
  if name == 'amap_route' then return '{"origin":"北京","destination":"上海"}' end
  if name == 'current_location' then return '{}' end
  if name == 'table_show' then
    return '{"title":"午饭对比","headers":["项目","价格"],"rows":[["米饭","12"],["面条","15"]]}'
  end
  if name == 'web_search' then return '{"query":"DeepSeek 最新版本"}' end
  if name == 'city_weather' then return '{"city":"上海","days":3}' end
  return '{}'
end

local function run_handle(name, sample)
  local r
  if type(handle_tool) == 'function' then
    r = handle_tool(name, sample)
  elseif type(handle) == 'function' then
    r = handle(sample)
  else
    return
  end
  assert(type(r) == 'string' and #r > 0, 'empty handle result for ' .. tostring(name))
  print('HANDLE_OK', name, r:sub(1, 200))
end

local specs_list = {}
if type(specs) == 'function' then
  local arr = json.decode(specs())
  assert(type(arr) == 'table', 'specs must return an array')
  for _, sp in ipairs(arr) do
    assert(type(sp) == 'table' and sp.name, 'specs item has no name')
    specs_list[#specs_list + 1] = sp
    print('SPEC_OK', sp.name)
  end
elseif type(spec) == 'function' then
  local s = spec()
  local sp = json.decode(s)
  assert(type(sp) == 'table' and sp.name, 'spec has no name: ' .. s)
  specs_list[1] = sp
  print('SPEC_OK', sp.name)
end

for _, sp in ipairs(specs_list) do
  run_handle(sp.name, sample_for(sp.name))
end
if type(on_prompt) == 'function' then
  local p = on_prompt('{}')
  assert(type(p) == 'string' and #p > 0, 'empty on_prompt result')
  print('PROMPT_OK', p:sub(1, 200))
end
"""


def extract_json_lib() -> str:
    """返回 App 注入的同一份 JSON 库 Lua 源码（直接从 assets 读取）。"""
    # 源码就在 assets 里，App 注入的也是这一份，不再从 Kotlin 字符串里抠。
    return JSON_LIB_LUA.read_text(encoding="utf-8")


def main() -> int:
    """对所有内置插件逐个跑冒烟测试；全部通过返回 0，否则返回 1，缺解释器返回 2。"""
    if not LUA_EXE.is_file():
        print(f"缺少 Lua 解释器：{LUA_EXE}", file=sys.stderr)
        return 2
    with tempfile.TemporaryDirectory() as tmp:
        json_lib = Path(tmp) / "json_lib.lua"
        harness = Path(tmp) / "harness.lua"
        json_lib.write_text(extract_json_lib(), encoding="utf-8")
        harness.write_text(HARNESS, encoding="utf-8")
        args = [a for a in sys.argv[1:] if not a.startswith('--sample=')]
        sample = next((a.split('=', 1)[1] for a in sys.argv[1:] if a.startswith('--sample=')), None)
        if sample:
            sample_file = Path(tmp) / 'sample.json'
            sample_file.write_text(sample, encoding='utf-8')
            import os
            os.environ['SMOKE_SAMPLE_FILE'] = str(sample_file)
        ids = [p.name for p in PLUGINS.iterdir() if p.is_dir()] if not args else args
        failed = []
        for plugin_id in ids:
            plugin_dir = PLUGINS / plugin_id
            if not (plugin_dir / "main.lua").is_file():
                continue
            result = subprocess.run(
                [str(LUA_EXE), str(harness), str(plugin_dir), str(json_lib), str(UTIL_LUA)],
                capture_output=True, text=True, encoding="utf-8", errors="replace",
            )
            ok = result.returncode == 0 and ("SPEC_OK" in result.stdout or "PROMPT_OK" in result.stdout)
            print(f"[{'OK' if ok else 'FAIL'}] {plugin_id}")
            for line in result.stdout.splitlines():
                print("   ", line[:240])
            if not ok:
                failed.append(plugin_id)
                for line in result.stderr.splitlines()[:8]:
                    print("    ERR", line[:240])
        if failed:
            print("失败插件：", ", ".join(failed), file=sys.stderr)
            return 1
        print(f"全部 {len(ids)} 个插件脚本冒烟通过")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
