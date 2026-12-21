-- 我的位置和当地天气：提示词增强插件，位置反查与天气全部在本插件内完成。
--
-- 设计要点（迁移自 Kotlin OfflineGeocoder + WeatherRepository 后）：
-- 1. on_prompt 只读缓存，绝不联网/等定位——发消息卡 8 秒不可接受。
--    位置：用缓存里的 GPS 现算反查（纯计算，data/cities.json + districts.json）；
--    天气：读 on_timer 预先抓好的缓存块。
-- 2. 天气刷新放 on_timer（WorkManager 周期任务，最小 15 分钟）：读 GPS，
--    和上次采样点比较，位移超过 MOVE_KM 或缓存超过 TTL 才重新拉，否则跳过。
--    这样既跟人走，又不会每次都请求 Open-Meteo。
-- 3. 只把城市中心粗坐标发给天气服务，精确 GPS 不出本机（geo.resolve 提供）。
-- 4. 位置、天气各自独立判断：有哪份注入哪份，都没有就不注入，让模型照常回答。

local geo = require('modules.geo')
local weather = require('modules.weather')
local city_weather = require('modules.city_weather')

-- 位移超过这个距离就重新取天气（公里）。人没怎么动就不重复请求。
local MOVE_KM = 5.0
-- 天气缓存有效期（毫秒）：2 小时，和迁移前的 WeatherCachePolicy 一致。
local TTL_MS = 2 * 60 * 60 * 1000

local KV_BLOCK = 'wx_block'
local KV_CITY = 'wx_city'
local KV_AT = 'wx_at'
local KV_LAT = 'wx_lat'
local KV_LON = 'wx_lon'

--- 把输入安全地转换为文本
---@param v any 数值
---@return string 文本
local function text(v)
  if v == nil then return '' end
  return tostring(v)
end

--- 声明工具规格
---@return string 工具规格 JSON
-- 工具入口：city_weather（指定城市天气），实现在 modules/city_weather.lua。
function spec()
  return city_weather.spec()
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json)
  return city_weather.handle(args_json)
end

--- 把输入安全地转换为数值
---@param v any 数值
---@return number 数值
local function num(v)
  if v == nil or v == '' then return nil end
  return tonumber(v)
end

--- 返回当前毫秒时间戳
---@return number 毫秒时间戳
local function now_ms()
  local n = tonumber(host_millis and host_millis() or '')
  return n or 0
end

--- 读取并缓存当前位置快照
---@return table|nil 位置快照或 nil
-- 读宿主位置快照：{ has_location, lat, lon, city, description, ... }。
local function location_snapshot()
  if type(host_location_json) ~= 'function' then
    local d = text(host_location())
    return { has_location = d ~= '' }
  end
  local ok, parsed = pcall(json.decode, host_location_json())
  if ok and type(parsed) == 'table' then return parsed end
  return { has_location = false }
end

--- 向键值缓存写入数据
---@param key string 键名
---@param value any 值
---@return nil 无返回值
local function kv_set(key, value)
  host_kv_set(key, text(value))
end

--- on_timer hook：定时触发时执行周期性任务
---@param timer_id string 定时器标识
---@return string 动作指令 JSON
-- 后台刷新：由 manifest 的 timer 触发。返回 PluginAction（空表即无操作）。
function on_timer(timer_id)
  if timer_id ~= 'weather' then return {} end

  local loc = location_snapshot()
  if not loc.has_location then return {} end
  local lat, lon = num(loc.lat), num(loc.lon)
  if not lat or not lon then return {} end

  local now = now_ms()
  local cached_at = num(host_kv_get(KV_AT)) or 0
  local sample_lat = num(host_kv_get(KV_LAT))
  local sample_lon = num(host_kv_get(KV_LON))

  -- 位移和 TTL 都没到阈值：直接跳过，省一次网络请求。
  if sample_lat and sample_lon and cached_at > 0 then
    local moved = geo.haversine(lat, lon, sample_lat, sample_lon)
    if moved < MOVE_KM and (now - cached_at) < TTL_MS then
      return {}
    end
  end

  -- 用城市中心粗坐标查天气，不把精确 GPS 发给第三方。
  local resolved = geo.resolve(lat, lon)
  if not resolved.found then return {} end
  local snapshot = weather.fetch(resolved.city_lat, resolved.city_lon, resolved.city, now)
  if not snapshot then return {} end

  kv_set(KV_BLOCK, snapshot.block)
  kv_set(KV_CITY, snapshot.city)
  kv_set(KV_AT, now)
  kv_set(KV_LAT, lat)
  kv_set(KV_LON, lon)
  return {}
end

--- on_prompt hook：按上下文决定注入的提示词片段
---@param ctx_json string 上下文 JSON 字符串
---@return string 含 inject_skill/fragment 的 JSON
function on_prompt(ctx_json)
  local parts = {}

  -- 位置：用缓存的 GPS 现算反查（纯计算，不联网）。
  local loc = location_snapshot()
  if loc.has_location then
    local lat, lon = num(loc.lat), num(loc.lon)
    if lat and lon then
      local resolved = geo.resolve(lat, lon)
      if resolved.found and resolved.description ~= '' then
        parts[#parts + 1] = '用户当前所在位置：' .. resolved.description
      end
    elseif text(loc.description) ~= '' then
      -- 没有 GPS 但有宿主给的城市描述（老缓存），退回用它。
      parts[#parts + 1] = '用户当前所在位置：' .. loc.description
    end
  end

  -- 天气：只读 on_timer 抓好的缓存块，TTL 内有效。
  local cached_at = num(host_kv_get(KV_AT)) or 0
  local block = text(host_kv_get(KV_BLOCK))
  if block ~= '' and (now_ms() - cached_at) < TTL_MS then
    parts[#parts + 1] = block
  end

  if #parts == 0 then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  return json.encode({ inject_skill = false, fragment = table.concat(parts, '\n') })
end
