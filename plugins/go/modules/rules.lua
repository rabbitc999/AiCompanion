-- 围棋规则引擎（19 路）。移植自 Chess/go/src/{types,engine,session}.ts。
-- 纯计算模块：不碰 host_*，便于单测。索引用 1-based（1..361），
-- 这样 board 直接 json.encode 出来就是数组，原生对弈页能按 board 绘制。
-- PASS 用 0 表示；EMPTY=0 / BLACK=1 / WHITE=2（棋盘格与 pass 同值 0 不冲突，
-- 因为 pass 只出现在 moves / last 里，不会写进 board 的格位）。

local M = {}

M.N = 19
M.CELLS = 19 * 19
M.EMPTY, M.BLACK, M.WHITE = 0, 1, 2
M.PASS = 0
M.KOMI = 6.5

--- 返回相反颜色
---@param c number 列号
---@return string 相反颜色
function M.opposite(c) return c == M.BLACK and M.WHITE or M.BLACK end

--- 把行列转换为线性索引
---@param r number 半径
---@param c number 列号
---@return number 线性索引
-- 0-based 行列 ↔ 1-based 格号
function M.idx(r, c) return r * 19 + c + 1 end
--- 把位置拆成行列
---@param p table 棋子或位置对象
---@return table 行列坐标
function M.rc(p)
  local i = p - 1
  return math.floor(i / 19), i % 19
end
--- 判断坐标是否在棋盘内
---@param r number 半径
---@param c number 列号
---@return boolean 是否在棋盘内
function M.inboard(r, c) return r >= 0 and r < 19 and c >= 0 and c < 19 end

--- 列出相邻位置集合
---@param pos table 位置
---@return any 处理结果
-- 四邻（1-based 格号），边界自动截断
function M.neighbors(pos)
  if pos < 1 or pos > M.CELLS then return {} end
  local r, c = M.rc(pos)
  local out = {}
  if r > 0 then out[#out+1] = pos - 19 end
  if r < 18 then out[#out+1] = pos + 19 end
  if c > 0 then out[#out+1] = pos - 1 end
  if c < 18 then out[#out+1] = pos + 1 end
  return out
end

--- 创建空棋盘
---@return table 空棋盘
function M.empty_board()
  local b = {}
  for i = 1, M.CELLS do b[i] = M.EMPTY end
  return b
end

--- 复制棋盘
---@param board table 棋盘
---@return table 棋盘副本
function M.clone(board)
  local b = {}
  for i = 1, M.CELLS do b[i] = board[i] end
  return b
end

--- 生成棋盘的缓存键
---@param board table 棋盘
---@return string 棋盘键
-- 棋盘序列化：识别重复局面（简单劫）。同 TS 的 board.join('')。
function M.board_key(board) return table.concat(board, '') end

--- 计算棋块与气
---@param board table 棋盘
---@param pos table 位置
---@return table 棋块与气
-- 同色棋块及其气。返回 { stones = {pos...}, liberties = {pos...} }。
function M.group_and_liberties(board, pos)
  local color = board[pos]
  if color == M.EMPTY or pos < 1 or pos > M.CELLS then
    return { stones = {}, liberties = {} }
  end
  local seen, stones, libs = {}, {}, {}
  local stack = { pos }
  seen[pos] = true
  while #stack > 0 do
    local p = stack[#stack]; stack[#stack] = nil
    stones[#stones + 1] = p
    for _, q in ipairs(M.neighbors(p)) do
      if board[q] == M.EMPTY then
        libs[q] = true
      elseif board[q] == color and not seen[q] then
        seen[q] = true
        stack[#stack + 1] = q
      end
    end
  end
  local lib_list = {}
  for p in pairs(libs) do lib_list[#lib_list + 1] = p end
  return { stones = stones, liberties = lib_list }
end

--- 落子并返回新棋盘
---@param board table 棋盘
---@param pos table 位置
---@param side string 行棋方
---@return table|nil 新棋盘或 nil
-- 落子：处理提子、禁自杀、简单劫。非法返回 nil。
-- 返回 { board = 新棋盘, captured = {被提位置}, ko_point = 劫争禁止点(0=无劫) }
function M.play_move(board, pos, side)
  if pos == M.PASS then
    return { board = M.clone(board), captured = {}, ko_point = 0 }
  end
  if pos < 1 or pos > M.CELLS or board[pos] ~= M.EMPTY then return nil end

  local next = M.clone(board)
  next[pos] = side
  local opp = M.opposite(side)
  local captured, done = {}, {}

  -- 先看四邻的对方棋块，气尽则提
  for _, q in ipairs(M.neighbors(pos)) do
    if board[q] == opp and not done[q] then
      local g = M.group_and_liberties(next, q)
      for _, s in ipairs(g.stones) do done[s] = true end
      if #g.liberties == 0 then
        for _, s in ipairs(g.stones) do
          next[s] = M.EMPTY
          captured[#captured + 1] = s
        end
      end
    end
  end

  -- 禁自杀：落子后自己没气且没提子 → 非法
  local own = M.group_and_liberties(next, pos)
  if #own.liberties == 0 and #captured == 0 then return nil end

  -- 简单劫：只提一子且自己只剩一气 → 被提点是劫争禁止点
  local ko_point = 0
  if #captured == 1 and #own.liberties == 1 then ko_point = captured[1] end
  return { board = next, captured = captured, ko_point = ko_point }
end

--- 计算棋盘得分
---@param board table 棋盘
---@param dead any 死子集合
---@return number 棋盘分值
-- 中国数子法：活子 + 仅被一方围住的空点；dead 为已标记死子的位置集合。
-- 贴目 6.5 计入白方。返回 { black, white, winner, margin }。
function M.score_board(board, dead)
  dead = dead or {}
  local eff = M.clone(board)
  for p in pairs(dead) do
    if eff[p] ~= M.EMPTY then eff[p] = M.EMPTY end
  end
  local black, white = 0, 0
  for p = 1, M.CELLS do
    if eff[p] == M.BLACK then black = black + 1
    elseif eff[p] == M.WHITE then white = white + 1 end
  end
  -- 空点归属：flood fill 连通空区，看边界碰到哪方棋子
  local seen = {}
  for p = 1, M.CELLS do
    if eff[p] == M.EMPTY and not seen[p] then
      local region, stack = {}, { p }
      seen[p] = true
      local touch_b, touch_w = false, false
      while #stack > 0 do
        local q = stack[#stack]; stack[#stack] = nil
        region[#region + 1] = q
        for _, a in ipairs(M.neighbors(q)) do
          if eff[a] == M.EMPTY then
            if not seen[a] then seen[a] = true; stack[#stack + 1] = a end
          elseif eff[a] == M.BLACK then touch_b = true
          elseif eff[a] == M.WHITE then touch_w = true end
        end
      end
      if touch_b and not touch_w then black = black + #region
      elseif touch_w and not touch_b then white = white + #region end
    end
  end
  local white_total = white + M.KOMI
  local winner = 0
  if black > white_total then winner = M.BLACK
  elseif white_total > black then winner = M.WHITE end
  return { black = black, white = white_total, winner = winner,
           margin = math.abs(black - white_total) }
end

--- 生成候选着法列表
---@param board table 棋盘
---@return table 候选列表
-- 候选点：空盘走星位，否则取距已有子两格以内的空点（同 TS candidates）
function M.candidates(board)
  local any = false
  for p = 1, M.CELLS do
    if board[p] ~= M.EMPTY then any = true; break end
  end
  if not any then
    return { M.idx(3,3), M.idx(9,9), M.idx(15,15) }
  end
  local out = {}
  for r = 0, 18 do
    for c = 0, 18 do
      local p = M.idx(r, c)
      if board[p] == M.EMPTY then
        local near = false
        for dr = -2, 2 do
          if near then break end
          for dc = -2, 2 do
            local nr, nc = r + dr, c + dc
            if M.inboard(nr, nc) and board[M.idx(nr, nc)] ~= M.EMPTY then
              near = true; break
            end
          end
        end
        if near then out[#out + 1] = p end
      end
    end
  end
  if #out > 0 then return out end
  for p = 1, M.CELLS do
    if board[p] == M.EMPTY then out[#out + 1] = p end
  end
  return out
end

--- 提取局面特征
---@param board table 棋盘
---@param side string 行棋方
---@param pos table 位置
---@param result table 结果
---@return table 特征表
-- 8 维特征，和 Rust 训练器 / TS 保持一致（见 Chess/go/src/engine.ts features）
function M.features(board, side, pos, result)
  local opp = M.opposite(side)
  local r, c = M.rc(pos)
  local friends, enemies, empties = 0, 0, 0
  local around = M.neighbors(pos)
  for _, q in ipairs(around) do
    if board[q] == side then friends = friends + 1
    elseif board[q] == opp then enemies = enemies + 1
    else empties = empties + 1 end
  end
  local own = M.group_and_liberties(result.board, pos)
  local atari_opp = 0
  for _, q in ipairs(around) do
    if board[q] == opp then
      local g = M.group_and_liberties(result.board, q)
      if #g.liberties == 1 then atari_opp = atari_opp + 1 end
    end
  end
  local center = 1 - (math.abs(r - 9) + math.abs(c - 9)) / 18
  local score = M.score_board(result.board)
  local lead = (side == M.BLACK) and (score.black - score.white) or (score.white - score.black)
  --- 把数值限制在指定区间内
  ---@param v any 数值
  ---@param lo any 下界
  ---@param hi any 上界
  ---@return number 限制后的数值
  local function clamp(v, lo, hi) if v < lo then return lo end if v > hi then return hi end return v end
  return {
    math.min(#result.captured, 8) / 8,
    math.min(#own.liberties, 8) / 8,
    friends / 4,
    math.min(atari_opp, 4) / 4,
    math.max(0, center),
    (#own.liberties <= 1) and 1 or 0,
    empties / 4,
    clamp(lead / 40, -1, 1),
  }
end

--- 按着法序列还原棋盘
---@param moves table 着法序列
---@return table 还原后的棋盘
-- 从着法序列重建棋盘与下一手方（供测试 / 复盘用）
function M.board_from_moves(moves)
  local board = M.empty_board()
  local side = M.BLACK
  for _, pos in ipairs(moves) do
    if pos == M.PASS then
      side = M.opposite(side)
    else
      local res = M.play_move(board, pos, side)
      if res then board = res.board; side = M.opposite(side) end
    end
  end
  return board, side
end

return M
