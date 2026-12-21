-- 导航服务：高德路线（驾车 / 步行 / 骑行 / 公交）+ 十六城地铁规划与信息查询。
-- 单工具老契约 spec()/handle() 仍是 amap_route；specs()/handle_tool() 导出全部三个工具。
-- 密钥只经 host_secret_get 在 Lua 栈内使用，不写日志、不进 prompt。
-- 地铁图构建/时间口径见 modules/common.lua，Dijkstra 与分段见 modules/routing.lua。
-- 地铁信息只读紧凑数据里的 info/open/headway/crowd，输出纯文本，刻意不含任何链接。

local C = require('modules.common')
local R = require('modules.routing')
-- 逆地理模块已与入口同插件，直接包内 require；它读本插件自己的 Key 与缓存。
local ok_amap, AMAP = pcall(require, 'modules.amap')
if not ok_amap then AMAP = nil end

--- 对字符串做 URL 百分号编码
---@param s string 字符串
---@return string 编码后的字符串
-- ---------- 通用 ----------
local function urlencode(s)
  s = tostring(s)
  return (s:gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

--- 把输入安全地转换为数值
---@param v any 数值
---@return number 数值
local function num(v) return tonumber(v) or 0 end

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

--- 判断某项设置是否开启
---@param key string 键名
---@param default any 默认值
---@return boolean 是否开启
local function enabled(key, default)
  return setting(key, default and 'true' or 'false') == 'true'
end

--- 读取并缓存当前位置快照
---@return table|nil 位置快照或 nil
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

--- 在地铁网络中解析站点
---@param g table 图
---@param query string 查询内容
---@param nearest table 最近站点信息
---@param args table 参数表
---@return table|nil 站点信息或 nil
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

--- 从参数或定位中解析城市
---@param args table 参数表
---@param loc any 位置
---@return string|nil 城市名或 nil
-- 城市解析：route 与 info 共用；返回 city, error, auto。
local function resolve_city(args, loc)
  local city_arg = args.city or host_setting('city')
  if C.is_auto_city(city_arg) then
    local city = C.detect_city(loc)
    if not city then
      return nil, '无法自动识别城市：请先在设置里开启定位并刷新，或手动指定城市', true
    end
    return city, nil, true
  end
  return C.city_key(city_arg), nil, false
end

--- 按出行方式构造高德 API 端点
---@param mode string 出行方式
---@return any 处理结果
-- ---------- 工具 1：高德路线规划 ----------
local function amap_endpoint(mode)
  if mode == 'walking' then return 'https://restapi.amap.com/v3/direction/walking' end
  if mode == 'bicycling' then return 'https://restapi.amap.com/v4/direction/bicycling' end
  if mode == 'transit' then return 'https://restapi.amap.com/v3/direction/transit/integrated' end
  return 'https://restapi.amap.com/v3/direction/driving'
end

local AMAP_SPEC = {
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

--- 调用高德路线规划接口
---@param args table 参数表
---@return any 处理结果
local function route_amap(args)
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

--- 按出行方式分发到高德路线接口
---@param args_json string 参数 JSON 字符串
---@return any 处理结果
local function dispatch_amap(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  return route_amap(args)
end

-- ---------- 工具 2：地铁路线规划 ----------
local ROUTE_SPEC = {
  name = 'metro_route',
  description = '用十六城完整地铁网络规划路线，返回换乘分段、方向、站数、距离和估算时间；支持 GPS 最近站定位。',
  parameters = { type = 'object', properties = {
    from = { type = 'string', description = '起点站名；可传 @me/当前位置 表示 GPS 最近站' },
    to = { type = 'string', description = '终点站名' },
    city = { type = 'string', description = '北京/上海/广州/深圳/南京/合肥/天津/徐州/成都/苏州/郑州/重庆/杭州/武汉/西安/哈尔滨，可传拼音或缩写；传「自动」/「auto」时按 GPS 坐标自动识别城市（需开启定位）' },
    use_my_location = { type = 'boolean', description = '把起点设为 GPS 最近站' },
    depart_time = { type = 'string', description = '发车时刻 HH:mm，用于发车间隔与拥挤度' },
    detail = { type = 'boolean', description = '是否返回分段详情' },
  }, required = { 'from', 'to' } },
}

--- 用地铁网络规划路线
---@param args_json string 参数 JSON 字符串
---@return any 处理结果
local function route_metro(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  local loc = location_snapshot()
  local city, city_err, auto = resolve_city(args, loc)
  if not city then
    return json.encode({ ok = false, city = '', city_auto = true, error = city_err })
  end
  local net = C.network(city)
  if not net then
    return json.encode({ ok = false, error = '暂不支持该城市：' .. tostring(args.city or host_setting('city')) })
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
    city_auto = auto,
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

-- ---------- 工具 3：地铁信息查询（纯文本，无链接） ----------
local INFO_SPEC = {
  name = 'metro_info',
  description = '查询地铁信息：站点经过哪些线路、是否换乘；线路编组/最高时速/开通年份/运营公司/首末班车/站数/发车间隔/拥挤时段；或整张线网概览。只给文字数据，不含网页链接。',
  parameters = { type = 'object', properties = {
    city = { type = 'string', description = '城市，可传中文/拼音/缩写；「自动」按 GPS 识别' },
    kind = { type = 'string', description = 'station=查站点 / line=查线路 / network=线网概览；默认 auto 自动判断', enum = { 'auto', 'station', 'line', 'network' } },
    query = { type = 'string', description = '站名（如 客村）或线路名（如 13号线 / G13）；kind=network 时可留空' },
  }, required = {} },
}

--- 把星期位掩码格式化为文本
---@param days number 星期掩码
---@return any 处理结果
local function day_text(days)
  if not days or days == '' then return '每天' end
  local has_weekday = days:find('mon', 1, true) ~= nil
  local has_weekend = days:find('sat', 1, true) ~= nil
  if has_weekday and has_weekend then return '每天' end
  if has_weekend then return '周末' end
  if has_weekday then return '工作日' end
  return days
end

--- 把秒数格式化为可读的间隔文本
---@param seconds number 秒数
---@return any 处理结果
local function interval_text(seconds)
  local sec = C.number(seconds, 0)
  if sec <= 0 then return '' end
  if sec < 60 then return sec .. ' 秒' end
  return C.round(sec / 60, 1) .. ' 分钟'
end

--- 按名称或关键词查找线路 ID
---@param g table 图
---@param query string 查询内容
---@return any 查询结果，失败返回 nil
local function find_line_id(g, query)
  local q = tostring(query or '')
  if q == '' then return nil end
  if g.info[q] then return q end
  for id, inf in pairs(g.info) do
    if inf.name == q then return id end
  end
  local digits = q:match('(%d+)')
  if digits then
    for id, inf in pairs(g.info) do
      if tostring(inf.name):find(digits .. '号线', 1, true) then return id end
    end
  end
  for id, inf in pairs(g.info) do
    if tostring(inf.name):find(q, 1, true) then return id end
  end
  return nil
end

--- 查询线路详情
---@param g table 图
---@param line_id string 线路标识
---@return table|any 处理结果
-- 线路详情：结构化 + 自然语言摘要，字段全部来自紧凑数据，无链接。
local function line_detail(g, line_id)
  local inf = g.info[line_id] or {}
  local name = inf.name or line_id
  local terminals, max_stations = {}, 0
  for _, d in pairs(g.dirs) do
    if d.line == line_id then
      local st = d.stations or {}
      local first = st[1] and st[1][1] or '?'
      local last = st[#st] and st[#st][1] or '?'
      terminals[#terminals + 1] = first .. '—' .. last
      if #st > max_stations then max_stations = #st end
    end
  end
  table.sort(terminals)
  local headway, crowd = {}, {}
  for _, row in ipairs(g.headway) do
    if row[1] == line_id then
      headway[#headway + 1] = { from = row[2], to = row[3], days = day_text(row[4]),
        interval = interval_text(row[5]) }
    end
  end
  for _, row in ipairs(g.crowd) do
    local lid = tostring(row[1]):match('^([^|]+)')
    if lid == line_id then
      crowd[#crowd + 1] = { from = row[2], to = row[3], days = day_text(row[4]),
        factor = C.number(row[5], 1) }
    end
  end
  local open = inf.open or { '', '' }
  local parts = {}
  parts[#parts + 1] = name .. '（' .. line_id .. '）'
  if inf.formation and inf.formation ~= '' then parts[#parts + 1] = '编组 ' .. inf.formation end
  if C.number(inf.speed, 0) > 0 then parts[#parts + 1] = '最高时速 ' .. inf.speed .. ' km/h' end
  if C.number(inf.year, 0) > 0 then parts[#parts + 1] = inf.year .. ' 年开通' end
  if inf.op and inf.op ~= '' then parts[#parts + 1] = '由' .. inf.op .. '运营' end
  if open[1] and open[1] ~= '' then
    parts[#parts + 1] = '运营时间 ' .. open[1] .. '—' .. open[2]
  end
  if max_stations > 0 then parts[#parts + 1] = '共 ' .. max_stations .. ' 站' end
  if #terminals > 0 then parts[#parts + 1] = '交路：' .. table.concat(terminals, '；') end
  local text = table.concat(parts, '；') .. '。'
  if #headway > 0 then
    local seg = {}
    for _, h in ipairs(headway) do
      seg[#seg + 1] = h.days .. ' ' .. h.from .. '—' .. h.to .. ' 约 ' .. h.interval
    end
    text = text .. ' 发车间隔：' .. table.concat(seg, '；') .. '。'
  end
  if #crowd > 0 then
    local seg = {}
    for _, c in ipairs(crowd) do
      seg[#seg + 1] = c.days .. ' ' .. c.from .. '—' .. c.to .. ' 拥挤系数 ' .. C.round(c.factor, 2)
    end
    text = text .. ' 拥挤时段：' .. table.concat(seg, '；') .. '。'
  end
  return {
    id = line_id, name = name, formation = inf.formation or '', speed = C.number(inf.speed, 0),
    year = C.number(inf.year, 0), operator = inf.op or '', open = { open[1] or '', open[2] or '' },
    station_count = max_stations, terminals = terminals, headway = headway, crowd = crowd,
    text = text,
  }
end

--- 查询站点详情
---@param g table 图
---@param station string 站点
---@return table|any 处理结果
local function station_detail(g, station)
  local seen, lines = {}, {}
  for _, key in ipairs(g.stationLines[station] or {}) do
    local lid = C.dir_parts(key)
    if lid and not seen[lid] and g.info[lid] then
      seen[lid] = true
      lines[#lines + 1] = lid
    end
  end
  table.sort(lines)
  local brief = {}
  for _, lid in ipairs(lines) do
    local inf = g.info[lid]
    brief[#brief + 1] = inf.name .. '（' .. (inf.formation ~= '' and inf.formation .. ' 编组' or lid) .. '）'
  end
  local is_transfer = #lines > 1
  local text = station .. '：途经 ' .. (#brief > 0 and table.concat(brief, '、') or '未知线路')
  text = text .. (is_transfer and '，可换乘。' or '。')
  return {
    name = station, lines = lines, line_names = brief, transfer = is_transfer, text = text,
  }
end

--- 查询地铁线路或站点信息
---@param args_json string 参数 JSON 字符串
---@return any 处理结果
local function info(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  local loc = location_snapshot()
  local city, city_err = resolve_city(args, loc)
  if not city then
    return json.encode({ ok = false, city = '', city_auto = true, error = city_err })
  end
  local net = C.network(city)
  if not net then
    return json.encode({ ok = false, error = '暂不支持该城市：' .. tostring(args.city or host_setting('city')) })
  end
  local g = C.build_graph(net)
  local kind = tostring(args.kind or 'auto')
  local query = tostring(args.query or '')

  if kind == 'auto' then
    if query == '' then kind = 'network'
    elseif find_line_id(g, query) then kind = 'line'
    else kind = 'station' end
  end

  if kind == 'line' then
    local line_id = find_line_id(g, query)
    if not line_id then
      return json.encode({ ok = false, city = net.city, kind = 'line',
        error = '未找到线路：' .. query .. '。可说「网络概览」看全部线路。' })
    end
    local detail = line_detail(g, line_id)
    detail.ok = true
    detail.city = net.city
    detail.kind = 'line'
    return json.encode(detail)
  end

  if kind == 'station' then
    if query == '' then
      return json.encode({ ok = false, city = net.city, kind = 'station',
        error = '请给出站名，例如 客村。' })
    end
    local list = C.candidates(g, query)
    local station = nil
    for _, name in ipairs(list) do if name == query then station = name break end end
    station = station or list[1]
    if not station then
      return json.encode({ ok = false, city = net.city, kind = 'station',
        error = '未找到站点：' .. query .. '。可说「网络概览」或换个站名。' })
    end
    local detail = station_detail(g, station)
    detail.ok = true
    detail.city = net.city
    detail.kind = 'station'
    return json.encode(detail)
  end

  -- network：整张线网概览（线路名 + 编组），不含链接。
  local ids = {}
  for id, _ in pairs(g.info) do ids[#ids + 1] = id end
  table.sort(ids)
  local brief = {}
  for _, id in ipairs(ids) do
    local inf = g.info[id]
    brief[#brief + 1] = inf.name .. '（' .. (inf.formation ~= '' and inf.formation .. ' 编组' or id) .. '）'
  end
  return json.encode({
    ok = true, city = net.city, kind = 'network', line_count = #ids,
    lines = brief,
    text = net.city .. '地铁现有 ' .. #ids .. ' 条线路：' .. table.concat(brief, '、') .. '。',
  })
end

--- 声明工具规格
---@return string 工具规格 JSON
-- ---------- 入口：老单工具契约 + 多工具分发 ----------
function spec() return json.encode(AMAP_SPEC) end
--- 声明本插件提供的全部工具规格 JSON 数组
---@return string 工具规格 JSON 数组
function specs() return json.encode({ AMAP_SPEC, ROUTE_SPEC, INFO_SPEC }) end
--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return dispatch_amap(args_json) end
--- 按工具名分发到对应处理函数
---@param name string 名称
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle_tool(name, args_json)
  if name == 'amap_route' then return dispatch_amap(args_json) end
  if name == 'metro_info' then return info(args_json) end
  return route_metro(args_json)
end
