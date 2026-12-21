-- 中国象棋强化学习评估器（移植自 Chess/chess 的训练权重）。
-- 模型是 14 维线性特征：7 类子力 + 7 类位置，权重由自对弈 TD 学习得到。
-- 单位：Chess 的特征归一化到约 [-2,2]，评估分 ×1000 后与插件搜索的整数分量级一致。
-- 本模块只提供权重与评估函数；搜索（合法走法 / alpha-beta）仍由 main.lua 复用。

local M = {}

local RED, BLACK = 0, 1
local KING, ADVISOR, ELEPHANT, HORSE, ROOK, CANNON, SOLDIER = 1, 2, 3, 4, 5, 6, 7

-- 训练权重：真相源是本插件 data/rl-weights.json（Chess/chess 自对弈 TD 学习产物，
-- 1500 局、基线胜率 0.8384）。换训练成果只改 JSON、不动代码。内置常量仅作兜底。
local FALLBACK_MATERIAL = { 0.0000, 0.2000, 0.0984, 0.1296, 0.1696, 0.1892, 0.1615, 0.1123 }
local FALLBACK_PST_W    = { 0.0000, 0.0000, 0.0000, 0.0000, -0.0238, 0.0827, 0.1194, 0.7107 }

--- 加载 AI 评估权重
---@return table 权重表
local function load_weights()
  local raw = type(host_read_asset) == 'function' and host_read_asset('data/rl-weights.json') or nil
  if not raw or raw == '' then return FALLBACK_MATERIAL, FALLBACK_PST_W end
  local ok, parsed = pcall(json.decode, raw)
  if not ok or type(parsed) ~= 'table'
     or type(parsed.material) ~= 'table' or type(parsed.pst) ~= 'table' then
    return FALLBACK_MATERIAL, FALLBACK_PST_W
  end
  local material, pst = {}, {}
  for i = 1, 8 do
    local m, p = tonumber(parsed.material[i]), tonumber(parsed.pst[i])
    if m == nil or p == nil then return FALLBACK_MATERIAL, FALLBACK_PST_W end
    material[i], pst[i] = m, p
  end
  return material, pst
end

local MATERIAL, PST_W = load_weights()

--- 返回棋子类型
---@param p table 棋子或位置对象
---@return any 处理结果
local function type_of(p) return p % 8 end
--- 返回棋子颜色
---@param p table 棋子或位置对象
---@return any 处理结果
local function color_of(p) return p == 0 and RED or math.floor(p / 8) end

-- 红方视角位置表（与 Chess/chess/src/evaluation.ts buildPst 一致）
local PST = (function()
  local tables = {}
  for t = 1, 7 do tables[t] = {} end
  for row = 0, 9 do
    for col = 0, 8 do
      local sq = row * 9 + col
      local center = 4 - math.abs(col - 4)
      local advance = 9 - row
      tables[1][sq] = 0
      tables[2][sq] = 0
      tables[3][sq] = 0
      tables[4][sq] = center * 3 + advance * 0.6
      tables[5][sq] = center * 2 + advance * 0.4
      tables[6][sq] = center * 2 + (9 - math.abs(row - 7)) * 0.4
      tables[7][sq] = advance * 4 + center + (row <= 4 and 12 or 0)
    end
  end
  return tables
end)()

--- 提取局面特征
---@param board table 棋盘
---@return table 特征表
-- 14 维特征（红方视角）：0~6 子力差/16，7~13 位置差/100
function M.features(board)
  local f = {}
  for i = 1, 14 do f[i] = 0 end
  for sq = 1, 90 do
    local p = board[sq]
    if p ~= 0 then
      local t = type_of(p)
      local is_red = color_of(p) == RED
      local row = math.floor((sq - 1) / 9)
      local col = (sq - 1) % 9
      local mapped = is_red and (row * 9 + col) or ((9 - row) * 9 + col)
      local sign = is_red and 1 or -1
      f[t] = f[t] + sign / 16
      f[7 + t] = f[7 + t] + sign * PST[t][mapped] / 100
    end
  end
  return f
end

--- 评估red
---@param board table 棋盘
---@return table|any 处理结果
-- 红方视角局面价值
local function evaluate_red(board)
  local f = M.features(board)
  local value = 0
  for t = 1, 7 do
    value = value + MATERIAL[t] * f[t] + PST_W[t] * f[7 + t]
  end
  return value
end

--- 评估局面分值
---@param board table 棋盘
---@param side string 行棋方
---@return number 局面分值
-- 指定方视角的整数分，量级与经典引擎一致（将死分 -100000 远大于任何局面分）
function M.evaluate(board, side)
  local v = evaluate_red(board)
  if side ~= RED then v = -v end
  return math.floor(v * 1000 + 0.5)
end

return M
