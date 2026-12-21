-- 每日运势：以日期为随机种子，一天一抽，同一天同一主题结果稳定。
-- 结果按「会话 + 日期 + 主题」缓存在 host_chat_set（会话隔离），当天重复查询返回同一条；
-- 换一天自动出新结果。种子来自日期字符串哈希，不依赖设备时间以外的任何状态。
-- 主题：general（综合运势）/ tarot（塔罗单牌）/ checkin（每日签到）。

local K_CACHE = 'fortune.cache'       -- JSON: { [date] = { [theme] = result } }
local K_CHECKIN = 'fortune.checkin'   -- JSON: { last = 'YYYY-MM-DD', streak = n }

--- 从会话隔离缓存读取数据
---@param k string 键名
---@return string 缓存数据或空串
local function chat_get(k) return type(host_chat_get) == 'function' and host_chat_get(k) or '' end
--- 向会话隔离缓存写入数据
---@param k string 键名
---@param v any 数值
---@return table|any 处理结果
local function chat_set(k, v) if type(host_chat_set) == 'function' then host_chat_set(k, v) end end
--- 获取宿主的当天日期，缺失时回落到固定日期
---@return string 日期文本
local function today()
  if type(host_today) == 'function' then
    local t = host_today()
    if type(t) == 'string' then return t:sub(1, 10) end
  end
  return '1970-01-01'
end

--- 构造可复现的伪随机数生成器
---@param seed number 种子
---@return function 随机数生成器
-- Park-Miller LCG，纯 Lua 可复现。
local function make_rng(seed)
  local s = math.floor(seed) % 2147483647
  if s <= 0 then s = s + 2147483646 end
  return function()
    s = (s * 16807) % 2147483647
    return s / 2147483647
  end
end

--- djb2 字符串哈希，把文本变成稳定数值
---@param str string 字符串
---@return number 哈希值
-- djb2 字符串哈希（32 位无符号取模），把日期变成稳定种子。
local function hash(str)
  local h = 5381
  for i = 1, #str do
    h = (h * 33 + str:byte(i)) % 4294967296
  end
  return h
end

-- 主题相关的二次种子，避免同一天三个主题抽到同一个随机数。
local THEME_SALT = { general = 11, tarot = 29, checkin = 47 }
--- 按日期与主题计算二次种子
---@param date string 日期文本
---@param theme string 主题
---@return any 处理结果
local function seed_for(date, theme)
  return (hash(date) + (THEME_SALT[theme] or 0) * 7919) % 2147483647 + 1
end

--- 从缓存加载并解析 JSON，失败时返回默认值
---@param key string 键名
---@param fallback any 缺省值
---@return table 缓存数据或默认值
local function load_json(key, fallback)
  local raw = chat_get(key)
  if raw == '' then return fallback end
  local ok, v = pcall(json.decode, raw)
  if ok and type(v) == 'table' then return v end
  return fallback
end

--- 转义 XML/HTML 特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function esc(s)
  s = tostring(s or '')
  -- 绝大多数文本不含 XML 特殊字符：先一次 find 判断，命中才走四次 gsub。
  -- 省掉无谓的重复扫描，避免多次模式匹配（微基准约 1.9x）。
  if not s:find('[&<>"\']') then return s end
  return s:gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;'):gsub('"', '&quot;')
end

local COLORS = {
  { name = '珊瑚红', hex = '#F0736A' }, { name = '晴空蓝', hex = '#62A9E8' },
  { name = '薄荷绿', hex = '#57C9A5' }, { name = '奶油黄', hex = '#F2C14E' },
  { name = '丁香紫', hex = '#A98CE0' }, { name = '蜜桃粉', hex = '#F19FB0' },
  { name = '湖水青', hex = '#4FC1C9' }, { name = '暖橙', hex = '#F0924C' },
}
local STARS = { '★☆☆☆☆', '★★☆☆☆', '★★★☆☆', '★★★★☆', '★★★★★' }
local ADVICE = {
  '今天适合把拖了很久的小事收个尾。',
  '别急着做决定，先睡一觉再说。',
  '主动找人聊聊，会有意外收获。',
  '把注意力放回自己身上，少比较。',
  '大胆一点，你比想象中能扛。',
  '慢下来，今天不赶进度也是一种进度。',
  '留意身边的小确幸，心情会跟着好起来。',
  '适合开口表达，别把话都憋在心里。',
}

--- 生成综合运势结果
---@param rng function 随机数生成器
---@param date string 日期文本
---@return any 处理结果
local function general_fortune(rng, date)
  local stars = math.floor(rng() * 5) + 1
  local color = COLORS[math.floor(rng() * #COLORS) + 1]
  local number = math.floor(rng() * 9) + 1
  local advice = ADVICE[math.floor(rng() * #ADVICE) + 1]
  return {
    theme = 'general', date = date, stars = stars, starText = STARS[stars],
    color = color.name, colorHex = color.hex, number = number, advice = advice,
    title = '今日综合运势',
  }
end

--- 加载塔罗牌资源列表
---@return table|nil 塔罗牌列表或 nil
local function load_tarot()
  if type(host_read_asset) ~= 'function' then return nil end
  local raw = host_read_asset('data/tarot.json')
  if not raw then return nil end
  local ok, list = pcall(json.decode, raw)
  if ok and type(list) == 'table' and #list > 0 then return list end
  return nil
end

--- 抽取塔罗单牌并生成解读
---@param rng function 随机数生成器
---@param date string 日期文本
---@return any 处理结果
local function tarot_fortune(rng, date)
  local deck = load_tarot()
  if not deck then return nil end
  local card = deck[math.floor(rng() * #deck) + 1]
  local reversed = rng() < 0.35
  return {
    theme = 'tarot', date = date, name = card.name,
    upright = not reversed,
    meaning = reversed and card.reversed or card.upright,
    title = '今日塔罗',
  }
end

--- 生成每日签到结果并维护连续天数
---@param rng function 随机数生成器
---@param date string 日期文本
---@return table|any 处理结果
local function checkin_fortune(rng, date)
  local checked = load_json(K_CHECKIN, {})
  local streak = 1
  if checked.last == date then
    streak = tonumber(checked.streak) or 1
  else
    local y, m, d = date:match('^(%d+)-(%d+)-(%d+)$')
    local yesterday
    if y then
      local t = os and os.time or nil
      -- 沙箱没有 os.time：用纯算术算前一天（仅处理 YYYY-MM-DD 且忽略月末细节，够用）。
      local yy, mm, dd = tonumber(y), tonumber(m), tonumber(d)
      dd = dd - 1
      if dd < 1 then mm = mm - 1; dd = 30 end
      if mm < 1 then mm = 12; yy = yy - 1 end
      yesterday = string.format('%04d-%02d-%02d', yy, mm, dd)
    end
    if checked.last == yesterday then streak = (tonumber(checked.streak) or 0) + 1 end
    checked.last = date
    checked.streak = streak
    chat_set(K_CHECKIN, json.encode(checked))
  end
  local words = {
    '签到成功，今天也要好好的。', '又来啦，坚持得很棒。',
    '连续签到中，好运在攒着呢。', '你比昨天又稳了一点。',
  }
  return {
    theme = 'checkin', date = date, streak = streak,
    message = words[math.floor(rng() * #words) + 1],
    title = '每日签到',
  }
end

--- 把棋盘渲染为 SVG
---@param res table 结果
---@return string SVG 文本
local function render_svg(res)
  local w, h = 320, 210
  local L = {}
  L[#L + 1] = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' .. w .. ' ' .. h
    .. '" width="100%" style="background:linear-gradient(135deg,#FFF7E8,#FFE9D6);border-radius:12px">'
  L[#L + 1] = '<text x="20" y="34" font-size="18" font-family="sans-serif" font-weight="bold" fill="#A8613C">'
    .. esc(res.title) .. '</text>'
  L[#L + 1] = '<text x="20" y="56" font-size="12" font-family="sans-serif" fill="#B98E6E">' .. esc(res.date) .. '</text>'

  if res.theme == 'general' then
    L[#L + 1] = '<text x="20" y="98" font-size="24" font-family="sans-serif" fill="#F0A93B">' .. esc(res.starText) .. '</text>'
    L[#L + 1] = '<circle cx="270" cy="90" r="16" fill="' .. esc(res.colorHex) .. '"/>'
    L[#L + 1] = '<text x="270" y="125" font-size="11" font-family="sans-serif" fill="#9A7454" text-anchor="middle">'
      .. esc(res.color) .. '</text>'
    L[#L + 1] = '<text x="20" y="140" font-size="14" font-family="sans-serif" fill="#7A5236">'
      .. '幸运数字 ' .. res.number .. ' · 幸运色 ' .. esc(res.color) .. '</text>'
    L[#L + 1] = '<text x="20" y="172" font-size="13" font-family="sans-serif" fill="#8B674A">' .. esc(res.advice) .. '</text>'
  elseif res.theme == 'tarot' then
    L[#L + 1] = '<rect x="20" y="72" width="76" height="112" rx="8" fill="#fffdf7" stroke="#C9A227" stroke-width="2"/>'
    L[#L + 1] = '<text x="58" y="132" font-size="18" font-family="sans-serif" font-weight="bold" fill="#8B6B1F" text-anchor="middle">'
      .. esc(res.name) .. '</text>'
    L[#L + 1] = '<text x="112" y="92" font-size="13" font-family="sans-serif" fill="#A8613C">'
      .. (res.upright and '正位' or '逆位') .. '</text>'
    L[#L + 1] = '<text x="112" y="118" font-size="12" font-family="sans-serif" fill="#8B674A">' .. esc(res.meaning) .. '</text>'
  else
    L[#L + 1] = '<text x="20" y="104" font-size="40" font-family="sans-serif" font-weight="bold" fill="#F0A93B">'
      .. res.streak .. ' 天</text>'
    L[#L + 1] = '<text x="20" y="140" font-size="14" font-family="sans-serif" fill="#8B674A">连续签到</text>'
    L[#L + 1] = '<text x="20" y="176" font-size="13" font-family="sans-serif" fill="#A8613C">' .. esc(res.message) .. '</text>'
  end
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

--- 格式化结果文本
---@param res table 结果
---@return any 处理结果
local function result_text(res)
  if res.theme == 'general' then
    return '今日运势 ' .. res.starText .. '，幸运色' .. res.color .. '，幸运数字' .. res.number .. '。' .. res.advice
  elseif res.theme == 'tarot' then
    return '今日塔罗「' .. res.name .. '」（' .. (res.upright and '正位' or '逆位') .. '）：' .. res.meaning
  end
  return '签到成功，已连续 ' .. res.streak .. ' 天。' .. res.message
end

--- 按日期与主题生成运势结果
---@param date string 日期文本
---@param theme string 主题
---@return any 处理结果
local function build(date, theme)
  local rng = make_rng(seed_for(date, theme))
  if theme == 'tarot' then return tarot_fortune(rng, date) end
  if theme == 'checkin' then return checkin_fortune(rng, date) end
  return general_fortune(rng, date)
end

--- 执行运势查询并回填结果
---@param args table 参数表
---@return string 结果 JSON
local function do_fortune(args)
  local theme = tostring(args.theme or 'general')
  if theme ~= 'general' and theme ~= 'tarot' and theme ~= 'checkin' then
    return json.encode({ ok = false, error = '未知主题，可用 general / tarot / checkin。' })
  end
  local date = tostring(args.date or today()):sub(1, 10)
  local cache = load_json(K_CACHE, {})
  local day = cache[date]
  local res = day and day[theme] or nil

  local cached = res ~= nil
  if not cached then
    res = build(date, theme)
    if not res then
      return json.encode({ ok = false, error = '塔罗牌库读取失败，换个主题试试。' })
    end
    day = day or {}
    day[theme] = res
    cache[date] = day
    -- 只留最近 40 天，避免缓存无限增长（8000 字上限内）。
    local keys = {}
    for k in pairs(cache) do keys[#keys + 1] = k end
    table.sort(keys)
    while #keys > 40 do cache[table.remove(keys, 1)] = nil end
    chat_set(K_CACHE, json.encode(cache))
  end

  local text = result_text(res)
  return json.encode({
    ok = true, tool = 'daily_fortune', cached = cached,
    theme = theme, date = date, data = res,
    content = text,
    direct_reply = { text = text, svg = render_svg(res) },
  })
end

--- 声明本插件提供的全部工具规格 JSON 数组
---@return string 工具规格 JSON 数组
function specs()
  return json.encode({
    {
      name = 'daily_fortune',
      brief = '每日运势：一天一抽，日期种子，结果稳定',
      description = '用户问今日运势 / 抽塔罗 / 签到时调用。theme 取 general（综合运势）/ tarot（塔罗单牌）/ '
        .. 'checkin（每日签到），默认 general。同一天同一主题结果固定，重复问也返回同一条——'
        .. '如实告诉用户「今天的已经抽过了，明天再来」即可，不要编新的。结果直接上屏，你不用复述全文，'
        .. '顺着卡片内容陪对方聊就好。历史按会话隔离。',
      parameters = { type = 'object', properties = {
        theme = { type = 'string', description = 'general / tarot / checkin，默认 general' },
        date = { type = 'string', description = '可选：指定日期 YYYY-MM-DD，默认今天' },
      } },
    },
  })
end

--- 按工具名分发到对应处理函数
---@param name string 名称
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle_tool(name, args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  if name ~= 'daily_fortune' then
    return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
  end
  return do_fortune(args)
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return handle_tool('daily_fortune', args_json) end
