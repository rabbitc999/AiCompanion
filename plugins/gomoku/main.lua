-- 五子棋对弈：15×15 标准棋盘，长连算胜、无禁手。
-- 棋局状态存进 host_chat_*（按会话隔离），所以每个角色 / 会话各下一盘、互不串。
-- 每次调用都回一张带坐标的 SVG 棋面，直接上屏，并在 text 里说清胜负。

local rl = require('modules.rl')
local forbidden = require('modules.forbidden')

local N = 15
local CELLS = N * N
local EMPTY, BLACK, WHITE = 0, 1, 2
local STATE_KEY = 'gomoku.state'
local DIRS = { {0,1}, {1,0}, {1,1}, {1,-1} }

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
-- 设置读取：AI 引擎（classic=手写启发式 / rl=训练权重搜索）、难度、复盘开关。
-- 用户选了「只要设置页」，所以难度以设置为准；local_score/ai_choose 仍是经典引擎的核心。
local function setting(key, fallback)
  local v = type(host_setting) == 'function' and host_setting(key) or ''
  if v == nil or v == '' then return fallback end
  return tostring(v)
end

-- SVG 棋面几何参数。tap（原生棋盘点击落子）把 0~1 相对坐标换算成格点时，
-- 必须和 render_svg 的 viewBox / margin / cell 完全一致，否则「点哪」和「落哪」会错位。
-- 放在一处当单一真相源：以后改棋面尺寸，渲染与点击一起变。
local CELL_PX, MARGIN_PX = 38, 42
local BOARD_PX = MARGIN_PX * 2 + CELL_PX * (N - 1)

-- ---------- 基础工具 ----------

--- 把行列转换为线性索引
---@param r number 半径
---@param c number 列号
---@return any 处理结果
local function idx(r, c) return r * N + c + 1 end          -- r,c ∈ [0,14] → 1..225
--- 把位置拆成行列
---@param p table 棋子或位置对象
---@return any 处理结果
local function rc(p) local i = p - 1; return math.floor(i / N), i % N end
--- 返回相反颜色或方向
---@param c number 列号
---@return string|number 相反颜色或方向
local function opposite(c) return c == BLACK and WHITE or BLACK end
--- 判断坐标是否在棋盘内
---@param r number 半径
---@param c number 列号
---@return boolean 是否在棋盘内
local function inboard(r, c) return r >= 0 and r < N and c >= 0 and c < N end
--- 把数值限制在指定区间内
---@param v any 数值
---@param lo any 下界
---@param hi any 上界
---@return number 限制后的数值
local function clamp(v, lo, hi) if v < lo then return lo end if v > hi then return hi end return v end

-- 本盘是否启用禁手（开局时固化）。启用时黑方长连不算胜，且黑方不能落禁手点。
local FORBIDDEN_ON = false
--- 判断禁手规则下的胜负
---@param board table 棋盘
---@param pos table 位置
---@param color string 棋子颜色
---@param n number 数量
---@return any 处理结果
local function win_with_forbidden(board, pos, color, n)
  if n < 5 then return false end
  -- 禁手规则下黑棋恰好五子才算赢，长连（>5）是禁手，不算胜
  if FORBIDDEN_ON and color == BLACK and n > 5 then return false end
  return true
end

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
-- 状态始终由 AI 调 gomoku(new) 才进入，普通聊天照原样发。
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
  for _, w in ipairs({ '五子棋', '五连珠' }) do
    if t:find(w, 1, true) then return true end
  end
  return false
end

--- 创建空棋盘
---@return table 空棋盘
local function empty_board()
  local b = {}
  for i = 1, CELLS do b[i] = EMPTY end
  return b
end

--- 列索引转字母
---@param c number 列号
---@return any 处理结果
local function col_letter(c)
  return string.char(string.byte('A') + c)
end

--- 把点击坐标转换为棋盘位置
---@param nx number 新横坐标
---@param ny number 新纵坐标
---@return any 处理结果
-- 把原生棋盘点击的 0~1 相对坐标换算成格号（1..225）。
-- 相对坐标是相对整张 SVG viewBox，和 render_svg 的 m/cell/size 同一套几何；
-- round 到最近交叉点，点偏了自动吸附，越界返回 nil。
local function tap_to_pos(nx, ny)
  if type(nx) ~= 'number' or type(ny) ~= 'number' then return nil end
  if nx < 0 or nx > 1 or ny < 0 or ny > 1 then return nil end
  local px = nx * BOARD_PX
  local py = ny * BOARD_PX
  local c = math.floor((px - MARGIN_PX) / CELL_PX + 0.5)
  local r = math.floor((py - MARGIN_PX) / CELL_PX + 0.5)
  if not inboard(r, c) then return nil end
  return idx(r, c)
end

--- 把棋子代码转换为名称
---@param c number 列号
---@return any 处理结果
local function stone_name(c)
  return c == BLACK and '黑棋' or '白棋'
end

-- ---------- 规则 ----------

--- 统计某方向上的连续棋子数
---@param board table 棋盘
---@param r number 半径
---@param c number 列号
---@param color string 棋子颜色
---@param dr number 行方向增量
---@param dc number 列方向增量
---@return table|any 处理结果
local function stone_count(board, r, c, color, dr, dc)
  local n, rr, cc = 0, r + dr, c + dc
  while inboard(rr, cc) and board[idx(rr, cc)] == color do
    n = n + 1; rr = rr + dr; cc = cc + dc
  end
  return n
end

--- 展开指定位置的区域
---@param board table 棋盘
---@param r number 半径
---@param c number 列号
---@return any 处理结果
local function open_at(board, r, c)
  return inboard(r, c) and board[idx(r, c)] == EMPTY
end

--- 判断winningmove
---@param board table 棋盘
---@param pos table 位置
---@param color string 棋子颜色
---@return boolean 判断结果
-- 落在 pos 是否成五（长连算赢）
local function is_winning_move(board, pos, color)
  if board[pos] ~= EMPTY then return false end
  local r, c = rc(pos)
  for _, d in ipairs(DIRS) do
    local dr, dc = d[1], d[2]
    local n = 1 + stone_count(board, r, c, color, dr, dc)
              + stone_count(board, r, c, color, -dr, -dc)
    if win_with_forbidden(board, pos, color, n) then return true end
  end
  return false
end

--- 判断最后一手是否形成获胜
---@param board table 棋盘
---@param pos table 位置
---@param color string 棋子颜色
---@return any 处理结果
local function winner_of_last(board, pos, color)
  if not pos or pos < 1 or board[pos] ~= color then return false end
  local r, c = rc(pos)
  for _, d in ipairs(DIRS) do
    local dr, dc = d[1], d[2]
    local n = 1 + stone_count(board, r, c, color, dr, dc)
              + stone_count(board, r, c, color, -dr, -dc)
    if win_with_forbidden(board, pos, color, n) then return true end
  end
  return false
end

--- 判断棋盘是否已满
---@param board table 棋盘
---@return boolean 是否已满
local function board_full(board)
  for i = 1, CELLS do if board[i] == EMPTY then return false end end
  return true
end

--- 判断对局是否结束
---@param board table 棋盘
---@param last table 上一手
---@param last_color string 上一手的颜色
---@return any 处理结果
-- 只检查最后一手，判断终局：返回 0=和棋 / 1=黑胜 / 2=白胜 / nil=未结束
local function game_over(board, last, last_color)
  if last and last_color and winner_of_last(board, last, last_color) then return last_color end
  if board_full(board) then return 0 end
  return nil
end

-- ---------- AI ----------

--- 列出目标位置附近的格子
---@param board table 棋盘
---@return table|any 处理结果
local function nearby_cells(board)
  local marked = {}
  local any = false
  for p = 1, CELLS do
    if board[p] ~= EMPTY then
      any = true
      local r, c = rc(p)
      for dr = -2, 2 do
        for dc = -2, 2 do
          local rr, cc = r + dr, c + dc
          if inboard(rr, cc) then marked[idx(rr, cc)] = true end
        end
      end
    end
  end
  if not any then return { idx(7, 7) } end
  local out = {}
  for p = 1, CELLS do
    if marked[p] and board[p] == EMPTY then out[#out + 1] = p end
  end
  if #out == 0 then out[1] = idx(7, 7) end
  return out
end

--- 计算局部分值
---@param board table 棋盘
---@param pos table 位置
---@param color string 棋子颜色
---@return table|any 处理结果
-- 单点攻防评分（移植自参考程序 localScore，改成 1-based）
local function local_score(board, pos, color)
  local r, c = rc(pos)
  local opp = opposite(color)
  local score = 14 - math.abs(r - 7) - math.abs(c - 7)
  for _, d in ipairs(DIRS) do
    local dr, dc = d[1], d[2]
    local ownA = stone_count(board, r, c, color, dr, dc)
    local ownB = stone_count(board, r, c, color, -dr, -dc)
    local own = ownA + ownB + 1
    local ownEnds = 0
    if open_at(board, r + dr * (ownA + 1), c + dc * (ownA + 1)) then ownEnds = ownEnds + 1 end
    if open_at(board, r - dr * (ownB + 1), c - dc * (ownB + 1)) then ownEnds = ownEnds + 1 end
    local oppA = stone_count(board, r, c, opp, dr, dc)
    local oppB = stone_count(board, r, c, opp, -dr, -dc)
    local oppRun = oppA + oppB
    local oppEnds = 0
    if oppRun > 0 then
      if open_at(board, r + dr * (oppA + 1), c + dc * (oppA + 1)) then oppEnds = oppEnds + 1 end
      if open_at(board, r - dr * (oppB + 1), c - dc * (oppB + 1)) then oppEnds = oppEnds + 1 end
    end

    if own >= 5 then score = score + 2000000
    elseif own == 4 and ownEnds == 2 then score = score + 200000
    elseif own == 4 then score = score + 30000
    elseif own == 3 and ownEnds == 2 then score = score + 20000
    elseif own == 3 then score = score + 3000
    elseif own == 2 and ownEnds == 2 then score = score + 2000
    elseif own == 2 then score = score + 300
    elseif own == 1 then score = score + 100 end

    if oppRun >= 5 then score = score + 1500000
    elseif oppRun == 4 and oppEnds >= 1 then score = score + 150000
    elseif oppRun == 4 then score = score + 25000
    elseif oppRun == 3 and oppEnds == 2 then score = score + 12000
    elseif oppRun == 3 then score = score + 2000
    elseif oppRun == 2 and oppEnds == 2 then score = score + 1200
    elseif oppRun == 2 then score = score + 200 end
  end
  return score
end

--- 构造可复现的伪随机数生成器
---@param seed number 种子
---@return function 随机数生成器
-- 简易伪随机（与参考程序同款 LCG），让同一局面下 AI 不总走一样
local function make_rng(seed)
  local x = (seed or 1) % 4294967296
  return function()
    x = (x * 1664525 + 1013904223) % 4294967296
    return x / 4294967296
  end
end

local DIFFICULTY = {
  easy   = { candidates = 6, noise = 0.55 },
  medium = { candidates = 10, noise = 0.18 },
  hard   = { candidates = 12, noise = 0.0 },
}

--- 读取模型调用相关设置
---@return any 处理结果
-- 引擎 / 难度 / 复盘开关：必须在 DIFFICULTY 之后定义（引用它做难度校验）。
local function ai_settings()
  local engine = setting('ai_engine', 'classic')
  if engine ~= 'rl' then engine = 'classic' end
  local difficulty = setting('difficulty', 'medium')
  if DIFFICULTY[difficulty] == nil and rl.LEVELS[difficulty] == nil then difficulty = 'medium' end
  local review = setting('review_enabled', 'true') ~= 'false'
  local forbid = setting('forbidden_enabled', 'false') == 'true'
  local player_side = setting('player_side', 'black') == 'white' and WHITE or BLACK
  return engine, difficulty, review, forbid, player_side
end

--- 按难度选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param seed number 种子
---@return any 处理结果
-- 选一个 AI 落点：先赢、再堵、再按评分 + 噪声挑
local function ai_choose(board, side, difficulty, seed)
  local cfg = DIFFICULTY[difficulty] or DIFFICULTY.medium
  local opp = opposite(side)
  local cells = nearby_cells(board)

  -- 1) 自己能成五就直接赢
  for _, p in ipairs(cells) do
    if is_winning_move(board, p, side) then return p end
  end
  -- 2) 对手下一步能成五就堵（简单档偶尔放水，给新手机会）
  local rand = make_rng(seed)
  local block = nil
  for _, p in ipairs(cells) do
    if is_winning_move(board, p, opp) then block = p break end
  end
  if block and not (difficulty == 'easy' and rand() < 0.35) then return block end

  -- 3) 候选点评分排序
  local scored = {}
  for _, p in ipairs(cells) do
    local s = local_score(board, p, side)
    if is_winning_move(board, p, opp) then s = s + 500000 end
    scored[#scored + 1] = { pos = p, score = s }
  end
  table.sort(scored, function(a, b) return a.score > b.score end)
  local top = math.min(cfg.candidates, #scored)
  if top == 0 then return cells[1] end

  -- 4) 在最优附近按噪声抽样
  local pick = 1
  if cfg.noise > 0 and rand() < cfg.noise then
    pick = math.floor(rand() * math.min(4, top)) + 1
  end
  return scored[pick].pos
end

--- 按难度与引擎选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param engine string|table 引擎
---@param seed number 种子
---@return table|any 处理结果
-- 统一落子入口：按设置选经典启发式或强化学习权重引擎。
-- 禁手开启且 AI 执黑时，若引擎选中禁手点，退而求其次挑一个非禁手点。
local function ai_move(board, side, difficulty, engine, seed)
  local pos
  if engine == 'rl' then pos = rl.choose(board, side, difficulty, seed)
  else pos = ai_choose(board, side, difficulty, seed) end
  if FORBIDDEN_ON and side == BLACK and pos then
    if forbidden.is_forbidden(board, pos, BLACK) then
      for _, p in ipairs(nearby_cells(board)) do
        if not forbidden.is_forbidden(board, p, BLACK) then pos = p break end
      end
    end
  end
  return pos
end

-- ---------- SVG 棋面（带坐标）----------

--- 转义 XML/HTML 特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function esc(s)
  s = tostring(s or '')
  -- 绝大多数文本不含 XML 特殊字符：先一次 find 判断，命中才走三次 gsub。
  -- 省掉无谓的重复扫描，避免多次模式匹配（微基准约 1.9x）。
  if not s:find('[&<>]') then return s end
  return s:gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;')
end

--- 把棋盘渲染为 SVG
---@param board table 棋盘
---@param last table 上一手
---@param winner string|nil 获胜方
---@param player_side string 玩家视角
---@return string SVG 文本
-- cell=38, margin=42，棋盘 15×15
local function render_svg(board, last, winner, player_side)
  local cell, m = 38, 42
  local size = m * 2 + cell * (N - 1)
  local L = {}
  -- data-board-game 让原生渲染层认出「这是可点开对弈页的棋盘」，不是普通 AI 画图。
  L[#L+1] = '<svg xmlns="http://www.w3.org/2000/svg" data-board-game="gomoku" viewBox="0 0 ' .. size .. ' ' .. size .. '" width="100%" style="background:#F2D9A6;border-radius:8px">'
  -- 标题条：胜负 / 轮次
  local status
  if winner == 0 then status = '和棋 · 棋盘已满'
  elseif winner then status = stone_name(winner) .. '获胜！'
  else status = '对局进行中 · 你执' .. (player_side == BLACK and '黑' or '白') end
  L[#L+1] = '<text x="' .. (size/2) .. '" y="24" font-size="15" font-weight="bold" text-anchor="middle" fill="#6B4A21">' .. esc(status) .. '</text>'

  -- 网格线
  for i = 0, N - 1 do
    local p = m + i * cell
    L[#L+1] = '<line x1="' .. m .. '" y1="' .. p .. '" x2="' .. (m + cell*(N-1)) .. '" y2="' .. p .. '" stroke="#9B7B4A" stroke-width="1"/>'
    L[#L+1] = '<line x1="' .. p .. '" y1="' .. m .. '" x2="' .. p .. '" y2="' .. (m + cell*(N-1)) .. '" stroke="#9B7B4A" stroke-width="1"/>'
  end
  -- 星位
  for _, star in ipairs({{3,3},{3,11},{7,7},{11,3},{11,11}}) do
    local x, y = m + star[2]*cell, m + star[1]*cell
    L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="2.4" fill="#7A5A2A"/>'
  end
  -- 棋子
  for p = 1, CELLS do
    local v = board[p]
    if v ~= EMPTY then
      local r, c = rc(p)
      local x, y = m + c*cell, m + r*cell
      if v == BLACK then
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.44) .. '" fill="#1A1A1A" stroke="#000" stroke-width="0.6"/>'
        L[#L+1] = '<circle cx="' .. (x-4) .. '" cy="' .. (y-4) .. '" r="4" fill="#555" opacity="0.5"/>'
      else
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.44) .. '" fill="#FFFFFF" stroke="#888" stroke-width="0.8"/>'
      end
      if p == last then
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.30) .. '" fill="none" stroke="#E23B3B" stroke-width="2"/>'
      end
    end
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
  FORBIDDEN_ON = st.forbidden == true
  return st
end

--- 把对局状态写入缓存
---@param st table 对局状态
---@return table|any 处理结果
local function save_state(st)
  if type(host_chat_set) == 'function' then
    host_chat_set(STATE_KEY, json.encode(st))
  end
end

--- 判断是否记录了上一手
---@param st table 对局状态
---@return boolean 判断结果
-- 最后一手用数字格号；0 / nil / 非数字都表示还没落子（json.null 解码成哨兵 table 也属于此类）
local function has_last(st)
  return type(st.last) == 'number' and st.last >= 1
end

--- 返回上一手的标记文本
---@param st table 对局状态
---@return any 处理结果
local function last_move_label(st)
  if not has_last(st) then return '' end
  local r, c = rc(st.last)
  return stone_name(st.last_color) .. '落在 ' .. col_letter(c) .. (r + 1)
end

-- 对局结束后给 AI 的复盘要求：坐标只用于它自己看懂棋局，不许讲出来，
-- 否则点评就成了逐手报流水账，很人机。这段和棋谱一起回传，由宿主静默注入 prompt。
-- 重点：先认准胜负再开口。材料里一律用绝对角色「AI / 玩家」；回复时才换回「你=玩家、我=AI」的口吻。
local REVIEW_GUIDE = '\n————\n先认准上面「本局结果」写明的胜负，再用你平时的口吻像朋友一样复盘：玩家下得怎么样，哪些地方挺好，哪里可以改进。\n\n表达方式（很重要）：\n'
  .. '- 分清胜负，别把输赢说反：材料里写「玩家获胜」就大方夸玩家赢了、你输了；写「AI 获胜」就如实说你赢了。回复里「你」指玩家（对方），「我」指你自己（AI）。\n'
  .. '- 不要报出任何棋盘坐标（比如 H8、J10、e7 这种字母加数字），也不要说「第几手」。坐标只有你自己看懂就好，别讲出来。\n'
  .. '- 用大白话描述棋形和攻守，比如「你在中间连成三个的时候」「左边一路被压着」「那步堵得挺及时」这种说法。\n'
  .. '- 挑两三个最关键的转折点说透就行，别从头到尾报一遍；夸到点子上，也点出一两个能改进的地方。\n'
  .. '- 保持你平时的语气，像陪对方复盘，不要变成教练讲解或战术报告。'

--- 把对局记录格式化为文本
---@param st table 对局状态
---@param winner string|nil 获胜方
---@return any 处理结果
-- 完整棋谱文本：对局结束后回传宿主，让 AI 能评价全局（而不只是最后一手）。
-- 五子棋按落子顺序逐手列「第 N 手 黑/白 列行」，长连获胜时附上结果。
local function record_text(st, winner)
  local moves = st.moves
  if type(moves) ~= 'table' or #moves == 0 then return '' end
  local parts = {}
  for i, p in ipairs(moves) do
    if type(p) == 'number' then
      local r, c = rc(p)
      local color = (i % 2 == 1) and st.player_side or st.ai_side
      parts[#parts+1] = '第' .. i .. '手 ' .. stone_name(color) .. ' ' .. col_letter(c) .. (r + 1)
    end
  end
  -- 这段是注入给 AI 自己读的 prompt：一律用绝对角色「AI / 玩家」写清楚谁执什么、谁赢了。
  -- 绝不能用「你/我」——AI 会把材料里的「你」当成自己，导致把胜负说反。
  local head = '【复盘材料｜这是一盘刚结束的对局记录，只给你自己看。别复述原文，别逐手念流水账。】\n'
    .. '角色约定：下面「AI」指你自己，「玩家」指和你聊天的真人。\n'
    .. '五子棋：AI 执' .. ((st.ai_side == BLACK) and '黑' or '白') .. '，玩家执' .. ((st.player_side == BLACK) and '黑' or '白') .. '。完整棋谱：\n'
  local result
  if winner == 0 then result = '\n本局结果：和棋（棋盘已满），没有赢家。'
  elseif winner then
    local who = (winner == st.ai_side) and 'AI（你自己）' or '玩家'
    result = '\n本局结果：' .. who .. '执' .. stone_name(winner) .. '五子连珠获胜。'
  else result = '\n本局结果：对局进行到一半，暂时停下，尚未分出胜负。' end
  return head .. table.concat(parts, '；') .. result .. REVIEW_GUIDE
end

--- 按对局结果生成回复
---@param st table 对局状态
---@param winner string|nil 获胜方
---@param extra string|table 附加内容
---@return any 处理结果
-- 把一次调用的结果打包：SVG 直接上屏，text 说清棋况
local function reply(st, winner, extra)
  local svg = render_svg(st.board, has_last(st) and st.last or 0, winner, st.player_side)
  local text
  if winner == 0 then text = '和棋，棋盘满了。再来一局说「新开一盘五子棋」。'
  elseif winner then text = stone_name(winner) .. '五子连珠，赢了！' .. (extra or '')
  else text = (extra or '') .. (has_last(st) and (last_move_label(st) .. '。') or '棋局开始。') .. '轮到你落子。' end
  local content
  if winner == 0 then content = '五子棋和棋。'
  elseif winner then content = '五子棋' .. stone_name(winner) .. '获胜。'
  elseif has_last(st) then content = '五子棋进行中，' .. last_move_label(st) .. '。'
  else content = '五子棋进行中。' end
  -- board_state 给原生全屏对弈页直接绘制棋盘用（不回传 AI）。坐标换算 / 选中逻辑
  -- 都留在插件里（见 tap），原生只负责按 board 画子、把点击的 0~1 相对坐标传回来。
  return json.encode({
    ok = true,
    content = content,
    direct_reply = { svg = svg, text = text },
    winner = winner or '',
    last = has_last(st) and st.last or 0,
    -- panel 是通用「插件画布页」协议：画布页只看这段，不认识棋类细节。
    panel = {
      text = text,
      done = winner ~= nil,
      -- 对弈棋盘 / 战况不进会话记录：画布页只在 record=true 时落库，
      -- 聊天里也靠这个标记跳过 direct_reply 落库（见宿主 ToolDirectReply）。
      record = false,
      buttons = {
        { id = 'undo', label = '悔棋', action = 'undo' },
        { id = 'new', label = '重新开局', action = 'new' },
        { id = 'exit', label = '退出对局', action = 'stop', exit = true },
      },
    },
    board_state = {
      game = 'gomoku',
      board = st.board,
      size = N,
      cell = CELL_PX,
      margin = MARGIN_PX,
      boardPx = BOARD_PX,
      player_side = st.player_side,
      winner = winner or '',
      over = winner ~= nil,
      last = has_last(st) and st.last or 0,
    },
  })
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
    return '用户说不想玩五子棋了，这盘棋已结束。别再调用 gomoku 工具，正常回应就好。'
  end
  -- 五子棋 / 象棋不隐藏用户文本：坐标和落子意图对 AI 可见。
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
        fragment = '用户明确想下五子棋。请立即调用 gomoku 工具、action=new 开局，' ..
                   '不要只用文字答应。棋面状态对 AI 可见，用户报坐标时照图应手。',
      })
    end
    return json.encode({ inject_skill = false, fragment = '' })
  end
  return json.encode({
    inject_skill = false,
    fragment = '五子棋对局进行中。棋面状态可以从之前 gomoku 工具返回的 SVG / 战况直接看到，' ..
               '用户报坐标时调用 gomoku 的 move；用户说「不玩了 / 停 / 结束」时调用 stop 回到普通聊天。',
  })
end

-- ---------- 入口 ----------

--- 声明工具规格
---@return string 工具规格 JSON
function spec()
  return json.encode({
    name = 'gomoku',
    brief = '五子棋对弈：新局 / 落子 / 悔棋 / 看棋面，每步给带坐标的棋盘图',
    description = '和用户下五子棋（15×15，长连算胜）。每次调用都返回一张带坐标的 SVG 棋面，用户能看见棋盘，并说明谁赢了。棋局按会话隔离保存，不同角色各下一盘。用户说「下五子棋」「新开一盘」→ action=new；报出落子位置（如「D8」「第8行D列」）→ action=move；「悔棋」→ undo；「看一下棋面」→ status；「不玩了 / 停 / 结束」→ action=stop 回到未开局。和猜拳不同，棋局状态对用户文本不脱敏，你从工具返回的棋面就能看见局面。AI 会自动应手。AI 引擎（经典启发式 / 强化学习权重）、难度（简单 / 中等 / 困难）、对局结束后的复盘点评开关都在插件设置页里配置，不在工具参数里传。',
    parameters = { type = 'object', properties = {
      action = { type = 'string', description = 'new=新开一局 / move=玩家落子 / undo=悔棋 / status=查看当前棋面 / stop=结束棋局 / tap=原生棋盘点击（nx/ny） / review=取完整棋谱供 AI 评价', enum = {'new','move','undo','status','stop','tap','review'} },
      nx = { type = 'number', description = 'tap 落子的横向相对坐标 0~1（相对 SVG viewBox 宽度）' },
      ny = { type = 'number', description = 'tap 落子的纵向相对坐标 0~1（相对 SVG viewBox 高度）' },
      row = { type = 'integer', description = '落子行 1~15（move 时用）' },
      col = { type = 'string', description = '落子列 A~O（move 时用），也接受 1~15 的数字' },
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
      content = st and '五子棋已结束。' or '当前没有进行中的五子棋对局，已保持未开局状态。',
      direct_reply = { text = '这盘五子棋结束啦，想再来随时说。' },
    })
  end

  if action == 'new' then
    local engine, difficulty, review, forbid, player_side = ai_settings()
    -- 玩家执棋方以设置页为准；历史 launch 的 side 参数仅在设置未声明时兜底。
    if args.side == 'white' and setting('player_side', '') == '' then player_side = WHITE end
    if args.side == 'black' and setting('player_side', '') == '' then player_side = BLACK end
    FORBIDDEN_ON = forbid
    st = {
      board = empty_board(),
      moves = {},
      player_side = player_side,
      ai_side = opposite(player_side),
      engine = engine,
      difficulty = difficulty,
      review_enabled = review,
      forbidden = forbid,
      last = 0,
      last_color = EMPTY,
      turn = player_side,
      seed = tonumber(host_millis and host_millis() or '1') or 1,
    }
    -- 玩家执白时 AI（黑）先手
    if player_side == WHITE then
      local p = idx(7, 7)
      st.board[p] = st.ai_side
      st.moves[#st.moves+1] = p
      st.last = p; st.last_color = st.ai_side; st.turn = player_side
    end
    save_state(st)
    return reply(st, nil, '新开一盘，你执' .. (player_side == BLACK and '黑' or '白') .. '。')
  end

  if not st then
    return json.encode({ ok = false, error = '还没有棋局。如果用户想下五子棋，请调用 gomoku、action=new 开局；不要反复查棋面。' })
  end

  -- 原生全屏对弈页点击落子：nx/ny 是 0~1 相对坐标，走 tap_to_pos 换算格点。
  -- 本地直接驱动（不经模型），但复用同一套落子 / AI 应手逻辑，和 move 完全等价。
  if action == 'tap' then
    local p = tap_to_pos(tonumber(args.nx), tonumber(args.ny))
    if not p then
      return json.encode({ ok = false, error = '落子位置无效，请点棋盘交叉点。' })
    end
    local row, col = rc(p)
    return handle_tool('gomoku', json.encode({ action = 'move', row = row + 1, col = col_letter(col) }))
  end

  -- 画布页结束前取棋谱：返回完整对局文本供 AI 评价，不改棋局状态。
  -- 复盘可选：设置 review_enabled=false 时只回空串，宿主不会注入任何点评材料。
  if action == 'review' then
    local review = st.review_enabled ~= false
    return json.encode({
      ok = true,
      review = review and record_text(st, game_over(st.board, has_last(st) and st.last or 0, st.last_color)) or '',
    })
  end

  if action == 'undo' then
    local n = #st.moves
    if n == 0 then return reply(st, nil, '还没有落子可悔。') end
    -- 退掉玩家最后一手 + AI 应手（最多 2 手）
    local undo = math.min(2, n)
    for _ = 1, undo do
      local p = table.remove(st.moves)
      if p then st.board[p] = EMPTY end
    end
    st.last = 0; st.last_color = EMPTY; st.turn = st.player_side
    -- 恢复最后一手标记
    if #st.moves > 0 then
      st.last = st.moves[#st.moves]
      st.last_color = st.board[st.last]
    end
    save_state(st)
    return reply(st, nil, '已悔棋。')
  end

  if action == 'status' then
    local w = game_over(st.board, has_last(st) and st.last or 0, st.last_color)
    return reply(st, w, '')
  end

  if action == 'move' then
    local w0 = game_over(st.board, has_last(st) and st.last or 0, st.last_color)
    if w0 ~= nil then
      return reply(st, w0, '这盘已经结束了，想再来就说「新开一盘」。')
    end
    local row = tonumber(args.row)
    local col_raw = tostring(args.col or '')
    local col
    if col_raw:match('^%d+$') then
      col = tonumber(col_raw) - 1
    elseif col_raw:len() == 1 then
      col = string.byte(col_raw:upper()) - string.byte('A')
    end
    if not row or not col or row < 1 or row > 15 or col < 0 or col > 14 then
      return json.encode({ ok = false, error = '落子位置无效：行用 1~15，列用 A~O。' })
    end
    local p = idx(row - 1, col)
    if st.board[p] ~= EMPTY then
      return json.encode({ ok = false, error = '这里已经有子了，换个位置。' })
    end
    -- 禁手：启用时黑方不能落在三三 / 四四 / 长连点（白方不受限）
    if FORBIDDEN_ON and st.player_side == BLACK then
      local kind = forbidden.kind(st.board, p, BLACK)
      if kind then
        return json.encode({ ok = false, error = '这里是黑方' .. forbidden.label(kind) .. '，禁手不能落。换个位置。' })
      end
    end

    -- 玩家落子
    st.board[p] = st.player_side
    st.moves[#st.moves+1] = p
    st.last = p; st.last_color = st.player_side; st.turn = st.ai_side
    local w = game_over(st.board, has_last(st) and st.last or 0, st.last_color)
    if w ~= nil then
      save_state(st)
      return reply(st, w, '')
    end

    -- AI 应手
    st.seed = (st.seed + 1) % 4294967296
    local ai_pos = ai_move(st.board, st.ai_side, st.difficulty, st.engine, st.seed)
    if ai_pos then
      st.board[ai_pos] = st.ai_side
      st.moves[#st.moves+1] = ai_pos
      st.last = ai_pos; st.last_color = st.ai_side; st.turn = st.player_side
    end
    save_state(st)
    local w2 = game_over(st.board, has_last(st) and st.last or 0, st.last_color)
    return reply(st, w2, '')
  end

  return json.encode({ ok = false, error = '未知操作：' .. action })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
-- 老协议兼容
function handle(args_json) return handle_tool('gomoku', args_json) end
