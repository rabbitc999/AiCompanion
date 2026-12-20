-- 五子棋禁手规则（移植自 Chess/gomoku/src/forbidden.ts）。
-- 黑方专有：长连、双四、双三；四三不是禁手。白方永无禁手。
-- 纯计算，不依赖 host_*，桌面 Lua 可直接单测。

local M = {}

local N = 15
local CELLS = N * N
local EMPTY, BLACK, WHITE = 0, 1, 2
local DIRS = { {0,1}, {1,0}, {1,1}, {1,-1} }

local function idx(r, c) return r * N + c + 1 end
local function rc(p) local i = p - 1; return math.floor(i / N), i % N end
local function inboard(r, c) return r >= 0 and r < N and c >= 0 and c < N end

-- 取过 (r,c) 的整条直线，两端补对方色作为边界。返回值与 at（落点下标，1-based）。
local function line_at(board, r, c, dr, dc)
  local rr, cc = r, c
  while inboard(rr - dr, cc - dc) do rr = rr - dr; cc = cc - dc end
  local coords = {}
  while inboard(rr, cc) do
    coords[#coords + 1] = idx(rr, cc)
    rr = rr + dr; cc = cc + dc
  end
  local values = { WHITE }
  for _, p in ipairs(coords) do values[#values + 1] = board[p] end
  values[#values + 1] = WHITE
  local at = 1
  for i, p in ipairs(coords) do
    if p == idx(r, c) then at = i break end
  end
  return values, at
end

local function set_at(values, i, color)
  local next = {}
  for k = 1, #values do next[k] = values[k] end
  next[i] = color
  return next
end

-- 连续长度（含 at 所在棋块）
local function run_length(values, i, color)
  local n = 1
  local k = i - 1
  while k >= 1 and values[k] == color do n = n + 1; k = k - 1 end
  k = i + 1
  while k <= #values and values[k] == color do n = n + 1; k = k + 1 end
  return n
end

-- 该方向是否已有立即成五点（四）
local function has_four(values, at, color)
  for d = -4, 4 do
    if d ~= 0 then
      local i = at + d
      if i >= 1 and i < #values and values[i] == EMPTY then
        local after = set_at(values, i, color)
        if run_length(after, at, color) == 5 then return true end
      end
    end
  end
  return false
end

-- 活四：连续四子两端皆空，且包含 at
local function is_open_four(values, at, color)
  if run_length(values, at, color) ~= 4 then return false end
  local start, finish = at, at
  while start > 1 and values[start - 1] == color do start = start - 1 end
  while finish < #values and values[finish + 1] == color do finish = finish + 1 end
  return values[start - 1] == EMPTY and values[finish + 1] == EMPTY
end

-- 活三：再走一手可成活四（包含 at 所在棋块）
local function has_three(values, at, color)
  for d = -3, 3 do
    if d ~= 0 then
      local i = at + d
      if i >= 1 and i < #values and values[i] == EMPTY then
        local after = set_at(values, i, color)
        if run_length(after, at, color) >= 3 and is_open_four(after, i, color) then return true end
      end
    end
  end
  return false
end

-- 返回禁手类型：'overline' / 'double-four' / 'double-three'，非禁手返回 nil
function M.kind(board, pos, color)
  if color ~= BLACK or pos < 1 or pos > CELLS or board[pos] ~= EMPTY then return nil end
  local work = {}
  for i = 1, CELLS do work[i] = board[i] end
  work[pos] = BLACK
  local r, c = rc(pos)
  local four_dirs, three_dirs = 0, 0
  for _, d in ipairs(DIRS) do
    local values, at = line_at(work, r, c, d[1], d[2])
    if run_length(values, at, BLACK) >= 6 then return 'overline' end
    if has_four(values, at, BLACK) then four_dirs = four_dirs + 1
    elseif has_three(values, at, BLACK) then three_dirs = three_dirs + 1 end
  end
  if four_dirs >= 2 then return 'double-four' end
  if three_dirs >= 2 then return 'double-three' end
  return nil
end

function M.is_forbidden(board, pos, color)
  return M.kind(board, pos, color) ~= nil
end

local LABELS = {
  overline = '长连禁手', ['double-four'] = '四四禁手', ['double-three'] = '三三禁手',
}
function M.label(kind) return LABELS[kind] or '禁手' end

return M
