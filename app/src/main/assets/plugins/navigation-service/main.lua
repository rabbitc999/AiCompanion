-- 导航服务：高德路线规划 + 当前位置（App 位置缓存 / 高德逆地理 / 最近地铁站）。
-- 由 amap-route 与 location-now 合并而来；一个插件导出两个工具，走 specs()/handle_tool()。
-- 跨边界数据都是 JSON 字符串；密钥只经 host_secret_get 在 Lua 栈内使用。

local GEO = require('modules.geo')
local AMAP = require('modules.amap')

local station_cache = {}

-- 十二城站点表按城市切分，避免单文件超过 host_read_asset 的 256KB 上限。
local STATION_FILES = {
  ['北京'] = 'beijing', ['上海'] = 'shanghai', ['广州'] = 'guangzhou', ['深圳'] = 'shenzhen',
  ['南京'] = 'nanjing', ['合肥'] = 'hefei', ['天津'] = 'tianjin', ['徐州'] = 'xuzhou',
  ['成都'] = 'chengdu', ['苏州'] = 'suzhou', ['郑州'] = 'zhengzhou', ['重庆'] = 'chongqing',
}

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

local function station_file_key(city)
  local name = tostring(city or '')
  local key = STATION_FILES[name]
  if key then return key end
  -- 位置缓存可能给「北京市 / 海淀区」，按城市名包含关系兜底。
  for city_name, file_key in pairs(STATION_FILES) do
    if name:find(city_name, 1, true) then return file_key end
  end
  return ''
end

local function station_table(city)
  local key = station_file_key(city)
  local cache_key = key == '' and '__all' or key
  if station_cache[cache_key] then return station_cache[cache_key] end

  local files = {}
  if key == '' then
    for _, file_key in pairs(STATION_FILES) do files[#files + 1] = file_key end
  else
    files[1] = key
  end

  local merged = {}
  for _, file_key in ipairs(files) do
    local raw = host_read_asset('data/stations_' .. file_key .. '.json') or '{}'
    local ok, parsed = pcall(json.decode, raw)
    if ok and type(parsed) == 'table' then
      for station, row in pairs(parsed) do merged[station] = row end
    end
  end
  station_cache[cache_key] = merged
  return merged
end

local function location_cache()
  if type(host_location_json) ~= 'function' then
    local text = host_location()
    if text == '' then return { has_location = false } end
    return { has_location = true, description = text, kind = 'cache' }
  end
  local ok, parsed = pcall(json.decode, host_location_json())
  if ok and type(parsed) == 'table' then return parsed end
  return { has_location = false }
end

local function resolve_location(args)
  args = args or {}
  local loc = location_cache()
  local radius = tonumber(setting('nearest_radius_m', '3000')) or 3000
  local result = {
    ok = true,
    has_location = loc.has_location == true,
    location = loc.has_location and tostring(loc.description or '') or setting('fallback', '未获取到位置'),
    source = '缓存',
    city = tostring(loc.city or ''),
    location_kind = tostring(loc.kind or ''),
  }
  if not result.has_location then return result end

  local lat, lon = tonumber(loc.lat), tonumber(loc.lon)
  if lat and lon then
    result.lat, result.lon = lat, lon
    if enabled('use_amap', true) then
      local address, err = AMAP.reverse(lat, lon, args.refresh == true)
      if address then
        result.address = address.address
        result.province, result.city = address.province, address.city
        result.district, result.township = address.district, address.township
        result.provider = address.provider or '高德'
        result.source = result.provider == 'Nominatim' and '备用地址' or '高德逆地理'
        result.attribution = address.attribution or ''
        if address.fallback_reason then result.fallback_reason = address.fallback_reason end
        if address.address ~= '' then result.location = address.address end
      else
        result.geocode_error = err
      end
    end

    local want_nearest = args.include_nearest
    if want_nearest == nil then want_nearest = enabled('nearest_station', true) end
    if want_nearest then
      local city = tostring(loc.city or '')
      local nearest = GEO.nearest(station_table(city), lat, lon, radius, city)
      if nearest then result.nearest_station = nearest end
    end
  end
  if enabled('include_time', true) then result.time = host_now() end
  return result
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

local SPECS = {
  {
    name = 'amap_route',
    brief = '高德驾车/步行/骑行/公交路线，返回距离耗时与路段摘要',
    description = '用高德地图查询驾车、步行、骑行或公交路线，返回距离、耗时和路段摘要。用户说「怎么去」「给我规划路线」时用。',
    parameters = { type = 'object', properties = {
      origin = { type = 'string', description = '起点，经度,纬度 或地名' },
      destination = { type = 'string', description = '终点，经度,纬度 或地名' },
      mode = { type = 'string', description = 'driving/walking/bicycling/transit' },
      city = { type = 'string', description = '公交模式所在城市' }
    }, required = { 'origin', 'destination' } }
  },
  {
    name = 'current_location',
    brief = '获取用户当前位置、逆地理地址与最近地铁站',
    description = '获取用户当前位置：App 位置缓存、高德逆地理地址与最近地铁站；/当前位置 可手动刷新。',
    parameters = { type = 'object', properties = {
      refresh = { type = 'boolean', description = '强制刷新高德逆地理缓存' },
      include_nearest = { type = 'boolean', description = '返回最近地铁站（默认开启）' },
    } }
  },
}

function specs()
  return json.encode(SPECS)
end

function spec()
  return json.encode(SPECS[1])
end

function handle_tool(name, args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  if name == 'amap_route' then return route(args) end
  if name == 'current_location' then return json.encode(resolve_location(args)) end
  return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
end

function handle(args_json)
  return handle_tool('amap_route', args_json)
end

local function describe(result)
  local parts = {}
  parts[#parts + 1] = result.location
  if result.address and result.address ~= '' then
    parts[#parts + 1] = result.source .. '：' .. result.location
  end
  local nearest = result.nearest_station
  if nearest then
    local within = nearest.within_radius and '内' or '外'
    parts[#parts + 1] = '最近地铁：' .. nearest.name .. '（' .. nearest.distance_m .. '米，半径' .. within .. '）'
  end
  if not result.has_location then parts[#parts + 1] = '请先在设置里开启定位' end
  return table.concat(parts, '；')
end

function on_command(command, args_json)
  local name = tostring(command or '')
  if name ~= '当前位置' and name ~= 'location' then
    return json.encode({ name = 'none' })
  end
  local ok, parsed = pcall(json.decode, args_json or '{}')
  local args = ok and type(parsed) == 'table' and parsed or {}
  local text = tostring(args.args or '')
  local refresh = text:find('刷新', 1, true) or text:find('refresh', 1, true)
  local result = resolve_location({ refresh = refresh ~= nil })
  return json.encode({ name = 'notify', message = describe(result):sub(1, 120) })
end

function on_prompt(ctx_json)
  if not enabled('inject', false) then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  local result = resolve_location({})
  if not result.has_location then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  local inject_source = setting('inject_source', '自动')
  local line
  if inject_source ~= '缓存' and result.address and result.address ~= '' then
    line = '用户当前位置（' .. result.source .. '）：' .. result.location
  else
    line = '用户当前位置（App 缓存）：' .. result.location
  end
  if result.nearest_station then
    line = line .. '；最近地铁站：' .. result.nearest_station.name ..
      '（约' .. result.nearest_station.distance_m .. '米）'
  end
  return json.encode({
    inject_skill = false,
    fragment = setting('hint', '位置信息：') .. line .. '。',
  })
end
