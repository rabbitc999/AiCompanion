local case, depth = arg[1], assert(tonumber(arg[2]))
local workloads = {}

function workloads.lua_calls(n)
  local function f(k) if k==0 then return 0 end; return f(k-1)+1 end
  assert(f(n)==n)
end

function workloads.tail_calls(n)
  local function f(k) if k==0 then return 42 end; return f(k-1) end
  assert(f(n)==42)
end

function workloads.iterators(n)
  local function f(k)
    if k==0 then return 42 end
    for value in function(_,previous) if previous==nil then return f(k-1) end end do
      return value
    end
  end
  assert(f(n)==42)
end

local function recursive_meta(n, event)
  local remaining = n
  local t, descend
  local mt = {}
  local function step()
    if remaining==0 then return event=="__concat" and "x" or 42 end
    remaining=remaining-1
    return descend()
  end
  mt[event] = step
  t = setmetatable({},mt)
  if event=="__index" then descend=function() return t.value end
  elseif event=="__add" then descend=function() return t+1 end
  elseif event=="__len" then descend=function() return #t end
  elseif event=="__concat" then descend=function() return t.."" end
  end
  assert(descend()==(event=="__concat" and "x" or 42) and remaining==0)
end

function workloads.index(n) recursive_meta(n,"__index") end
function workloads.add(n) recursive_meta(n,"__add") end
function workloads.len(n) recursive_meta(n,"__len") end
function workloads.concat(n) recursive_meta(n,"__concat") end

function workloads.closing(n)
  local remaining, closed = n, 0
  local f
  local t = setmetatable({}, {__close=function()
    closed=closed+1
    if remaining>0 then remaining=remaining-1; f() end
  end})
  f=function() local c <close> = t end
  f()
  assert(closed==n+1)
end

function workloads.native_callbacks(n)
  local f
  f=function(k)
    if k==0 then return "x" end
    return (string.gsub("x", ".", function() return f(k-1) end))
  end
  assert(f(n)=="x")
end

function workloads.coroutine_chain(n)
  local function f(k)
    if k==0 then return 42 end
    return coroutine.wrap(function() return f(k-1) end)()
  end
  assert(f(n)==42)
end

function workloads.patterns(n)
  assert(#assert(string.match(string.rep("a",n), string.rep(".?",n)))==n)
end

function workloads.index_chain(n)
  local t={value=42}
  for i=1,n do t=setmetatable({}, {__index=t}) end
  assert(t.value==42)
end

local ok, message=pcall(assert(workloads[case],case), depth)
if ok then print("PASS")
else
  print("FAIL\t"..tostring(message):gsub("[\r\n]", " "))
  os.exit(1)
end
