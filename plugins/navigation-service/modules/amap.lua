-- 逆地理模块：高德优先，未配置 Key 或请求失败时降级到无 Key 的 Nominatim。
-- 密钥与缓存都读本插件自己的 host_secret_get / host_http / host_kv_*，不写日志。

local M = {}

-- 兜底模块与入口同插件，直接包内 require；加载失败时上层按「无兜底」处理。
local ok_fallback, FALLBACK = pcall(require, 'modules.fallback')
if not ok_fallback then FALLBACK = nil end

--- 对字符串做 URL 百分号编码
---@param s string 字符串
---@return string 编码后的字符串
local function urlencode(s)
  s = tostring(s)
  return (s:gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

--- 按经纬度生成缓存键
---@param lat number 纬度
---@param lon number 经度
---@return string 缓存键
local function cache_key(lat, lon)
  return 'regeo.' .. tostring(lat) .. ',' .. tostring(lon)
end

--- 离线兜底路线规划
---@param lat number 纬度
---@param lon number 经度
---@param refresh boolean 是否强制刷新
---@param reason any 原因
---@return any 处理结果
-- 高德失败或未配置 Key 时走无 Key 备用服务。备用结果带上失败原因，便于上层说明来源。
local function fallback(lat, lon, refresh, reason)
  if not FALLBACK or host_setting('use_fallback') == 'false' then return nil, reason end
  local address, err = FALLBACK.reverse(lat, lon, refresh)
  if address then
    address.fallback_reason = reason
    return address
  end
  return nil, reason .. (err and ('；备用失败：' .. err) or '')
end

--- 返回 address 表或 nil, 错误原因。高德优先，失败后自动降级。
---@param lat number 纬度
---@param lon number 经度
---@param refresh boolean|nil 是否强制刷新缓存
---@return table|nil address 表或 nil, 错误原因
function M.reverse(lat, lon, refresh)
  lat, lon = tonumber(lat), tonumber(lon)
  if not lat or not lon then return nil, '坐标无效' end

  local key = host_secret_get('amap_key')
  if key == '' then
    return fallback(lat, lon, refresh, '尚未配置高德 Web 服务 Key')
  end

  local key_name = cache_key(lat, lon)
  if refresh and type(host_kv_set) == 'function' then host_kv_set(key_name, '') end
  if type(host_kv_get) == 'function' then
    local cached = host_kv_get(key_name)
    if cached ~= '' then
      local ok, parsed = pcall(json.decode, cached)
      if ok and type(parsed) == 'table' then return parsed end
    end
  end

  local url = 'https://restapi.amap.com/v3/geocode/regeo?key=' .. urlencode(key) ..
    '&location=' .. urlencode(tostring(lon) .. ',' .. tostring(lat)) .. '&extensions=base'
  local raw = host_http(json.encode({ url = url, method = 'GET' }))
  local ok_env, env = pcall(json.decode, raw)
  if not ok_env or type(env) ~= 'table' or not env.ok then
    return fallback(lat, lon, refresh, tostring(env and env.error or '网络请求失败'))
  end
  local ok_body, body = pcall(json.decode, env.body or '')
  if not ok_body or type(body) ~= 'table' then
    return fallback(lat, lon, refresh, '高德返回内容无法解析')
  end
  if tostring(body.status) ~= '1' then
    return fallback(lat, lon, refresh, tostring(body.info or '高德请求失败'))
  end

  local regeo = body.regeocode or {}
  local component = regeo.addressComponent or {}
  local result = {
    address = tostring(regeo.formatted_address or ''),
    province = tostring(component.province or ''),
    city = tostring(component.city or ''),
    district = tostring(component.district or ''),
    township = tostring(component.township or ''),
    provider = '高德',
    attribution = '高德地图',
  }
  if type(host_kv_set) == 'function' then host_kv_set(key_name, json.encode(result)) end
  return result
end

return M
