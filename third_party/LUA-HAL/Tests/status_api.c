#include "lua_hal.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static int ErrorTail;
static int CallTail;
static int Continuations;

static LUA_StatusTypeDef ErrorCallback(int *pResult, LUA_StateTypeDef *L)
{
  (void)pResult;
  LUA_TRY(LUA_AUX_Error(L, "native failure"));
  ErrorTail++;
  return LUA_STATUS_OK;
}

static LUA_StatusTypeDef ContinueCallback(int *pResult, LUA_StateTypeDef *L,
                                          int status, LUA_KContextTypeDef ctx)
{
  assert(status == LUA_YIELD);
  assert(ctx == 17);
  Continuations++;
  LUA_TRY(LUA_PushInteger(L, 789));
  *pResult = 1;
  return LUA_STATUS_OK;
}

static LUA_StatusTypeDef CallCallback(int *pResult, LUA_StateTypeDef *L)
{
  LUA_TRY(LUA_PushValue(L, 1));
  LUA_TRY(LUA_CallK(L, 0, 1, 17, ContinueCallback));
  CallTail++;
  *pResult = 1;
  return LUA_STATUS_OK;
}

static LUA_StatusTypeDef ReaderFailure(const char **pResult,
                                      LUA_StateTypeDef *L, void *data, size_t *size)
{
  (void)pResult; (void)data; (void)size;
  return LUA_AUX_Error(L, "reader failure");
}

static LUA_StatusTypeDef LoadFailure(int *pResult, LUA_StateTypeDef *L)
{
  int result;
  (void)pResult;
  LUA_TRY(LUA_Load(&result, L, ReaderFailure, NULL, "reader", NULL));
  assert(result == LUA_ERRRUN);
  return LUA_Error(L);
}

static void Register(LUA_StateTypeDef *L, const char *name, LUA_CFunctionTypeDef fn)
{
  assert(LUA_PushCFunction(L, fn) == LUA_STATUS_OK);
  assert(LUA_SetGlobal(L, name) == LUA_STATUS_OK);
}

int main(void)
{
  LUA_StateTypeDef *L = NULL;
  int result;
  const char *program =
    "local ok,e=pcall(native_error); assert(not ok and e:find('native failure'))\n"
    "local ok,e=pcall(reader_error); assert(not ok and e:find('reader failure'))\n"
    "local co=coroutine.create(function() return native_call(function() "
       "coroutine.yield(123); return 456 end) end)\n"
    "local ok,v=coroutine.resume(co); assert(ok and v==123)\n"
    "local ok,v=coroutine.resume(co); assert(ok and v==789)\n"
    "assert(coroutine.status(co)=='dead')\n";
  assert(LUA_AUX_NewState(&L) == LUA_STATUS_OK && L != NULL);
  assert(LUA_AUX_OpenLibs(L) == LUA_STATUS_OK);
  Register(L, "native_error", ErrorCallback);
  Register(L, "native_call", CallCallback);
  Register(L, "reader_error", LoadFailure);
  assert(LUA_AUX_LoadString(&result, L, program) == LUA_STATUS_OK && result == LUA_OK);
  assert(LUA_PCall(&result, L, 0, 0, 0) == LUA_STATUS_OK);
  if (result != LUA_OK) {
    const char *message;
    assert(LUA_ToString(&message, L, -1) == LUA_STATUS_OK);
    fprintf(stderr, "%s\n", message);
    return 1;
  }
  assert(ErrorTail == 0 && CallTail == 0 && Continuations == 1);
  assert(LUA_Close(L) == LUA_STATUS_OK);
  puts("C API errors, readers and continuations: OK");
  return 0;
}
