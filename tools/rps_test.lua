-- 石头剪刀布纯规则单测（桌面 Lua 直接跑，不依赖 host_*）
local json_lib, rps_file = ...
dofile(json_lib)

-- Windows 绝对路径带反斜杠，package.path 统一成正斜杠再拼。
local rps_dir = rps_file:match('^(.*)[\\/][^\\/]+$') or '.'
rps_dir = rps_dir:gsub('\\', '/')
package.path = rps_dir .. '/?.lua;' .. package.path
local R = require('rps')

local checks = 0
local function eq(a, b, msg)
  checks = checks + 1
  assert(a == b, (msg or '') .. ' expected=' .. tostring(b) .. ' got=' .. tostring(a))
end

-- 解析单一拳
eq(R.detect('我出剪刀')[1], 'scissors', 'detect 剪刀')
eq(R.detect('石头！')[1], 'rock', 'detect 石头')
eq(R.detect('我出布')[1], 'paper', 'detect 布')
eq(R.detect('rock')[1], 'rock', 'detect rock')
eq(#R.detect('今天天气不错'), 0, '无拳')
eq(#R.detect(''), 0, '空串')

-- 矛盾文案
local inc = R.is_inconsistent('我本来想出剪刀，但是我现在想出布')
eq(inc, true, '矛盾检测')
eq(R.is_inconsistent('我出剪刀'), false, '单一拳非矛盾')
eq(R.is_inconsistent('石头石头'), false, '重复同拳非矛盾')

-- 判胜负
eq(R.judge('rock', 'scissors'), 'win', '石头胜剪刀')
eq(R.judge('scissors', 'paper'), 'win', '剪刀胜布')
eq(R.judge('paper', 'rock'), 'win', '布胜石头')
eq(R.judge('scissors', 'rock'), 'lose', '剪刀负石头')
eq(R.judge('rock', 'rock'), 'draw', '平局')

-- 结果文案
assert(R.result_text('win', 'rock', 'scissors'):find('赢了'), '结果文案 win')
assert(R.result_text('lose', 'paper', 'rock'):find('你赢了'), '结果文案 lose')

print('RPS_TEST_OK', checks, 'checks')
