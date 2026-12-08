#include "lua_hal.h"
#include <stdio.h>

static LUA_StatusTypeDef Add(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef a;
  LUA_IntegerTypeDef b;
  LUA_TRY(LUA_AUX_CheckInteger(&a, L, 1));
  LUA_TRY(LUA_AUX_CheckInteger(&b, L, 2));
  /* Unsigned arithmetic preserves Lua's integer wrap-around behavior. */
  LUA_TRY(LUA_PushInteger(L, (LUA_IntegerTypeDef)
                        ((LUA_UnsignedTypeDef)a + (LUA_UnsignedTypeDef)b)));
  *pResult = 1;
  return LUA_STATUS_OK;
}

static LUA_StatusTypeDef Bootstrap(int *pResult, LUA_StateTypeDef *L)
{
  int result;
  LUA_TRY(LUA_AUX_OpenLibs(L));
  LUA_TRY(LUA_PushCFunction(L, Add));
  LUA_TRY(LUA_SetGlobal(L, "native_add"));
  LUA_TRY(LUA_AUX_LoadString(&result, L,
    "assert(native_add(20, 22) == 42); print('Lua MCU: 42')"));
  if (result != LUA_OK)
    return LUA_Error(L);
  LUA_TRY(LUA_Call(L, 0, 0));
  *pResult = 0;
  return LUA_STATUS_OK;
}

int main(void)
{
  LUA_StateTypeDef *L = NULL;
  LUA_StatusTypeDef status = LUA_AUX_NewState(&L);
  int result = LUA_OK;
  int failed = 0;
  if (status != LUA_STATUS_OK)
    return 1;
  status = LUA_PushCFunction(L, Bootstrap);
  if (status == LUA_STATUS_OK)
    status = LUA_PCall(&result, L, 0, 0, 0);
  if (status != LUA_STATUS_OK || result != LUA_OK) {
    const char *message = NULL;
    failed = 1;
    if (LUA_ToString(&message, L, -1) == LUA_STATUS_OK && message != NULL)
      fprintf(stderr, "%s\n", message);
  }
  if (LUA_Close(L) != LUA_STATUS_OK)
    failed = 1;
  return failed;
}
