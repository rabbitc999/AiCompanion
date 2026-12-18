-- 插件沙箱公共工具库：util.text/trim/urlencode/split/... 供所有插件直接用。
--
-- 为什么放在这里：内置插件各自复制过 text/trim/urlencode/round/split，
-- 行为略有差异（有的中文按字节编码、有的漏掉空串）。统一成一份注入脚本，
-- 桌面测试与 App 注入读同一个文件，插件写新功能不必再造轮子。
--
-- 只用沙箱开放的子集（base/string/table/math），不碰 io/os/package，
-- 也不依赖宿主 host_* 函数，这样桌面 Lua 解释器能独立跑单测。
local util = {}

-- 字符串 ------------------------------------------------------------------

--- nil 当空串，其余 tostring；拼接用户输入时避免 nil 报错。
function util.text(v)
  if v == nil then return '' end
  return tostring(v)
end

--- 去掉首尾空白（含中文全角空格由调用方自行处理）。
function util.trim(v)
  return (util.text(v):gsub('^%s+', ''):gsub('%s+$', ''))
end

--- URL 编码：RFC 3986 unreserved 字符（字母数字 -_.~）原样，其余按 UTF-8 字节 %XX。
function util.urlencode(v)
  return (util.text(v):gsub('[^%w%-_%.~]', function(c)
    return string.format('%%%02X', string.byte(c))
  end))
end

--- 按分隔符切成数组；pattern 是 Lua 模式，plain=true 时按字面量匹配。
--- 空串返回空数组；末尾分隔符会产出一个空串（保持 split 的通用语义）。
function util.split(s, sep, plain)
  s = util.text(s)
  if s == '' then return {} end
  if sep == nil or sep == '' then return { s } end
  local out, from = {}, 1
  while true do
    local a, b = string.find(s, sep, from, plain and true or nil)
    if not a then
      out[#out + 1] = string.sub(s, from)
      break
    end
    out[#out + 1] = string.sub(s, from, a - 1)
    from = b + 1
  end
  return out
end

function util.starts_with(s, prefix)
  s, prefix = util.text(s), util.text(prefix)
  return string.sub(s, 1, #prefix) == prefix
end

function util.ends_with(s, suffix)
  s, suffix = util.text(s), util.text(suffix)
  if suffix == '' then return true end
  return string.sub(s, -#suffix) == suffix
end

--- 把 v 补到 len 个字符；side='left' 或 'right'（默认右），pad 默认空格。
function util.pad(v, len, pad, side)
  local s = util.text(v)
  pad = (pad and pad ~= '') and pad or ' '
  local need = len - #s
  if need <= 0 then return s end
  local filler = string.rep(pad, math.ceil(need / #pad)):sub(1, need)
  return side == 'left' and (filler .. s) or (s .. filler)
end

-- 数字 --------------------------------------------------------------------

--- tonumber 失败时返回 fallback（默认 0）。
function util.num(v, fallback)
  local n = tonumber(v)
  return n == nil and (fallback or 0) or n
end

--- 四舍五入到 digits 位小数；digits 可为负（取整到十/百位）。
--- 负数用 ceil(n-0.5) 避免 floor(n+0.5) 把 -1.5 算成 -1。
function util.round(v, digits)
  local n = tonumber(v)
  if n == nil then return nil end
  digits = digits or 0
  -- 负 digits 用除法缩放，避开 10^-2 乘法带来的 1.4999 精度坑。
  local scaled = digits < 0 and (n / 10 ^ (-digits)) or (n * 10 ^ digits)
  local rounded = scaled >= 0 and math.floor(scaled + 0.5) or math.ceil(scaled - 0.5)
  return digits < 0 and (rounded * 10 ^ (-digits)) or (rounded / 10 ^ digits)
end

--- 夹到 [lo, hi]；v 不是数字时返回 lo。
function util.clamp(v, lo, hi)
  local n = tonumber(v)
  if n == nil then return lo end
  if n < lo then return lo end
  if n > hi then return hi end
  return n
end

-- 表 ----------------------------------------------------------------------

--- 数组里是否含 value（== 比较，不做深比较）。
function util.contains(list, value)
  for _, v in ipairs(list or {}) do
    if v == value then return true end
  end
  return false
end

--- 对数组每个元素调用 fn(v, i)，收集返回值成新数组。
function util.map(list, fn)
  local out = {}
  for i, v in ipairs(list or {}) do out[i] = fn(v, i) end
  return out
end

--- 保留 fn(v, i) 为真的元素。
function util.filter(list, fn)
  local out = {}
  for i, v in ipairs(list or {}) do
    if fn(v, i) then out[#out + 1] = v end
  end
  return out
end

--- 深拷贝；seen 防循环引用，copies 保持共享结构不无限递归。
function util.deepcopy(t, seen)
  if type(t) ~= 'table' then return t end
  seen = seen or {}
  if seen[t] then return seen[t] end
  local out = {}
  seen[t] = out
  for k, v in pairs(t) do out[util.deepcopy(k, seen)] = util.deepcopy(v, seen) end
  return out
end

--- 按 key 排序返回 key 数组；sort=false 时不排序（pairs 顺序）。
function util.keys(t, sort)
  local out = {}
  for k in pairs(t or {}) do out[#out + 1] = k end
  if sort ~= false then table.sort(out, function(a, b) return tostring(a) < tostring(b) end) end
  return out
end

--- 空串 / nil 用 fallback 代替；数字 0、false 原样保留。
function util.default(v, fallback)
  if v == nil or v == '' then return fallback end
  return v
end

_G.util = util
