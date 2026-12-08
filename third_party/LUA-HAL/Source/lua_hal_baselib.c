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
static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_print(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_GetTop(&LUA_Value1, L);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  int n = LUA_Value1;
  int i;
  {
    i = 1;
    while (1)
    {
      if (!(i <= n))
        break;
      {
        size_t l;
        const char *LUA_Value4;
        LUA_StatusTypeDef LUA_Status5 = LUA_AUX_ToLString(&LUA_Value4, L, i, &l);
        if (LUA_Status5 != 0)
        {
          return LUA_Status5;
        }
        const char *s = LUA_Value4;
        if (i > 1)
        {
          fwrite("\t", sizeof(char), 1, stdout);
        }
        fwrite(s, sizeof(char), l, stdout);
        LUA_StatusTypeDef LUA_Status6 = LUA_SetTop(L, (-1) - 1);
        if (LUA_Status6 != 0)
        {
          return LUA_Status6;
        }
      }
      LUA_Continue3:
      {
        i++;
      }

    }

  }
  fwrite("\n", sizeof(char), 1, stdout);
  fflush(stdout);
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_warn(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_GetTop(&LUA_Value7, L);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  int n = LUA_Value7;
  int i;
  const char *LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_AUX_CheckLString(&LUA_Value9, L, 1, 0);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  LUA_Value9;
  {
    i = 2;
    while (1)
    {
      if (!(i <= n))
        break;
      const char *LUA_Value12;
      LUA_StatusTypeDef LUA_Status13 = LUA_AUX_CheckLString(&LUA_Value12, L, i, 0);
      if (LUA_Status13 != 0)
      {
        return LUA_Status13;
      }
      LUA_Value12;
      LUA_Continue11:
      {
        i++;
      }

    }

  }
  {
    i = 1;
    while (1)
    {
      if (!(i < n))
        break;
      const char *LUA_Value15;
      LUA_StatusTypeDef LUA_Status16 = LUA_ToLString(&LUA_Value15, L, i, 0);
      if (LUA_Status16 != 0)
      {
        return LUA_Status16;
      }
      LUA_StatusTypeDef LUA_Status17 = LUA_Warning(L, LUA_Value15, 1);
      if (LUA_Status17 != 0)
      {
        return LUA_Status17;
      }
      LUA_Continue14:
      {
        i++;
      }

    }

  }
  const char *LUA_Value18;
  LUA_StatusTypeDef LUA_Status19 = LUA_ToLString(&LUA_Value18, L, n, 0);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  LUA_StatusTypeDef LUA_Status20 = LUA_Warning(L, LUA_Value18, 0);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static const char *LUA_PRIVATE_BASELIB_B_str2int(const char *s, unsigned base, LUA_IntegerTypeDef *pn)
{
  LUA_UnsignedTypeDef n = 0;
  int neg = 0;
  s += strspn(s, " \f\n\r\t\v");
  if ((*s) == '-')
  {
    {
      s++;
      neg = 1;
    }
  }
  else
  {
    if ((*s) == '+')
    {
      s++;
    }
  }
  if (!isalnum((unsigned char) (*s)))
  {
    return 0;
  }
  while (1)
  {
    {
      unsigned digit = (unsigned int) ((isdigit((unsigned char) (*s))) ? ((*s) - '0') : ((toupper((unsigned char) (*s)) - 'A') + 10));
      if (digit >= base)
      {
        return 0;
      }
      n = (n * base) + digit;
      s++;
    }
    LUA_Continue21:
    {
      if (!isalnum((unsigned char) (*s)))
        break;
    }

  }

  s += strspn(s, " \f\n\r\t\v");
  *pn = (LUA_IntegerTypeDef) ((neg) ? (0u - n) : (n));
  return s;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_tonumber(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value22;
  LUA_StatusTypeDef LUA_Status23 = LUA_Type(&LUA_Value22, L, 2);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  if (LUA_Value22 <= 0)
  {
    {
      int LUA_Value24;
      LUA_StatusTypeDef LUA_Status25 = LUA_Type(&LUA_Value24, L, 1);
      if (LUA_Status25 != 0)
      {
        return LUA_Status25;
      }
      if (LUA_Value24 == 3)
      {
        {
          LUA_StatusTypeDef LUA_Status26 = LUA_SetTop(L, 1);
          if (LUA_Status26 != 0)
          {
            return LUA_Status26;
          }
          *pResult = 1;
          return 0;
        }
      }
      else
      {
        {
          size_t l;
          const char *LUA_Value27;
          LUA_StatusTypeDef LUA_Status28 = LUA_ToLString(&LUA_Value27, L, 1, &l);
          if (LUA_Status28 != 0)
          {
            return LUA_Status28;
          }
          const char *s = LUA_Value27;
          int LUA_Value31 = !(!(s != 0));
          if (LUA_Value31)
          {
            size_t LUA_Value29;
            LUA_StatusTypeDef LUA_Status30 = LUA_StringToNumber(&LUA_Value29, L, s);
            if (LUA_Status30 != 0)
            {
              return LUA_Status30;
            }
            LUA_Value31 = !(!(LUA_Value29 == (l + 1)));
          }
          if (LUA_Value31)
          {
            *pResult = 1;
            return 0;
          }
          LUA_StatusTypeDef LUA_Status32 = LUA_AUX_CheckAny(L, 1);
          if (LUA_Status32 != 0)
          {
            return LUA_Status32;
          }
        }
      }
    }
  }
  else
  {
    {
      size_t l;
      const char *s;
      LUA_IntegerTypeDef n = 0;
      LUA_IntegerTypeDef LUA_Value33;
      LUA_StatusTypeDef LUA_Status34 = LUA_AUX_CheckInteger(&LUA_Value33, L, 2);
      if (LUA_Status34 != 0)
      {
        return LUA_Status34;
      }
      LUA_IntegerTypeDef base = LUA_Value33;
      LUA_StatusTypeDef LUA_Status35 = LUA_AUX_CheckType(L, 1, 4);
      if (LUA_Status35 != 0)
      {
        return LUA_Status35;
      }
      const char *LUA_Value36;
      LUA_StatusTypeDef LUA_Status37 = LUA_ToLString(&LUA_Value36, L, 1, &l);
      if (LUA_Status37 != 0)
      {
        return LUA_Status37;
      }
      s = LUA_Value36;
      int LUA_Value39 = !(!__builtin_expect(((2 <= base) && (base <= 36)) != 0, 1));
      if (!LUA_Value39)
      {
        LUA_StatusTypeDef LUA_Status38 = LUA_AUX_ArgError(L, 2, "base out of range");
        if (LUA_Status38 != 0)
        {
          return LUA_Status38;
        }
        LUA_Value39 = !(!0);
      }
      (void) LUA_Value39;
      if (LUA_PRIVATE_BASELIB_B_str2int(s, (unsigned int) base, &n) == (s + l))
      {
        {
          LUA_StatusTypeDef LUA_Status40 = LUA_PushInteger(L, n);
          if (LUA_Status40 != 0)
          {
            return LUA_Status40;
          }
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status41 = LUA_PushNil(L);
  if (LUA_Status41 != 0)
  {
    return LUA_Status41;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_error(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value42;
  LUA_StatusTypeDef LUA_Status43 = LUA_AUX_OptInteger(&LUA_Value42, L, 2, 1);
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  int level = (int) LUA_Value42;
  LUA_StatusTypeDef LUA_Status44 = LUA_SetTop(L, 1);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  int LUA_Value45;
  LUA_StatusTypeDef LUA_Status46 = LUA_Type(&LUA_Value45, L, 1);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  if ((LUA_Value45 == 4) && (level > 0))
  {
    {
      LUA_StatusTypeDef LUA_Status47 = LUA_AUX_Where(L, level);
      if (LUA_Status47 != 0)
      {
        return LUA_Status47;
      }
      LUA_StatusTypeDef LUA_Status48 = LUA_PushValue(L, 1);
      if (LUA_Status48 != 0)
      {
        return LUA_Status48;
      }
      LUA_StatusTypeDef LUA_Status49 = LUA_Concat(L, 2);
      if (LUA_Status49 != 0)
      {
        return LUA_Status49;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status50 = LUA_Error(L);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_getmetatable(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status51 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  int LUA_Value52;
  LUA_StatusTypeDef LUA_Status53 = LUA_GetMetatable(&LUA_Value52, L, 1);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  if (!LUA_Value52)
  {
    {
      LUA_StatusTypeDef LUA_Status54 = LUA_PushNil(L);
      if (LUA_Status54 != 0)
      {
        return LUA_Status54;
      }
      *pResult = 1;
      return 0;
    }
  }
  int LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_AUX_GetMetaField(&LUA_Value55, L, 1, "__metatable");
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  LUA_Value55;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_setmetatable(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value57;
  LUA_StatusTypeDef LUA_Status58 = LUA_Type(&LUA_Value57, L, 2);
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  int t = LUA_Value57;
  LUA_StatusTypeDef LUA_Status59 = LUA_AUX_CheckType(L, 1, 5);
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  int LUA_Value61 = !(!__builtin_expect(((t == 0) || (t == 5)) != 0, 1));
  if (!LUA_Value61)
  {
    LUA_StatusTypeDef LUA_Status60 = LUA_AUX_TypeError(L, 2, "nil or table");
    if (LUA_Status60 != 0)
    {
      return LUA_Status60;
    }
    LUA_Value61 = !(!0);
  }
  (void) LUA_Value61;
  int LUA_Value62;
  LUA_StatusTypeDef LUA_Status63 = LUA_AUX_GetMetaField(&LUA_Value62, L, 1, "__metatable");
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  if (__builtin_expect((LUA_Value62 != 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status64 = LUA_AUX_Error(L, "cannot change a protected metatable");
    if (LUA_Status64 != 0)
    {
      return LUA_Status64;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status65 = LUA_SetTop(L, 2);
  if (LUA_Status65 != 0)
  {
    return LUA_Status65;
  }
  int LUA_Value66;
  LUA_StatusTypeDef LUA_Status67 = LUA_SetMetatable(&LUA_Value66, L, 1);
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  LUA_Value66;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_rawequal(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status68 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  LUA_StatusTypeDef LUA_Status69 = LUA_AUX_CheckAny(L, 2);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  int LUA_Value70;
  LUA_StatusTypeDef LUA_Status71 = LUA_RawEqual(&LUA_Value70, L, 1, 2);
  if (LUA_Status71 != 0)
  {
    return LUA_Status71;
  }
  LUA_StatusTypeDef LUA_Status72 = LUA_PushBoolean(L, LUA_Value70);
  if (LUA_Status72 != 0)
  {
    return LUA_Status72;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_rawlen(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value73;
  LUA_StatusTypeDef LUA_Status74 = LUA_Type(&LUA_Value73, L, 1);
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  int t = LUA_Value73;
  int LUA_Value76 = !(!__builtin_expect(((t == 5) || (t == 4)) != 0, 1));
  if (!LUA_Value76)
  {
    LUA_StatusTypeDef LUA_Status75 = LUA_AUX_TypeError(L, 1, "table or string");
    if (LUA_Status75 != 0)
    {
      return LUA_Status75;
    }
    LUA_Value76 = !(!0);
  }
  (void) LUA_Value76;
  LUA_UnsignedTypeDef LUA_Value77;
  LUA_StatusTypeDef LUA_Status78 = LUA_Rawlen(&LUA_Value77, L, 1);
  if (LUA_Status78 != 0)
  {
    return LUA_Status78;
  }
  LUA_StatusTypeDef LUA_Status79 = LUA_PushInteger(L, (LUA_IntegerTypeDef) LUA_Value77);
  if (LUA_Status79 != 0)
  {
    return LUA_Status79;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_rawget(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status80 = LUA_AUX_CheckType(L, 1, 5);
  if (LUA_Status80 != 0)
  {
    return LUA_Status80;
  }
  LUA_StatusTypeDef LUA_Status81 = LUA_AUX_CheckAny(L, 2);
  if (LUA_Status81 != 0)
  {
    return LUA_Status81;
  }
  LUA_StatusTypeDef LUA_Status82 = LUA_SetTop(L, 2);
  if (LUA_Status82 != 0)
  {
    return LUA_Status82;
  }
  int LUA_Value83;
  LUA_StatusTypeDef LUA_Status84 = LUA_RawGet(&LUA_Value83, L, 1);
  if (LUA_Status84 != 0)
  {
    return LUA_Status84;
  }
  LUA_Value83;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_rawset(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status85 = LUA_AUX_CheckType(L, 1, 5);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  LUA_StatusTypeDef LUA_Status86 = LUA_AUX_CheckAny(L, 2);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  LUA_StatusTypeDef LUA_Status87 = LUA_AUX_CheckAny(L, 3);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  LUA_StatusTypeDef LUA_Status88 = LUA_SetTop(L, 3);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  LUA_StatusTypeDef LUA_Status89 = LUA_RawSet(L, 1);
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Pushmode(int *pResult, LUA_StateTypeDef *L, int oldmode)
{
  if (oldmode == (-1))
  {
    LUA_StatusTypeDef LUA_Status90 = LUA_PushNil(L);
    if (LUA_Status90 != 0)
    {
      return LUA_Status90;
    }
  }
  else
  {
    const char *LUA_Value91;
    LUA_StatusTypeDef LUA_Status92 = LUA_PushString(&LUA_Value91, L, (oldmode == 8) ? ("incremental") : ("generational"));
    if (LUA_Status92 != 0)
    {
      return LUA_Status92;
    }
    LUA_Value91;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_collectgarbage(int *pResult, LUA_StateTypeDef *L)
{
  static const char * const opts[] = {"stop", "restart", "collect", "count", "step", "isrunning", "generational", "incremental", "param", 0};
  static const char optsnum[] = {0, 1, 2, 3, 5, 6, 7, 8, 9};
  int LUA_Value93;
  LUA_StatusTypeDef LUA_Status94 = LUA_AUX_CheckOption(&LUA_Value93, L, 1, "collect", opts);
  if (LUA_Status94 != 0)
  {
    return LUA_Status94;
  }
  int o = optsnum[LUA_Value93];
  switch (o)
  {
    {
      case 3:
        ;
      {
        int LUA_Value95;
        LUA_StatusTypeDef LUA_Status96 = LUA_GC(&LUA_Value95, L, o);
        if (LUA_Status96 != 0)
        {
          return LUA_Status96;
        }
        int k = LUA_Value95;
        int LUA_Value97;
        LUA_StatusTypeDef LUA_Status98 = LUA_GC(&LUA_Value97, L, 4);
        if (LUA_Status98 != 0)
        {
          return LUA_Status98;
        }
        int b = LUA_Value97;
        {
          if (k == (-1))
          {
            break;
          }
        }
        ;
        LUA_StatusTypeDef LUA_Status99 = LUA_PushNumber(L, ((LUA_NumberTypeDef) k) + (((LUA_NumberTypeDef) b) / 1024));
        if (LUA_Status99 != 0)
        {
          return LUA_Status99;
        }
        *pResult = 1;
        return 0;
      }

      case 5:
        ;
      {
        LUA_IntegerTypeDef LUA_Value100;
        LUA_StatusTypeDef LUA_Status101 = LUA_AUX_OptInteger(&LUA_Value100, L, 2, 0);
        if (LUA_Status101 != 0)
        {
          return LUA_Status101;
        }
        LUA_IntegerTypeDef n = LUA_Value100;
        int LUA_Value102;
        LUA_StatusTypeDef LUA_Status103 = LUA_GC(&LUA_Value102, L, o, (size_t) n);
        if (LUA_Status103 != 0)
        {
          return LUA_Status103;
        }
        int res = LUA_Value102;
        {
          if (res == (-1))
          {
            break;
          }
        }
        ;
        LUA_StatusTypeDef LUA_Status104 = LUA_PushBoolean(L, res);
        if (LUA_Status104 != 0)
        {
          return LUA_Status104;
        }
        *pResult = 1;
        return 0;
      }

      case 6:
        ;
      {
        int LUA_Value105;
        LUA_StatusTypeDef LUA_Status106 = LUA_GC(&LUA_Value105, L, o);
        if (LUA_Status106 != 0)
        {
          return LUA_Status106;
        }
        int res = LUA_Value105;
        {
          if (res == (-1))
          {
            break;
          }
        }
        ;
        LUA_StatusTypeDef LUA_Status107 = LUA_PushBoolean(L, res);
        if (LUA_Status107 != 0)
        {
          return LUA_Status107;
        }
        *pResult = 1;
        return 0;
      }

      case 7:
        ;
      {
        int LUA_Value108;
        LUA_StatusTypeDef LUA_Status109 = LUA_GC(&LUA_Value108, L, o);
        if (LUA_Status109 != 0)
        {
          return LUA_Status109;
        }
        int LUA_Value110;
        LUA_StatusTypeDef LUA_Status111 = LUA_PRIVATE_BASELIB_Pushmode(&LUA_Value110, L, LUA_Value108);
        if (LUA_Status111 != 0)
        {
          return LUA_Status111;
        }
        *pResult = LUA_Value110;
        return 0;
      }

      case 8:
        ;
      {
        int LUA_Value112;
        LUA_StatusTypeDef LUA_Status113 = LUA_GC(&LUA_Value112, L, o);
        if (LUA_Status113 != 0)
        {
          return LUA_Status113;
        }
        int LUA_Value114;
        LUA_StatusTypeDef LUA_Status115 = LUA_PRIVATE_BASELIB_Pushmode(&LUA_Value114, L, LUA_Value112);
        if (LUA_Status115 != 0)
        {
          return LUA_Status115;
        }
        *pResult = LUA_Value114;
        return 0;
      }

      case 9:
        ;
      {
        static const char * const params[] = {"minormul", "majorminor", "minormajor", "pause", "stepmul", "stepsize", 0};
        static const char pnum[] = {0, 1, 2, 3, 4, 5};
        int LUA_Value116;
        LUA_StatusTypeDef LUA_Status117 = LUA_AUX_CheckOption(&LUA_Value116, L, 2, 0, params);
        if (LUA_Status117 != 0)
        {
          return LUA_Status117;
        }
        int p = pnum[LUA_Value116];
        LUA_IntegerTypeDef LUA_Value118;
        LUA_StatusTypeDef LUA_Status119 = LUA_AUX_OptInteger(&LUA_Value118, L, 3, -1);
        if (LUA_Status119 != 0)
        {
          return LUA_Status119;
        }
        LUA_IntegerTypeDef value = LUA_Value118;
        int LUA_Value120;
        LUA_StatusTypeDef LUA_Status121 = LUA_GC(&LUA_Value120, L, o, p, (int) value);
        if (LUA_Status121 != 0)
        {
          return LUA_Status121;
        }
        LUA_StatusTypeDef LUA_Status122 = LUA_PushInteger(L, LUA_Value120);
        if (LUA_Status122 != 0)
        {
          return LUA_Status122;
        }
        *pResult = 1;
        return 0;
      }

      default:
        ;
      {
        int LUA_Value123;
        LUA_StatusTypeDef LUA_Status124 = LUA_GC(&LUA_Value123, L, o);
        if (LUA_Status124 != 0)
        {
          return LUA_Status124;
        }
        int res = LUA_Value123;
        {
          if (res == (-1))
          {
            break;
          }
        }
        ;
        LUA_StatusTypeDef LUA_Status125 = LUA_PushInteger(L, res);
        if (LUA_Status125 != 0)
        {
          return LUA_Status125;
        }
        *pResult = 1;
        return 0;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status126 = LUA_PushNil(L);
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_type(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value127;
  LUA_StatusTypeDef LUA_Status128 = LUA_Type(&LUA_Value127, L, 1);
  if (LUA_Status128 != 0)
  {
    return LUA_Status128;
  }
  int t = LUA_Value127;
  int LUA_Value130 = !(!__builtin_expect((t != (-1)) != 0, 1));
  if (!LUA_Value130)
  {
    LUA_StatusTypeDef LUA_Status129 = LUA_AUX_ArgError(L, 1, "value expected");
    if (LUA_Status129 != 0)
    {
      return LUA_Status129;
    }
    LUA_Value130 = !(!0);
  }
  (void) LUA_Value130;
  const char *LUA_Value131;
  LUA_StatusTypeDef LUA_Status132 = LUA_TypeName(&LUA_Value131, L, t);
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  const char *LUA_Value133;
  LUA_StatusTypeDef LUA_Status134 = LUA_PushString(&LUA_Value133, L, LUA_Value131);
  if (LUA_Status134 != 0)
  {
    return LUA_Status134;
  }
  LUA_Value133;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_next(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status135 = LUA_AUX_CheckType(L, 1, 5);
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  LUA_StatusTypeDef LUA_Status136 = LUA_SetTop(L, 2);
  if (LUA_Status136 != 0)
  {
    return LUA_Status136;
  }
  int LUA_Value137;
  LUA_StatusTypeDef LUA_Status138 = LUA_Next(&LUA_Value137, L, 1);
  if (LUA_Status138 != 0)
  {
    return LUA_Status138;
  }
  if (LUA_Value137)
  {
    *pResult = 2;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status139 = LUA_PushNil(L);
      if (LUA_Status139 != 0)
      {
        return LUA_Status139;
      }
      *pResult = 1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Pairscont(int *pResult, LUA_StateTypeDef *L, int status, LUA_KContextTypeDef k)
{
  (void) L;
  (void) status;
  (void) k;
  *pResult = 4;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_pairs(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status140 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  int LUA_Value141;
  LUA_StatusTypeDef LUA_Status142 = LUA_AUX_GetMetaField(&LUA_Value141, L, 1, "__pairs");
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  if (LUA_Value141 == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status143 = LUA_PushCClosure(L, LUA_PRIVATE_BASELIB_LuaB_next, 0);
      if (LUA_Status143 != 0)
      {
        return LUA_Status143;
      }
      LUA_StatusTypeDef LUA_Status144 = LUA_PushValue(L, 1);
      if (LUA_Status144 != 0)
      {
        return LUA_Status144;
      }
      LUA_StatusTypeDef LUA_Status145 = LUA_PushNil(L);
      if (LUA_Status145 != 0)
      {
        return LUA_Status145;
      }
      LUA_StatusTypeDef LUA_Status146 = LUA_PushNil(L);
      if (LUA_Status146 != 0)
      {
        return LUA_Status146;
      }
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status147 = LUA_PushValue(L, 1);
      if (LUA_Status147 != 0)
      {
        return LUA_Status147;
      }
      LUA_StatusTypeDef LUA_Status148 = LUA_CallK(L, 1, 4, 0, LUA_PRIVATE_BASELIB_Pairscont);
      if (LUA_Status148 != 0)
      {
        return LUA_Status148;
      }
    }
  }
  *pResult = 4;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Ipairsaux(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value149;
  LUA_StatusTypeDef LUA_Status150 = LUA_AUX_CheckInteger(&LUA_Value149, L, 2);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  LUA_IntegerTypeDef i = LUA_Value149;
  i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i) + ((LUA_UnsignedTypeDef) 1));
  LUA_StatusTypeDef LUA_Status151 = LUA_PushInteger(L, i);
  if (LUA_Status151 != 0)
  {
    return LUA_Status151;
  }
  int LUA_Value152;
  LUA_StatusTypeDef LUA_Status153 = LUA_GetI(&LUA_Value152, L, 1, i);
  if (LUA_Status153 != 0)
  {
    return LUA_Status153;
  }
  *pResult = (LUA_Value152 == 0) ? (1) : (2);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_ipairs(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status154 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  LUA_StatusTypeDef LUA_Status155 = LUA_PushCClosure(L, LUA_PRIVATE_BASELIB_Ipairsaux, 0);
  if (LUA_Status155 != 0)
  {
    return LUA_Status155;
  }
  LUA_StatusTypeDef LUA_Status156 = LUA_PushValue(L, 1);
  if (LUA_Status156 != 0)
  {
    return LUA_Status156;
  }
  LUA_StatusTypeDef LUA_Status157 = LUA_PushInteger(L, 0);
  if (LUA_Status157 != 0)
  {
    return LUA_Status157;
  }
  *pResult = 3;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Load_aux(int *pResult, LUA_StateTypeDef *L, int status, int envidx)
{
  if (__builtin_expect((status == 0) != 0, 1))
  {
    {
      if (envidx != 0)
      {
        {
          LUA_StatusTypeDef LUA_Status158 = LUA_PushValue(L, envidx);
          if (LUA_Status158 != 0)
          {
            return LUA_Status158;
          }
          const char *LUA_Value159;
          LUA_StatusTypeDef LUA_Status160 = LUA_SetUpvalue(&LUA_Value159, L, -2, 1);
          if (LUA_Status160 != 0)
          {
            return LUA_Status160;
          }
          if (!LUA_Value159)
          {
            LUA_StatusTypeDef LUA_Status161 = LUA_SetTop(L, (-1) - 1);
            if (LUA_Status161 != 0)
            {
              return LUA_Status161;
            }
          }
        }
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status162 = LUA_PushNil(L);
      if (LUA_Status162 != 0)
      {
        return LUA_Status162;
      }
      LUA_StatusTypeDef LUA_Status163 = LUA_Rotate(L, -2, 1);
      if (LUA_Status163 != 0)
      {
        return LUA_Status163;
      }
      *pResult = 2;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_GetMode(const char **pResult, LUA_StateTypeDef *L, int idx)
{
  const char *LUA_Value164;
  LUA_StatusTypeDef LUA_Status165 = LUA_AUX_OptLString(&LUA_Value164, L, idx, 0, 0);
  if (LUA_Status165 != 0)
  {
    return LUA_Status165;
  }
  const char *mode = LUA_Value164;
  if ((mode != 0) && (strchr(mode, 'B') != 0))
  {
    {
      LUA_StatusTypeDef LUA_Status166 = LUA_AUX_ArgError(L, idx, "invalid mode");
      if (LUA_Status166 != 0)
      {
        return LUA_Status166;
      }
    }
  }
  *pResult = mode;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_loadfile(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value167;
  LUA_StatusTypeDef LUA_Status168 = LUA_AUX_OptLString(&LUA_Value167, L, 1, 0, 0);
  if (LUA_Status168 != 0)
  {
    return LUA_Status168;
  }
  const char *fname = LUA_Value167;
  const char *LUA_Value169;
  LUA_StatusTypeDef LUA_Status170 = LUA_PRIVATE_BASELIB_GetMode(&LUA_Value169, L, 2);
  if (LUA_Status170 != 0)
  {
    return LUA_Status170;
  }
  const char *mode = LUA_Value169;
  int LUA_Value171;
  LUA_StatusTypeDef LUA_Status172 = LUA_Type(&LUA_Value171, L, 3);
  if (LUA_Status172 != 0)
  {
    return LUA_Status172;
  }
  int env = (!(LUA_Value171 == (-1))) ? (3) : (0);
  int LUA_Value173;
  LUA_StatusTypeDef LUA_Status174 = LUA_AUX_LoadFileX(&LUA_Value173, L, fname, mode);
  if (LUA_Status174 != 0)
  {
    return LUA_Status174;
  }
  int status = LUA_Value173;
  int LUA_Value175;
  LUA_StatusTypeDef LUA_Status176 = LUA_PRIVATE_BASELIB_Load_aux(&LUA_Value175, L, status, env);
  if (LUA_Status176 != 0)
  {
    return LUA_Status176;
  }
  *pResult = LUA_Value175;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Generic_reader(const char **pResult, LUA_StateTypeDef *L, void *ud, size_t *size)
{
  int *firstcall = (int *) ud;
  LUA_StatusTypeDef LUA_Status177 = LUA_AUX_CheckStack(L, 2, "too many nested functions");
  if (LUA_Status177 != 0)
  {
    return LUA_Status177;
  }
  if (*firstcall)
  {
    *firstcall = 0;
  }
  else
  {
    LUA_StatusTypeDef LUA_Status178 = LUA_SetTop(L, (-1) - 1);
    if (LUA_Status178 != 0)
    {
      return LUA_Status178;
    }
  }
  LUA_StatusTypeDef LUA_Status179 = LUA_PushValue(L, 1);
  if (LUA_Status179 != 0)
  {
    return LUA_Status179;
  }
  LUA_StatusTypeDef LUA_Status180 = LUA_CallK(L, 0, 1, 0, 0);
  if (LUA_Status180 != 0)
  {
    return LUA_Status180;
  }
  int LUA_Value181;
  LUA_StatusTypeDef LUA_Status182 = LUA_Type(&LUA_Value181, L, -1);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  if (LUA_Value181 == 0)
  {
    {
      *size = 0;
      *pResult = 0;
      return 0;
    }
  }
  else
  {
    int LUA_Value183;
    LUA_StatusTypeDef LUA_Status184 = LUA_IsString(&LUA_Value183, L, -1);
    if (LUA_Status184 != 0)
    {
      return LUA_Status184;
    }
    if (__builtin_expect((!LUA_Value183) != 0, 0))
    {
      LUA_StatusTypeDef LUA_Status185 = LUA_AUX_Error(L, "reader function must return a string");
      if (LUA_Status185 != 0)
      {
        return LUA_Status185;
      }
    }
  }
  const char *LUA_Value186;
  LUA_StatusTypeDef LUA_Status187 = LUA_ToLString(&LUA_Value186, L, -1, size);
  if (LUA_Status187 != 0)
  {
    return LUA_Status187;
  }
  *pResult = LUA_Value186;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_load(int *pResult, LUA_StateTypeDef *L)
{
  int status;
  size_t l;
  const char *LUA_Value188;
  LUA_StatusTypeDef LUA_Status189 = LUA_ToLString(&LUA_Value188, L, 1, &l);
  if (LUA_Status189 != 0)
  {
    return LUA_Status189;
  }
  const char *s = LUA_Value188;
  const char *LUA_Value190;
  LUA_StatusTypeDef LUA_Status191 = LUA_PRIVATE_BASELIB_GetMode(&LUA_Value190, L, 3);
  if (LUA_Status191 != 0)
  {
    return LUA_Status191;
  }
  const char *mode = LUA_Value190;
  int LUA_Value192;
  LUA_StatusTypeDef LUA_Status193 = LUA_Type(&LUA_Value192, L, 4);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  int env = (!(LUA_Value192 == (-1))) ? (4) : (0);
  if (s != 0)
  {
    {
      const char *LUA_Value194;
      LUA_StatusTypeDef LUA_Status195 = LUA_AUX_OptLString(&LUA_Value194, L, 2, s, 0);
      if (LUA_Status195 != 0)
      {
        return LUA_Status195;
      }
      const char *chunkname = LUA_Value194;
      int LUA_Value196;
      LUA_StatusTypeDef LUA_Status197 = LUA_AUX_LoadBufferX(&LUA_Value196, L, s, l, chunkname, mode);
      if (LUA_Status197 != 0)
      {
        return LUA_Status197;
      }
      status = LUA_Value196;
    }
  }
  else
  {
    {
      int firstcall = 1;
      const char *LUA_Value198;
      LUA_StatusTypeDef LUA_Status199 = LUA_AUX_OptLString(&LUA_Value198, L, 2, "=(load)", 0);
      if (LUA_Status199 != 0)
      {
        return LUA_Status199;
      }
      const char *chunkname = LUA_Value198;
      LUA_StatusTypeDef LUA_Status200 = LUA_AUX_CheckType(L, 1, 6);
      if (LUA_Status200 != 0)
      {
        return LUA_Status200;
      }
      int LUA_Value201;
      LUA_StatusTypeDef LUA_Status202 = LUA_Load(&LUA_Value201, L, LUA_PRIVATE_BASELIB_Generic_reader, &firstcall, chunkname, mode);
      if (LUA_Status202 != 0)
      {
        return LUA_Status202;
      }
      status = LUA_Value201;
    }
  }
  int LUA_Value203;
  LUA_StatusTypeDef LUA_Status204 = LUA_PRIVATE_BASELIB_Load_aux(&LUA_Value203, L, status, env);
  if (LUA_Status204 != 0)
  {
    return LUA_Status204;
  }
  *pResult = LUA_Value203;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Dofilecont(int *pResult, LUA_StateTypeDef *L, int d1, LUA_KContextTypeDef d2)
{
  (void) d1;
  (void) d2;
  int LUA_Value205;
  LUA_StatusTypeDef LUA_Status206 = LUA_GetTop(&LUA_Value205, L);
  if (LUA_Status206 != 0)
  {
    return LUA_Status206;
  }
  *pResult = LUA_Value205 - 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_dofile(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value207;
  LUA_StatusTypeDef LUA_Status208 = LUA_AUX_OptLString(&LUA_Value207, L, 1, 0, 0);
  if (LUA_Status208 != 0)
  {
    return LUA_Status208;
  }
  const char *fname = LUA_Value207;
  LUA_StatusTypeDef LUA_Status209 = LUA_SetTop(L, 1);
  if (LUA_Status209 != 0)
  {
    return LUA_Status209;
  }
  int LUA_Value210;
  LUA_StatusTypeDef LUA_Status211 = LUA_AUX_LoadFileX(&LUA_Value210, L, fname, "bt");
  if (LUA_Status211 != 0)
  {
    return LUA_Status211;
  }
  if (__builtin_expect((LUA_Value210 != 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status212 = LUA_Error(L);
    if (LUA_Status212 != 0)
    {
      return LUA_Status212;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status213 = LUA_CallK(L, 0, -1, 0, LUA_PRIVATE_BASELIB_Dofilecont);
  if (LUA_Status213 != 0)
  {
    return LUA_Status213;
  }
  int LUA_Value214;
  LUA_StatusTypeDef LUA_Status215 = LUA_PRIVATE_BASELIB_Dofilecont(&LUA_Value214, L, 0, 0);
  if (LUA_Status215 != 0)
  {
    return LUA_Status215;
  }
  *pResult = LUA_Value214;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_assert(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value216;
  LUA_StatusTypeDef LUA_Status217 = LUA_ToBoolean(&LUA_Value216, L, 1);
  if (LUA_Status217 != 0)
  {
    return LUA_Status217;
  }
  if (__builtin_expect(LUA_Value216 != 0, 1))
  {
    int LUA_Value218;
    LUA_StatusTypeDef LUA_Status219 = LUA_GetTop(&LUA_Value218, L);
    if (LUA_Status219 != 0)
    {
      return LUA_Status219;
    }
    *pResult = LUA_Value218;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status220 = LUA_AUX_CheckAny(L, 1);
      if (LUA_Status220 != 0)
      {
        return LUA_Status220;
      }
      LUA_StatusTypeDef LUA_Status221 = LUA_Rotate(L, 1, -1);
      if (LUA_Status221 != 0)
      {
        return LUA_Status221;
      }
      0;
      LUA_StatusTypeDef LUA_Status222 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status222 != 0)
      {
        return LUA_Status222;
      }
      const char *LUA_Value223;
      LUA_StatusTypeDef LUA_Status224 = LUA_PushString(&LUA_Value223, L, "assertion failed!");
      if (LUA_Status224 != 0)
      {
        return LUA_Status224;
      }
      LUA_Value223;
      LUA_StatusTypeDef LUA_Status225 = LUA_SetTop(L, 1);
      if (LUA_Status225 != 0)
      {
        return LUA_Status225;
      }
      int LUA_Value226;
      LUA_StatusTypeDef LUA_Status227 = LUA_PRIVATE_BASELIB_LuaB_error(&LUA_Value226, L);
      if (LUA_Status227 != 0)
      {
        return LUA_Status227;
      }
      *pResult = LUA_Value226;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_select(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value228;
  LUA_StatusTypeDef LUA_Status229 = LUA_GetTop(&LUA_Value228, L);
  if (LUA_Status229 != 0)
  {
    return LUA_Status229;
  }
  int n = LUA_Value228;
  int LUA_Value230;
  LUA_StatusTypeDef LUA_Status231 = LUA_Type(&LUA_Value230, L, 1);
  if (LUA_Status231 != 0)
  {
    return LUA_Status231;
  }
  int LUA_Value234 = !(!(LUA_Value230 == 4));
  if (LUA_Value234)
  {
    const char *LUA_Value232;
    LUA_StatusTypeDef LUA_Status233 = LUA_ToLString(&LUA_Value232, L, 1, 0);
    if (LUA_Status233 != 0)
    {
      return LUA_Status233;
    }
    LUA_Value234 = !(!((*LUA_Value232) == '#'));
  }
  if (LUA_Value234)
  {
    {
      LUA_StatusTypeDef LUA_Status235 = LUA_PushInteger(L, n - 1);
      if (LUA_Status235 != 0)
      {
        return LUA_Status235;
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef LUA_Value236;
      LUA_StatusTypeDef LUA_Status237 = LUA_AUX_CheckInteger(&LUA_Value236, L, 1);
      if (LUA_Status237 != 0)
      {
        return LUA_Status237;
      }
      LUA_IntegerTypeDef i = LUA_Value236;
      if (i < 0)
      {
        i = n + i;
      }
      else
      {
        if (i > n)
        {
          i = n;
        }
      }
      int LUA_Value239 = !(!__builtin_expect((1 <= i) != 0, 1));
      if (!LUA_Value239)
      {
        LUA_StatusTypeDef LUA_Status238 = LUA_AUX_ArgError(L, 1, "index out of range");
        if (LUA_Status238 != 0)
        {
          return LUA_Status238;
        }
        LUA_Value239 = !(!0);
      }
      (void) LUA_Value239;
      *pResult = n - ((int) i);
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_Finishpcall(int *pResult, LUA_StateTypeDef *L, int status, LUA_KContextTypeDef extra)
{
  if (__builtin_expect(((status != 0) && (status != 1)) != 0, 0))
  {
    {
      LUA_StatusTypeDef LUA_Status240 = LUA_PushBoolean(L, 0);
      if (LUA_Status240 != 0)
      {
        return LUA_Status240;
      }
      LUA_StatusTypeDef LUA_Status241 = LUA_PushValue(L, -2);
      if (LUA_Status241 != 0)
      {
        return LUA_Status241;
      }
      *pResult = 2;
      return 0;
    }
  }
  else
  {
    int LUA_Value242;
    LUA_StatusTypeDef LUA_Status243 = LUA_GetTop(&LUA_Value242, L);
    if (LUA_Status243 != 0)
    {
      return LUA_Status243;
    }
    *pResult = LUA_Value242 - ((int) extra);
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_pcall(int *pResult, LUA_StateTypeDef *L)
{
  int status;
  LUA_StatusTypeDef LUA_Status244 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status244 != 0)
  {
    return LUA_Status244;
  }
  LUA_StatusTypeDef LUA_Status245 = LUA_PushBoolean(L, 1);
  if (LUA_Status245 != 0)
  {
    return LUA_Status245;
  }
  LUA_StatusTypeDef LUA_Status246 = LUA_Rotate(L, 1, 1);
  if (LUA_Status246 != 0)
  {
    return LUA_Status246;
  }
  int LUA_Value247;
  LUA_StatusTypeDef LUA_Status248 = LUA_GetTop(&LUA_Value247, L);
  if (LUA_Status248 != 0)
  {
    return LUA_Status248;
  }
  int LUA_Value249;
  LUA_StatusTypeDef LUA_Status250 = LUA_PCallK(&LUA_Value249, L, LUA_Value247 - 2, -1, 0, 0, LUA_PRIVATE_BASELIB_Finishpcall);
  if (LUA_Status250 != 0)
  {
    return LUA_Status250;
  }
  status = LUA_Value249;
  int LUA_Value251;
  LUA_StatusTypeDef LUA_Status252 = LUA_PRIVATE_BASELIB_Finishpcall(&LUA_Value251, L, status, 0);
  if (LUA_Status252 != 0)
  {
    return LUA_Status252;
  }
  *pResult = LUA_Value251;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_xpcall(int *pResult, LUA_StateTypeDef *L)
{
  int status;
  int LUA_Value253;
  LUA_StatusTypeDef LUA_Status254 = LUA_GetTop(&LUA_Value253, L);
  if (LUA_Status254 != 0)
  {
    return LUA_Status254;
  }
  int n = LUA_Value253;
  LUA_StatusTypeDef LUA_Status255 = LUA_AUX_CheckType(L, 2, 6);
  if (LUA_Status255 != 0)
  {
    return LUA_Status255;
  }
  LUA_StatusTypeDef LUA_Status256 = LUA_PushBoolean(L, 1);
  if (LUA_Status256 != 0)
  {
    return LUA_Status256;
  }
  LUA_StatusTypeDef LUA_Status257 = LUA_PushValue(L, 1);
  if (LUA_Status257 != 0)
  {
    return LUA_Status257;
  }
  LUA_StatusTypeDef LUA_Status258 = LUA_Rotate(L, 3, 2);
  if (LUA_Status258 != 0)
  {
    return LUA_Status258;
  }
  int LUA_Value259;
  LUA_StatusTypeDef LUA_Status260 = LUA_PCallK(&LUA_Value259, L, n - 2, -1, 2, 2, LUA_PRIVATE_BASELIB_Finishpcall);
  if (LUA_Status260 != 0)
  {
    return LUA_Status260;
  }
  status = LUA_Value259;
  int LUA_Value261;
  LUA_StatusTypeDef LUA_Status262 = LUA_PRIVATE_BASELIB_Finishpcall(&LUA_Value261, L, status, 2);
  if (LUA_Status262 != 0)
  {
    return LUA_Status262;
  }
  *pResult = LUA_Value261;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_BASELIB_LuaB_tostring(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status263 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status263 != 0)
  {
    return LUA_Status263;
  }
  const char *LUA_Value264;
  LUA_StatusTypeDef LUA_Status265 = LUA_AUX_ToLString(&LUA_Value264, L, 1, 0);
  if (LUA_Status265 != 0)
  {
    return LUA_Status265;
  }
  LUA_Value264;
  *pResult = 1;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef base_funcs[] = {{"assert", LUA_PRIVATE_BASELIB_LuaB_assert}, {"collectgarbage", LUA_PRIVATE_BASELIB_LuaB_collectgarbage}, {"dofile", LUA_PRIVATE_BASELIB_LuaB_dofile}, {"error", LUA_PRIVATE_BASELIB_LuaB_error}, {"getmetatable", LUA_PRIVATE_BASELIB_LuaB_getmetatable}, {"ipairs", LUA_PRIVATE_BASELIB_LuaB_ipairs}, {"loadfile", LUA_PRIVATE_BASELIB_LuaB_loadfile}, {"load", LUA_PRIVATE_BASELIB_LuaB_load}, {"next", LUA_PRIVATE_BASELIB_LuaB_next}, {"pairs", LUA_PRIVATE_BASELIB_LuaB_pairs}, {"pcall", LUA_PRIVATE_BASELIB_LuaB_pcall}, {"print", LUA_PRIVATE_BASELIB_LuaB_print}, {"warn", LUA_PRIVATE_BASELIB_LuaB_warn}, {"rawequal", LUA_PRIVATE_BASELIB_LuaB_rawequal}, {"rawlen", LUA_PRIVATE_BASELIB_LuaB_rawlen}, {"rawget", LUA_PRIVATE_BASELIB_LuaB_rawget}, {"rawset", LUA_PRIVATE_BASELIB_LuaB_rawset}, {"select", LUA_PRIVATE_BASELIB_LuaB_select}, {"setmetatable", LUA_PRIVATE_BASELIB_LuaB_setmetatable}, {"tonumber", LUA_PRIVATE_BASELIB_LuaB_tonumber}, {"tostring", LUA_PRIVATE_BASELIB_LuaB_tostring}, {"type", LUA_PRIVATE_BASELIB_LuaB_type}, {"xpcall", LUA_PRIVATE_BASELIB_LuaB_xpcall}, {"_G", 0}, {"_VERSION", 0}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenBase(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value266;
  LUA_StatusTypeDef LUA_Status267 = LUA_RawGetI(&LUA_Value266, L, -((2147483647 / 2) + 1000), 2);
  if (LUA_Status267 != 0)
  {
    return LUA_Status267;
  }
  (void) LUA_Value266;
  LUA_StatusTypeDef LUA_Status268 = LUA_AUX_SetFunctions(L, base_funcs, 0);
  if (LUA_Status268 != 0)
  {
    return LUA_Status268;
  }
  LUA_StatusTypeDef LUA_Status269 = LUA_PushValue(L, -1);
  if (LUA_Status269 != 0)
  {
    return LUA_Status269;
  }
  LUA_StatusTypeDef LUA_Status270 = LUA_SetField(L, -2, "_G");
  if (LUA_Status270 != 0)
  {
    return LUA_Status270;
  }
  const char *LUA_Value271;
  LUA_StatusTypeDef LUA_Status272 = LUA_PushString(&LUA_Value271, L, "Lua 5.5");
  if (LUA_Status272 != 0)
  {
    return LUA_Status272;
  }
  LUA_Value271;
  LUA_StatusTypeDef LUA_Status273 = LUA_SetField(L, -2, "_VERSION");
  if (LUA_Status273 != 0)
  {
    return LUA_Status273;
  }
  *pResult = 1;
  return 0;
  return 0;
}

