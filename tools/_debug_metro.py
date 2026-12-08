import re, pathlib, tempfile, subprocess
root = pathlib.Path("D:/Desktop/Workspace/ai-companion")
lib = re.search(r'SOURCE:\s*String\s*=\s*"""(.*?)"""', (root / "app/src/main/java/com/rabbitc/aicompanion/core/plugin/LuaJsonLib.kt").read_text(encoding="utf-8"), re.S).group(1)
tmp = pathlib.Path(tempfile.gettempdir()) / "metro_debug2"
tmp.mkdir(exist_ok=True)
(tmp / "json_lib.lua").write_text(lib, encoding="utf-8")
lua = r"""
local plugin_dir, json_lib = ...
dofile(json_lib)
local settings = { city = '北京', prefer = '时间最短', detail = 'true' }
function host_setting(k) return settings[k] or '' end
function host_today() return '2026-12-08' end
function host_time() return '23:00:00' end
function host_location_json() return '{\"has_location\":false}' end
function host_location() return '' end
function host_log(s) end
function host_read_asset(rel)
  local f = io.open(plugin_dir .. '/' .. rel, 'r')
  if not f then return nil end
  local s = f:read('*a'); f:close(); return s
end
local src = io.open(plugin_dir .. '/main.lua'):read('*a')
src = src:gsub('local steps = {}', 'local steps = {}; __raw = raw', 1)
src = src:gsub('for idx, seg in ipairs%(raw%) do', 'for idx, seg in ipairs(raw) do print("LOOP", idx, #seg.stations)', 1)
src = src:gsub('steps%[#steps %+ 1%] = {', 'print("ADDSTEP"); steps[#steps + 1] = {')
src = src:gsub('for _, step in ipairs%(steps%) do', 'for _, step in ipairs(steps) do print("MERGELOOP", step.kind)', 1)
src = src:gsub('local merged = {}', 'print("BEFORE", #steps); local merged = {}', 1)
src = src:gsub('return merged', 'print("MERGED", #merged); return merged')
src = src .. '\n__network=network __build=build_graph __node=node __edge=edge_cost __dijkstra=dijkstra __travel=travel_time __weights=weights_for __find=find_path __get_steps=get_steps\n'
assert(load(src))()
local net = __network('北京')
local g = __build(net)
local t = __travel({})
for _, line in ipairs({'B2','B4','B13','B18','B1'}) do
  print('SPECIAL', line, tostring(g.lineSpecial[line]))
end
local starts = g.stationLines['西直门']
print('starts', #starts)
for i = 1, math.min(3, #starts) do
  local id = __node(starts[i], '西直门')
  print('NODE', id, 'edges', #(g.adj[id] or {}))
  for j = 1, math.min(4, #(g.adj[id] or {})) do
    local e = g.adj[id][j]
    local cost = __edge(g, id, e.node, __weights('时间最短'), t, true)
    local fd, fs = id:match('^(.*)|([^|]+)$')
    local _, _, _ = nil, nil, nil
    local td, ts = e.node:match('^(.*)|([^|]+)$')
    local dr = g.lineDist[fd]
    print('  ->', e.node, 'kind', e.kind, 'cost', cost, 'dist?', dr and dr[fs] and dr[fs][ts], 'run?', g.run[fd] and g.run[fd][fs] and g.run[fd][fs][ts])
  end
end
local path = __find(g, '西直门', '国贸', '时间最短', t)
print('PATH', path and #path)
for i, id in ipairs(path) do
  local d, s = id:match('^(.*)|([^|]+)$')
  print(' NODE', i, d, s)
end
local raw = {}
local curdir, curst = nil, {}
for _, id in ipairs(path) do
  local d, s = id:match('^(.*)|([^|]+)$')
  if d ~= curdir and curdir then
    raw[#raw + 1] = { dir = curdir, stations = curst }
    curdir, curst = d, {}
  end
  curdir = d
  curst[#curst + 1] = s
end
if curdir then raw[#raw + 1] = { dir = curdir, stations = curst } end
print('RAW', #raw)
for i, seg in ipairs(raw) do print(' SEG', i, seg.dir, #seg.stations) end
local steps = __get_steps(g, path)
print('INTERNAL_RAW', __raw and #__raw)
print('STEPS', #steps)
for i, step in ipairs(steps) do
  local ok, encoded = pcall(json.encode, step)
  print(' STEP', i, ok and encoded or 'ENCODE_FAIL')
  if not ok then
    for k, v in pairs(step) do print('   KEY', type(k), tostring(k), type(v)) end
  end
end
"""
(tmp / "debug.lua").write_text(lua, encoding="utf-8")
exe = root / "third_party/LUA-HAL/build-jni/lua.exe"
r = subprocess.run([str(exe), str(tmp / "debug.lua"), str(root / "app/src/main/assets/plugins/metro-planner"), str(tmp / "json_lib.lua")], capture_output=True, text=True, encoding="utf-8", errors="replace")
print(r.stdout)
print("STDERR", r.stderr)
