-- 无 Key 逆地理兜底：OpenStreetMap Nominatim 公共 API。
-- 仅在调用方 manifest 声明 network:nominatim.openstreetmap.org 时可用。
--
-- 公共实例来自 donated servers，使用政策要求：
--   1) 绝对不超过 1 请求/秒；2) 带可识别的 User-Agent；3) 标注 © OpenStreetMap contributors；
--   4) 缓存结果；5) 不做周期性 / 批量反查。本模块按这些约束实现，结果按坐标缓存。
-- 政策原文：https://operations.osmfoundation.org/policies/nominatim/

local M = {}

local PROVIDER = 'Nominatim'
local ATTRIBUTION = '© OpenStreetMap contributors (ODbL)'
local USER_AGENT = 'ai-companion/2.0 (location-now fallback; rabbitc)'
local MIN_INTERVAL_MS = 1100

--- 对字符串做 URL 百分号编码
---@param s string 字符串
---@return string 编码后的字符串
local function urlencode(s)
  s = tostring(s)
  return (s:gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

--- 从键值缓存读取数据
---@param key string 键名
---@return string 缓存数据或空串
local function kv_get(key)
  if type(host_kv_get) ~= 'function' then return '' end
  return host_kv_get(key) or ''
end

--- 向键值缓存写入数据
---@param key string 键名
---@param value any 值
---@return nil 无返回值
local function kv_set(key, value)
  if type(host_kv_set) == 'function' then host_kv_set(key, value) end
end

--- 按经纬度生成缓存键
---@param lat number 纬度
---@param lon number 经度
---@return string 缓存键
local function cache_key(lat, lon)
  return 'regeo.fallback.' .. tostring(lat) .. ',' .. tostring(lon)
end

--- 判断当前是否允许发起网络请求
---@return any 处理结果
-- 公共 Nominatim 全局限 1 req/s；按本插件维度记时间戳，避免高频调用被封。
local function allow_request()
  if type(host_millis) ~= 'function' then return true end
  local last = tonumber(kv_get('regeo.fallback.last_ms')) or 0
  local now = tonumber(host_millis()) or 0
  if last > 0 and now - last < MIN_INTERVAL_MS then return false end
  kv_set('regeo.fallback.last_ms', tostring(now))
  return true
end

--- 返回 address 表或 nil, 错误原因；表结构与 modules/amap.lua 一致。
---@param lat number 纬度
---@param lon number 经度
---@param refresh boolean|nil 是否强制刷新缓存
---@return table|nil address 表或 nil, 错误原因
function M.reverse(lat, lon, refresh)
  lat, lon = tonumber(lat), tonumber(lon)
  if not lat or not lon then return nil, '坐标无效' end

  local key = cache_key(lat, lon)
  if not refresh then
    local cached = kv_get(key)
    if cached ~= '' then
      local ok, parsed = pcall(json.decode, cached)
      if ok and type(parsed) == 'table' then return parsed end
    end
  end
  if not allow_request() then return nil, '备用地理服务限流（最多 1 次/秒），请稍后再试' end
  if type(host_http) ~= 'function' then return nil, '宿主未开放网络能力' end

  local url = 'https://nominatim.openstreetmap.org/reverse?format=jsonv2' ..
    '&lat=' .. urlencode(lat) .. '&lon=' .. urlencode(lon) ..
    '&zoom=18&addressdetails=1&accept-language=zh-CN'
  local raw = host_http(json.encode({
    url = url,
    method = 'GET',
    headers = {
      ['User-Agent'] = USER_AGENT,
      ['Accept-Language'] = 'zh-CN',
    },
  }))
  local ok_env, env = pcall(json.decode, raw)
  if not ok_env or type(env) ~= 'table' or not env.ok then
    return nil, tostring(env and env.error or '网络请求失败')
  end
  local ok_body, body = pcall(json.decode, env.body or '')
  if not ok_body or type(body) ~= 'table' then return nil, '备用地理服务返回内容无法解析' end
  if body.error then return nil, tostring(body.error) end

  local addr = type(body.address) == 'table' and body.address or {}
  local result = {
    address = tostring(body.display_name or ''),
    province = tostring(addr.state or addr.state_district or ''),
    city = tostring(addr.city or addr.town or addr.village or addr.county or ''),
    district = tostring(addr.state_district or addr.suburb or addr.borough or ''),
    township = tostring(addr.suburb or addr.neighbourhood or ''),
    provider = PROVIDER,
    attribution = ATTRIBUTION,
  }
  kv_set(key, json.encode(result))
  return result
end

M.name = PROVIDER
M.attribution = ATTRIBUTION
return M
