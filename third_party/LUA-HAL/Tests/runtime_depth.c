#include "lua_hal.h"
#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

static uintptr_t StackAnchor;
static size_t StackSpan;
static unsigned int ProbeCount;

static LUA_StatusTypeDef ProbeStack(int *pResult, LUA_StateTypeDef *L)
{
  volatile unsigned char marker = 0;
  uintptr_t address = (uintptr_t)&marker;
  size_t span = address > StackAnchor ? (size_t)(address - StackAnchor)
                                     : (size_t)(StackAnchor - address);
  if (span > StackSpan)
    StackSpan = span;
  ProbeCount++;
  LUA_TRY(LUA_PushValue(L, 1));
  *pResult = 1;
  return LUA_STATUS_OK;
}

static size_t RunCase(const char *name, const char *body, int depth)
{
  volatile unsigned char marker = 0;
  LUA_StateTypeDef *L = NULL;
  char program[4096];
  int result;
  StackAnchor = (uintptr_t)&marker;
  StackSpan = 0;
  ProbeCount = 0;
  assert(LUA_AUX_NewState(&L) == LUA_STATUS_OK);
  assert(LUA_AUX_OpenLibs(L) == LUA_STATUS_OK);
  assert(LUA_PushCFunction(L, ProbeStack) == LUA_STATUS_OK);
  assert(LUA_SetGlobal(L, "probe") == LUA_STATUS_OK);
  assert(snprintf(program, sizeof(program), "local depth=%d; %s", depth, body) < (int)sizeof(program));
  assert(LUA_AUX_LoadString(&result, L, program) == LUA_STATUS_OK && result == LUA_OK);
  assert(LUA_PCall(&result, L, 0, 0, 0) == LUA_STATUS_OK);
  if (result != LUA_OK) {
    const char *message = NULL;
    (void)LUA_ToString(&message, L, -1);
    fprintf(stderr, "%s at depth %d: %s\n", name, depth, message ? message : "Lua failure");
    (void)LUA_Close(L);
    exit(1);
  }
  assert(ProbeCount > 0);
  assert(LUA_Close(L) == LUA_STATUS_OK);
  return StackSpan;
}

int main(void)
{
  static const struct {
    const char *Name;
    const char *Body;
  } cases[] = {
    {"Lua calls", "local function f(n) if n==0 then return probe(42) end "
      "return f(n-1)+1 end; assert(f(depth)==42+depth)"},
    {"generic for", "local function f(n) if n==0 then return probe(42) end "
      "for v in function(_,k) if k==nil then return f(n-1) end end do return v end end; "
      "assert(f(depth)==42)"},
    {"__index", "local mt; mt={__index=function(t,k) if t.n==0 then return probe(42) end "
      "return setmetatable({n=t.n-1},mt).value end}; "
      "assert(setmetatable({n=depth},mt).value==42)"},
    {"__newindex", "local mt; mt={__newindex=function(t,k,v) if t.n==0 then probe(v) else "
      "local child=setmetatable({n=t.n-1},mt); child.value=v end end}; "
      "local root=setmetatable({n=depth},mt); root.value=42"},
    {"__add", "local mt; mt={__add=function(t,v) if t.n==0 then return probe(42) end "
      "return setmetatable({n=t.n-1},mt)+v end}; "
      "assert(setmetatable({n=depth},mt)+1==42)"},
    {"__lt", "local mt; mt={__lt=function(t,v) if t.n==0 then return probe(true) end "
      "return setmetatable({n=t.n-1},mt)<v end}; "
      "assert(setmetatable({n=depth},mt)<1)"},
    {"__len", "local mt; mt={__len=function(t) if t.n==0 then return probe(42) end "
      "return #setmetatable({n=t.n-1},mt) end}; "
      "assert(#setmetatable({n=depth},mt)==42)"},
    {"__concat", "local mt; mt={__concat=function(t,v) if t.n==0 then return probe('x') end "
      "return setmetatable({n=t.n-1},mt)..v end}; "
      "assert(setmetatable({n=depth},mt)..''=='x')"},
    {"__close", "local f; local mt={__close=function(t) if t.n==0 then probe(42) else f(t.n-1) end end}; "
      "f=function(n) local v <close> =setmetatable({n=n},mt) end; f(depth)"}
  };
  size_t i;
  for (i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
    size_t shallow = RunCase(cases[i].Name, cases[i].Body, 8);
    size_t deep = RunCase(cases[i].Name, cases[i].Body, 2048);
    printf("%-12s C stack span: depth 8 = %zu bytes; depth 2048 = %zu bytes\n",
           cases[i].Name, shallow, deep);
    assert(deep <= shallow + 1024);
  }
  return 0;
}
