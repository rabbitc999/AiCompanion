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
static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_Getco(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_ToThread(&LUA_Value1, L, 1);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_StateTypeDef *co = LUA_Value1;
  int LUA_Value4 = !(!__builtin_expect(co != 0, 1));
  if (!LUA_Value4)
  {
    LUA_StatusTypeDef LUA_Status3 = LUA_AUX_TypeError(L, 1, "thread");
    if (LUA_Status3 != 0)
    {
      return LUA_Status3;
    }
    LUA_Value4 = !(!0);
  }
  (void) LUA_Value4;
  *pResult = co;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_Auxresume(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *co, int narg)
{
  int status;
  int nres;
  int LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_CheckStack(&LUA_Value5, co, narg);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  if (__builtin_expect((!LUA_Value5) != 0, 0))
  {
    {
      const char *LUA_Value7;
      LUA_StatusTypeDef LUA_Status8 = LUA_PushString(&LUA_Value7, L, "too many arguments to resume");
      if (LUA_Status8 != 0)
      {
        return LUA_Status8;
      }
      LUA_Value7;
      *pResult = -1;
      return 0;
    }
  }
  LUA_StatusTypeDef LUA_Status9 = LUA_XMove(L, co, narg);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  int LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_Resume(&LUA_Value10, co, L, narg, &nres);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  status = LUA_Value10;
  if (__builtin_expect(((status == 0) || (status == 1)) != 0, 1))
  {
    {
      int LUA_Value12;
      LUA_StatusTypeDef LUA_Status13 = LUA_CheckStack(&LUA_Value12, L, nres + 1);
      if (LUA_Status13 != 0)
      {
        return LUA_Status13;
      }
      if (__builtin_expect((!LUA_Value12) != 0, 0))
      {
        {
          LUA_StatusTypeDef LUA_Status14 = LUA_SetTop(co, (-nres) - 1);
          if (LUA_Status14 != 0)
          {
            return LUA_Status14;
          }
          const char *LUA_Value15;
          LUA_StatusTypeDef LUA_Status16 = LUA_PushString(&LUA_Value15, L, "too many results to resume");
          if (LUA_Status16 != 0)
          {
            return LUA_Status16;
          }
          LUA_Value15;
          *pResult = -1;
          return 0;
        }
      }
      LUA_StatusTypeDef LUA_Status17 = LUA_XMove(co, L, nres);
      if (LUA_Status17 != 0)
      {
        return LUA_Status17;
      }
      *pResult = nres;
      return 0;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status18 = LUA_XMove(co, L, 1);
      if (LUA_Status18 != 0)
      {
        return LUA_Status18;
      }
      *pResult = -1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_coresume(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_COROLIB_Getco(&LUA_Value19, L);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  LUA_StateTypeDef *co = LUA_Value19;
  int r;
  int LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_GetTop(&LUA_Value21, L);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  int LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_PRIVATE_COROLIB_Auxresume(&LUA_Value23, L, co, LUA_Value21 - 1);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  r = LUA_Value23;
  if (__builtin_expect((r < 0) != 0, 0))
  {
    {
      LUA_StatusTypeDef LUA_Status25 = LUA_PushBoolean(L, 0);
      if (LUA_Status25 != 0)
      {
        return LUA_Status25;
      }
      LUA_StatusTypeDef LUA_Status26 = LUA_Rotate(L, -2, 1);
      if (LUA_Status26 != 0)
      {
        return LUA_Status26;
      }
      *pResult = 2;
      return 0;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status27 = LUA_PushBoolean(L, 1);
      if (LUA_Status27 != 0)
      {
        return LUA_Status27;
      }
      LUA_StatusTypeDef LUA_Status28 = LUA_Rotate(L, -(r + 1), 1);
      if (LUA_Status28 != 0)
      {
        return LUA_Status28;
      }
      *pResult = r + 1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_auxwrap(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value29;
  LUA_StatusTypeDef LUA_Status30 = LUA_ToThread(&LUA_Value29, L, (-((2147483647 / 2) + 1000)) - 1);
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  LUA_StateTypeDef *co = LUA_Value29;
  int LUA_Value31;
  LUA_StatusTypeDef LUA_Status32 = LUA_GetTop(&LUA_Value31, L);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  int LUA_Value33;
  LUA_StatusTypeDef LUA_Status34 = LUA_PRIVATE_COROLIB_Auxresume(&LUA_Value33, L, co, LUA_Value31);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  int r = LUA_Value33;
  if (__builtin_expect((r < 0) != 0, 0))
  {
    {
      int LUA_Value35;
      LUA_StatusTypeDef LUA_Status36 = LUA_Status(&LUA_Value35, co);
      if (LUA_Status36 != 0)
      {
        return LUA_Status36;
      }
      int stat = LUA_Value35;
      if ((stat != 0) && (stat != 1))
      {
        {
          int LUA_Value37;
          LUA_StatusTypeDef LUA_Status38 = LUA_CloseThread(&LUA_Value37, co, L);
          if (LUA_Status38 != 0)
          {
            return LUA_Status38;
          }
          stat = LUA_Value37;
          (void) 0;
          LUA_StatusTypeDef LUA_Status39 = LUA_XMove(co, L, 1);
          if (LUA_Status39 != 0)
          {
            return LUA_Status39;
          }
        }
      }
      int LUA_Value42 = !(!(stat != 4));
      if (LUA_Value42)
      {
        int LUA_Value40;
        LUA_StatusTypeDef LUA_Status41 = LUA_Type(&LUA_Value40, L, -1);
        if (LUA_Status41 != 0)
        {
          return LUA_Status41;
        }
        LUA_Value42 = !(!(LUA_Value40 == 4));
      }
      if (LUA_Value42)
      {
        {
          LUA_StatusTypeDef LUA_Status43 = LUA_AUX_Where(L, 1);
          if (LUA_Status43 != 0)
          {
            return LUA_Status43;
          }
          LUA_StatusTypeDef LUA_Status44 = LUA_Rotate(L, -2, 1);
          if (LUA_Status44 != 0)
          {
            return LUA_Status44;
          }
          LUA_StatusTypeDef LUA_Status45 = LUA_Concat(L, 2);
          if (LUA_Status45 != 0)
          {
            return LUA_Status45;
          }
        }
      }
      LUA_StatusTypeDef LUA_Status46 = LUA_Error(L);
      if (LUA_Status46 != 0)
      {
        return LUA_Status46;
      }
      *pResult = 0;
      return 0;
    }
  }
  *pResult = r;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_cocreate(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *NL;
  LUA_StatusTypeDef LUA_Status47 = LUA_AUX_CheckType(L, 1, 6);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  LUA_StateTypeDef *LUA_Value48;
  LUA_StatusTypeDef LUA_Status49 = LUA_NewThread(&LUA_Value48, L);
  if (LUA_Status49 != 0)
  {
    return LUA_Status49;
  }
  NL = LUA_Value48;
  LUA_StatusTypeDef LUA_Status50 = LUA_PushValue(L, 1);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  LUA_StatusTypeDef LUA_Status51 = LUA_XMove(L, NL, 1);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_cowrap(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value52;
  LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_COROLIB_LuaB_cocreate(&LUA_Value52, L);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  LUA_Value52;
  LUA_StatusTypeDef LUA_Status54 = LUA_PushCClosure(L, LUA_PRIVATE_COROLIB_LuaB_auxwrap, 1);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_yield(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_GetTop(&LUA_Value55, L);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  int LUA_Value57;
  LUA_StatusTypeDef LUA_Status58 = LUA_YieldK(&LUA_Value57, L, LUA_Value55, 0, 0);
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  *pResult = LUA_Value57;
  return 0;
  return 0;
}


static const char * const statname[] = {"running", "dead", "suspended", "normal"};
static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_Auxstatus(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *co)
{
  if (L == co)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      int LUA_Value59;
      LUA_StatusTypeDef LUA_Status60 = LUA_Status(&LUA_Value59, co);
      if (LUA_Status60 != 0)
      {
        return LUA_Status60;
      }
      switch (LUA_Value59)
      {
        {
          case 1:
            ;
            *pResult = 2;
            return 0;

          case 0:
            ;
          {
            LUA_DebugTypeDef ar;
            int LUA_Value61;
            LUA_StatusTypeDef LUA_Status62 = LUA_GetStack(&LUA_Value61, co, 0, &ar);
            if (LUA_Status62 != 0)
            {
              return LUA_Status62;
            }
            if (LUA_Value61)
            {
              *pResult = 3;
              return 0;
            }
            else
            {
              int LUA_Value63;
              LUA_StatusTypeDef LUA_Status64 = LUA_GetTop(&LUA_Value63, co);
              if (LUA_Status64 != 0)
              {
                return LUA_Status64;
              }
              if (LUA_Value63 == 0)
              {
                *pResult = 1;
                return 0;
              }
              else
              {
                *pResult = 2;
                return 0;
              }
            }
          }

          default:
            ;
            *pResult = 1;
            return 0;

        }
      }

    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_costatus(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value65;
  LUA_StatusTypeDef LUA_Status66 = LUA_PRIVATE_COROLIB_Getco(&LUA_Value65, L);
  if (LUA_Status66 != 0)
  {
    return LUA_Status66;
  }
  LUA_StateTypeDef *co = LUA_Value65;
  int LUA_Value67;
  LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_COROLIB_Auxstatus(&LUA_Value67, L, co);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  const char *LUA_Value69;
  LUA_StatusTypeDef LUA_Status70 = LUA_PushString(&LUA_Value69, L, statname[LUA_Value67]);
  if (LUA_Status70 != 0)
  {
    return LUA_Status70;
  }
  LUA_Value69;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_Getoptco(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L)
{
  int LUA_Value71;
  LUA_StatusTypeDef LUA_Status72 = LUA_Type(&LUA_Value71, L, 1);
  if (LUA_Status72 != 0)
  {
    return LUA_Status72;
  }
  LUA_StateTypeDef *LUA_Value75;
  if (LUA_Value71 == (-1))
  {
    LUA_Value75 = L;
  }
  else
  {
    LUA_StateTypeDef *LUA_Value73;
    LUA_StatusTypeDef LUA_Status74 = LUA_PRIVATE_COROLIB_Getco(&LUA_Value73, L);
    if (LUA_Status74 != 0)
    {
      return LUA_Status74;
    }
    LUA_Value75 = LUA_Value73;
  }
  *pResult = LUA_Value75;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_yieldable(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value76;
  LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_COROLIB_Getoptco(&LUA_Value76, L);
  if (LUA_Status77 != 0)
  {
    return LUA_Status77;
  }
  LUA_StateTypeDef *co = LUA_Value76;
  int LUA_Value78;
  LUA_StatusTypeDef LUA_Status79 = LUA_IsYieldable(&LUA_Value78, co);
  if (LUA_Status79 != 0)
  {
    return LUA_Status79;
  }
  LUA_StatusTypeDef LUA_Status80 = LUA_PushBoolean(L, LUA_Value78);
  if (LUA_Status80 != 0)
  {
    return LUA_Status80;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_corunning(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value81;
  LUA_StatusTypeDef LUA_Status82 = LUA_PushThread(&LUA_Value81, L);
  if (LUA_Status82 != 0)
  {
    return LUA_Status82;
  }
  int ismain = LUA_Value81;
  LUA_StatusTypeDef LUA_Status83 = LUA_PushBoolean(L, ismain);
  if (LUA_Status83 != 0)
  {
    return LUA_Status83;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_COROLIB_LuaB_close(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StateTypeDef *LUA_Value84;
  LUA_StatusTypeDef LUA_Status85 = LUA_PRIVATE_COROLIB_Getoptco(&LUA_Value84, L);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  LUA_StateTypeDef *co = LUA_Value84;
  int LUA_Value86;
  LUA_StatusTypeDef LUA_Status87 = LUA_PRIVATE_COROLIB_Auxstatus(&LUA_Value86, L, co);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  int status = LUA_Value86;
  switch (status)
  {
    {
      case 1:
        ;

      case 2:
        ;
      {
        int LUA_Value88;
        LUA_StatusTypeDef LUA_Status89 = LUA_CloseThread(&LUA_Value88, co, L);
        if (LUA_Status89 != 0)
        {
          return LUA_Status89;
        }
        status = LUA_Value88;
        if (status == 0)
        {
          {
            LUA_StatusTypeDef LUA_Status90 = LUA_PushBoolean(L, 1);
            if (LUA_Status90 != 0)
            {
              return LUA_Status90;
            }
            *pResult = 1;
            return 0;
          }
        }
        else
        {
          {
            LUA_StatusTypeDef LUA_Status91 = LUA_PushBoolean(L, 0);
            if (LUA_Status91 != 0)
            {
              return LUA_Status91;
            }
            LUA_StatusTypeDef LUA_Status92 = LUA_XMove(co, L, 1);
            if (LUA_Status92 != 0)
            {
              return LUA_Status92;
            }
            *pResult = 2;
            return 0;
          }
        }
      }

      case 3:
        ;
        LUA_StatusTypeDef LUA_Status93 = LUA_AUX_Error(L, "cannot close a %s coroutine", statname[status]);
        if (LUA_Status93 != 0)
      {
        return LUA_Status93;
      }
        *pResult = 0;
        return 0;

      case 0:
        ;
        int LUA_Value94;
        LUA_StatusTypeDef LUA_Status95 = LUA_GetI(&LUA_Value94, L, -((2147483647 / 2) + 1000), 3);
        if (LUA_Status95 != 0)
      {
        return LUA_Status95;
      }
        LUA_Value94;
        LUA_StateTypeDef *LUA_Value96;
        LUA_StatusTypeDef LUA_Status97 = LUA_ToThread(&LUA_Value96, L, -1);
        if (LUA_Status97 != 0)
      {
        return LUA_Status97;
      }
        if (LUA_Value96 == co)
      {
        LUA_StatusTypeDef LUA_Status98 = LUA_AUX_Error(L, "cannot close main thread");
        if (LUA_Status98 != 0)
        {
          return LUA_Status98;
        }
        *pResult = 0;
        return 0;
      }
        int LUA_Value99;
        LUA_StatusTypeDef LUA_Status100 = LUA_CloseThread(&LUA_Value99, co, L);
        if (LUA_Status100 != 0)
      {
        return LUA_Status100;
      }
        LUA_Value99;

      default:
        ;
        (void) 0;
        *pResult = 0;
        return 0;

    }
  }

  return 0;
}


static const LUA_AuxRegTypeDef co_funcs[] = {{"create", LUA_PRIVATE_COROLIB_LuaB_cocreate}, {"resume", LUA_PRIVATE_COROLIB_LuaB_coresume}, {"running", LUA_PRIVATE_COROLIB_LuaB_corunning}, {"status", LUA_PRIVATE_COROLIB_LuaB_costatus}, {"wrap", LUA_PRIVATE_COROLIB_LuaB_cowrap}, {"yield", LUA_PRIVATE_COROLIB_LuaB_yield}, {"isyieldable", LUA_PRIVATE_COROLIB_LuaB_yieldable}, {"close", LUA_PRIVATE_COROLIB_LuaB_close}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenCoroutine(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status101 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  0;
  LUA_StatusTypeDef LUA_Status102 = LUA_CreateTable(L, 0, ((sizeof(co_funcs)) / (sizeof(co_funcs[0]))) - 1);
  if (LUA_Status102 != 0)
  {
    return LUA_Status102;
  }
  0;
  LUA_StatusTypeDef LUA_Status103 = LUA_AUX_SetFunctions(L, co_funcs, 0);
  if (LUA_Status103 != 0)
  {
    return LUA_Status103;
  }
  *pResult = 1;
  return 0;
  return 0;
}

