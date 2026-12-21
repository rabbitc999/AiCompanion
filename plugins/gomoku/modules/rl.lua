-- 五子棋强化学习引擎（移植自 Chess/gomoku 的引擎与训练权重）。
-- 模型本质是一张 16 维线性特征权重表：己方 8 维 + 对方 8 维，纯查表打分，
-- 不需要 ML 运行时、不联网。算法是 negamax + alpha-beta，难度 = 搜索深度 + 候选数 + 噪声。
-- 本模块只做纯计算，不读 host_*，桌面 Lua 可直接单测。

local M = {}

local N = 15
local CELLS = N * N
local EMPTY, BLACK, WHITE = 0, 1, 2
local DIRS = { {0,1}, {1,0}, {1,1}, {1,-1} }

--- 把行列转换为线性索引
---@param r number 半径
---@param c number 列号
---@return any 处理结果
local function idx(r, c) return r * N + c + 1 end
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

-- 训练权重：真相源是本插件 data/rl-weights.json（Chess/gomoku 的训练产物），
-- 换训练成果只改 JSON、不动代码。内置常量仅作资源读不到时的兜底，保证棋局不崩。
-- 前 8 维己方：five/open_four/four/open_three/three/open_two/two/center；后 8 维对方同序。
local FALLBACK_WEIGHTS = {
  4159613.835678, 357125.299557, 19327.148468, 2970.176388,
  -392.174448, -72.310922, 862.186926, 115.448046,
  -4000000.000000, -210221.911751, -51665.461037, 5175.044488,
  -306.725085, -331.016670, 579.944983, 60.976017,
}

--- 加载 AI 评估权重
---@return table 权重表
local function load_weights()
  local raw = type(host_read_asset) == 'function' and host_read_asset('data/rl-weights.json') or nil
  if not raw or raw == '' then return FALLBACK_WEIGHTS end
  local ok, parsed = pcall(json.decode, raw)
  if not ok or type(parsed) ~= 'table' or type(parsed.weights) ~= 'table' then return FALLBACK_WEIGHTS end
  local w = {}
  for i = 1, 16 do
    local v = tonumber(parsed.weights[i])
    if v == nil then return FALLBACK_WEIGHTS end
    w[i] = v
  end
  return w
end

local WEIGHTS = load_weights()

-- 三档难度：depth/候选数/噪声与参考项目 LEVEL_CONFIG 一致。
M.LEVELS = {
  easy   = { depth = 1, candidates = 8,  noise = 0.55 },
  medium = { depth = 2, candidates = 10, noise = 0.18 },
  hard   = { depth = 2, candidates = 12, noise = 0.0  },
}

-- 所有直线（行/列/两个斜向），用于滑动窗口抽特征。构建一次，全模块复用。
local LINES = (function()
  local out = {}
  for r = 0, N - 1 do
    local line = {}
    for c = 0, N - 1 do line[#line + 1] = idx(r, c) end
    out[#out + 1] = line
  end
  for c = 0, N - 1 do
    local line = {}
    for r = 0, N - 1 do line[#line + 1] = idx(r, c) end
    out[#out + 1] = line
  end
  for s = 0, 2 * N - 2 do
    local line = {}
    for r = 0, N - 1 do
      local c = s - r
      if c >= 0 and c < N then line[#line + 1] = idx(r, c) end
    end
    out[#out + 1] = line
  end
  for d = 0, 2 * N - 2 do
    local line = {}
    for r = 0, N - 1 do
      local c = r + d - (N - 1)
      if c >= 0 and c < N then line[#line + 1] = idx(r, c) end
    end
    out[#out + 1] = line
  end
  return out
end)()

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
    if n >= 5 then return true end
  end
  return false
end

--- 列出目标位置附近的格子
---@param board table 棋盘
---@return table|any 处理结果
local function nearby_cells(board)
  local marked, any = {}, false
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
  return out
end

--- 计算局部分值
---@param board table 棋盘
---@param pos table 位置
---@param color string 棋子颜色
---@return table|any 处理结果
-- 单点启发式评分（用于候选点排序，非最终评估）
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

--- 生成候选着法列表
---@param board table 棋盘
---@param color string 棋子颜色
---@param limit number 上限
---@return table|any 处理结果
local function candidates(board, color, limit)
  local cells = nearby_cells(board)
  local opp = opposite(color)
  local scored = {}
  for _, p in ipairs(cells) do
    local s
    if is_winning_move(board, p, color) then s = 1000000000
    elseif is_winning_move(board, p, opp) then s = 900000000
    else s = local_score(board, p, color) end
    scored[#scored + 1] = { pos = p, score = s }
  end
  table.sort(scored, function(a, b)
    if a.score ~= b.score then return a.score > b.score end
    return a.pos > b.pos
  end)
  local out = {}
  for i = 1, math.min(limit, #scored) do out[i] = scored[i].pos end
  return out
end

--- 从棋盘中提取一个棋块
---@param board table 棋盘
---@param color string 棋子颜色
---@return table|any 处理结果
-- 抽单方 8 维特征：五 / 活四 / 四 / 活三 / 三 / 活二 / 二 / 中心度
local function extract_one(board, color)
  local f = { 0, 0, 0, 0, 0, 0, 0, 0 }
  local opp = opposite(color)
  for _, line in ipairs(LINES) do
    local padded = { opp }
    for _, p in ipairs(line) do padded[#padded + 1] = board[p] end
    padded[#padded + 1] = opp
    for i = 1, #padded - 4 do
      local mine, theirs = 0, 0
      for k = 0, 4 do
        local v = padded[i + k]
        if v == color then mine = mine + 1
        elseif v == opp then theirs = theirs + 1 end
      end
      if theirs == 0 and mine > 0 then
        local open = (padded[i] == EMPTY and padded[i + 5] == EMPTY)
        if mine == 5 then f[1] = f[1] + 1
        elseif mine == 4 then f[3] = f[3] + 1; if open then f[2] = f[2] + 1 end
        elseif mine == 3 then f[5] = f[5] + 1; if open then f[4] = f[4] + 1 end
        elseif mine == 2 then f[7] = f[7] + 1; if open then f[6] = f[6] + 1 end
        end
      end
    end
  end
  local center = 0
  for p = 1, CELLS do
    if board[p] == color then
      local r, c = rc(p)
      center = center + (7 - math.max(math.abs(r - 7), math.abs(c - 7))) / 7
    end
  end
  f[8] = center
  return f
end

--- 评估局面分值
---@param board table 棋盘
---@param side string 行棋方
---@return table|any 处理结果
local function evaluate(board, side)
  local own = extract_one(board, side)
  local opp = extract_one(board, opposite(side))
  local s = 0
  for i = 1, 8 do s = s + own[i] * WEIGHTS[i] + opp[i] * WEIGHTS[8 + i] end
  return s
end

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

--- 按难度选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param seed number 种子
---@return table 选中着法
-- 选点：先赢 → 再堵 → negamax 排序 → 噪声抽样
function M.choose(board, side, difficulty, seed)
  local cfg = M.LEVELS[difficulty] or M.LEVELS.medium
  local work = {}
  for i = 1, CELLS do work[i] = board[i] end
  local opp = opposite(side)
  local MATE = 1e8
  local rand = make_rng(seed)

  --- 用负极大值算法搜索
  ---@param player string 当前玩家
  ---@param d number 深度
  ---@param alpha0 any 初始 Alpha 值
  ---@param beta number Beta 值
  ---@return any 处理结果
  local function negamax(player, d, alpha0, beta)
    if d <= 0 then return evaluate(work, player) end
    local moves = candidates(work, player, 10)
    if #moves == 0 then return 0 end
    local alpha = alpha0
    local best = -math.huge
    for _, p in ipairs(moves) do
      if is_winning_move(work, p, player) then
        if MATE > best then best = MATE end
        break
      end
      work[p] = player
      local score = -negamax(opp, d - 1, -beta, -alpha)
      work[p] = EMPTY
      if score > best then best = score end
      if score > alpha then alpha = score end
      if alpha >= beta then break end
    end
    return best
  end

  local near = nearby_cells(work)
  -- 自己能成五就直接赢
  for _, p in ipairs(near) do
    if is_winning_move(work, p, side) then return p end
  end
  -- 对手下一步成五就堵（简单档有噪声概率放水）
  local block = nil
  for _, p in ipairs(near) do
    if is_winning_move(work, p, opp) then block = p break end
  end
  if block and not (difficulty == 'easy' and rand() < cfg.noise) then return block end

  local moves = candidates(work, side, cfg.candidates)
  if #moves == 0 then
    moves = {}
    for _, p in ipairs(near) do
      if not is_winning_move(work, p, side) then moves[#moves + 1] = p end
    end
    if #moves == 0 then return near[1] or idx(7, 7) end
  end

  local pairs = {}
  for _, p in ipairs(moves) do
    local s
    if is_winning_move(work, p, side) then s = MATE
    else
      work[p] = side
      s = -negamax(opp, cfg.depth - 1, -math.huge, math.huge)
      work[p] = EMPTY
    end
    pairs[#pairs + 1] = { pos = p, score = s }
  end
  table.sort(pairs, function(a, b)
    if a.score ~= b.score then return a.score > b.score end
    return a.pos > b.pos
  end)

  local pick = 1
  if cfg.noise > 0 and rand() < cfg.noise and #pairs > 1 then
    local top = math.min(4, #pairs)
    pick = math.floor(rand() * top) + 1
  end
  return pairs[pick].pos
end

--- 提取局面特征
---@param board table 棋盘
---@param side string 行棋方
---@return table 特征表
-- 暴露给测试：抽取的特征向量与评估分（调试/验证用）
function M.features(board, side)
  local own = extract_one(board, side)
  local opp = extract_one(board, opposite(side))
  local f = {}
  for i = 1, 8 do f[i] = own[i]; f[8 + i] = opp[i] end
  return f
end
--- 评估局面分值
---@param board table 棋盘
---@param side string 行棋方
---@return number 局面分值
function M.evaluate(board, side) return evaluate(board, side) end

return M
