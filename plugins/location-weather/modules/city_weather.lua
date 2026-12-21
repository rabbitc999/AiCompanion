-- 城市天气预报工具：任意城市名 -> Open-Meteo 地理编码 -> 当前天气 + 1~7 天预报。
-- 已从 city-weather 插件合并进来，由 location-weather 主入口的 spec()/handle() 转发。
-- 和插件的「当前位置天气」互补：本工具回答「上海明天天气」这类指定城市的问题；
-- 用户问「我这里天气」时走 on_prompt 注入的位置天气块，不要猜城市调用本工具。
--
-- 为什么用 Open-Meteo：
-- 不需要 API Key，城市搜索支持中文，返回结构化 JSON；高德天气需要 Web 服务 Key 且要先换 adcode，
-- 不适合"装好即用"的内置插件。以后要接高德，可以在这层加分支，不改变工具协议。

local M = {}

--- 把输入安全地转换为文本
---@param value any 值
---@return string 文本
local function text(value)
  if value == nil then return '' end
  return tostring(value)
end

--- 去除字符串首尾空白
---@param value any 值
---@return string 去空白后的字符串
local function trim(value)
  return text(value):gsub('^%s+', ''):gsub('%s+$', '')
end

--- 对字符串做 URL 百分号编码
---@param value any 值
---@return string 编码后的字符串
local function urlencode(value)
  return (text(value):gsub('[^%w%-_%.~]', function(ch)
    return string.format('%%%02X', string.byte(ch))
  end))
end

--- 按指定小数位四舍五入
---@param value any 值
---@return number 四舍五入后的数值
local function round(value)
  local n = tonumber(value)
  if n == nil then return nil end
  return math.floor(n + 0.5)
end

--- 保留一位小数
---@param value any 值
---@return number 保留一位小数后的数值
local function round1(value)
  local n = tonumber(value)
  if n == nil then return nil end
  return math.floor(n * 10 + 0.5) / 10
end

-- WMO Weather interpretation codes -> 中文。模型看中文比看代码更容易转述。
local WEATHER_TEXT = {
  [0] = '晴',
  [1] = '大部晴朗',
  [2] = '多云',
  [3] = '阴',
  [45] = '有雾',
  [48] = '雾凇',
  [51] = '小毛毛雨',
  [53] = '毛毛雨',
  [55] = '大毛毛雨',
  [56] = '冻毛毛雨',
  [57] = '强冻毛毛雨',
  [61] = '小雨',
  [63] = '中雨',
  [65] = '大雨',
  [66] = '冻雨',
  [67] = '强冻雨',
  [71] = '小雪',
  [73] = '中雪',
  [75] = '大雪',
  [77] = '雪粒',
  [80] = '小阵雨',
  [81] = '阵雨',
  [82] = '强阵雨',
  [85] = '小阵雪',
  [86] = '强阵雪',
  [95] = '雷阵雨',
  [96] = '雷阵雨伴小冰雹',
  [99] = '雷阵雨伴大冰雹',
}

--- 把天气代码翻译成中文名称
---@param code string|number 状态码
---@return string 天气名称
local function weather_name(code)
  local n = tonumber(code)
  if n == nil then return '未知天气' end
  return WEATHER_TEXT[n] or string.format('未知天气（代码 %d）', n)
end

--- 请求 URL 并把响应解析为 JSON
---@param url string 请求地址
---@return table|nil 解析后的 JSON 或 nil
local function get_json(url)
  local raw = host_http(json.encode({
    url = url,
    method = 'GET',
    headers = { ['Accept-Language'] = 'zh-CN,zh;q=0.9' },
  }))
  local ok_env, env = pcall(json.decode, raw or '')
  if not ok_env or type(env) ~= 'table' then
    return nil, '天气服务返回无法解析'
  end
  if not env.ok then
    local reason = text(env.error)
    if reason == '' then reason = 'HTTP ' .. text(env.status) end
    return nil, reason
  end
  local ok_body, body = pcall(json.decode, env.body or '')
  if not ok_body or type(body) ~= 'table' then
    return nil, '天气服务返回内容无法解析'
  end
  return body, nil
end

--- 按名称或拼音搜索城市
---@param city string 城市名
---@return any 查询结果，失败返回 nil
local function search_city(city)
  local query = trim(city)
  if query == '' then return nil, '缺少城市名 city' end
  if #query > 60 then query = query:sub(1, 60) end

  local url = 'https://geocoding-api.open-meteo.com/v1/search?name=' .. urlencode(query) ..
    '&count=5&language=zh&format=json'
  local body, err = get_json(url)
  if body == nil then return nil, err end

  local results = body.results
  if type(results) ~= 'table' or #results == 0 then
    -- 用户可能写「上海,中国」这种带地区后缀的写法；去掉后缀再试一次。
    local head = query:match('^([^,，]+)')
    if head and head ~= query then
      return search_city(head)
    end
    return nil, '没有找到「' .. query .. '」这个城市，试试加上省份或国家'
  end

  local first = results[1]
  if type(first) ~= 'table' then return nil, '城市搜索结果不可用' end
  if tonumber(first.latitude) == nil or tonumber(first.longitude) == nil then
    return nil, '城市缺少经纬度，换一个写法试试'
  end
  return first, nil
end

--- 格式化地点名称
---@param place any 地点
---@return any 处理结果
local function place_name(place)
  local name = text(place.name)
  if name == '' then name = '这个城市' end
  local extras = {}
  local admin = text(place.admin1)
  local country = text(place.country)
  if admin ~= '' and admin ~= name then extras[#extras + 1] = admin end
  if country ~= '' and country ~= name then extras[#extras + 1] = country end
  if #extras == 0 then return name end
  return name .. '（' .. table.concat(extras, '，') .. '）'
end

--- 从天气服务拉取指定城市的预报
---@param lat number 纬度
---@param lon number 经度
---@param days number 星期掩码
---@return any 查询结果，失败返回 nil
local function fetch_weather(lat, lon, days)
  local url = string.format(
    'https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f' ..
      '&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,precipitation' ..
      '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max' ..
      '&timezone=auto&forecast_days=%d',
    lat, lon, days
  )
  local body, err = get_json(url)
  if body == nil then return nil, err end
  if type(body.current) ~= 'table' or type(body.daily) ~= 'table' then
    return nil, '天气接口没有返回当前天气或预报'
  end
  return body, nil
end

--- 按日期与主题生成运势结果
---@param args table 参数表
---@return any 处理结果
local function build(args)
  local place, place_err = search_city(args.city)
  if place == nil then
    return json.encode({ ok = false, error = place_err })
  end

  local lat = tonumber(place.latitude)
  local lon = tonumber(place.longitude)
  local days = tonumber(args.days) or 3
  days = math.floor(days)
  if days < 1 then days = 1 end
  if days > 7 then days = 7 end

  local body, weather_err = fetch_weather(lat, lon, days)
  if body == nil then
    return json.encode({ ok = false, error = weather_err })
  end

  local cur = body.current
  local daily = body.daily
  local where = place_name(place)
  local current = {
    time = text(cur.time),
    weather = weather_name(cur.weather_code),
    weather_code = tonumber(cur.weather_code),
    temperature_c = round1(cur.temperature_2m),
    apparent_c = round1(cur.apparent_temperature),
    humidity = round(cur.relative_humidity_2m),
    wind_kmh = round1(cur.wind_speed_10m),
    precipitation_mm = tonumber(cur.precipitation),
  }

  local list = {}
  local times = daily.time or {}
  local count = math.min(#times, days)
  for i = 1, count do
    list[#list + 1] = {
      date = text(times[i]),
      weather = weather_name(daily.weather_code and daily.weather_code[i]),
      weather_code = tonumber(daily.weather_code and daily.weather_code[i]),
      high_c = round(daily.temperature_2m_max and daily.temperature_2m_max[i]),
      low_c = round(daily.temperature_2m_min and daily.temperature_2m_min[i]),
      precipitation_probability = round(daily.precipitation_probability_max and daily.precipitation_probability_max[i]),
    }
  end

  local lines = {
    '城市天气预报 · ' .. where,
    '数据时间：' .. text(cur.time):gsub('T', ' ') .. '（当地时间） · 来源 Open-Meteo',
    string.format(
      '当前：%s，%s°C（体感 %s°C），湿度 %s%%，风速 %s km/h',
      current.weather,
      text(current.temperature_c), text(current.apparent_c),
      text(current.humidity), text(current.wind_kmh)
    ),
    '',
    '未来 ' .. count .. ' 天：',
  }
  for _, day in ipairs(list) do
    local rain = ''
    if day.precipitation_probability ~= nil then
      rain = string.format('，降水概率 %d%%', day.precipitation_probability)
    end
    lines[#lines + 1] = string.format(
      '- %s：%s，%s~%s°C%s',
      text(day.date):sub(6), day.weather,
      text(day.low_c), text(day.high_c), rain
    )
  end

  return json.encode({
    ok = true,
    city = text(place.name),
    location = where,
    country = text(place.country),
    admin = text(place.admin1),
    latitude = lat,
    longitude = lon,
    timezone = text(body.timezone),
    source = 'Open-Meteo',
    current = current,
    daily = list,
    content = table.concat(lines, '\n'),
  })
end

local SPEC = {
  name = 'city_weather',
  brief = '查询任意城市的当前天气和未来 1-7 天预报',
  description = '联网查询任意城市（中文或英文城市名）的当前天气、体感温度、湿度、风速和未来 1-7 天天气预报。用户问某个城市今天 / 明天 / 这周天气时用。当前所在城市的实时天气不要调用它，那属于位置天气插件。',
  parameters = { type = 'object', properties = {
    city = { type = 'string', description = '城市名，例如 上海、北京、杭州、Tokyo、New York' },
    days = { type = 'number', description = '预报天数 1-7，默认 3' },
  }, required = { 'city' } },
}

--- 声明工具规格
---@return string 工具规格 JSON
function M.spec()
  return json.encode(SPEC)
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function M.handle(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  return build(args)
end

return M
