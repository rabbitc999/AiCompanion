-- 成语接龙的纯规则：词库加载、四字与汉字校验、首尾字相接判定。
-- 不依赖 host_*（词库通过参数注入），桌面 Lua 可直接单测。

local M = {}

-- 状态机：idle → await_user（已开局等用户出）→ await_ai（用户出了等 AI 接）→ await_user … → idle
M.IDLE, M.AWAIT_USER, M.AWAIT_AI = 'idle', 'await_user', 'await_ai'
function M.in_game(s) return s == M.AWAIT_USER or s == M.AWAIT_AI end

local cache
function M.set_deck(list) cache = list end

function M.deck()
  return cache or {}
end

-- 取一个 UTF-8 字符串里的「字符」列表（按 UTF-8 前导字节数切分，兼容 3 字节常用汉字）。
local function chars(s)
  local out, i = {}, 1
  while i <= #s do
    local b = s:byte(i)
    local n = 1
    if b >= 0xF0 then n = 4 elseif b >= 0xE0 then n = 3 elseif b >= 0xC0 then n = 2 end
    out[#out + 1] = s:sub(i, i + n - 1)
    i = i + n
  end
  return out
end
M.chars = chars

-- 是否为一个「四字成语」字形：恰好 4 个 UTF-8 字符，且都是 CJK 汉字（3 字节）。
function M.is_four_hanzi(s)
  s = tostring(s or '')
  local cs = chars(s)
  if #cs ~= 4 then return false end
  for _, c in ipairs(cs) do
    if #c ~= 3 then return false end
    local b = c:byte(1)
    if b < 0xE4 or b > 0xE9 then return false end -- 常用汉字区 U+4E00~U+9FA5
  end
  return true
end

function M.first_char(s)
  local cs = chars(tostring(s or ''))
  return cs[1] or ''
end

function M.last_char(s)
  local cs = chars(tostring(s or ''))
  return cs[#cs] or ''
end

-- 词库里是否存在（用于判定用户成语是否收录；未收录也能玩，只作提示）。
function M.in_deck(word)
  for _, w in ipairs(M.deck()) do
    if w == word then return true end
  end
  return false
end

-- 给一个尾字，从词库里挑 N 个可接的成语（作 AI 接不上时的提示；不一定用）。
function M.suggest(lastChar, n, used)
  used = used or {}
  local out = {}
  for _, w in ipairs(M.deck()) do
    if M.first_char(w) == lastChar and not used[w] then
      out[#out + 1] = w
      if #out >= (n or 3) then break end
    end
  end
  return out
end

-- 从一段用户文案里抽出四字成语（连续四个 CJK 汉字）。
-- 双通道：先找词库里真实存在的成语（如「我出一心一意」应取「一心一意」而非「我出一心」），
-- 找不到再退回任意连续四字汉字（让词库外的新成语也能玩）。
function M.extract(text)
  local s = tostring(text or '')
  local cs = chars(s)
  local fallback = ''
  for i = 1, #cs - 3 do
    local word = cs[i] .. cs[i + 1] .. cs[i + 2] .. cs[i + 3]
    if M.is_four_hanzi(word) then
      if M.in_deck(word) then return word end
      if fallback == '' then fallback = word end
    end
  end
  return fallback
end

-- 接龙判定：prev 的尾字必须等于 next 的首字；两者都得是四字汉字。
-- 返回 ok, reason（'bad_shape' / 'not_linked' / 'ok'）。
function M.link_ok(prev, nextWord)
  if not M.is_four_hanzi(prev) or not M.is_four_hanzi(nextWord) then return false, 'bad_shape' end
  if M.last_char(prev) ~= M.first_char(nextWord) then return false, 'not_linked' end
  return true, 'ok'
end

return M
