package com.rabbitc.aicompanion.core.plugin

/**
 * 注入每个插件 LuaState 的轻量 JSON 模块源码。
 *
 * 为什么需要它：JNI 桥接的 Java→Lua 只支持标量 / 数组，Kotlin 的 JsonElement
 * 传进 Lua 会变成不透明 userdata，插件无法索引。所以宿主与插件之间统一传
 * **JSON 字符串**，插件用本模块在 Lua 侧自己 decode/encode。
 *
 * 只实现数据形态（对象/数组/字符串/数字/bool/null），不实现元表或稀疏数组，
 * 这样行为可预测、也便于在 JVM 上做等价性验证。
 */
object LuaJsonLib {
    const val SOURCE: String = """
-- 插件沙箱专用 JSON 模块：json.decode(str) / json.encode(value)
local json = {}

local type, tostring, tonumber, error, pairs, ipairs = type, tostring, tonumber, error, pairs, ipairs
local setmetatable, getmetatable, rawget = setmetatable, getmetatable, rawget
local sformat, sbyte, ssub, sfind, sgsub, srep = string.format, string.byte, string.sub, string.find, string.gsub, string.rep
local concat, insert = table.concat, table.insert
local char, codepoint = utf8.char, utf8.codepoint

local NULL = setmetatable({}, { __tostring = function() return 'null' end })
json.null = NULL

local function skip_ws(s, i)
  local n = #s
  while i <= n do
    local c = ssub(s, i, i)
    if c == ' ' or c == '\t' or c == '\n' or c == '\r' then i = i + 1 else break end
  end
  return i
end

local ESCAPES = { ['"'] = '"', ['\\'] = '\\', ['/'] = '/', b = '\b', f = '\f', n = '\n', r = '\r', t = '\t' }

local function parse_string(s, i)
  local n = #s
  local out = {}
  i = i + 1 -- 跳过开头的引号
  while i <= n do
    local c = ssub(s, i, i)
    if c == '"' then return concat(out), i + 1 end
    if c == '\\' then
      local e = ssub(s, i + 1, i + 1)
      if ESCAPES[e] then
        out[#out + 1] = ESCAPES[e]
        i = i + 2
      elseif e == 'u' then
        local hex = ssub(s, i + 2, i + 5)
        if not hex:match('^%x%x%x%x$') then error('bad unicode escape') end
        local cp = tonumber(hex, 16)
        if cp < 0x80 then
          out[#out + 1] = char(cp)
        elseif cp < 0x800 then
          out[#out + 1] = char(0xC0 + math.floor(cp / 64), 0x80 + cp % 64)
        elseif cp < 0x10000 then
          out[#out + 1] = char(0xE0 + math.floor(cp / 4096), 0x80 + math.floor(cp / 64) % 64, 0x80 + cp % 64)
        else
          out[#out + 1] = char(0xF0 + math.floor(cp / 262144), 0x80 + math.floor(cp / 4096) % 64,
                               0x80 + math.floor(cp / 64) % 64, 0x80 + cp % 64)
        end
        i = i + 6
      else
        error('bad escape: ' .. e)
      end
    else
      out[#out + 1] = c
      i = i + 1
    end
  end
  error('unterminated string')
end

local parse_value

local function parse_array(s, i)
  local out = {}
  i = skip_ws(s, i + 1)
  if ssub(s, i, i) == ']' then return out, i + 1 end
  while true do
    local value
    value, i = parse_value(s, i)
    out[#out + 1] = value
    i = skip_ws(s, i)
    local c = ssub(s, i, i)
    if c == ']' then return out, i + 1 end
    if c ~= ',' then error('expected , or ]') end
    i = skip_ws(s, i + 1)
  end
end

local function parse_object(s, i)
  local out = {}
  i = skip_ws(s, i + 1)
  if ssub(s, i, i) == '}' then return out, i + 1 end
  while true do
    i = skip_ws(s, i)
    if ssub(s, i, i) ~= '"' then error('expected object key') end
    local key
    key, i = parse_string(s, i)
    i = skip_ws(s, i)
    if ssub(s, i, i) ~= ':' then error('expected :') end
    i = skip_ws(s, i + 1)
    local value
    value, i = parse_value(s, i)
    out[key] = value
    i = skip_ws(s, i)
    local c = ssub(s, i, i)
    if c == '}' then return out, i + 1 end
    if c ~= ',' then error('expected , or }') end
    i = skip_ws(s, i + 1)
  end
end

parse_value = function(s, i)
  i = skip_ws(s, i)
  local c = ssub(s, i, i)
  if c == '"' then return parse_string(s, i) end
  if c == '{' then return parse_object(s, i) end
  if c == '[' then return parse_array(s, i) end
  if ssub(s, i, i + 3) == 'true' then return true, i + 4 end
  if ssub(s, i, i + 4) == 'false' then return false, i + 5 end
  if ssub(s, i, i + 3) == 'null' then return NULL, i + 4 end
  local rest = ssub(s, i)
  local num = rest:match('^%-?%d+%.?%d*[eE]?[%+%-]?%d*')
  if num and num ~= '' and num ~= '-' then return tonumber(num), i + #num end
  error('unexpected token at ' .. i)
end

function json.decode(s)
  if type(s) ~= 'string' then error('json.decode expects a string') end
  local value, i = parse_value(s, 1)
  if skip_ws(s, i) <= #s then error('trailing characters') end
  return value
end

local function is_array(t)
  local mt = getmetatable(t)
  if mt and rawget(mt, '__js_object') then return false end
  local count = 0
  for k in pairs(t) do
    if type(k) ~= 'number' or k < 1 or k % 1 ~= 0 then return false end
    count = count + 1
  end
  -- 空表按数组处理；需要空对象时用 json.object() 标记
  return count == 0 or #t == count
end

local function quote(s)
  local out = { '"' }
  for i = 1, #s do
    local b = sbyte(s, i)
    local c = ssub(s, i, i)
    if c == '"' then out[#out + 1] = '\\"'
    elseif c == '\\' then out[#out + 1] = '\\\\'
    elseif b == 8 then out[#out + 1] = '\\b'
    elseif b == 12 then out[#out + 1] = '\\f'
    elseif b == 10 then out[#out + 1] = '\\n'
    elseif b == 13 then out[#out + 1] = '\\r'
    elseif b == 9 then out[#out + 1] = '\\t'
    elseif b < 32 then out[#out + 1] = sformat('\\u%04x', b)
    else out[#out + 1] = c end
  end
  out[#out + 1] = '"'
  return concat(out)
end

local encode_value

local function encode_table(t, depth)
  if depth > 32 then error('json.encode: too deep') end
  if is_array(t) then
    local parts = {}
    for i = 1, #t do parts[i] = encode_value(t[i], depth + 1) end
    return '[' .. concat(parts, ',') .. ']'
  end
  local parts = {}
  for k, v in pairs(t) do
    if type(k) ~= 'string' then error('json.encode: object key must be string') end
    parts[#parts + 1] = quote(k) .. ':' .. encode_value(v, depth + 1)
  end
  return '{' .. concat(parts, ',') .. '}'
end

encode_value = function(v, depth)
  local t = type(v)
  if v == nil or v == NULL then return 'null' end
  if t == 'boolean' then return v and 'true' or 'false' end
  if t == 'number' then
    if v ~= v or v == math.huge or v == -math.huge then return 'null' end
    return tostring(v)
  end
  if t == 'string' then return quote(v) end
  if t == 'table' then return encode_table(v, depth) end
  error('json.encode: unsupported type ' .. t)
end

function json.encode(v)
  return encode_value(v, 0)
end

function json.object()
  return setmetatable({}, { __js_object = true })
end

_G.json = json
"""
}
