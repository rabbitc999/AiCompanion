-- 地铁规划公共层：城市数据加载、方向键图、时间口径、堆、地理与站名解析。
-- 本文件只依赖宿主全局 host_* 与 json；不直接暴露工具钩子。

local M = {}

local CITY_ALIASES = {
  ['北京'] = '北京', ['beijing'] = '北京', ['bj'] = '北京',
  ['上海'] = '上海', ['shanghai'] = '上海', ['sh'] = '上海',
  ['广州'] = '广州', ['guangzhou'] = '广州', ['gz'] = '广州',
  ['深圳'] = '深圳', ['shenzhen'] = '深圳', ['sz'] = '深圳',
  ['南京'] = '南京', ['nanjing'] = '南京', ['nj'] = '南京',
  ['合肥'] = '合肥', ['hefei'] = '合肥', ['hf'] = '合肥',
  ['天津'] = '天津', ['tianjin'] = '天津', ['tj'] = '天津',
  ['徐州'] = '徐州', ['xuzhou'] = '徐州', ['xz'] = '徐州',
  ['成都'] = '成都', ['chengdu'] = '成都', ['cd'] = '成都',
  ['苏州'] = '苏州', ['suzhou'] = '苏州', ['sz'] = '苏州',
  ['郑州'] = '郑州', ['zhengzhou'] = '郑州', ['zz'] = '郑州',
  ['重庆'] = '重庆', ['chongqing'] = '重庆', ['cq'] = '重庆',
  ['杭州'] = '杭州', ['hangzhou'] = '杭州', ['hz'] = '杭州',
  ['武汉'] = '武汉', ['wuhan'] = '武汉', ['wh'] = '武汉',
  ['西安'] = '西安', ['xian'] = '西安', ['xa'] = '西安',
  ['哈尔滨'] = '哈尔滨', ['haerbin'] = '哈尔滨', ['harbin'] = '哈尔滨', ['heb'] = '哈尔滨',
}
-- 苏州与深圳都缩写 sz：完整拼音优先，单独 sz 归深圳，苏州请用「苏州 / suzhou」。
CITY_ALIASES['sz'] = '深圳'
local CITY_FILES = {
  ['北京'] = 'beijing', ['上海'] = 'shanghai', ['广州'] = 'guangzhou', ['深圳'] = 'shenzhen',
  ['南京'] = 'nanjing', ['合肥'] = 'hefei', ['天津'] = 'tianjin', ['徐州'] = 'xuzhou',
  ['成都'] = 'chengdu', ['苏州'] = 'suzhou', ['郑州'] = 'zhengzhou', ['重庆'] = 'chongqing',
  ['杭州'] = 'hangzhou', ['武汉'] = 'wuhan', ['西安'] = 'xian', ['哈尔滨'] = 'haerbin',
}

local net_cache, graph_cache = {}, {}

--- 把城市名规范化为键
---@param value any 值
---@return string 城市键
function M.city_key(value)
  local raw = tostring(value or '')
  return CITY_ALIASES[raw:lower()] or CITY_ALIASES[raw] or raw
end

--- 把输入安全转换为数值
---@param value any 值
---@param fallback any 缺省值
---@return number 数值
function M.number(value, fallback)
  local n = tonumber(value)
  return n or fallback
end

--- 按指定小数位四舍五入
---@param value any 值
---@param digits number 小数位数
---@return number 舍入后的数值
function M.round(value, digits)
  local mul = 10 ^ (digits or 0)
  return math.floor(value * mul + 0.5) / mul
end

--- 返回指定城市的地铁网络
---@param city string 城市名
---@return table|nil 线路网络或 nil
function M.network(city)
  local file = CITY_FILES[city]
  if not file then return nil end
  if net_cache[file] ~= nil then return net_cache[file] or nil end
  local raw = host_read_asset('data/' .. file .. '.json')
  if not raw then net_cache[file] = false; return nil end
  local ok, parsed = pcall(json.decode, raw)
  local net = ok and type(parsed) == 'table' and parsed or false
  net_cache[file] = net
  return net or nil
end

--- 拆分方向键为两个方向分量
---@param key string 键名
---@return any 处理结果
local function dir_parts(key)
  local line, start_, end_ = tostring(key or ''):match('^([^|]+)|([^|]+)|(.+)$')
  return line, start_, end_
end
--- 拆分站点标识
---@param node string 节点
---@return any 处理结果
local function node_parts(node)
  return tostring(node or ''):match('^(.*)|([^|]+)$')
end
--- 构造站点节点
---@param dir string 方向
---@param station string 站点
---@return any 处理结果
local function node(dir, station) return dir .. '|' .. station end
--- 生成虚拟按键标识
---@param a any 对象 A
---@param b any 对象 B
---@return any 处理结果
local function virtual_key(a, b)
  return a < b and (a .. '|' .. b) or (b .. '|' .. a)
end
--- 向列表追加元素，已存在则不重复添加
---@param list table 列表
---@param value any 值
---@return table 更新后的列表
local function add_unique(list, value)
  for _, item in ipairs(list) do if item == value then return end end
  list[#list + 1] = value
end
--- 设置成对方向的映射值
---@param tbl table 数据表
---@param dir string 方向
---@param from string|table 起点
---@param to string|table 终点
---@param value any 值
---@return nil 无返回值
local function set_pair(tbl, dir, from, to, value)
  tbl[dir] = tbl[dir] or {}
  tbl[dir][from] = tbl[dir][from] or {}
  tbl[dir][from][to] = value
end
--- 安全读取嵌套表字段
---@param tbl table 数据表
---@param a any 对象 A
---@param b any 对象 B
---@return any 查询结果，失败返回 nil
local function get_nested(tbl, a, b)
  return tbl[a] and tbl[a][b] or nil
end
--- 向邻接表添加一条边
---@param adj table 邻接表
---@param from string|table 起点
---@param to string|table 终点
---@param kind string 类型
---@return nil 无返回值
local function add_edge(adj, from, to, kind)
  adj[from] = adj[from] or {}
  adj[from][#adj[from] + 1] = { node = to, kind = kind }
end

M.dir_parts = dir_parts
M.node_parts = node_parts
M.node = node
M.virtual_key = virtual_key
M.add_unique = add_unique
M.get_nested = get_nested

--- 构建站点图
---@param net table 线路网络
---@return table 站点图
function M.build_graph(net)
  if graph_cache[net.city] then return graph_cache[net.city] end
  local g = {
    city = net.city, op = net.op or {}, adj = {}, lineDist = {}, run = {},
    dirStations = {}, stationLines = {}, dwell = {}, lineSpecial = {}, lineNames = {},
    dirType = {}, transfers = net.transfers or {}, transferTimes = net.transfer_times or {},
    virtual = {}, headway = net.headway or {}, crowd = net.crowd or {}, stations = net.stations or {},
    info = net.info or {}, dirs = net.dirs or {},
  }
  for id, info in pairs(net.lines or {}) do
    g.lineNames[id] = info[1]
    g.lineSpecial[id] = info[6] == 1
  end

  for key, d in pairs(net.dirs or {}) do
    local names, prev = {}, nil
    for _, row in ipairs(d.stations) do
      local station, dist, dwell_sec, run_sec = row[1], row[2], row[3], row[4]
      names[#names + 1] = station
      g.stationLines[station] = g.stationLines[station] or {}
      add_unique(g.stationLines[station], key)
      if dwell_sec and dwell_sec > 0 then g.dwell[node(key, station)] = dwell_sec end
      if prev then
        set_pair(g.lineDist, key, prev, station, dist)
        set_pair(g.lineDist, key, station, prev, dist)
        set_pair(g.run, key, prev, station, run_sec)
        set_pair(g.run, key, station, prev, run_sec)
        add_edge(g.adj, node(key, prev), node(key, station), 0)
      end
      prev = station
    end
    g.dirStations[key] = names
    g.dirType[key] = d.type or ''
    if d.loop == 1 and #names > 1 and d.close then
      local first, last = names[1], names[#names]
      set_pair(g.lineDist, key, last, first, d.close[1])
      set_pair(g.lineDist, key, first, last, d.close[1])
      set_pair(g.run, key, last, first, d.close[2])
      set_pair(g.run, key, first, last, d.close[2])
      add_edge(g.adj, node(key, last), node(key, first), 0)
    end
  end

  for station, row in pairs(g.stations) do
    g.stationLines[station] = g.stationLines[station] or {}
    for _, entry in ipairs(row[3] or {}) do
      local key = entry[1] .. '|' .. entry[2] .. '|' .. entry[3]
      if g.dirStations[key] then add_unique(g.stationLines[station], key) end
    end
  end

  -- 反向漏写距离兜底，避免 A→B 可走、B→A 不可走。
  for key, names in pairs(g.dirStations) do
    local line, start_, end_ = dir_parts(key)
    local reverse = line .. '|' .. end_ .. '|' .. start_
    if reverse ~= key then
      for i = 1, #names - 1 do
        local a, b = names[i], names[i + 1]
        if not get_nested(g.lineDist, key, a) then
          local reverse_map = get_nested(g.lineDist, reverse, b)
          if reverse_map and reverse_map[a] and reverse_map[a] > 0 then
            set_pair(g.lineDist, key, a, b, reverse_map[a])
            set_pair(g.lineDist, key, b, a, reverse_map[a])
            local reverse_run = get_nested(g.run, reverse, b)
            if reverse_run and reverse_run[a] then
              set_pair(g.run, key, a, b, reverse_run[a])
              set_pair(g.run, key, b, a, reverse_run[a])
            end
          end
        end
      end
    end
  end

  for station, keys in pairs(g.stationLines) do
    for i = 1, #keys do
      for j = i + 1, #keys do
        local a, b = node(keys[i], station), node(keys[j], station)
        add_edge(g.adj, a, b, 1)
        add_edge(g.adj, b, a, 1)
      end
    end
  end

  for _, vt in ipairs(net.virtual or {}) do
    local a, b, seconds = vt[1], vt[2], vt[3]
    local keys_a, keys_b = g.stationLines[a], g.stationLines[b]
    if keys_a and keys_b and seconds and seconds > 0 then
      g.virtual[virtual_key(a, b)] = seconds
      for _, da in ipairs(keys_a) do
        for _, db in ipairs(keys_b) do
          add_edge(g.adj, node(da, a), node(db, b), 2)
          add_edge(g.adj, node(db, b), node(da, a), 2)
        end
      end
    end
  end

  graph_cache[net.city] = g
  return g
end

-- ---------- 时间口径 ----------
local DAY_ABBR = { [0] = 'sat', [1] = 'sun', [2] = 'mon', [3] = 'tue',
  [4] = 'wed', [5] = 'thu', [6] = 'fri' }

--- 把日期文本转换为星期描述
---@param date_text any 日期文本
---@return any 处理结果
local function weekday(date_text)
  local y, m, d = tostring(date_text or ''):match('^(%d+)-(%d+)-(%d+)')
  y, m, d = tonumber(y) or 2026, tonumber(m) or 1, tonumber(d) or 1
  if m < 3 then m = m + 12; y = y - 1 end
  local k, j = y % 100, math.floor(y / 100)
  local h = (d + math.floor(13 * (m + 1) / 5) + k + math.floor(k / 4) +
    math.floor(j / 4) + 5 * j) % 7
  return DAY_ABBR[h] or 'mon'
end

--- 把时钟文本转换为分钟数
---@param text string 文本
---@return any 处理结果
local function clock_minutes(text)
  local h, m = tostring(text or '00:00'):match('^(%d+):(%d+)')
  return (tonumber(h) or 0) * 60 + (tonumber(m) or 0)
end

--- 估算行程耗时
---@param args table 参数表
---@return number 耗时（秒）
function M.travel_time(args)
  local date_text = host_today()
  local time_text = host_time()
  local override = tostring(args and args.depart_time or '')
  if override:match('^%d%d:%d%d') then time_text = override end
  return { minutes = clock_minutes(time_text), day = weekday(date_text),
    date = date_text, time = time_text }
end

--- 判断某天是否命中星期掩码
---@param days number 星期掩码
---@param day number|string 星期
---@return any 处理结果
local function day_matches(days, day)
  if not days or days == '' then return true end
  for token in tostring(days):gmatch('[^,]+') do if token == day then return true end end
  return false
end

--- 按时间计算发车间隔（秒）
---@param g table 图
---@param line_id string 线路标识
---@param t number 时间
---@return any 处理结果
local function headway_seconds(g, line_id, t)
  for _, row in ipairs(g.headway) do
    if row[1] == line_id and day_matches(row[4], t.day) then
      local from, to = clock_minutes(row[2]), clock_minutes(row[3])
      if t.minutes >= from and t.minutes < to then return M.number(row[5], 120) end
    end
  end
  return 120
end

--- 按时间计算拥挤系数
---@param g table 图
---@param dir_key string 方向键
---@param t number 时间
---@return any 处理结果
local function crowd_factor(g, dir_key, t)
  for _, row in ipairs(g.crowd) do
    if row[1] == dir_key and day_matches(row[4], t.day) then
      local from, to = clock_minutes(row[2]), clock_minutes(row[3])
      if t.minutes >= from and t.minutes < to then return M.number(row[5], 1) end
    end
  end
  return 1
end

--- 估算候车等待时间
---@param g table 图
---@param dir_key string 方向键
---@param t number 时间
---@return number 等待秒数
function M.boarding_wait(g, dir_key, t)
  local line_id = dir_parts(dir_key)
  local headway = headway_seconds(g, line_id, t)
  local factor = crowd_factor(g, dir_key, t)
  return headway / 2 + M.number(g.op.board, 3) + (factor - 1) * headway
end

--- 查询两方向间的换乘状态
---@param g table 图
---@param station string 站点
---@param dir_a any 方向 A
---@param dir_b any 方向 B
---@return any 处理结果
local function transfer_status(g, station, dir_a, dir_b)
  local a, b = dir_parts(dir_a), dir_parts(dir_b)
  local map = g.transfers[station]
  if not map then return '' end
  return map[a .. '|' .. b] or map[b .. '|' .. a] or ''
end
M.transfer_status = transfer_status

--- 判断状态是否已关闭
---@param status string|table 状态
---@return boolean 是否已关闭
local function is_closed(status)
  if not status or status == '' then return false end
  return status ~= 'operating' and status ~= 'out_station'
end
M.is_closed = is_closed

--- 计算换乘耗时
---@param g table 图
---@param station string 站点
---@param dir_a any 方向 A
---@param dir_b any 方向 B
---@return number 换乘秒数
function M.transfer_seconds(g, station, dir_a, dir_b)
  local a, b = dir_parts(dir_a), dir_parts(dir_b)
  local key1, key2 = station .. '|' .. a .. '|' .. b, station .. '|' .. b .. '|' .. a
  local special = g.transferTimes[key1] or g.transferTimes[key2]
  if special and special > 0 then return M.number(special, 0) end
  if transfer_status(g, station, dir_a, dir_b) == 'out_station' then
    return M.number(g.op.out, 300)
  end
  return M.number(g.op.inner, 120)
end

--- 按偏好返回权重表
---@param prefer string 偏好
---@return table 权重表
function M.weights_for(prefer)
  if prefer == '换乘最少' then
    return { time = 1, distance = 0, transfer = 900, station = 30, crowd = 0 }
  elseif prefer == '距离最短' then
    return { time = 1, distance = 60, transfer = 180, station = 20, crowd = 0 }
  end
  return { time = 1, distance = 0, transfer = 0, station = 0, crowd = 2 }
end

--- 计算边的通行代价
---@param g table 图
---@param from string|table 起点
---@param to string|table 终点
---@param w string|number 权重
---@param t number 时间
---@param exclude_special any 是否排除特殊边
---@return number 通行代价
function M.edge_cost(g, from, to, w, t, exclude_special)
  local fd, fs = node_parts(from)
  local td, ts = node_parts(to)
  if fs ~= ts then
    local walk = g.virtual[virtual_key(fs, ts)]
    if walk then return w.transfer + w.time * walk end
  end
  if fd ~= td then
    if is_closed(transfer_status(g, fs, fd, td)) then return -1 end
    return w.transfer + w.time *
      (M.transfer_seconds(g, fs, fd, td) + M.boarding_wait(g, td, t))
  end
  local line = dir_parts(fd)
  if exclude_special and g.lineSpecial[line] then return -1 end
  local dist_map = get_nested(g.lineDist, fd, fs)
  local dist
  if dist_map and dist_map[ts] then
    dist = dist_map[ts]
  else
    dist_map = get_nested(g.lineDist, fd, ts)
    if not dist_map or not dist_map[fs] then return -1 end
    dist = dist_map[fs]
  end
  local run_map = get_nested(g.run, fd, fs)
  local run = run_map and run_map[ts] or nil
  if not run then run = dist * 45 end
  local cost = w.distance * dist + w.time * run + w.station
  if w.crowd > 0 then
    local factor = crowd_factor(g, fd, t)
    if factor > 1 then cost = cost + w.crowd * (factor - 1) end
  end
  return cost
end

--- 向堆中插入元素
---@param heap table 堆
---@param id string|number 标识
---@param cost number 代价
---@return nil 无返回值
-- ---------- 二叉堆与区间查询 ----------
function M.heap_push(heap, id, cost)
  heap[#heap + 1] = { id = id, cost = cost }
  local i = #heap
  while i > 1 do
    local parent = math.floor(i / 2)
    if heap[parent].cost <= heap[i].cost then break end
    heap[parent], heap[i] = heap[i], heap[parent]
    i = parent
  end
end

--- 从堆中弹出元素
---@param heap table 堆
---@return any 堆顶元素
function M.heap_pop(heap)
  local top = heap[1]
  local last = table.remove(heap)
  if #heap > 0 then
    heap[1] = last
    local i = 1
    while true do
      local left, right, smallest = i * 2, i * 2 + 1, i
      if left <= #heap and heap[left].cost < heap[smallest].cost then smallest = left end
      if right <= #heap and heap[right].cost < heap[smallest].cost then smallest = right end
      if smallest == i then break end
      heap[i], heap[smallest] = heap[smallest], heap[i]
      i = smallest
    end
  end
  return top
end

--- 按方向连续统计
---@param g table 图
---@param dir_key string 方向键
---@param from string|table 起点
---@param to string|table 终点
---@return number 连续长度
function M.run_for(g, dir_key, from, to)
  local run_map = get_nested(g.run, dir_key, from)
  if run_map and run_map[to] then return M.number(run_map[to], 60) end
  run_map = get_nested(g.run, dir_key, to)
  if run_map and run_map[from] then return M.number(run_map[from], 60) end
  local dist_map = get_nested(g.lineDist, dir_key, from)
  local km = dist_map and dist_map[to] or 1
  return M.number(km, 1) * 45
end

--- 计算路径距离
---@param g table 图
---@param path table 路径
---@return number 路径距离
function M.path_distance(g, path)
  local total = 0
  for i = 1, #path - 1 do
    local d1, s1 = node_parts(path[i])
    local _, s2 = node_parts(path[i + 1])
    if d1 == node_parts(path[i + 1]) then
      local map = get_nested(g.lineDist, d1, s1)
      if map and map[s2] then total = total + map[s2] end
    end
  end
  return total
end

--- 计算球面距离（米）
---@param lat1 number 起点纬度
---@param lon1 number 起点经度
---@param lat2 number 终点纬度
---@param lon2 number 终点经度
---@return number 距离（米）
-- ---------- 地理与站名 ----------
function M.haversine_m(lat1, lon1, lat2, lon2)
  local radius = 6371000.0
  local p1, p2 = math.rad(lat1), math.rad(lat2)
  local dp, dl = math.rad(lat2 - lat1), math.rad(lon2 - lon1)
  local a = math.sin(dp / 2) ^ 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ^ 2
  return 2 * radius * math.asin(math.min(1, math.sqrt(a)))
end

--- 查找最近的地铁站
---@param g table 图
---@param lat number 纬度
---@param lon number 经度
---@param radius_m number 半径（米）
---@return table|nil 站点信息或 nil
function M.nearest_station(g, lat, lon, radius_m)
  local best, best_m = nil, math.huge
  for name, row in pairs(g.stations) do
    local distance = M.haversine_m(lat, lon, M.number(row[2], 0), M.number(row[1], 0))
    if distance < best_m then best, best_m = name, distance end
  end
  if not best or best_m > radius_m then return nil, best, best_m end
  local lines = {}
  for _, entry in ipairs(g.stations[best][3] or {}) do
    local label = g.lineNames[entry[1]]
    if label then add_unique(lines, label) end
  end
  return { name = best, distance_m = math.floor(best_m + 0.5), lines = lines }, best, best_m
end

-- 各支持城市顺序稳定，遍历时用于坐标兜底找全局最近站。
local CITY_ORDER = {
  '北京', '上海', '广州', '深圳', '南京', '合肥', '天津', '徐州', '成都', '苏州', '郑州', '重庆',
  '杭州', '武汉', '西安', '哈尔滨',
}

--- 判断点是否落在多边形内
---@param x number 横坐标
---@param y number 纵坐标
---@param hull table 多边形边界
---@return boolean 是否在多边形内
-- 射线法：点 (x, y) 是否在多边形内。hull 顶点为 [lon, lat]，故 x=lon、y=lat。
local function point_in_polygon(x, y, hull)
  local inside = false
  local n = #hull
  local j = n
  for i = 1, n do
    local xi, yi = hull[i][1], hull[i][2]
    local xj, yj = hull[j][1], hull[j][2]
    if ((yi > y) ~= (yj > y)) and
        (x < (xj - xi) * (y - yi) / (yj - yi) + xi) then
      inside = not inside
    end
    j = i
  end
  return inside
end

--- 计算点到线段的距离（米）
---@param lat number 纬度
---@param lon number 经度
---@param a any 对象 A
---@param b any 对象 B
---@return any 处理结果
-- 点到线段的最短距离（米，Haversine 近似）。凸包顶点 [lon, lat]。
local function point_to_segment_m(lat, lon, a, b)
  local alat, alon = a[2], a[1]
  local blat, blon = b[2], b[1]
  local dlat, dlon = blat - alat, blon - alon
  local len2 = dlat * dlat + dlon * dlon
  if len2 == 0 then return M.haversine_m(lat, lon, alat, alon) end
  local t = ((lat - alat) * dlat + (lon - alon) * dlon) / len2
  if t < 0 then t = 0 elseif t > 1 then t = 1 end
  return M.haversine_m(lat, lon, alat + t * dlat, alon + t * dlon)
end

--- 计算点到城市边界的距离（米）
---@param lat number 纬度
---@param lon number 经度
---@param hull table 多边形边界
---@return number 距离（米）
-- 点到凸包边界的最短距离（米）；点已在凸包内时返回 0。
local function distance_to_hull_m(lat, lon, hull)
  if point_in_polygon(lon, lat, hull) then return 0 end
  local best = math.huge
  local n = #hull
  for i = 1, n do
    local d = point_to_segment_m(lat, lon, hull[i], hull[i % n + 1])
    if d < best then best = d end
  end
  return best
end

--- 按位置快照自动识别城市。
--- 按位置自动识别城市
---@param loc any 位置
---@return string|nil 城市名或 nil
-- loc 来自宿主位置缓存：{ has_location, lat, lon, city, description }。
-- 优先用 GPS 坐标 + 各城站点凸包：落在某城凸包内直接命中；否则取到凸包边界最近的城市
-- （限 50km 内，避免把远离任何地铁城的位置硬套到最近的城市）。坐标不可用时用城市名文本兜底。
-- 返回城市名（十六城之一）；识别不出返回 nil。
function M.detect_city(loc)
  loc = type(loc) == 'table' and loc or {}
  local lat, lon = M.number(loc.lat, 0), M.number(loc.lon, 0)
  if loc.has_location ~= false and lat ~= 0 and lon ~= 0 then
    local best_city, best_m = nil, math.huge
    for _, city in ipairs(CITY_ORDER) do
      local net = M.network(city)
      if net and net.hull and #net.hull >= 3 then
        local d = distance_to_hull_m(lat, lon, net.hull)
        if d < best_m then best_city, best_m = city, d end
      end
    end
    if best_city and best_m <= 50000 then return best_city end
  end
  -- 坐标不可用（或离所有城市都很远）时，用缓存里的城市名文本兜底。
  local text = tostring(loc.city or loc.description or '')
  if text ~= '' then
    for _, city in ipairs(CITY_ORDER) do
      if text:find(city, 1, true) then return city end
    end
    local key = M.city_key(text)
    if CITY_FILES[key] then return key end
  end
  return nil
end

--- 城市参数是否表示「自动识别」。
---@param value string|nil 待判断的城市参数
---@return boolean 是否表示自动识别
function M.is_auto_city(value)
  local raw = tostring(value or ''):lower():gsub('%s', '')
  if raw == '' then return true end
  return raw == '自动' or raw == '自动识别' or raw == 'auto' or
    raw == 'automatic' or raw == '根据位置' or raw == 'gps' or raw == '定位'
end

--- 生成候选着法列表
---@param g table 图
---@param query string 查询内容
---@return table 候选列表
function M.candidates(g, query)
  local exact, partial = {}, {}
  local needle = tostring(query or '')
  for name, row in pairs(g.stations) do
    local hit = name == needle
    if not hit then
      for _, alias in ipairs(row[4] or {}) do if alias == needle then hit = true end end
    end
    if hit then
      exact[#exact + 1] = name
    elseif needle ~= '' and (name:find(needle, 1, true) or
        (row[4] and #row[4] > 0 and tostring(row[4][1]):find(needle, 1, true))) then
      partial[#partial + 1] = name
    end
  end
  table.sort(exact)
  table.sort(partial)
  if #exact > 0 then return exact end
  return partial
end

return M
