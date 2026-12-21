-- 围棋对弈：19 路标准棋盘。提子 / 禁自杀 / 简单劫，终局中国数子法（贴目 6.5）。
-- 棋局状态存进 host_chat_*（按会话隔离），每个角色 / 会话各下一盘、互不串。
-- 每次调用返回一张带坐标的 SVG 棋面，直接上屏；终局后可标记死子重新结算。
-- 规则与 AI 分别拆到 modules/rules.lua（纯规则）与 modules/rl.lua（训练权重）。

local R = require('modules.rules')
local rl = require('modules.rl')

local N = R.N
local CELLS = R.CELLS
local EMPTY, BLACK, WHITE, PASS = R.EMPTY, R.BLACK, R.WHITE, R.PASS
local STATE_KEY = 'go.state'

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
local function setting(key, fallback)
  local v = type(host_setting) == 'function' and host_setting(key) or ''
  if v == nil or v == '' then return fallback end
  return tostring(v)
end

-- SVG 棋面几何：19 路用较小格距，tap 点击换算与 render_svg 共享这组常量（单一真相源）
local CELL_PX, MARGIN_PX = 26, 32
local BOARD_PX = MARGIN_PX * 2 + CELL_PX * (N - 1)

--- 返回相反颜色或方向
---@param c number 列号
---@return string|number 相反颜色或方向
local function opposite(c) return R.opposite(c) end

-- 用户主动结束：三款游戏插件共用同一组口语判定。只在有棋局时检查，
-- idle 时即使文本里含「停 / 石头」也照原样发，不误伤普通聊天。
local STOP_WORDS = {
  '停', '停止', '停下', '停了', '结束', '退出', '不玩', '别玩',
  '不下', '别下', '不想玩', '不想下', '不来了', '算了',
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

-- 未开局时只在 Prompt 里提醒模型「用户明确想下棋」，不自己建棋局。
local CN_PUNCT = { '，', '、', '。', '；', '：', '！', '？', '～', '—', '（', '）', '《', '》' }
--- 判断文本是否表达开始意图
---@param text string 文本
---@return boolean 是否表达开始意图
local function wants_start(text)
  if wants_stop(text) then return false end
  local t = (tostring(text or ''):gsub("[%s,.;!?~%-_'\"()]", ""))
  for _, p in ipairs(CN_PUNCT) do t = t:gsub(p, '') end
  -- 对局结束后的「棋谱点评 / 复盘」是请 AI 评价，不是要重新开局；别误触开局提示。
  for _, w in ipairs({ '棋谱', '点评', '复盘', '完整棋谱' }) do
    if t:find(w, 1, true) then return false end
  end
  for _, w in ipairs({ '围棋', '下围棋', '弈棋', '对弈' }) do
    if t:find(w, 1, true) then return true end
  end
  return false
end

-- 列字母：A~T 跳过 I（围棋记谱惯例，避免和 1 混）。行 1~19。
local COLS = 'ABCDEFGHJKLMNOPQRST'
--- 列索引转字母
---@param c number 列号
---@return any 处理结果
local function col_letter(c) return COLS:sub(c + 1, c + 1) end
--- 把列字母转索引
---@param s string 字符串
---@return any 处理结果
local function parse_col(s)
  s = tostring(s or ''):upper()
  local i = COLS:find(s, 1, true)
  if i then return i - 1 end
  if s:match('^%d+$') then
    local n = tonumber(s)
    if n and n >= 1 and n <= 19 then return n - 1 end
  end
  return nil
end
--- 把棋子代码转换为名称
---@param c number 列号
---@return any 处理结果
local function stone_name(c) return c == BLACK and '黑棋' or '白棋' end

--- 把点击坐标转换为棋盘位置
---@param nx number 新横坐标
---@param ny number 新纵坐标
---@return any 处理结果
-- 把原生棋盘点击的 0~1 相对坐标换算成格号（1..361）
local function tap_to_pos(nx, ny)
  if type(nx) ~= 'number' or type(ny) ~= 'number' then return nil end
  if nx < 0 or nx > 1 or ny < 0 or ny > 1 then return nil end
  local c = math.floor((nx * BOARD_PX - MARGIN_PX) / CELL_PX + 0.5)
  local r = math.floor((ny * BOARD_PX - MARGIN_PX) / CELL_PX + 0.5)
  if not R.inboard(r, c) then return nil end
  return R.idx(r, c)
end

-- ---------- 经典引擎（手写启发式）----------

--- 构造可复现的伪随机数生成器
---@param seed number 种子
---@return function 随机数生成器
local function make_rng(seed)
  local x = (seed or 1) % 4294967296
  return function()
    x = (x * 1664525 + 1013904223) % 4294967296
    return x / 4294967296
  end
end

--- 经典难度下选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param seed number 种子
---@param ko_point any 劫争位置
---@return table|any 处理结果
-- 经典：优先提子 / 打吃 / 中心，按难度加噪声。纯规则驱动，不用训练权重。
local function classic_choose(board, side, difficulty, seed, ko_point)
  local noise_by_level = { easy = 12, medium = 8, hard = 4 }
  local cfg = noise_by_level[difficulty] or 8
  local rand = make_rng(seed)
  local opp = opposite(side)
  local best, best_score = PASS, -1e9
  for _, pos in ipairs(R.candidates(board)) do
    if pos ~= ko_point then
      local res = R.play_move(board, pos, side)
      if res then
        local r, c = R.rc(pos)
        local score = (18 - math.abs(r - 9) - math.abs(c - 9)) * 0.5
        score = score + #res.captured * 60
        local friends, enemies = 0, 0
        for _, q in ipairs(R.neighbors(pos)) do
          if board[q] == side then friends = friends + 1
          elseif board[q] == opp then
            enemies = enemies + 1
            local g = R.group_and_liberties(res.board, q)
            if #g.liberties == 1 then score = score + 8 end
          end
        end
        score = score + friends * 1.5 + enemies * 2.0 + (rand() - 0.5) * cfg
        if score > best_score then best_score = score; best = pos end
      end
    end
  end
  return best
end

--- 按难度与引擎选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param engine string|table 引擎
---@param seed number 种子
---@param ko_point any 劫争位置
---@return table|any 处理结果
-- 统一落子入口：按设置选经典启发式或训练权重引擎；避开劫争禁止点。
local function ai_move(board, side, difficulty, engine, seed, ko_point)
  local pos
  if engine == 'rl' then
    pos = rl.choose(board, side, difficulty, seed)
  else
    pos = classic_choose(board, side, difficulty, seed, ko_point)
  end
  -- 劫争：AI 也不能立刻回提禁止点
  if pos == ko_point and pos ~= PASS then
    pos = classic_choose(board, side, difficulty, seed + 1, ko_point)
  end
  return pos
end

--- 读取模型调用相关设置
---@return any 处理结果
local function ai_settings()
  local engine = setting('ai_engine', 'classic')
  if engine ~= 'rl' then engine = 'classic' end
  local difficulty = setting('difficulty', 'medium')
  if rl.LEVELS[difficulty] == nil and difficulty ~= 'easy' and difficulty ~= 'hard' then
    difficulty = 'medium'
  end
  local review = setting('review_enabled', 'true') ~= 'false'
  local player_side = setting('player_side', 'black') == 'white' and WHITE or BLACK
  return engine, difficulty, review, player_side
end

-- ---------- SVG 棋面 ----------

--- 转义 XML/HTML 特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function esc(s)
  s = tostring(s or '')
  if not s:find('[&<>]') then return s end
  return s:gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;')
end

--- 把棋盘渲染为 SVG
---@param st table 对局状态
---@param winner string|nil 获胜方
---@return string SVG 文本
local function render_svg(st, winner)
  local cell, m = CELL_PX, MARGIN_PX
  local size = BOARD_PX
  local L = {}
  -- data-board-game 让原生渲染层认出「这是可点开对弈页的棋盘」
  L[#L+1] = '<svg xmlns="http://www.w3.org/2000/svg" data-board-game="go" viewBox="0 0 ' .. size .. ' ' .. size .. '" width="100%" style="background:#F2D9A6;border-radius:8px">'
  -- 顶部状态条
  local status
  if winner == 'draw' then status = '和棋'
  elseif winner then status = stone_name(winner) .. '获胜！'
  elseif st.passes == 1 then status = '对方虚着 · 轮到你（可虚着应）'
  else status = '对局进行中 · 你执' .. (st.player_side == BLACK and '黑' or '白') end
  L[#L+1] = '<text x="' .. (size/2) .. '" y="19" font-size="13" font-weight="bold" text-anchor="middle" fill="#6B4A21">' .. esc(status) .. '</text>'

  -- 列字母（顶部）与行号（左侧）
  for c = 0, N - 1 do
    L[#L+1] = '<text x="' .. (m + c*cell) .. '" y="30" font-size="10" text-anchor="middle" fill="#7A5A2A">' .. col_letter(c) .. '</text>'
  end
  for r = 0, N - 1 do
    L[#L+1] = '<text x="' .. (m - 10) .. '" y="' .. (m + r*cell + 3) .. '" font-size="10" text-anchor="middle" fill="#7A5A2A">' .. (r + 1) .. '</text>'
  end

  -- 网格线
  local top, bottom = m, m + cell * (N - 1)
  for i = 0, N - 1 do
    local p = m + i * cell
    L[#L+1] = '<line x1="' .. m .. '" y1="' .. p .. '" x2="' .. bottom .. '" y2="' .. p .. '" stroke="#9B7B4A" stroke-width="0.8"/>'
    L[#L+1] = '<line x1="' .. p .. '" y1="' .. top .. '" x2="' .. p .. '" y2="' .. bottom .. '" stroke="#9B7B4A" stroke-width="0.8"/>'
  end
  -- 星位（19 路九个星位：3/9/15 行列的交点）
  for _, sr in ipairs({3, 9, 15}) do
    for _, sc in ipairs({3, 9, 15}) do
      L[#L+1] = '<circle cx="' .. (m + sc*cell) .. '" cy="' .. (m + sr*cell) .. '" r="2.2" fill="#7A5A2A"/>'
    end
  end
  -- 棋子：黑实心 / 白空心；最后一手画红圈；死子打叉
  for p = 1, CELLS do
    local v = st.board[p]
    if v ~= EMPTY then
      local r, c = R.rc(p)
      local x, y = m + c*cell, m + r*cell
      if v == BLACK then
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.46) .. '" fill="#1A1A1A" stroke="#000" stroke-width="0.5"/>'
        L[#L+1] = '<circle cx="' .. (x-3) .. '" cy="' .. (y-3) .. '" r="3" fill="#555" opacity="0.5"/>'
      else
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.46) .. '" fill="#FFFFFF" stroke="#888" stroke-width="0.7"/>'
      end
      if p == st.last then
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.30) .. '" fill="none" stroke="#E23B3B" stroke-width="1.8"/>'
      end
      if st.dead[p] then
        local d = cell * 0.28
        L[#L+1] = '<line x1="' .. (x-d) .. '" y1="' .. (y-d) .. '" x2="' .. (x+d) .. '" y2="' .. (y+d) .. '" stroke="#E23B3B" stroke-width="1.6"/>'
        L[#L+1] = '<line x1="' .. (x-d) .. '" y1="' .. (y+d) .. '" x2="' .. (x+d) .. '" y2="' .. (y-d) .. '" stroke="#E23B3B" stroke-width="1.6"/>'
      end
    end
  end
  -- 终局贴出数子结果
  if st.result then
    local rs = st.result
    local label = '数子：黑 ' .. rs.black .. ' 目 / 白 ' .. rs.white .. ' 目（含贴目 6.5）'
    L[#L+1] = '<text x="' .. (size/2) .. '" y="' .. (size - 8) .. '" font-size="11" text-anchor="middle" fill="#6B4A21">' .. esc(label) .. '</text>'
  end
  L[#L+1] = '</svg>'
  return table.concat(L, '')
end

-- ---------- 状态存取 ----------

--- 从缓存加载对局状态
---@return table 对局状态
local function load_state()
  local raw = type(host_chat_get) == 'function' and host_chat_get(STATE_KEY) or ''
  if raw == '' then return nil end
  local ok, st = pcall(json.decode, raw)
  if not ok or type(st) ~= 'table' or type(st.board) ~= 'table' or #st.board ~= CELLS then return nil end
  if type(st.dead) ~= 'table' then st.dead = {} end
  if type(st.moves) ~= 'table' then st.moves = {} end
  return st
end

--- 把对局状态写入缓存
---@param st table 对局状态
---@return nil 无返回值
local function save_state(st)
  if type(host_chat_set) == 'function' then host_chat_set(STATE_KEY, json.encode(st)) end
end

--- 判断是否记录了上一手
---@param st table 对局状态
---@return boolean 判断结果
local function has_last(st) return type(st.last) == 'number' and st.last >= 1 end
--- 返回上一手的标记文本
---@param st table 对局状态
---@return any 处理结果
local function last_move_label(st)
  if not has_last(st) then return '' end
  local r, c = R.rc(st.last)
  return stone_name(st.last_color) .. '落在 ' .. col_letter(c) .. (r + 1)
end

--- 把得分明细格式化为文本
---@param rs table 结果列表
---@return any 处理结果
-- 数子结果文本
local function score_text(rs)
  if not rs then return '' end
  if rs.winner == 0 then return '和棋' end
  return stone_name(rs.winner) .. '胜 ' .. rs.margin .. ' 目'
end

-- 对局结束后给 AI 的复盘要求（绝对角色「AI / 玩家」，禁止报坐标，同五子棋 / 象棋）
local REVIEW_GUIDE = '\n————\n先认准上面「本局结果」写明的胜负，再用你平时的口吻像朋友一样复盘：玩家下得怎么样，哪些地方挺好，哪里可以改进。\n\n表达方式（很重要）：\n'
  .. '- 分清胜负，别把输赢说反：材料里写「玩家获胜」就大方夸玩家赢了、写「AI 获胜」就如实说你赢了。回复里「你」指玩家（对方），「我」指你自己（AI）。\n'
  .. '- 不要报出任何棋盘坐标（比如 Q16、K10 这种字母加数字），也不要说「第几手」。坐标只有你自己看懂就好，别讲出来。\n'
  .. '- 用大白话描述棋形和攻守，比如「你在中间那块做活的时候」「左边一路被压着」「那步提子挺及时」这种说法。\n'
  .. '- 挑两三个最关键的转折点说透就行，别从头到尾报一遍；夸到点子上，也点出一两个能改进的地方。\n'
  .. '- 保持你平时的语气，像陪对方复盘，不要变成教练讲解或战术报告。'

--- 把对局记录格式化为文本
---@param st table 对局状态
---@return any 处理结果
local function record_text(st)
  local moves = st.moves
  if type(moves) ~= 'table' or #moves == 0 then return '' end
  local parts = {}
  local side = st.player_side
  for _, p in ipairs(moves) do
    local label = (side == st.player_side) and '玩家' or 'AI'
    if p == PASS then
      parts[#parts+1] = label .. '虚着'
    elseif type(p) == 'number' then
      local r, c = R.rc(p)
      parts[#parts+1] = label .. ' ' .. col_letter(c) .. (r + 1)
    end
    side = opposite(side)
  end
  local head = '【复盘材料｜这是一盘刚结束的对局记录，只给你自己看。别复述原文，别逐手念流水账。】\n'
    .. '角色约定：下面「AI」指你自己，「玩家」指和你聊天的真人。\n'
    .. '围棋：AI 执' .. (st.ai_side == BLACK and '黑' or '白') .. '，玩家执' .. (st.player_side == BLACK and '黑' or '白') .. '。完整着法：\n'
  local result
  if not st.result then result = '\n本局结果：对局进行到一半，暂时停下，尚未分出胜负。'
  elseif st.result.winner == 0 then result = '\n本局结果：和棋（数子相同），没有赢家。'
  else
    local who = (st.result.winner == st.ai_side) and 'AI（你自己）' or '玩家'
    result = '\n本局结果：' .. who .. '执' .. stone_name(st.result.winner) .. '获胜，' .. score_text(st.result) .. '。'
  end
  return head .. table.concat(parts, '；') .. result .. REVIEW_GUIDE
end

--- 返回获胜方对应的分值
---@param st table 对局状态
---@return any 处理结果
local function winner_value(st)
  if not st.result then return '' end
  if st.result.winner == 0 then return 'draw' end
  return st.result.winner
end

--- 按对局结果生成回复
---@param st table 对局状态
---@param extra string|table 附加内容
---@return any 处理结果
-- 把一次调用的结果打包：SVG 直接上屏，text 说清棋况
local function reply(st, extra)
  local winner = winner_value(st)
  local svg = render_svg(st, winner)
  local text
  if st.result then
    text = '本局结束，' .. score_text(st.result) .. '。' .. (extra or '')
  elseif st.passes == 1 then
    text = '对方选择虚着，轮到你。若你也虚着，本局即终局结算。' .. (extra or '')
  else
    text = (extra or '') .. (has_last(st) and (last_move_label(st) .. '。') or '棋局开始，黑棋先手。') .. '轮到你落子。'
  end
  local content
  if st.result then content = '围棋对局结束，' .. score_text(st.result) .. '。'
  elseif st.passes == 1 then content = '围棋进行中，对方虚着，等待你应对。'
  elseif has_last(st) then content = '围棋进行中，' .. last_move_label(st) .. '。'
  else content = '围棋进行中。' end

  local buttons
  if st.result then
    buttons = {
      { id = 'new', label = '重新开局', action = 'new' },
      { id = 'exit', label = '退出对局', action = 'stop', exit = true },
    }
  else
    buttons = {
      { id = 'pass', label = '虚着 Pass', action = 'pass' },
      { id = 'undo', label = '悔棋', action = 'undo' },
      { id = 'new', label = '重新开局', action = 'new' },
      { id = 'exit', label = '退出对局', action = 'stop', exit = true },
    }
  end

  return json.encode({
    ok = true,
    content = content,
    direct_reply = { svg = svg, text = text },
    winner = winner,
    last = has_last(st) and st.last or 0,
    passes = st.passes or 0,
    result = st.result or json.null,
    panel = {
      text = text,
      done = st.result ~= nil,
      record = false,
      buttons = buttons,
    },
    board_state = {
      game = 'go',
      board = st.board,
      size = N,
      cell = CELL_PX,
      margin = MARGIN_PX,
      boardPx = BOARD_PX,
      player_side = st.player_side,
      winner = winner,
      over = st.result ~= nil,
      last = has_last(st) and st.last or 0,
      dead = st.dead,
    },
  })
end

-- ---------- 落子 / 终局 ----------

--- 判断 AI 是否应当停一手
---@param board table 棋盘
---@param side string 行棋方
---@param dead any 死子集合
---@return any 处理结果
-- AI 虚着判定：对方刚虚着且自己领先时接受终局（同 TS session.shouldAiPass）
local function ai_should_pass(board, side, dead)
  local sc = R.score_board(board, dead)
  local lead = (side == BLACK) and (sc.black - sc.white) or (sc.white - sc.black)
  return lead > 0
end

--- 结束对局并返回结果
---@param st table 对局状态
---@return nil 无返回值
local function finish(st)
  st.result = R.score_board(st.board, st.dead)
end

--- 生成 AI 的回复着法
---@param st table 对局状态
---@return any 处理结果
-- 玩家落子或虚着后，AI 应手
local function ai_reply(st)
  if st.result then return end
  if st.passes == 1 and ai_should_pass(st.board, st.ai_side, st.dead) then
    -- AI 接受终局：也虚着
    st.passes = 2
    st.last = 0; st.last_color = EMPTY
    st.moves[#st.moves + 1] = PASS
    finish(st)
    return
  end
  st.seed = (st.seed + 1) % 4294967296
  local pos = ai_move(st.board, st.ai_side, st.difficulty, st.engine, st.seed, st.ko)
  if pos == PASS then
    st.passes = (st.passes or 0) + 1
    st.last = 0; st.last_color = EMPTY
    st.moves[#st.moves + 1] = PASS
    if st.passes >= 2 then finish(st) end
    return
  end
  local res = R.play_move(st.board, pos, st.ai_side)
  if not res then return end
  st.board = res.board
  st.ko = res.ko_point
  st.last = pos; st.last_color = st.ai_side
  st.moves[#st.moves + 1] = pos
  st.passes = 0
  st.dead = {}
end

-- ---------- 钩子：有棋局才生效，未开局完全静默 ----------

--- on_outbound hook：在消息发出前做轻量处理
---@param ctx_json string 上下文 JSON 字符串
---@return string 处理后的上下文 JSON
function on_outbound(ctx_json)
  if not load_state() then return '' end
  local ok, ctx = pcall(json.decode, ctx_json or '{}')
  if not ok or type(ctx) ~= 'table' then return '' end
  if wants_stop(ctx.text) then
    host_chat_set(STATE_KEY, '')
    return '用户说不想玩围棋了，这盘棋已结束。别再调用 go 工具，正常回应就好。'
  end
  return ''
end

--- on_prompt hook：按上下文决定注入的提示词片段
---@param ctx_json string 上下文 JSON 字符串
---@return string 含 inject_skill/fragment 的 JSON
function on_prompt(ctx_json)
  if not load_state() then
    local ok, ctx = pcall(json.decode, ctx_json or '{}')
    local text = (ok and type(ctx) == 'table') and tostring(ctx.text or '') or ''
    if wants_start(text) then
      return json.encode({
        inject_skill = true,
        fragment = '用户明确想下围棋。请立即调用 go 工具、action=new 开局，' ..
                   '不要只用文字答应。棋面状态对 AI 可见，用户报坐标时照图应手。',
      })
    end
    return json.encode({ inject_skill = false, fragment = '' })
  end
  return json.encode({
    inject_skill = false,
    fragment = '围棋对局进行中。棋面状态可以从之前 go 工具返回的 SVG / 战况直接看到，' ..
               '用户报坐标时用 move、说「虚着 / pass」时用 pass；终局后可标记死子重新结算；' ..
               '用户说「不玩了 / 停 / 结束」时用 stop 回到普通聊天。',
  })
end

-- ---------- 入口 ----------

--- 声明工具规格
---@return string 工具规格 JSON
function spec()
  return json.encode({
    name = 'go',
    brief = '围棋对弈：19 路棋盘，新局 / 落子 / 虚着 / 悔棋 / 死子结算',
    description = '和用户下围棋（19 路，提子、禁自杀、简单劫，终局中国数子法贴目 6.5）。每次调用都返回一张带坐标的 SVG 棋面，用户能看见棋盘，并说明胜负。棋局按会话隔离保存，不同角色各下一盘。用户说「下围棋」「新开一盘」→ action=new；报出落子位置（如「Q16」「第16行Q列」，列 A~T 跳过 I）→ action=move；用户要虚着 → action=pass；「悔棋」→ undo；终局后标记死子 → action=dead（带 row/col）；「看一下棋面」→ status；「不玩了 / 停 / 结束」→ action=stop。终局后双方连续虚着即结算，可标记死子重算。AI 会自动应手。AI 引擎（经典启发式 / 强化学习权重）、难度（简单 / 中等 / 困难）、执棋方、复盘点评开关都在插件设置页里配置，不在工具参数里传。',
    parameters = { type = 'object', properties = {
      action = { type = 'string', description = 'new=新局 / move=落子 / pass=虚着 / undo=悔棋 / dead=终局标记死子 / status=看棋面 / stop=结束 / tap=原生棋盘点击（nx/ny） / review=取棋谱供 AI 评价', enum = {'new','move','pass','undo','dead','status','stop','tap','review'} },
      nx = { type = 'number', description = 'tap 落子的横向相对坐标 0~1（相对 SVG viewBox 宽度）' },
      ny = { type = 'number', description = 'tap 落子的纵向相对坐标 0~1（相对 SVG viewBox 高度）' },
      row = { type = 'integer', description = '落子行 1~19（move / dead 时用）' },
      col = { type = 'string', description = '落子列 A~T 跳过 I（move / dead 时用），也接受 1~19 的数字' },
      side = { type = 'string', description = 'new 时玩家执黑还是执白：black（默认，先手）/ white', enum = {'black','white'} }
    }, required = {'action'} }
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

  local action = tostring(args.action or 'status')
  local st = load_state()

  if action == 'stop' then
    host_chat_set(STATE_KEY, '')
    return json.encode({
      ok = true,
      stopped = true,
      content = st and '围棋已结束。' or '当前没有进行中的围棋对局，已保持未开局状态。',
      direct_reply = { text = '这盘围棋结束啦，想再来随时说。' },
    })
  end

  if action == 'new' then
    local engine, difficulty, review, player_side = ai_settings()
    if args.side == 'white' and setting('player_side', '') == '' then player_side = WHITE end
    if args.side == 'black' and setting('player_side', '') == '' then player_side = BLACK end
    st = {
      board = R.empty_board(),
      moves = {},
      player_side = player_side,
      ai_side = opposite(player_side),
      engine = engine,
      difficulty = difficulty,
      review_enabled = review,
      turn = BLACK,  -- 围棋黑先
      seed = tonumber(host_millis and host_millis() or '1') or 1,
      ko = 0,
      passes = 0,
      last = 0,
      last_color = EMPTY,
      dead = {},
      result = nil,
    }
    save_state(st)
    local extra = '新开一盘，你执' .. (player_side == BLACK and '黑（先手）' or '白（后手）') .. '。'
    return reply(st, extra)
  end

  if not st then
    return json.encode({ ok = false, error = '还没有棋局。如果用户想下围棋，请调用 go、action=new 开局；不要反复查棋面。' })
  end

  -- 原生全屏对弈页点击落子：nx/ny 是 0~1 相对坐标，走 tap_to_pos 换算格点
  if action == 'tap' then
    local p = tap_to_pos(tonumber(args.nx), tonumber(args.ny))
    if not p then
      return json.encode({ ok = false, error = '落子位置无效，请点棋盘交叉点。' })
    end
    if st.result then
      -- 终局后点棋盘 = 标记 / 取消死子
      return handle_tool('go', json.encode({ action = 'dead', row = math.floor((p-1)/19) + 1, col = col_letter((p-1) % 19) }))
    end
    local r, c = R.rc(p)
    return handle_tool('go', json.encode({ action = 'move', row = r + 1, col = col_letter(c) }))
  end

  -- 复盘：设置 review_enabled=false 时只回空串，宿主不会注入任何点评材料
  if action == 'review' then
    local review = st.review_enabled ~= false
    return json.encode({
      ok = true,
      review = review and record_text(st) or '',
    })
  end

  if action == 'undo' then
    local n = #st.moves
    if n == 0 then return reply(st, '还没有落子可悔。') end
    -- 回退到玩家上一手之前：退掉 AI 应手 + 玩家那手（最多 2 手）
    local undo = math.min(2, n)
    for _ = 1, undo do table.remove(st.moves) end
    -- 从着法序列重建棋盘（提子 / 劫争都要正确回滚）
    local board = R.empty_board()
    local ko, side, last, last_color = 0, BLACK, 0, EMPTY
    for _, p in ipairs(st.moves) do
      if p ~= PASS then
        local res = R.play_move(board, p, side)
        if res then board = res.board; ko = res.ko_point; last = p; last_color = side end
      else
        last = 0; last_color = EMPTY; ko = 0
      end
      side = opposite(side)
    end
    st.board, st.ko, st.last, st.last_color = board, ko, last, last_color
    st.turn = st.player_side
    st.passes, st.result, st.dead = 0, nil, {}
    save_state(st)
    return reply(st, '已悔棋。')
  end

  if action == 'status' then return reply(st, '') end

  -- 终局后标记 / 取消死子，重新数子
  if action == 'dead' then
    if not st.result then
      return json.encode({ ok = false, error = '对局还没结束，终局后才能标记死子。' })
    end
    local row, col = tonumber(args.row), parse_col(args.col)
    if not row or not col or row < 1 or row > 19 then
      return json.encode({ ok = false, error = '位置无效：行 1~19，列 A~T（跳过 I）。' })
    end
    local p = R.idx(row - 1, col)
    if st.board[p] == EMPTY then
      return json.encode({ ok = false, error = '这里没有棋子，不能标记死子。' })
    end
    if st.dead[p] then st.dead[p] = nil else st.dead[p] = true end
    finish(st)
    save_state(st)
    return reply(st, '已更新死子标记，重新数子。')
  end

  if action == 'pass' then
    if st.result then
      return reply(st, '这盘已经结束了，想再来就说「新开一盘」。')
    end
    st.passes = (st.passes or 0) + 1
    st.moves[#st.moves + 1] = PASS
    st.last = 0; st.last_color = EMPTY
    st.ko = 0
    if st.passes >= 2 then
      finish(st)
      save_state(st)
      return reply(st, '双方连续虚着，本局终局结算。')
    end
    save_state(st)
    ai_reply(st)
    save_state(st)
    return reply(st, '')
  end

  if action == 'move' then
    if st.result then
      return reply(st, '这盘已经结束了，想再来就说「新开一盘」。')
    end
    local row, col = tonumber(args.row), parse_col(args.col)
    if not row or not col or row < 1 or row > 19 then
      return json.encode({ ok = false, error = '落子位置无效：行 1~19，列 A~T（跳过 I）。' })
    end
    local p = R.idx(row - 1, col)
    if st.board[p] ~= EMPTY then
      return json.encode({ ok = false, error = '这里已经有子了，换个位置。' })
    end
    if p == st.ko then
      return json.encode({ ok = false, error = '劫争：不能立即回提这个点，先在别处下一手。' })
    end
    local res = R.play_move(st.board, p, st.player_side)
    if not res then
      return json.encode({ ok = false, error = '禁止自杀：落在这里自己的棋子会没有气。' })
    end
    st.board = res.board
    st.ko = res.ko_point
    st.last = p; st.last_color = st.player_side
    st.moves[#st.moves + 1] = p
    st.passes = 0
    st.dead = {}
    save_state(st)
    ai_reply(st)
    save_state(st)
    return reply(st, '')
  end

  return json.encode({ ok = false, error = '未知操作：' .. action })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return handle_tool('go', args_json) end
