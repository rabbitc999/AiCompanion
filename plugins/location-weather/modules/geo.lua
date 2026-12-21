-- 离线地理编码：把 GPS 坐标反查成城市 / 区县 / 乡镇，并给出城市中心坐标。
-- 数据来自本插件 data/cities.json 与 data/districts.json（OSM 行政区划 2026-12-19，WGS84）。
-- 原始数据由 tools/convert_admin_areas.py 清洗转换（去少数民族文字、精简字段）。
-- 只做最近邻，不联网、不上传坐标；结果只取行政区名，精确坐标留在本机。
--
-- 口径与迁移前的 Kotlin OfflineGeocoder 一致：
--   - haversine 球面距离；
--   - 区县点位超过 80km 宁可不写，避免把隔壁市当成「当前区县」；
--   - describe 优先用区县，没有就退回城市。
-- 数据行格式：[名称, 国家/省份, lat, lon, 人口, 别名]。

local M = {}

local EARTH_RADIUS_KM = 6371.0
local DISTRICT_MAX_KM = 80.0

-- 进程内缓存：文件读一次、json 解一次即可，最近邻是纯计算。
local cities_cache, districts_cache

--- 从资源文件加载行数据
---@param rel string 相对路径
---@return table 数据行列表
local function load_rows(rel)
  local raw = host_read_asset(rel)
  if not raw or raw == '' then return {} end
  local ok, parsed = pcall(json.decode, raw)
  if not ok or type(parsed) ~= 'table' then return {} end
  local rows = {}
  for _, row in ipairs(parsed) do
    if type(row) == 'table' then
      local lat, lon = tonumber(row[3]), tonumber(row[4])
      if row[1] and lat and lon then
        rows[#rows + 1] = {
          name = tostring(row[1]),
          region = tostring(row[2] or ''),
          lat = lat,
          lon = lon,
          aliases = tostring(row[6] or ''),
        }
      end
    end
  end
  return rows
end

--- 返回内置城市列表
---@return table|any 处理结果
local function cities()
  if not cities_cache then cities_cache = load_rows('data/cities.json') end
  return cities_cache
end

--- 返回内置区县列表
---@return table|any 处理结果
local function districts()
  if not districts_cache then districts_cache = load_rows('data/districts.json') end
  return districts_cache
end

--- 角度转弧度
---@param deg number 角度
---@return any 处理结果
local function rad(deg) return deg * math.pi / 180 end

--- 计算球面距离
---@param lat1 number 起点纬度
---@param lon1 number 起点经度
---@param lat2 number 终点纬度
---@param lon2 number 终点经度
---@return number 距离（公里）
function M.haversine(lat1, lon1, lat2, lon2)
  local p1, p2 = rad(lat1), rad(lat2)
  local dp = rad(lat2 - lat1)
  local dl = rad(lon2 - lon1)
  local a = math.sin(dp / 2) ^ 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ^ 2
  return 2 * EARTH_RADIUS_KM * math.asin(math.sqrt(a))
end

--- 查找最近的地点
---@param rows table 数据行列表
---@param lat number 纬度
---@param lon number 经度
---@return any 处理结果
-- 最近邻，返回 (地点, 距离 km)。
local function nearest(rows, lat, lon)
  local best, best_km
  for _, p in ipairs(rows) do
    local km = M.haversine(lat, lon, p.lat, p.lon)
    if not best_km or km < best_km then
      best, best_km = p, km
    end
  end
  return best, best_km
end

M._nearest = nearest

--- 按经纬度解析位置
---@param lat number 纬度
---@param lon number 经度
---@return string|nil 位置描述或 nil
-- 主入口：GPS -> 反查结果表。
-- 返回 { found, city, city_region, district, description, city_lat, city_lon, city_km, district_km }。
-- found=false 表示城市表里找不到任何点位。
function M.resolve(lat, lon)
  lat, lon = tonumber(lat), tonumber(lon)
  if not lat or not lon then return { found = false } end

  local city, city_km = nearest(cities(), lat, lon)
  if not city then return { found = false } end

  local district, district_km = nearest(districts(), lat, lon)
  local district_name
  if district and district_km and district_km <= DISTRICT_MAX_KM then
    district_name = district.name
  end

  return {
    found = true,
    city = city.name,
    city_region = city.region,
    district = district_name,
    description = district_name or city.name,
    -- 天气只拿城市中心这种粗坐标，不把精确 GPS 发给第三方。
    city_lat = city.lat,
    city_lon = city.lon,
    city_km = city_km,
    district_km = district_km,
  }
end

return M
