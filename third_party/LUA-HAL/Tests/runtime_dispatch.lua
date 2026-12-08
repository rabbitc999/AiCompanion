-- Heap-held Lua call frames must survive deferred calls, yields and errors.
local depth = 640

local function check_resume(body, expected)
  local co = coroutine.create(body)
  local ok, value = coroutine.resume(co)
  assert(ok and value == "paused", tostring(value))
  assert(coroutine.status(co) == "suspended")
  local ok, value = coroutine.resume(co)
  assert(ok and value == expected, tostring(value))
  assert(coroutine.status(co) == "dead")
end

for _, operator in ipairs{"index", "add", "lt", "len", "concat", "iterator"} do
  check_resume(function()
    local descend
    local function visit(n)
      if n == 0 then
        coroutine.yield("paused")
        return operator == "concat" and "value" or operator == "lt" or 42
      end
      return descend(n - 1)
    end
    local mt = {}
    if operator == "index" then
      mt.__index = function(t) return visit(t.n) end
      descend = function(n) return setmetatable({n=n}, mt).value end
    elseif operator == "add" then
      mt.__add = function(t) return visit(t.n) end
      descend = function(n) return setmetatable({n=n}, mt) + 0 end
    elseif operator == "lt" then
      mt.__lt = function(t) return visit(t.n) end
      descend = function(n) return setmetatable({n=n}, mt) < 0 end
    elseif operator == "len" then
      mt.__len = function(t) return visit(t.n) end
      descend = function(n) return #setmetatable({n=n}, mt) end
    elseif operator == "concat" then
      mt.__concat = function(t) return visit(t.n) end
      descend = function(n) return setmetatable({n=n}, mt) .. "" end
    else
      descend = function(n)
        for value in function(_, previous)
          if previous == nil then return visit(n) end
        end do
          return value
        end
      end
    end
    return descend(depth)
  end, operator == "concat" and "value" or operator == "lt" or 42)
end

-- Finishing one concatenation can immediately schedule the next one.
do
  local calls = 0
  local mt = {}
  mt.__concat = function(a, b)
    calls = calls + 1
    coroutine.yield(calls)
    return setmetatable({value=a.value .. b.value}, mt)
  end
  local function value(s) return setmetatable({value=s}, mt) end
  local co = coroutine.create(function()
    return (value("a") .. value("b") .. value("c") .. value("d")).value
  end)
  for n = 1, 3 do
    local ok, result = coroutine.resume(co)
    assert(ok and result == n)
  end
  local ok, result = coroutine.resume(co)
  assert(ok and result == "abcd" and calls == 3)
end

-- Pending RETURN instructions must preserve multiple results and nil holes.
do
  local closed = 0
  local f
  local mt = {__close=function(t)
    closed = closed + 1
    if t.n > 0 then
      local a,b,c = f(t.n - 1, "extra", nil, 99)
      assert(a == "first" and b == nil and c == 99)
    else
      coroutine.yield("paused")
    end
  end}
  f = function(n, ...)
    local close <close> = setmetatable({n=n}, mt)
    local a,b,c = ...
    assert(a == "extra" and b == nil and c == 99)
    return "first", nil, c
  end
  local co = coroutine.create(function() return f(depth, "extra", nil, 99) end)
  local ok, message = coroutine.resume(co)
  assert(ok and message == "paused")
  local ok,a,b,c = coroutine.resume(co)
  assert(ok and a == "first" and b == nil and c == 99)
  assert(closed == depth + 1)
end

-- A failed dispatched call must not leave continuation flags on reused frames.
do
  local mt
  local closes = 0
  mt = {__index=function(t)
    local close <close> = setmetatable({}, {__close=function() closes=closes+1 end})
    if t.n == 0 then error("deferred failure") end
    return setmetatable({n=t.n-1}, mt).value
  end}
  for attempt = 1, 3 do
    local ok, message = pcall(function() return setmetatable({n=depth}, mt).value end)
    assert(not ok and message:find("deferred failure"))
    assert(closes == attempt * (depth + 1))
  end
end

-- Even after a coroutine has yielded, native/API calls keep synchronous results.
do
  local mt = {__index=function() return "synchronous" end}
  local t = setmetatable({}, mt)
  local co = coroutine.create(function()
    coroutine.yield("paused")
    return string.gsub("x", ".", function() return t.value end)
  end)
  assert(select(2, coroutine.resume(co)) == "paused")
  local ok, result, count = coroutine.resume(co)
  assert(ok and result == "synchronous" and count == 1)
end

print("Iterative VM dispatch, yields, errors and close continuations: OK")
