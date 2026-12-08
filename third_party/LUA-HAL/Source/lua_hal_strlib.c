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
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_len(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_AUX_CheckLString(&LUA_Value1, L, 1, &l);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_Value1;
  LUA_StatusTypeDef LUA_Status3 = LUA_PushInteger(L, (LUA_IntegerTypeDef) l);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static size_t LUA_PRIVATE_STRLIB_PosrelatI(LUA_IntegerTypeDef pos, size_t len)
{
  if (pos > 0)
  {
    return (size_t) pos;
  }
  else
  {
    if (pos == 0)
    {
      return 1;
    }
    else
    {
      if (pos < (-((LUA_IntegerTypeDef) len)))
      {
        return 1;
      }
      else
      {
        return (len + ((size_t) pos)) + 1;
      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Getendpos(size_t *pResult, LUA_StateTypeDef *L, int arg, LUA_IntegerTypeDef def, size_t len)
{
  LUA_IntegerTypeDef LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_AUX_OptInteger(&LUA_Value4, L, arg, def);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  LUA_IntegerTypeDef pos = LUA_Value4;
  if (pos > ((LUA_IntegerTypeDef) len))
  {
    *pResult = len;
    return 0;
  }
  else
  {
    if (pos >= 0)
    {
      *pResult = (size_t) pos;
      return 0;
    }
    else
    {
      if (pos < (-((LUA_IntegerTypeDef) len)))
      {
        *pResult = 0;
        return 0;
      }
      else
      {
        *pResult = (len + ((size_t) pos)) + 1;
        return 0;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_sub(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  const char *LUA_Value6;
  LUA_StatusTypeDef LUA_Status7 = LUA_AUX_CheckLString(&LUA_Value6, L, 1, &l);
  if (LUA_Status7 != 0)
  {
    return LUA_Status7;
  }
  const char *s = LUA_Value6;
  LUA_IntegerTypeDef LUA_Value8;
  LUA_StatusTypeDef LUA_Status9 = LUA_AUX_CheckInteger(&LUA_Value8, L, 2);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  size_t start = LUA_PRIVATE_STRLIB_PosrelatI(LUA_Value8, l);
  size_t LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_PRIVATE_STRLIB_Getendpos(&LUA_Value10, L, 3, -1, l);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  size_t end = LUA_Value10;
  if (start <= end)
  {
    const char *LUA_Value12;
    LUA_StatusTypeDef LUA_Status13 = LUA_PushLString(&LUA_Value12, L, (s + start) - 1, (end - start) + 1);
    if (LUA_Status13 != 0)
    {
      return LUA_Status13;
    }
    LUA_Value12;
  }
  else
  {
    const char *LUA_Value14;
    LUA_StatusTypeDef LUA_Status15 = LUA_PushString(&LUA_Value14, L, "");
    if (LUA_Status15 != 0)
    {
      return LUA_Status15;
    }
    LUA_Value14;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_reverse(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  size_t i;
  LUA_AuxBufferTypeDef b;
  const char *LUA_Value16;
  LUA_StatusTypeDef LUA_Status17 = LUA_AUX_CheckLString(&LUA_Value16, L, 1, &l);
  if (LUA_Status17 != 0)
  {
    return LUA_Status17;
  }
  const char *s = LUA_Value16;
  char *LUA_Value18;
  LUA_StatusTypeDef LUA_Status19 = LUA_AUX_BuffInitSize(&LUA_Value18, L, &b, l);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  char *p = LUA_Value18;
  {
    i = 0;
    while (1)
    {
      if (!(i < l))
        break;
      p[i] = s[(l - i) - 1];
      LUA_Continue20:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status21 = LUA_AUX_PushResultSize(&b, l);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_lower(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  size_t i;
  LUA_AuxBufferTypeDef b;
  const char *LUA_Value22;
  LUA_StatusTypeDef LUA_Status23 = LUA_AUX_CheckLString(&LUA_Value22, L, 1, &l);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  const char *s = LUA_Value22;
  char *LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_AUX_BuffInitSize(&LUA_Value24, L, &b, l);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  char *p = LUA_Value24;
  {
    i = 0;
    while (1)
    {
      if (!(i < l))
        break;
      p[i] = (char) tolower((unsigned char) s[i]);
      LUA_Continue26:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status27 = LUA_AUX_PushResultSize(&b, l);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_upper(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  size_t i;
  LUA_AuxBufferTypeDef b;
  const char *LUA_Value28;
  LUA_StatusTypeDef LUA_Status29 = LUA_AUX_CheckLString(&LUA_Value28, L, 1, &l);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  const char *s = LUA_Value28;
  char *LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_AUX_BuffInitSize(&LUA_Value30, L, &b, l);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  char *p = LUA_Value30;
  {
    i = 0;
    while (1)
    {
      if (!(i < l))
        break;
      p[i] = (char) toupper((unsigned char) s[i]);
      LUA_Continue32:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status33 = LUA_AUX_PushResultSize(&b, l);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_rep(int *pResult, LUA_StateTypeDef *L)
{
  size_t len;
  size_t lsep;
  const char *LUA_Value34;
  LUA_StatusTypeDef LUA_Status35 = LUA_AUX_CheckLString(&LUA_Value34, L, 1, &len);
  if (LUA_Status35 != 0)
  {
    return LUA_Status35;
  }
  const char *s = LUA_Value34;
  LUA_IntegerTypeDef LUA_Value36;
  LUA_StatusTypeDef LUA_Status37 = LUA_AUX_CheckInteger(&LUA_Value36, L, 2);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  LUA_IntegerTypeDef n = LUA_Value36;
  const char *LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_AUX_OptLString(&LUA_Value38, L, 3, "", &lsep);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  const char *sep = LUA_Value38;
  if ((n <= 0) || ((len | lsep) == 0))
  {
    const char *LUA_Value40;
    LUA_StatusTypeDef LUA_Status41 = LUA_PushString(&LUA_Value40, L, "");
    if (LUA_Status41 != 0)
    {
      return LUA_Status41;
    }
    LUA_Value40;
  }
  else
  {
    if (__builtin_expect(((len > ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - lsep)) || (((LUA_IntegerTypeDef) (len + lsep)) > (((LUA_IntegerTypeDef) (((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL))) / n))) != 0, 0))
    {
      LUA_StatusTypeDef LUA_Status42 = LUA_AUX_Error(L, "resulting string too large");
      if (LUA_Status42 != 0)
      {
        return LUA_Status42;
      }
      *pResult = 0;
      return 0;
    }
    else
    {
      {
        size_t totallen = (((size_t) n) * (len + lsep)) - lsep;
        LUA_AuxBufferTypeDef b;
        char *LUA_Value43;
        LUA_StatusTypeDef LUA_Status44 = LUA_AUX_BuffInitSize(&LUA_Value43, L, &b, totallen);
        if (LUA_Status44 != 0)
        {
          return LUA_Status44;
        }
        char *p = LUA_Value43;
        {
          while (1)
          {
            if (!((n--) > 1))
              break;
            {
              memcpy(p, s, len * (sizeof(char)));
              p += len;
              if (lsep > 0)
              {
                {
                  memcpy(p, sep, lsep * (sizeof(char)));
                  p += lsep;
                }
              }
            }
            LUA_Continue45:
            {
              ;
            }

          }

        }
        memcpy(p, s, len * (sizeof(char)));
        LUA_StatusTypeDef LUA_Status46 = LUA_AUX_PushResultSize(&b, totallen);
        if (LUA_Status46 != 0)
        {
          return LUA_Status46;
        }
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_byte(int *pResult, LUA_StateTypeDef *L)
{
  size_t l;
  const char *LUA_Value47;
  LUA_StatusTypeDef LUA_Status48 = LUA_AUX_CheckLString(&LUA_Value47, L, 1, &l);
  if (LUA_Status48 != 0)
  {
    return LUA_Status48;
  }
  const char *s = LUA_Value47;
  LUA_IntegerTypeDef LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_AUX_OptInteger(&LUA_Value49, L, 2, 1);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  LUA_IntegerTypeDef pi = LUA_Value49;
  size_t posi = LUA_PRIVATE_STRLIB_PosrelatI(pi, l);
  size_t LUA_Value51;
  LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_STRLIB_Getendpos(&LUA_Value51, L, 3, pi, l);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  size_t pose = LUA_Value51;
  int n;
  int i;
  if (posi > pose)
  {
    *pResult = 0;
    return 0;
  }
  if (__builtin_expect(((pose - posi) >= ((size_t) 2147483647)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status53 = LUA_AUX_Error(L, "string slice too long");
    if (LUA_Status53 != 0)
    {
      return LUA_Status53;
    }
    *pResult = 0;
    return 0;
  }
  n = ((int) (pose - posi)) + 1;
  LUA_StatusTypeDef LUA_Status54 = LUA_AUX_CheckStack(L, n, "string slice too long");
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_StatusTypeDef LUA_Status56 = LUA_PushInteger(L, (unsigned char) s[(posi + ((unsigned int) i)) - 1]);
      if (LUA_Status56 != 0)
      {
        return LUA_Status56;
      }
      LUA_Continue55:
      {
        i++;
      }

    }

  }
  *pResult = n;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_char(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value57;
  LUA_StatusTypeDef LUA_Status58 = LUA_GetTop(&LUA_Value57, L);
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  int n = LUA_Value57;
  int i;
  LUA_AuxBufferTypeDef b;
  char *LUA_Value59;
  LUA_StatusTypeDef LUA_Status60 = LUA_AUX_BuffInitSize(&LUA_Value59, L, &b, (unsigned int) n);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  char *p = LUA_Value59;
  {
    i = 1;
    while (1)
    {
      if (!(i <= n))
        break;
      {
        LUA_IntegerTypeDef LUA_Value62;
        LUA_StatusTypeDef LUA_Status63 = LUA_AUX_CheckInteger(&LUA_Value62, L, i);
        if (LUA_Status63 != 0)
        {
          return LUA_Status63;
        }
        LUA_UnsignedTypeDef c = (LUA_UnsignedTypeDef) LUA_Value62;
        int LUA_Value65 = !(!__builtin_expect((c <= ((LUA_UnsignedTypeDef) 255)) != 0, 1));
        if (!LUA_Value65)
        {
          LUA_StatusTypeDef LUA_Status64 = LUA_AUX_ArgError(L, i, "value out of range");
          if (LUA_Status64 != 0)
          {
            return LUA_Status64;
          }
          LUA_Value65 = !(!0);
        }
        (void) LUA_Value65;
        p[i - 1] = (char) ((unsigned char) c);
      }
      LUA_Continue61:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status66 = LUA_AUX_PushResultSize(&b, (unsigned int) n);
  if (LUA_Status66 != 0)
  {
    return LUA_Status66;
  }
  *pResult = 1;
  return 0;
  return 0;
}


struct str_Writer
{
  int init;
  LUA_AuxBufferTypeDef B;
};
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Writer(int *pResult, LUA_StateTypeDef *L, const void *b, size_t size, void *ud)
{
  struct str_Writer *state = (struct str_Writer *) ud;
  if (!state->init)
  {
    {
      state->init = 1;
      LUA_StatusTypeDef LUA_Status67 = LUA_AUX_BuffInit(L, &state->B);
      if (LUA_Status67 != 0)
      {
        return LUA_Status67;
      }
    }
  }
  if (b == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status68 = LUA_AUX_PushResult(&state->B);
      if (LUA_Status68 != 0)
      {
        return LUA_Status68;
      }
      LUA_StatusTypeDef LUA_Status69 = LUA_Copy(L, -1, 1);
      if (LUA_Status69 != 0)
      {
        return LUA_Status69;
      }
      0;
      LUA_StatusTypeDef LUA_Status70 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status70 != 0)
      {
        return LUA_Status70;
      }
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status71 = LUA_AUX_AddLString(&state->B, (const char *) b, size);
    if (LUA_Status71 != 0)
    {
      return LUA_Status71;
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_dump(int *pResult, LUA_StateTypeDef *L)
{
  struct str_Writer state;
  int LUA_Value72;
  LUA_StatusTypeDef LUA_Status73 = LUA_ToBoolean(&LUA_Value72, L, 2);
  if (LUA_Status73 != 0)
  {
    return LUA_Status73;
  }
  int strip = LUA_Value72;
  int LUA_Value74;
  LUA_StatusTypeDef LUA_Status75 = LUA_Type(&LUA_Value74, L, 1);
  if (LUA_Status75 != 0)
  {
    return LUA_Status75;
  }
  int LUA_Value78 = !(!(LUA_Value74 == 6));
  if (LUA_Value78)
  {
    int LUA_Value76;
    LUA_StatusTypeDef LUA_Status77 = LUA_IsCFunction(&LUA_Value76, L, 1);
    if (LUA_Status77 != 0)
    {
      return LUA_Status77;
    }
    LUA_Value78 = !(!(!LUA_Value76));
  }
  int LUA_Value80 = !(!__builtin_expect(LUA_Value78 != 0, 1));
  if (!LUA_Value80)
  {
    LUA_StatusTypeDef LUA_Status79 = LUA_AUX_ArgError(L, 1, "Lua function expected");
    if (LUA_Status79 != 0)
    {
      return LUA_Status79;
    }
    LUA_Value80 = !(!0);
  }
  (void) LUA_Value80;
  LUA_StatusTypeDef LUA_Status81 = LUA_PushValue(L, 1);
  if (LUA_Status81 != 0)
  {
    return LUA_Status81;
  }
  state.init = 0;
  int LUA_Value82;
  LUA_StatusTypeDef LUA_Status83 = LUA_Dump(&LUA_Value82, L, LUA_PRIVATE_STRLIB_Writer, &state, strip);
  if (LUA_Status83 != 0)
  {
    return LUA_Status83;
  }
  LUA_Value82;
  LUA_StatusTypeDef LUA_Status84 = LUA_SetTop(L, 1);
  if (LUA_Status84 != 0)
  {
    return LUA_Status84;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Tonum(int *pResult, LUA_StateTypeDef *L, int arg)
{
  int LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_Type(&LUA_Value85, L, arg);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  if (LUA_Value85 == 3)
  {
    {
      LUA_StatusTypeDef LUA_Status87 = LUA_PushValue(L, arg);
      if (LUA_Status87 != 0)
      {
        return LUA_Status87;
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      size_t len;
      const char *LUA_Value88;
      LUA_StatusTypeDef LUA_Status89 = LUA_ToLString(&LUA_Value88, L, arg, &len);
      if (LUA_Status89 != 0)
      {
        return LUA_Status89;
      }
      const char *s = LUA_Value88;
      int LUA_Value92 = !(!(s != 0));
      if (LUA_Value92)
      {
        size_t LUA_Value90;
        LUA_StatusTypeDef LUA_Status91 = LUA_StringToNumber(&LUA_Value90, L, s);
        if (LUA_Status91 != 0)
        {
          return LUA_Status91;
        }
        LUA_Value92 = !(!(LUA_Value90 == (len + 1)));
      }
      *pResult = LUA_Value92;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Trymt(LUA_StateTypeDef *L, const char *mtkey, const char *opname)
{
  LUA_StatusTypeDef LUA_Status93 = LUA_SetTop(L, 2);
  if (LUA_Status93 != 0)
  {
    return LUA_Status93;
  }
  int LUA_Value94;
  LUA_StatusTypeDef LUA_Status95 = LUA_Type(&LUA_Value94, L, 2);
  if (LUA_Status95 != 0)
  {
    return LUA_Status95;
  }
  int LUA_Value98 = !(!(LUA_Value94 == 4));
  if (!LUA_Value98)
  {
    int LUA_Value96;
    LUA_StatusTypeDef LUA_Status97 = LUA_AUX_GetMetaField(&LUA_Value96, L, 2, mtkey);
    if (LUA_Status97 != 0)
    {
      return LUA_Status97;
    }
    LUA_Value98 = !(!(!LUA_Value96));
  }
  if (__builtin_expect(LUA_Value98 != 0, 0))
  {
    int LUA_Value99;
    LUA_StatusTypeDef LUA_Status100 = LUA_Type(&LUA_Value99, L, -2);
    if (LUA_Status100 != 0)
    {
      return LUA_Status100;
    }
    const char *LUA_Value101;
    LUA_StatusTypeDef LUA_Status102 = LUA_TypeName(&LUA_Value101, L, LUA_Value99);
    if (LUA_Status102 != 0)
    {
      return LUA_Status102;
    }
    int LUA_Value103;
    LUA_StatusTypeDef LUA_Status104 = LUA_Type(&LUA_Value103, L, -1);
    if (LUA_Status104 != 0)
    {
      return LUA_Status104;
    }
    const char *LUA_Value105;
    LUA_StatusTypeDef LUA_Status106 = LUA_TypeName(&LUA_Value105, L, LUA_Value103);
    if (LUA_Status106 != 0)
    {
      return LUA_Status106;
    }
    LUA_StatusTypeDef LUA_Status107 = LUA_AUX_Error(L, "attempt to %s a '%s' with a '%s'", opname, LUA_Value101, LUA_Value105);
    if (LUA_Status107 != 0)
    {
      return LUA_Status107;
    }
  }
  LUA_StatusTypeDef LUA_Status108 = LUA_Rotate(L, -3, 1);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  LUA_StatusTypeDef LUA_Status109 = LUA_CallK(L, 2, 1, 0, 0);
  if (LUA_Status109 != 0)
  {
    return LUA_Status109;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith(int *pResult, LUA_StateTypeDef *L, int op, const char *mtname)
{
  int LUA_Value110;
  LUA_StatusTypeDef LUA_Status111 = LUA_PRIVATE_STRLIB_Tonum(&LUA_Value110, L, 1);
  if (LUA_Status111 != 0)
  {
    return LUA_Status111;
  }
  int LUA_Value114 = !(!LUA_Value110);
  if (LUA_Value114)
  {
    int LUA_Value112;
    LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_STRLIB_Tonum(&LUA_Value112, L, 2);
    if (LUA_Status113 != 0)
    {
      return LUA_Status113;
    }
    LUA_Value114 = !(!LUA_Value112);
  }
  if (LUA_Value114)
  {
    LUA_StatusTypeDef LUA_Status115 = LUA_Arith(L, op);
    if (LUA_Status115 != 0)
    {
      return LUA_Status115;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status116 = LUA_PRIVATE_STRLIB_Trymt(L, mtname, mtname + 2);
    if (LUA_Status116 != 0)
    {
      return LUA_Status116;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_add(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value117;
  LUA_StatusTypeDef LUA_Status118 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value117, L, 0, "__add");
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  *pResult = LUA_Value117;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_sub(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value119;
  LUA_StatusTypeDef LUA_Status120 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value119, L, 1, "__sub");
  if (LUA_Status120 != 0)
  {
    return LUA_Status120;
  }
  *pResult = LUA_Value119;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_mul(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value121;
  LUA_StatusTypeDef LUA_Status122 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value121, L, 2, "__mul");
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  *pResult = LUA_Value121;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_mod(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value123;
  LUA_StatusTypeDef LUA_Status124 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value123, L, 3, "__mod");
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  *pResult = LUA_Value123;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_pow(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value125, L, 4, "__pow");
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  *pResult = LUA_Value125;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_div(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value127;
  LUA_StatusTypeDef LUA_Status128 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value127, L, 5, "__div");
  if (LUA_Status128 != 0)
  {
    return LUA_Status128;
  }
  *pResult = LUA_Value127;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_idiv(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value129;
  LUA_StatusTypeDef LUA_Status130 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value129, L, 6, "__idiv");
  if (LUA_Status130 != 0)
  {
    return LUA_Status130;
  }
  *pResult = LUA_Value129;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Arith_unm(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value131;
  LUA_StatusTypeDef LUA_Status132 = LUA_PRIVATE_STRLIB_Arith(&LUA_Value131, L, 12, "__unm");
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  *pResult = LUA_Value131;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef stringmetamethods[] = {{"__add", LUA_PRIVATE_STRLIB_Arith_add}, {"__sub", LUA_PRIVATE_STRLIB_Arith_sub}, {"__mul", LUA_PRIVATE_STRLIB_Arith_mul}, {"__mod", LUA_PRIVATE_STRLIB_Arith_mod}, {"__pow", LUA_PRIVATE_STRLIB_Arith_pow}, {"__div", LUA_PRIVATE_STRLIB_Arith_div}, {"__idiv", LUA_PRIVATE_STRLIB_Arith_idiv}, {"__unm", LUA_PRIVATE_STRLIB_Arith_unm}, {"__index", 0}, {0, 0}};
typedef struct LUA_MatchStateTypeDef
{
  const char *src_init;
  const char *src_end;
  const char *p_end;
  LUA_StateTypeDef *L;
  int matchdepth;
  int level;
  struct 
  {
    const char *init;
    ptrdiff_t len;
  } capture[32];
} LUA_MatchStateTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Match(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p);
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Check_capture(int *pResult, LUA_MatchStateTypeDef *ms, int l)
{
  l -= '1';
  if (__builtin_expect((((l < 0) || (l >= ms->level)) || (ms->capture[l].len == (-1))) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status133 = LUA_AUX_Error(ms->L, "invalid capture index %%%d", l + 1);
    if (LUA_Status133 != 0)
    {
      return LUA_Status133;
    }
    *pResult = 0;
    return 0;
  }
  *pResult = l;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Capture_to_close(int *pResult, LUA_MatchStateTypeDef *ms)
{
  int level = ms->level;
  {
    level--;
    while (1)
    {
      if (!(level >= 0))
        break;
      if (ms->capture[level].len == (-1))
      {
        *pResult = level;
        return 0;
      }
      LUA_Continue134:
      {
        level--;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status135 = LUA_AUX_Error(ms->L, "invalid pattern capture");
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Classend(const char **pResult, LUA_MatchStateTypeDef *ms, const char *p)
{
  switch (*(p++))
  {
    {
      case '%':
        ;
      {
        if (__builtin_expect((p == ms->p_end) != 0, 0))
        {
          LUA_StatusTypeDef LUA_Status136 = LUA_AUX_Error(ms->L, "malformed pattern (ends with '%%')");
          if (LUA_Status136 != 0)
          {
            return LUA_Status136;
          }
        }
        *pResult = p + 1;
        return 0;
      }

      case '[':
        ;
      {
        if ((*p) == '^')
        {
          p++;
        }
        while (1)
        {
          {
            if (__builtin_expect((p == ms->p_end) != 0, 0))
            {
              LUA_StatusTypeDef LUA_Status138 = LUA_AUX_Error(ms->L, "malformed pattern (missing ']')");
              if (LUA_Status138 != 0)
              {
                return LUA_Status138;
              }
            }
            if (((*(p++)) == '%') && (p < ms->p_end))
            {
              p++;
            }
          }
          LUA_Continue137:
          {
            if (!((*p) != ']'))
              break;
          }

        }

        *pResult = p + 1;
        return 0;
      }

      default:
        ;
      {
        *pResult = p;
        return 0;
      }

    }
  }

  return 0;
}


static int LUA_PRIVATE_STRLIB_Match_class(int c, int cl)
{
  int res;
  switch (tolower(cl))
  {
    {
      case 'a':
        ;
        res = isalpha(c);
        break;

      case 'c':
        ;
        res = iscntrl(c);
        break;

      case 'd':
        ;
        res = isdigit(c);
        break;

      case 'g':
        ;
        res = isgraph(c);
        break;

      case 'l':
        ;
        res = islower(c);
        break;

      case 'p':
        ;
        res = ispunct(c);
        break;

      case 's':
        ;
        res = isspace(c);
        break;

      case 'u':
        ;
        res = isupper(c);
        break;

      case 'w':
        ;
        res = isalnum(c);
        break;

      case 'x':
        ;
        res = isxdigit(c);
        break;

      case 'z':
        ;
        res = c == 0;
        break;

      default:
        ;
        return cl == c;

    }
  }

  return (islower(cl)) ? (res) : (!res);
}


static int LUA_PRIVATE_STRLIB_Matchbracketclass(int c, const char *p, const char *ec)
{
  int sig = 1;
  if ((*(p + 1)) == '^')
  {
    {
      sig = 0;
      p++;
    }
  }
  {
    while (1)
    {
      if (!((++p) < ec))
        break;
      {
        if ((*p) == '%')
        {
          {
            p++;
            if (LUA_PRIVATE_STRLIB_Match_class(c, (unsigned char) (*p)))
            {
              return sig;
            }
          }
        }
        else
        {
          if (((*(p + 1)) == '-') && ((p + 2) < ec))
          {
            {
              p += 2;
              if ((((unsigned char) (*(p - 2))) <= c) && (c <= ((unsigned char) (*p))))
              {
                return sig;
              }
            }
          }
          else
          {
            if (((unsigned char) (*p)) == c)
            {
              return sig;
            }
          }
        }
      }
      LUA_Continue139:
      {
        ;
      }

    }

  }
  return !sig;
}


static int LUA_PRIVATE_STRLIB_Singlematch(LUA_MatchStateTypeDef *ms, const char *s, const char *p, const char *ep)
{
  if (s >= ms->src_end)
  {
    return 0;
  }
  else
  {
    {
      int c = (unsigned char) (*s);
      switch (*p)
      {
        {
          case '.':
            ;
            return 1;

          case '%':
            ;
            return LUA_PRIVATE_STRLIB_Match_class(c, (unsigned char) (*(p + 1)));

          case '[':
            ;
            return LUA_PRIVATE_STRLIB_Matchbracketclass(c, p, ep - 1);

          default:
            ;
            return ((unsigned char) (*p)) == c;

        }
      }

    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Matchbalance(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p)
{
  if (__builtin_expect((p >= (ms->p_end - 1)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status140 = LUA_AUX_Error(ms->L, "malformed pattern (missing arguments to '%%b')");
    if (LUA_Status140 != 0)
    {
      return LUA_Status140;
    }
  }
  if ((*s) != (*p))
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      int b = *p;
      int e = *(p + 1);
      int cont = 1;
      {
        while (1)
        {
          if (!((++s) < ms->src_end))
            break;
          {
            if ((*s) == e)
            {
              {
                if ((--cont) == 0)
                {
                  *pResult = s + 1;
                  return 0;
                }
              }
            }
            else
            {
              if ((*s) == b)
              {
                cont++;
              }
            }
          }
          LUA_Continue141:
          {
            ;
          }

        }

      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Max_expand(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p, const char *ep)
{
  ptrdiff_t i = 0;
  {
    while (1)
    {
      if (!LUA_PRIVATE_STRLIB_Singlematch(ms, s + i, p, ep))
        break;
      i++;
      LUA_Continue142:
      {
        ;
      }

    }

  }
  {
    while (1)
    {
      if (!(i >= 0))
        break;
      {
        const char *LUA_Value144;
        LUA_StatusTypeDef LUA_Status145 = LUA_PRIVATE_STRLIB_Match(&LUA_Value144, ms, s + i, ep + 1);
        if (LUA_Status145 != 0)
        {
          return LUA_Status145;
        }
        const char *res = LUA_Value144;
        if (res)
        {
          *pResult = res;
          return 0;
        }
        i--;
      }
      LUA_Continue143:
      {
        ;
      }

    }

  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Min_expand(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p, const char *ep)
{
  {
    while (1)
    {
      if (!1)
        break;
      {
        const char *LUA_Value147;
        LUA_StatusTypeDef LUA_Status148 = LUA_PRIVATE_STRLIB_Match(&LUA_Value147, ms, s, ep + 1);
        if (LUA_Status148 != 0)
        {
          return LUA_Status148;
        }
        const char *res = LUA_Value147;
        if (res != 0)
        {
          *pResult = res;
          return 0;
        }
        else
        {
          if (LUA_PRIVATE_STRLIB_Singlematch(ms, s, p, ep))
          {
            s++;
          }
          else
          {
            *pResult = 0;
            return 0;
          }
        }
      }
      LUA_Continue146:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Start_capture(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p, int what)
{
  const char *res;
  int level = ms->level;
  if (level >= 32)
  {
    LUA_StatusTypeDef LUA_Status149 = LUA_AUX_Error(ms->L, "too many captures");
    if (LUA_Status149 != 0)
    {
      return LUA_Status149;
    }
  }
  ms->capture[level].init = s;
  ms->capture[level].len = what;
  ms->level = level + 1;
  const char *LUA_Value150;
  LUA_StatusTypeDef LUA_Status151 = LUA_PRIVATE_STRLIB_Match(&LUA_Value150, ms, s, p);
  if (LUA_Status151 != 0)
  {
    return LUA_Status151;
  }
  if ((res = LUA_Value150) == 0)
  {
    ms->level--;
  }
  *pResult = res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_End_capture(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p)
{
  int LUA_Value152;
  LUA_StatusTypeDef LUA_Status153 = LUA_PRIVATE_STRLIB_Capture_to_close(&LUA_Value152, ms);
  if (LUA_Status153 != 0)
  {
    return LUA_Status153;
  }
  int l = LUA_Value152;
  const char *res;
  ms->capture[l].len = s - ms->capture[l].init;
  const char *LUA_Value154;
  LUA_StatusTypeDef LUA_Status155 = LUA_PRIVATE_STRLIB_Match(&LUA_Value154, ms, s, p);
  if (LUA_Status155 != 0)
  {
    return LUA_Status155;
  }
  if ((res = LUA_Value154) == 0)
  {
    ms->capture[l].len = -1;
  }
  *pResult = res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Match_capture(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, int l)
{
  size_t len;
  int LUA_Value156;
  LUA_StatusTypeDef LUA_Status157 = LUA_PRIVATE_STRLIB_Check_capture(&LUA_Value156, ms, l);
  if (LUA_Status157 != 0)
  {
    return LUA_Status157;
  }
  l = LUA_Value156;
  len = (size_t) ms->capture[l].len;
  if ((((size_t) (ms->src_end - s)) >= len) && (memcmp(ms->capture[l].init, s, len) == 0))
  {
    *pResult = s + len;
    return 0;
  }
  else
  {
    *pResult = 0;
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Match(const char **pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *p)
{
  if (__builtin_expect(((ms->matchdepth--) == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status158 = LUA_AUX_Error(ms->L, "pattern too complex");
    if (LUA_Status158 != 0)
    {
      return LUA_Status158;
    }
  }
  init:
  {
    if (p != ms->p_end)
    {
      {
        switch (*p)
        {
          {
            case '(':
              ;
            {
              if ((*(p + 1)) == ')')
              {
                const char *LUA_Value159;
                LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_STRLIB_Start_capture(&LUA_Value159, ms, s, p + 2, -2);
                if (LUA_Status160 != 0)
                {
                  return LUA_Status160;
                }
                s = LUA_Value159;
              }
              else
              {
                const char *LUA_Value161;
                LUA_StatusTypeDef LUA_Status162 = LUA_PRIVATE_STRLIB_Start_capture(&LUA_Value161, ms, s, p + 1, -1);
                if (LUA_Status162 != 0)
                {
                  return LUA_Status162;
                }
                s = LUA_Value161;
              }
              break;
            }

            case ')':
              ;
            {
              const char *LUA_Value163;
              LUA_StatusTypeDef LUA_Status164 = LUA_PRIVATE_STRLIB_End_capture(&LUA_Value163, ms, s, p + 1);
              if (LUA_Status164 != 0)
              {
                return LUA_Status164;
              }
              s = LUA_Value163;
              break;
            }

            case '$':
              ;
            {
              if ((p + 1) != ms->p_end)
              {
                goto dflt;
              }
              s = (s == ms->src_end) ? (s) : (0);
              break;
            }

            case '%':
              ;
            {
              switch (*(p + 1))
              {
                {
                  case 'b':
                    ;
                  {
                    const char *LUA_Value165;
                    LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_STRLIB_Matchbalance(&LUA_Value165, ms, s, p + 2);
                    if (LUA_Status166 != 0)
                    {
                      return LUA_Status166;
                    }
                    s = LUA_Value165;
                    if (s != 0)
                    {
                      {
                        p += 4;
                        goto init;
                      }
                    }
                    break;
                  }

                  case 'f':
                    ;
                  {
                    const char *ep;
                    char previous;
                    p += 2;
                    if (__builtin_expect(((*p) != '[') != 0, 0))
                    {
                      LUA_StatusTypeDef LUA_Status167 = LUA_AUX_Error(ms->L, "missing '[' after '%%f' in pattern");
                      if (LUA_Status167 != 0)
                      {
                        return LUA_Status167;
                      }
                    }
                    const char *LUA_Value168;
                    LUA_StatusTypeDef LUA_Status169 = LUA_PRIVATE_STRLIB_Classend(&LUA_Value168, ms, p);
                    if (LUA_Status169 != 0)
                    {
                      return LUA_Status169;
                    }
                    ep = LUA_Value168;
                    previous = (s == ms->src_init) ? ('\0') : (*(s - 1));
                    if ((!LUA_PRIVATE_STRLIB_Matchbracketclass((unsigned char) previous, p, ep - 1)) && LUA_PRIVATE_STRLIB_Matchbracketclass((unsigned char) (*s), p, ep - 1))
                    {
                      {
                        p = ep;
                        goto init;
                      }
                    }
                    s = 0;
                    break;
                  }

                  case '0':
                    ;

                  case '1':
                    ;

                  case '2':
                    ;

                  case '3':
                    ;

                  case '4':
                    ;

                  case '5':
                    ;

                  case '6':
                    ;

                  case '7':
                    ;

                  case '8':
                    ;

                  case '9':
                    ;
                  {
                    const char *LUA_Value170;
                    LUA_StatusTypeDef LUA_Status171 = LUA_PRIVATE_STRLIB_Match_capture(&LUA_Value170, ms, s, (unsigned char) (*(p + 1)));
                    if (LUA_Status171 != 0)
                    {
                      return LUA_Status171;
                    }
                    s = LUA_Value170;
                    if (s != 0)
                    {
                      {
                        p += 2;
                        goto init;
                      }
                    }
                    break;
                  }

                  default:
                    ;
                    goto dflt;

                }
              }

              break;
            }

            default:
              ;
              dflt:
            {
              {
                const char *LUA_Value172;
                LUA_StatusTypeDef LUA_Status173 = LUA_PRIVATE_STRLIB_Classend(&LUA_Value172, ms, p);
                if (LUA_Status173 != 0)
                {
                  return LUA_Status173;
                }
                const char *ep = LUA_Value172;
                if (!LUA_PRIVATE_STRLIB_Singlematch(ms, s, p, ep))
                {
                  {
                    if ((((*ep) == '*') || ((*ep) == '?')) || ((*ep) == '-'))
                    {
                      {
                        p = ep + 1;
                        goto init;
                      }
                    }
                    else
                    {
                      s = 0;
                    }
                  }
                }
                else
                {
                  {
                    switch (*ep)
                    {
                      {
                        case '?':
                          ;
                        {
                          const char *res;
                          const char *LUA_Value174;
                          LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_STRLIB_Match(&LUA_Value174, ms, s + 1, ep + 1);
                          if (LUA_Status175 != 0)
                          {
                            return LUA_Status175;
                          }
                          if ((res = LUA_Value174) != 0)
                          {
                            s = res;
                          }
                          else
                          {
                            {
                              p = ep + 1;
                              goto init;
                            }
                          }
                          break;
                        }

                        case '+':
                          ;
                          s++;

                        case '*':
                          ;
                          const char *LUA_Value176;
                          LUA_StatusTypeDef LUA_Status177 = LUA_PRIVATE_STRLIB_Max_expand(&LUA_Value176, ms, s, p, ep);
                          if (LUA_Status177 != 0)
                        {
                          return LUA_Status177;
                        }
                          s = LUA_Value176;
                          break;

                        case '-':
                          ;
                          const char *LUA_Value178;
                          LUA_StatusTypeDef LUA_Status179 = LUA_PRIVATE_STRLIB_Min_expand(&LUA_Value178, ms, s, p, ep);
                          if (LUA_Status179 != 0)
                        {
                          return LUA_Status179;
                        }
                          s = LUA_Value178;
                          break;

                        default:
                          ;
                          s++;
                          p = ep;
                          goto init;

                      }
                    }

                  }
                }
                break;
              }
            }


          }
        }

      }
    }
  }

  ms->matchdepth++;
  *pResult = s;
  return 0;
  return 0;
}


static const char *LUA_PRIVATE_STRLIB_Lmemfind(const char *s1, size_t l1, const char *s2, size_t l2)
{
  if (l2 == 0)
  {
    return s1;
  }
  else
  {
    if (l2 > l1)
    {
      return 0;
    }
    else
    {
      {
        const char *init;
        l2--;
        l1 = l1 - l2;
        {
          while (1)
          {
            if (!((l1 > 0) && ((init = (const char *) memchr(s1, *s2, l1)) != 0)))
              break;
            {
              init++;
              if (memcmp(init, s2 + 1, l2) == 0)
              {
                return init - 1;
              }
              else
              {
                {
                  l1 -= (size_t) (init - s1);
                  s1 = init;
                }
              }
            }
            LUA_Continue180:
            {
              ;
            }

          }

        }
        return 0;
      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Get_onecapture(ptrdiff_t *pResult, LUA_MatchStateTypeDef *ms, int i, const char *s, const char *e, const char **cap)
{
  if (i >= ms->level)
  {
    {
      if (__builtin_expect((i != 0) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status181 = LUA_AUX_Error(ms->L, "invalid capture index %%%d", i + 1);
        if (LUA_Status181 != 0)
        {
          return LUA_Status181;
        }
      }
      *cap = s;
      *pResult = e - s;
      return 0;
    }
  }
  else
  {
    {
      ptrdiff_t capl = ms->capture[i].len;
      *cap = ms->capture[i].init;
      if (__builtin_expect((capl == (-1)) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status182 = LUA_AUX_Error(ms->L, "unfinished capture");
        if (LUA_Status182 != 0)
        {
          return LUA_Status182;
        }
      }
      else
      {
        if (capl == (-2))
        {
          LUA_StatusTypeDef LUA_Status183 = LUA_PushInteger(ms->L, ((LUA_IntegerTypeDef) ((size_t) (ms->capture[i].init - ms->src_init))) + 1);
          if (LUA_Status183 != 0)
          {
            return LUA_Status183;
          }
        }
      }
      *pResult = capl;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Push_onecapture(LUA_MatchStateTypeDef *ms, int i, const char *s, const char *e)
{
  const char *cap;
  ptrdiff_t LUA_Value184;
  LUA_StatusTypeDef LUA_Status185 = LUA_PRIVATE_STRLIB_Get_onecapture(&LUA_Value184, ms, i, s, e, &cap);
  if (LUA_Status185 != 0)
  {
    return LUA_Status185;
  }
  ptrdiff_t l = LUA_Value184;
  if (l != (-2))
  {
    const char *LUA_Value186;
    LUA_StatusTypeDef LUA_Status187 = LUA_PushLString(&LUA_Value186, ms->L, cap, (size_t) l);
    if (LUA_Status187 != 0)
    {
      return LUA_Status187;
    }
    LUA_Value186;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Push_captures(int *pResult, LUA_MatchStateTypeDef *ms, const char *s, const char *e)
{
  int i;
  int nlevels = ((ms->level == 0) && s) ? (1) : (ms->level);
  LUA_StatusTypeDef LUA_Status188 = LUA_AUX_CheckStack(ms->L, nlevels, "too many captures");
  if (LUA_Status188 != 0)
  {
    return LUA_Status188;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < nlevels))
        break;
      LUA_StatusTypeDef LUA_Status190 = LUA_PRIVATE_STRLIB_Push_onecapture(ms, i, s, e);
      if (LUA_Status190 != 0)
      {
        return LUA_Status190;
      }
      LUA_Continue189:
      {
        i++;
      }

    }

  }
  *pResult = nlevels;
  return 0;
  return 0;
}


static int LUA_PRIVATE_STRLIB_Nospecials(const char *p, size_t l)
{
  size_t upto = 0;
  while (1)
  {
    {
      if (strpbrk(p + upto, "^$*+?.([%-"))
      {
        return 0;
      }
      upto += strlen(p + upto) + 1;
    }
    LUA_Continue191:
    {
      if (!(upto <= l))
        break;
    }

  }

  return 1;
}


static void LUA_PRIVATE_STRLIB_Prepstate(LUA_MatchStateTypeDef *ms, LUA_StateTypeDef *L, const char *s, size_t ls, const char *p, size_t lp)
{
  ms->L = L;
  ms->src_init = s;
  ms->src_end = s + ls;
  ms->p_end = p + lp;
}


static void LUA_PRIVATE_STRLIB_Reprepstate(LUA_MatchStateTypeDef *ms)
{
  ms->matchdepth = 200;
  ms->level = 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_find_aux(int *pResult, LUA_StateTypeDef *L, int find)
{
  size_t ls;
  size_t lp;
  const char *LUA_Value192;
  LUA_StatusTypeDef LUA_Status193 = LUA_AUX_CheckLString(&LUA_Value192, L, 1, &ls);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  const char *s = LUA_Value192;
  const char *LUA_Value194;
  LUA_StatusTypeDef LUA_Status195 = LUA_AUX_CheckLString(&LUA_Value194, L, 2, &lp);
  if (LUA_Status195 != 0)
  {
    return LUA_Status195;
  }
  const char *p = LUA_Value194;
  LUA_IntegerTypeDef LUA_Value196;
  LUA_StatusTypeDef LUA_Status197 = LUA_AUX_OptInteger(&LUA_Value196, L, 3, 1);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  size_t init = LUA_PRIVATE_STRLIB_PosrelatI(LUA_Value196, ls) - 1;
  if (init > ls)
  {
    {
      LUA_StatusTypeDef LUA_Status198 = LUA_PushNil(L);
      if (LUA_Status198 != 0)
      {
        return LUA_Status198;
      }
      *pResult = 1;
      return 0;
    }
  }
  int LUA_Value201 = !(!find);
  if (LUA_Value201)
  {
    int LUA_Value199;
    LUA_StatusTypeDef LUA_Status200 = LUA_ToBoolean(&LUA_Value199, L, 4);
    if (LUA_Status200 != 0)
    {
      return LUA_Status200;
    }
    LUA_Value201 = !(!(LUA_Value199 || LUA_PRIVATE_STRLIB_Nospecials(p, lp)));
  }
  if (LUA_Value201)
  {
    {
      const char *s2 = LUA_PRIVATE_STRLIB_Lmemfind(s + init, ls - init, p, lp);
      if (s2)
      {
        {
          LUA_StatusTypeDef LUA_Status202 = LUA_PushInteger(L, ((LUA_IntegerTypeDef) ((size_t) (s2 - s))) + 1);
          if (LUA_Status202 != 0)
          {
            return LUA_Status202;
          }
          LUA_StatusTypeDef LUA_Status203 = LUA_PushInteger(L, (LUA_IntegerTypeDef) (((size_t) (s2 - s)) + lp));
          if (LUA_Status203 != 0)
          {
            return LUA_Status203;
          }
          *pResult = 2;
          return 0;
        }
      }
    }
  }
  else
  {
    {
      LUA_MatchStateTypeDef ms;
      const char *s1 = s + init;
      int anchor = (*p) == '^';
      if (anchor)
      {
        {
          p++;
          lp--;
        }
      }
      LUA_PRIVATE_STRLIB_Prepstate(&ms, L, s, ls, p, lp);
      while (1)
      {
        {
          const char *res;
          LUA_PRIVATE_STRLIB_Reprepstate(&ms);
          const char *LUA_Value205;
          LUA_StatusTypeDef LUA_Status206 = LUA_PRIVATE_STRLIB_Match(&LUA_Value205, &ms, s1, p);
          if (LUA_Status206 != 0)
          {
            return LUA_Status206;
          }
          if ((res = LUA_Value205) != 0)
          {
            {
              if (find)
              {
                {
                  LUA_StatusTypeDef LUA_Status207 = LUA_PushInteger(L, ((LUA_IntegerTypeDef) ((size_t) (s1 - s))) + 1);
                  if (LUA_Status207 != 0)
                  {
                    return LUA_Status207;
                  }
                  LUA_StatusTypeDef LUA_Status208 = LUA_PushInteger(L, (LUA_IntegerTypeDef) ((size_t) (res - s)));
                  if (LUA_Status208 != 0)
                  {
                    return LUA_Status208;
                  }
                  int LUA_Value209;
                  LUA_StatusTypeDef LUA_Status210 = LUA_PRIVATE_STRLIB_Push_captures(&LUA_Value209, &ms, 0, 0);
                  if (LUA_Status210 != 0)
                  {
                    return LUA_Status210;
                  }
                  *pResult = LUA_Value209 + 2;
                  return 0;
                }
              }
              else
              {
                int LUA_Value211;
                LUA_StatusTypeDef LUA_Status212 = LUA_PRIVATE_STRLIB_Push_captures(&LUA_Value211, &ms, s1, res);
                if (LUA_Status212 != 0)
                {
                  return LUA_Status212;
                }
                *pResult = LUA_Value211;
                return 0;
              }
            }
          }
        }
        LUA_Continue204:
        {
          if (!(((s1++) < ms.src_end) && (!anchor)))
            break;
        }

      }

    }
  }
  LUA_StatusTypeDef LUA_Status213 = LUA_PushNil(L);
  if (LUA_Status213 != 0)
  {
    return LUA_Status213;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_find(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value214;
  LUA_StatusTypeDef LUA_Status215 = LUA_PRIVATE_STRLIB_Str_find_aux(&LUA_Value214, L, 1);
  if (LUA_Status215 != 0)
  {
    return LUA_Status215;
  }
  *pResult = LUA_Value214;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_match(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value216;
  LUA_StatusTypeDef LUA_Status217 = LUA_PRIVATE_STRLIB_Str_find_aux(&LUA_Value216, L, 0);
  if (LUA_Status217 != 0)
  {
    return LUA_Status217;
  }
  *pResult = LUA_Value216;
  return 0;
  return 0;
}


typedef struct LUA_GMatchStateTypeDef
{
  const char *src;
  const char *p;
  const char *lastmatch;
  LUA_MatchStateTypeDef ms;
} LUA_GMatchStateTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Gmatch_aux(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value218;
  LUA_StatusTypeDef LUA_Status219 = LUA_ToUserdata(&LUA_Value218, L, (-((2147483647 / 2) + 1000)) - 3);
  if (LUA_Status219 != 0)
  {
    return LUA_Status219;
  }
  LUA_GMatchStateTypeDef *gm = (LUA_GMatchStateTypeDef *) LUA_Value218;
  const char *src;
  gm->ms.L = L;
  {
    src = gm->src;
    while (1)
    {
      if (!(src <= gm->ms.src_end))
        break;
      {
        const char *e;
        LUA_PRIVATE_STRLIB_Reprepstate(&gm->ms);
        const char *LUA_Value221;
        LUA_StatusTypeDef LUA_Status222 = LUA_PRIVATE_STRLIB_Match(&LUA_Value221, &gm->ms, src, gm->p);
        if (LUA_Status222 != 0)
        {
          return LUA_Status222;
        }
        if (((e = LUA_Value221) != 0) && (e != gm->lastmatch))
        {
          {
            gm->src = (gm->lastmatch = e);
            int LUA_Value223;
            LUA_StatusTypeDef LUA_Status224 = LUA_PRIVATE_STRLIB_Push_captures(&LUA_Value223, &gm->ms, src, e);
            if (LUA_Status224 != 0)
            {
              return LUA_Status224;
            }
            *pResult = LUA_Value223;
            return 0;
          }
        }
      }
      LUA_Continue220:
      {
        src++;
      }

    }

  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Gmatch(int *pResult, LUA_StateTypeDef *L)
{
  size_t ls;
  size_t lp;
  const char *LUA_Value225;
  LUA_StatusTypeDef LUA_Status226 = LUA_AUX_CheckLString(&LUA_Value225, L, 1, &ls);
  if (LUA_Status226 != 0)
  {
    return LUA_Status226;
  }
  const char *s = LUA_Value225;
  const char *LUA_Value227;
  LUA_StatusTypeDef LUA_Status228 = LUA_AUX_CheckLString(&LUA_Value227, L, 2, &lp);
  if (LUA_Status228 != 0)
  {
    return LUA_Status228;
  }
  const char *p = LUA_Value227;
  LUA_IntegerTypeDef LUA_Value229;
  LUA_StatusTypeDef LUA_Status230 = LUA_AUX_OptInteger(&LUA_Value229, L, 3, 1);
  if (LUA_Status230 != 0)
  {
    return LUA_Status230;
  }
  size_t init = LUA_PRIVATE_STRLIB_PosrelatI(LUA_Value229, ls) - 1;
  LUA_GMatchStateTypeDef *gm;
  LUA_StatusTypeDef LUA_Status231 = LUA_SetTop(L, 2);
  if (LUA_Status231 != 0)
  {
    return LUA_Status231;
  }
  void *LUA_Value232;
  LUA_StatusTypeDef LUA_Status233 = LUA_NewUserdataUV(&LUA_Value232, L, sizeof(LUA_GMatchStateTypeDef), 0);
  if (LUA_Status233 != 0)
  {
    return LUA_Status233;
  }
  gm = (LUA_GMatchStateTypeDef *) LUA_Value232;
  if (init > ls)
  {
    init = ls + 1;
  }
  LUA_PRIVATE_STRLIB_Prepstate(&gm->ms, L, s, ls, p, lp);
  gm->src = s + init;
  gm->p = p;
  gm->lastmatch = 0;
  LUA_StatusTypeDef LUA_Status234 = LUA_PushCClosure(L, LUA_PRIVATE_STRLIB_Gmatch_aux, 3);
  if (LUA_Status234 != 0)
  {
    return LUA_Status234;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Add_s(LUA_MatchStateTypeDef *ms, LUA_AuxBufferTypeDef *b, const char *s, const char *e)
{
  size_t l;
  LUA_StateTypeDef *L = ms->L;
  const char *LUA_Value235;
  LUA_StatusTypeDef LUA_Status236 = LUA_ToLString(&LUA_Value235, L, 3, &l);
  if (LUA_Status236 != 0)
  {
    return LUA_Status236;
  }
  const char *news = LUA_Value235;
  const char *p;
  {
    while (1)
    {
      if (!((p = (char *) memchr(news, '%', l)) != 0))
        break;
      {
        LUA_StatusTypeDef LUA_Status238 = LUA_AUX_AddLString(b, news, (size_t) (p - news));
        if (LUA_Status238 != 0)
        {
          return LUA_Status238;
        }
        p++;
        if ((*p) == '%')
        {
          int LUA_Value241 = !(!(b->n < b->size));
          if (!LUA_Value241)
          {
            char *LUA_Value239;
            LUA_StatusTypeDef LUA_Status240 = LUA_AUX_PrepBuffSize(&LUA_Value239, b, 1);
            if (LUA_Status240 != 0)
            {
              return LUA_Status240;
            }
            LUA_Value241 = !(!LUA_Value239);
          }
          (void) LUA_Value241;
          b->b[b->n++] = *p;
        }
        else
        {
          if ((*p) == '0')
          {
            LUA_StatusTypeDef LUA_Status242 = LUA_AUX_AddLString(b, s, (size_t) (e - s));
            if (LUA_Status242 != 0)
            {
              return LUA_Status242;
            }
          }
          else
          {
            if (isdigit((unsigned char) (*p)))
            {
              {
                const char *cap;
                ptrdiff_t LUA_Value243;
                LUA_StatusTypeDef LUA_Status244 = LUA_PRIVATE_STRLIB_Get_onecapture(&LUA_Value243, ms, (*p) - '1', s, e, &cap);
                if (LUA_Status244 != 0)
                {
                  return LUA_Status244;
                }
                ptrdiff_t resl = LUA_Value243;
                if (resl == (-2))
                {
                  LUA_StatusTypeDef LUA_Status245 = LUA_AUX_AddValue(b);
                  if (LUA_Status245 != 0)
                  {
                    return LUA_Status245;
                  }
                }
                else
                {
                  LUA_StatusTypeDef LUA_Status246 = LUA_AUX_AddLString(b, cap, (size_t) resl);
                  if (LUA_Status246 != 0)
                  {
                    return LUA_Status246;
                  }
                }
              }
            }
            else
            {
              LUA_StatusTypeDef LUA_Status247 = LUA_AUX_Error(L, "invalid use of '%c' in replacement string", '%');
              if (LUA_Status247 != 0)
              {
                return LUA_Status247;
              }
            }
          }
        }
        l -= (size_t) ((p + 1) - news);
        news = p + 1;
      }
      LUA_Continue237:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status248 = LUA_AUX_AddLString(b, news, l);
  if (LUA_Status248 != 0)
  {
    return LUA_Status248;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Add_value(int *pResult, LUA_MatchStateTypeDef *ms, LUA_AuxBufferTypeDef *b, const char *s, const char *e, int tr)
{
  LUA_StateTypeDef *L = ms->L;
  switch (tr)
  {
    {
      case 6:
        ;
      {
        int n;
        LUA_StatusTypeDef LUA_Status249 = LUA_PushValue(L, 3);
        if (LUA_Status249 != 0)
        {
          return LUA_Status249;
        }
        int LUA_Value250;
        LUA_StatusTypeDef LUA_Status251 = LUA_PRIVATE_STRLIB_Push_captures(&LUA_Value250, ms, s, e);
        if (LUA_Status251 != 0)
        {
          return LUA_Status251;
        }
        n = LUA_Value250;
        LUA_StatusTypeDef LUA_Status252 = LUA_CallK(L, n, 1, 0, 0);
        if (LUA_Status252 != 0)
        {
          return LUA_Status252;
        }
        break;
      }

      case 5:
        ;
      {
        LUA_StatusTypeDef LUA_Status253 = LUA_PRIVATE_STRLIB_Push_onecapture(ms, 0, s, e);
        if (LUA_Status253 != 0)
        {
          return LUA_Status253;
        }
        int LUA_Value254;
        LUA_StatusTypeDef LUA_Status255 = LUA_GetTable(&LUA_Value254, L, 3);
        if (LUA_Status255 != 0)
        {
          return LUA_Status255;
        }
        LUA_Value254;
        break;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status256 = LUA_PRIVATE_STRLIB_Add_s(ms, b, s, e);
        if (LUA_Status256 != 0)
        {
          return LUA_Status256;
        }
        *pResult = 1;
        return 0;
      }

    }
  }

  int LUA_Value257;
  LUA_StatusTypeDef LUA_Status258 = LUA_ToBoolean(&LUA_Value257, L, -1);
  if (LUA_Status258 != 0)
  {
    return LUA_Status258;
  }
  if (!LUA_Value257)
  {
    {
      LUA_StatusTypeDef LUA_Status259 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status259 != 0)
      {
        return LUA_Status259;
      }
      LUA_StatusTypeDef LUA_Status260 = LUA_AUX_AddLString(b, s, (size_t) (e - s));
      if (LUA_Status260 != 0)
      {
        return LUA_Status260;
      }
      *pResult = 0;
      return 0;
    }
  }
  else
  {
    int LUA_Value261;
    LUA_StatusTypeDef LUA_Status262 = LUA_IsString(&LUA_Value261, L, -1);
    if (LUA_Status262 != 0)
    {
      return LUA_Status262;
    }
    if (__builtin_expect((!LUA_Value261) != 0, 0))
    {
      int LUA_Value263;
      LUA_StatusTypeDef LUA_Status264 = LUA_Type(&LUA_Value263, L, -1);
      if (LUA_Status264 != 0)
      {
        return LUA_Status264;
      }
      const char *LUA_Value265;
      LUA_StatusTypeDef LUA_Status266 = LUA_TypeName(&LUA_Value265, L, LUA_Value263);
      if (LUA_Status266 != 0)
      {
        return LUA_Status266;
      }
      LUA_StatusTypeDef LUA_Status267 = LUA_AUX_Error(L, "invalid replacement value (a %s)", LUA_Value265);
      if (LUA_Status267 != 0)
      {
        return LUA_Status267;
      }
      *pResult = 0;
      return 0;
    }
    else
    {
      {
        LUA_StatusTypeDef LUA_Status268 = LUA_AUX_AddValue(b);
        if (LUA_Status268 != 0)
        {
          return LUA_Status268;
        }
        *pResult = 1;
        return 0;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_gsub(int *pResult, LUA_StateTypeDef *L)
{
  size_t srcl;
  size_t lp;
  const char *LUA_Value269;
  LUA_StatusTypeDef LUA_Status270 = LUA_AUX_CheckLString(&LUA_Value269, L, 1, &srcl);
  if (LUA_Status270 != 0)
  {
    return LUA_Status270;
  }
  const char *src = LUA_Value269;
  const char *LUA_Value271;
  LUA_StatusTypeDef LUA_Status272 = LUA_AUX_CheckLString(&LUA_Value271, L, 2, &lp);
  if (LUA_Status272 != 0)
  {
    return LUA_Status272;
  }
  const char *p = LUA_Value271;
  const char *lastmatch = 0;
  int LUA_Value273;
  LUA_StatusTypeDef LUA_Status274 = LUA_Type(&LUA_Value273, L, 3);
  if (LUA_Status274 != 0)
  {
    return LUA_Status274;
  }
  int tr = LUA_Value273;
  LUA_IntegerTypeDef LUA_Value275;
  LUA_StatusTypeDef LUA_Status276 = LUA_AUX_OptInteger(&LUA_Value275, L, 4, ((LUA_IntegerTypeDef) srcl) + 1);
  if (LUA_Status276 != 0)
  {
    return LUA_Status276;
  }
  LUA_IntegerTypeDef max_s = LUA_Value275;
  int anchor = (*p) == '^';
  LUA_IntegerTypeDef n = 0;
  int changed = 0;
  LUA_MatchStateTypeDef ms;
  LUA_AuxBufferTypeDef b;
  int LUA_Value278 = !(!__builtin_expect(((((tr == 3) || (tr == 4)) || (tr == 6)) || (tr == 5)) != 0, 1));
  if (!LUA_Value278)
  {
    LUA_StatusTypeDef LUA_Status277 = LUA_AUX_TypeError(L, 3, "string/function/table");
    if (LUA_Status277 != 0)
    {
      return LUA_Status277;
    }
    LUA_Value278 = !(!0);
  }
  (void) LUA_Value278;
  LUA_StatusTypeDef LUA_Status279 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status279 != 0)
  {
    return LUA_Status279;
  }
  if (anchor)
  {
    {
      p++;
      lp--;
    }
  }
  LUA_PRIVATE_STRLIB_Prepstate(&ms, L, src, srcl, p, lp);
  {
    while (1)
    {
      if (!(n < max_s))
        break;
      {
        const char *e;
        LUA_PRIVATE_STRLIB_Reprepstate(&ms);
        const char *LUA_Value281;
        LUA_StatusTypeDef LUA_Status282 = LUA_PRIVATE_STRLIB_Match(&LUA_Value281, &ms, src, p);
        if (LUA_Status282 != 0)
        {
          return LUA_Status282;
        }
        if (((e = LUA_Value281) != 0) && (e != lastmatch))
        {
          {
            n++;
            int LUA_Value283;
            LUA_StatusTypeDef LUA_Status284 = LUA_PRIVATE_STRLIB_Add_value(&LUA_Value283, &ms, &b, src, e, tr);
            if (LUA_Status284 != 0)
            {
              return LUA_Status284;
            }
            changed = LUA_Value283 || changed;
            src = (lastmatch = e);
          }
        }
        else
        {
          if (src < ms.src_end)
          {
            int LUA_Value287 = !(!((&b)->n < (&b)->size));
            if (!LUA_Value287)
            {
              char *LUA_Value285;
              LUA_StatusTypeDef LUA_Status286 = LUA_AUX_PrepBuffSize(&LUA_Value285, &b, 1);
              if (LUA_Status286 != 0)
              {
                return LUA_Status286;
              }
              LUA_Value287 = !(!LUA_Value285);
            }
            (void) LUA_Value287;
            (&b)->b[(&b)->n++] = *(src++);
          }
          else
          {
            break;
          }
        }
        if (anchor)
        {
          break;
        }
      }
      LUA_Continue280:
      {
        ;
      }

    }

  }
  if (!changed)
  {
    LUA_StatusTypeDef LUA_Status288 = LUA_PushValue(L, 1);
    if (LUA_Status288 != 0)
    {
      return LUA_Status288;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status289 = LUA_AUX_AddLString(&b, src, (size_t) (ms.src_end - src));
      if (LUA_Status289 != 0)
      {
        return LUA_Status289;
      }
      LUA_StatusTypeDef LUA_Status290 = LUA_AUX_PushResult(&b);
      if (LUA_Status290 != 0)
      {
        return LUA_Status290;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status291 = LUA_PushInteger(L, n);
  if (LUA_Status291 != 0)
  {
    return LUA_Status291;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Addquoted(LUA_AuxBufferTypeDef *b, const char *s, size_t len)
{
  int LUA_Value294 = !(!(b->n < b->size));
  if (!LUA_Value294)
  {
    char *LUA_Value292;
    LUA_StatusTypeDef LUA_Status293 = LUA_AUX_PrepBuffSize(&LUA_Value292, b, 1);
    if (LUA_Status293 != 0)
    {
      return LUA_Status293;
    }
    LUA_Value294 = !(!LUA_Value292);
  }
  (void) LUA_Value294;
  b->b[b->n++] = '"';
  {
    while (1)
    {
      if (!(len--))
        break;
      {
        if ((((*s) == '"') || ((*s) == '\\')) || ((*s) == '\n'))
        {
          {
            int LUA_Value298 = !(!(b->n < b->size));
            if (!LUA_Value298)
            {
              char *LUA_Value296;
              LUA_StatusTypeDef LUA_Status297 = LUA_AUX_PrepBuffSize(&LUA_Value296, b, 1);
              if (LUA_Status297 != 0)
              {
                return LUA_Status297;
              }
              LUA_Value298 = !(!LUA_Value296);
            }
            (void) LUA_Value298;
            b->b[b->n++] = '\\';
            int LUA_Value301 = !(!(b->n < b->size));
            if (!LUA_Value301)
            {
              char *LUA_Value299;
              LUA_StatusTypeDef LUA_Status300 = LUA_AUX_PrepBuffSize(&LUA_Value299, b, 1);
              if (LUA_Status300 != 0)
              {
                return LUA_Status300;
              }
              LUA_Value301 = !(!LUA_Value299);
            }
            (void) LUA_Value301;
            b->b[b->n++] = *s;
          }
        }
        else
        {
          if (iscntrl((unsigned char) (*s)))
          {
            {
              char buff[10];
              if (!isdigit((unsigned char) (*(s + 1))))
              {
                snprintf(buff, sizeof(buff), "\\%d", (int) ((unsigned char) (*s)));
              }
              else
              {
                snprintf(buff, sizeof(buff), "\\%03d", (int) ((unsigned char) (*s)));
              }
              LUA_StatusTypeDef LUA_Status302 = LUA_AUX_AddString(b, buff);
              if (LUA_Status302 != 0)
              {
                return LUA_Status302;
              }
            }
          }
          else
          {
            int LUA_Value305 = !(!(b->n < b->size));
            if (!LUA_Value305)
            {
              char *LUA_Value303;
              LUA_StatusTypeDef LUA_Status304 = LUA_AUX_PrepBuffSize(&LUA_Value303, b, 1);
              if (LUA_Status304 != 0)
              {
                return LUA_Status304;
              }
              LUA_Value305 = !(!LUA_Value303);
            }
            (void) LUA_Value305;
            b->b[b->n++] = *s;
          }
        }
        s++;
      }
      LUA_Continue295:
      {
        ;
      }

    }

  }
  int LUA_Value308 = !(!(b->n < b->size));
  if (!LUA_Value308)
  {
    char *LUA_Value306;
    LUA_StatusTypeDef LUA_Status307 = LUA_AUX_PrepBuffSize(&LUA_Value306, b, 1);
    if (LUA_Status307 != 0)
    {
      return LUA_Status307;
    }
    LUA_Value308 = !(!LUA_Value306);
  }
  (void) LUA_Value308;
  b->b[b->n++] = '"';
  return 0;
}


static int LUA_PRIVATE_STRLIB_Quotefloat(LUA_StateTypeDef *L, char *buff, LUA_NumberTypeDef n)
{
  const char *s;
  if (n == ((LUA_NumberTypeDef) HUGE_VAL))
  {
    s = "1e9999";
  }
  else
  {
    if (n == (-((LUA_NumberTypeDef) HUGE_VAL)))
    {
      s = "-1e9999";
    }
    else
    {
      if (n != n)
      {
        s = "(0/0)";
      }
      else
      {
        {
          (void) L;
          int nb = snprintf(buff, 120, "%a", (double) n);
          if (memchr(buff, '.', (unsigned int) nb) == 0)
          {
            {
              char point = localeconv()->decimal_point[0];
              char *ppoint = (char *) memchr(buff, point, (unsigned int) nb);
              if (ppoint)
              {
                *ppoint = '.';
              }
            }
          }
          return nb;
        }
      }
    }
  }
  return snprintf(buff, 120, "%s", s);
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Addliteral(LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *b, int arg)
{
  int LUA_Value309;
  LUA_StatusTypeDef LUA_Status310 = LUA_Type(&LUA_Value309, L, arg);
  if (LUA_Status310 != 0)
  {
    return LUA_Status310;
  }
  switch (LUA_Value309)
  {
    {
      case 4:
        ;
      {
        size_t len;
        const char *LUA_Value311;
        LUA_StatusTypeDef LUA_Status312 = LUA_ToLString(&LUA_Value311, L, arg, &len);
        if (LUA_Status312 != 0)
        {
          return LUA_Status312;
        }
        const char *s = LUA_Value311;
        LUA_StatusTypeDef LUA_Status313 = LUA_PRIVATE_STRLIB_Addquoted(b, s, len);
        if (LUA_Status313 != 0)
        {
          return LUA_Status313;
        }
        break;
      }

      case 3:
        ;
      {
        char *LUA_Value314;
        LUA_StatusTypeDef LUA_Status315 = LUA_AUX_PrepBuffSize(&LUA_Value314, b, 120);
        if (LUA_Status315 != 0)
        {
          return LUA_Status315;
        }
        char *buff = LUA_Value314;
        int nb;
        int LUA_Value316;
        LUA_StatusTypeDef LUA_Status317 = LUA_IsInteger(&LUA_Value316, L, arg);
        if (LUA_Status317 != 0)
        {
          return LUA_Status317;
        }
        if (!LUA_Value316)
        {
          LUA_NumberTypeDef LUA_Value318;
          LUA_StatusTypeDef LUA_Status319 = LUA_ToNumberX(&LUA_Value318, L, arg, 0);
          if (LUA_Status319 != 0)
          {
            return LUA_Status319;
          }
          nb = LUA_PRIVATE_STRLIB_Quotefloat(L, buff, LUA_Value318);
        }
        else
        {
          {
            LUA_IntegerTypeDef LUA_Value320;
            LUA_StatusTypeDef LUA_Status321 = LUA_ToIntegerX(&LUA_Value320, L, arg, 0);
            if (LUA_Status321 != 0)
            {
              return LUA_Status321;
            }
            LUA_IntegerTypeDef n = LUA_Value320;
            const char *format = (n == LLONG_MIN) ? ("0x%llx") : ("%lld");
            nb = snprintf(buff, 120, format, (long long) n);
          }
        }
        b->n += (unsigned int) nb;
        break;
      }

      case 0:
        ;

      case 1:
        ;
      {
        const char *LUA_Value322;
        LUA_StatusTypeDef LUA_Status323 = LUA_AUX_ToLString(&LUA_Value322, L, arg, 0);
        if (LUA_Status323 != 0)
        {
          return LUA_Status323;
        }
        LUA_Value322;
        LUA_StatusTypeDef LUA_Status324 = LUA_AUX_AddValue(b);
        if (LUA_Status324 != 0)
        {
          return LUA_Status324;
        }
        break;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status325 = LUA_AUX_ArgError(L, arg, "value has no literal form");
        if (LUA_Status325 != 0)
        {
          return LUA_Status325;
        }
      }

    }
  }

  return 0;
}


static const char *LUA_PRIVATE_STRLIB_Get2digits(const char *s)
{
  if (isdigit((unsigned char) (*s)))
  {
    {
      s++;
      if (isdigit((unsigned char) (*s)))
      {
        s++;
      }
    }
  }
  return s;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Checkformat(LUA_StateTypeDef *L, const char *form, const char *flags, int precision)
{
  const char *spec = form + 1;
  spec += strspn(spec, flags);
  if ((*spec) != '0')
  {
    {
      spec = LUA_PRIVATE_STRLIB_Get2digits(spec);
      if (((*spec) == '.') && precision)
      {
        {
          spec++;
          spec = LUA_PRIVATE_STRLIB_Get2digits(spec);
        }
      }
    }
  }
  if (!isalpha((unsigned char) (*spec)))
  {
    LUA_StatusTypeDef LUA_Status326 = LUA_AUX_Error(L, "invalid conversion specification: '%s'", form);
    if (LUA_Status326 != 0)
    {
      return LUA_Status326;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Getformat(const char **pResult, LUA_StateTypeDef *L, const char *strfrmt, char *form)
{
  size_t len = strspn(strfrmt, "-+#0 123456789.");
  len++;
  if (len >= (32 - 10))
  {
    LUA_StatusTypeDef LUA_Status327 = LUA_AUX_Error(L, "invalid format (too long)");
    if (LUA_Status327 != 0)
    {
      return LUA_Status327;
    }
  }
  *(form++) = '%';
  memcpy(form, strfrmt, len * (sizeof(char)));
  *(form + len) = '\0';
  *pResult = (strfrmt + len) - 1;
  return 0;
  return 0;
}


static void LUA_PRIVATE_STRLIB_Addlenmod(char *form, const char *lenmod)
{
  size_t l = strlen(form);
  size_t lm = strlen(lenmod);
  char spec = form[l - 1];
  strcpy((form + l) - 1, lenmod);
  form[(l + lm) - 1] = spec;
  form[l + lm] = '\0';
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_format(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value328;
  LUA_StatusTypeDef LUA_Status329 = LUA_GetTop(&LUA_Value328, L);
  if (LUA_Status329 != 0)
  {
    return LUA_Status329;
  }
  int top = LUA_Value328;
  int arg = 1;
  size_t sfl;
  const char *LUA_Value330;
  LUA_StatusTypeDef LUA_Status331 = LUA_AUX_CheckLString(&LUA_Value330, L, arg, &sfl);
  if (LUA_Status331 != 0)
  {
    return LUA_Status331;
  }
  const char *strfrmt = LUA_Value330;
  const char *strfrmt_end = strfrmt + sfl;
  const char *flags;
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status332 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status332 != 0)
  {
    return LUA_Status332;
  }
  {
    while (1)
    {
      if (!(strfrmt < strfrmt_end))
        break;
      {
        if ((*strfrmt) != '%')
        {
          int LUA_Value336 = !(!((&b)->n < (&b)->size));
          if (!LUA_Value336)
          {
            char *LUA_Value334;
            LUA_StatusTypeDef LUA_Status335 = LUA_AUX_PrepBuffSize(&LUA_Value334, &b, 1);
            if (LUA_Status335 != 0)
            {
              return LUA_Status335;
            }
            LUA_Value336 = !(!LUA_Value334);
          }
          (void) LUA_Value336;
          (&b)->b[(&b)->n++] = *(strfrmt++);
        }
        else
        {
          if ((*(++strfrmt)) == '%')
          {
            int LUA_Value339 = !(!((&b)->n < (&b)->size));
            if (!LUA_Value339)
            {
              char *LUA_Value337;
              LUA_StatusTypeDef LUA_Status338 = LUA_AUX_PrepBuffSize(&LUA_Value337, &b, 1);
              if (LUA_Status338 != 0)
              {
                return LUA_Status338;
              }
              LUA_Value339 = !(!LUA_Value337);
            }
            (void) LUA_Value339;
            (&b)->b[(&b)->n++] = *(strfrmt++);
          }
          else
          {
            {
              char form[32];
              unsigned maxitem = 120;
              char *LUA_Value340;
              LUA_StatusTypeDef LUA_Status341 = LUA_AUX_PrepBuffSize(&LUA_Value340, &b, maxitem);
              if (LUA_Status341 != 0)
              {
                return LUA_Status341;
              }
              char *buff = LUA_Value340;
              int nb = 0;
              if ((++arg) > top)
              {
                LUA_StatusTypeDef LUA_Status342 = LUA_AUX_ArgError(L, arg, "no value");
                if (LUA_Status342 != 0)
                {
                  return LUA_Status342;
                }
                *pResult = 0;
                return 0;
              }
              const char *LUA_Value343;
              LUA_StatusTypeDef LUA_Status344 = LUA_PRIVATE_STRLIB_Getformat(&LUA_Value343, L, strfrmt, form);
              if (LUA_Status344 != 0)
              {
                return LUA_Status344;
              }
              strfrmt = LUA_Value343;
              switch (*(strfrmt++))
              {
                {
                  case 'c':
                    ;
                  {
                    LUA_StatusTypeDef LUA_Status345 = LUA_PRIVATE_STRLIB_Checkformat(L, form, "-", 0);
                    if (LUA_Status345 != 0)
                    {
                      return LUA_Status345;
                    }
                    LUA_IntegerTypeDef LUA_Value346;
                    LUA_StatusTypeDef LUA_Status347 = LUA_AUX_CheckInteger(&LUA_Value346, L, arg);
                    if (LUA_Status347 != 0)
                    {
                      return LUA_Status347;
                    }
                    nb = snprintf(buff, maxitem, form, (int) LUA_Value346);
                    break;
                  }

                  case 'd':
                    ;

                  case 'i':
                    ;
                    flags = "-+0 ";
                    goto intcase;

                  case 'u':
                    ;
                    flags = "-0";
                    goto intcase;

                  case 'o':
                    ;

                  case 'x':
                    ;

                  case 'X':
                    ;
                    flags = "-#0";
                    intcase:
                  {
                    {
                      LUA_IntegerTypeDef LUA_Value348;
                      LUA_StatusTypeDef LUA_Status349 = LUA_AUX_CheckInteger(&LUA_Value348, L, arg);
                      if (LUA_Status349 != 0)
                      {
                        return LUA_Status349;
                      }
                      LUA_IntegerTypeDef n = LUA_Value348;
                      LUA_StatusTypeDef LUA_Status350 = LUA_PRIVATE_STRLIB_Checkformat(L, form, flags, 1);
                      if (LUA_Status350 != 0)
                      {
                        return LUA_Status350;
                      }
                      LUA_PRIVATE_STRLIB_Addlenmod(form, "ll");
                      nb = snprintf(buff, maxitem, form, (long long) n);
                      break;
                    }
                  }


                  case 'a':
                    ;

                  case 'A':
                    ;
                    LUA_StatusTypeDef LUA_Status351 = LUA_PRIVATE_STRLIB_Checkformat(L, form, "-+#0 ", 1);
                    if (LUA_Status351 != 0)
                  {
                    return LUA_Status351;
                  }
                    LUA_PRIVATE_STRLIB_Addlenmod(form, "");
                    (void) L;
                    LUA_NumberTypeDef LUA_Value352;
                    LUA_StatusTypeDef LUA_Status353 = LUA_AUX_CheckNumber(&LUA_Value352, L, arg);
                    if (LUA_Status353 != 0)
                  {
                    return LUA_Status353;
                  }
                    nb = snprintf(buff, maxitem, form, (double) LUA_Value352);
                    break;

                  case 'f':
                    ;
                    maxitem = 110 + DBL_MAX_10_EXP;
                    char *LUA_Value354;
                    LUA_StatusTypeDef LUA_Status355 = LUA_AUX_PrepBuffSize(&LUA_Value354, &b, maxitem);
                    if (LUA_Status355 != 0)
                  {
                    return LUA_Status355;
                  }
                    buff = LUA_Value354;

                  case 'e':
                    ;

                  case 'E':
                    ;

                  case 'g':
                    ;

                  case 'G':
                    ;
                  {
                    LUA_NumberTypeDef LUA_Value356;
                    LUA_StatusTypeDef LUA_Status357 = LUA_AUX_CheckNumber(&LUA_Value356, L, arg);
                    if (LUA_Status357 != 0)
                    {
                      return LUA_Status357;
                    }
                    LUA_NumberTypeDef n = LUA_Value356;
                    LUA_StatusTypeDef LUA_Status358 = LUA_PRIVATE_STRLIB_Checkformat(L, form, "-+#0 ", 1);
                    if (LUA_Status358 != 0)
                    {
                      return LUA_Status358;
                    }
                    LUA_PRIVATE_STRLIB_Addlenmod(form, "");
                    nb = snprintf(buff, maxitem, form, (double) n);
                    break;
                  }

                  case 'p':
                    ;
                  {
                    const void *LUA_Value359;
                    LUA_StatusTypeDef LUA_Status360 = LUA_TopOinter(&LUA_Value359, L, arg);
                    if (LUA_Status360 != 0)
                    {
                      return LUA_Status360;
                    }
                    const void *p = LUA_Value359;
                    LUA_StatusTypeDef LUA_Status361 = LUA_PRIVATE_STRLIB_Checkformat(L, form, "-", 0);
                    if (LUA_Status361 != 0)
                    {
                      return LUA_Status361;
                    }
                    if (p == 0)
                    {
                      {
                        p = "(null)";
                        form[strlen(form) - 1] = 's';
                      }
                    }
                    nb = snprintf(buff, maxitem, form, p);
                    break;
                  }

                  case 'q':
                    ;
                  {
                    if (form[2] != '\0')
                    {
                      LUA_StatusTypeDef LUA_Status362 = LUA_AUX_Error(L, "specifier '%%q' cannot have modifiers");
                      if (LUA_Status362 != 0)
                      {
                        return LUA_Status362;
                      }
                      *pResult = 0;
                      return 0;
                    }
                    LUA_StatusTypeDef LUA_Status363 = LUA_PRIVATE_STRLIB_Addliteral(L, &b, arg);
                    if (LUA_Status363 != 0)
                    {
                      return LUA_Status363;
                    }
                    break;
                  }

                  case 's':
                    ;
                  {
                    size_t l;
                    const char *LUA_Value364;
                    LUA_StatusTypeDef LUA_Status365 = LUA_AUX_ToLString(&LUA_Value364, L, arg, &l);
                    if (LUA_Status365 != 0)
                    {
                      return LUA_Status365;
                    }
                    const char *s = LUA_Value364;
                    if (form[2] == '\0')
                    {
                      LUA_StatusTypeDef LUA_Status366 = LUA_AUX_AddValue(&b);
                      if (LUA_Status366 != 0)
                      {
                        return LUA_Status366;
                      }
                    }
                    else
                    {
                      {
                        int LUA_Value368 = !(!__builtin_expect((l == strlen(s)) != 0, 1));
                        if (!LUA_Value368)
                        {
                          LUA_StatusTypeDef LUA_Status367 = LUA_AUX_ArgError(L, arg, "string contains zeros");
                          if (LUA_Status367 != 0)
                          {
                            return LUA_Status367;
                          }
                          LUA_Value368 = !(!0);
                        }
                        (void) LUA_Value368;
                        LUA_StatusTypeDef LUA_Status369 = LUA_PRIVATE_STRLIB_Checkformat(L, form, "-", 1);
                        if (LUA_Status369 != 0)
                        {
                          return LUA_Status369;
                        }
                        if ((strchr(form, '.') == 0) && (l >= 100))
                        {
                          {
                            LUA_StatusTypeDef LUA_Status370 = LUA_AUX_AddValue(&b);
                            if (LUA_Status370 != 0)
                            {
                              return LUA_Status370;
                            }
                          }
                        }
                        else
                        {
                          {
                            nb = snprintf(buff, maxitem, form, s);
                            LUA_StatusTypeDef LUA_Status371 = LUA_SetTop(L, (-1) - 1);
                            if (LUA_Status371 != 0)
                            {
                              return LUA_Status371;
                            }
                          }
                        }
                      }
                    }
                    break;
                  }

                  default:
                    ;
                  {
                    LUA_StatusTypeDef LUA_Status372 = LUA_AUX_Error(L, "invalid conversion '%s' to 'format'", form);
                    if (LUA_Status372 != 0)
                    {
                      return LUA_Status372;
                    }
                    *pResult = 0;
                    return 0;
                  }

                }
              }

              (void) 0;
              (&b)->n += (unsigned int) nb;
            }
          }
        }
      }
      LUA_Continue333:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status373 = LUA_AUX_PushResult(&b);
  if (LUA_Status373 != 0)
  {
    return LUA_Status373;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static const union 
{
  int dummy;
  char little;
} nativeendian = {1};
typedef struct LUA_HeaderTypeDef
{
  LUA_StateTypeDef *L;
  int islittle;
  unsigned maxalign;
} LUA_HeaderTypeDef;
typedef enum LUA_KOptionTypeDef
{
  Kint,
  Kuint,
  Kfloat,
  Knumber,
  Kdouble,
  Kchar,
  Kstring,
  Kzstr,
  Kpadding,
  Kpaddalign,
  Knop
} LUA_KOptionTypeDef;
static int LUA_PRIVATE_STRLIB_Digit(int c)
{
  return ('0' <= c) && (c <= '9');
}


static size_t LUA_PRIVATE_STRLIB_Getnum(const char **fmt, size_t df)
{
  if (!LUA_PRIVATE_STRLIB_Digit(*(*fmt)))
  {
    return df;
  }
  else
  {
    {
      size_t a = 0;
      while (1)
      {
        {
          a = (a * 10) + ((unsigned int) ((*((*fmt)++)) - '0'));
        }
        LUA_Continue374:
        {
          if (!(LUA_PRIVATE_STRLIB_Digit(*(*fmt)) && (a <= (((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - 9) / 10))))
            break;
        }

      }

      return a;
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Getnumlimit(unsigned *pResult, LUA_HeaderTypeDef *h, const char **fmt, size_t df)
{
  size_t sz = LUA_PRIVATE_STRLIB_Getnum(fmt, df);
  if (__builtin_expect(((sz - 1u) >= 16) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status375 = LUA_AUX_Error(h->L, "integral size (%d) out of limits [1,%d]", sz, 16);
    if (LUA_Status375 != 0)
    {
      return LUA_Status375;
    }
    *pResult = (unsigned int) 0;
    return 0;
  }
  *pResult = (unsigned int) sz;
  return 0;
  return 0;
}


static void LUA_PRIVATE_STRLIB_Initheader(LUA_StateTypeDef *L, LUA_HeaderTypeDef *h)
{
  h->L = L;
  h->islittle = nativeendian.little;
  h->maxalign = 1;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Getoption(LUA_KOptionTypeDef *pResult, LUA_HeaderTypeDef *h, const char **fmt, size_t *size)
{
  struct cD
  {
    char c;
    union 
    {
      long double u;
      void *s;
      long long l;
    } u;
  };
  int opt = *((*fmt)++);
  *size = 0;
  switch (opt)
  {
    {
      case 'b':
        ;
        *size = sizeof(char);
        *pResult = Kint;
        return 0;

      case 'B':
        ;
        *size = sizeof(char);
        *pResult = Kuint;
        return 0;

      case 'h':
        ;
        *size = sizeof(short);
        *pResult = Kint;
        return 0;

      case 'H':
        ;
        *size = sizeof(short);
        *pResult = Kuint;
        return 0;

      case 'l':
        ;
        *size = sizeof(long);
        *pResult = Kint;
        return 0;

      case 'L':
        ;
        *size = sizeof(long);
        *pResult = Kuint;
        return 0;

      case 'j':
        ;
        *size = sizeof(LUA_IntegerTypeDef);
        *pResult = Kint;
        return 0;

      case 'J':
        ;
        *size = sizeof(LUA_IntegerTypeDef);
        *pResult = Kuint;
        return 0;

      case 'T':
        ;
        *size = sizeof(size_t);
        *pResult = Kuint;
        return 0;

      case 'f':
        ;
        *size = sizeof(float);
        *pResult = Kfloat;
        return 0;

      case 'n':
        ;
        *size = sizeof(LUA_NumberTypeDef);
        *pResult = Knumber;
        return 0;

      case 'd':
        ;
        *size = sizeof(double);
        *pResult = Kdouble;
        return 0;

      case 'i':
        ;
        unsigned LUA_Value376;
        LUA_StatusTypeDef LUA_Status377 = LUA_PRIVATE_STRLIB_Getnumlimit(&LUA_Value376, h, fmt, sizeof(int));
        if (LUA_Status377 != 0)
      {
        return LUA_Status377;
      }
        *size = LUA_Value376;
        *pResult = Kint;
        return 0;

      case 'I':
        ;
        unsigned LUA_Value378;
        LUA_StatusTypeDef LUA_Status379 = LUA_PRIVATE_STRLIB_Getnumlimit(&LUA_Value378, h, fmt, sizeof(int));
        if (LUA_Status379 != 0)
      {
        return LUA_Status379;
      }
        *size = LUA_Value378;
        *pResult = Kuint;
        return 0;

      case 's':
        ;
        unsigned LUA_Value380;
        LUA_StatusTypeDef LUA_Status381 = LUA_PRIVATE_STRLIB_Getnumlimit(&LUA_Value380, h, fmt, sizeof(size_t));
        if (LUA_Status381 != 0)
      {
        return LUA_Status381;
      }
        *size = LUA_Value380;
        *pResult = Kstring;
        return 0;

      case 'c':
        ;
        *size = LUA_PRIVATE_STRLIB_Getnum(fmt, (size_t) (-1));
        if (__builtin_expect(((*size) == ((size_t) (-1))) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status382 = LUA_AUX_Error(h->L, "missing size for format option 'c'");
        if (LUA_Status382 != 0)
        {
          return LUA_Status382;
        }
      }
        *pResult = Kchar;
        return 0;

      case 'z':
        ;
        *pResult = Kzstr;
        return 0;

      case 'x':
        ;
        *size = 1;
        *pResult = Kpadding;
        return 0;

      case 'X':
        ;
        *pResult = Kpaddalign;
        return 0;

      case ' ':
        ;
        break;

      case '<':
        ;
        h->islittle = 1;
        break;

      case '>':
        ;
        h->islittle = 0;
        break;

      case '=':
        ;
        h->islittle = nativeendian.little;
        break;

      case '!':
        ;
      {
        const size_t maxalign = offsetof(struct cD, u);
        unsigned LUA_Value383;
        LUA_StatusTypeDef LUA_Status384 = LUA_PRIVATE_STRLIB_Getnumlimit(&LUA_Value383, h, fmt, maxalign);
        if (LUA_Status384 != 0)
        {
          return LUA_Status384;
        }
        h->maxalign = LUA_Value383;
        break;
      }

      default:
        ;
        LUA_StatusTypeDef LUA_Status385 = LUA_AUX_Error(h->L, "invalid format option '%c'", opt);
        if (LUA_Status385 != 0)
      {
        return LUA_Status385;
      }

    }
  }

  *pResult = Knop;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Getdetails(LUA_KOptionTypeDef *pResult, LUA_HeaderTypeDef *h, size_t totalsize, const char **fmt, size_t *psize, unsigned *ntoalign)
{
  LUA_KOptionTypeDef LUA_Value386;
  LUA_StatusTypeDef LUA_Status387 = LUA_PRIVATE_STRLIB_Getoption(&LUA_Value386, h, fmt, psize);
  if (LUA_Status387 != 0)
  {
    return LUA_Status387;
  }
  LUA_KOptionTypeDef opt = LUA_Value386;
  size_t align = *psize;
  if (opt == Kpaddalign)
  {
    {
      int LUA_Value390 = !(!((*(*fmt)) == '\0'));
      if (!LUA_Value390)
      {
        LUA_KOptionTypeDef LUA_Value388;
        LUA_StatusTypeDef LUA_Status389 = LUA_PRIVATE_STRLIB_Getoption(&LUA_Value388, h, fmt, &align);
        if (LUA_Status389 != 0)
        {
          return LUA_Status389;
        }
        LUA_Value390 = !(!(LUA_Value388 == Kchar));
      }
      if (LUA_Value390 || (align == 0))
      {
        LUA_StatusTypeDef LUA_Status391 = LUA_AUX_ArgError(h->L, 1, "invalid next option for option 'X'");
        if (LUA_Status391 != 0)
        {
          return LUA_Status391;
        }
      }
    }
  }
  if ((align <= 1) || (opt == Kchar))
  {
    *ntoalign = 0;
  }
  else
  {
    {
      if (align > h->maxalign)
      {
        align = h->maxalign;
      }
      if (__builtin_expect((!((align & (align - 1)) == 0)) != 0, 0))
      {
        {
          *ntoalign = 0;
          LUA_StatusTypeDef LUA_Status392 = LUA_AUX_ArgError(h->L, 1, "format asks for alignment not power of 2");
          if (LUA_Status392 != 0)
          {
            return LUA_Status392;
          }
        }
      }
      else
      {
        {
          unsigned szmoda = (unsigned int) (totalsize & (align - 1));
          *ntoalign = (unsigned int) ((align - szmoda) & (align - 1));
        }
      }
    }
  }
  *pResult = opt;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Packint(LUA_AuxBufferTypeDef *b, LUA_UnsignedTypeDef n, int islittle, unsigned size, int neg)
{
  char *LUA_Value393;
  LUA_StatusTypeDef LUA_Status394 = LUA_AUX_PrepBuffSize(&LUA_Value393, b, size);
  if (LUA_Status394 != 0)
  {
    return LUA_Status394;
  }
  char *buff = LUA_Value393;
  unsigned i;
  buff[(islittle) ? (0) : (size - 1)] = (char) (n & ((1 << CHAR_BIT) - 1));
  {
    i = 1;
    while (1)
    {
      if (!(i < size))
        break;
      {
        n >>= CHAR_BIT;
        buff[(islittle) ? (i) : ((size - 1) - i)] = (char) (n & ((1 << CHAR_BIT) - 1));
      }
      LUA_Continue395:
      {
        i++;
      }

    }

  }
  if (neg && (size > ((int) (sizeof(LUA_IntegerTypeDef)))))
  {
    {
      {
        i = (int) (sizeof(LUA_IntegerTypeDef));
        while (1)
        {
          if (!(i < size))
            break;
          buff[(islittle) ? (i) : ((size - 1) - i)] = (char) ((1 << CHAR_BIT) - 1);
          LUA_Continue396:
          {
            i++;
          }

        }

      }
    }
  }
  b->n += size;
  return 0;
}


static void LUA_PRIVATE_STRLIB_Copywithendian(char *dest, const char *src, unsigned size, int islittle)
{
  if (islittle == nativeendian.little)
  {
    memcpy(dest, src, size);
  }
  else
  {
    {
      dest += size - 1;
      {
        while (1)
        {
          if (!((size--) != 0))
            break;
          *(dest--) = *(src++);
          LUA_Continue397:
          {
            ;
          }

        }

      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_pack(int *pResult, LUA_StateTypeDef *L)
{
  LUA_AuxBufferTypeDef b;
  LUA_HeaderTypeDef h;
  const char *LUA_Value398;
  LUA_StatusTypeDef LUA_Status399 = LUA_AUX_CheckLString(&LUA_Value398, L, 1, 0);
  if (LUA_Status399 != 0)
  {
    return LUA_Status399;
  }
  const char *fmt = LUA_Value398;
  int arg = 1;
  size_t totalsize = 0;
  LUA_PRIVATE_STRLIB_Initheader(L, &h);
  LUA_StatusTypeDef LUA_Status400 = LUA_PushNil(L);
  if (LUA_Status400 != 0)
  {
    return LUA_Status400;
  }
  LUA_StatusTypeDef LUA_Status401 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status401 != 0)
  {
    return LUA_Status401;
  }
  {
    while (1)
    {
      if (!((*fmt) != '\0'))
        break;
      {
        unsigned ntoalign;
        size_t size;
        LUA_KOptionTypeDef LUA_Value403;
        LUA_StatusTypeDef LUA_Status404 = LUA_PRIVATE_STRLIB_Getdetails(&LUA_Value403, &h, totalsize, &fmt, &size, &ntoalign);
        if (LUA_Status404 != 0)
        {
          return LUA_Status404;
        }
        LUA_KOptionTypeDef opt = LUA_Value403;
        int LUA_Value406 = !(!__builtin_expect(((size + ntoalign) <= ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - totalsize)) != 0, 1));
        if (!LUA_Value406)
        {
          LUA_StatusTypeDef LUA_Status405 = LUA_AUX_ArgError(L, arg, "result too long");
          if (LUA_Status405 != 0)
          {
            return LUA_Status405;
          }
          LUA_Value406 = !(!0);
        }
        (void) LUA_Value406;
        totalsize += ntoalign + size;
        {
          while (1)
          {
            if (!((ntoalign--) > 0))
              break;
            int LUA_Value410 = !(!((&b)->n < (&b)->size));
            if (!LUA_Value410)
            {
              char *LUA_Value408;
              LUA_StatusTypeDef LUA_Status409 = LUA_AUX_PrepBuffSize(&LUA_Value408, &b, 1);
              if (LUA_Status409 != 0)
              {
                return LUA_Status409;
              }
              LUA_Value410 = !(!LUA_Value408);
            }
            (void) LUA_Value410;
            (&b)->b[(&b)->n++] = 0x00;
            LUA_Continue407:
            {
              ;
            }

          }

        }
        arg++;
        switch (opt)
        {
          {
            case Kint:
              ;
            {
              LUA_IntegerTypeDef LUA_Value411;
              LUA_StatusTypeDef LUA_Status412 = LUA_AUX_CheckInteger(&LUA_Value411, L, arg);
              if (LUA_Status412 != 0)
              {
                return LUA_Status412;
              }
              LUA_IntegerTypeDef n = LUA_Value411;
              if (size < ((int) (sizeof(LUA_IntegerTypeDef))))
              {
                {
                  LUA_IntegerTypeDef lim = ((LUA_IntegerTypeDef) 1) << ((size * CHAR_BIT) - 1);
                  int LUA_Value414 = !(!__builtin_expect((((-lim) <= n) && (n < lim)) != 0, 1));
                  if (!LUA_Value414)
                  {
                    LUA_StatusTypeDef LUA_Status413 = LUA_AUX_ArgError(L, arg, "integer overflow");
                    if (LUA_Status413 != 0)
                    {
                      return LUA_Status413;
                    }
                    LUA_Value414 = !(!0);
                  }
                  (void) LUA_Value414;
                }
              }
              LUA_StatusTypeDef LUA_Status415 = LUA_PRIVATE_STRLIB_Packint(&b, (LUA_UnsignedTypeDef) n, h.islittle, (unsigned int) size, n < 0);
              if (LUA_Status415 != 0)
              {
                return LUA_Status415;
              }
              break;
            }

            case Kuint:
              ;
            {
              LUA_IntegerTypeDef LUA_Value416;
              LUA_StatusTypeDef LUA_Status417 = LUA_AUX_CheckInteger(&LUA_Value416, L, arg);
              if (LUA_Status417 != 0)
              {
                return LUA_Status417;
              }
              LUA_IntegerTypeDef n = LUA_Value416;
              if (size < ((int) (sizeof(LUA_IntegerTypeDef))))
              {
                int LUA_Value419 = !(!__builtin_expect((((LUA_UnsignedTypeDef) n) < (((LUA_UnsignedTypeDef) 1) << (size * CHAR_BIT))) != 0, 1));
                if (!LUA_Value419)
                {
                  LUA_StatusTypeDef LUA_Status418 = LUA_AUX_ArgError(L, arg, "unsigned overflow");
                  if (LUA_Status418 != 0)
                  {
                    return LUA_Status418;
                  }
                  LUA_Value419 = !(!0);
                }
                (void) LUA_Value419;
              }
              LUA_StatusTypeDef LUA_Status420 = LUA_PRIVATE_STRLIB_Packint(&b, (LUA_UnsignedTypeDef) n, h.islittle, (unsigned int) size, 0);
              if (LUA_Status420 != 0)
              {
                return LUA_Status420;
              }
              break;
            }

            case Kfloat:
              ;
            {
              LUA_NumberTypeDef LUA_Value421;
              LUA_StatusTypeDef LUA_Status422 = LUA_AUX_CheckNumber(&LUA_Value421, L, arg);
              if (LUA_Status422 != 0)
              {
                return LUA_Status422;
              }
              float f = (float) LUA_Value421;
              char *LUA_Value423;
              LUA_StatusTypeDef LUA_Status424 = LUA_AUX_PrepBuffSize(&LUA_Value423, &b, sizeof(f));
              if (LUA_Status424 != 0)
              {
                return LUA_Status424;
              }
              char *buff = LUA_Value423;
              LUA_PRIVATE_STRLIB_Copywithendian(buff, (char *) (&f), sizeof(f), h.islittle);
              (&b)->n += size;
              break;
            }

            case Knumber:
              ;
            {
              LUA_NumberTypeDef LUA_Value425;
              LUA_StatusTypeDef LUA_Status426 = LUA_AUX_CheckNumber(&LUA_Value425, L, arg);
              if (LUA_Status426 != 0)
              {
                return LUA_Status426;
              }
              LUA_NumberTypeDef f = LUA_Value425;
              char *LUA_Value427;
              LUA_StatusTypeDef LUA_Status428 = LUA_AUX_PrepBuffSize(&LUA_Value427, &b, sizeof(f));
              if (LUA_Status428 != 0)
              {
                return LUA_Status428;
              }
              char *buff = LUA_Value427;
              LUA_PRIVATE_STRLIB_Copywithendian(buff, (char *) (&f), sizeof(f), h.islittle);
              (&b)->n += size;
              break;
            }

            case Kdouble:
              ;
            {
              LUA_NumberTypeDef LUA_Value429;
              LUA_StatusTypeDef LUA_Status430 = LUA_AUX_CheckNumber(&LUA_Value429, L, arg);
              if (LUA_Status430 != 0)
              {
                return LUA_Status430;
              }
              double f = (double) LUA_Value429;
              char *LUA_Value431;
              LUA_StatusTypeDef LUA_Status432 = LUA_AUX_PrepBuffSize(&LUA_Value431, &b, sizeof(f));
              if (LUA_Status432 != 0)
              {
                return LUA_Status432;
              }
              char *buff = LUA_Value431;
              LUA_PRIVATE_STRLIB_Copywithendian(buff, (char *) (&f), sizeof(f), h.islittle);
              (&b)->n += size;
              break;
            }

            case Kchar:
              ;
            {
              size_t len;
              const char *LUA_Value433;
              LUA_StatusTypeDef LUA_Status434 = LUA_AUX_CheckLString(&LUA_Value433, L, arg, &len);
              if (LUA_Status434 != 0)
              {
                return LUA_Status434;
              }
              const char *s = LUA_Value433;
              int LUA_Value436 = !(!__builtin_expect((len <= size) != 0, 1));
              if (!LUA_Value436)
              {
                LUA_StatusTypeDef LUA_Status435 = LUA_AUX_ArgError(L, arg, "string longer than given size");
                if (LUA_Status435 != 0)
                {
                  return LUA_Status435;
                }
                LUA_Value436 = !(!0);
              }
              (void) LUA_Value436;
              LUA_StatusTypeDef LUA_Status437 = LUA_AUX_AddLString(&b, s, len);
              if (LUA_Status437 != 0)
              {
                return LUA_Status437;
              }
              if (len < size)
              {
                {
                  size_t psize = size - len;
                  char *LUA_Value438;
                  LUA_StatusTypeDef LUA_Status439 = LUA_AUX_PrepBuffSize(&LUA_Value438, &b, psize);
                  if (LUA_Status439 != 0)
                  {
                    return LUA_Status439;
                  }
                  char *buff = LUA_Value438;
                  memset(buff, 0x00, psize);
                  (&b)->n += psize;
                }
              }
              break;
            }

            case Kstring:
              ;
            {
              size_t len;
              const char *LUA_Value440;
              LUA_StatusTypeDef LUA_Status441 = LUA_AUX_CheckLString(&LUA_Value440, L, arg, &len);
              if (LUA_Status441 != 0)
              {
                return LUA_Status441;
              }
              const char *s = LUA_Value440;
              int LUA_Value443 = !(!__builtin_expect(((size >= (sizeof(LUA_UnsignedTypeDef))) || (len < (((LUA_UnsignedTypeDef) 1) << (size * CHAR_BIT)))) != 0, 1));
              if (!LUA_Value443)
              {
                LUA_StatusTypeDef LUA_Status442 = LUA_AUX_ArgError(L, arg, "string length does not fit in given size");
                if (LUA_Status442 != 0)
                {
                  return LUA_Status442;
                }
                LUA_Value443 = !(!0);
              }
              (void) LUA_Value443;
              LUA_StatusTypeDef LUA_Status444 = LUA_PRIVATE_STRLIB_Packint(&b, (LUA_UnsignedTypeDef) len, h.islittle, (unsigned int) size, 0);
              if (LUA_Status444 != 0)
              {
                return LUA_Status444;
              }
              LUA_StatusTypeDef LUA_Status445 = LUA_AUX_AddLString(&b, s, len);
              if (LUA_Status445 != 0)
              {
                return LUA_Status445;
              }
              totalsize += len;
              break;
            }

            case Kzstr:
              ;
            {
              size_t len;
              const char *LUA_Value446;
              LUA_StatusTypeDef LUA_Status447 = LUA_AUX_CheckLString(&LUA_Value446, L, arg, &len);
              if (LUA_Status447 != 0)
              {
                return LUA_Status447;
              }
              const char *s = LUA_Value446;
              int LUA_Value449 = !(!__builtin_expect((strlen(s) == len) != 0, 1));
              if (!LUA_Value449)
              {
                LUA_StatusTypeDef LUA_Status448 = LUA_AUX_ArgError(L, arg, "string contains zeros");
                if (LUA_Status448 != 0)
                {
                  return LUA_Status448;
                }
                LUA_Value449 = !(!0);
              }
              (void) LUA_Value449;
              LUA_StatusTypeDef LUA_Status450 = LUA_AUX_AddLString(&b, s, len);
              if (LUA_Status450 != 0)
              {
                return LUA_Status450;
              }
              int LUA_Value453 = !(!((&b)->n < (&b)->size));
              if (!LUA_Value453)
              {
                char *LUA_Value451;
                LUA_StatusTypeDef LUA_Status452 = LUA_AUX_PrepBuffSize(&LUA_Value451, &b, 1);
                if (LUA_Status452 != 0)
                {
                  return LUA_Status452;
                }
                LUA_Value453 = !(!LUA_Value451);
              }
              (void) LUA_Value453;
              (&b)->b[(&b)->n++] = '\0';
              totalsize += len + 1;
              break;
            }

            case Kpadding:
              ;
              int LUA_Value456 = !(!((&b)->n < (&b)->size));
              if (!LUA_Value456)
            {
              char *LUA_Value454;
              LUA_StatusTypeDef LUA_Status455 = LUA_AUX_PrepBuffSize(&LUA_Value454, &b, 1);
              if (LUA_Status455 != 0)
              {
                return LUA_Status455;
              }
              LUA_Value456 = !(!LUA_Value454);
            }
              (void) LUA_Value456;
              (&b)->b[(&b)->n++] = 0x00;

            case Kpaddalign:
              ;

            case Knop:
              ;
              arg--;
              break;

          }
        }

      }
      LUA_Continue402:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status457 = LUA_AUX_PushResult(&b);
  if (LUA_Status457 != 0)
  {
    return LUA_Status457;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_packsize(int *pResult, LUA_StateTypeDef *L)
{
  LUA_HeaderTypeDef h;
  const char *LUA_Value458;
  LUA_StatusTypeDef LUA_Status459 = LUA_AUX_CheckLString(&LUA_Value458, L, 1, 0);
  if (LUA_Status459 != 0)
  {
    return LUA_Status459;
  }
  const char *fmt = LUA_Value458;
  size_t totalsize = 0;
  LUA_PRIVATE_STRLIB_Initheader(L, &h);
  {
    while (1)
    {
      if (!((*fmt) != '\0'))
        break;
      {
        unsigned ntoalign;
        size_t size;
        LUA_KOptionTypeDef LUA_Value461;
        LUA_StatusTypeDef LUA_Status462 = LUA_PRIVATE_STRLIB_Getdetails(&LUA_Value461, &h, totalsize, &fmt, &size, &ntoalign);
        if (LUA_Status462 != 0)
        {
          return LUA_Status462;
        }
        LUA_KOptionTypeDef opt = LUA_Value461;
        int LUA_Value464 = !(!__builtin_expect(((opt != Kstring) && (opt != Kzstr)) != 0, 1));
        if (!LUA_Value464)
        {
          LUA_StatusTypeDef LUA_Status463 = LUA_AUX_ArgError(L, 1, "variable-length format");
          if (LUA_Status463 != 0)
          {
            return LUA_Status463;
          }
          LUA_Value464 = !(!0);
        }
        (void) LUA_Value464;
        size += ntoalign;
        int LUA_Value466 = !(!__builtin_expect((totalsize <= ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - size)) != 0, 1));
        if (!LUA_Value466)
        {
          LUA_StatusTypeDef LUA_Status465 = LUA_AUX_ArgError(L, 1, "format result too large");
          if (LUA_Status465 != 0)
          {
            return LUA_Status465;
          }
          LUA_Value466 = !(!0);
        }
        (void) LUA_Value466;
        totalsize += size;
      }
      LUA_Continue460:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status467 = LUA_PushInteger(L, (LUA_IntegerTypeDef) totalsize);
  if (LUA_Status467 != 0)
  {
    return LUA_Status467;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Unpackint(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, const char *str, int islittle, int size, int issigned)
{
  LUA_UnsignedTypeDef res = 0;
  int i;
  int limit = (size <= ((int) (sizeof(LUA_IntegerTypeDef)))) ? (size) : ((int) (sizeof(LUA_IntegerTypeDef)));
  {
    i = limit - 1;
    while (1)
    {
      if (!(i >= 0))
        break;
      {
        res <<= CHAR_BIT;
        res |= (LUA_UnsignedTypeDef) ((unsigned char) str[(islittle) ? (i) : ((size - 1) - i)]);
      }
      LUA_Continue468:
      {
        i--;
      }

    }

  }
  if (size < ((int) (sizeof(LUA_IntegerTypeDef))))
  {
    {
      if (issigned)
      {
        {
          LUA_UnsignedTypeDef mask = ((LUA_UnsignedTypeDef) 1) << ((size * CHAR_BIT) - 1);
          res = (res ^ mask) - mask;
        }
      }
    }
  }
  else
  {
    if (size > ((int) (sizeof(LUA_IntegerTypeDef))))
    {
      {
        int mask = ((!issigned) || (((LUA_IntegerTypeDef) res) >= 0)) ? (0) : ((1 << CHAR_BIT) - 1);
        {
          i = limit;
          while (1)
          {
            if (!(i < size))
              break;
            {
              if (__builtin_expect((((unsigned char) str[(islittle) ? (i) : ((size - 1) - i)]) != mask) != 0, 0))
              {
                LUA_StatusTypeDef LUA_Status470 = LUA_AUX_Error(L, "%d-byte integer does not fit into Lua Integer", size);
                if (LUA_Status470 != 0)
                {
                  return LUA_Status470;
                }
              }
            }
            LUA_Continue469:
            {
              i++;
            }

          }

        }
      }
    }
  }
  *pResult = (LUA_IntegerTypeDef) res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Str_unpack(int *pResult, LUA_StateTypeDef *L)
{
  LUA_HeaderTypeDef h;
  const char *LUA_Value471;
  LUA_StatusTypeDef LUA_Status472 = LUA_AUX_CheckLString(&LUA_Value471, L, 1, 0);
  if (LUA_Status472 != 0)
  {
    return LUA_Status472;
  }
  const char *fmt = LUA_Value471;
  size_t ld;
  const char *LUA_Value473;
  LUA_StatusTypeDef LUA_Status474 = LUA_AUX_CheckLString(&LUA_Value473, L, 2, &ld);
  if (LUA_Status474 != 0)
  {
    return LUA_Status474;
  }
  const char *data = LUA_Value473;
  LUA_IntegerTypeDef LUA_Value475;
  LUA_StatusTypeDef LUA_Status476 = LUA_AUX_OptInteger(&LUA_Value475, L, 3, 1);
  if (LUA_Status476 != 0)
  {
    return LUA_Status476;
  }
  size_t pos = LUA_PRIVATE_STRLIB_PosrelatI(LUA_Value475, ld) - 1;
  int n = 0;
  int LUA_Value478 = !(!__builtin_expect((pos <= ld) != 0, 1));
  if (!LUA_Value478)
  {
    LUA_StatusTypeDef LUA_Status477 = LUA_AUX_ArgError(L, 3, "initial position out of string");
    if (LUA_Status477 != 0)
    {
      return LUA_Status477;
    }
    LUA_Value478 = !(!0);
  }
  (void) LUA_Value478;
  LUA_PRIVATE_STRLIB_Initheader(L, &h);
  {
    while (1)
    {
      if (!((*fmt) != '\0'))
        break;
      {
        unsigned ntoalign;
        size_t size;
        LUA_KOptionTypeDef LUA_Value480;
        LUA_StatusTypeDef LUA_Status481 = LUA_PRIVATE_STRLIB_Getdetails(&LUA_Value480, &h, pos, &fmt, &size, &ntoalign);
        if (LUA_Status481 != 0)
        {
          return LUA_Status481;
        }
        LUA_KOptionTypeDef opt = LUA_Value480;
        int LUA_Value483 = !(!__builtin_expect(((ntoalign + size) <= (ld - pos)) != 0, 1));
        if (!LUA_Value483)
        {
          LUA_StatusTypeDef LUA_Status482 = LUA_AUX_ArgError(L, 2, "data string too short");
          if (LUA_Status482 != 0)
          {
            return LUA_Status482;
          }
          LUA_Value483 = !(!0);
        }
        (void) LUA_Value483;
        pos += ntoalign;
        LUA_StatusTypeDef LUA_Status484 = LUA_AUX_CheckStack(L, 2, "too many results");
        if (LUA_Status484 != 0)
        {
          return LUA_Status484;
        }
        n++;
        switch (opt)
        {
          {
            case Kint:
              ;

            case Kuint:
              ;
            {
              LUA_IntegerTypeDef LUA_Value485;
              LUA_StatusTypeDef LUA_Status486 = LUA_PRIVATE_STRLIB_Unpackint(&LUA_Value485, L, data + pos, h.islittle, (int) size, opt == Kint);
              if (LUA_Status486 != 0)
              {
                return LUA_Status486;
              }
              LUA_IntegerTypeDef res = LUA_Value485;
              LUA_StatusTypeDef LUA_Status487 = LUA_PushInteger(L, res);
              if (LUA_Status487 != 0)
              {
                return LUA_Status487;
              }
              break;
            }

            case Kfloat:
              ;
            {
              float f;
              LUA_PRIVATE_STRLIB_Copywithendian((char *) (&f), data + pos, sizeof(f), h.islittle);
              LUA_StatusTypeDef LUA_Status488 = LUA_PushNumber(L, (LUA_NumberTypeDef) f);
              if (LUA_Status488 != 0)
              {
                return LUA_Status488;
              }
              break;
            }

            case Knumber:
              ;
            {
              LUA_NumberTypeDef f;
              LUA_PRIVATE_STRLIB_Copywithendian((char *) (&f), data + pos, sizeof(f), h.islittle);
              LUA_StatusTypeDef LUA_Status489 = LUA_PushNumber(L, f);
              if (LUA_Status489 != 0)
              {
                return LUA_Status489;
              }
              break;
            }

            case Kdouble:
              ;
            {
              double f;
              LUA_PRIVATE_STRLIB_Copywithendian((char *) (&f), data + pos, sizeof(f), h.islittle);
              LUA_StatusTypeDef LUA_Status490 = LUA_PushNumber(L, (LUA_NumberTypeDef) f);
              if (LUA_Status490 != 0)
              {
                return LUA_Status490;
              }
              break;
            }

            case Kchar:
              ;
            {
              const char *LUA_Value491;
              LUA_StatusTypeDef LUA_Status492 = LUA_PushLString(&LUA_Value491, L, data + pos, size);
              if (LUA_Status492 != 0)
              {
                return LUA_Status492;
              }
              LUA_Value491;
              break;
            }

            case Kstring:
              ;
            {
              LUA_IntegerTypeDef LUA_Value493;
              LUA_StatusTypeDef LUA_Status494 = LUA_PRIVATE_STRLIB_Unpackint(&LUA_Value493, L, data + pos, h.islittle, (int) size, 0);
              if (LUA_Status494 != 0)
              {
                return LUA_Status494;
              }
              LUA_UnsignedTypeDef len = (LUA_UnsignedTypeDef) LUA_Value493;
              int LUA_Value496 = !(!__builtin_expect((len <= ((ld - pos) - size)) != 0, 1));
              if (!LUA_Value496)
              {
                LUA_StatusTypeDef LUA_Status495 = LUA_AUX_ArgError(L, 2, "data string too short");
                if (LUA_Status495 != 0)
                {
                  return LUA_Status495;
                }
                LUA_Value496 = !(!0);
              }
              (void) LUA_Value496;
              const char *LUA_Value497;
              LUA_StatusTypeDef LUA_Status498 = LUA_PushLString(&LUA_Value497, L, (data + pos) + size, (size_t) len);
              if (LUA_Status498 != 0)
              {
                return LUA_Status498;
              }
              LUA_Value497;
              pos += (size_t) len;
              break;
            }

            case Kzstr:
              ;
            {
              size_t len = strlen(data + pos);
              int LUA_Value500 = !(!__builtin_expect(((pos + len) < ld) != 0, 1));
              if (!LUA_Value500)
              {
                LUA_StatusTypeDef LUA_Status499 = LUA_AUX_ArgError(L, 2, "unfinished string for format 'z'");
                if (LUA_Status499 != 0)
                {
                  return LUA_Status499;
                }
                LUA_Value500 = !(!0);
              }
              (void) LUA_Value500;
              const char *LUA_Value501;
              LUA_StatusTypeDef LUA_Status502 = LUA_PushLString(&LUA_Value501, L, data + pos, len);
              if (LUA_Status502 != 0)
              {
                return LUA_Status502;
              }
              LUA_Value501;
              pos += len + 1;
              break;
            }

            case Kpaddalign:
              ;

            case Kpadding:
              ;

            case Knop:
              ;
              n--;
              break;

          }
        }

        pos += size;
      }
      LUA_Continue479:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status503 = LUA_PushInteger(L, ((LUA_IntegerTypeDef) pos) + 1);
  if (LUA_Status503 != 0)
  {
    return LUA_Status503;
  }
  *pResult = n + 1;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef strlib[] = {{"byte", LUA_PRIVATE_STRLIB_Str_byte}, {"char", LUA_PRIVATE_STRLIB_Str_char}, {"dump", LUA_PRIVATE_STRLIB_Str_dump}, {"find", LUA_PRIVATE_STRLIB_Str_find}, {"format", LUA_PRIVATE_STRLIB_Str_format}, {"gmatch", LUA_PRIVATE_STRLIB_Gmatch}, {"gsub", LUA_PRIVATE_STRLIB_Str_gsub}, {"len", LUA_PRIVATE_STRLIB_Str_len}, {"lower", LUA_PRIVATE_STRLIB_Str_lower}, {"match", LUA_PRIVATE_STRLIB_Str_match}, {"rep", LUA_PRIVATE_STRLIB_Str_rep}, {"reverse", LUA_PRIVATE_STRLIB_Str_reverse}, {"sub", LUA_PRIVATE_STRLIB_Str_sub}, {"upper", LUA_PRIVATE_STRLIB_Str_upper}, {"pack", LUA_PRIVATE_STRLIB_Str_pack}, {"packsize", LUA_PRIVATE_STRLIB_Str_packsize}, {"unpack", LUA_PRIVATE_STRLIB_Str_unpack}, {0, 0}};
static LUA_StatusTypeDef LUA_PRIVATE_STRLIB_Createmetatable(LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status504 = LUA_CreateTable(L, 0, ((sizeof(stringmetamethods)) / (sizeof(stringmetamethods[0]))) - 1);
  if (LUA_Status504 != 0)
  {
    return LUA_Status504;
  }
  LUA_StatusTypeDef LUA_Status505 = LUA_AUX_SetFunctions(L, stringmetamethods, 0);
  if (LUA_Status505 != 0)
  {
    return LUA_Status505;
  }
  const char *LUA_Value506;
  LUA_StatusTypeDef LUA_Status507 = LUA_PushString(&LUA_Value506, L, "");
  if (LUA_Status507 != 0)
  {
    return LUA_Status507;
  }
  LUA_Value506;
  LUA_StatusTypeDef LUA_Status508 = LUA_PushValue(L, -2);
  if (LUA_Status508 != 0)
  {
    return LUA_Status508;
  }
  int LUA_Value509;
  LUA_StatusTypeDef LUA_Status510 = LUA_SetMetatable(&LUA_Value509, L, -2);
  if (LUA_Status510 != 0)
  {
    return LUA_Status510;
  }
  LUA_Value509;
  LUA_StatusTypeDef LUA_Status511 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status511 != 0)
  {
    return LUA_Status511;
  }
  LUA_StatusTypeDef LUA_Status512 = LUA_PushValue(L, -2);
  if (LUA_Status512 != 0)
  {
    return LUA_Status512;
  }
  LUA_StatusTypeDef LUA_Status513 = LUA_SetField(L, -2, "__index");
  if (LUA_Status513 != 0)
  {
    return LUA_Status513;
  }
  LUA_StatusTypeDef LUA_Status514 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status514 != 0)
  {
    return LUA_Status514;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_LIB_OpenString(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status515 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status515 != 0)
  {
    return LUA_Status515;
  }
  0;
  LUA_StatusTypeDef LUA_Status516 = LUA_CreateTable(L, 0, ((sizeof(strlib)) / (sizeof(strlib[0]))) - 1);
  if (LUA_Status516 != 0)
  {
    return LUA_Status516;
  }
  0;
  LUA_StatusTypeDef LUA_Status517 = LUA_AUX_SetFunctions(L, strlib, 0);
  if (LUA_Status517 != 0)
  {
    return LUA_Status517;
  }
  LUA_StatusTypeDef LUA_Status518 = LUA_PRIVATE_STRLIB_Createmetatable(L);
  if (LUA_Status518 != 0)
  {
    return LUA_Status518;
  }
  *pResult = 1;
  return 0;
  return 0;
}

