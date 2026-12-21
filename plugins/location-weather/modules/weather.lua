-- 天气：Open-Meteo 当前天气 + 3 天预报，渲染成注入动态上下文的天气块。
-- 口径与迁移前的 Kotlin WeatherClient/WeatherParser/WeatherPrompt 一致：
--   - 免 API Key；只把城市中心粗坐标发出去，精确 GPS 不出本机；
--   - WMO 天气码、风向、风级、温度在客户端算好，不让模型换算；
--   - 块里带「数据获取于几点」+ 结尾反幻觉提示，压住模型自由发挥。
-- 本模块只提供纯函数；网络请求由调用方（on_timer）用 host_http 完成。

local M = {}

local SOURCE = 'Open-Meteo'

local WMO = {
  [0] = '晴', [1] = '大部晴朗', [2] = '多云', [3] = '阴',
  [45] = '雾', [48] = '雾',
  [51] = '毛毛雨', [53] = '毛毛雨', [55] = '毛毛雨',
  [56] = '冻毛毛雨', [57] = '冻毛毛雨',
  [61] = '小雨', [63] = '中雨', [65] = '大雨',
  [66] = '冻雨', [67] = '冻雨',
  [71] = '小雪', [73] = '中雪', [75] = '大雪', [77] = '米雪',
  [80] = '小阵雨', [81] = '阵雨', [82] = '强阵雨',
  [85] = '小阵雪', [86] = '大阵雪',
  [95] = '雷阵雨', [96] = '雷暴伴冰雹', [99] = '雷暴伴冰雹',
}

--- 按代码返回描述文本
---@param code string|number 状态码
---@return any 处理结果
local function describe(code)
  return WMO[tonumber(code)] or '未知天气'
end

--- 按指定小数位四舍五入
---@param n number 数量
---@return number 四舍五入后的数值
local function round(n)
  n = tonumber(n)
  if not n then return nil end
  return math.floor(n + 0.5)
end

--- 把温度值格式化为文本
---@param v any 数值
---@return any 处理结果
local function temperature(v)
  return tostring(round(v)) .. '°C'
end

--- 生成连续整数区间数组
---@param lo any 下界
---@param hi any 上界
---@return any 处理结果
local function range(lo, hi)
  return tostring(round(lo)) .. '~' .. tostring(round(hi)) .. '°C'
end

--- 按角度计算方位名称
---@param degrees number 角度
---@return string 方位名称
local function direction(degrees)
  if degrees == nil then return nil end
  local names = { '北', '东北', '东', '东南', '南', '西南', '西', '西北' }
  local normalized = (tonumber(degrees) % 360 + 360) % 360
  local index = math.floor((normalized + 22) / 45) % 8
  return names[index + 1] .. '风'
end

--- 按风速计算蒲福风级
---@param ms number 风速
---@return number 蒲福风级
local function beaufort(ms)
  if ms == nil then return nil end
  ms = tonumber(ms)
  if not ms then return nil end
  local limits = { 0.3, 1.6, 3.4, 5.5, 8.0, 10.8, 13.9, 17.2, 20.8, 24.5, 28.5, 32.7 }
  local level = 0
  for _, limit in ipairs(limits) do
    if ms >= limit then level = level + 1 else break end
  end
  return level
end

--- 把风向与风速格式化为文本
---@param dir_deg any 风向角度
---@param ms number 风速
---@return any 处理结果
local function wind(dir_deg, ms)
  local dir, level = direction(dir_deg), beaufort(ms)
  if dir and level then return dir .. ' ' .. level .. ' 级' end
  if dir then return dir end
  if level then return '风速 ' .. level .. ' 级' end
  return nil
end

--- 构造高德请求 URL
---@param lat number 纬度
---@param lon number 经度
---@return string 请求地址
-- 请求 URL：和输出口径一致（ms 风速单位、3 天、自动时区）。
function M.url(lat, lon)
  return string.format(
    'https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f' ..
      '&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,' ..
        'weather_code,wind_speed_10m,wind_direction_10m' ..
      '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max' ..
      '&timezone=auto&forecast_days=3&wind_speed_unit=ms',
    lat, lon
  )
end

--- 抓取指定城市的天气或位置数据
---@param lat number 纬度
---@param lon number 经度
---@param city string 城市名
---@param fetched_at string 抓取时间
---@return table|nil 抓取结果或 nil
-- 拉一次天气：返回 KV 可存的表 { ok, city, fetched_at, fetched_text, zone, block, lat, lon }。
-- 网络/解析失败返回 nil，由调用方决定用旧缓存还是「不知道」兜底。
function M.fetch(lat, lon, city, fetched_at)
  local raw = host_http(json.encode({ url = M.url(lat, lon), method = 'GET' }))
  if not raw or raw == '' then return nil end
  local ok, env = pcall(json.decode, raw)
  if not ok or type(env) ~= 'table' then return nil end
  -- host_http 返回信封：成功时 ok=true、body 是响应字符串；失败时 ok=false。
  if not env.ok then return nil end
  local bok, body = pcall(json.decode, env.body or '')
  if not bok or type(body) ~= 'table' then return nil end
  local cur = body.current
  if type(cur) ~= 'table' or tonumber(cur.weather_code) == nil or tonumber(cur.temperature_2m) == nil then
    return nil
  end

  local now_parts = {
    describe(cur.weather_code),
    temperature(cur.temperature_2m),
  }
  if cur.apparent_temperature ~= nil then
    now_parts[#now_parts + 1] = '体感 ' .. temperature(cur.apparent_temperature)
  end
  if cur.relative_humidity_2m ~= nil then
    now_parts[#now_parts + 1] = '湿度 ' .. tostring(round(cur.relative_humidity_2m)) .. '%'
  end
  local w = wind(cur.wind_direction_10m and round(cur.wind_direction_10m), cur.wind_speed_10m)
  if w then now_parts[#now_parts + 1] = w end

  -- 今天/明天/后天：以接口返回的当地时间日期为准。
  local zone = (type(body.timezone) == 'string' and body.timezone ~= '') and body.timezone or 'Asia/Shanghai'
  local today = (type(cur.time) == 'string') and cur.time:match('^(%d%d%d%d%-%d%d%-%d%d)') or nil
  local daily = type(body.daily) == 'table' and body.daily or {}
  local times = daily.time or {}
  local day_lines = {}
  for i = 1, #times do
    local date = tostring(times[i])
    local code = daily.weather_code and daily.weather_code[i]
    local hi = daily.temperature_2m_max and daily.temperature_2m_max[i]
    local lo = daily.temperature_2m_min and daily.temperature_2m_min[i]
    if code ~= nil and hi ~= nil and lo ~= nil then
      local label
      if today and date == today then
        label = '今天 ' .. date:sub(6)
      elseif i == 2 then
        label = '明天 ' .. date:sub(6)
      elseif i == 3 then
        label = '后天 ' .. date:sub(6)
      else
        label = date:sub(6)
      end
      local parts = { describe(code), range(lo, hi) }
      local prob = daily.precipitation_probability_max and daily.precipitation_probability_max[i]
      if prob ~= nil then parts[#parts + 1] = '降水概率 ' .. tostring(round(prob)) .. '%' end
      day_lines[#day_lines + 1] = label .. '：' .. table.concat(parts, '，')
    end
  end

  -- fetched_text 用本地时间（host_now/host_today 由宿主提供，已按设备时区）。
  -- 接口给的是当地时间，这里直接取 cur.time 的日期时间部分，避免时区换算出错。
  local fetched_text = (type(cur.time) == 'string' and cur.time:gsub('T', ' ')) or host_now()
  local lines = {
    '【天气】' .. tostring(city) .. '（数据获取于 ' .. fetched_text .. '，来源 ' .. SOURCE .. '）',
    '现在：' .. table.concat(now_parts, '，'),
  }
  for _, line in ipairs(day_lines) do lines[#lines + 1] = line end
  lines[#lines + 1] = '天气只依据本块：本块没写的日期 / 城市就直说不知道，不要凭印象编。' ..
    '降水概率只供你判断雨大不大，不要主动报出百分比数字（如「下雨概率 96%」）；' ..
    '用「很可能下 / 可能会下 / 不太会下」这类说法，只有用户问概率时才说数字。'

  return {
    ok = true,
    city = tostring(city),
    fetched_at = fetched_at,
    fetched_text = fetched_text,
    zone = zone,
    block = table.concat(lines, '\n'),
    sample_lat = lat,
    sample_lon = lon,
  }
end

--- 返回未知项的占位结果
---@return string 未知占位文本
-- 「不知道」兜底块，和 Kotlin WeatherPrompt.unknown() 一致。
function M.unknown()
  return '【天气】这次没有取到实时天气（可能没网、没定位或城市未知）。用户问天气时直说不知道，不要凭印象编。'
end

return M
