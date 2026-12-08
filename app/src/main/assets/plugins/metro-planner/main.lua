-- 地铁路线规划：入口只负责工具契约与参数组装。
-- 图构建/时间口径见 modules/common.lua，Dijkstra 与分段见 modules/routing.lua。

local C = require('modules.common')
local R = require('modules.routing')
-- 共享高德逆地理：清单声明依赖后才能 require；模块读本插件自己的 Key/缓存。
local ok_amap, AMAP = pcall(require, 'navigation-service:modules.amap')
if not ok_amap then AMAP = nil end

local function location_snapshot()
  if type(host_location_json) ~= 'function' then
    local description = host_location()
    return { has_location = description ~= '' and description ~= nil,
      description = description or '' }
  end
  local ok, parsed = pcall(json.decode, host_location_json())
  if ok and type(parsed) == 'table' then return parsed end
  return { has_location = false }
end

local function resolve_station(g, query, nearest, args)
  local raw = tostring(query or '')
  local current_aliases = { ['@me'] = true, ['当前位置'] = true, ['我的位置'] = true,
    ['最近站'] = true, ['最近车站'] = true }
  if current_aliases[raw] or (args and args.use_my_location == true) then
    if nearest then return nearest.name end
    return nil
  end
  if raw == '' then return nil end
  local list = C.candidates(g, raw)
  for _, name in ipairs(list) do if name == raw then return name end end
  return list[1]
end

function spec()
  return json.encode({
    name = 'metro_route',
    description = '用十二城完整地铁网络规划路线，返回换乘分段、方向、站数、距离和估算时间；支持 GPS 最近站定位。',
    parameters = { type = 'object', properties = {
      from = { type = 'string', description = '起点站名；可传 @me/当前位置 表示 GPS 最近站' },
      to = { type = 'string', description = '终点站名' },
      city = { type = 'string', description = '北京/上海/广州/深圳/南京/合肥/天津/徐州/成都/苏州/郑州/重庆，可传拼音或缩写；传「自动」/「auto」时按 GPS 坐标自动识别城市（需开启定位）' },
      use_my_location = { type = 'boolean', description = '把起点设为 GPS 最近站' },
      depart_time = { type = 'string', description = '发车时刻 HH:mm，用于发车间隔与拥挤度' },
      detail = { type = 'boolean', description = '是否返回分段详情' },
    }, required = { 'from', 'to' } },
  })
end

function handle(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  -- 位置快照先取：城市参数为「自动」时按 GPS 坐标识别城市。
  local loc = location_snapshot()
  local city_arg = args.city or host_setting('city')
  local city
  if C.is_auto_city(city_arg) then
    city = C.detect_city(loc)
    if not city then
      return json.encode({ ok = false, city = '', city_auto = true,
        error = '无法自动识别城市：请先在设置里开启定位并刷新，或手动指定城市' })
    end
  else
    city = C.city_key(city_arg)
  end
  local net = C.network(city)
  if not net then
    return json.encode({ ok = false, error = '暂不支持该城市：' .. tostring(city_arg) })
  end
  local g = C.build_graph(net)
  local t = C.travel_time(args)

  local radius = C.number(host_setting('nearest_radius_m'), 3000)
  local nearest = nil
  if loc.has_location and C.number(loc.lat, 0) ~= 0 then
    nearest = C.nearest_station(g, C.number(loc.lat, 0), C.number(loc.lon, 0), radius)
  end
  if nearest and AMAP and host_setting('use_amap_address') == 'true' then
    local row = g.stations[nearest.name]
    if row then
      local address = AMAP.reverse(row[2], row[1], false)
      if address then
        nearest.address = address.address
        nearest.city = address.city
        nearest.district = address.district
        nearest.address_provider = address.provider or '高德'
        nearest.address_attribution = address.attribution or ''
      end
    end
  end

  local from_query = args.from
  if not from_query or from_query == '' then
    if host_setting('use_current_as_start') == 'true' then from_query = '@me' end
  end
  local start = resolve_station(g, from_query, nearest, args)
  local finish = resolve_station(g, args.to, nil, args)
  if not start or not finish then
    local missing = not start and (from_query or '起点') or (args.to or '终点')
    local hints = C.candidates(g, missing)
    local names = {}
    for i = 1, math.min(6, #hints) do names[i] = hints[i] end
    if not start and not nearest and (from_query == '@me' or from_query == '当前位置') then
      return json.encode({ ok = false, city = net.city,
        error = 'App 位置缓存里没有 GPS 坐标，请先在设置里开启定位并刷新' })
    end
    return json.encode({ ok = false, city = net.city,
      error = '未找到站点，试试这些站名：' .. table.concat(names, '、') })
  end

  if start == finish then
    return json.encode({ ok = true, city = net.city, from = start, to = finish,
      minutes = 0, transfers = 0, steps = {}, guide = '两站相同，无需乘坐地铁' })
  end

  local prefer = tostring(args.prefer or host_setting('prefer') or '时间最短')
  local path = R.find_path(g, start, finish, prefer, t)
  if not path then
    return json.encode({ ok = false, city = net.city, error = '两站之间暂不可达' })
  end

  local stats = R.path_stats(g, path, t, C.node_parts(path[1]))
  local transfers = R.count_transfers(g, path)
  local detail = args.detail
  if detail == nil then detail = host_setting('detail') ~= 'false' end
  local steps, guide = {}, ''
  if detail then
    steps = R.get_steps(g, path)
    guide = R.format_guide(steps)
  end

  return json.encode({
    ok = true,
    city = net.city,
    city_auto = C.is_auto_city(city_arg),
    from = start,
    to = finish,
    nearest_station = nearest,
    from_source = (from_query == '@me' or from_query == '当前位置' or
      args.use_my_location == true) and 'gps' or 'name',
    prefer = prefer,
    depart_time = t.time,
    minutes = math.max(1, math.floor(stats.total / 60 + 0.5)),
    transfers = transfers,
    distance_km = C.round(C.path_distance(g, path), 1),
    time_breakdown = {
      train_min = C.round(stats.train / 60, 1),
      transfer_walk_min = C.round(stats.transfer / 60, 1),
      wait_min = C.round(stats.wait / 60, 1),
      dwell_min = C.round(stats.stop / 60, 1),
      entry_min = C.round(stats.entry / 60, 1),
    },
    steps = steps,
    guide = guide,
    data_note = '区间运行时间按 MetroAndroid 功率模型离线预计算；换乘/候车/停站/进站按运营规则估算。',
  })
end
