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
static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Checkfield(int *pResult, LUA_StateTypeDef *L, const char *key, int n)
{
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_PushString(&LUA_Value1, L, key);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_Value1;
  int LUA_Value3;
  LUA_StatusTypeDef LUA_Status4 = LUA_RawGet(&LUA_Value3, L, -n);
  if (LUA_Status4 != 0)
  {
    return LUA_Status4;
  }
  *pResult = LUA_Value3 != 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Checktab(LUA_StateTypeDef *L, int arg, int what)
{
  int LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_Type(&LUA_Value5, L, arg);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  int tp = LUA_Value5;
  if (tp != 5)
  {
    {
      int n = 1;
      int LUA_Value7;
      LUA_StatusTypeDef LUA_Status8 = LUA_GetMetatable(&LUA_Value7, L, arg);
      if (LUA_Status8 != 0)
      {
        return LUA_Status8;
      }
      int LUA_Value12 = !(!LUA_Value7);
      if (LUA_Value12)
      {
        int LUA_Value11 = !(!(!(what & 1)));
        if (!LUA_Value11)
        {
          int LUA_Value9;
          LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_TABLIB_Checkfield(&LUA_Value9, L, "__index", ++n);
          if (LUA_Status10 != 0)
          {
            return LUA_Status10;
          }
          LUA_Value11 = !(!LUA_Value9);
        }
        LUA_Value12 = !(!LUA_Value11);
      }
      int LUA_Value16 = !(!LUA_Value12);
      if (LUA_Value16)
      {
        int LUA_Value15 = !(!(!(what & 2)));
        if (!LUA_Value15)
        {
          int LUA_Value13;
          LUA_StatusTypeDef LUA_Status14 = LUA_PRIVATE_TABLIB_Checkfield(&LUA_Value13, L, "__newindex", ++n);
          if (LUA_Status14 != 0)
          {
            return LUA_Status14;
          }
          LUA_Value15 = !(!LUA_Value13);
        }
        LUA_Value16 = !(!LUA_Value15);
      }
      int LUA_Value20 = !(!LUA_Value16);
      if (LUA_Value20)
      {
        int LUA_Value19 = !(!((!(what & 4)) || (tp == 4)));
        if (!LUA_Value19)
        {
          int LUA_Value17;
          LUA_StatusTypeDef LUA_Status18 = LUA_PRIVATE_TABLIB_Checkfield(&LUA_Value17, L, "__len", ++n);
          if (LUA_Status18 != 0)
          {
            return LUA_Status18;
          }
          LUA_Value19 = !(!LUA_Value17);
        }
        LUA_Value20 = !(!LUA_Value19);
      }
      if (LUA_Value20)
      {
        {
          LUA_StatusTypeDef LUA_Status21 = LUA_SetTop(L, (-n) - 1);
          if (LUA_Status21 != 0)
          {
            return LUA_Status21;
          }
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status22 = LUA_AUX_CheckType(L, arg, 5);
        if (LUA_Status22 != 0)
        {
          return LUA_Status22;
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tcreate(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_AUX_CheckInteger(&LUA_Value23, L, 1);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_UnsignedTypeDef sizeseq = (LUA_UnsignedTypeDef) LUA_Value23;
  LUA_IntegerTypeDef LUA_Value25;
  LUA_StatusTypeDef LUA_Status26 = LUA_AUX_OptInteger(&LUA_Value25, L, 2, 0);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  LUA_UnsignedTypeDef sizerest = (LUA_UnsignedTypeDef) LUA_Value25;
  int LUA_Value28 = !(!__builtin_expect((sizeseq <= ((unsigned int) 2147483647)) != 0, 1));
  if (!LUA_Value28)
  {
    LUA_StatusTypeDef LUA_Status27 = LUA_AUX_ArgError(L, 1, "out of range");
    if (LUA_Status27 != 0)
    {
      return LUA_Status27;
    }
    LUA_Value28 = !(!0);
  }
  (void) LUA_Value28;
  int LUA_Value30 = !(!__builtin_expect((sizerest <= ((unsigned int) 2147483647)) != 0, 1));
  if (!LUA_Value30)
  {
    LUA_StatusTypeDef LUA_Status29 = LUA_AUX_ArgError(L, 2, "out of range");
    if (LUA_Status29 != 0)
    {
      return LUA_Status29;
    }
    LUA_Value30 = !(!0);
  }
  (void) LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_CreateTable(L, (int) sizeseq, (int) sizerest);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tinsert(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef pos;
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_TABLIB_Checktab(L, 1, (1 | 2) | 4);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  0;
  LUA_IntegerTypeDef LUA_Value33;
  LUA_StatusTypeDef LUA_Status34 = LUA_AUX_Len(&LUA_Value33, L, 1);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  LUA_IntegerTypeDef e = LUA_Value33;
  e = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) e) + ((LUA_UnsignedTypeDef) 1));
  int LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_GetTop(&LUA_Value35, L);
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  switch (LUA_Value35)
  {
    {
      case 2:
        ;
      {
        pos = e;
        break;
      }

      case 3:
        ;
      {
        LUA_IntegerTypeDef i;
        LUA_IntegerTypeDef LUA_Value37;
        LUA_StatusTypeDef LUA_Status38 = LUA_AUX_CheckInteger(&LUA_Value37, L, 2);
        if (LUA_Status38 != 0)
        {
          return LUA_Status38;
        }
        pos = LUA_Value37;
        int LUA_Value40 = !(!__builtin_expect(((((LUA_UnsignedTypeDef) pos) - 1u) < ((LUA_UnsignedTypeDef) e)) != 0, 1));
        if (!LUA_Value40)
        {
          LUA_StatusTypeDef LUA_Status39 = LUA_AUX_ArgError(L, 2, "position out of bounds");
          if (LUA_Status39 != 0)
          {
            return LUA_Status39;
          }
          LUA_Value40 = !(!0);
        }
        (void) LUA_Value40;
        {
          i = e;
          while (1)
          {
            if (!(i > pos))
              break;
            {
              int LUA_Value42;
              LUA_StatusTypeDef LUA_Status43 = LUA_GetI(&LUA_Value42, L, 1, i - 1);
              if (LUA_Status43 != 0)
              {
                return LUA_Status43;
              }
              LUA_Value42;
              LUA_StatusTypeDef LUA_Status44 = LUA_SetI(L, 1, i);
              if (LUA_Status44 != 0)
              {
                return LUA_Status44;
              }
            }
            LUA_Continue41:
            {
              i--;
            }

          }

        }
        break;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status45 = LUA_AUX_Error(L, "wrong number of arguments to 'insert'");
        if (LUA_Status45 != 0)
        {
          return LUA_Status45;
        }
        *pResult = 0;
        return 0;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status46 = LUA_SetI(L, 1, pos);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tremove(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status47 = LUA_PRIVATE_TABLIB_Checktab(L, 1, (1 | 2) | 4);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  0;
  LUA_IntegerTypeDef LUA_Value48;
  LUA_StatusTypeDef LUA_Status49 = LUA_AUX_Len(&LUA_Value48, L, 1);
  if (LUA_Status49 != 0)
  {
    return LUA_Status49;
  }
  LUA_IntegerTypeDef size = LUA_Value48;
  LUA_IntegerTypeDef LUA_Value50;
  LUA_StatusTypeDef LUA_Status51 = LUA_AUX_OptInteger(&LUA_Value50, L, 2, size);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  LUA_IntegerTypeDef pos = LUA_Value50;
  if (pos != size)
  {
    int LUA_Value53 = !(!__builtin_expect(((((LUA_UnsignedTypeDef) pos) - 1u) <= ((LUA_UnsignedTypeDef) size)) != 0, 1));
    if (!LUA_Value53)
    {
      LUA_StatusTypeDef LUA_Status52 = LUA_AUX_ArgError(L, 2, "position out of bounds");
      if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
      LUA_Value53 = !(!0);
    }
    (void) LUA_Value53;
  }
  int LUA_Value54;
  LUA_StatusTypeDef LUA_Status55 = LUA_GetI(&LUA_Value54, L, 1, pos);
  if (LUA_Status55 != 0)
  {
    return LUA_Status55;
  }
  LUA_Value54;
  {
    while (1)
    {
      if (!(pos < size))
        break;
      {
        int LUA_Value57;
        LUA_StatusTypeDef LUA_Status58 = LUA_GetI(&LUA_Value57, L, 1, pos + 1);
        if (LUA_Status58 != 0)
        {
          return LUA_Status58;
        }
        LUA_Value57;
        LUA_StatusTypeDef LUA_Status59 = LUA_SetI(L, 1, pos);
        if (LUA_Status59 != 0)
        {
          return LUA_Status59;
        }
      }
      LUA_Continue56:
      {
        pos++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status60 = LUA_PushNil(L);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  LUA_StatusTypeDef LUA_Status61 = LUA_SetI(L, 1, pos);
  if (LUA_Status61 != 0)
  {
    return LUA_Status61;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tmove(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value62;
  LUA_StatusTypeDef LUA_Status63 = LUA_AUX_CheckInteger(&LUA_Value62, L, 2);
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  LUA_IntegerTypeDef f = LUA_Value62;
  LUA_IntegerTypeDef LUA_Value64;
  LUA_StatusTypeDef LUA_Status65 = LUA_AUX_CheckInteger(&LUA_Value64, L, 3);
  if (LUA_Status65 != 0)
  {
    return LUA_Status65;
  }
  LUA_IntegerTypeDef e = LUA_Value64;
  LUA_IntegerTypeDef LUA_Value66;
  LUA_StatusTypeDef LUA_Status67 = LUA_AUX_CheckInteger(&LUA_Value66, L, 4);
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  LUA_IntegerTypeDef t = LUA_Value66;
  int LUA_Value68;
  LUA_StatusTypeDef LUA_Status69 = LUA_Type(&LUA_Value68, L, 5);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  int tt = (!(LUA_Value68 <= 0)) ? (5) : (1);
  LUA_StatusTypeDef LUA_Status70 = LUA_PRIVATE_TABLIB_Checktab(L, 1, 1);
  if (LUA_Status70 != 0)
  {
    return LUA_Status70;
  }
  LUA_StatusTypeDef LUA_Status71 = LUA_PRIVATE_TABLIB_Checktab(L, tt, 2);
  if (LUA_Status71 != 0)
  {
    return LUA_Status71;
  }
  if (e >= f)
  {
    {
      LUA_IntegerTypeDef n;
      LUA_IntegerTypeDef i;
      int LUA_Value73 = !(!__builtin_expect(((f > 0) || (e < (9223372036854775807LL + f))) != 0, 1));
      if (!LUA_Value73)
      {
        LUA_StatusTypeDef LUA_Status72 = LUA_AUX_ArgError(L, 3, "too many elements to move");
        if (LUA_Status72 != 0)
        {
          return LUA_Status72;
        }
        LUA_Value73 = !(!0);
      }
      (void) LUA_Value73;
      n = (e - f) + 1;
      int LUA_Value75 = !(!__builtin_expect((t <= ((9223372036854775807LL - n) + 1)) != 0, 1));
      if (!LUA_Value75)
      {
        LUA_StatusTypeDef LUA_Status74 = LUA_AUX_ArgError(L, 4, "destination wrap around");
        if (LUA_Status74 != 0)
        {
          return LUA_Status74;
        }
        LUA_Value75 = !(!0);
      }
      (void) LUA_Value75;
      int LUA_Value79 = !(!((t > e) || (t <= f)));
      if (!LUA_Value79)
      {
        int LUA_Value78 = !(!(tt != 1));
        if (LUA_Value78)
        {
          int LUA_Value76;
          LUA_StatusTypeDef LUA_Status77 = LUA_Compare(&LUA_Value76, L, 1, tt, 0);
          if (LUA_Status77 != 0)
          {
            return LUA_Status77;
          }
          LUA_Value78 = !(!(!LUA_Value76));
        }
        LUA_Value79 = !(!LUA_Value78);
      }
      if (LUA_Value79)
      {
        {
          {
            i = 0;
            while (1)
            {
              if (!(i < n))
                break;
              {
                int LUA_Value81;
                LUA_StatusTypeDef LUA_Status82 = LUA_GetI(&LUA_Value81, L, 1, f + i);
                if (LUA_Status82 != 0)
                {
                  return LUA_Status82;
                }
                LUA_Value81;
                LUA_StatusTypeDef LUA_Status83 = LUA_SetI(L, tt, t + i);
                if (LUA_Status83 != 0)
                {
                  return LUA_Status83;
                }
              }
              LUA_Continue80:
              {
                i++;
              }

            }

          }
        }
      }
      else
      {
        {
          {
            i = n - 1;
            while (1)
            {
              if (!(i >= 0))
                break;
              {
                int LUA_Value85;
                LUA_StatusTypeDef LUA_Status86 = LUA_GetI(&LUA_Value85, L, 1, f + i);
                if (LUA_Status86 != 0)
                {
                  return LUA_Status86;
                }
                LUA_Value85;
                LUA_StatusTypeDef LUA_Status87 = LUA_SetI(L, tt, t + i);
                if (LUA_Status87 != 0)
                {
                  return LUA_Status87;
                }
              }
              LUA_Continue84:
              {
                i--;
              }

            }

          }
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status88 = LUA_PushValue(L, tt);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Addfield(LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *b, LUA_IntegerTypeDef i)
{
  int LUA_Value89;
  LUA_StatusTypeDef LUA_Status90 = LUA_GetI(&LUA_Value89, L, 1, i);
  if (LUA_Status90 != 0)
  {
    return LUA_Status90;
  }
  LUA_Value89;
  int LUA_Value91;
  LUA_StatusTypeDef LUA_Status92 = LUA_IsString(&LUA_Value91, L, -1);
  if (LUA_Status92 != 0)
  {
    return LUA_Status92;
  }
  if (__builtin_expect((!LUA_Value91) != 0, 0))
  {
    int LUA_Value93;
    LUA_StatusTypeDef LUA_Status94 = LUA_Type(&LUA_Value93, L, -1);
    if (LUA_Status94 != 0)
    {
      return LUA_Status94;
    }
    const char *LUA_Value95;
    LUA_StatusTypeDef LUA_Status96 = LUA_TypeName(&LUA_Value95, L, LUA_Value93);
    if (LUA_Status96 != 0)
    {
      return LUA_Status96;
    }
    LUA_StatusTypeDef LUA_Status97 = LUA_AUX_Error(L, "invalid value (%s) at index %I in table for 'concat'", LUA_Value95, (long long) i);
    if (LUA_Status97 != 0)
    {
      return LUA_Status97;
    }
  }
  LUA_StatusTypeDef LUA_Status98 = LUA_AUX_AddValue(b);
  if (LUA_Status98 != 0)
  {
    return LUA_Status98;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tconcat(int *pResult, LUA_StateTypeDef *L)
{
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status99 = LUA_PRIVATE_TABLIB_Checktab(L, 1, 1 | 4);
  if (LUA_Status99 != 0)
  {
    return LUA_Status99;
  }
  0;
  LUA_IntegerTypeDef LUA_Value100;
  LUA_StatusTypeDef LUA_Status101 = LUA_AUX_Len(&LUA_Value100, L, 1);
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  LUA_IntegerTypeDef last = LUA_Value100;
  size_t lsep;
  const char *LUA_Value102;
  LUA_StatusTypeDef LUA_Status103 = LUA_AUX_OptLString(&LUA_Value102, L, 2, "", &lsep);
  if (LUA_Status103 != 0)
  {
    return LUA_Status103;
  }
  const char *sep = LUA_Value102;
  LUA_IntegerTypeDef LUA_Value104;
  LUA_StatusTypeDef LUA_Status105 = LUA_AUX_OptInteger(&LUA_Value104, L, 3, 1);
  if (LUA_Status105 != 0)
  {
    return LUA_Status105;
  }
  LUA_IntegerTypeDef i = LUA_Value104;
  LUA_IntegerTypeDef LUA_Value106;
  LUA_StatusTypeDef LUA_Status107 = LUA_AUX_OptInteger(&LUA_Value106, L, 4, last);
  if (LUA_Status107 != 0)
  {
    return LUA_Status107;
  }
  last = LUA_Value106;
  LUA_StatusTypeDef LUA_Status108 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  {
    while (1)
    {
      if (!(i < last))
        break;
      {
        LUA_StatusTypeDef LUA_Status110 = LUA_PRIVATE_TABLIB_Addfield(L, &b, i);
        if (LUA_Status110 != 0)
        {
          return LUA_Status110;
        }
        LUA_StatusTypeDef LUA_Status111 = LUA_AUX_AddLString(&b, sep, lsep);
        if (LUA_Status111 != 0)
        {
          return LUA_Status111;
        }
      }
      LUA_Continue109:
      {
        i++;
      }

    }

  }
  if (i == last)
  {
    LUA_StatusTypeDef LUA_Status112 = LUA_PRIVATE_TABLIB_Addfield(L, &b, i);
    if (LUA_Status112 != 0)
    {
      return LUA_Status112;
    }
  }
  LUA_StatusTypeDef LUA_Status113 = LUA_AUX_PushResult(&b);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tpack(int *pResult, LUA_StateTypeDef *L)
{
  int i;
  int LUA_Value114;
  LUA_StatusTypeDef LUA_Status115 = LUA_GetTop(&LUA_Value114, L);
  if (LUA_Status115 != 0)
  {
    return LUA_Status115;
  }
  int n = LUA_Value114;
  LUA_StatusTypeDef LUA_Status116 = LUA_CreateTable(L, n, 1);
  if (LUA_Status116 != 0)
  {
    return LUA_Status116;
  }
  LUA_StatusTypeDef LUA_Status117 = LUA_Rotate(L, 1, 1);
  if (LUA_Status117 != 0)
  {
    return LUA_Status117;
  }
  {
    i = n;
    while (1)
    {
      if (!(i >= 1))
        break;
      LUA_StatusTypeDef LUA_Status119 = LUA_SetI(L, 1, i);
      if (LUA_Status119 != 0)
      {
        return LUA_Status119;
      }
      LUA_Continue118:
      {
        i--;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status120 = LUA_PushInteger(L, n);
  if (LUA_Status120 != 0)
  {
    return LUA_Status120;
  }
  LUA_StatusTypeDef LUA_Status121 = LUA_SetField(L, 1, "n");
  if (LUA_Status121 != 0)
  {
    return LUA_Status121;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Tunpack(int *pResult, LUA_StateTypeDef *L)
{
  LUA_UnsignedTypeDef n;
  LUA_StatusTypeDef LUA_Status122 = LUA_PRIVATE_TABLIB_Checktab(L, 1, 1 | 4);
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  0;
  LUA_IntegerTypeDef LUA_Value123;
  LUA_StatusTypeDef LUA_Status124 = LUA_AUX_Len(&LUA_Value123, L, 1);
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  LUA_IntegerTypeDef len = LUA_Value123;
  LUA_IntegerTypeDef LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_AUX_OptInteger(&LUA_Value125, L, 2, 1);
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  LUA_IntegerTypeDef i = LUA_Value125;
  int LUA_Value127;
  LUA_StatusTypeDef LUA_Status128 = LUA_Type(&LUA_Value127, L, 3);
  if (LUA_Status128 != 0)
  {
    return LUA_Status128;
  }
  LUA_IntegerTypeDef LUA_Value131;
  if (LUA_Value127 <= 0)
  {
    LUA_Value131 = len;
  }
  else
  {
    LUA_IntegerTypeDef LUA_Value129;
    LUA_StatusTypeDef LUA_Status130 = LUA_AUX_CheckInteger(&LUA_Value129, L, 3);
    if (LUA_Status130 != 0)
    {
      return LUA_Status130;
    }
    LUA_Value131 = LUA_Value129;
  }
  LUA_IntegerTypeDef e = LUA_Value131;
  if (i > e)
  {
    *pResult = 0;
    return 0;
  }
  n = ((LUA_UnsignedTypeDef) e) - ((LUA_UnsignedTypeDef) i);
  int LUA_Value134 = !(!(n >= ((unsigned int) 2147483647)));
  if (!LUA_Value134)
  {
    int LUA_Value132;
    LUA_StatusTypeDef LUA_Status133 = LUA_CheckStack(&LUA_Value132, L, (int) (++n));
    if (LUA_Status133 != 0)
    {
      return LUA_Status133;
    }
    LUA_Value134 = !(!(!LUA_Value132));
  }
  if (__builtin_expect(LUA_Value134 != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status135 = LUA_AUX_Error(L, "too many results to unpack");
    if (LUA_Status135 != 0)
    {
      return LUA_Status135;
    }
    *pResult = 0;
    return 0;
  }
  {
    while (1)
    {
      if (!(i < e))
        break;
      {
        int LUA_Value137;
        LUA_StatusTypeDef LUA_Status138 = LUA_GetI(&LUA_Value137, L, 1, i);
        if (LUA_Status138 != 0)
        {
          return LUA_Status138;
        }
        LUA_Value137;
      }
      LUA_Continue136:
      {
        i++;
      }

    }

  }
  int LUA_Value139;
  LUA_StatusTypeDef LUA_Status140 = LUA_GetI(&LUA_Value139, L, 1, e);
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  LUA_Value139;
  *pResult = (int) n;
  return 0;
  return 0;
}


typedef unsigned int LUA_IdxTTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Set2(LUA_StateTypeDef *L, LUA_IdxTTypeDef i, LUA_IdxTTypeDef j)
{
  LUA_StatusTypeDef LUA_Status141 = LUA_SetI(L, 1, (LUA_IntegerTypeDef) i);
  if (LUA_Status141 != 0)
  {
    return LUA_Status141;
  }
  LUA_StatusTypeDef LUA_Status142 = LUA_SetI(L, 1, (LUA_IntegerTypeDef) j);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Sort_comp(int *pResult, LUA_StateTypeDef *L, int a, int b)
{
  int LUA_Value143;
  LUA_StatusTypeDef LUA_Status144 = LUA_Type(&LUA_Value143, L, 2);
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  if (LUA_Value143 == 0)
  {
    int LUA_Value145;
    LUA_StatusTypeDef LUA_Status146 = LUA_Compare(&LUA_Value145, L, a, b, 1);
    if (LUA_Status146 != 0)
    {
      return LUA_Status146;
    }
    *pResult = LUA_Value145;
    return 0;
  }
  else
  {
    {
      int res;
      LUA_StatusTypeDef LUA_Status147 = LUA_PushValue(L, 2);
      if (LUA_Status147 != 0)
      {
        return LUA_Status147;
      }
      LUA_StatusTypeDef LUA_Status148 = LUA_PushValue(L, a - 1);
      if (LUA_Status148 != 0)
      {
        return LUA_Status148;
      }
      LUA_StatusTypeDef LUA_Status149 = LUA_PushValue(L, b - 2);
      if (LUA_Status149 != 0)
      {
        return LUA_Status149;
      }
      LUA_StatusTypeDef LUA_Status150 = LUA_CallK(L, 2, 1, 0, 0);
      if (LUA_Status150 != 0)
      {
        return LUA_Status150;
      }
      int LUA_Value151;
      LUA_StatusTypeDef LUA_Status152 = LUA_ToBoolean(&LUA_Value151, L, -1);
      if (LUA_Status152 != 0)
      {
        return LUA_Status152;
      }
      res = LUA_Value151;
      LUA_StatusTypeDef LUA_Status153 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status153 != 0)
      {
        return LUA_Status153;
      }
      *pResult = res;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Partition(LUA_IdxTTypeDef *pResult, LUA_StateTypeDef *L, LUA_IdxTTypeDef lo, LUA_IdxTTypeDef up)
{
  LUA_IdxTTypeDef i = lo;
  LUA_IdxTTypeDef j = up - 1;
  {
    while (1)
    {
      if (!1)
        break;
      {
        {
          while (1)
          {
            int LUA_Value158;
            LUA_StatusTypeDef LUA_Status159 = LUA_GetI(&LUA_Value158, L, 1, (LUA_IntegerTypeDef) (++i));
            if (LUA_Status159 != 0)
            {
              return LUA_Status159;
            }
            (void) LUA_Value158;
            int LUA_Value160;
            LUA_StatusTypeDef LUA_Status161 = LUA_PRIVATE_TABLIB_Sort_comp(&LUA_Value160, L, -1, -2);
            if (LUA_Status161 != 0)
            {
              return LUA_Status161;
            }
            if (!LUA_Value160)
              break;
            {
              if (__builtin_expect((i == (up - 1)) != 0, 0))
              {
                LUA_StatusTypeDef LUA_Status156 = LUA_AUX_Error(L, "invalid order function for sorting");
                if (LUA_Status156 != 0)
                {
                  return LUA_Status156;
                }
              }
              LUA_StatusTypeDef LUA_Status157 = LUA_SetTop(L, (-1) - 1);
              if (LUA_Status157 != 0)
              {
                return LUA_Status157;
              }
            }
            LUA_Continue155:
            {
              ;
            }

          }

        }
        {
          while (1)
          {
            int LUA_Value165;
            LUA_StatusTypeDef LUA_Status166 = LUA_GetI(&LUA_Value165, L, 1, (LUA_IntegerTypeDef) (--j));
            if (LUA_Status166 != 0)
            {
              return LUA_Status166;
            }
            (void) LUA_Value165;
            int LUA_Value167;
            LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_TABLIB_Sort_comp(&LUA_Value167, L, -3, -1);
            if (LUA_Status168 != 0)
            {
              return LUA_Status168;
            }
            if (!LUA_Value167)
              break;
            {
              if (__builtin_expect((j < i) != 0, 0))
              {
                LUA_StatusTypeDef LUA_Status163 = LUA_AUX_Error(L, "invalid order function for sorting");
                if (LUA_Status163 != 0)
                {
                  return LUA_Status163;
                }
              }
              LUA_StatusTypeDef LUA_Status164 = LUA_SetTop(L, (-1) - 1);
              if (LUA_Status164 != 0)
              {
                return LUA_Status164;
              }
            }
            LUA_Continue162:
            {
              ;
            }

          }

        }
        if (j < i)
        {
          {
            LUA_StatusTypeDef LUA_Status169 = LUA_SetTop(L, (-1) - 1);
            if (LUA_Status169 != 0)
            {
              return LUA_Status169;
            }
            LUA_StatusTypeDef LUA_Status170 = LUA_PRIVATE_TABLIB_Set2(L, up - 1, i);
            if (LUA_Status170 != 0)
            {
              return LUA_Status170;
            }
            *pResult = i;
            return 0;
          }
        }
        LUA_StatusTypeDef LUA_Status171 = LUA_PRIVATE_TABLIB_Set2(L, i, j);
        if (LUA_Status171 != 0)
        {
          return LUA_Status171;
        }
      }
      LUA_Continue154:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_IdxTTypeDef LUA_PRIVATE_TABLIB_ChoosePivot(LUA_IdxTTypeDef lo, LUA_IdxTTypeDef up, unsigned int rnd)
{
  LUA_IdxTTypeDef r4 = (up - lo) / 4;
  LUA_IdxTTypeDef p = (((rnd ^ lo) ^ up) % (r4 * 2)) + (lo + r4);
  (void) 0;
  return p;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Auxsort(LUA_StateTypeDef *L, LUA_IdxTTypeDef lo, LUA_IdxTTypeDef up, unsigned rnd)
{
  {
    while (1)
    {
      if (!(lo < up))
        break;
      {
        LUA_IdxTTypeDef p;
        LUA_IdxTTypeDef n;
        int LUA_Value173;
        LUA_StatusTypeDef LUA_Status174 = LUA_GetI(&LUA_Value173, L, 1, (LUA_IntegerTypeDef) lo);
        if (LUA_Status174 != 0)
        {
          return LUA_Status174;
        }
        LUA_Value173;
        int LUA_Value175;
        LUA_StatusTypeDef LUA_Status176 = LUA_GetI(&LUA_Value175, L, 1, (LUA_IntegerTypeDef) up);
        if (LUA_Status176 != 0)
        {
          return LUA_Status176;
        }
        LUA_Value175;
        int LUA_Value177;
        LUA_StatusTypeDef LUA_Status178 = LUA_PRIVATE_TABLIB_Sort_comp(&LUA_Value177, L, -1, -2);
        if (LUA_Status178 != 0)
        {
          return LUA_Status178;
        }
        if (LUA_Value177)
        {
          LUA_StatusTypeDef LUA_Status179 = LUA_PRIVATE_TABLIB_Set2(L, lo, up);
          if (LUA_Status179 != 0)
          {
            return LUA_Status179;
          }
        }
        else
        {
          LUA_StatusTypeDef LUA_Status180 = LUA_SetTop(L, (-2) - 1);
          if (LUA_Status180 != 0)
          {
            return LUA_Status180;
          }
        }
        if ((up - lo) == 1)
        {
          return 0;
        }
        if (((up - lo) < 100u) || (rnd == 0))
        {
          p = (lo + up) / 2;
        }
        else
        {
          p = LUA_PRIVATE_TABLIB_ChoosePivot(lo, up, rnd);
        }
        int LUA_Value181;
        LUA_StatusTypeDef LUA_Status182 = LUA_GetI(&LUA_Value181, L, 1, (LUA_IntegerTypeDef) p);
        if (LUA_Status182 != 0)
        {
          return LUA_Status182;
        }
        LUA_Value181;
        int LUA_Value183;
        LUA_StatusTypeDef LUA_Status184 = LUA_GetI(&LUA_Value183, L, 1, (LUA_IntegerTypeDef) lo);
        if (LUA_Status184 != 0)
        {
          return LUA_Status184;
        }
        LUA_Value183;
        int LUA_Value185;
        LUA_StatusTypeDef LUA_Status186 = LUA_PRIVATE_TABLIB_Sort_comp(&LUA_Value185, L, -2, -1);
        if (LUA_Status186 != 0)
        {
          return LUA_Status186;
        }
        if (LUA_Value185)
        {
          LUA_StatusTypeDef LUA_Status187 = LUA_PRIVATE_TABLIB_Set2(L, p, lo);
          if (LUA_Status187 != 0)
          {
            return LUA_Status187;
          }
        }
        else
        {
          {
            LUA_StatusTypeDef LUA_Status188 = LUA_SetTop(L, (-1) - 1);
            if (LUA_Status188 != 0)
            {
              return LUA_Status188;
            }
            int LUA_Value189;
            LUA_StatusTypeDef LUA_Status190 = LUA_GetI(&LUA_Value189, L, 1, (LUA_IntegerTypeDef) up);
            if (LUA_Status190 != 0)
            {
              return LUA_Status190;
            }
            LUA_Value189;
            int LUA_Value191;
            LUA_StatusTypeDef LUA_Status192 = LUA_PRIVATE_TABLIB_Sort_comp(&LUA_Value191, L, -1, -2);
            if (LUA_Status192 != 0)
            {
              return LUA_Status192;
            }
            if (LUA_Value191)
            {
              LUA_StatusTypeDef LUA_Status193 = LUA_PRIVATE_TABLIB_Set2(L, p, up);
              if (LUA_Status193 != 0)
              {
                return LUA_Status193;
              }
            }
            else
            {
              LUA_StatusTypeDef LUA_Status194 = LUA_SetTop(L, (-2) - 1);
              if (LUA_Status194 != 0)
              {
                return LUA_Status194;
              }
            }
          }
        }
        if ((up - lo) == 2)
        {
          return 0;
        }
        int LUA_Value195;
        LUA_StatusTypeDef LUA_Status196 = LUA_GetI(&LUA_Value195, L, 1, (LUA_IntegerTypeDef) p);
        if (LUA_Status196 != 0)
        {
          return LUA_Status196;
        }
        LUA_Value195;
        LUA_StatusTypeDef LUA_Status197 = LUA_PushValue(L, -1);
        if (LUA_Status197 != 0)
        {
          return LUA_Status197;
        }
        int LUA_Value198;
        LUA_StatusTypeDef LUA_Status199 = LUA_GetI(&LUA_Value198, L, 1, (LUA_IntegerTypeDef) (up - 1));
        if (LUA_Status199 != 0)
        {
          return LUA_Status199;
        }
        LUA_Value198;
        LUA_StatusTypeDef LUA_Status200 = LUA_PRIVATE_TABLIB_Set2(L, p, up - 1);
        if (LUA_Status200 != 0)
        {
          return LUA_Status200;
        }
        LUA_IdxTTypeDef LUA_Value201;
        LUA_StatusTypeDef LUA_Status202 = LUA_PRIVATE_TABLIB_Partition(&LUA_Value201, L, lo, up);
        if (LUA_Status202 != 0)
        {
          return LUA_Status202;
        }
        p = LUA_Value201;
        if ((p - lo) < (up - p))
        {
          {
            LUA_StatusTypeDef LUA_Status203 = LUA_PRIVATE_TABLIB_Auxsort(L, lo, p - 1, rnd);
            if (LUA_Status203 != 0)
            {
              return LUA_Status203;
            }
            n = p - lo;
            lo = p + 1;
          }
        }
        else
        {
          {
            LUA_StatusTypeDef LUA_Status204 = LUA_PRIVATE_TABLIB_Auxsort(L, p + 1, up, rnd);
            if (LUA_Status204 != 0)
            {
              return LUA_Status204;
            }
            n = up - p;
            up = p - 1;
          }
        }
        if (((up - lo) / 128) > n)
        {
          unsigned int LUA_Value205;
          LUA_StatusTypeDef LUA_Status206 = LUA_AUX_MakeSeed(&LUA_Value205, L);
          if (LUA_Status206 != 0)
          {
            return LUA_Status206;
          }
          rnd = LUA_Value205;
        }
      }
      LUA_Continue172:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLIB_Sort(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status207 = LUA_PRIVATE_TABLIB_Checktab(L, 1, (1 | 2) | 4);
  if (LUA_Status207 != 0)
  {
    return LUA_Status207;
  }
  0;
  LUA_IntegerTypeDef LUA_Value208;
  LUA_StatusTypeDef LUA_Status209 = LUA_AUX_Len(&LUA_Value208, L, 1);
  if (LUA_Status209 != 0)
  {
    return LUA_Status209;
  }
  LUA_IntegerTypeDef n = LUA_Value208;
  if (n > 1)
  {
    {
      int LUA_Value211 = !(!__builtin_expect((n < 2147483647) != 0, 1));
      if (!LUA_Value211)
      {
        LUA_StatusTypeDef LUA_Status210 = LUA_AUX_ArgError(L, 1, "array too big");
        if (LUA_Status210 != 0)
        {
          return LUA_Status210;
        }
        LUA_Value211 = !(!0);
      }
      (void) LUA_Value211;
      int LUA_Value212;
      LUA_StatusTypeDef LUA_Status213 = LUA_Type(&LUA_Value212, L, 2);
      if (LUA_Status213 != 0)
      {
        return LUA_Status213;
      }
      if (!(LUA_Value212 <= 0))
      {
        LUA_StatusTypeDef LUA_Status214 = LUA_AUX_CheckType(L, 2, 6);
        if (LUA_Status214 != 0)
        {
          return LUA_Status214;
        }
      }
      LUA_StatusTypeDef LUA_Status215 = LUA_SetTop(L, 2);
      if (LUA_Status215 != 0)
      {
        return LUA_Status215;
      }
      LUA_StatusTypeDef LUA_Status216 = LUA_PRIVATE_TABLIB_Auxsort(L, 1, (LUA_IdxTTypeDef) n, 0);
      if (LUA_Status216 != 0)
      {
        return LUA_Status216;
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef tab_funcs[] = {{"concat", LUA_PRIVATE_TABLIB_Tconcat}, {"create", LUA_PRIVATE_TABLIB_Tcreate}, {"insert", LUA_PRIVATE_TABLIB_Tinsert}, {"pack", LUA_PRIVATE_TABLIB_Tpack}, {"unpack", LUA_PRIVATE_TABLIB_Tunpack}, {"remove", LUA_PRIVATE_TABLIB_Tremove}, {"move", LUA_PRIVATE_TABLIB_Tmove}, {"sort", LUA_PRIVATE_TABLIB_Sort}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenTable(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status217 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status217 != 0)
  {
    return LUA_Status217;
  }
  0;
  LUA_StatusTypeDef LUA_Status218 = LUA_CreateTable(L, 0, ((sizeof(tab_funcs)) / (sizeof(tab_funcs[0]))) - 1);
  if (LUA_Status218 != 0)
  {
    return LUA_Status218;
  }
  0;
  LUA_StatusTypeDef LUA_Status219 = LUA_AUX_SetFunctions(L, tab_funcs, 0);
  if (LUA_Status219 != 0)
  {
    return LUA_Status219;
  }
  *pResult = 1;
  return 0;
  return 0;
}

