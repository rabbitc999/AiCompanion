-- 公共工具库单测：直接 dofile App 注入的同一份 plugin_util.lua，用断言验证行为。
-- 由 tools/lua_util_test.py 调用 android-lua 的 lua54 执行，不需要模拟器。
local util_path = ...
assert(type(util_path) == 'string', 'usage: lua lua_util_test.lua <plugin_util.lua>')
dofile(util_path)

local checks = 0
local function eq(actual, expected, label)
  checks = checks + 1
  assert(actual == expected,
    string.format('%s: expected %s, got %s', label, tostring(expected), tostring(actual)))
end

-- text / trim -------------------------------------------------------------
eq(util.text(nil), '', 'text nil')
eq(util.text(12), '12', 'text number')
eq(util.trim('  hi \n'), 'hi', 'trim ascii')
eq(util.trim(nil), '', 'trim nil')
eq(util.trim('   '), '', 'trim blank')

-- urlencode：unreserved 原样，其余按 UTF-8 字节编码 -------------------------
eq(util.urlencode('aZ0-_.~'), 'aZ0-_.~', 'urlencode unreserved')
eq(util.urlencode('a b+c'), 'a%20b%2Bc', 'urlencode reserved')
eq(util.urlencode('北京'), '%E5%8C%97%E4%BA%AC', 'urlencode utf8')
eq(util.urlencode(nil), '', 'urlencode nil')

-- split -------------------------------------------------------------------
local function eq_list(a, b, label)
  eq(#a, #b, label .. ' length')
  for i = 1, #b do eq(a[i], b[i], label .. ' [' .. i .. ']') end
end
eq_list(util.split('a,b,c', ','), { 'a', 'b', 'c' }, 'split comma')
eq_list(util.split('a,,b', ','), { 'a', '', 'b' }, 'split keeps empty')
eq_list(util.split('a.b.c', '.', true), { 'a', 'b', 'c' }, 'split plain dot')
eq_list(util.split('', ','), {}, 'split empty')
eq_list(util.split('abc', nil), { 'abc' }, 'split no sep')
-- 中文分隔符按字节匹配，需用 Lua 模式或 plain；plain=true 时按字面量
eq_list(util.split('上海，北京', '，', true), { '上海', '北京' }, 'split chinese sep')

-- starts_with / ends_with --------------------------------------------------
eq(util.starts_with('hello world', 'hello'), true, 'starts_with yes')
eq(util.starts_with('hello', 'world'), false, 'starts_with no')
eq(util.ends_with('hello.lua', '.lua'), true, 'ends_with yes')
eq(util.ends_with('hello', '.lua'), false, 'ends_with no')
eq(util.starts_with('abc', ''), true, 'starts_with empty')
eq(util.ends_with('abc', ''), true, 'ends_with empty')

-- pad ---------------------------------------------------------------------
eq(util.pad('7', 3, '0', 'left'), '007', 'pad left')
eq(util.pad('7', 3, '0'), '700', 'pad right default')
eq(util.pad('abcd', 2, '0'), 'abcd', 'pad shorter noop')
eq(util.pad('7', 3), '7  ', 'pad space')

-- num / round / clamp -----------------------------------------------------
eq(util.num('12.5'), 12.5, 'num string')
eq(util.num('x'), 0, 'num fallback default')
eq(util.num('x', 9), 9, 'num fallback custom')
eq(util.round(1.5), 2, 'round up')
eq(util.round(2.4), 2, 'round down')
eq(util.round(-1.5), -2, 'round negative')
eq(util.round(1.234, 2), 1.23, 'round digits')
eq(util.round(150, -2), 200, 'round negative digits')
eq(util.round('x'), nil, 'round non number')
eq(util.clamp(5, 1, 3), 3, 'clamp high')
eq(util.clamp(-1, 1, 3), 1, 'clamp low')
eq(util.clamp(2, 1, 3), 2, 'clamp in range')
eq(util.clamp('x', 1, 3), 1, 'clamp non number')

-- 表 ----------------------------------------------------------------------
eq(util.contains({ 'a', 'b' }, 'b'), true, 'contains yes')
eq(util.contains({ 'a', 'b' }, 'c'), false, 'contains no')
eq(util.contains(nil, 'c'), false, 'contains nil list')

local doubled = util.map({ 1, 2, 3 }, function(v) return v * 2 end)
eq_list(doubled, { 2, 4, 6 }, 'map')

local evens = util.filter({ 1, 2, 3, 4 }, function(v) return v % 2 == 0 end)
eq_list(evens, { 2, 4 }, 'filter')

local keys = util.keys({ b = 2, a = 1 })
eq_list(keys, { 'a', 'b' }, 'keys sorted')

local original = { a = 1, nested = { b = 2 } }
local copied = util.deepcopy(original)
copied.nested.b = 99
eq(original.nested.b, 2, 'deepcopy independent')

local cyclic = { name = 'x' }
cyclic.self = cyclic
local cyclicCopy = util.deepcopy(cyclic)
eq(cyclicCopy.self == cyclicCopy, true, 'deepcopy cyclic safe')

eq(util.default(nil, 'd'), 'd', 'default nil')
eq(util.default('', 'd'), 'd', 'default empty')
eq(util.default('v', 'd'), 'v', 'default value kept')
eq(util.default(0, 'd'), 0, 'default zero kept')
eq(util.default(false, 'd'), false, 'default false kept')

-- 沙箱隔离：util 不引入 host_* 依赖，加载后不产生额外全局副作用 ----------
eq(type(util), 'table', 'util is global table')
eq(type(host_read_asset), 'nil', 'util does not define host functions')

print(string.format('UTIL_TEST_OK %d checks', checks))
