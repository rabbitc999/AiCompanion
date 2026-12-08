-- 共享模块：高德逆地理编码。由调用方插件的 host_secret_get / host_http / host_kv_* 提供能力，
-- 因此读的是调用方自己的 Key 和缓存，不读取提供方的设置或密钥。

local M = {}

-- 兜底模块有两处可达：导航服务自己用包内 require；跨插件调用时走白名单 require。
local ok_fallback, FALLBACK = pcall(require, 'navigation-service:modules.fallback')
if not ok_fallback then
  ok_fallback, FALLBACK = pcall(require, 'modules.fallback')
end
if not ok_fallback then FALLBACK = nil end

local function urlencode(s)
  s = tostring(s)
  return (s:gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

local function cache_key(lat, lon)
  return 'regeo.' .. tostring(lat) .. ',' .. tostring(lon)
end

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
