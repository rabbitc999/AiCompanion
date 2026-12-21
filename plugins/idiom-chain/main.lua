-- 成语接龙：复用猜拳的状态机（idle / await_user / await_ai）+ 会话隔离存储。
-- 只有 AI 明确调用 idiom_start 开局后插件才生效；idle 时 on_outbound 返回空、on_prompt 静默，
-- 普通聊天不会被误当成接龙。
-- 与猜拳不同：用户出的成语不隐藏（AI 本来就要看到才能接），on_outbound 只把它抽出来暂存，
-- 供 idiom_play 判定时读取；接龙链和用字记录都按会话隔离存 host_chat_set。
local C = require('chain')

local K_STATE = 'idiom.state'
local K_USER = 'idiom.user'         -- 用户刚出的成语（await_ai 时暂存）
local K_LAST = 'idiom.last'         -- 上一次接上的成语（用于校验下一手首字）
local K_CHAIN = 'idiom.chain'       -- JSON 数组：接龙链
local K_USED = 'idiom.used'         -- JSON 数组：已用成语（防重复）

--- 从会话隔离缓存读取数据
---@param k string 键名
---@return string 缓存数据或空串
local function chat_get(k) return type(host_chat_get) == 'function' and host_chat_get(k) or '' end
--- 向会话隔离缓存写入数据
---@param k string 键名
---@param v any 数值
---@return table|any 处理结果
local function chat_set(k, v) if type(host_chat_set) == 'function' then host_chat_set(k, v) end end

--- 加载牌堆
---@return table 牌堆列表
local function load_deck()
  if type(host_read_asset) == 'function' then
    local raw = host_read_asset('data/idioms.json')
    if raw then
      local ok, list = pcall(json.decode, raw)
      if ok and type(list) == 'table' and #list > 0 then return list end
    end
  end
  -- 兜底词库（包内文件读不到也不能让游戏崩）
  return { '一心一意', '意气风发', '发扬光大', '大显身手', '手到擒来', '来之不易', '易如反掌',
    '掌上明珠', '珠光宝气', '气象万千', '千军万马', '马到成功', '功德无量', '量力而行',
    '行云流水', '水到渠成', '成千上万', '万事如意', '心想事成' }
end
C.set_deck(load_deck())

--- 返回当前对局状态
---@return table 对局状态
local function state()
  local s = chat_get(K_STATE)
  return (s == C.AWAIT_USER or s == C.AWAIT_AI) and s or C.IDLE
end
--- 设置对局状态
---@param s string 字符串
---@return table|any 处理结果
local function set_state(s) chat_set(K_STATE, s) end

--- 从缓存加载数组
---@param k string 键名
---@return table 数组
local function load_arr(k)
  local raw = chat_get(k)
  if raw == '' then return {} end
  local ok, v = pcall(json.decode, raw)
  if ok and type(v) == 'table' then return v end
  return {}
end

--- 构造已用词语查找表
---@return table|any 处理结果
local function used_map()
  local m = {}
  for _, w in ipairs(load_arr(K_USED)) do m[w] = true end
  return m
end

--- 重置对局状态
---@return table|any 处理结果
local function reset()
  chat_set(K_USER, '')
  chat_set(K_LAST, '')
  chat_set(K_CHAIN, '')
  chat_set(K_USED, '')
  set_state(C.IDLE)
end

local STOP_WORDS = {
  '不玩', '别玩', '不接', '别接', '不下', '别下', '不想玩', '不想接', '不想下',
  '停', '停止', '停下', '停了', '结束', '退出', '不来了', '算了',
}
--- 判断文本是否表达停止意图
---@param text string 文本
---@return boolean 是否表达停止意图
local function wants_stop(text)
  text = tostring(text or '')
  for _, w in ipairs(STOP_WORDS) do
    if text:find(w, 1, true) then return true end
  end
  return false
end

local CN_PUNCT = { '，', '、', '。', '；', '：', '！', '？', '～', '—', '（', '）', '《', '》' }
--- 规范化意图文本
---@param text string 文本
---@return table|any 处理结果
local function normalize_intent(text)
  local t = (tostring(text or ''):gsub("[%s,.;!?~%-_'\"()]", ""))
  for _, p in ipairs(CN_PUNCT) do t = t:gsub(p, '') end
  return t
end
--- 判断文本是否表达开始意图
---@param text string 文本
---@return boolean 是否表达开始意图
local function wants_start(text)
  if wants_stop(text) then return false end
  local t = normalize_intent(text)
  for _, w in ipairs({ '成语接龙', '接龙', '成语接', '玩成语' }) do
    if t:find(w, 1, true) then return true end
  end
  return false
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

--- 生成成语接龙链条的 SVG
---@param chain any 链条
---@param invalidNext any 非法后继
---@return table|any 处理结果
-- 接龙链 SVG：最多显示最近 8 条，竖向排列。
local function chain_svg(chain, invalidNext)
  local w = 300
  local shown = {}
  for i = math.max(1, #chain - 7), #chain do shown[#shown + 1] = chain[i] end
  local rowH = 30
  local h = 54 + math.max(1, #shown) * rowH + (invalidNext and 26 or 0)
  local L = {}
  L[#L + 1] = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' .. w .. ' ' .. h
    .. '" width="100%" style="background:#F3F7F2;border-radius:10px">'
  L[#L + 1] = '<text x="14" y="26" font-size="15" font-family="sans-serif" font-weight="bold" fill="#4A7A5A">成语接龙 · 已接 ' .. #chain .. ' 个</text>'
  for i, item in ipairs(shown) do
    local y = 50 + (i - 1) * rowH
    local who = item.who == 'ai' and '我' or '你'
    local color = item.who == 'ai' and '#3E8E6B' or '#C0562E'
    L[#L + 1] = '<text x="14" y="' .. (y + 18) .. '" font-size="14" font-family="sans-serif" fill="' .. color .. '">'
      .. who .. '：' .. esc(item.word) .. '</text>'
  end
  if invalidNext then
    L[#L + 1] = '<text x="14" y="' .. (54 + math.max(1, #shown) * rowH + 16)
      .. '" font-size="12" font-family="sans-serif" fill="#C0562E">' .. esc(invalidNext) .. '</text>'
  end
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

--- on_outbound hook：在消息发出前做轻量处理
---@param ctx_json string 上下文 JSON 字符串
---@return string 处理后的上下文 JSON
-- 出站：await_user 时从用户文本抽成语暂存；不改写原文（AI 需要看到成语）。
function on_outbound(ctx_json)
  local st = state()
  if not C.in_game(st) then return '' end
  local ok, ctx = pcall(json.decode, ctx_json or '{}')
  if not ok or type(ctx) ~= 'table' then return '' end
  local text = tostring(ctx.text or '')

  if wants_stop(text) then
    reset()
    return '用户说不想玩成语接龙了，这局已经结束。别再接龙，也别调用成语工具；正常回应就好。'
  end
  if st ~= C.AWAIT_USER then return '' end

  local word = C.extract(text)
  if word == '' then
    return '成语接龙进行中，用户还没出一个四字成语。自然地请对方说一个四字成语开头，别自己先出。'
  end
  local used = used_map()
  if used[word] then
    return '用户说的「' .. word .. '」刚才已经用过了（成语接龙不能重复）。自然地提醒对方换一个，别接这个。'
  end
  if not C.in_deck(word) then
    -- 未收录也能玩，只给 AI 一句温和提示，不拦。
    chat_set(K_USER, word)
    set_state(C.AWAIT_AI)
    return '用户出了一个四字成语「' .. word .. '」（可能不在常见词库里，但按字面接龙即可）。'
      .. '请接一个四字成语，首字要和「' .. C.last_char(word) .. '」相同，然后调用 idiom_play 工具把你接的成语传给我。'
  end
  chat_set(K_USER, word)
  set_state(C.AWAIT_AI)
  return '用户出了成语「' .. word .. '」。请接一个四字成语，首字要和「' .. C.last_char(word)
    .. '」相同，然后调用 idiom_play 工具把你接的成语传给我。'
end

--- on_prompt hook：按上下文决定注入的提示词片段
---@param ctx_json string 上下文 JSON 字符串
---@return string 含 inject_skill/fragment 的 JSON
-- 提示词：idle 明确意图时加载 SKILL 并引导开局；对局中给出状态提示。
function on_prompt(ctx_json)
  local st = state()
  if st == C.IDLE then
    local ok, ctx = pcall(json.decode, ctx_json or '{}')
    local text = (ok and type(ctx) == 'table') and tostring(ctx.text or '') or ''
    if wants_start(text) then
      return json.encode({
        inject_skill = true,
        fragment = '用户明确想玩成语接龙。请立即调用 idiom_start 工具开局，不要只用文字答应。开局后请用户先出一个四字成语。',
      })
    end
    return json.encode({ inject_skill = false, fragment = '' })
  end
  if st == C.AWAIT_AI then
    local user = chat_get(K_USER)
    local last = (user ~= '') and C.last_char(user) or ''
    return json.encode({
      inject_skill = false,
      fragment = '成语接龙进行中。用户出了「' .. user .. '」，你要接的四字成语首字必须是「' .. last
        .. '」。想好后调用 idiom_play 工具，把你接的成语通过 word 参数传给我；工具会判定接得对不对。'
        .. '如果一时想不出，可以如实说卡住了，别编一个不像成语的词。' ..
           '现在不要调用 idiom_start（对局中开局会被拒绝，也不会清掉当前接龙链）。',
    })
  end
  -- await_user：等用户出成语
  local last = chat_get(K_LAST)
  return json.encode({
    inject_skill = false,
    fragment = '成语接龙已开始，等用户出一个四字成语'
      .. ((last ~= '') and ('（你上次接的是「' .. last .. '」，对方要接首字「' .. C.last_char(last) .. '」）') or '')
      .. '。用户出成语后你再接，现在先等他出，也不要调用 idiom_start。',
  })
end

--- 声明本插件提供的全部工具规格 JSON 数组
---@return string 工具规格 JSON 数组
function specs()
  return json.encode({
    {
      name = 'idiom_start',
      brief = '开始一局成语接龙（只有用户明确想玩时才调用）',
      description = '用户明确说想玩成语接龙时调用本工具开局。调用后引导用户先说一个四字成语。'
        .. '平时不要调用，插件默认关闭。对局进行中（等用户出成语或等 AI 接龙）不要调用本工具：' ..
           '调用会被拒绝，不会重发开局提示，也不会清掉当前接龙链。想重开先结束当前对局。',
      parameters = { type = 'object', properties = json.object() },
    },
    {
      name = 'idiom_play',
      brief = '成语接龙中提交你接的四字成语并判定',
      description = '只有在成语接龙对局中（idiom_start 之后、用户已出成语）才调用。'
        .. '参数 word 填你接的四字成语（首字必须和对方成语的尾字相同）。'
        .. '模型常写成 idiom / choice / answer，这里都接受。工具会校验字形、首尾相接与是否重复，'
        .. '并把接龙链直接上屏。判定失败会返回原因，按提示重接一次，别反复重试。',
      parameters = { type = 'object', properties = {
        word = { type = 'string', description = '你接的四字成语，如「意气风发」' },
        idiom = { type = 'string', description = 'word 的别名' },
      } },
    },
    {
      name = 'idiom_stop',
      brief = '结束当前成语接龙对局',
      description = '用户明确说不想玩 / 停 / 结束时调用，清空本局状态回到 idle。'
        .. '不要在普通聊天里调用。用户在出站文本里说结束时插件也会自动收尾。',
      parameters = { type = 'object', properties = json.object() },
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

  if name == 'idiom_start' then
    -- 分支保护：模型误调 start 时不能 reset 当前接龙链，也不能重发开局提示。
    local st = state()
    if C.in_game(st) then
      local nextStep = (st == C.AWAIT_AI)
        and '用户已经出成语，请直接调用 idiom_play 接龙。'
        or '用户还没出成语，请等用户先出；不要替他出。'
      local guidance = (st == C.AWAIT_AI)
        and '用户已经出成语。请立即调用一次 idiom_play，参数 word 填你接的四字成语；' ..
             '不要调用 idiom_start，也不要把流程说明转述给用户。'
        or '用户还没出成语。本轮不要调用任何工具，自然回复并等待用户出成语；' ..
           '不要调用 idiom_start 或 idiom_play，也不要把流程说明转述给用户。'
      return json.encode({
        ok = false,
        already_started = true,
        state = st,
        -- 流程引导：宿主不当成插件故障，直接纠正下一轮工具选择。
        flow_guide = true,
        guidance = guidance,
        content = '成语接龙已经开始，不能重开，当前接龙链未改变。' .. nextStep ..
                  '如果对方明确要结束，先调用 idiom_stop，再重新开局。',
      })
    end
    reset()
    set_state(C.AWAIT_USER)
    return json.encode({
      ok = true,
      content = '成语接龙已开始，等用户出成语。',
      direct_reply = { text = '好呀，成语接龙开局！你先说一个四字成语吧～' },
    })
  end

  if name == 'idiom_stop' then
    local was = C.in_game(state())
    reset()
    return json.encode({
      ok = true, stopped = true,
      content = was and '成语接龙已结束。' or '当前没有进行中的接龙，已保持未开局状态。',
    })
  end

  if name == 'idiom_play' then
    local st = state()
    if st == C.IDLE then
      return json.encode({
        ok = false,
        state = st,
        flow_guide = true,
        guidance = '现在没有进行中的接龙。若用户明确想玩，请调用一次 idiom_start 开局；' ..
                   '否则本轮不要调用任何工具，直接正常回复。',
        content = '现在没有进行中的接龙。如果想玩，请先调用 idiom_start 开局，' ..
                  '等对方出成语后再调用 idiom_play；不要反复重试。',
      })
    end
    if st == C.AWAIT_USER then
      return json.encode({
        ok = false,
        state = st,
        flow_guide = true,
        guidance = '用户还没出成语。本轮不要调用任何工具，自然回复并等待用户出成语，不要反复调用 idiom_play。',
        content = '用户还没出成语，先等他出；现在调用 idiom_play 会失败，不要反复重试。',
      })
    end
    local user = chat_get(K_USER)
    if user == '' then
      return json.encode({
        ok = false,
        flow_guide = true,
        guidance = '用户还没出成语。本轮不要调用任何工具，等用户明确出成语后再处理。',
        content = '用户还没出成语，先等他出。',
      })
    end
    local word = tostring(args.word or args.idiom or args.choice or args.answer or '')
    local linked, reason = C.link_ok(user, word)
    if not linked then
      local msg = (reason == 'bad_shape')
        and '你接的不是四字成语（或含非汉字），请换一个真正的四字成语。'
        or ('首字要接「' .. C.last_char(user) .. '」，你接的「' .. word .. '」对不上，请重接一次。')
      return json.encode({ ok = false, error = msg, reason = reason })
    end
    local used = used_map()
    if used[word] then
      return json.encode({ ok = false, error = '「' .. word .. '」已经用过了，换一个没用过的成语。', reason = 'used' })
    end

    -- 落链：先记用户这条（若还没记），再记 AI 这条
    local chain = load_arr(K_CHAIN)
    if #chain == 0 or chain[#chain].word ~= user then
      chain[#chain + 1] = { word = user, who = 'user' }
      used[user] = true
    end
    chain[#chain + 1] = { word = word, who = 'ai' }
    used[word] = true
    chat_set(K_CHAIN, json.encode(chain))
    local usedArr = {}
    for w in pairs(used) do usedArr[#usedArr + 1] = w end
    chat_set(K_USED, json.encode(usedArr))
    chat_set(K_LAST, word)
    chat_set(K_USER, '')
    set_state(C.AWAIT_USER)

    local text = '接得好！「' .. user .. '」→「' .. word .. '」，轮到对方接「' .. C.last_char(word) .. '」开头。'
    local svg = chain_svg(chain, '')
    return json.encode({
      ok = true, tool = 'idiom_play', word = word, user = user,
      next_char = C.last_char(word), chain_len = #chain,
      content = text,
      direct_reply = { text = text, svg = svg },
    })
  end

  return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return handle_tool('idiom_play', args_json) end
