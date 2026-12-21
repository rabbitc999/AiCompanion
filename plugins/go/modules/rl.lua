-- 围棋强化学习引擎：读 data/rl-weights.json 的 8 维线性权重，对候选点打分选点。
-- 移植自 Chess/go/src/{ai,engine}.ts。纯计算 + host_read_asset 读权重，不碰会话。
-- 权重是「提子数 / 己方气 / 邻友 / 打吃 / 中心 / 被打吃 / 周边空点 / 局面领先」的线性表，
-- 不是神经网络，Lua 直接点乘即可复现，无需 ML 运行时。

local rules = require('modules.rules')

local M = {}

-- 内置兜底权重（Chess/go/src/ai.ts 的 DEFAULT_WEIGHTS）：JSON 读不到时仍能对弈
local FALLBACK_WEIGHTS = { 10.0, 3.0, 1.5, 4.0, 0.8, -3.0, 0.5, 2.0 }

--- 加载 AI 评估权重
---@return table 权重表
local function load_weights()
  local raw = type(host_read_asset) == 'function' and host_read_asset('data/rl-weights.json') or nil
  if not raw or raw == '' then return FALLBACK_WEIGHTS end
  local ok, parsed = pcall(json.decode, raw)
  if not ok or type(parsed) ~= 'table' or type(parsed.weights) ~= 'table' then return FALLBACK_WEIGHTS end
  local w = {}
  for i = 1, 8 do
    local v = tonumber(parsed.weights[i])
    if v == nil then return FALLBACK_WEIGHTS end
    w[i] = v
  end
  return w
end

local WEIGHTS = load_weights()

--- 返回权重表
---@return table 权重表
-- 供测试 / 调试：当前生效的权重
function M.weights() return WEIGHTS end

-- 三档难度：topK（在前 K 名里随机挑）、noise（打分噪声）、depth（是否预测对手应手）
local CONFIG = {
  easy   = { topK = 10, noise = 4.0,  depth = 0 },
  medium = { topK = 4,  noise = 1.5,  depth = 0 },
  hard   = { topK = 1,  noise = 0.35, depth = 1 },
}
M.LEVELS = CONFIG

-- mulberry32：和 TS / Rust 同款可复现伪随机（同种子同落点）
local MASK = 0xFFFFFFFF
--- 32 位整数乘法取模
---@param a any 对象 A
---@param b any 对象 B
---@return any 处理结果
local function imul(a, b) return (a * b) & MASK end
--- 构造 mulberry32 伪随机数生成器
---@param seed number 种子
---@return function 随机数生成器
local function mulberry32(seed)
  local a = seed & MASK
  return function()
    a = (a + 0x6D2B79F5) & MASK
    local t = imul(a ~ (a >> 15), 1 | a)
    t = ((t + imul(t ~ (t >> 7), 61 | t)) & MASK) ~ t
    return ((t ~ (t >> 14)) & MASK) / 4294967296
  end
end

--- 计算两个点的点积
---@param a any 对象 A
---@param b any 对象 B
---@return table|any 处理结果
local function dot(a, b)
  local s = 0
  for i = 1, math.min(#a, #b) do s = s + a[i] * b[i] end
  return s
end

--- 评估局面分值
---@param board table 棋盘
---@param side string 行棋方
---@param pos table 位置
---@param cfg table 配置表
---@param rng function 随机数生成器
---@return any 处理结果
-- 评估某手：8 维特征点乘权重 + 噪声；hard 档再减去对手最佳应手分（一层预测）
local function evaluate(board, side, pos, cfg, rng)
  local res = rules.play_move(board, pos, side)
  if not res then return -1e9 end
  local f = rules.features(board, side, pos, res)
  local score = dot(f, WEIGHTS) + (rng() - 0.5) * 2 * cfg.noise
  if cfg.depth > 0 then
    local opp = rules.opposite(side)
    local best = -1e9
    for _, q in ipairs(rules.candidates(res.board)) do
      local reply = rules.play_move(res.board, q, opp)
      if reply then
        local rf = rules.features(res.board, opp, q, reply)
        local v = dot(rf, WEIGHTS)
        if v > best then best = v end
      end
    end
    if best > -1e8 then score = score - best * 0.35 end
  end
  return score
end

--- 按难度选择着法
---@param board table 棋盘
---@param side string 行棋方
---@param difficulty number|string 难度
---@param seed number 种子
---@return table 选中着法
-- 选点：返回格号（1..361），无合法点返回 rules.PASS(0) 表示虚着。
function M.choose(board, side, difficulty, seed)
  local cfg = CONFIG[difficulty] or CONFIG.medium
  local rng = mulberry32(tonumber(seed) or 1)
  local scored = {}
  for _, pos in ipairs(rules.candidates(board)) do
    local s = evaluate(board, side, pos, cfg, rng)
    if s > -1e8 then scored[#scored + 1] = { pos = pos, score = s } end
  end
  if #scored == 0 then return rules.PASS end
  table.sort(scored, function(a, b) return a.score > b.score end)
  local pick = math.floor(rng() * math.min(cfg.topK, #scored)) + 1
  return scored[pick].pos
end

--- 提取局面特征
---@param board table 棋盘
---@param side string 行棋方
---@param pos table 位置
---@return table 特征表
-- 供测试：某手的特征向量与评估分（fixed rng=0.5 去掉噪声）
function M.features(board, side, pos)
  local res = rules.play_move(board, pos, side)
  if not res then return nil end
  return rules.features(board, side, pos, res)
end

return M
