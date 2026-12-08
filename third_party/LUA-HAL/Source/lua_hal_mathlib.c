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
static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_abs(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_IsInteger(&LUA_Value1, L, 1);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  if (LUA_Value1)
  {
    {
      LUA_IntegerTypeDef LUA_Value3;
      LUA_StatusTypeDef LUA_Status4 = LUA_ToIntegerX(&LUA_Value3, L, 1, 0);
      if (LUA_Status4 != 0)
      {
        return LUA_Status4;
      }
      LUA_IntegerTypeDef n = LUA_Value3;
      if (n < 0)
      {
        n = (LUA_IntegerTypeDef) (0u - ((LUA_UnsignedTypeDef) n));
      }
      LUA_StatusTypeDef LUA_Status5 = LUA_PushInteger(L, n);
      if (LUA_Status5 != 0)
      {
        return LUA_Status5;
      }
    }
  }
  else
  {
    LUA_NumberTypeDef LUA_Value6;
    LUA_StatusTypeDef LUA_Status7 = LUA_AUX_CheckNumber(&LUA_Value6, L, 1);
    if (LUA_Status7 != 0)
    {
      return LUA_Status7;
    }
    LUA_StatusTypeDef LUA_Status8 = LUA_PushNumber(L, fabs(LUA_Value6));
    if (LUA_Status8 != 0)
    {
      return LUA_Status8;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_sin(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_AUX_CheckNumber(&LUA_Value9, L, 1);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  LUA_StatusTypeDef LUA_Status11 = LUA_PushNumber(L, sin(LUA_Value9));
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_cos(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value12;
  LUA_StatusTypeDef LUA_Status13 = LUA_AUX_CheckNumber(&LUA_Value12, L, 1);
  if (LUA_Status13 != 0)
  {
    return LUA_Status13;
  }
  LUA_StatusTypeDef LUA_Status14 = LUA_PushNumber(L, cos(LUA_Value12));
  if (LUA_Status14 != 0)
  {
    return LUA_Status14;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_tan(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value15;
  LUA_StatusTypeDef LUA_Status16 = LUA_AUX_CheckNumber(&LUA_Value15, L, 1);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  LUA_StatusTypeDef LUA_Status17 = LUA_PushNumber(L, tan(LUA_Value15));
  if (LUA_Status17 != 0)
  {
    return LUA_Status17;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_asin(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value18;
  LUA_StatusTypeDef LUA_Status19 = LUA_AUX_CheckNumber(&LUA_Value18, L, 1);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  LUA_StatusTypeDef LUA_Status20 = LUA_PushNumber(L, asin(LUA_Value18));
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_acos(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_AUX_CheckNumber(&LUA_Value21, L, 1);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  LUA_StatusTypeDef LUA_Status23 = LUA_PushNumber(L, acos(LUA_Value21));
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_atan(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_AUX_CheckNumber(&LUA_Value24, L, 1);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  LUA_NumberTypeDef y = LUA_Value24;
  LUA_NumberTypeDef LUA_Value26;
  LUA_StatusTypeDef LUA_Status27 = LUA_AUX_OptNumber(&LUA_Value26, L, 2, 1);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  LUA_NumberTypeDef x = LUA_Value26;
  LUA_StatusTypeDef LUA_Status28 = LUA_PushNumber(L, atan2(y, x));
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_toint(int *pResult, LUA_StateTypeDef *L)
{
  int valid;
  LUA_IntegerTypeDef LUA_Value29;
  LUA_StatusTypeDef LUA_Status30 = LUA_ToIntegerX(&LUA_Value29, L, 1, &valid);
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  LUA_IntegerTypeDef n = LUA_Value29;
  if (__builtin_expect(valid != 0, 1))
  {
    LUA_StatusTypeDef LUA_Status31 = LUA_PushInteger(L, n);
    if (LUA_Status31 != 0)
    {
      return LUA_Status31;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status32 = LUA_AUX_CheckAny(L, 1);
      if (LUA_Status32 != 0)
      {
        return LUA_Status32;
      }
      LUA_StatusTypeDef LUA_Status33 = LUA_PushNil(L);
      if (LUA_Status33 != 0)
      {
        return LUA_Status33;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Pushnumint(LUA_StateTypeDef *L, LUA_NumberTypeDef d)
{
  LUA_IntegerTypeDef n;
  int LUA_Value34 = !(!((d >= ((double) LLONG_MIN)) && (d < (-((double) LLONG_MIN)))));
  if (LUA_Value34)
  {
    *(&n) = (long long) d;
    LUA_Value34 = !(!1);
  }
  if (LUA_Value34)
  {
    LUA_StatusTypeDef LUA_Status35 = LUA_PushInteger(L, n);
    if (LUA_Status35 != 0)
    {
      return LUA_Status35;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status36 = LUA_PushNumber(L, d);
    if (LUA_Status36 != 0)
    {
      return LUA_Status36;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_floor(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_IsInteger(&LUA_Value37, L, 1);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  if (LUA_Value37)
  {
    LUA_StatusTypeDef LUA_Status39 = LUA_SetTop(L, 1);
    if (LUA_Status39 != 0)
    {
      return LUA_Status39;
    }
  }
  else
  {
    {
      LUA_NumberTypeDef LUA_Value40;
      LUA_StatusTypeDef LUA_Status41 = LUA_AUX_CheckNumber(&LUA_Value40, L, 1);
      if (LUA_Status41 != 0)
      {
        return LUA_Status41;
      }
      LUA_NumberTypeDef d = floor(LUA_Value40);
      LUA_StatusTypeDef LUA_Status42 = LUA_PRIVATE_MATHLIB_Pushnumint(L, d);
      if (LUA_Status42 != 0)
      {
        return LUA_Status42;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_ceil(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_IsInteger(&LUA_Value43, L, 1);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  if (LUA_Value43)
  {
    LUA_StatusTypeDef LUA_Status45 = LUA_SetTop(L, 1);
    if (LUA_Status45 != 0)
    {
      return LUA_Status45;
    }
  }
  else
  {
    {
      LUA_NumberTypeDef LUA_Value46;
      LUA_StatusTypeDef LUA_Status47 = LUA_AUX_CheckNumber(&LUA_Value46, L, 1);
      if (LUA_Status47 != 0)
      {
        return LUA_Status47;
      }
      LUA_NumberTypeDef d = ceil(LUA_Value46);
      LUA_StatusTypeDef LUA_Status48 = LUA_PRIVATE_MATHLIB_Pushnumint(L, d);
      if (LUA_Status48 != 0)
      {
        return LUA_Status48;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_fmod(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_IsInteger(&LUA_Value49, L, 1);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  int LUA_Value53 = !(!LUA_Value49);
  if (LUA_Value53)
  {
    int LUA_Value51;
    LUA_StatusTypeDef LUA_Status52 = LUA_IsInteger(&LUA_Value51, L, 2);
    if (LUA_Status52 != 0)
    {
      return LUA_Status52;
    }
    LUA_Value53 = !(!LUA_Value51);
  }
  if (LUA_Value53)
  {
    {
      LUA_IntegerTypeDef LUA_Value54;
      LUA_StatusTypeDef LUA_Status55 = LUA_ToIntegerX(&LUA_Value54, L, 2, 0);
      if (LUA_Status55 != 0)
      {
        return LUA_Status55;
      }
      LUA_IntegerTypeDef d = LUA_Value54;
      if ((((LUA_UnsignedTypeDef) d) + 1u) <= 1u)
      {
        {
          int LUA_Value57 = !(!__builtin_expect((d != 0) != 0, 1));
          if (!LUA_Value57)
          {
            LUA_StatusTypeDef LUA_Status56 = LUA_AUX_ArgError(L, 2, "zero");
            if (LUA_Status56 != 0)
            {
              return LUA_Status56;
            }
            LUA_Value57 = !(!0);
          }
          (void) LUA_Value57;
          LUA_StatusTypeDef LUA_Status58 = LUA_PushInteger(L, 0);
          if (LUA_Status58 != 0)
          {
            return LUA_Status58;
          }
        }
      }
      else
      {
        LUA_IntegerTypeDef LUA_Value59;
        LUA_StatusTypeDef LUA_Status60 = LUA_ToIntegerX(&LUA_Value59, L, 1, 0);
        if (LUA_Status60 != 0)
        {
          return LUA_Status60;
        }
        LUA_StatusTypeDef LUA_Status61 = LUA_PushInteger(L, LUA_Value59 % d);
        if (LUA_Status61 != 0)
        {
          return LUA_Status61;
        }
      }
    }
  }
  else
  {
    LUA_NumberTypeDef LUA_Value62;
    LUA_StatusTypeDef LUA_Status63 = LUA_AUX_CheckNumber(&LUA_Value62, L, 1);
    if (LUA_Status63 != 0)
    {
      return LUA_Status63;
    }
    LUA_NumberTypeDef LUA_Value64;
    LUA_StatusTypeDef LUA_Status65 = LUA_AUX_CheckNumber(&LUA_Value64, L, 2);
    if (LUA_Status65 != 0)
    {
      return LUA_Status65;
    }
    LUA_StatusTypeDef LUA_Status66 = LUA_PushNumber(L, fmod(LUA_Value62, LUA_Value64));
    if (LUA_Status66 != 0)
    {
      return LUA_Status66;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_modf(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value67;
  LUA_StatusTypeDef LUA_Status68 = LUA_IsInteger(&LUA_Value67, L, 1);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  if (LUA_Value67)
  {
    {
      LUA_StatusTypeDef LUA_Status69 = LUA_SetTop(L, 1);
      if (LUA_Status69 != 0)
      {
        return LUA_Status69;
      }
      LUA_StatusTypeDef LUA_Status70 = LUA_PushNumber(L, 0);
      if (LUA_Status70 != 0)
      {
        return LUA_Status70;
      }
    }
  }
  else
  {
    {
      LUA_NumberTypeDef LUA_Value71;
      LUA_StatusTypeDef LUA_Status72 = LUA_AUX_CheckNumber(&LUA_Value71, L, 1);
      if (LUA_Status72 != 0)
      {
        return LUA_Status72;
      }
      LUA_NumberTypeDef n = LUA_Value71;
      LUA_NumberTypeDef ip = (n < 0) ? (ceil(n)) : (floor(n));
      LUA_StatusTypeDef LUA_Status73 = LUA_PRIVATE_MATHLIB_Pushnumint(L, ip);
      if (LUA_Status73 != 0)
      {
        return LUA_Status73;
      }
      LUA_StatusTypeDef LUA_Status74 = LUA_PushNumber(L, (n == ip) ? (0.0) : (n - ip));
      if (LUA_Status74 != 0)
      {
        return LUA_Status74;
      }
    }
  }
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_sqrt(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value75;
  LUA_StatusTypeDef LUA_Status76 = LUA_AUX_CheckNumber(&LUA_Value75, L, 1);
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  LUA_StatusTypeDef LUA_Status77 = LUA_PushNumber(L, sqrt(LUA_Value75));
  if (LUA_Status77 != 0)
  {
    return LUA_Status77;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_ult(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value78;
  LUA_StatusTypeDef LUA_Status79 = LUA_AUX_CheckInteger(&LUA_Value78, L, 1);
  if (LUA_Status79 != 0)
  {
    return LUA_Status79;
  }
  LUA_IntegerTypeDef a = LUA_Value78;
  LUA_IntegerTypeDef LUA_Value80;
  LUA_StatusTypeDef LUA_Status81 = LUA_AUX_CheckInteger(&LUA_Value80, L, 2);
  if (LUA_Status81 != 0)
  {
    return LUA_Status81;
  }
  LUA_IntegerTypeDef b = LUA_Value80;
  LUA_StatusTypeDef LUA_Status82 = LUA_PushBoolean(L, ((LUA_UnsignedTypeDef) a) < ((LUA_UnsignedTypeDef) b));
  if (LUA_Status82 != 0)
  {
    return LUA_Status82;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_log(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value83;
  LUA_StatusTypeDef LUA_Status84 = LUA_AUX_CheckNumber(&LUA_Value83, L, 1);
  if (LUA_Status84 != 0)
  {
    return LUA_Status84;
  }
  LUA_NumberTypeDef x = LUA_Value83;
  LUA_NumberTypeDef res;
  int LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_Type(&LUA_Value85, L, 2);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  if (LUA_Value85 <= 0)
  {
    res = log(x);
  }
  else
  {
    {
      LUA_NumberTypeDef LUA_Value87;
      LUA_StatusTypeDef LUA_Status88 = LUA_AUX_CheckNumber(&LUA_Value87, L, 2);
      if (LUA_Status88 != 0)
      {
        return LUA_Status88;
      }
      LUA_NumberTypeDef base = LUA_Value87;
      if (base == 2.0)
      {
        res = log2(x);
      }
      else
      {
        if (base == 10.0)
        {
          res = log10(x);
        }
        else
        {
          res = log(x) / log(base);
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status89 = LUA_PushNumber(L, res);
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_exp(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value90;
  LUA_StatusTypeDef LUA_Status91 = LUA_AUX_CheckNumber(&LUA_Value90, L, 1);
  if (LUA_Status91 != 0)
  {
    return LUA_Status91;
  }
  LUA_StatusTypeDef LUA_Status92 = LUA_PushNumber(L, exp(LUA_Value90));
  if (LUA_Status92 != 0)
  {
    return LUA_Status92;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_deg(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value93;
  LUA_StatusTypeDef LUA_Status94 = LUA_AUX_CheckNumber(&LUA_Value93, L, 1);
  if (LUA_Status94 != 0)
  {
    return LUA_Status94;
  }
  LUA_StatusTypeDef LUA_Status95 = LUA_PushNumber(L, LUA_Value93 * (180.0 / 3.141592653589793238462643383279502884));
  if (LUA_Status95 != 0)
  {
    return LUA_Status95;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_rad(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value96;
  LUA_StatusTypeDef LUA_Status97 = LUA_AUX_CheckNumber(&LUA_Value96, L, 1);
  if (LUA_Status97 != 0)
  {
    return LUA_Status97;
  }
  LUA_StatusTypeDef LUA_Status98 = LUA_PushNumber(L, LUA_Value96 * (3.141592653589793238462643383279502884 / 180.0));
  if (LUA_Status98 != 0)
  {
    return LUA_Status98;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_frexp(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value99;
  LUA_StatusTypeDef LUA_Status100 = LUA_AUX_CheckNumber(&LUA_Value99, L, 1);
  if (LUA_Status100 != 0)
  {
    return LUA_Status100;
  }
  LUA_NumberTypeDef x = LUA_Value99;
  int ep;
  LUA_StatusTypeDef LUA_Status101 = LUA_PushNumber(L, frexp(x, &ep));
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  LUA_StatusTypeDef LUA_Status102 = LUA_PushInteger(L, ep);
  if (LUA_Status102 != 0)
  {
    return LUA_Status102;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_ldexp(int *pResult, LUA_StateTypeDef *L)
{
  LUA_NumberTypeDef LUA_Value103;
  LUA_StatusTypeDef LUA_Status104 = LUA_AUX_CheckNumber(&LUA_Value103, L, 1);
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  LUA_NumberTypeDef x = LUA_Value103;
  LUA_IntegerTypeDef LUA_Value105;
  LUA_StatusTypeDef LUA_Status106 = LUA_AUX_CheckInteger(&LUA_Value105, L, 2);
  if (LUA_Status106 != 0)
  {
    return LUA_Status106;
  }
  int ep = (int) LUA_Value105;
  LUA_StatusTypeDef LUA_Status107 = LUA_PushNumber(L, ldexp(x, ep));
  if (LUA_Status107 != 0)
  {
    return LUA_Status107;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_min(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value108;
  LUA_StatusTypeDef LUA_Status109 = LUA_GetTop(&LUA_Value108, L);
  if (LUA_Status109 != 0)
  {
    return LUA_Status109;
  }
  int n = LUA_Value108;
  int imin = 1;
  int i;
  int LUA_Value111 = !(!__builtin_expect((n >= 1) != 0, 1));
  if (!LUA_Value111)
  {
    LUA_StatusTypeDef LUA_Status110 = LUA_AUX_ArgError(L, 1, "value expected");
    if (LUA_Status110 != 0)
    {
      return LUA_Status110;
    }
    LUA_Value111 = !(!0);
  }
  (void) LUA_Value111;
  {
    i = 2;
    while (1)
    {
      if (!(i <= n))
        break;
      {
        int LUA_Value113;
        LUA_StatusTypeDef LUA_Status114 = LUA_Compare(&LUA_Value113, L, i, imin, 1);
        if (LUA_Status114 != 0)
        {
          return LUA_Status114;
        }
        if (LUA_Value113)
        {
          imin = i;
        }
      }
      LUA_Continue112:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status115 = LUA_PushValue(L, imin);
  if (LUA_Status115 != 0)
  {
    return LUA_Status115;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_max(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value116;
  LUA_StatusTypeDef LUA_Status117 = LUA_GetTop(&LUA_Value116, L);
  if (LUA_Status117 != 0)
  {
    return LUA_Status117;
  }
  int n = LUA_Value116;
  int imax = 1;
  int i;
  int LUA_Value119 = !(!__builtin_expect((n >= 1) != 0, 1));
  if (!LUA_Value119)
  {
    LUA_StatusTypeDef LUA_Status118 = LUA_AUX_ArgError(L, 1, "value expected");
    if (LUA_Status118 != 0)
    {
      return LUA_Status118;
    }
    LUA_Value119 = !(!0);
  }
  (void) LUA_Value119;
  {
    i = 2;
    while (1)
    {
      if (!(i <= n))
        break;
      {
        int LUA_Value121;
        LUA_StatusTypeDef LUA_Status122 = LUA_Compare(&LUA_Value121, L, imax, i, 1);
        if (LUA_Status122 != 0)
        {
          return LUA_Status122;
        }
        if (LUA_Value121)
        {
          imax = i;
        }
      }
      LUA_Continue120:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status123 = LUA_PushValue(L, imax);
  if (LUA_Status123 != 0)
  {
    return LUA_Status123;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_type(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value124;
  LUA_StatusTypeDef LUA_Status125 = LUA_Type(&LUA_Value124, L, 1);
  if (LUA_Status125 != 0)
  {
    return LUA_Status125;
  }
  if (LUA_Value124 == 3)
  {
    int LUA_Value126;
    LUA_StatusTypeDef LUA_Status127 = LUA_IsInteger(&LUA_Value126, L, 1);
    if (LUA_Status127 != 0)
    {
      return LUA_Status127;
    }
    const char *LUA_Value128;
    LUA_StatusTypeDef LUA_Status129 = LUA_PushString(&LUA_Value128, L, (LUA_Value126) ? ("integer") : ("float"));
    if (LUA_Status129 != 0)
    {
      return LUA_Status129;
    }
    LUA_Value128;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status130 = LUA_AUX_CheckAny(L, 1);
      if (LUA_Status130 != 0)
      {
        return LUA_Status130;
      }
      LUA_StatusTypeDef LUA_Status131 = LUA_PushNil(L);
      if (LUA_Status131 != 0)
      {
        return LUA_Status131;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static unsigned long long LUA_PRIVATE_MATHLIB_Rotl(unsigned long long x, int n)
{
  return (x << n) | ((x & 0xffffffffffffffffu) >> (64 - n));
}


static unsigned long long LUA_PRIVATE_MATHLIB_Nextrand(unsigned long long *state)
{
  unsigned long long state0 = state[0];
  unsigned long long state1 = state[1];
  unsigned long long state2 = state[2] ^ state0;
  unsigned long long state3 = state[3] ^ state1;
  unsigned long long res = LUA_PRIVATE_MATHLIB_Rotl(state1 * 5, 7) * 9;
  state[0] = state0 ^ state3;
  state[1] = state1 ^ state2;
  state[2] = state2 ^ (state1 << 17);
  state[3] = LUA_PRIVATE_MATHLIB_Rotl(state3, 45);
  return res;
}


static LUA_NumberTypeDef LUA_PRIVATE_MATHLIB_I2d(unsigned long long x)
{
  long long sx = (long long) ((x & 0xffffffffffffffffu) >> (64 - DBL_MANT_DIG));
  LUA_NumberTypeDef res = ((LUA_NumberTypeDef) sx) * (0.5 / (((unsigned long long) 1) << (DBL_MANT_DIG - 1)));
  if (sx < 0)
  {
    res += 1.0;
  }
  (void) 0;
  return res;
}


typedef struct 
{
  unsigned long long s[4];
} LUA_RanStateTypeDef;
static LUA_UnsignedTypeDef LUA_PRIVATE_MATHLIB_Project(LUA_UnsignedTypeDef ran, LUA_UnsignedTypeDef n, LUA_RanStateTypeDef *state)
{
  LUA_UnsignedTypeDef lim = n;
  int sh;
  {
    sh = 1;
    while (1)
    {
      if (!((lim & (lim + 1)) != 0))
        break;
      lim |= lim >> sh;
      LUA_Continue132:
      {
        sh *= 2;
      }

    }

  }
  {
    while (1)
    {
      if (!((ran &= lim) > n))
        break;
      ran = (LUA_UnsignedTypeDef) (LUA_PRIVATE_MATHLIB_Nextrand(state->s) & 0xffffffffffffffffu);
      LUA_Continue133:
      {
        ;
      }

    }

  }
  return ran;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_random(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef low;
  LUA_IntegerTypeDef up;
  LUA_UnsignedTypeDef p;
  void *LUA_Value134;
  LUA_StatusTypeDef LUA_Status135 = LUA_ToUserdata(&LUA_Value134, L, (-((2147483647 / 2) + 1000)) - 1);
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  LUA_RanStateTypeDef *state = (LUA_RanStateTypeDef *) LUA_Value134;
  unsigned long long rv = LUA_PRIVATE_MATHLIB_Nextrand(state->s);
  int LUA_Value136;
  LUA_StatusTypeDef LUA_Status137 = LUA_GetTop(&LUA_Value136, L);
  if (LUA_Status137 != 0)
  {
    return LUA_Status137;
  }
  switch (LUA_Value136)
  {
    {
      case 0:
        ;
      {
        LUA_StatusTypeDef LUA_Status138 = LUA_PushNumber(L, LUA_PRIVATE_MATHLIB_I2d(rv));
        if (LUA_Status138 != 0)
        {
          return LUA_Status138;
        }
        *pResult = 1;
        return 0;
      }

      case 1:
        ;
      {
        low = 1;
        LUA_IntegerTypeDef LUA_Value139;
        LUA_StatusTypeDef LUA_Status140 = LUA_AUX_CheckInteger(&LUA_Value139, L, 1);
        if (LUA_Status140 != 0)
        {
          return LUA_Status140;
        }
        up = LUA_Value139;
        if (up == 0)
        {
          {
            LUA_StatusTypeDef LUA_Status141 = LUA_PushInteger(L, (LUA_IntegerTypeDef) ((LUA_UnsignedTypeDef) (rv & 0xffffffffffffffffu)));
            if (LUA_Status141 != 0)
            {
              return LUA_Status141;
            }
            *pResult = 1;
            return 0;
          }
        }
        break;
      }

      case 2:
        ;
      {
        LUA_IntegerTypeDef LUA_Value142;
        LUA_StatusTypeDef LUA_Status143 = LUA_AUX_CheckInteger(&LUA_Value142, L, 1);
        if (LUA_Status143 != 0)
        {
          return LUA_Status143;
        }
        low = LUA_Value142;
        LUA_IntegerTypeDef LUA_Value144;
        LUA_StatusTypeDef LUA_Status145 = LUA_AUX_CheckInteger(&LUA_Value144, L, 2);
        if (LUA_Status145 != 0)
        {
          return LUA_Status145;
        }
        up = LUA_Value144;
        break;
      }

      default:
        ;
        LUA_StatusTypeDef LUA_Status146 = LUA_AUX_Error(L, "wrong number of arguments");
        if (LUA_Status146 != 0)
      {
        return LUA_Status146;
      }
        *pResult = 0;
        return 0;

    }
  }

  int LUA_Value148 = !(!__builtin_expect((low <= up) != 0, 1));
  if (!LUA_Value148)
  {
    LUA_StatusTypeDef LUA_Status147 = LUA_AUX_ArgError(L, 1, "interval is empty");
    if (LUA_Status147 != 0)
    {
      return LUA_Status147;
    }
    LUA_Value148 = !(!0);
  }
  (void) LUA_Value148;
  p = LUA_PRIVATE_MATHLIB_Project((LUA_UnsignedTypeDef) (rv & 0xffffffffffffffffu), ((LUA_UnsignedTypeDef) up) - ((LUA_UnsignedTypeDef) low), state);
  LUA_StatusTypeDef LUA_Status149 = LUA_PushInteger(L, (LUA_IntegerTypeDef) (p + ((LUA_UnsignedTypeDef) low)));
  if (LUA_Status149 != 0)
  {
    return LUA_Status149;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Setseed(LUA_StateTypeDef *L, unsigned long long *state, LUA_UnsignedTypeDef n1, LUA_UnsignedTypeDef n2)
{
  int i;
  state[0] = (unsigned long long) n1;
  state[1] = (unsigned long long) 0xff;
  state[2] = (unsigned long long) n2;
  state[3] = (unsigned long long) 0;
  {
    i = 0;
    while (1)
    {
      if (!(i < 16))
        break;
      LUA_PRIVATE_MATHLIB_Nextrand(state);
      LUA_Continue150:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status151 = LUA_PushInteger(L, (LUA_IntegerTypeDef) n1);
  if (LUA_Status151 != 0)
  {
    return LUA_Status151;
  }
  LUA_StatusTypeDef LUA_Status152 = LUA_PushInteger(L, (LUA_IntegerTypeDef) n2);
  if (LUA_Status152 != 0)
  {
    return LUA_Status152;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Math_randomseed(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value153;
  LUA_StatusTypeDef LUA_Status154 = LUA_ToUserdata(&LUA_Value153, L, (-((2147483647 / 2) + 1000)) - 1);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  LUA_RanStateTypeDef *state = (LUA_RanStateTypeDef *) LUA_Value153;
  LUA_UnsignedTypeDef n1;
  LUA_UnsignedTypeDef n2;
  int LUA_Value155;
  LUA_StatusTypeDef LUA_Status156 = LUA_Type(&LUA_Value155, L, 1);
  if (LUA_Status156 != 0)
  {
    return LUA_Status156;
  }
  if (LUA_Value155 == (-1))
  {
    {
      unsigned int LUA_Value157;
      LUA_StatusTypeDef LUA_Status158 = LUA_AUX_MakeSeed(&LUA_Value157, L);
      if (LUA_Status158 != 0)
      {
        return LUA_Status158;
      }
      n1 = LUA_Value157;
      n2 = (LUA_UnsignedTypeDef) (LUA_PRIVATE_MATHLIB_Nextrand(state->s) & 0xffffffffffffffffu);
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef LUA_Value159;
      LUA_StatusTypeDef LUA_Status160 = LUA_AUX_CheckInteger(&LUA_Value159, L, 1);
      if (LUA_Status160 != 0)
      {
        return LUA_Status160;
      }
      n1 = (LUA_UnsignedTypeDef) LUA_Value159;
      LUA_IntegerTypeDef LUA_Value161;
      LUA_StatusTypeDef LUA_Status162 = LUA_AUX_OptInteger(&LUA_Value161, L, 2, 0);
      if (LUA_Status162 != 0)
      {
        return LUA_Status162;
      }
      n2 = (LUA_UnsignedTypeDef) LUA_Value161;
    }
  }
  LUA_StatusTypeDef LUA_Status163 = LUA_PRIVATE_MATHLIB_Setseed(L, state->s, n1, n2);
  if (LUA_Status163 != 0)
  {
    return LUA_Status163;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef randfuncs[] = {{"random", LUA_PRIVATE_MATHLIB_Math_random}, {"randomseed", LUA_PRIVATE_MATHLIB_Math_randomseed}, {0, 0}};
static LUA_StatusTypeDef LUA_PRIVATE_MATHLIB_Setrandfunc(LUA_StateTypeDef *L)
{
  void *LUA_Value164;
  LUA_StatusTypeDef LUA_Status165 = LUA_NewUserdataUV(&LUA_Value164, L, sizeof(LUA_RanStateTypeDef), 0);
  if (LUA_Status165 != 0)
  {
    return LUA_Status165;
  }
  LUA_RanStateTypeDef *state = (LUA_RanStateTypeDef *) LUA_Value164;
  unsigned int LUA_Value166;
  LUA_StatusTypeDef LUA_Status167 = LUA_AUX_MakeSeed(&LUA_Value166, L);
  if (LUA_Status167 != 0)
  {
    return LUA_Status167;
  }
  LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_MATHLIB_Setseed(L, state->s, LUA_Value166, 0);
  if (LUA_Status168 != 0)
  {
    return LUA_Status168;
  }
  LUA_StatusTypeDef LUA_Status169 = LUA_SetTop(L, (-2) - 1);
  if (LUA_Status169 != 0)
  {
    return LUA_Status169;
  }
  LUA_StatusTypeDef LUA_Status170 = LUA_AUX_SetFunctions(L, randfuncs, 1);
  if (LUA_Status170 != 0)
  {
    return LUA_Status170;
  }
  return 0;
}


static const LUA_AuxRegTypeDef mathlib[] = {{"abs", LUA_PRIVATE_MATHLIB_Math_abs}, {"acos", LUA_PRIVATE_MATHLIB_Math_acos}, {"asin", LUA_PRIVATE_MATHLIB_Math_asin}, {"atan", LUA_PRIVATE_MATHLIB_Math_atan}, {"ceil", LUA_PRIVATE_MATHLIB_Math_ceil}, {"cos", LUA_PRIVATE_MATHLIB_Math_cos}, {"deg", LUA_PRIVATE_MATHLIB_Math_deg}, {"exp", LUA_PRIVATE_MATHLIB_Math_exp}, {"tointeger", LUA_PRIVATE_MATHLIB_Math_toint}, {"floor", LUA_PRIVATE_MATHLIB_Math_floor}, {"fmod", LUA_PRIVATE_MATHLIB_Math_fmod}, {"frexp", LUA_PRIVATE_MATHLIB_Math_frexp}, {"ult", LUA_PRIVATE_MATHLIB_Math_ult}, {"ldexp", LUA_PRIVATE_MATHLIB_Math_ldexp}, {"log", LUA_PRIVATE_MATHLIB_Math_log}, {"max", LUA_PRIVATE_MATHLIB_Math_max}, {"min", LUA_PRIVATE_MATHLIB_Math_min}, {"modf", LUA_PRIVATE_MATHLIB_Math_modf}, {"rad", LUA_PRIVATE_MATHLIB_Math_rad}, {"sin", LUA_PRIVATE_MATHLIB_Math_sin}, {"sqrt", LUA_PRIVATE_MATHLIB_Math_sqrt}, {"tan", LUA_PRIVATE_MATHLIB_Math_tan}, {"type", LUA_PRIVATE_MATHLIB_Math_type}, {"random", 0}, {"randomseed", 0}, {"pi", 0}, {"huge", 0}, {"maxinteger", 0}, {"mininteger", 0}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenMath(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status171 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  0;
  LUA_StatusTypeDef LUA_Status172 = LUA_CreateTable(L, 0, ((sizeof(mathlib)) / (sizeof(mathlib[0]))) - 1);
  if (LUA_Status172 != 0)
  {
    return LUA_Status172;
  }
  0;
  LUA_StatusTypeDef LUA_Status173 = LUA_AUX_SetFunctions(L, mathlib, 0);
  if (LUA_Status173 != 0)
  {
    return LUA_Status173;
  }
  LUA_StatusTypeDef LUA_Status174 = LUA_PushNumber(L, 3.141592653589793238462643383279502884);
  if (LUA_Status174 != 0)
  {
    return LUA_Status174;
  }
  LUA_StatusTypeDef LUA_Status175 = LUA_SetField(L, -2, "pi");
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  LUA_StatusTypeDef LUA_Status176 = LUA_PushNumber(L, (LUA_NumberTypeDef) HUGE_VAL);
  if (LUA_Status176 != 0)
  {
    return LUA_Status176;
  }
  LUA_StatusTypeDef LUA_Status177 = LUA_SetField(L, -2, "huge");
  if (LUA_Status177 != 0)
  {
    return LUA_Status177;
  }
  LUA_StatusTypeDef LUA_Status178 = LUA_PushInteger(L, 9223372036854775807LL);
  if (LUA_Status178 != 0)
  {
    return LUA_Status178;
  }
  LUA_StatusTypeDef LUA_Status179 = LUA_SetField(L, -2, "maxinteger");
  if (LUA_Status179 != 0)
  {
    return LUA_Status179;
  }
  LUA_StatusTypeDef LUA_Status180 = LUA_PushInteger(L, LLONG_MIN);
  if (LUA_Status180 != 0)
  {
    return LUA_Status180;
  }
  LUA_StatusTypeDef LUA_Status181 = LUA_SetField(L, -2, "mininteger");
  if (LUA_Status181 != 0)
  {
    return LUA_Status181;
  }
  LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_MATHLIB_Setrandfunc(L);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  *pResult = 1;
  return 0;
  return 0;
}

