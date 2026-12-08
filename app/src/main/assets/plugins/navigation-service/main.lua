-- 导航服务：高德路线规划（驾车 / 步行 / 骑行 / 公交）。
-- 单工具插件，走 spec()/handle()；密钥只经 host_secret_get 在 Lua 栈内使用。

local function urlencode(s)
  s = tostring(s)
  return (s:gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

local function amap_endpoint(mode)
  if mode == 'walking' then return 'https://restapi.amap.com/v3/direction/walking' end
  if mode == 'bicycling' then return 'https://restapi.amap.com/v4/direction/bicycling' end
  if mode == 'transit' then return 'https://restapi.amap.com/v3/direction/transit/integrated' end
  return 'https://restapi.amap.com/v3/direction/driving'
end

local function num(v) return tonumber(v) or 0 end

local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

local function enabled(key, default)
  return setting(key, default and 'true' or 'false') == 'true'
end

local function route(args)
  local key = host_secret_get('amap_key')
  if key == '' then
    return json.encode({ ok = false, error = '尚未配置高德 Web 服务 Key' })
  end
  local origin = tostring(args.origin or '')
  local destination = tostring(args.destination or '')
  if origin == '' or destination == '' then
    return json.encode({ ok = false, error = '缺少起点或终点' })
  end
  local mode = tostring(args.mode or setting('default_mode', 'driving'))
  local city = tostring(args.city or setting('default_city', ''))
  local url = amap_endpoint(mode) .. '?key=' .. urlencode(key) ..
      '&origin=' .. urlencode(origin) .. '&destination=' .. urlencode(destination)
  if mode == 'transit' and city ~= '' then url = url .. '&city=' .. urlencode(city) end

  local raw = host_http(json.encode({ url = url, method = 'GET' }))
  local ok_env, env = pcall(json.decode, raw)
  if not ok_env or type(env) ~= 'table' or not env.ok then
    return json.encode({ ok = false, error = tostring(env and env.error or '网络请求失败') })
  end
  local ok_body, body = pcall(json.decode, env.body or '')
  if not ok_body or type(body) ~= 'table' then
    return json.encode({ ok = false, error = '高德返回内容无法解析' })
  end
  if tostring(body.status) ~= '1' then
    return json.encode({ ok = false, error = tostring(body.info or '高德请求失败') })
  end

  local distance, duration, steps = 0, 0, {}
  if mode == 'transit' then
    local transits = body.route and body.route.transits or {}
    local first = transits[1]
    if first then
      distance = num(first.distance)
      duration = num(first.duration)
      local segs = first.segments or {}
      for i = 1, math.min(#segs, 8) do
        local seg = segs[i]
        local bus = seg.bus and seg.bus.buslines or {}
        steps[#steps + 1] = bus[1] and tostring(bus[1].name or bus[1].buscode or '公交') or '步行'
      end
    end
  elseif mode == 'bicycling' then
    local path = body.data and body.data.paths and body.data.paths[1]
    if path then
      distance = num(path.distance)
      duration = num(path.duration)
    end
  else
    local path = body.route and body.route.paths and body.route.paths[1]
    if path then
      distance = num(path.distance)
      duration = num(path.duration)
      if enabled('detail', true) then
        local ss = path.steps or {}
        for i = 1, math.min(#ss, 8) do
          steps[#steps + 1] = tostring(ss[i].instruction or ss[i].road or '路段 ' .. i)
        end
      end
    end
  end

  if enabled('open_in_amap', false) then
    host_open_uri('amapuri://route/plan/?sourceApplication=com.rabbitc.aicompanion' ..
      '&slat=0&slon=0&dname=' .. urlencode(destination))
  end

  return json.encode({
    ok = true,
    mode = mode,
    origin = origin,
    destination = destination,
    distance_km = math.floor(distance / 100) / 10,
    duration_min = math.floor(duration / 60),
    steps = steps,
  })
end

local SPEC = {
  name = 'amap_route',
  brief = '高德驾车/步行/骑行/公交路线，返回距离耗时与路段摘要',
  description = '用高德地图查询驾车、步行、骑行或公交路线，返回距离、耗时和路段摘要。用户说「怎么去」「给我规划路线」时用。',
  parameters = { type = 'object', properties = {
    origin = { type = 'string', description = '起点，经度,纬度 或地名' },
    destination = { type = 'string', description = '终点，经度,纬度 或地名' },
    mode = { type = 'string', description = 'driving/walking/bicycling/transit' },
    city = { type = 'string', description = '公交模式所在城市' }
  }, required = { 'origin', 'destination' } }
}

function spec()
  return json.encode(SPEC)
end

function handle(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  return route(args)
end
