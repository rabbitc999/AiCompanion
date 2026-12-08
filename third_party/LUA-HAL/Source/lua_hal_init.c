/* SPDX-License-Identifier: MIT
 * Lua MCU, derived from Lua 5.5.1. Copyright (C) 1994-2026 Lua.org, PUC-Rio.
 * Modifications Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#include <assert.h>
#include <ctype.h>
#include <errno.h>
#include <float.h>
#include <limits.h>
#include <locale.h>
#include <math.h>
#include <signal.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "lua_status.h"
#define LUA_VaStart(a,b) va_start(a,b)
#define LUA_VaEnd(a) va_end(a)
#define LUA_VA_char(argp) va_arg(argp, char *)
#define LUA_VA_int(argp) va_arg(argp, int)
#define LUA_VA_l_uacInt(argp) va_arg(argp, LUA_VarArgIntegerTypeDef)
#define LUA_VA_l_uacNumber(argp) va_arg(argp, LUA_VarArgNumberTypeDef)
#define LUA_VA_void(argp) va_arg(argp, void *)
#define LUA_VA_unsigned_long(argp) va_arg(argp, unsigned long)
#define LUA_VA_size_t(argp) va_arg(argp, size_t)

#include "lua_hal_private.h"
static const LUA_AuxRegTypeDef stdlibs[] = {{"_G", LUA_LIB_OpenBase}, {"package", LUA_LIB_OpenPackage}, {"coroutine", LUA_LIB_OpenCoroutine}, {"debug", LUA_LIB_OpenDebug}, {"io", LUA_LIB_OpenIo}, {"math", LUA_LIB_OpenMath}, {"os", LUA_LIB_OpenOs}, {"string", LUA_LIB_OpenString}, {"table", LUA_LIB_OpenTable}, {"utf8", LUA_LIB_OpenUtf8}, {0, 0}};
extern LUA_StatusTypeDef LUA_AUX_OpenSelectedLibs(LUA_StateTypeDef *L, int load, int preload)
{
  int mask;
  const LUA_AuxRegTypeDef *lib;
  int LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_AUX_GetSubTable(&LUA_Value1, L, -((2147483647 / 2) + 1000), "_PRELOAD");
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_Value1;
  {
    lib = stdlibs;
    mask = 1;
    while (1)
    {
      if (!(lib->name != 0))
        break;
      {
        if (load & mask)
        {
          {
            LUA_StatusTypeDef LUA_Status4 = LUA_AUX_RequireF(L, lib->name, lib->func, 1);
            if (LUA_Status4 != 0)
            {
              return LUA_Status4;
            }
            LUA_StatusTypeDef LUA_Status5 = LUA_SetTop(L, (-1) - 1);
            if (LUA_Status5 != 0)
            {
              return LUA_Status5;
            }
          }
        }
        else
        {
          if (preload & mask)
          {
            {
              LUA_StatusTypeDef LUA_Status6 = LUA_PushCClosure(L, lib->func, 0);
              if (LUA_Status6 != 0)
              {
                return LUA_Status6;
              }
              LUA_StatusTypeDef LUA_Status7 = LUA_SetField(L, -2, lib->name);
              if (LUA_Status7 != 0)
              {
                return LUA_Status7;
              }
            }
          }
        }
      }
      LUA_Continue3:
      {
        lib++;
        mask <<= 1;
      }

    }

  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status8 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  return 0;
}

