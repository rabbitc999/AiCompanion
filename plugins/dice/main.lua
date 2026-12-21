-- TRPG 骰子：掷骰检定，会话隔离。
-- 纯工具型插件：模型在跑团 / 判定场景调用 roll_dice，结果用 direct_reply 直接上屏，
-- 不赌 tool_calls 回填后模型还会补话（deepseek-flash 常吐空白）。
-- 随机源：自实现 LCG，不依赖 math.randomseed 的进程全局状态；种子 = host_millis +
-- 会话内递增序号，保证同一会话连掷不重复、不同会话互不干扰。测试可传 seed 固定结果。
-- 掷骰历史存 host_chat_set('dice.history')，按会话隔离，最多保留 20 条。

local K_HISTORY = 'dice.history'
local K_SEQ = 'dice.seq'
local MAX_HISTORY = 20

--- 从会话隔离缓存读取数据
---@param k string 键名
---@return string 缓存数据或空串
local function chat_get(k) return type(host_chat_get) == 'function' and host_chat_get(k) or '' end
--- 向会话隔离缓存写入数据
---@param k string 键名
---@param v any 数值
---@return table|any 处理结果
local function chat_set(k, v) if type(host_chat_set) == 'function' then host_chat_set(k, v) end end
--- 把时间描述转换为毫秒数
---@return number 毫秒数
local function millis()
  if type(host_millis) == 'function' then return tonumber(host_millis()) or 0 end
  return 0
end

--- 构造可复现的伪随机数生成器
---@param seed number 种子
---@return function 随机数生成器
-- 乘法同余（Park-Miller），纯 Lua、跨版本一致，避免平台 math.random 差异。
local function make_rng(seed)
  local s = math.floor(tonumber(seed) or 1) % 2147483647
  if s <= 0 then s = s + 2147483646 end
  return function()
    s = (s * 16807) % 2147483647
    return s / 2147483647
  end
end

--- 为下一次抽取生成新种子
---@param args table 参数表
---@return any 处理结果
local function next_seed(args)
  if args.seed ~= nil then return tonumber(args.seed) or 1 end
  local seq = (tonumber(chat_get(K_SEQ)) or 0) + 1
  chat_set(K_SEQ, tostring(seq))
  return millis() + seq * 104729
end

--- 解析notation
---@param raw string 原始字符串
---@return any 处理结果
-- 解析骰式：NdM / dM，后缀支持 +K / -K、khN（取高 N）/ klN（取低 N）、adv / dis。
-- 返回 {count, sides, mod, keep, keepMode}；无法解析返回 nil。
local function parse_notation(raw)
  local s = tostring(raw or ''):lower():gsub('%s', '')
  if s == '' then return nil end
  local countStr, sidesStr, rest = s:match('^(%d*)[dD](%d+)(.*)$')
  if not sidesStr then return nil end
  local count = tonumber(countStr) or 1
  local sides = tonumber(sidesStr) or 6
  if count < 1 or count > 20 or sides < 2 or sides > 1000 then return nil end

  local mod = 0
  local keep, keepMode = nil, nil
  -- 加值 / 减值（可多个，累加）
  for sign, num in rest:gmatch('([%+%-])(%d+)') do
    local v = tonumber(num) or 0
    mod = mod + ((sign == '-') and -v or v)
  end
  -- 取高 / 取低
  local kh = rest:match('kh(%d+)')
  local kl = rest:match('kl(%d+)')
  if kh then keep, keepMode = tonumber(kh), 'high'
  elseif kl then keep, keepMode = tonumber(kl), 'low' end
  -- 优势 / 劣势：掷两颗取高 / 取低（标准 d20 规则，对任意面数同样生效）
  if rest:find('adv', 1, true) then count, keep, keepMode = 2, 1, 'high'
  elseif rest:find('dis', 1, true) then count, keep, keepMode = 2, 1, 'low' end
  if keep then
    if keep < 1 or keep > count then keep = count end
  end
  return { count = count, sides = sides, mod = mod, keep = keep, keepMode = keepMode, label = s }
end

--- 按骰子面数生成一次投掷结果
---@param parsed any 解析结果
---@param rng function 随机数生成器
---@return any 处理结果
local function roll(parsed, rng)
  local rolls = {}
  for _ = 1, parsed.count do
    rolls[#rolls + 1] = math.floor(rng() * parsed.sides) + 1
  end
  local kept = {}
  if parsed.keep then
    local sorted = {}
    for i, v in ipairs(rolls) do sorted[i] = v end
    table.sort(sorted, function(a, b)
      if parsed.keepMode == 'high' then return a > b end
      return a < b
    end)
    for i = 1, parsed.keep do kept[i] = sorted[i] end
  else
    for i, v in ipairs(rolls) do kept[i] = v end
  end
  local subtotal = 0
  for _, v in ipairs(kept) do subtotal = subtotal + v end
  return rolls, kept, subtotal + parsed.mod
end

-- d6 画点数，其它面数画数字。返回若干 <circle>，颜色固定（SVG 自包含，不跟主题）。
local PIPS = {
  [1] = { {0, 0} },
  [2] = { {-1, -1}, {1, 1} },
  [3] = { {-1, -1}, {0, 0}, {1, 1} },
  [4] = { {-1, -1}, {1, -1}, {-1, 1}, {1, 1} },
  [5] = { {-1, -1}, {1, -1}, {0, 0}, {-1, 1}, {1, 1} },
  [6] = { {-1, -1}, {1, -1}, {-1, 0}, {1, 0}, {-1, 1}, {1, 1} },
}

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

--- 生成骰子面的 SVG 片段
---@param value any 值
---@param sides any 面数
---@param index number 索引
---@param total any 总数
---@return any 处理结果
local function die_svg(value, sides, index, total)
  local size, gap, r = 64, 12, 28
  local x = 12 + (index - 1) * (size + gap)
  local y = 46
  local L = {}
  L[#L + 1] = '<g>'
  L[#L + 1] = '<rect x="' .. x .. '" y="' .. y .. '" rx="10" width="' .. size .. '" height="' .. size
    .. '" fill="#fffdf7" stroke="#E0B15C" stroke-width="2"/>'
  if sides == 6 and PIPS[value] then
    local cx, cy, step = x + size / 2, y + size / 2, 15
    for _, p in ipairs(PIPS[value]) do
      L[#L + 1] = '<circle cx="' .. (cx + p[1] * step) .. '" cy="' .. (cy + p[2] * step)
        .. '" r="5.5" fill="#8B5E3C"/>'
    end
  else
    L[#L + 1] = '<text x="' .. (x + size / 2) .. '" y="' .. (y + size / 2 + 7)
      .. '" font-size="' .. (value >= 100 and 22 or 26) .. '" font-family="sans-serif" font-weight="bold"'
      .. ' fill="#8B5E3C" text-anchor="middle">' .. value .. '</text>'
  end
  L[#L + 1] = '</g>'
  return table.concat(L)
end

--- 把棋盘渲染为 SVG
---@param parsed any 解析结果
---@param rolls table 投掷结果列表
---@param kept any 保留项
---@param total any 总数
---@param reason any 原因
---@return string SVG 文本
local function render_svg(parsed, rolls, kept, total, reason)
  local dieCount = math.min(#rolls, 8)
  local width = math.max(240, 24 + dieCount * (64 + 12))
  local height = 132
  local L = {}
  L[#L + 1] = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' .. width .. ' ' .. height
    .. '" width="100%" style="background:#FFF6E5;border-radius:10px">'
  L[#L + 1] = '<text x="12" y="26" font-size="14" font-family="sans-serif" fill="#8B5E3C">'
    .. esc(parsed.label) .. (reason ~= '' and (' · ' .. esc(reason)) or '') .. '</text>'
  for i = 1, dieCount do
    L[#L + 1] = die_svg(rolls[i], parsed.sides, i, total)
  end
  if #rolls > 8 then
    L[#L + 1] = '<text x="' .. (width - 12) .. '" y="86" font-size="12" font-family="sans-serif"'
      .. ' fill="#A9845A" text-anchor="end">…共' .. #rolls .. '颗</text>'
  end
  local keptNote = parsed.keep and (' · 取' .. (parsed.keepMode == 'high' and '高' or '低') .. parsed.keep) or ''
  local modNote = parsed.mod ~= 0 and (parsed.mod > 0 and ('+' .. parsed.mod) or tostring(parsed.mod)) or ''
  L[#L + 1] = '<text x="12" y="122" font-size="18" font-family="sans-serif" font-weight="bold" fill="#C0562E">'
     .. keptNote .. modNote .. '</tspan></text>'
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

--- 加载历史记录
---@return table 历史记录列表
local function load_history()
  local raw = chat_get(K_HISTORY)
  if raw == '' then return {} end
  local ok, list = pcall(json.decode, raw)
  if ok and type(list) == 'table' then return list end
  return {}
end

--- 保存历史记录
---@param list table 列表
---@return any 处理结果
local function save_history(list)
  while #list > MAX_HISTORY do table.remove(list) end
  chat_set(K_HISTORY, json.encode(list))
end

-- 画布选择页的骰式清单：label 是按钮文字，notation 通过自定义 args 回传，icon 是 SVG path 的 d。
-- 图标是简单几何骰子轮廓，宿主 PluginIconSvg.renderPath 会按 bounds 缩放着色。
local PANEL_CHOICES = {
  { label = 'd4',  notation = 'd4',  icon = 'M50 8 L92 84 L8 84 Z' },
  { label = 'd6',  notation = 'd6',  icon = 'M20 16 L80 16 L84 80 L16 80 Z' },
  { label = 'd8',  notation = 'd8',  icon = 'M50 8 L88 50 L50 92 L12 50 Z' },
  { label = 'd12', notation = 'd12', icon = 'M50 8 L86 28 L86 72 L50 92 L14 72 L14 28 Z' },
  { label = 'd20', notation = 'd20', icon = 'M50 8 L88 30 L88 70 L50 92 L12 70 L12 30 Z' },
  { label = '2d6', notation = '2d6', icon = 'M12 24 H44 V56 H12 Z M56 24 H88 V56 H56 Z' },
}

--- 生成结果面板的 SVG
---@return any 处理结果
-- 选骰式页的 SVG：一列骰子轮廓 + 提示，主要交互交给 panel.buttons。
local function panel_svg()
  local L = {}
  L[#L + 1] = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 120" width="100%" style="background:#FFF6E5;border-radius:10px">'
  L[#L + 1] = '<text x="150" y="48" font-size="20" font-family="sans-serif" font-weight="bold" fill="#C0562E" text-anchor="middle">选一个骰式</text>'
  L[#L + 1] = '<text x="150" y="78" font-size="13" font-family="sans-serif" fill="#8B5E3C" text-anchor="middle">下方按钮点一下就掷 · 支持 d20 / 2d6 / 4d6kh3 等写法</text>'
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

--- 生成结果面板
---@return string 结果 JSON
-- 画布选择页入口：产出骰式按钮（自定义 args）+ 历史 / 退出。
local function do_panel()
  local buttons = {}
  for _, choice in ipairs(PANEL_CHOICES) do
    buttons[#buttons + 1] = {
      id = 'roll_' .. choice.notation,
      label = choice.label,
      args = json.encode({ notation = choice.notation }),
      icon = choice.icon,
      style = 'primary',
    }
  end
  buttons[#buttons + 1] = { id = 'history', label = '掷骰历史', action = 'history' }
  buttons[#buttons + 1] = { id = 'exit', label = '退出', action = 'stop', exit = true }
  return json.encode({
    ok = true,
    content = '骰子选择页',
    direct_reply = { text = '选个骰式，或直接说「掷 d20」。', svg = panel_svg() },
    panel = { text = '选一个骰式掷骰', done = false, buttons = buttons },
  })
end

--- 执行掷骰逻辑并返回结果
---@param args table 参数表
---@return string 结果 JSON
local function do_roll(args)
  local parsed = parse_notation(args.notation or args.expression or args.dice or '')
  if not parsed then
    return json.encode({
      ok = false,
      error = '看不懂这个骰式。用 NdM 写法，比如 d20、2d6+3、4d6kh3（取高三颗）、2d20adv（优势）。',
    })
  end
  local rng = make_rng(next_seed(args))
  local rolls, kept, total = roll(parsed, rng)
  local reason = tostring(args.reason or args.purpose or '')
  local svg = render_svg(parsed, rolls, kept, total, reason)

  local history = load_history()
  table.insert(history, 1, {
    notation = parsed.label,
    total = total,
    rolls = rolls,
    at = (type(host_now) == 'function') and host_now() or millis(),
  })
  save_history(history)

  local text = '掷 ' .. parsed.label .. ' → ' .. total
    .. '（' .. table.concat(rolls, ' + ') .. (parsed.mod ~= 0 and (' ' .. (parsed.mod > 0 and '+' or '') .. parsed.mod) or '') .. '）'
  if reason ~= '' then text = reason .. '：' .. text end

  return json.encode({
    ok = true,
    tool = 'roll_dice',
    notation = parsed.label,
    rolls = rolls,
    kept = kept,
    modifier = parsed.mod,
    total = total,
    history_count = #history,
    content = text,
    direct_reply = { text = text, svg = svg },
    -- panel 只在画布选择页生效；聊天里模型调用时宿主忽略这段，不影响原有上屏。
    panel = {
      text = text,
      done = false,
      buttons = {
        { id = 'again', label = '再掷一次', args = json.encode({ notation = parsed.label }), icon = PANEL_CHOICES[5].icon, style = 'primary' },
        { id = 'change', label = '换骰式', action = 'panel' },
        { id = 'exit', label = '退出', action = 'stop', exit = true },
      },
    },
  })
end

--- 查看历史记录
---@return string 结果 JSON
local function do_history()
  local history = load_history()
  if #history == 0 then
    return json.encode({ ok = true, tool = 'dice_history', count = 0, content = '这个会话还没有掷过骰。' })
  end
  local lines = {}
  for i, item in ipairs(history) do
    local vals = {}
    for _, v in ipairs(item.rolls or {}) do vals[#vals + 1] = tostring(v) end
    lines[#lines + 1] = i .. '. ' .. tostring(item.notation) .. ' = ' .. tostring(item.total)
      .. ' (' .. table.concat(vals, ',') .. ')'
  end
  return json.encode({
    ok = true,
    tool = 'dice_history',
    count = #history,
    content = '本会话最近 ' .. #history .. ' 次掷骰：\n' .. table.concat(lines, '\n'),
    direct_reply = { text = '本会话最近 ' .. #history .. ' 次掷骰：\n' .. table.concat(lines, '\n') },
  })
end

--- 执行clear
---@return string 结果 JSON
local function do_clear()
  save_history({})
  chat_set(K_SEQ, '')
  return json.encode({ ok = true, tool = 'dice_clear', cleared = true, content = '已清空本会话的掷骰记录。' })
end

--- 声明本插件提供的全部工具规格 JSON 数组
---@return string 工具规格 JSON 数组
function specs()
  return json.encode({
    {
      name = 'roll_dice',
      brief = '掷骰检定：跑团 / 判定场景掷骰，NdM 写法',
      description = '用户要掷骰 / 做检定时调用。notation 用 NdM 写法：d20、2d6、2d6+3、'
        .. '4d6kh3（取高三颗）、2d6kl1（取低一颗）、2d20adv / dis（优势 / 劣势，掷两颗取高 / 低）。'
        .. '可选 reason 说明检定事由。结果会直接上屏，你不用再复述点数；'
        .. '自然地接住结果继续陪对方玩或推进剧情即可。历史按会话隔离，可用 action=history 查看。',
      parameters = { type = 'object', properties = {
        notation = { type = 'string', description = '骰式，如 d20 / 2d6+3 / 4d6kh3 / 2d20adv' },
        reason = { type = 'string', description = '检定事由，如「敏捷鉴定」「攻击掷骰」' },
        action = { type = 'string', description = 'roll=掷骰（默认）/ history=看本会话历史 / clear=清空历史 / panel=画布选骰式页' },
        seed = { type = 'integer', description = '可选：固定随机种子，一般不要填' },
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
  if name ~= 'roll_dice' then
    return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
  end
  local action = tostring(args.action or 'roll')
  if action == 'panel' then return do_panel() end
  -- 画布退出时宿主会调用 review / stop 收尾；骰子无棋谱、无对局状态，回空即可，别当坏骰式处理。
  if action == 'review' then return json.encode({ ok = true, review = '' }) end
  if action == 'stop' then return json.encode({ ok = true, stopped = true }) end
  if action == 'history' then return do_history() end
  if action == 'clear' then return do_clear() end
  return do_roll(args)
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return handle_tool('roll_dice', args_json) end
