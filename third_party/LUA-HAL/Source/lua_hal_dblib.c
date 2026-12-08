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
static const char * const HOOKKEY = "_HOOKKEY";
static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Checkstack(LUA_StateTypeDef *L, LUA_StateTypeDef *L1, int n)
{
  int LUA_Value3 = !(!(L != L1));
  if (LUA_Value3)
  {
    int LUA_Value1;
    LUA_StatusTypeDef LUA_Status2 = LUA_CheckStack(&LUA_Value1, L1, n);
    if (LUA_Status2 != 0)
    {
      return LUA_Status2;
    }
    LUA_Value3 = !(!(!LUA_Value1));
  }
  if (__builtin_expect(LUA_Value3 != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status4 = LUA_AUX_Error(L, "stack overflow");
    if (LUA_Status4 != 0)
    {
      return LUA_Status4;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getregistry(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status5 = LUA_PushValue(L, -((2147483647 / 2) + 1000));
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getmetatable(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status6 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  int LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_GetMetatable(&LUA_Value7, L, 1);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  if (!LUA_Value7)
  {
    {
      LUA_StatusTypeDef LUA_Status9 = LUA_PushNil(L);
      if (LUA_Status9 != 0)
      {
        return LUA_Status9;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_setmetatable(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_Type(&LUA_Value10, L, 2);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  int t = LUA_Value10;
  int LUA_Value13 = !(!__builtin_expect(((t == 0) || (t == 5)) != 0, 1));
  if (!LUA_Value13)
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_AUX_TypeError(L, 2, "nil or table");
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
    LUA_Value13 = !(!0);
  }
  (void) LUA_Value13;
  LUA_StatusTypeDef LUA_Status14 = LUA_SetTop(L, 2);
  if (LUA_Status14 != 0)
  {
    return LUA_Status14;
  }
  int LUA_Value15;
  LUA_StatusTypeDef LUA_Status16 = LUA_SetMetatable(&LUA_Value15, L, 1);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  LUA_Value15;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getuservalue(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_AUX_OptInteger(&LUA_Value17, L, 2, 1);
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  int n = (int) LUA_Value17;
  int LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_Type(&LUA_Value19, L, 1);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  if (LUA_Value19 != 7)
  {
    LUA_StatusTypeDef LUA_Status21 = LUA_PushNil(L);
    if (LUA_Status21 != 0)
    {
      return LUA_Status21;
    }
  }
  else
  {
    int LUA_Value22;
    LUA_StatusTypeDef LUA_Status23 = LUA_GetIUserValue(&LUA_Value22, L, 1, n);
    if (LUA_Status23 != 0)
    {
      return LUA_Status23;
    }
    if (LUA_Value22 != (-1))
    {
      {
        LUA_StatusTypeDef LUA_Status24 = LUA_PushBoolean(L, 1);
        if (LUA_Status24 != 0)
        {
          return LUA_Status24;
        }
        *pResult = 2;
        return 0;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_setuservalue(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value25;
  LUA_StatusTypeDef LUA_Status26 = LUA_AUX_OptInteger(&LUA_Value25, L, 3, 1);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  int n = (int) LUA_Value25;
  LUA_StatusTypeDef LUA_Status27 = LUA_AUX_CheckType(L, 1, 7);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  LUA_StatusTypeDef LUA_Status28 = LUA_AUX_CheckAny(L, 2);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  LUA_StatusTypeDef LUA_Status29 = LUA_SetTop(L, 2);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  int LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_SetIUserValue(&LUA_Value30, L, 1, n);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  if (!LUA_Value30)
  {
    LUA_StatusTypeDef LUA_Status32 = LUA_PushNil(L);
    if (LUA_Status32 != 0)
    {
      return LUA_Status32;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Getthread(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L, int *arg)
{
  int LUA_Value33;
  LUA_StatusTypeDef LUA_Status34 = LUA_Type(&LUA_Value33, L, 1);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  if (LUA_Value33 == 8)
  {
    {
      *arg = 1;
      LUA_StateTypeDef *LUA_Value35;
      LUA_StatusTypeDef LUA_Status36 = LUA_ToThread(&LUA_Value35, L, 1);
      if (LUA_Status36 != 0)
      {
        return LUA_Status36;
      }
      *pResult = LUA_Value35;
      return 0;
    }
  }
  else
  {
    {
      *arg = 0;
      *pResult = L;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Settabss(LUA_StateTypeDef *L, const char *k, const char *v)
{
  const char *LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_PushString(&LUA_Value37, L, v);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  LUA_Value37;
  LUA_StatusTypeDef LUA_Status39 = LUA_SetField(L, -2, k);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Settabsi(LUA_StateTypeDef *L, const char *k, int v)
{
  LUA_StatusTypeDef LUA_Status40 = LUA_PushInteger(L, v);
  if (LUA_Status40 != 0)
  {
    return LUA_Status40;
  }
  LUA_StatusTypeDef LUA_Status41 = LUA_SetField(L, -2, k);
  if (LUA_Status41 != 0)
  {
    return LUA_Status41;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Settabsb(LUA_StateTypeDef *L, const char *k, int v)
{
  LUA_StatusTypeDef LUA_Status42 = LUA_PushBoolean(L, v);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  LUA_StatusTypeDef LUA_Status43 = LUA_SetField(L, -2, k);
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Treatstackoption(LUA_StateTypeDef *L, LUA_StateTypeDef *L1, const char *fname)
{
  if (L == L1)
  {
    LUA_StatusTypeDef LUA_Status44 = LUA_Rotate(L, -2, 1);
    if (LUA_Status44 != 0)
    {
      return LUA_Status44;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status45 = LUA_XMove(L1, L, 1);
    if (LUA_Status45 != 0)
    {
      return LUA_Status45;
    }
  }
  LUA_StatusTypeDef LUA_Status46 = LUA_SetField(L, -2, fname);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getinfo(int *pResult, LUA_StateTypeDef *L)
{
  LUA_DebugTypeDef ar;
  int arg;
  LUA_StateTypeDef *LUA_Value47;
  LUA_StatusTypeDef LUA_Status48 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value47, L, &arg);
  if (LUA_Status48 != 0)
  {
    return LUA_Status48;
  }
  LUA_StateTypeDef *L1 = LUA_Value47;
  const char *LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_AUX_OptLString(&LUA_Value49, L, arg + 2, "flnSrtu", 0);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  const char *options = LUA_Value49;
  LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_DBLIB_Checkstack(L, L1, 3);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  int LUA_Value53 = !(!__builtin_expect((options[0] != '>') != 0, 1));
  if (!LUA_Value53)
  {
    LUA_StatusTypeDef LUA_Status52 = LUA_AUX_ArgError(L, arg + 2, "invalid option '>'");
    if (LUA_Status52 != 0)
    {
      return LUA_Status52;
    }
    LUA_Value53 = !(!0);
  }
  (void) LUA_Value53;
  int LUA_Value54;
  LUA_StatusTypeDef LUA_Status55 = LUA_Type(&LUA_Value54, L, arg + 1);
  if (LUA_Status55 != 0)
  {
    return LUA_Status55;
  }
  if (LUA_Value54 == 6)
  {
    {
      const char *LUA_Value56;
      LUA_StatusTypeDef LUA_Status57 = LUA_PushFstring(&LUA_Value56, L, ">%s", options);
      if (LUA_Status57 != 0)
      {
        return LUA_Status57;
      }
      options = LUA_Value56;
      LUA_StatusTypeDef LUA_Status58 = LUA_PushValue(L, arg + 1);
      if (LUA_Status58 != 0)
      {
        return LUA_Status58;
      }
      LUA_StatusTypeDef LUA_Status59 = LUA_XMove(L, L1, 1);
      if (LUA_Status59 != 0)
      {
        return LUA_Status59;
      }
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef LUA_Value60;
      LUA_StatusTypeDef LUA_Status61 = LUA_AUX_CheckInteger(&LUA_Value60, L, arg + 1);
      if (LUA_Status61 != 0)
      {
        return LUA_Status61;
      }
      int LUA_Value62;
      LUA_StatusTypeDef LUA_Status63 = LUA_GetStack(&LUA_Value62, L1, (int) LUA_Value60, &ar);
      if (LUA_Status63 != 0)
      {
        return LUA_Status63;
      }
      if (!LUA_Value62)
      {
        {
          LUA_StatusTypeDef LUA_Status64 = LUA_PushNil(L);
          if (LUA_Status64 != 0)
          {
            return LUA_Status64;
          }
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  int LUA_Value65;
  LUA_StatusTypeDef LUA_Status66 = LUA_GetInfo(&LUA_Value65, L1, options, &ar);
  if (LUA_Status66 != 0)
  {
    return LUA_Status66;
  }
  if (!LUA_Value65)
  {
    LUA_StatusTypeDef LUA_Status67 = LUA_AUX_ArgError(L, arg + 2, "invalid option");
    if (LUA_Status67 != 0)
    {
      return LUA_Status67;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status68 = LUA_CreateTable(L, 0, 0);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  if (strchr(options, 'S'))
  {
    {
      const char *LUA_Value69;
      LUA_StatusTypeDef LUA_Status70 = LUA_PushLString(&LUA_Value69, L, ar.source, ar.srclen);
      if (LUA_Status70 != 0)
      {
        return LUA_Status70;
      }
      LUA_Value69;
      LUA_StatusTypeDef LUA_Status71 = LUA_SetField(L, -2, "source");
      if (LUA_Status71 != 0)
      {
        return LUA_Status71;
      }
      LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_DBLIB_Settabss(L, "short_src", ar.short_src);
      if (LUA_Status72 != 0)
      {
        return LUA_Status72;
      }
      LUA_StatusTypeDef LUA_Status73 = LUA_PRIVATE_DBLIB_Settabsi(L, "linedefined", ar.linedefined);
      if (LUA_Status73 != 0)
      {
        return LUA_Status73;
      }
      LUA_StatusTypeDef LUA_Status74 = LUA_PRIVATE_DBLIB_Settabsi(L, "lastlinedefined", ar.lastlinedefined);
      if (LUA_Status74 != 0)
      {
        return LUA_Status74;
      }
      LUA_StatusTypeDef LUA_Status75 = LUA_PRIVATE_DBLIB_Settabss(L, "what", ar.what);
      if (LUA_Status75 != 0)
      {
        return LUA_Status75;
      }
    }
  }
  if (strchr(options, 'l'))
  {
    LUA_StatusTypeDef LUA_Status76 = LUA_PRIVATE_DBLIB_Settabsi(L, "currentline", ar.currentline);
    if (LUA_Status76 != 0)
    {
      return LUA_Status76;
    }
  }
  if (strchr(options, 'u'))
  {
    {
      LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_DBLIB_Settabsi(L, "nups", ar.nups);
      if (LUA_Status77 != 0)
      {
        return LUA_Status77;
      }
      LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_DBLIB_Settabsi(L, "nparams", ar.nparams);
      if (LUA_Status78 != 0)
      {
        return LUA_Status78;
      }
      LUA_StatusTypeDef LUA_Status79 = LUA_PRIVATE_DBLIB_Settabsb(L, "isvararg", ar.isvararg);
      if (LUA_Status79 != 0)
      {
        return LUA_Status79;
      }
    }
  }
  if (strchr(options, 'n'))
  {
    {
      LUA_StatusTypeDef LUA_Status80 = LUA_PRIVATE_DBLIB_Settabss(L, "name", ar.name);
      if (LUA_Status80 != 0)
      {
        return LUA_Status80;
      }
      LUA_StatusTypeDef LUA_Status81 = LUA_PRIVATE_DBLIB_Settabss(L, "namewhat", ar.namewhat);
      if (LUA_Status81 != 0)
      {
        return LUA_Status81;
      }
    }
  }
  if (strchr(options, 'r'))
  {
    {
      LUA_StatusTypeDef LUA_Status82 = LUA_PRIVATE_DBLIB_Settabsi(L, "ftransfer", ar.ftransfer);
      if (LUA_Status82 != 0)
      {
        return LUA_Status82;
      }
      LUA_StatusTypeDef LUA_Status83 = LUA_PRIVATE_DBLIB_Settabsi(L, "ntransfer", ar.ntransfer);
      if (LUA_Status83 != 0)
      {
        return LUA_Status83;
      }
    }
  }
  if (strchr(options, 't'))
  {
    {
      LUA_StatusTypeDef LUA_Status84 = LUA_PRIVATE_DBLIB_Settabsb(L, "istailcall", ar.istailcall);
      if (LUA_Status84 != 0)
      {
        return LUA_Status84;
      }
      LUA_StatusTypeDef LUA_Status85 = LUA_PRIVATE_DBLIB_Settabsi(L, "extraargs", ar.extraargs);
      if (LUA_Status85 != 0)
      {
        return LUA_Status85;
      }
    }
  }
  if (strchr(options, 'L'))
  {
    LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_DBLIB_Treatstackoption(L, L1, "activelines");
    if (LUA_Status86 != 0)
    {
      return LUA_Status86;
    }
  }
  if (strchr(options, 'f'))
  {
    LUA_StatusTypeDef LUA_Status87 = LUA_PRIVATE_DBLIB_Treatstackoption(L, L1, "func");
    if (LUA_Status87 != 0)
    {
      return LUA_Status87;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getlocal(int *pResult, LUA_StateTypeDef *L)
{
  int arg;
  LUA_StateTypeDef *LUA_Value88;
  LUA_StatusTypeDef LUA_Status89 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value88, L, &arg);
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  LUA_StateTypeDef *L1 = LUA_Value88;
  LUA_IntegerTypeDef LUA_Value90;
  LUA_StatusTypeDef LUA_Status91 = LUA_AUX_CheckInteger(&LUA_Value90, L, arg + 2);
  if (LUA_Status91 != 0)
  {
    return LUA_Status91;
  }
  int nvar = (int) LUA_Value90;
  int LUA_Value92;
  LUA_StatusTypeDef LUA_Status93 = LUA_Type(&LUA_Value92, L, arg + 1);
  if (LUA_Status93 != 0)
  {
    return LUA_Status93;
  }
  if (LUA_Value92 == 6)
  {
    {
      LUA_StatusTypeDef LUA_Status94 = LUA_PushValue(L, arg + 1);
      if (LUA_Status94 != 0)
      {
        return LUA_Status94;
      }
      const char *LUA_Value95;
      LUA_StatusTypeDef LUA_Status96 = LUA_GetLocal(&LUA_Value95, L, 0, nvar);
      if (LUA_Status96 != 0)
      {
        return LUA_Status96;
      }
      const char *LUA_Value97;
      LUA_StatusTypeDef LUA_Status98 = LUA_PushString(&LUA_Value97, L, LUA_Value95);
      if (LUA_Status98 != 0)
      {
        return LUA_Status98;
      }
      LUA_Value97;
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      LUA_DebugTypeDef ar;
      const char *name;
      LUA_IntegerTypeDef LUA_Value99;
      LUA_StatusTypeDef LUA_Status100 = LUA_AUX_CheckInteger(&LUA_Value99, L, arg + 1);
      if (LUA_Status100 != 0)
      {
        return LUA_Status100;
      }
      int level = (int) LUA_Value99;
      int LUA_Value101;
      LUA_StatusTypeDef LUA_Status102 = LUA_GetStack(&LUA_Value101, L1, level, &ar);
      if (LUA_Status102 != 0)
      {
        return LUA_Status102;
      }
      if (__builtin_expect((!LUA_Value101) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status103 = LUA_AUX_ArgError(L, arg + 1, "level out of range");
        if (LUA_Status103 != 0)
        {
          return LUA_Status103;
        }
        *pResult = 0;
        return 0;
      }
      LUA_StatusTypeDef LUA_Status104 = LUA_PRIVATE_DBLIB_Checkstack(L, L1, 1);
      if (LUA_Status104 != 0)
      {
        return LUA_Status104;
      }
      const char *LUA_Value105;
      LUA_StatusTypeDef LUA_Status106 = LUA_GetLocal(&LUA_Value105, L1, &ar, nvar);
      if (LUA_Status106 != 0)
      {
        return LUA_Status106;
      }
      name = LUA_Value105;
      if (name)
      {
        {
          LUA_StatusTypeDef LUA_Status107 = LUA_XMove(L1, L, 1);
          if (LUA_Status107 != 0)
          {
            return LUA_Status107;
          }
          const char *LUA_Value108;
          LUA_StatusTypeDef LUA_Status109 = LUA_PushString(&LUA_Value108, L, name);
          if (LUA_Status109 != 0)
          {
            return LUA_Status109;
          }
          LUA_Value108;
          LUA_StatusTypeDef LUA_Status110 = LUA_Rotate(L, -2, 1);
          if (LUA_Status110 != 0)
          {
            return LUA_Status110;
          }
          *pResult = 2;
          return 0;
        }
      }
      else
      {
        {
          LUA_StatusTypeDef LUA_Status111 = LUA_PushNil(L);
          if (LUA_Status111 != 0)
          {
            return LUA_Status111;
          }
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_setlocal(int *pResult, LUA_StateTypeDef *L)
{
  int arg;
  const char *name;
  LUA_StateTypeDef *LUA_Value112;
  LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value112, L, &arg);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  LUA_StateTypeDef *L1 = LUA_Value112;
  LUA_DebugTypeDef ar;
  LUA_IntegerTypeDef LUA_Value114;
  LUA_StatusTypeDef LUA_Status115 = LUA_AUX_CheckInteger(&LUA_Value114, L, arg + 1);
  if (LUA_Status115 != 0)
  {
    return LUA_Status115;
  }
  int level = (int) LUA_Value114;
  LUA_IntegerTypeDef LUA_Value116;
  LUA_StatusTypeDef LUA_Status117 = LUA_AUX_CheckInteger(&LUA_Value116, L, arg + 2);
  if (LUA_Status117 != 0)
  {
    return LUA_Status117;
  }
  int nvar = (int) LUA_Value116;
  int LUA_Value118;
  LUA_StatusTypeDef LUA_Status119 = LUA_GetStack(&LUA_Value118, L1, level, &ar);
  if (LUA_Status119 != 0)
  {
    return LUA_Status119;
  }
  if (__builtin_expect((!LUA_Value118) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status120 = LUA_AUX_ArgError(L, arg + 1, "level out of range");
    if (LUA_Status120 != 0)
    {
      return LUA_Status120;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status121 = LUA_AUX_CheckAny(L, arg + 3);
  if (LUA_Status121 != 0)
  {
    return LUA_Status121;
  }
  LUA_StatusTypeDef LUA_Status122 = LUA_SetTop(L, arg + 3);
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  LUA_StatusTypeDef LUA_Status123 = LUA_PRIVATE_DBLIB_Checkstack(L, L1, 1);
  if (LUA_Status123 != 0)
  {
    return LUA_Status123;
  }
  LUA_StatusTypeDef LUA_Status124 = LUA_XMove(L, L1, 1);
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  const char *LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_SetLocal(&LUA_Value125, L1, &ar, nvar);
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  name = LUA_Value125;
  if (name == 0)
  {
    LUA_StatusTypeDef LUA_Status127 = LUA_SetTop(L1, (-1) - 1);
    if (LUA_Status127 != 0)
    {
      return LUA_Status127;
    }
  }
  const char *LUA_Value128;
  LUA_StatusTypeDef LUA_Status129 = LUA_PushString(&LUA_Value128, L, name);
  if (LUA_Status129 != 0)
  {
    return LUA_Status129;
  }
  LUA_Value128;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Auxupvalue(int *pResult, LUA_StateTypeDef *L, int get)
{
  const char *name;
  LUA_IntegerTypeDef LUA_Value130;
  LUA_StatusTypeDef LUA_Status131 = LUA_AUX_CheckInteger(&LUA_Value130, L, 2);
  if (LUA_Status131 != 0)
  {
    return LUA_Status131;
  }
  int n = (int) LUA_Value130;
  LUA_StatusTypeDef LUA_Status132 = LUA_AUX_CheckType(L, 1, 6);
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  const char *LUA_Value137;
  if (get)
  {
    const char *LUA_Value133;
    LUA_StatusTypeDef LUA_Status134 = LUA_GetUpvalue(&LUA_Value133, L, 1, n);
    if (LUA_Status134 != 0)
    {
      return LUA_Status134;
    }
    LUA_Value137 = LUA_Value133;
  }
  else
  {
    const char *LUA_Value135;
    LUA_StatusTypeDef LUA_Status136 = LUA_SetUpvalue(&LUA_Value135, L, 1, n);
    if (LUA_Status136 != 0)
    {
      return LUA_Status136;
    }
    LUA_Value137 = LUA_Value135;
  }
  name = LUA_Value137;
  if (name == 0)
  {
    *pResult = 0;
    return 0;
  }
  const char *LUA_Value138;
  LUA_StatusTypeDef LUA_Status139 = LUA_PushString(&LUA_Value138, L, name);
  if (LUA_Status139 != 0)
  {
    return LUA_Status139;
  }
  LUA_Value138;
  LUA_StatusTypeDef LUA_Status140 = LUA_Rotate(L, -(get + 1), 1);
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  *pResult = get + 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_getupvalue(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value141;
  LUA_StatusTypeDef LUA_Status142 = LUA_PRIVATE_DBLIB_Auxupvalue(&LUA_Value141, L, 1);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  *pResult = LUA_Value141;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_setupvalue(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status143 = LUA_AUX_CheckAny(L, 3);
  if (LUA_Status143 != 0)
  {
    return LUA_Status143;
  }
  int LUA_Value144;
  LUA_StatusTypeDef LUA_Status145 = LUA_PRIVATE_DBLIB_Auxupvalue(&LUA_Value144, L, 0);
  if (LUA_Status145 != 0)
  {
    return LUA_Status145;
  }
  *pResult = LUA_Value144;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Checkupval(void **pResult, LUA_StateTypeDef *L, int argf, int argnup, int *pnup)
{
  void *id;
  LUA_IntegerTypeDef LUA_Value146;
  LUA_StatusTypeDef LUA_Status147 = LUA_AUX_CheckInteger(&LUA_Value146, L, argnup);
  if (LUA_Status147 != 0)
  {
    return LUA_Status147;
  }
  int nup = (int) LUA_Value146;
  LUA_StatusTypeDef LUA_Status148 = LUA_AUX_CheckType(L, argf, 6);
  if (LUA_Status148 != 0)
  {
    return LUA_Status148;
  }
  void *LUA_Value149;
  LUA_StatusTypeDef LUA_Status150 = LUA_UpvalueId(&LUA_Value149, L, argf, nup);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  id = LUA_Value149;
  if (pnup)
  {
    {
      int LUA_Value152 = !(!__builtin_expect((id != 0) != 0, 1));
      if (!LUA_Value152)
      {
        LUA_StatusTypeDef LUA_Status151 = LUA_AUX_ArgError(L, argnup, "invalid upvalue index");
        if (LUA_Status151 != 0)
        {
          return LUA_Status151;
        }
        LUA_Value152 = !(!0);
      }
      (void) LUA_Value152;
      *pnup = nup;
    }
  }
  *pResult = id;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_upvalueid(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value153;
  LUA_StatusTypeDef LUA_Status154 = LUA_PRIVATE_DBLIB_Checkupval(&LUA_Value153, L, 1, 2, 0);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  void *id = LUA_Value153;
  if (id != 0)
  {
    LUA_StatusTypeDef LUA_Status155 = LUA_PushLightUserdata(L, id);
    if (LUA_Status155 != 0)
    {
      return LUA_Status155;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status156 = LUA_PushNil(L);
    if (LUA_Status156 != 0)
    {
      return LUA_Status156;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_upvaluejoin(int *pResult, LUA_StateTypeDef *L)
{
  int n1;
  int n2;
  void *LUA_Value157;
  LUA_StatusTypeDef LUA_Status158 = LUA_PRIVATE_DBLIB_Checkupval(&LUA_Value157, L, 1, 2, &n1);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  LUA_Value157;
  void *LUA_Value159;
  LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_DBLIB_Checkupval(&LUA_Value159, L, 3, 4, &n2);
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  LUA_Value159;
  int LUA_Value161;
  LUA_StatusTypeDef LUA_Status162 = LUA_IsCFunction(&LUA_Value161, L, 1);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  int LUA_Value164 = !(!__builtin_expect((!LUA_Value161) != 0, 1));
  if (!LUA_Value164)
  {
    LUA_StatusTypeDef LUA_Status163 = LUA_AUX_ArgError(L, 1, "Lua function expected");
    if (LUA_Status163 != 0)
    {
      return LUA_Status163;
    }
    LUA_Value164 = !(!0);
  }
  (void) LUA_Value164;
  int LUA_Value165;
  LUA_StatusTypeDef LUA_Status166 = LUA_IsCFunction(&LUA_Value165, L, 3);
  if (LUA_Status166 != 0)
  {
    return LUA_Status166;
  }
  int LUA_Value168 = !(!__builtin_expect((!LUA_Value165) != 0, 1));
  if (!LUA_Value168)
  {
    LUA_StatusTypeDef LUA_Status167 = LUA_AUX_ArgError(L, 3, "Lua function expected");
    if (LUA_Status167 != 0)
    {
      return LUA_Status167;
    }
    LUA_Value168 = !(!0);
  }
  (void) LUA_Value168;
  LUA_StatusTypeDef LUA_Status169 = LUA_UpvalueJoin(L, 1, n1, 3, n2);
  if (LUA_Status169 != 0)
  {
    return LUA_Status169;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Hookf(LUA_StateTypeDef *L, LUA_DebugTypeDef *ar)
{
  static const char * const hooknames[] = {"call", "return", "line", "count", "tail call"};
  int LUA_Value170;
  LUA_StatusTypeDef LUA_Status171 = LUA_GetField(&LUA_Value170, L, -((2147483647 / 2) + 1000), HOOKKEY);
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  LUA_Value170;
  int LUA_Value172;
  LUA_StatusTypeDef LUA_Status173 = LUA_PushThread(&LUA_Value172, L);
  if (LUA_Status173 != 0)
  {
    return LUA_Status173;
  }
  LUA_Value172;
  int LUA_Value174;
  LUA_StatusTypeDef LUA_Status175 = LUA_RawGet(&LUA_Value174, L, -2);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  if (LUA_Value174 == 6)
  {
    {
      const char *LUA_Value176;
      LUA_StatusTypeDef LUA_Status177 = LUA_PushString(&LUA_Value176, L, hooknames[(int) ar->event]);
      if (LUA_Status177 != 0)
      {
        return LUA_Status177;
      }
      LUA_Value176;
      if (ar->currentline >= 0)
      {
        LUA_StatusTypeDef LUA_Status178 = LUA_PushInteger(L, ar->currentline);
        if (LUA_Status178 != 0)
        {
          return LUA_Status178;
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status179 = LUA_PushNil(L);
        if (LUA_Status179 != 0)
        {
          return LUA_Status179;
        }
      }
      (void) 0;
      LUA_StatusTypeDef LUA_Status180 = LUA_CallK(L, 2, 0, 0, 0);
      if (LUA_Status180 != 0)
      {
        return LUA_Status180;
      }
    }
  }
  return 0;
}


static int LUA_PRIVATE_DBLIB_Makemask(const char *smask, int count)
{
  int mask = 0;
  if (strchr(smask, 'c'))
  {
    mask |= 1 << 0;
  }
  if (strchr(smask, 'r'))
  {
    mask |= 1 << 1;
  }
  if (strchr(smask, 'l'))
  {
    mask |= 1 << 2;
  }
  if (count > 0)
  {
    mask |= 1 << 3;
  }
  return mask;
}


static char *LUA_PRIVATE_DBLIB_Unmakemask(int mask, char *smask)
{
  int i = 0;
  if (mask & (1 << 0))
  {
    smask[i++] = 'c';
  }
  if (mask & (1 << 1))
  {
    smask[i++] = 'r';
  }
  if (mask & (1 << 2))
  {
    smask[i++] = 'l';
  }
  smask[i] = '\0';
  return smask;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_sethook(int *pResult, LUA_StateTypeDef *L)
{
  int arg;
  int mask;
  int count;
  LUA_HookTypeDef func;
  LUA_StateTypeDef *LUA_Value181;
  LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value181, L, &arg);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  LUA_StateTypeDef *L1 = LUA_Value181;
  int LUA_Value183;
  LUA_StatusTypeDef LUA_Status184 = LUA_Type(&LUA_Value183, L, arg + 1);
  if (LUA_Status184 != 0)
  {
    return LUA_Status184;
  }
  if (LUA_Value183 <= 0)
  {
    {
      LUA_StatusTypeDef LUA_Status185 = LUA_SetTop(L, arg + 1);
      if (LUA_Status185 != 0)
      {
        return LUA_Status185;
      }
      func = 0;
      mask = 0;
      count = 0;
    }
  }
  else
  {
    {
      const char *LUA_Value186;
      LUA_StatusTypeDef LUA_Status187 = LUA_AUX_CheckLString(&LUA_Value186, L, arg + 2, 0);
      if (LUA_Status187 != 0)
      {
        return LUA_Status187;
      }
      const char *smask = LUA_Value186;
      LUA_StatusTypeDef LUA_Status188 = LUA_AUX_CheckType(L, arg + 1, 6);
      if (LUA_Status188 != 0)
      {
        return LUA_Status188;
      }
      LUA_IntegerTypeDef LUA_Value189;
      LUA_StatusTypeDef LUA_Status190 = LUA_AUX_OptInteger(&LUA_Value189, L, arg + 3, 0);
      if (LUA_Status190 != 0)
      {
        return LUA_Status190;
      }
      count = (int) LUA_Value189;
      func = LUA_PRIVATE_DBLIB_Hookf;
      mask = LUA_PRIVATE_DBLIB_Makemask(smask, count);
    }
  }
  int LUA_Value191;
  LUA_StatusTypeDef LUA_Status192 = LUA_AUX_GetSubTable(&LUA_Value191, L, -((2147483647 / 2) + 1000), HOOKKEY);
  if (LUA_Status192 != 0)
  {
    return LUA_Status192;
  }
  if (!LUA_Value191)
  {
    {
      const char *LUA_Value193;
      LUA_StatusTypeDef LUA_Status194 = LUA_PushString(&LUA_Value193, L, "k");
      if (LUA_Status194 != 0)
      {
        return LUA_Status194;
      }
      LUA_Value193;
      LUA_StatusTypeDef LUA_Status195 = LUA_SetField(L, -2, "__mode");
      if (LUA_Status195 != 0)
      {
        return LUA_Status195;
      }
      LUA_StatusTypeDef LUA_Status196 = LUA_PushValue(L, -1);
      if (LUA_Status196 != 0)
      {
        return LUA_Status196;
      }
      int LUA_Value197;
      LUA_StatusTypeDef LUA_Status198 = LUA_SetMetatable(&LUA_Value197, L, -2);
      if (LUA_Status198 != 0)
      {
        return LUA_Status198;
      }
      LUA_Value197;
    }
  }
  LUA_StatusTypeDef LUA_Status199 = LUA_PRIVATE_DBLIB_Checkstack(L, L1, 1);
  if (LUA_Status199 != 0)
  {
    return LUA_Status199;
  }
  int LUA_Value200;
  LUA_StatusTypeDef LUA_Status201 = LUA_PushThread(&LUA_Value200, L1);
  if (LUA_Status201 != 0)
  {
    return LUA_Status201;
  }
  LUA_Value200;
  LUA_StatusTypeDef LUA_Status202 = LUA_XMove(L1, L, 1);
  if (LUA_Status202 != 0)
  {
    return LUA_Status202;
  }
  LUA_StatusTypeDef LUA_Status203 = LUA_PushValue(L, arg + 1);
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  LUA_StatusTypeDef LUA_Status204 = LUA_RawSet(L, -3);
  if (LUA_Status204 != 0)
  {
    return LUA_Status204;
  }
  LUA_StatusTypeDef LUA_Status205 = LUA_SetHook(L1, func, mask, count);
  if (LUA_Status205 != 0)
  {
    return LUA_Status205;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_gethook(int *pResult, LUA_StateTypeDef *L)
{
  int arg;
  LUA_StateTypeDef *LUA_Value206;
  LUA_StatusTypeDef LUA_Status207 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value206, L, &arg);
  if (LUA_Status207 != 0)
  {
    return LUA_Status207;
  }
  LUA_StateTypeDef *L1 = LUA_Value206;
  char buff[5];
  int LUA_Value208;
  LUA_StatusTypeDef LUA_Status209 = LUA_GetHookMask(&LUA_Value208, L1);
  if (LUA_Status209 != 0)
  {
    return LUA_Status209;
  }
  int mask = LUA_Value208;
  LUA_HookTypeDef LUA_Value210;
  LUA_StatusTypeDef LUA_Status211 = LUA_GetHook(&LUA_Value210, L1);
  if (LUA_Status211 != 0)
  {
    return LUA_Status211;
  }
  LUA_HookTypeDef hook = LUA_Value210;
  if (hook == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status212 = LUA_PushNil(L);
      if (LUA_Status212 != 0)
      {
        return LUA_Status212;
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    if (hook != LUA_PRIVATE_DBLIB_Hookf)
    {
      const char *LUA_Value213;
      LUA_StatusTypeDef LUA_Status214 = LUA_PushString(&LUA_Value213, L, "external hook");
      if (LUA_Status214 != 0)
      {
        return LUA_Status214;
      }
      LUA_Value213;
    }
    else
    {
      {
        int LUA_Value215;
        LUA_StatusTypeDef LUA_Status216 = LUA_GetField(&LUA_Value215, L, -((2147483647 / 2) + 1000), HOOKKEY);
        if (LUA_Status216 != 0)
        {
          return LUA_Status216;
        }
        LUA_Value215;
        LUA_StatusTypeDef LUA_Status217 = LUA_PRIVATE_DBLIB_Checkstack(L, L1, 1);
        if (LUA_Status217 != 0)
        {
          return LUA_Status217;
        }
        int LUA_Value218;
        LUA_StatusTypeDef LUA_Status219 = LUA_PushThread(&LUA_Value218, L1);
        if (LUA_Status219 != 0)
        {
          return LUA_Status219;
        }
        LUA_Value218;
        LUA_StatusTypeDef LUA_Status220 = LUA_XMove(L1, L, 1);
        if (LUA_Status220 != 0)
        {
          return LUA_Status220;
        }
        int LUA_Value221;
        LUA_StatusTypeDef LUA_Status222 = LUA_RawGet(&LUA_Value221, L, -2);
        if (LUA_Status222 != 0)
        {
          return LUA_Status222;
        }
        LUA_Value221;
        LUA_StatusTypeDef LUA_Status223 = LUA_Rotate(L, -2, -1);
        if (LUA_Status223 != 0)
        {
          return LUA_Status223;
        }
        0;
        LUA_StatusTypeDef LUA_Status224 = LUA_SetTop(L, (-1) - 1);
        if (LUA_Status224 != 0)
        {
          return LUA_Status224;
        }
      }
    }
  }
  const char *LUA_Value225;
  LUA_StatusTypeDef LUA_Status226 = LUA_PushString(&LUA_Value225, L, LUA_PRIVATE_DBLIB_Unmakemask(mask, buff));
  if (LUA_Status226 != 0)
  {
    return LUA_Status226;
  }
  LUA_Value225;
  int LUA_Value227;
  LUA_StatusTypeDef LUA_Status228 = LUA_GetHookCount(&LUA_Value227, L1);
  if (LUA_Status228 != 0)
  {
    return LUA_Status228;
  }
  LUA_StatusTypeDef LUA_Status229 = LUA_PushInteger(L, LUA_Value227);
  if (LUA_Status229 != 0)
  {
    return LUA_Status229;
  }
  *pResult = 3;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_debug(int *pResult, LUA_StateTypeDef *L)
{
  {
    while (1)
    {
      if (!1)
        break;
      {
        char buffer[250];
        fprintf(stderr, "%s", "lua_debug> ");
        fflush(stderr);
        if ((fgets(buffer, sizeof(buffer), stdin) == 0) || (strcmp(buffer, "cont\n") == 0))
        {
          *pResult = 0;
          return 0;
        }
        int LUA_Value231;
        LUA_StatusTypeDef LUA_Status232 = LUA_AUX_LoadBufferX(&LUA_Value231, L, buffer, strlen(buffer), "=(debug command)", "t");
        if (LUA_Status232 != 0)
        {
          return LUA_Status232;
        }
        int LUA_Value235 = !(!LUA_Value231);
        if (!LUA_Value235)
        {
          int LUA_Value233;
          LUA_StatusTypeDef LUA_Status234 = LUA_PCallK(&LUA_Value233, L, 0, 0, 0, 0, 0);
          if (LUA_Status234 != 0)
          {
            return LUA_Status234;
          }
          LUA_Value235 = !(!LUA_Value233);
        }
        if (LUA_Value235)
        {
          const char *LUA_Value236;
          LUA_StatusTypeDef LUA_Status237 = LUA_AUX_ToLString(&LUA_Value236, L, -1, 0);
          if (LUA_Status237 != 0)
          {
            return LUA_Status237;
          }
          fprintf(stderr, "%s\n", LUA_Value236);
          fflush(stderr);
        }
        LUA_StatusTypeDef LUA_Status238 = LUA_SetTop(L, 0);
        if (LUA_Status238 != 0)
        {
          return LUA_Status238;
        }
      }
      LUA_Continue230:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DBLIB_Db_traceback(int *pResult, LUA_StateTypeDef *L)
{
  int arg;
  LUA_StateTypeDef *LUA_Value239;
  LUA_StatusTypeDef LUA_Status240 = LUA_PRIVATE_DBLIB_Getthread(&LUA_Value239, L, &arg);
  if (LUA_Status240 != 0)
  {
    return LUA_Status240;
  }
  LUA_StateTypeDef *L1 = LUA_Value239;
  const char *LUA_Value241;
  LUA_StatusTypeDef LUA_Status242 = LUA_ToLString(&LUA_Value241, L, arg + 1, 0);
  if (LUA_Status242 != 0)
  {
    return LUA_Status242;
  }
  const char *msg = LUA_Value241;
  int LUA_Value245 = !(!(msg == 0));
  if (LUA_Value245)
  {
    int LUA_Value243;
    LUA_StatusTypeDef LUA_Status244 = LUA_Type(&LUA_Value243, L, arg + 1);
    if (LUA_Status244 != 0)
    {
      return LUA_Status244;
    }
    LUA_Value245 = !(!(!(LUA_Value243 <= 0)));
  }
  if (LUA_Value245)
  {
    LUA_StatusTypeDef LUA_Status246 = LUA_PushValue(L, arg + 1);
    if (LUA_Status246 != 0)
    {
      return LUA_Status246;
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef LUA_Value247;
      LUA_StatusTypeDef LUA_Status248 = LUA_AUX_OptInteger(&LUA_Value247, L, arg + 2, (L == L1) ? (1) : (0));
      if (LUA_Status248 != 0)
      {
        return LUA_Status248;
      }
      int level = (int) LUA_Value247;
      LUA_StatusTypeDef LUA_Status249 = LUA_AUX_Traceback(L, L1, msg, level);
      if (LUA_Status249 != 0)
      {
        return LUA_Status249;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef dblib[] = {{"debug", LUA_PRIVATE_DBLIB_Db_debug}, {"getuservalue", LUA_PRIVATE_DBLIB_Db_getuservalue}, {"gethook", LUA_PRIVATE_DBLIB_Db_gethook}, {"getinfo", LUA_PRIVATE_DBLIB_Db_getinfo}, {"getlocal", LUA_PRIVATE_DBLIB_Db_getlocal}, {"getregistry", LUA_PRIVATE_DBLIB_Db_getregistry}, {"getmetatable", LUA_PRIVATE_DBLIB_Db_getmetatable}, {"getupvalue", LUA_PRIVATE_DBLIB_Db_getupvalue}, {"upvaluejoin", LUA_PRIVATE_DBLIB_Db_upvaluejoin}, {"upvalueid", LUA_PRIVATE_DBLIB_Db_upvalueid}, {"setuservalue", LUA_PRIVATE_DBLIB_Db_setuservalue}, {"sethook", LUA_PRIVATE_DBLIB_Db_sethook}, {"setlocal", LUA_PRIVATE_DBLIB_Db_setlocal}, {"setmetatable", LUA_PRIVATE_DBLIB_Db_setmetatable}, {"setupvalue", LUA_PRIVATE_DBLIB_Db_setupvalue}, {"traceback", LUA_PRIVATE_DBLIB_Db_traceback}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenDebug(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status250 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status250 != 0)
  {
    return LUA_Status250;
  }
  0;
  LUA_StatusTypeDef LUA_Status251 = LUA_CreateTable(L, 0, ((sizeof(dblib)) / (sizeof(dblib[0]))) - 1);
  if (LUA_Status251 != 0)
  {
    return LUA_Status251;
  }
  0;
  LUA_StatusTypeDef LUA_Status252 = LUA_AUX_SetFunctions(L, dblib, 0);
  if (LUA_Status252 != 0)
  {
    return LUA_Status252;
  }
  *pResult = 1;
  return 0;
  return 0;
}

