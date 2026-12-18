-- 中国象棋规则引擎（移植自参考程序 src/types.ts / board.ts / moves.ts）。
-- 棋盘 90 格：row 0~9（0 为黑方底线、9 为红方底线），col 0~8，sq = row*9 + col + 1（1-based）。
-- 棋子编码：空 0；红 1~7；黑 9~15（+8）。类型 1帅/2仕/3相/4马/5车/6炮/7兵。

local M = {}

local KING, ADVISOR, ELEPHANT, HORSE, ROOK, CANNON, SOLDIER = 1, 2, 3, 4, 5, 6, 7
local RED, BLACK = 0, 1

M.KING, M.ADVISOR, M.ELEPHANT, M.HORSE = KING, ADVISOR, ELEPHANT, HORSE
M.ROOK, M.CANNON, M.SOLDIER = ROOK, CANNON, SOLDIER
M.RED, M.BLACK, M.EMPTY = RED, BLACK, 0

local PIECE_NAMES = {
  [1]='帅', [2]='仕', [3]='相', [4]='马', [5]='车', [6]='炮', [7]='兵',
  [9]='将', [10]='士', [11]='象', [12]='马', [13]='车', [14]='炮', [15]='卒',
}
M.PIECE_NAMES = PIECE_NAMES

function M.sq(row, col) return row * 9 + col + 1 end
function M.row_of(s) return math.floor((s - 1) / 9) end
function M.col_of(s) return (s - 1) % 9 end
function M.opposite(c) return c == RED and BLACK or RED end
function M.color_of(p) return p == 0 and RED or math.floor(p / 8) end
function M.type_of(p) return p % 8 end
function M.in_board(r, c) return r >= 0 and r < 10 and c >= 0 and c < 9 end

function M.in_palace(color, r, c)
  if c < 3 or c > 5 then return false end
  return color == BLACK and (r >= 0 and r <= 2) or (r >= 7 and r <= 9)
end

function M.crossed_river(color, row)
  return color == RED and row <= 4 or color == BLACK and row >= 5
end

function M.initial_board()
  local b = {}
  for i = 1, 90 do b[i] = 0 end
  local back = { 5, 4, 3, 2, 1, 2, 3, 4, 5 }
  for col = 0, 8 do
    b[M.sq(0, col)] = back[col + 1] + 8   -- 黑方底线
    b[M.sq(9, col)] = back[col + 1]       -- 红方底线
  end
  b[M.sq(2, 1)] = 14; b[M.sq(2, 7)] = 14  -- 黑炮
  b[M.sq(7, 1)] = 6;  b[M.sq(7, 7)] = 6   -- 红炮
  for _, col in ipairs({0, 2, 4, 6, 8}) do
    b[M.sq(3, col)] = 15  -- 黑卒
    b[M.sq(6, col)] = 7   -- 红兵
  end
  return b
end

function M.find_king(board, color)
  local king = color == RED and 1 or 9
  for s = 1, 90 do if board[s] == king then return s end end
  return -1
end

-- 两将同列且中间无子 = 照面
function M.kings_facing(board)
  local rk, bk = M.find_king(board, RED), M.find_king(board, BLACK)
  if rk < 0 or bk < 0 then return false end
  if M.col_of(rk) ~= M.col_of(bk) then return false end
  local lo, hi = math.min(rk, bk) + 9, math.max(rk, bk)
  local s = lo
  while s < hi do
    if board[s] ~= 0 then return false end
    s = s + 9
  end
  return true
end

local ORTHO = { {-1,0}, {1,0}, {0,-1}, {0,1} }

-- 生成某方伪合法走法（未过滤自将）。move = {from, to, capture}
function M.pseudo_moves(board, color)
  local moves = {}
  local forward = color == RED and -1 or 1

  local function push(from, to)
    if to < 1 or to > 90 then return end
    local target = board[to]
    if target ~= 0 and M.color_of(target) == color then return end
    moves[#moves + 1] = { from = from, to = to, capture = target }
  end

  for from = 1, 90 do
    local piece = board[from]
    if piece ~= 0 and M.color_of(piece) == color then
      local t = M.type_of(piece)
      local row, col = M.row_of(from), M.col_of(from)

      if t == KING then
        for _, d in ipairs(ORTHO) do
          local r, c = row + d[1], col + d[2]
          if M.in_palace(color, r, c) then push(from, M.sq(r, c)) end
        end
        -- 飞将：同列中间无子可吃对方将帅
        local enemy = color == RED and 9 or 1
        local step = color == RED and -1 or 1
        local r = row + step
        while r >= 0 and r < 10 do
          local to = M.sq(r, col)
          local p = board[to]
          if p ~= 0 then
            if p == enemy then moves[#moves+1] = { from = from, to = to, capture = p } end
            break
          end
          r = r + step
        end

      elseif t == ADVISOR then
        for _, dr in ipairs({-1, 1}) do
          for _, dc in ipairs({-1, 1}) do
            local r, c = row + dr, col + dc
            if M.in_palace(color, r, c) then push(from, M.sq(r, c)) end
          end
        end

      elseif t == ELEPHANT then
        for _, dr in ipairs({-2, 2}) do
          for _, dc in ipairs({-2, 2}) do
            local r, c = row + dr, col + dc
            if M.in_board(r, c) then
              if not (color == RED and r < 5 or color == BLACK and r > 4) then
                -- 塞象眼
                if board[M.sq(row + dr/2, col + dc/2)] == 0 then push(from, M.sq(r, c)) end
              end
            end
          end
        end

      elseif t == HORSE then
        local steps = {
          {-2,-1,-1,0}, {-2,1,-1,0}, {2,-1,1,0}, {2,1,1,0},
          {-1,-2,0,-1}, {1,-2,0,-1}, {-1,2,0,1}, {1,2,0,1},
        }
        for _, s in ipairs(steps) do
          local r, c = row + s[1], col + s[2]
          if M.in_board(r, c) then
            if board[M.sq(row + s[3], col + s[4])] == 0 then push(from, M.sq(r, c)) end
          end
        end

      elseif t == ROOK then
        for _, d in ipairs(ORTHO) do
          local r, c = row + d[1], col + d[2]
          while M.in_board(r, c) do
            local to = M.sq(r, c)
            local p = board[to]
            if p == 0 then
              push(from, to)
            else
              if M.color_of(p) ~= color then push(from, to) end
              break
            end
            r = r + d[1]; c = c + d[2]
          end
        end

      elseif t == CANNON then
        for _, d in ipairs(ORTHO) do
          local r, c = row + d[1], col + d[2]
          local screen = false
          while M.in_board(r, c) do
            local to = M.sq(r, c)
            local p = board[to]
            if not screen then
              if p == 0 then push(from, to) else screen = true end
            else
              if p ~= 0 then
                if M.color_of(p) ~= color then push(from, to) end
                break
              end
            end
            r = r + d[1]; c = c + d[2]
          end
        end

      elseif t == SOLDIER then
        local r = row + forward
        if M.in_board(r, col) then push(from, M.sq(r, col)) end
        if M.crossed_river(color, row) then
          for _, dc in ipairs({-1, 1}) do
            local c = col + dc
            if M.in_board(row, c) then push(from, M.sq(row, c)) end
          end
        end
      end
    end
  end
  return moves
end

-- 某方棋子是否攻击目标格（含飞将），用于将军判定
function M.is_square_attacked(board, target, by)
  local tRow, tCol = M.row_of(target), M.col_of(target)

  local rook = by == RED and 5 or 13
  local king = by == RED and 1 or 9
  local cannon = by == RED and 6 or 14
  for _, d in ipairs(ORTHO) do
    local r, c = tRow + d[1], tCol + d[2]
    local screen = false
    while r >= 0 and r < 10 and c >= 0 and c < 9 do
      local p = board[M.sq(r, c)]
      if not screen then
        if p ~= 0 then
          if p == rook then return true end
          if p == king then return true end  -- 照面也算攻击
          screen = true
        end
      else
        if p ~= 0 then
          if p == cannon then return true end
          break
        end
      end
      r = r + d[1]; c = c + d[2]
    end
  end

  local horse = by == RED and 4 or 12
  local hm = {
    {-2,-1,-1,0}, {-2,1,-1,0}, {2,-1,1,0}, {2,1,1,0},
    {-1,-2,0,-1}, {1,-2,0,-1}, {-1,2,0,1}, {1,2,0,1},
  }
  for _, s in ipairs(hm) do
    local r, c = tRow + s[1], tCol + s[2]
    if r >= 0 and r < 10 and c >= 0 and c < 9 then
      if board[M.sq(tRow + s[3], tCol + s[4])] == 0 then
        if board[M.sq(r, c)] == horse then return true end
      end
    end
  end

  local soldier = by == RED and 7 or 15
  local forward = by == RED and -1 or 1
  local sr = tRow - forward
  if sr >= 0 and sr < 10 and board[M.sq(sr, tCol)] == soldier then return true end
  local crossed = by == RED and tRow <= 4 or by == BLACK and tRow >= 5
  if crossed then
    for _, dc in ipairs({-1, 1}) do
      local c = tCol + dc
      if c >= 0 and c < 9 and board[M.sq(tRow, c)] == soldier then return true end
    end
  end

  local advisor = by == RED and 2 or 10
  local elephant = by == RED and 3 or 11
  for _, dr in ipairs({-1, 1}) do
    for _, dc in ipairs({-1, 1}) do
      local r, c = tRow + dr, tCol + dc
      if r >= 0 and r < 10 and c >= 0 and c < 9 then
        local p = board[M.sq(r, c)]
        if p == advisor or p == king then return true end
        local er, ec = tRow + dr*2, tCol + dc*2
        if er >= 0 and er < 10 and ec >= 0 and ec < 9 then
          if board[M.sq(r, c)] == 0 and board[M.sq(er, ec)] == elephant then return true end
        end
      end
    end
  end
  return false
end

function M.in_check(board, color)
  local kingSq = M.find_king(board, color)
  if kingSq < 0 then return true end
  if M.kings_facing(board) then return true end
  return M.is_square_attacked(board, kingSq, M.opposite(color))
end

-- 就地落子/撤销，返回被吃子
function M.do_move(board, move)
  local captured = board[move.to]
  board[move.to] = board[move.from]
  board[move.from] = 0
  return captured
end

function M.undo_move(board, move, captured)
  board[move.from] = board[move.to]
  board[move.to] = captured
end

-- 合法走法：走完己方将帅不能挨将
function M.legal_moves(board, color)
  local result = {}
  for _, move in ipairs(M.pseudo_moves(board, color)) do
    local captured = M.do_move(board, move)
    local ok = not M.in_check(board, color)
    M.undo_move(board, move, captured)
    if ok then result[#result+1] = move end
  end
  return result
end

function M.has_legal_move(board, color)
  for _, move in ipairs(M.pseudo_moves(board, color)) do
    local captured = M.do_move(board, move)
    local ok = not M.in_check(board, color)
    M.undo_move(board, move, captured)
    if ok then return true end
  end
  return false
end

-- 终局：困毙也算负；连续 120 半回合无吃子判和
function M.game_status(board, side, halfmove)
  halfmove = halfmove or 0
  if M.has_legal_move(board, side) then
    if halfmove >= 120 then return { over = true, winner = -1, reason = 'draw' } end
    return { over = false, winner = -1, reason = '' }
  end
  return {
    over = true,
    winner = M.opposite(side),
    reason = M.in_check(board, side) and 'checkmate' or 'stalemate',
  }
end

-- 中文记谱（简易）：如 车二进一
function M.move_to_chinese(board, move)
  local piece = board[move.from]
  local name = PIECE_NAMES[piece] or '?'
  local color = M.color_of(piece)
  local fromCol = M.col_of(move.from)
  local toCol = M.col_of(move.to)
  local cn = {'一','二','三','四','五','六','七','八','九'}
  local num = color == RED and (9 - fromCol) or (fromCol + 1)
  local dr = M.row_of(move.to) - M.row_of(move.from)
  local verb
  if dr == 0 then verb = '平'
  elseif color == RED and dr < 0 or color == BLACK and dr > 0 then verb = '进'
  else verb = '退' end
  local target = cn[color == RED and (9 - toCol) or (toCol + 1)] or '?'
  return name .. cn[num] .. verb .. target
end

return M
