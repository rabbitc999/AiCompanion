-- 位置插件的地理小工具：Haversine 与最近地铁站查询。

local M = {}

local function number(value, fallback)
  return tonumber(value) or fallback
end

function M.haversine_m(lat1, lon1, lat2, lon2)
  local radius = 6371000.0
  local p1, p2 = math.rad(lat1), math.rad(lat2)
  local dp, dl = math.rad(lat2 - lat1), math.rad(lon2 - lon1)
  local a = math.sin(dp / 2) ^ 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ^ 2
  return 2 * radius * math.asin(math.min(1, math.sqrt(a)))
end

--- stations: { name -> [lon, lat, city, lines] }
function M.nearest(stations, lat, lon, radius_m, city_hint)
  local best, best_m, best_row = nil, math.huge, nil
  for name, row in pairs(stations or {}) do
    if not city_hint or city_hint == '' or row[3] == city_hint then
      local distance = M.haversine_m(lat, lon, number(row[2], 0), number(row[1], 0))
      if distance < best_m then best, best_m, best_row = name, distance, row end
    end
  end
  if not best then return nil end
  return {
    name = best,
    city = best_row[3],
    distance_m = math.floor(best_m + 0.5),
    within_radius = best_m <= radius_m,
    lines = best_row[4] or {},
  }
end

return M
