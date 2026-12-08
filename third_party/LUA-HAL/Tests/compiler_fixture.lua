local array, sum = {}, 0
for i=1,10000 do sum=sum+i; array[i]=i*3 end
local array_sum=0
for i=1,10000 do array_sum=array_sum+array[i] end
assert(sum==50005000 and array_sum==150015000)
local proxy=setmetatable({}, {__index=function() return 7 end})
local meta_sum=0
for i=1,500 do meta_sum=meta_sum+proxy.missing end
assert(meta_sum==3500)
assert(math.mininteger//-1==math.mininteger and math.mininteger%-1==0)
assert(-1//3==-1 and -1%3==2)
local closed=0
local co=coroutine.create(function()
  local close <close> = setmetatable({}, {__close=function() closed=closed+1 end})
  coroutine.yield(42)
  return 99
end)
local ok,value=coroutine.resume(co)
assert(ok and value==42)
ok,value=coroutine.resume(co)
assert(ok and value==99 and closed==1)
assert(not pcall(function() error('expected',0) end))
print('bytecode-ok',sum,array_sum,meta_sum,closed)
