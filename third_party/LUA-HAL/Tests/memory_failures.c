#include "lua_hal.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>

typedef struct {
  size_t Calls;
  size_t FailAfter;
  size_t Bytes;
  size_t Blocks;
} TestAllocatorTypeDef;

static void *Allocate(void *context, void *ptr, size_t oldsize, size_t newsize)
{
  TestAllocatorTypeDef *allocator = context;
  void *next;
  int isnew = ptr == NULL;
  if (newsize == 0) {
    if (ptr) {
      assert(allocator->Bytes >= oldsize && allocator->Blocks > 0);
      allocator->Bytes -= oldsize;
      allocator->Blocks--;
    }
    free(ptr);
    return NULL;
  }
  if (allocator->Calls++ >= allocator->FailAfter)
    return NULL;  /* keep failing, including the emergency GC retry */
  next = realloc(ptr, newsize);
  if (next != NULL) {
    if (isnew) {
      allocator->Blocks++;
      oldsize = 0;  /* Lua passes the object tag for a new allocation. */
    }
    allocator->Bytes += newsize;
    allocator->Bytes -= oldsize;
  }
  return next;
}

static LUA_StatusTypeDef Workload(int *pResult, LUA_StateTypeDef *L)
{
  int result;
  LUA_TRY(LUA_AUX_OpenLibs(L));
  LUA_TRY(LUA_AUX_LoadString(&result, L,
    "local t={} for i=1,200 do t[i]=string.rep('abcdef',i) end "
    "local c=coroutine.create(function() coroutine.yield(t); return 42 end) "
    "assert(coroutine.resume(c)); assert(coroutine.resume(c)); "
    "local ok=pcall(function() error('expected') end); assert(not ok) "
    "local mt; mt={__index=function(x) if x.n==0 then return 42 end "
    "return setmetatable({n=x.n-1},mt).value end}; "
    "assert(setmetatable({n=16},mt).value==42); return #t"));
  if (result != LUA_OK)
    return LUA_Error(L);
  LUA_TRY(LUA_Call(L, 0, 1));
  *pResult = 1;
  return LUA_STATUS_OK;
}

int main(void)
{
  size_t point;
  size_t failures = 0;
  size_t successes = 0;
  for (point = 0; point < 2000 && successes < 3; point++) {
    TestAllocatorTypeDef allocator = {0, point, 0, 0};
    LUA_StateTypeDef *L = (LUA_StateTypeDef *)(uintptr_t)1;
    LUA_StatusTypeDef status = LUA_NewState(&L, Allocate, &allocator, 1234);
    int result = LUA_OK;
    if (status != LUA_STATUS_OK) {
      assert(status == LUA_STATUS_MEMORY && L == NULL);
      failures++;
    }
    else {
      assert(L != NULL);
      assert(LUA_PushCFunction(L, Workload) == LUA_STATUS_OK);
      status = LUA_PCall(&result, L, 0, 1, 0);
      assert(status == LUA_STATUS_OK);
      if (result == LUA_OK)
        successes++;
      else {
        assert(result == LUA_ERRMEM || result == LUA_ERRERR);
        failures++;
      }
      allocator.FailAfter = (size_t)-1;
      assert(LUA_Close(L) == LUA_STATUS_OK);
    }
    if (allocator.Bytes != 0 || allocator.Blocks != 0) {
      fprintf(stderr, "leak at failure point %zu: %zu bytes, %zu blocks\n",
              point, allocator.Bytes, allocator.Blocks);
      return 1;
    }
  }
  assert(failures > 100 && successes == 3);
  printf("Memory failures: %zu points, %zu failures, no leaked allocations\n", point, failures);
  return 0;
}
