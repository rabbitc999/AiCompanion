-- TRPG 骰子：掷骰检定，会话隔离。
-- 纯工具型插件：模型在跑团 / 判定场景调用 roll_dice，结果用 direct_reply 直接上屏，
-- 不赌 tool_calls 回填后模型还会补话（deepseek-flash 常吐空白）。
-- 随机源：自实现 LCG，不依赖 math.randomseed 的进程全局状态；种子 = host_millis +
-- 会话内递增序号，保证同一会话连掷不重复、不同会话互不干扰。测试可传 seed 固定结果。
-- 掷骰历史存 host_chat_set('dice.history')，按会话隔离，最多保留 20 条。

local K_HISTORY = 'dice.history'
local K_SEQ = 'dice.seq'
local MAX_HISTORY = 20

local function chat_get(k) return type(host_chat_get) == 'function' and host_chat_get(k) or '' end
local function chat_set(k, v) if type(host_chat_set) == 'function' then host_chat_set(k, v) end end
local function millis()
  if type(host_millis) == 'function' then return tonumber(host_millis()) or 0 end
  return 0
end

-- 乘法同余（Park-Miller），纯 Lua、跨版本一致，避免平台 math.random 差异。
local function make_rng(seed)
  local s = math.floor(tonumber(seed) or 1) % 2147483647
  if s <= 0 then s = s + 2147483646 end
  return function()
    s = (s * 16807) % 2147483647
    return s / 2147483647
  end
end

local function next_seed(args)
  if args.seed ~= nil then return tonumber(args.seed) or 1 end
  local seq = (tonumber(chat_get(K_SEQ)) or 0) + 1
  chat_set(K_SEQ, tostring(seq))
  return millis() + seq * 104729
end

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

local function esc(s)
  return tostring(s or ''):gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;'):gsub('"', '&quot;')
end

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
    .. '合计 ' .. total .. '<tspan font-size="12" fill="#A9845A">' .. keptNote .. modNote .. '</tspan></text>'
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

local function load_history()
  local raw = chat_get(K_HISTORY)
  if raw == '' then return {} end
  local ok, list = pcall(json.decode, raw)
  if ok and type(list) == 'table' then return list end
  return {}
end

local function save_history(list)
  while #list > MAX_HISTORY do table.remove(list) end
  chat_set(K_HISTORY, json.encode(list))
end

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
  })
end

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

local function do_clear()
  save_history({})
  chat_set(K_SEQ, '')
  return json.encode({ ok = true, tool = 'dice_clear', cleared = true, content = '已清空本会话的掷骰记录。' })
end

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
        action = { type = 'string', description = 'roll=掷骰（默认）/ history=看本会话历史 / clear=清空历史' },
        seed = { type = 'integer', description = '可选：固定随机种子，一般不要填' },
      } },
    },
  })
end

function handle_tool(name, args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  if name ~= 'roll_dice' then
    return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
  end
  local action = tostring(args.action or 'roll')
  if action == 'history' then return do_history() end
  if action == 'clear' then return do_clear() end
  return do_roll(args)
end

function handle(args_json) return handle_tool('roll_dice', args_json) end
