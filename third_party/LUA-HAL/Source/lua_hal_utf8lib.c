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
static LUA_IntegerTypeDef LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_IntegerTypeDef pos, size_t len)
{
  if (pos >= 0)
  {
    return pos;
  }
  else
  {
    if ((0u - ((size_t) pos)) > len)
    {
      return 0;
    }
    else
    {
      return (((LUA_IntegerTypeDef) len) + pos) + 1;
    }
  }
}


static const char *LUA_PRIVATE_UTF8LIB_Utf8_decode(const char *s, LUA_UInt32TypeDef *val, int strict)
{
  static const LUA_UInt32TypeDef limits[] = {~((LUA_UInt32TypeDef) 0), 0x80, 0x800, 0x10000u, 0x200000u, 0x4000000u};
  unsigned int c = (unsigned char) s[0];
  LUA_UInt32TypeDef res = 0;
  if (c < 0x80)
  {
    res = c;
  }
  else
  {
    if (c >= 0xfe)
    {
      return 0;
    }
    else
    {
      {
        int count = 0;
        {
          while (1)
          {
            if (!(c & 0x40))
              break;
            {
              unsigned int cc = (unsigned char) s[++count];
              if (!((cc & 0xC0) == 0x80))
              {
                return 0;
              }
              res = (res << 6) | (cc & 0x3F);
            }
            LUA_Continue1:
            {
              c <<= 1;
            }

          }

        }
        (void) 0;
        res |= ((LUA_UInt32TypeDef) (c & 0x7F)) << (count * 5);
        if ((res > 0x7FFFFFFFu) || (res < limits[count]))
        {
          return 0;
        }
        s += count;
      }
    }
  }
  if (strict)
  {
    {
      if ((res > 0x10FFFFu) || ((0xD800u <= res) && (res <= 0xDFFFu)))
      {
        return 0;
      }
    }
  }
  if (val)
  {
    *val = res;
  }
  return s + 1;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Utflen(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef n = 0;
  size_t len;
  const char *LUA_Value2;
  LUA_StatusTypeDef LUA_Status3 = LUA_AUX_CheckLString(&LUA_Value2, L, 1, &len);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  const char *s = LUA_Value2;
  LUA_IntegerTypeDef LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_AUX_OptInteger(&LUA_Value4, L, 2, 1);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  LUA_IntegerTypeDef posi = LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_Value4, len);
  LUA_IntegerTypeDef LUA_Value6;
  LUA_StatusTypeDef LUA_Status7 = LUA_AUX_OptInteger(&LUA_Value6, L, 3, -1);
  if (LUA_Status7 != 0)
  {
    return LUA_Status7;
  }
  LUA_IntegerTypeDef posj = LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_Value6, len);
  int LUA_Value8;
  LUA_StatusTypeDef LUA_Status9 = LUA_ToBoolean(&LUA_Value8, L, 4);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  int lax = LUA_Value8;
  int LUA_Value11 = !(!__builtin_expect(((1 <= posi) && ((--posi) <= ((LUA_IntegerTypeDef) len))) != 0, 1));
  if (!LUA_Value11)
  {
    LUA_StatusTypeDef LUA_Status10 = LUA_AUX_ArgError(L, 2, "initial position out of bounds");
    if (LUA_Status10 != 0)
    {
      return LUA_Status10;
    }
    LUA_Value11 = !(!0);
  }
  (void) LUA_Value11;
  int LUA_Value13 = !(!__builtin_expect(((--posj) < ((LUA_IntegerTypeDef) len)) != 0, 1));
  if (!LUA_Value13)
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_AUX_ArgError(L, 3, "final position out of bounds");
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
    LUA_Value13 = !(!0);
  }
  (void) LUA_Value13;
  {
    while (1)
    {
      if (!(posi <= posj))
        break;
      {
        const char *s1 = LUA_PRIVATE_UTF8LIB_Utf8_decode(s + posi, 0, !lax);
        if (s1 == 0)
        {
          {
            LUA_StatusTypeDef LUA_Status15 = LUA_PushNil(L);
            if (LUA_Status15 != 0)
            {
              return LUA_Status15;
            }
            LUA_StatusTypeDef LUA_Status16 = LUA_PushInteger(L, posi + 1);
            if (LUA_Status16 != 0)
            {
              return LUA_Status16;
            }
            *pResult = 2;
            return 0;
          }
        }
        posi = (LUA_IntegerTypeDef) ((size_t) (s1 - s));
        n++;
      }
      LUA_Continue14:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status17 = LUA_PushInteger(L, n);
  if (LUA_Status17 != 0)
  {
    return LUA_Status17;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Codepoint(int *pResult, LUA_StateTypeDef *L)
{
  size_t len;
  const char *LUA_Value18;
  LUA_StatusTypeDef LUA_Status19 = LUA_AUX_CheckLString(&LUA_Value18, L, 1, &len);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  const char *s = LUA_Value18;
  LUA_IntegerTypeDef LUA_Value20;
  LUA_StatusTypeDef LUA_Status21 = LUA_AUX_OptInteger(&LUA_Value20, L, 2, 1);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  LUA_IntegerTypeDef posi = LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_Value20, len);
  LUA_IntegerTypeDef LUA_Value22;
  LUA_StatusTypeDef LUA_Status23 = LUA_AUX_OptInteger(&LUA_Value22, L, 3, posi);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  LUA_IntegerTypeDef pose = LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_Value22, len);
  int LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_ToBoolean(&LUA_Value24, L, 4);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  int lax = LUA_Value24;
  int n;
  const char *se;
  int LUA_Value27 = !(!__builtin_expect((posi >= 1) != 0, 1));
  if (!LUA_Value27)
  {
    LUA_StatusTypeDef LUA_Status26 = LUA_AUX_ArgError(L, 2, "out of bounds");
    if (LUA_Status26 != 0)
    {
      return LUA_Status26;
    }
    LUA_Value27 = !(!0);
  }
  (void) LUA_Value27;
  int LUA_Value29 = !(!__builtin_expect((pose <= ((LUA_IntegerTypeDef) len)) != 0, 1));
  if (!LUA_Value29)
  {
    LUA_StatusTypeDef LUA_Status28 = LUA_AUX_ArgError(L, 3, "out of bounds");
    if (LUA_Status28 != 0)
    {
      return LUA_Status28;
    }
    LUA_Value29 = !(!0);
  }
  (void) LUA_Value29;
  if (posi > pose)
  {
    *pResult = 0;
    return 0;
  }
  if ((pose - posi) >= 2147483647)
  {
    LUA_StatusTypeDef LUA_Status30 = LUA_AUX_Error(L, "string slice too long");
    if (LUA_Status30 != 0)
    {
      return LUA_Status30;
    }
    *pResult = 0;
    return 0;
  }
  n = ((int) (pose - posi)) + 1;
  LUA_StatusTypeDef LUA_Status31 = LUA_AUX_CheckStack(L, n, "string slice too long");
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  n = 0;
  se = s + pose;
  {
    s += posi - 1;
    while (1)
    {
      if (!(s < se))
        break;
      {
        LUA_UInt32TypeDef code;
        s = LUA_PRIVATE_UTF8LIB_Utf8_decode(s, &code, !lax);
        if (s == 0)
        {
          LUA_StatusTypeDef LUA_Status33 = LUA_AUX_Error(L, "invalid UTF-8 code");
          if (LUA_Status33 != 0)
          {
            return LUA_Status33;
          }
          *pResult = 0;
          return 0;
        }
        LUA_StatusTypeDef LUA_Status34 = LUA_PushInteger(L, (LUA_IntegerTypeDef) code);
        if (LUA_Status34 != 0)
        {
          return LUA_Status34;
        }
        n++;
      }
      LUA_Continue32:
      {
        ;
      }

    }

  }
  *pResult = n;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Pushutfchar(LUA_StateTypeDef *L, int arg)
{
  LUA_IntegerTypeDef LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_AUX_CheckInteger(&LUA_Value35, L, arg);
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  LUA_UnsignedTypeDef code = (LUA_UnsignedTypeDef) LUA_Value35;
  int LUA_Value38 = !(!__builtin_expect((code <= 0x7FFFFFFFu) != 0, 1));
  if (!LUA_Value38)
  {
    LUA_StatusTypeDef LUA_Status37 = LUA_AUX_ArgError(L, arg, "value out of range");
    if (LUA_Status37 != 0)
    {
      return LUA_Status37;
    }
    LUA_Value38 = !(!0);
  }
  (void) LUA_Value38;
  const char *LUA_Value39;
  LUA_StatusTypeDef LUA_Status40 = LUA_PushFstring(&LUA_Value39, L, "%U", (unsigned long) code);
  if (LUA_Status40 != 0)
  {
    return LUA_Status40;
  }
  LUA_Value39;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Utfchar(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_GetTop(&LUA_Value41, L);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  int n = LUA_Value41;
  if (n == 1)
  {
    LUA_StatusTypeDef LUA_Status43 = LUA_PRIVATE_UTF8LIB_Pushutfchar(L, 1);
    if (LUA_Status43 != 0)
    {
      return LUA_Status43;
    }
  }
  else
  {
    {
      int i;
      LUA_AuxBufferTypeDef b;
      LUA_StatusTypeDef LUA_Status44 = LUA_AUX_BuffInit(L, &b);
      if (LUA_Status44 != 0)
      {
        return LUA_Status44;
      }
      {
        i = 1;
        while (1)
        {
          if (!(i <= n))
            break;
          {
            LUA_StatusTypeDef LUA_Status46 = LUA_PRIVATE_UTF8LIB_Pushutfchar(L, i);
            if (LUA_Status46 != 0)
            {
              return LUA_Status46;
            }
            LUA_StatusTypeDef LUA_Status47 = LUA_AUX_AddValue(&b);
            if (LUA_Status47 != 0)
            {
              return LUA_Status47;
            }
          }
          LUA_Continue45:
          {
            i++;
          }

        }

      }
      LUA_StatusTypeDef LUA_Status48 = LUA_AUX_PushResult(&b);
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


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Byteoffset(int *pResult, LUA_StateTypeDef *L)
{
  size_t len;
  const char *LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_AUX_CheckLString(&LUA_Value49, L, 1, &len);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  const char *s = LUA_Value49;
  LUA_IntegerTypeDef LUA_Value51;
  LUA_StatusTypeDef LUA_Status52 = LUA_AUX_CheckInteger(&LUA_Value51, L, 2);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  LUA_IntegerTypeDef n = LUA_Value51;
  LUA_IntegerTypeDef posi = (n >= 0) ? (1) : (((LUA_IntegerTypeDef) len) + 1);
  LUA_IntegerTypeDef LUA_Value53;
  LUA_StatusTypeDef LUA_Status54 = LUA_AUX_OptInteger(&LUA_Value53, L, 3, posi);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  posi = LUA_PRIVATE_UTF8LIB_U_posrelat(LUA_Value53, len);
  int LUA_Value56 = !(!__builtin_expect(((1 <= posi) && ((--posi) <= ((LUA_IntegerTypeDef) len))) != 0, 1));
  if (!LUA_Value56)
  {
    LUA_StatusTypeDef LUA_Status55 = LUA_AUX_ArgError(L, 3, "position out of bounds");
    if (LUA_Status55 != 0)
    {
      return LUA_Status55;
    }
    LUA_Value56 = !(!0);
  }
  (void) LUA_Value56;
  if (n == 0)
  {
    {
      {
        while (1)
        {
          if (!((posi > 0) && (((*(s + posi)) & 0xC0) == 0x80)))
            break;
          posi--;
          LUA_Continue57:
          {
            ;
          }

        }

      }
    }
  }
  else
  {
    {
      if (((*(s + posi)) & 0xC0) == 0x80)
      {
        LUA_StatusTypeDef LUA_Status58 = LUA_AUX_Error(L, "initial position is a continuation byte");
        if (LUA_Status58 != 0)
        {
          return LUA_Status58;
        }
        *pResult = 0;
        return 0;
      }
      if (n < 0)
      {
        {
          {
            while (1)
            {
              if (!((n < 0) && (posi > 0)))
                break;
              {
                while (1)
                {
                  {
                    posi--;
                  }
                  LUA_Continue60:
                  {
                    if (!((posi > 0) && (((*(s + posi)) & 0xC0) == 0x80)))
                      break;
                  }

                }

                n++;
              }
              LUA_Continue59:
              {
                ;
              }

            }

          }
        }
      }
      else
      {
        {
          n--;
          {
            while (1)
            {
              if (!((n > 0) && (posi < ((LUA_IntegerTypeDef) len))))
                break;
              {
                while (1)
                {
                  {
                    posi++;
                  }
                  LUA_Continue62:
                  {
                    if (!(((*(s + posi)) & 0xC0) == 0x80))
                      break;
                  }

                }

                n--;
              }
              LUA_Continue61:
              {
                ;
              }

            }

          }
        }
      }
    }
  }
  if (n != 0)
  {
    {
      LUA_StatusTypeDef LUA_Status63 = LUA_PushNil(L);
      if (LUA_Status63 != 0)
      {
        return LUA_Status63;
      }
      *pResult = 1;
      return 0;
    }
  }
  LUA_StatusTypeDef LUA_Status64 = LUA_PushInteger(L, posi + 1);
  if (LUA_Status64 != 0)
  {
    return LUA_Status64;
  }
  if ((s[posi] & 0x80) != 0)
  {
    {
      if ((s[posi] & 0xC0) == 0x80)
      {
        LUA_StatusTypeDef LUA_Status65 = LUA_AUX_Error(L, "initial position is a continuation byte");
        if (LUA_Status65 != 0)
        {
          return LUA_Status65;
        }
        *pResult = 0;
        return 0;
      }
      {
        while (1)
        {
          if (!(((*((s + posi) + 1)) & 0xC0) == 0x80))
            break;
          posi++;
          LUA_Continue66:
          {
            ;
          }

        }

      }
    }
  }
  LUA_StatusTypeDef LUA_Status67 = LUA_PushInteger(L, posi + 1);
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Iter_aux(int *pResult, LUA_StateTypeDef *L, int strict)
{
  size_t len;
  const char *LUA_Value68;
  LUA_StatusTypeDef LUA_Status69 = LUA_AUX_CheckLString(&LUA_Value68, L, 1, &len);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  const char *s = LUA_Value68;
  LUA_IntegerTypeDef LUA_Value70;
  LUA_StatusTypeDef LUA_Status71 = LUA_ToIntegerX(&LUA_Value70, L, 2, 0);
  if (LUA_Status71 != 0)
  {
    return LUA_Status71;
  }
  LUA_UnsignedTypeDef n = (LUA_UnsignedTypeDef) LUA_Value70;
  if (n < len)
  {
    {
      {
        while (1)
        {
          if (!(((*(s + n)) & 0xC0) == 0x80))
            break;
          n++;
          LUA_Continue72:
          {
            ;
          }

        }

      }
    }
  }
  if (n >= len)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      LUA_UInt32TypeDef code;
      const char *next = LUA_PRIVATE_UTF8LIB_Utf8_decode(s + n, &code, strict);
      if ((next == 0) || (((*next) & 0xC0) == 0x80))
      {
        LUA_StatusTypeDef LUA_Status73 = LUA_AUX_Error(L, "invalid UTF-8 code");
        if (LUA_Status73 != 0)
        {
          return LUA_Status73;
        }
        *pResult = 0;
        return 0;
      }
      LUA_StatusTypeDef LUA_Status74 = LUA_PushInteger(L, (LUA_IntegerTypeDef) (n + 1));
      if (LUA_Status74 != 0)
      {
        return LUA_Status74;
      }
      LUA_StatusTypeDef LUA_Status75 = LUA_PushInteger(L, (LUA_IntegerTypeDef) code);
      if (LUA_Status75 != 0)
      {
        return LUA_Status75;
      }
      *pResult = 2;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Iter_auxstrict(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value76;
  LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_UTF8LIB_Iter_aux(&LUA_Value76, L, 1);
  if (LUA_Status77 != 0)
  {
    return LUA_Status77;
  }
  *pResult = LUA_Value76;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Iter_auxlax(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value78;
  LUA_StatusTypeDef LUA_Status79 = LUA_PRIVATE_UTF8LIB_Iter_aux(&LUA_Value78, L, 0);
  if (LUA_Status79 != 0)
  {
    return LUA_Status79;
  }
  *pResult = LUA_Value78;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UTF8LIB_Iter_codes(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value80;
  LUA_StatusTypeDef LUA_Status81 = LUA_ToBoolean(&LUA_Value80, L, 2);
  if (LUA_Status81 != 0)
  {
    return LUA_Status81;
  }
  int lax = LUA_Value80;
  const char *LUA_Value82;
  LUA_StatusTypeDef LUA_Status83 = LUA_AUX_CheckLString(&LUA_Value82, L, 1, 0);
  if (LUA_Status83 != 0)
  {
    return LUA_Status83;
  }
  const char *s = LUA_Value82;
  int LUA_Value85 = !(!__builtin_expect((!(((*s) & 0xC0) == 0x80)) != 0, 1));
  if (!LUA_Value85)
  {
    LUA_StatusTypeDef LUA_Status84 = LUA_AUX_ArgError(L, 1, "invalid UTF-8 code");
    if (LUA_Status84 != 0)
    {
      return LUA_Status84;
    }
    LUA_Value85 = !(!0);
  }
  (void) LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_PushCClosure(L, (lax) ? (LUA_PRIVATE_UTF8LIB_Iter_auxlax) : (LUA_PRIVATE_UTF8LIB_Iter_auxstrict), 0);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  LUA_StatusTypeDef LUA_Status87 = LUA_PushValue(L, 1);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  LUA_StatusTypeDef LUA_Status88 = LUA_PushInteger(L, 0);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  *pResult = 3;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef funcs[] = {{"offset", LUA_PRIVATE_UTF8LIB_Byteoffset}, {"codepoint", LUA_PRIVATE_UTF8LIB_Codepoint}, {"char", LUA_PRIVATE_UTF8LIB_Utfchar}, {"len", LUA_PRIVATE_UTF8LIB_Utflen}, {"codes", LUA_PRIVATE_UTF8LIB_Iter_codes}, {"charpattern", 0}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenUtf8(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status89 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  0;
  LUA_StatusTypeDef LUA_Status90 = LUA_CreateTable(L, 0, ((sizeof(funcs)) / (sizeof(funcs[0]))) - 1);
  if (LUA_Status90 != 0)
  {
    return LUA_Status90;
  }
  0;
  LUA_StatusTypeDef LUA_Status91 = LUA_AUX_SetFunctions(L, funcs, 0);
  if (LUA_Status91 != 0)
  {
    return LUA_Status91;
  }
  const char *LUA_Value92;
  LUA_StatusTypeDef LUA_Status93 = LUA_PushLString(&LUA_Value92, L, "[\0-\x7F\xC2-\xFD][\x80-\xBF]*", ((sizeof("[\0-\x7F\xC2-\xFD][\x80-\xBF]*")) / (sizeof(char))) - 1);
  if (LUA_Status93 != 0)
  {
    return LUA_Status93;
  }
  LUA_Value92;
  LUA_StatusTypeDef LUA_Status94 = LUA_SetField(L, -2, "charpattern");
  if (LUA_Status94 != 0)
  {
    return LUA_Status94;
  }
  *pResult = 1;
  return 0;
  return 0;
}

