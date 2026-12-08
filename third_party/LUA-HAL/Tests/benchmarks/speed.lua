local case, count = arg[1], assert(tonumber(arg[2]))
local workloads = {}

function workloads.numeric(n)
  local value = 0
  for i=1,n do value = (value + i * 3) % 1000003 end
  return value
end

function workloads.calls(n)
  local function step(a,b) return (a+b) % 1000003 end
  local value = 0
  for i=1,n do value = step(value,i) end
  return value
end

function workloads.tables(n)
  local t, sum = {}, 0
  for i=1,n do t[i] = i * 3 end
  for i=n,1,-1 do sum = sum + t[i] end
  return sum
end

function workloads.strings(n)
  local sum = 0
  for i=1,n do
    local s = string.sub("abcdef1234567890", 2, 12)
    sum = sum + string.byte(s, 4) + assert(string.find(s, "123", 1, true))
  end
  return sum
end

function workloads.patterns(n)
  local sum = 0
  for i=1,n do
    local key, value = string.match("key=12345 value=67890", "(%a+)=(%d+)")
    sum = sum + #key + #value
  end
  return sum
end

function workloads.metamethod(n)
  local t = setmetatable({value=7}, {__index=function(t) return t.value+1 end})
  local sum = 0
  for i=1,n do sum = sum + t.missing end
  return sum
end

function workloads.meta_recursive(n)
  local remaining
  local t = setmetatable({}, {__index=function(t)
    if remaining == 0 then return 1 end
    remaining = remaining - 1
    return t.missing
  end})
  local sum = 0
  for i=1,n do remaining=32; sum=sum+t.missing end
  return sum
end

function workloads.iterators(n)
  local function iter(_,previous)
    local next = previous + 1
    if next <= 10 then return next end
  end
  local sum = 0
  for i=1,n do
    for value in iter,nil,0 do sum=sum+value end
  end
  return sum
end

function workloads.sort(n)
  local sum = 0
  for i=1,n do
    local t = {}
    for k=1,128 do t[k]=(k*73)%131 end
    table.sort(t, function(a,b) return a<b end)
    assert(t[1]==1 and t[128]==130)
    sum = sum + t[64]
  end
  return sum
end

function workloads.errors(n)
  local function fail() error("expected",0) end
  local sum = 0
  for i=1,n do
    local ok, value = pcall(fail)
    assert(not ok and value == "expected")
    sum = sum + #value
  end
  return sum
end

function workloads.coroutines(n)
  local co = coroutine.create(function()
    for i=1,n do coroutine.yield(i) end
  end)
  local sum = 0
  for i=1,n do
    local ok, value=coroutine.resume(co)
    assert(ok and value==i)
    sum=sum+value
  end
  assert(coroutine.resume(co))
  return sum
end

function workloads.closing(n)
  local sum = 0
  local t = setmetatable({}, {__close=function() sum=sum+1 end})
  for i=1,n do local c <close> = t end
  return sum
end

function workloads.native_nested(n)
  local recurse
  recurse = function(depth)
    if depth==0 then return "x" end
    return (string.gsub("x", ".", function() return recurse(depth-1) end))
  end
  local sum = 0
  for i=1,n do sum=sum+#recurse(8) end
  return sum
end

local workload = assert(workloads[case], case)
workload(math.max(1,count//10))
collectgarbage("collect")
local before = os.clock()
local checksum = 0
for batch=1,tonumber(arg[3]) or 1 do
  checksum = checksum + workload(count)
end
local elapsed = os.clock() - before
print(string.format("%.9f\t%s", elapsed, tostring(checksum)))
