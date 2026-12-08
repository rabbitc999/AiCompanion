-- Compare integer/array operations with the hook-forced full interpreter.
local debug = require('debug')
local function equal(a,b)
  assert(type(a)==type(b))
  if type(a)~='table' then assert(a==b); return end
  for k,v in pairs(a) do equal(v,b[k]) end
  for k in pairs(b) do assert(a[k]~=nil) end
end
local function compare(work)
  debug.sethook(function() end, '', 1)
  local slow = table.pack(work())
  debug.sethook()
  local fast = table.pack(work())
  equal(slow,fast)
end

compare(function()
  local t = {}
  local function arithmetic(x,y)
    local a,b,c,d,e,f
    for repeat_index=1,4 do
      a=x+y; b=x-y; c=x*y; d=x&y; e=x|y; f=x~y
    end
    return a,b,c,d,e,f
  end
  local function division(x,y)
    local a,b
    for repeat_index=1,4 do a=x//y; b=x%y end
    return a,b
  end
  local function constants(x)
    local a,b,c,d,e,f
    for repeat_index=1,4 do
      a=x+3; b=x-3; c=x*3; d=x//3; e=x%3; f=x&0xffff
    end
    return a,b,c,d,e,f
  end
  local values={math.mininteger, math.mininteger+1, -4294967297, -2147483648,
                -9,-1,0,1,9,2147483647,4294967295,4294967296,math.maxinteger}
  for _,x in ipairs(values) do
    for _,y in ipairs(values) do
      local a,b,c,d,e,f=arithmetic(x,y)
      t[#t+1]=a; t[#t+1]=b; t[#t+1]=c
      t[#t+1]=d; t[#t+1]=e; t[#t+1]=f
      if y~=0 then
        local q,r=division(x,y); t[#t+1]=q; t[#t+1]=r
      end
    end
    local a,b,c,d,e,f=constants(x)
    t[#t+1]=a; t[#t+1]=b; t[#t+1]=c
    t[#t+1]=d; t[#t+1]=e; t[#t+1]=f
  end
  return t
end)

compare(function()
  local sum=0
  for i=math.maxinteger-4,math.maxinteger do sum=sum+i end
  for i=math.mininteger+4,math.mininteger,-1 do sum=sum+i end
  for i=11,-15,-3 do sum=sum+i end
  return sum
end)

-- Constant-divisor reciprocal paths are checked against the hooked VM's
-- native division, including the full unsigned 32-bit operand range.
do
  local values={0,1,2,3,7,2147483647,2147483648,4294967294,4294967295,
                4294967296,math.maxinteger,-1,math.mininteger}
  math.randomseed(719,181)
  for i=1,80 do values[#values+1]=math.random(0,4294967295) end
  for _,divisor in ipairs{1,2,3,7,10,65535,65536,1000003,2147483647,2147483648,4294967295} do
    local divide=assert(load('return function(x) local q,r; for i=1,4 do q=x//'..
      divisor..'; r=x%'..divisor..' end; return q,r end'))()
    compare(function()
      local out={}
      for _,x in ipairs(values) do
        local q,r=divide(x); out[#out+1]=q; out[#out+1]=r
      end
      return out
    end)
  end
end

compare(function()
  local t={}
  for i=1,240 do t[i]=i*3 end
  for i=1,240,3 do t[i]=nil end
  local sum=0
  for i=1,240 do sum=sum+(t[i] or 0) end
  t[0]=77; t[-1]=88; t[1.0]=99; t[1.25]=111
  return sum,t[0],t[-1],t[1],t[1.25]
end)

compare(function()
  local writes, reads=0,0
  local t=setmetatable({}, {
    __newindex=function(t,k,v) writes=writes+1; rawset(t,k,v) end,
    __index=function() reads=reads+1; return 17 end,
  })
  for i=1,120 do t[i]=i end
  for i=1,120 do t[i]=nil end
  local sum=0
  for i=1,120 do sum=sum+t[i] end
  return writes,reads,sum
end)

compare(function()
  local mt={__index=function(self,key,missing,...)
    assert(missing==nil and select('#',...)==0)
    return 23
  end}
  local t=setmetatable({},mt)
  local sum=0
  for i=1,100 do sum=sum+t.missing end
  setmetatable(t,{__index=function() return 29 end})
  for i=1,100 do sum=sum+t.missing end
  return sum
end)

-- Division-by-zero must leave the full interpreter to create a normal error.
for _,work in ipairs{
  function() local v=31; for i=1,8 do v=v//(3-i) end end,
  function() local v=31; for i=1,8 do v=v%(3-i) end end,
} do
  local ok,message=pcall(work)
  assert(not ok and (message:find('zero') or message:find('n%%0')))
end

-- Collectable writes must take the GC barrier path, including old-to-young.
do
  local previous=collectgarbage('generational')
  local t={}
  collectgarbage('collect')
  for i=1,300 do t[i]={value=i} end
  collectgarbage('collect')
  for i=1,300 do assert(t[i].value==i) end
  collectgarbage(previous)
end

-- A hook installed mid-loop must become visible on the next loop boundary.
do
  local events=0
  local sum=0
  for i=1,1000 do
    if i==40 then debug.sethook(function() events=events+1 end, '', 5) end
    sum=sum+i
  end
  debug.sethook()
  assert(events>0 and sum==500500)
end

print('Integer boundaries, array/metatable fallbacks, GC barriers and hooks: OK')
