-- 石头剪刀布的纯规则：解析用户文案、判胜负、矛盾检测。
-- 不依赖 host_*，桌面 Lua 可直接单测。

local M = {}

M.ROCK, M.SCISSORS, M.PAPER = 'rock', 'scissors', 'paper'

-- 对局状态机：idle → await_user → await_ai → idle。
-- 只有处于对局中（await_user / await_ai）插件才生效，idle 时完全静默。
M.IDLE, M.AWAIT_USER, M.AWAIT_AI = 'idle', 'await_user', 'await_ai'
--- 判断当前是否处于对局中
---@param state table 状态对象
---@return boolean 判断结果
function M.in_game(state) return state == M.AWAIT_USER or state == M.AWAIT_AI end

local NAMES = {
  rock = '石头', scissors = '剪刀', paper = '布',
}
M.NAMES = NAMES

-- 中文别名 → 规范拳名（含常见口语）
local ALIAS = {
  ['石头'] = 'rock', ['锤子'] = 'rock', ['拳头'] = 'rock', ['rock'] = 'rock',
  ['剪刀'] = 'scissors', ['剪子'] = 'scissors', ['scissors'] = 'scissors',
  ['布'] = 'paper', ['包袱'] = 'paper', ['paper'] = 'paper',
}

--- 从文本中检测目标内容
---@param text string 文本
---@return string|nil 检测结果或 nil
-- 把一段文案里出现的所有拳按出现顺序抽出来（去重后返回规范名数组）
function M.detect(text)
  text = tostring(text or '')
  local found, seen = {}, {}
  -- 按UTF-8逐字符扫中文别名（ASCII 别名另按单词边界匹配）
  local i = 1
  local len = #text
  while i <= len do
    local matched = nil
    -- 优先匹配两字中文别名
    for alias, _ in pairs(ALIAS) do
      if #alias > 1 and alias:sub(1, 1):byte() >= 0x80 then
        if text:sub(i, i + #alias - 1) == alias then
          matched = alias
          break
        end
      end
    end
    if matched then
      local norm = ALIAS[matched]
      if not seen[norm] then seen[norm] = true; found[#found + 1] = norm end
      i = i + #matched
    else
      i = i + 1
    end
  end
  -- ASCII 别名（rock/scissors/paper），忽略大小写
  local lower = text:lower()
  for _, norm in ipairs({ 'rock', 'scissors', 'paper' }) do
    if lower:find(norm, 1, true) and not seen[norm] then
      seen[norm] = true; found[#found + 1] = norm
    end
  end
  return found
end

--- 判断inconsistent
---@param text string 文本
---@return boolean 判断结果
-- 矛盾文案：出现 2 种及以上不同的拳
function M.is_inconsistent(text)
  local found = M.detect(text)
  return #found >= 2, found
end

--- 判断两个标记是否一致
---@param a any 对象 A
---@param b any 对象 B
---@return boolean 是否一致
-- 判定：a 对 b 的结果，返回 'win' / 'lose' / 'draw'
function M.judge(a, b)
  if a == b then return 'draw' end
  if (a == M.ROCK and b == M.SCISSORS) or
     (a == M.SCISSORS and b == M.PAPER) or
     (a == M.PAPER and b == M.ROCK) then
    return 'win'
  end
  return 'lose'
end

--- 格式化结果文本
---@param result table 结果
---@param aiMove table AI 着法
---@param userMove table 用户着法
---@return string 结果文本
function M.result_text(result, aiMove, userMove)
  local prefix = '我出' .. (NAMES[aiMove] or '?') .. '，你出' .. (NAMES[userMove] or '?') .. '。'
  if result == 'win' then return prefix .. '这局我赢了。'
  elseif result == 'lose' then return prefix .. '这局你赢了。'
  else return prefix .. '平局。' end
end

-- 下面是 SVG 界面渲染。手势用简笔画：石头=握拳、剪刀=V 字、布=张掌。
-- 纯字符串拼接，不依赖 host_*，桌面 Lua 可直接单测。

--- 转义字符串中的特殊字符
---@param s string 字符串
---@return string 转义后的字符串
local function escape(s)
  return tostring(s or ''):gsub('&', '&amp;'):gsub('<', '&lt;'):gsub('>', '&gt;')
end

--- 处理画布手势
---@param cx number 中心横坐标
---@param cy number 中心纵坐标
---@param move table 着法
---@param scale number 缩放
---@return any 处理结果
-- 单个手势图形，返回 <g> 片段；cx/cy 为中心，scale 缩放。
local function gesture(cx, cy, move, scale)
  local s = scale or 1
  local L = {}
  --- 生成圆形 SVG 元素
  ---@param x number 横坐标
  ---@param y number 纵坐标
  ---@param r number 半径
  ---@param fill string 填充色
  ---@return string SVG 元素
  local function circle(x, y, r, fill)
    L[#L + 1] = '<circle cx="' .. (cx + x * s) .. '" cy="' .. (cy + y * s) .. '" r="' .. (r * s)
      .. '" fill="' .. fill .. '"/>'
  end
  if move == 'rock' then
    -- 握拳：大圆 + 四指小圆
    circle(0, 4, 26, '#F2C9A0')
    circle(-15, -14, 8, '#F7D9B5')
    circle(-5, -19, 8, '#F7D9B5')
    circle(6, -19, 8, '#F7D9B5')
    circle(16, -14, 8, '#F7D9B5')
  elseif move == 'scissors' then
    -- 剪刀：两根手指 V + 握起的拳
    L[#L + 1] = '<path d="M' .. (cx - 10 * s) .. ' ' .. (cy + 22 * s)
      .. ' L' .. (cx - 22 * s) .. ' ' .. (cy - 20 * s)
      .. ' L' .. (cx - 12 * s) .. ' ' .. (cy - 22 * s)
      .. ' L' .. (cx - 2 * s) .. ' ' .. (cy + 12 * s) .. ' Z" fill="#F7D9B5"/>'
    L[#L + 1] = '<path d="M' .. (cx + 2 * s) .. ' ' .. (cy + 12 * s)
      .. ' L' .. (cx + 12 * s) .. ' ' .. (cy - 22 * s)
      .. ' L' .. (cx + 22 * s) .. ' ' .. (cy - 20 * s)
      .. ' L' .. (cx + 10 * s) .. ' ' .. (cy + 22 * s) .. ' Z" fill="#F7D9B5"/>'
    circle(0, 22, 16, '#F2C9A0')
  else
    -- 布：张开的手掌 + 五指
    circle(0, 8, 24, '#F2C9A0')
    circle(-20, -12, 7, '#F7D9B5')
    circle(-9, -20, 7, '#F7D9B5')
    circle(2, -22, 7, '#F7D9B5')
    circle(13, -19, 7, '#F7D9B5')
    circle(21, -9, 7, '#F7D9B5')
  end
  return table.concat(L)
end

--- 生成文本标签 SVG 元素
---@param cx number 中心横坐标
---@param cy number 中心纵坐标
---@param move table 着法
---@param color string 棋子颜色
---@return string SVG 元素
local function label(cx, cy, move, color)
  return '<text x="' .. cx .. '" y="' .. cy .. '" font-size="15" font-family="sans-serif" font-weight="bold"'
    .. ' fill="' .. color .. '" text-anchor="middle">' .. escape(NAMES[move] or '?') .. '</text>'
end

--- 生成候选着法的 SVG
---@return string SVG 文本
-- 开局：三个手势让玩家选。
function M.svg_choices()
  local L = {
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 330 130" width="100%" style="background:#F3F9F4;border-radius:10px">',
    '<text x="165" y="26" font-size="15" font-family="sans-serif" font-weight="bold" fill="#4A7A5A" text-anchor="middle">猜拳开局 · 你出什么？</text>',
  }
  local moves = { 'rock', 'scissors', 'paper' }
  for i, move in ipairs(moves) do
    local cx = 55 + (i - 1) * 110
    L[#L + 1] = '<rect x="' .. (cx - 46) .. '" y="38" width="92" height="82" rx="10" fill="#fffdf7" stroke="#CDE3D4" stroke-width="2"/>'
    L[#L + 1] = gesture(cx, 76, move, 0.9)
    L[#L + 1] = label(cx, 112, move, '#5A7F66')
  end
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

--- 生成结果的 SVG
---@param result table 结果
---@param aiMove table AI 着法
---@param userMove table 用户着法
---@return string SVG 文本
-- 判负：左右两拳 + 中间 VS + 结果文案。
function M.svg_result(result, aiMove, userMove)
  local headline = result == 'win' and '这局我赢了' or (result == 'lose' and '这局你赢了' or '平局')
  local color = result == 'win' and '#C0562E' or (result == 'lose' and '#3E8E6B' or '#8A7A5A')
  local L = {
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 330 150" width="100%" style="background:#F3F9F4;border-radius:10px">',
    '<text x="165" y="26" font-size="15" font-family="sans-serif" font-weight="bold" fill="' .. color .. '" text-anchor="middle">' .. headline .. '</text>',
    '<rect x="14" y="40" width="126" height="94" rx="10" fill="#fffdf7" stroke="#CDE3D4" stroke-width="2"/>',
    '<rect x="190" y="40" width="126" height="94" rx="10" fill="#fffdf7" stroke="#CDE3D4" stroke-width="2"/>',
    '<text x="77" y="58" font-size="12" font-family="sans-serif" fill="#7A9A84" text-anchor="middle">我</text>',
    '<text x="253" y="58" font-size="12" font-family="sans-serif" fill="#7A9A84" text-anchor="middle">你</text>',
    '<text x="165" y="92" font-size="16" font-family="sans-serif" font-weight="bold" fill="#A9BFAF" text-anchor="middle">VS</text>',
  }
  L[#L + 1] = gesture(77, 98, aiMove, 0.85)
  L[#L + 1] = gesture(253, 98, userMove, 0.85)
  L[#L + 1] = label(77, 128, aiMove, color)
  L[#L + 1] = label(253, 128, userMove, color)
  L[#L + 1] = '</svg>'
  return table.concat(L)
end

return M
