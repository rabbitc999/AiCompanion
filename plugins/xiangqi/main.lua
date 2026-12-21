-- 中国象棋对弈：玩家 vs AI。规则在 rules.lua（require 加载）。
-- 棋局状态存 host_chat_*（按会话隔离），每次返回带坐标的 SVG 棋面 + 胜负说明。

local R = require('rules')
local rl = require('modules.rl')
local RED, BLACK = R.RED, R.BLACK

local STATE_KEY = 'xiangqi.state'

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
-- 设置读取：AI 引擎（classic=手写权重 / rl=训练权重）、难度、复盘开关。
local function setting(key, fallback)
  local v = type(host_setting) == 'function' and host_setting(key) or ''
  if v == nil or v == '' then return fallback end
  return tostring(v)
end

-- SVG 棋面几何参数。tap（原生棋盘点击）把 0~1 相对坐标换算成格点时，必须和
-- render_svg 的 viewBox / margin / cell 完全一致，否则点击位置和落子会错位。
-- 放在一处当单一真相源：改棋面尺寸时渲染与点击一起变。
local CELL_PX, MARGIN_PX = 46, 46
local SVG_W = MARGIN_PX * 2 + CELL_PX * 8
local SVG_H = MARGIN_PX * 2 + CELL_PX * 9

-- 用户主动结束：三款游戏插件共用同一组口语判定。只在有棋局时检查，
-- idle 时即使文本里含「停 / 棋子」也照原样发，不误伤普通聊天。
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
-- 状态始终由 AI 调 xiangqi(new) 才进入；走子文本对 AI 可见。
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
  if t:find('象棋', 1, true) then return true end
  return false
end

-- 子力价值（兵=1 归一化到整数，参考程序 material ×100）
local VALUE = { [1]=10000, [2]=200, [3]=200, [4]=450, [5]=900, [6]=450, [7]=100 }
--- 返回指定棋子的位置分值表
---@param t number 时间
---@param row number 行号
---@param col number 列号
---@return any 处理结果
-- 位置奖励表（红方视角，黑方镜像行 9-row）；参考程序 PST 简化版
local function pst(t, row, col)
  local center = 4 - math.abs(col - 4)
  local advance = 9 - row
  if t == 4 then return center * 3 + advance * 0.6 end          -- 马
  if t == 5 then return center * 2 + advance * 0.4 end          -- 车
  if t == 6 then return center * 2 + (9 - math.abs(row - 7)) * 0.4 end -- 炮
  if t == 7 then return advance * 4 + center + (row <= 4 and 12 or 0) end -- 兵
  return 0
end

--- 评估局面分值
---@param board table 棋盘
---@param engine string|table 引擎
---@return any 处理结果
-- 红方视角局面分；black 视角取负。engine=rl 时用训练权重，否则用手写权重。
local function evaluate(board, engine)
  if engine == 'rl' then return rl.evaluate(board, RED) end
  local score = 0
  for s = 1, 90 do
    local p = board[s]
    if p ~= 0 then
      local t = R.type_of(p)
      local color = R.color_of(p)
      local row, col = R.row_of(s), R.col_of(s)
      local v = VALUE[t] or 0
      local posBonus = pst(t, color == RED and row or 9 - row, col)
      local signed = color == RED and 1 or -1
      score = score + signed * (v + posBonus)
    end
  end
  return score
end

--- 复制棋盘
---@param board table 棋盘
---@return table 棋盘副本
local function clone(board)
  local b = {}
  for i = 1, 90 do b[i] = board[i] end
  return b
end

--- 对着法排序以提升剪枝效率
---@param board table 棋盘
---@param moves table 着法序列
---@return table|any 处理结果
-- 走法排序：吃子价值高的优先，提升 alpha-beta 剪枝效果
local function order_moves(board, moves)
  local scored = {}
  for _, m in ipairs(moves) do
    local gain = 0
    if m.capture ~= 0 then gain = VALUE[R.type_of(m.capture)] or 0 end
    scored[#scored+1] = { m = m, g = gain }
  end
  table.sort(scored, function(a, b) return a.g > b.g end)
  local out = {}
  for i, s in ipairs(scored) do out[i] = s.m end
  return out
end

local NEG_INF, POS_INF = -1e9, 1e9

--- 在博弈树中搜索最佳着法
---@param board table 棋盘
---@param side string 行棋方
---@param rootColor any 根方颜色
---@param depth number 搜索深度
---@param alpha number Alpha 值
---@param beta number Beta 值
---@param ply number 搜索层数
---@param engine string|table 引擎
---@return any 处理结果
-- 极小化极大 + alpha-beta。side 为当前要走的一方；rootColor 是 AI 视角。
local function search(board, side, rootColor, depth, alpha, beta, ply, engine)
  if depth <= 0 then
    local s = evaluate(board, engine)
    return rootColor == RED and s or -s
  end
  local moves = R.legal_moves(board, side)
  if #moves == 0 then
    -- 被将死 / 困毙：对走棋方是负
    return -100000 + ply
  end
  if side == rootColor then
    local best = NEG_INF
    for _, m in ipairs(order_moves(board, moves)) do
      local cap = R.do_move(board, m)
      local v = search(board, R.opposite(side), rootColor, depth - 1, alpha, beta, ply + 1, engine)
      R.undo_move(board, m, cap)
      if v > best then best = v end
      if best > alpha then alpha = best end
      if alpha >= beta then break end
    end
    return best
  else
    local best = POS_INF
    for _, m in ipairs(order_moves(board, moves)) do
      local cap = R.do_move(board, m)
      local v = search(board, R.opposite(side), rootColor, depth - 1, alpha, beta, ply + 1, engine)
      R.undo_move(board, m, cap)
      if v < best then best = v end
      if best < beta then beta = best end
      if alpha >= beta then break end
    end
    return best
  end
end

--- 按难度选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param engine string|table 引擎
---@return any 处理结果
local function ai_choose(board, side, difficulty, engine)
  local depth = difficulty == 'hard' and 3 or (difficulty == 'easy' and 1 or 2)
  local work = clone(board)
  local moves = R.legal_moves(work, side)
  if #moves == 0 then return nil end
  moves = order_moves(work, moves)

  local bestMove, bestVal = moves[1], NEG_INF
  local alpha = NEG_INF
  for _, m in ipairs(moves) do
    local cap = R.do_move(work, m)
    local v = search(work, R.opposite(side), side, depth - 1, alpha, POS_INF, 1, engine)
    R.undo_move(work, m, cap)
    if v > bestVal then bestVal = v; bestMove = m end
    if v > alpha then alpha = v end
  end
  return bestMove
end

--- 读取模型调用相关设置
---@return table|any 处理结果
-- 引擎/难度/复盘开关：从设置页读取，开局时固化进棋局状态。
local function ai_settings()
  local engine = setting('ai_engine', 'classic')
  if engine ~= 'rl' then engine = 'classic' end
  local difficulty = setting('difficulty', 'medium')
  if difficulty ~= 'easy' and difficulty ~= 'hard' then difficulty = 'medium' end
  local review = setting('review_enabled', 'true') ~= 'false'
  return engine, difficulty, review
end

-- ---------- SVG 棋面（带坐标）----------

--- 转义 XML/HTML 特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function esc(s)
  s = tostring(s or '')
  s = s:gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;')
  return s
end

local FILES = { 'a','b','c','d','e','f','g','h','i' }

--- 把点击坐标转换为棋盘格
---@param nx number 新横坐标
---@param ny number 新纵坐标
---@return any 处理结果
-- 原生全屏对弈页点击的 0~1 相对坐标 → 格号（1..90）。
-- 用 render_svg 同一套 margin/cell/viewBox 几何，点击位置才和棋子对齐。
local function tap_to_sq(nx, ny)
  if type(nx) ~= 'number' or type(ny) ~= 'number' then return nil end
  if nx < 0 or nx > 1 or ny < 0 or ny > 1 then return nil end
  local col = math.floor((nx * SVG_W - MARGIN_PX) / CELL_PX + 0.5)
  local row = math.floor((ny * SVG_H - MARGIN_PX) / CELL_PX + 0.5)
  if not R.in_board(row, col) then return nil end
  return R.sq(row, col)
end

--- 把棋盘渲染为 SVG
---@param board table 棋盘
---@param lastFrom any 上一手起点
---@param lastTo any 上一手终点
---@param status string|table 状态
---@param player_side string 玩家视角
---@param selected table 选中位置
---@return string SVG 文本
local function render_svg(board, lastFrom, lastTo, status, player_side, selected)
  local cell, m = CELL_PX, MARGIN_PX
  local w, h = SVG_W, SVG_H
  local L = {}
  -- data-board-game 让原生渲染层认出「这是可点开对弈页的棋盘」，不是普通 AI 画图。
  L[#L+1] = '<svg xmlns="http://www.w3.org/2000/svg" data-board-game="xiangqi" viewBox="0 0 ' .. w .. ' ' .. h .. '" width="100%" style="background:#F2D9A6;border-radius:8px">'

  local statusText
  if status.over then
    if status.reason == 'resign' then
      statusText = '你认输了 · ' .. (status.winner == RED and '红方' or '黑方') .. '获胜'
    elseif status.winner == -1 then statusText = '和棋'
    else statusText = (status.winner == RED and '红方' or '黑方') .. '获胜！' end
  else
    statusText = '对局进行中 · 你执' .. (player_side == RED and '红' or '黑')
  end
  L[#L+1] = '<text x="' .. (w/2) .. '" y="20" font-size="14" font-weight="bold" text-anchor="middle" fill="#6B4A21">' .. esc(statusText) .. '</text>'

  -- 网格线
  for r = 0, 9 do
    local y = m + r * cell
    L[#L+1] = '<line x1="' .. m .. '" y1="' .. y .. '" x2="' .. (m + cell*8) .. '" y2="' .. y .. '" stroke="#9B7B4A" stroke-width="1"/>'
  end
  for c = 0, 8 do
    local x = m + c * cell
    L[#L+1] = '<line x1="' .. x .. '" y1="' .. m .. '" x2="' .. x .. '" y2="' .. (m + cell*9) .. '" stroke="#9B7B4A" stroke-width="1"/>'
  end
  -- 外框加粗
  L[#L+1] = '<rect x="' .. m .. '" y="' .. m .. '" width="' .. (cell*8) .. '" height="' .. (cell*9) .. '" fill="none" stroke="#7A5A2A" stroke-width="2"/>'
  -- 九宫斜线
  for _, palace in ipairs({ {0,2}, {7,9} }) do
    local y1, y2 = m + palace[1]*cell, m + palace[2]*cell
    local x1, x2 = m + 3*cell, m + 5*cell
    L[#L+1] = '<line x1="' .. x1 .. '" y1="' .. y1 .. '" x2="' .. x2 .. '" y2="' .. y2 .. '" stroke="#9B7B4A" stroke-width="1"/>'
    L[#L+1] = '<line x1="' .. x2 .. '" y1="' .. y1 .. '" x2="' .. x1 .. '" y2="' .. y2 .. '" stroke="#9B7B4A" stroke-width="1"/>'
  end
  -- 楚河汉界
  local riverY = m + cell * 4.5
  L[#L+1] = '<text x="' .. (m + cell*2) .. '" y="' .. (riverY+5) .. '" font-size="18" letter-spacing="6" text-anchor="middle" fill="#9B7B4A" opacity="0.75">楚 河</text>'
  L[#L+1] = '<text x="' .. (m + cell*6) .. '" y="' .. (riverY+5) .. '" font-size="18" letter-spacing="6" text-anchor="middle" fill="#9B7B4A" opacity="0.75">漢 界</text>'

  -- 棋子
  for s = 1, 90 do
    local p = board[s]
    if p ~= 0 then
      local row, col = R.row_of(s), R.col_of(s)
      local x, y = m + col*cell, m + row*cell
      local isRed = R.color_of(p) == RED
      local fill = isRed and '#FBE9E7' or '#E8EAF0'
      local ring = isRed and '#C0392B' or '#2C3E50'
      local fg = isRed and '#A5281B' or '#1F2A38'
      L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.42) .. '" fill="' .. fill .. '" stroke="' .. ring .. '" stroke-width="2"/>'
      L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.34) .. '" fill="none" stroke="' .. ring .. '" stroke-width="0.8" opacity="0.6"/>'
      L[#L+1] = '<text x="' .. x .. '" y="' .. (y + 6) .. '" font-size="19" font-weight="bold" text-anchor="middle" fill="' .. fg .. '">' .. esc(R.PIECE_NAMES[p] or '?') .. '</text>'
      if s == lastTo then
        L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.46) .. '" fill="none" stroke="#E23B3B" stroke-width="2"/>'
      end
    end
  end
  -- 起止点标记（走子后）
  if lastFrom then
    local fr, fc = R.row_of(lastFrom), R.col_of(lastFrom)
    local x, y = m + fc*cell, m + fr*cell
    L[#L+1] = '<circle cx="' .. x .. '" cy="' .. y .. '" r="' .. (cell*0.12) .. '" fill="#E23B3B" opacity="0.5"/>'
  end
  -- 原生点击选子态：选中子画方框，合法落点画小圆点，方便不用报坐标直接点。
  if type(selected) == 'number' and selected >= 1 and board[selected] ~= 0 then
    local sr, sc = R.row_of(selected), R.col_of(selected)
    local sx, sy = m + sc*cell, m + sr*cell
    L[#L+1] = '<rect x="' .. (sx - cell*0.5) .. '" y="' .. (sy - cell*0.5) .. '" width="' .. cell .. '" height="' .. cell .. '" fill="none" stroke="#1E88E5" stroke-width="2.5"/>'
    for _, mv in ipairs(R.legal_moves(board, R.color_of(board[selected]))) do
      if mv.from == selected and board[mv.to] == 0 then
        local tr, tc = R.row_of(mv.to), R.col_of(mv.to)
        local tx, ty = m + tc*cell, m + tr*cell
        L[#L+1] = '<circle cx="' .. tx .. '" cy="' .. ty .. '" r="' .. (cell*0.10) .. '" fill="#1E88E5" opacity="0.55"/>'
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
  if not ok or type(st) ~= 'table' or type(st.board) ~= 'table' or #st.board ~= 90 then return nil end
  return st
end

--- 把对局状态写入缓存
---@param st table 对局状态
---@return table|any 处理结果
local function save_state(st)
  if type(host_chat_set) == 'function' then host_chat_set(STATE_KEY, json.encode(st)) end
end

--- 解析格位文本
---@param v any 数值
---@return any 处理结果
-- 坐标解析：接受 "e3" / "E3" / "e,3" / 数字 sq
local function parse_square(v)
  if type(v) == 'number' then
    if v >= 1 and v <= 90 then return math.floor(v) end
    return nil
  end
  local s = tostring(v or ''):upper():gsub('%s', '')
  local colCh, rowNum = s:match('^([A-I])(%d)$')
  if colCh and rowNum then
    local c = string.byte(colCh) - string.byte('A')
    local r = tonumber(rowNum)
    if r >= 0 and r <= 9 then return R.sq(r, c) end
  end
  local a, b = s:match('^(%d+)%s*,%s*(%d+)$')
  if a and b then
    local r, c = tonumber(a), tonumber(b)
    if R.in_board(r, c) then return R.sq(r, c) end
  end
  return nil
end

--- 格式化格位文本
---@param s string 字符串
---@return string 格式化文本
local function fmt_sq(s)
  return FILES[R.col_of(s)+1] .. R.row_of(s)
end

--- 返回当前对局状态
---@param st table 对局状态
---@return any 处理结果
-- 人为终局（求和 / 认输）无法从棋盘局面推导，单独记在 st.result 里。
-- current_status 优先返回它，好让终局落库 / 复盘 / 按钮禁用全部复用既有逻辑。
-- result='draw' 双方和棋；'resign' 表示玩家认输、AI 获胜。
local function current_status(st)
  if st.result == 'draw' then
    return { over = true, winner = -1, reason = 'draw' }
  end
  if st.result == 'resign' then
    return { over = true, winner = st.ai_side, reason = 'resign' }
  end
  return R.game_status(st.board, st.turn, st.halfmove or 0)
end

--- 判断是否记录了上一手
---@param st table 对局状态
---@return boolean 判断结果
local function has_last(st)
  return type(st.last_to) == 'number' and st.last_to >= 1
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
---@return any 处理结果
-- 完整棋谱文本：对局结束后回传宿主，让 AI 能评价全局。
-- history 逐手存 {from, to, side}，用坐标记谱（列 a-i / 行 0-9），简明且无歧义。
local function record_text(st)
  local h = st.history
  if type(h) ~= 'table' or #h == 0 then return '' end
  local parts = {}
  for i, mv in ipairs(h) do
    local side = mv.side == RED and '红' or '黑'
    parts[#parts+1] = '第' .. i .. '手 ' .. side .. ' ' .. fmt_sq(mv.from) .. '→' .. fmt_sq(mv.to)
  end
  local status = current_status(st)
  -- 这段是注入给 AI 自己读的 prompt：一律用绝对角色「AI / 玩家」写清楚谁执什么、谁赢了。
  -- 绝不能用「你/我」——AI 会把材料里的「你」当成自己，导致把胜负说反。
  local head = '【复盘材料｜这是一盘刚结束的对局记录，只给你自己看。别复述原文，别逐手念流水账。】\n'
    .. '角色约定：下面「AI」指你自己，「玩家」指和你聊天的真人。\n'
    .. '中国象棋：AI 执' .. ((st.ai_side == RED) and '红' or '黑') .. '，玩家执' .. ((st.player_side == RED) and '红' or '黑') .. '。完整棋谱：\n'
  local result
  if status.reason == 'resign' then
    -- 玩家主动认输：赢家是 AI，但要点明是认输，别让 AI 复盘时说成自己把对方将死了。
    result = '\n本局结果：玩家主动认输，AI（你自己）执' .. ((st.ai_side == RED) and '红棋' or '黑棋') .. '获胜。'
  elseif status.reason == 'draw' or status.winner == -1 then
    if st.result == 'draw' then
      result = '\n本局结果：玩家主动求和，双方和棋，没有赢家。'
    else
      result = '\n本局结果：和棋（连续 20 回合无吃子），没有赢家。'
    end
  elseif status.over then
    local who = (status.winner == st.ai_side) and 'AI（你自己）' or '玩家'
    result = '\n本局结果：' .. who .. '执' .. (status.winner == RED and '红棋' or '黑棋') .. '获胜。'
  else result = '\n本局结果：对局进行到一半，暂时停下，尚未分出胜负。' end
  return head .. table.concat(parts, '；') .. result .. REVIEW_GUIDE
end

--- 按对局结果生成回复
---@param st table 对局状态
---@param status string|table 状态
---@param extra string|table 附加内容
---@return nil 无返回值
local function reply(st, status, extra)
  local selected = (type(st.selected) == 'number' and st.selected >= 1) and st.selected or 0
  local svg = render_svg(st.board, has_last(st) and st.last_from or 0,
                         has_last(st) and st.last_to or 0, status, st.player_side, selected)
  local text
  if status.over then
    if status.reason == 'resign' then
      text = '你认输了，AI（' .. (status.winner == RED and '红方' or '黑方') .. '）获胜。想再来一局说「新开一盘象棋」。'
    elseif status.winner == -1 then
      text = '和棋。想再来一局说「新开一盘象棋」。'
    else
      local who = status.winner == st.player_side and '你' or 'AI'
      text = (status.winner == RED and '红方' or '黑方') .. '（' .. who .. '）赢了！'
    end
  else
    local moveDesc = ''
    if has_last(st) then
      moveDesc = '上一步 ' .. fmt_sq(st.last_from) .. '→' .. fmt_sq(st.last_to) .. '。'
    end
    text = (extra or '') .. moveDesc .. '轮到你走。'
  end
  local winnerStr = ''
  if status.over then winnerStr = status.winner == -1 and 'draw' or (status.winner == RED and 'red' or 'black') end
  -- 按钮随棋局阶段变化：对局中给悔棋 / 求和 / 认输 / 重开 / 退出；终局只留重开 + 退出。
  -- 求和、认输是主动结束对局的确定性操作，直接回传对应 action，不经模型。
  local buttons
  if status.over then
    buttons = {
      { id = 'new', label = '重新开局', action = 'new' },
      { id = 'exit', label = '退出对局', action = 'stop', exit = true },
    }
  else
    buttons = {
      { id = 'undo', label = '悔棋', action = 'undo' },
      { id = 'draw', label = '求和', action = 'draw' },
      { id = 'resign', label = '认输', action = 'resign', style = 'danger' },
      { id = 'new', label = '重新开局', action = 'new' },
      { id = 'exit', label = '退出对局', action = 'stop', exit = true },
    }
  end
  -- board_state 给原生全屏对弈页绘制用（不回传 AI）；坐标换算 / 选中逻辑留在插件（见 tap）。
  return json.encode({
    ok = true,
    content = status.over and ('象棋结束：' .. text) or ('象棋进行中。' .. text),
    direct_reply = { svg = svg, text = text },
    status = status.over and status.reason or 'playing',
    winner = winnerStr,
    last_to = has_last(st) and st.last_to or 0,
    in_check = R.in_check(st.board, st.turn),
    -- panel 是通用「插件画布页」协议：画布页只看这段，不认识棋类细节。
    panel = {
      text = text,
      done = status.over,
      -- 对弈棋盘 / 战况不进会话记录：画布页只在 record=true 时落库，
      -- 聊天里也靠这个标记跳过 direct_reply 落库（见宿主 ToolDirectReply）。
      record = false,
      buttons = buttons,
    },
    board_state = {
      game = 'xiangqi',
      board = st.board,
      rows = 10, cols = 9,
      cell = CELL_PX, margin = MARGIN_PX,
      boardW = SVG_W, boardH = SVG_H,
      player_side = st.player_side,
      winner = winnerStr,
      over = status.over,
      turn = st.turn,
      selected = selected,
      last_from = has_last(st) and st.last_from or 0,
      last_to = has_last(st) and st.last_to or 0,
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
    return '用户说不想玩中国象棋了，这盘棋已结束。别再调用 xiangqi 工具，正常回应就好。'
  end
  -- 五子棋 / 象棋不隐藏用户文本：走子意图和坐标对 AI 可见。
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
        fragment = '用户明确想下中国象棋。请立即调用 xiangqi 工具、action=new 开局，' ..
                   '不要只用文字答应。棋面状态对 AI 可见，用户报走法时照图应手。',
      })
    end
    return json.encode({ inject_skill = false, fragment = '' })
  end
  return json.encode({
    inject_skill = false,
    fragment = '中国象棋对局进行中。棋面状态可以从之前 xiangqi 工具返回的 SVG / 战况直接看到，' ..
               '用户报走法时调用 xiangqi 的 move；用户说「求和 / 和棋」时调用 draw、「认输 / 我输了」时调用 resign；' ..
               '用户说「不玩了 / 停 / 结束」时调用 stop 回到普通聊天。',
  })
end

-- ---------- 入口 ----------

--- 声明工具规格
---@return string 工具规格 JSON
function spec()
  return json.encode({
    name = 'xiangqi',
    brief = '中国象棋对弈：新局 / 走子 / 悔棋 / 求和 / 认输 / 看棋面，每步给带坐标的棋盘图',
    description = '和用户下中国象棋。你走一步、AI 应一步，每次返回带坐标（列 a-i、行 0-9）的 SVG 棋盘图和战况。棋局按会话隔离。用户说「下象棋」「新开一盘」→ action=new；报出走法（如「炮二平五」或「e7 到 e4」）→ action=move，给 from/to；「悔棋」→ undo；「求和 / 和棋」→ action=draw（双方和棋）；「认输 / 我输了」→ action=resign（玩家认输、你获胜）；「看棋面」→ status；「不玩了 / 停 / 结束」→ action=stop 回到未开局。和猜拳不同，棋局状态对用户文本不脱敏，你从工具返回的棋面就能看见局面。若用户给中文记谱但你不确定坐标，可先看图上的 a-i / 0-9 坐标再走。AI 引擎（经典权重 / 强化学习权重）、难度（简单 / 中等 / 困难）、对局结束后的复盘点评开关都在插件设置页里配置，不在工具参数里传。',
    parameters = { type = 'object', properties = {
      action = { type = 'string', description = 'new=新局 / move=走子 / undo=悔棋 / draw=求和 / resign=认输 / status=看棋面 / stop=结束棋局 / tap=原生棋盘点击（nx/ny） / review=取完整棋谱供 AI 评价', enum = {'new','move','undo','draw','resign','status','stop','tap','review'} },
      nx = { type = 'number', description = 'tap 的横向相对坐标 0~1（相对 SVG viewBox 宽度）' },
      ny = { type = 'number', description = 'tap 的纵向相对坐标 0~1（相对 SVG viewBox 高度）' },
      from = { type = 'string', description = '起点坐标，如 e7（move 时用），也接受 1~90 的格号' },
      to = { type = 'string', description = '终点坐标，如 e4（move 时用）' },
      side = { type = 'string', description = 'new 时玩家执红还是执黑：red（默认，先手）/ black', enum = {'red','black'} }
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
      content = st and '中国象棋已结束。' or '当前没有进行中的中国象棋对局，已保持未开局状态。',
      direct_reply = { text = '这盘象棋结束啦，想再来随时说。' },
    })
  end

  if action == 'new' then
    local side = tostring(args.side or 'red')
    local player_side = (side == 'black') and BLACK or RED
    local engine, difficulty, review = ai_settings()
    st = {
      board = R.initial_board(),
      player_side = player_side,
      ai_side = R.opposite(player_side),
      engine = engine,
      difficulty = difficulty,
      review_enabled = review,
      turn = RED,  -- 红先
      halfmove = 0,
      history = {},
      last_from = 0,
      last_to = 0,
      selected = 0,
    }
    save_state(st)
    local extra = '新开一盘，你执' .. (player_side == RED and '红' or '黑') .. '（红先）。'
    -- 玩家执黑时 AI（红）先走一步
    if st.player_side == BLACK then
      local mv = ai_choose(st.board, st.ai_side, st.difficulty, st.engine)
      if mv then
        st.last_from, st.last_to = mv.from, mv.to
        st.history[#st.history+1] = { from = mv.from, to = mv.to, side = st.ai_side }
        R.do_move(st.board, mv)
        st.turn = RED
      end
      save_state(st)
    end
    return reply(st, current_status(st), extra)
  end

  if not st then
    return json.encode({ ok = false, error = '还没有棋局。如果用户想下象棋，请调用 xiangqi、action=new 开局；不要反复查棋面。' })
  end

  -- 原生全屏对弈页点击落子（两段式：先点自己的子选中，再点目标走子）。
  -- nx/ny 是 0~1 相对坐标，tap_to_sq 按 SVG 几何换算格点。本地直接驱动，
  -- 复用和 move 相同的合法性校验 + AI 应手，不经过模型。
  if action == 'tap' then
    local sq = tap_to_sq(tonumber(args.nx), tonumber(args.ny))
    if not sq then
      return json.encode({ ok = false, error = '点击位置无效，请点棋盘交叉点。' })
    end
    local st0 = current_status(st)
    if st0.over then return reply(st, st0, '这盘已经结束了，想再来就说「新开一盘」。') end
    if st.turn ~= st.player_side then
      return json.encode({ ok = false, error = '还没轮到你走。' })
    end

    local selected = (type(st.selected) == 'number' and st.selected >= 1) and st.selected or 0
    -- 第一次点：选中己方棋子（再点同一格取消选中）
    if selected == 0 or selected == sq then
      local piece = st.board[sq]
      if selected == sq then
        st.selected = 0
        save_state(st)
        return reply(st, current_status(st), '已取消选中。')
      end
      if piece == 0 or R.color_of(piece) ~= st.player_side then
        return json.encode({ ok = false, error = '请先点你自己的棋子（' .. (st.player_side == RED and '红' or '黑') .. '方）。' })
      end
      st.selected = sq
      save_state(st)
      return reply(st, current_status(st), '已选中 ' .. fmt_sq(sq) .. '，再点目标位置落子。')
    end

    -- 第二次点：把 selected→sq 当作一步 move 执行
    local from = selected
    local chosen = nil
    for _, mv in ipairs(R.legal_moves(st.board, st.player_side)) do
      if mv.from == from and mv.to == sq then chosen = mv break end
    end
    st.selected = 0
    if not chosen then
      save_state(st)
      return json.encode({ ok = false, error = '这步不合法，已取消选中。' })
    end
    return handle_tool('xiangqi', json.encode({ action = 'move', from = fmt_sq(from), to = fmt_sq(sq) }))
  end

  -- 画布页结束前取棋谱：返回完整对局文本供 AI 评价，不改棋局状态。
  -- 复盘可选：设置 review_enabled=false 时只回空串，宿主不注入点评材料。
  if action == 'review' then
    return json.encode({
      ok = true,
      review = st.review_enabled ~= false and record_text(st) or '',
    })
  end

  -- 主动求和 / 认输：写一个人为终局结果，交给 reply 复用终局的落库 + 复盘链路。
  -- 和棋双方无赢家；认输时玩家输、AI（ai_side）赢。已在终局的棋局不再重复结束。
  if action == 'draw' or action == 'resign' then
    if current_status(st).over then
      return reply(st, current_status(st), '这盘已经结束了，想再来就说「新开一盘」。')
    end
    st.result = (action == 'resign') and 'resign' or 'draw'
    st.selected = 0
    save_state(st)
    return reply(st, current_status(st))
  end

  if action == 'undo' then
    -- 悔棋即撤销求和 / 认输这类人为终局，否则 result 留着会让棋局一直显示已结束。
    st.result = nil
    local h = st.history
    if type(h) ~= 'table' or #h == 0 then
      save_state(st)
      return reply(st, current_status(st), '还没有走子可悔。')
    end
    local undo = math.min(2, #h)
    for _ = 1, undo do
      local mv = table.remove(h)
      if mv then
        -- 逆序还原：do_move 把 from 清空、to 置子；撤销要把 to 还原、from 放回
        local piece = st.board[mv.to]
        st.board[mv.to] = 0
        st.board[mv.from] = piece
      end
    end
    if #h > 0 then
      st.last_from, st.last_to = h[#h].from, h[#h].to
    else
      st.last_from, st.last_to = 0, 0
    end
    st.turn = st.player_side
    st.halfmove = 0
    st.selected = 0
    save_state(st)
    return reply(st, current_status(st), '已悔棋。')
  end

  if action == 'status' then
    return reply(st, current_status(st), '')
  end

  if action == 'move' then
    local st0 = current_status(st)
    if st0.over then return reply(st, st0, '这盘已经结束了，想再来就说「新开一盘」。') end
    if st.turn ~= st.player_side then
      return json.encode({ ok = false, error = '还没轮到你走。' })
    end
    local from, to = parse_square(args.from), parse_square(args.to)
    if not from or not to then
      return json.encode({ ok = false, error = '坐标无效。用列 a~i + 行 0~9，例如 from=e7、to=e4。' })
    end
    local piece = st.board[from]
    if piece == 0 or R.color_of(piece) ~= st.player_side then
      return json.encode({ ok = false, error = '起点没有你的棋子。' })
    end
    -- 找匹配的合法走法
    local chosen = nil
    for _, m in ipairs(R.legal_moves(st.board, st.player_side)) do
      if m.from == from and m.to == to then chosen = m break end
    end
    if not chosen then
      return json.encode({ ok = false, error = '这步不合法。' })
    end

    local notation = R.move_to_chinese(st.board, chosen)
    local cap = R.do_move(st.board, chosen)
    st.halfmove = (cap == 0) and ((st.halfmove or 0) + 1) or 0
    st.last_from, st.last_to = chosen.from, chosen.to
    st.history[#st.history+1] = { from = chosen.from, to = chosen.to, side = st.player_side }
    st.turn = st.ai_side

    local s1 = current_status(st)
    if s1.over then
      save_state(st)
      return reply(st, s1, '你走：' .. notation .. '。')
    end

    -- AI 应手
    local mv = ai_choose(st.board, st.ai_side, st.difficulty)
    if mv then
      local aiNotation = R.move_to_chinese(st.board, mv)
      cap = R.do_move(st.board, mv)
      st.halfmove = (cap == 0) and ((st.halfmove or 0) + 1) or 0
      st.last_from, st.last_to = mv.from, mv.to
      st.history[#st.history+1] = { from = mv.from, to = mv.to, side = st.ai_side }
      st.turn = st.player_side
      notation = notation .. '；AI：' .. aiNotation
    end
    save_state(st)
    return reply(st, current_status(st), '你走：' .. notation .. '。')
  end

  return json.encode({ ok = false, error = '未知操作：' .. action })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json) return handle_tool('xiangqi', args_json) end
