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
LUA_ByteTypeDef LUA_OBJECT_Ceillog2(unsigned int x)
{
  static const LUA_ByteTypeDef log_2[256] = {0, 1, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 4, 4, 4, 4, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8};
  int l = 0;
  x--;
  {
    while (1)
    {
      if (!(x >= 256))
        break;
      {
        l += 8;
        x >>= 8;
      }
      LUA_Continue1:
      {
        ;
      }

    }

  }
  return (LUA_ByteTypeDef) (l + log_2[x]);
}


LUA_ByteTypeDef LUA_OBJECT_Codeparam(unsigned int p)
{
  if (p >= ((((LUA_UnsignedMemSizeTypeDef) 0x1F) << ((0xF - 7) - 1)) * 100u))
  {
    return 0xFF;
  }
  else
  {
    {
      p = ((((LUA_UInt32TypeDef) p) * 128) + 99) / 100;
      if (p < 0x10)
      {
        {
          return (LUA_ByteTypeDef) p;
        }
      }
      else
      {
        {
          unsigned log = LUA_OBJECT_Ceillog2(p + 1) - 5u;
          return (LUA_ByteTypeDef) (((p >> log) - 0x10) | ((log + 1) << 4));
        }
      }
    }
  }
}


LUA_MemSizeTypeDef LUA_OBJECT_Applyparam(LUA_ByteTypeDef p, LUA_MemSizeTypeDef x)
{
  int m = p & 0xF;
  int e = p >> 4;
  if (e > 0)
  {
    {
      e--;
      m += 0x10;
    }
  }
  e -= 7;
  if (e >= 0)
  {
    {
      if (x < ((((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) / 0x1F) >> e))
      {
        return (x * m) << e;
      }
      else
      {
        return (LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1);
      }
    }
  }
  else
  {
    {
      e = -e;
      if (x < (((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) / 0x1F))
      {
        return (x * m) >> e;
      }
      else
      {
        if ((x >> e) < (((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) / 0x1F))
        {
          return (x >> e) * m;
        }
        else
        {
          return (LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1);
        }
      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_OBJECT_Intarith(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int op, LUA_IntegerTypeDef v1, LUA_IntegerTypeDef v2)
{
  switch (op)
  {
    {
      case 0:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) + ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 1:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) - ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 2:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) * ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 3:
        ;
        LUA_IntegerTypeDef LUA_Value2;
        LUA_StatusTypeDef LUA_Status3 = LUA_VM_Mod(&LUA_Value2, L, v1, v2);
        if (LUA_Status3 != 0)
      {
        return LUA_Status3;
      }
        *pResult = LUA_Value2;
        return 0;

      case 6:
        ;
        LUA_IntegerTypeDef LUA_Value4;
        LUA_StatusTypeDef LUA_Status5 = LUA_VM_IdIv(&LUA_Value4, L, v1, v2);
        if (LUA_Status5 != 0)
      {
        return LUA_Status5;
      }
        *pResult = LUA_Value4;
        return 0;

      case 7:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) & ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 8:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) | ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 9:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) v1) ^ ((LUA_UnsignedTypeDef) v2));
        return 0;

      case 10:
        ;
        *pResult = LUA_VM_Shiftl(v1, v2);
        return 0;

      case 11:
        ;
        *pResult = LUA_VM_Shiftl(v1, (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) v2)));
        return 0;

      case 12:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) v1));
        return 0;

      case 13:
        ;
        *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) (~((LUA_UnsignedTypeDef) 0))) ^ ((LUA_UnsignedTypeDef) v1));
        return 0;

      default:
        ;
        (void) 0;
        *pResult = 0;
        return 0;

    }
  }

  return 0;
}


static LUA_NumberTypeDef LUA_PRIVATE_OBJECT_Numarith(LUA_StateTypeDef *L, int op, LUA_NumberTypeDef v1, LUA_NumberTypeDef v2)
{
  switch (op)
  {
    {
      case 0:
        ;
        (void) L;
        return v1 + v2;

      case 1:
        ;
        (void) L;
        return v1 - v2;

      case 2:
        ;
        (void) L;
        return v1 * v2;

      case 5:
        ;
        (void) L;
        return v1 / v2;

      case 4:
        ;
        (void) L;
        return (v2 == 2) ? (v1 * v1) : (pow(v1, v2));

      case 6:
        ;
        (void) L;
        return floor(v1 / v2);

      case 12:
        ;
        (void) L;
        return -v1;

      case 3:
        ;
        return LUA_VM_Modf(L, v1, v2);

      default:
        ;
        (void) 0;
        return 0;

    }
  }

}


LUA_StatusTypeDef LUA_OBJECT_RawArith(int *pResult, LUA_StateTypeDef *L, int op, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_TValueTypeDef *res)
{
  switch (op)
  {
    {
      case 7:
        ;

      case 8:
        ;

      case 9:
        ;

      case 10:
        ;

      case 11:
        ;

      case 13:
        ;
      {
        LUA_IntegerTypeDef i1;
        LUA_IntegerTypeDef i2;
        int LUA_Value6;
        if (__builtin_expect((p1->tt_ == (3 | (0 << 4))) != 0, 1))
        {
          (void) 0;
          *(&i1) = p1->value_.i;
          LUA_Value6 = 1;
        }
        else
        {
          LUA_Value6 = LUA_VM_ToIntegerNs(p1, &i1, F2Ieq);
        }
        int LUA_Value8 = !(!LUA_Value6);
        if (LUA_Value8)
        {
          int LUA_Value7;
          if (__builtin_expect((p2->tt_ == (3 | (0 << 4))) != 0, 1))
          {
            (void) 0;
            *(&i2) = p2->value_.i;
            LUA_Value7 = 1;
          }
          else
          {
            LUA_Value7 = LUA_VM_ToIntegerNs(p2, &i2, F2Ieq);
          }
          LUA_Value8 = !(!LUA_Value7);
        }
        if (LUA_Value8)
        {
          {
            {
              LUA_TValueTypeDef *io = res;
              LUA_IntegerTypeDef LUA_Value9;
              LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_OBJECT_Intarith(&LUA_Value9, L, op, i1, i2);
              if (LUA_Status10 != 0)
              {
                return LUA_Status10;
              }
              io->value_.i = LUA_Value9;
              io->tt_ = 3 | (0 << 4);
            }
            ;
            *pResult = 1;
            return 0;
          }
        }
        else
        {
          *pResult = 0;
          return 0;
        }
      }

      case 5:
        ;

      case 4:
        ;
      {
        LUA_NumberTypeDef n1;
        LUA_NumberTypeDef n2;
        int LUA_Value12;
        if (p1->tt_ == (3 | (1 << 4)))
        {
          (void) 0;
          n1 = p1->value_.n;
          LUA_Value12 = 1;
        }
        else
        {
          int LUA_Value11;
          if (p1->tt_ == (3 | (0 << 4)))
          {
            (void) 0;
            n1 = (LUA_NumberTypeDef) p1->value_.i;
            LUA_Value11 = 1;
          }
          else
          {
            LUA_Value11 = 0;
          }
          LUA_Value12 = LUA_Value11;
        }
        int LUA_Value15 = !(!LUA_Value12);
        if (LUA_Value15)
        {
          int LUA_Value14;
          if (p2->tt_ == (3 | (1 << 4)))
          {
            (void) 0;
            n2 = p2->value_.n;
            LUA_Value14 = 1;
          }
          else
          {
            int LUA_Value13;
            if (p2->tt_ == (3 | (0 << 4)))
            {
              (void) 0;
              n2 = (LUA_NumberTypeDef) p2->value_.i;
              LUA_Value13 = 1;
            }
            else
            {
              LUA_Value13 = 0;
            }
            LUA_Value14 = LUA_Value13;
          }
          LUA_Value15 = !(!LUA_Value14);
        }
        if (LUA_Value15)
        {
          {
            {
              LUA_TValueTypeDef *io = res;
              io->value_.n = LUA_PRIVATE_OBJECT_Numarith(L, op, n1, n2);
              io->tt_ = 3 | (1 << 4);
            }
            ;
            *pResult = 1;
            return 0;
          }
        }
        else
        {
          *pResult = 0;
          return 0;
        }
      }

      default:
        ;
      {
        LUA_NumberTypeDef n1;
        LUA_NumberTypeDef n2;
        if ((p1->tt_ == (3 | (0 << 4))) && (p2->tt_ == (3 | (0 << 4))))
        {
          {
            {
              LUA_TValueTypeDef *io = res;
              (void) 0;
              (void) 0;
              LUA_IntegerTypeDef LUA_Value16;
              LUA_StatusTypeDef LUA_Status17 = LUA_PRIVATE_OBJECT_Intarith(&LUA_Value16, L, op, p1->value_.i, p2->value_.i);
              if (LUA_Status17 != 0)
              {
                return LUA_Status17;
              }
              io->value_.i = LUA_Value16;
              io->tt_ = 3 | (0 << 4);
            }
            ;
            *pResult = 1;
            return 0;
          }
        }
        else
        {
          int LUA_Value19;
          if (p1->tt_ == (3 | (1 << 4)))
          {
            (void) 0;
            n1 = p1->value_.n;
            LUA_Value19 = 1;
          }
          else
          {
            int LUA_Value18;
            if (p1->tt_ == (3 | (0 << 4)))
            {
              (void) 0;
              n1 = (LUA_NumberTypeDef) p1->value_.i;
              LUA_Value18 = 1;
            }
            else
            {
              LUA_Value18 = 0;
            }
            LUA_Value19 = LUA_Value18;
          }
          int LUA_Value22 = !(!LUA_Value19);
          if (LUA_Value22)
          {
            int LUA_Value21;
            if (p2->tt_ == (3 | (1 << 4)))
            {
              (void) 0;
              n2 = p2->value_.n;
              LUA_Value21 = 1;
            }
            else
            {
              int LUA_Value20;
              if (p2->tt_ == (3 | (0 << 4)))
              {
                (void) 0;
                n2 = (LUA_NumberTypeDef) p2->value_.i;
                LUA_Value20 = 1;
              }
              else
              {
                LUA_Value20 = 0;
              }
              LUA_Value21 = LUA_Value20;
            }
            LUA_Value22 = !(!LUA_Value21);
          }
          if (LUA_Value22)
          {
            {
              {
                LUA_TValueTypeDef *io = res;
                io->value_.n = LUA_PRIVATE_OBJECT_Numarith(L, op, n1, n2);
                io->tt_ = 3 | (1 << 4);
              }
              ;
              *pResult = 1;
              return 0;
            }
          }
          else
          {
            *pResult = 0;
            return 0;
          }
        }
      }

    }
  }

  return 0;
}


LUA_StatusTypeDef LUA_OBJECT_Arith(LUA_StateTypeDef *L, int op, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res)
{
  int LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_OBJECT_RawArith(&LUA_Value23, L, op, p1, p2, &res->val);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  if (!LUA_Value23)
  {
    {
      LUA_StatusTypeDef LUA_Status25 = LUA_TM_TrybinTM(L, p1, p2, res, (LUA_TMSTypeDef) ((op - 0) + TM_ADD));
      if (LUA_Status25 != 0)
      {
        return LUA_Status25;
      }
    }
  }
  return 0;
}


LUA_ByteTypeDef LUA_OBJECT_HexaValue(int c)
{
  (void) 0;
  if (luai_ctype_[c + 1] & (1 << 1))
  {
    return (LUA_ByteTypeDef) (c - '0');
  }
  else
  {
    (void) 0;
    return (LUA_ByteTypeDef) (((c | ('A' ^ 'a')) - 'a') + 10);
  }
}


static int LUA_PRIVATE_OBJECT_Isneg(const char **s)
{
  if ((*(*s)) == '-')
  {
    {
      (*s)++;
      return 1;
    }
  }
  else
  {
    if ((*(*s)) == '+')
    {
      (*s)++;
    }
  }
  return 0;
}


static const char *LUA_PRIVATE_OBJECT_L_str2dloc(const char *s, LUA_NumberTypeDef *result, int mode)
{
  char *endptr;
  *result = (mode == 'x') ? (strtod(s, &endptr)) : (strtod(s, &endptr));
  if (endptr == s)
  {
    return 0;
  }
  {
    while (1)
    {
      if (!(luai_ctype_[((unsigned char) (*endptr)) + 1] & (1 << 3)))
        break;
      endptr++;
      LUA_Continue26:
      {
        ;
      }

    }

  }
  return ((*endptr) == '\0') ? (endptr) : (0);
}


static const char *LUA_PRIVATE_OBJECT_L_str2d(const char *s, LUA_NumberTypeDef *result)
{
  const char *endptr;
  const char *pmode = strpbrk(s, ".xXnN");
  int LUA_Value27;
  if (pmode)
  {
    (void) 0;
    LUA_Value27 = ((unsigned char) (*pmode)) | ('A' ^ 'a');
  }
  else
  {
    LUA_Value27 = 0;
  }
  int mode = LUA_Value27;
  if (mode == 'n')
  {
    return 0;
  }
  endptr = LUA_PRIVATE_OBJECT_L_str2dloc(s, result, mode);
  if (endptr == 0)
  {
    {
      char buff[200 + 1];
      const char *pdot = strchr(s, '.');
      if ((pdot == 0) || (strlen(s) > 200))
      {
        return 0;
      }
      strcpy(buff, s);
      buff[pdot - s] = localeconv()->decimal_point[0];
      endptr = LUA_PRIVATE_OBJECT_L_str2dloc(buff, result, mode);
      if (endptr != 0)
      {
        endptr = s + (endptr - buff);
      }
    }
  }
  return endptr;
}


static const char *LUA_PRIVATE_OBJECT_L_str2int(const char *s, LUA_IntegerTypeDef *result)
{
  LUA_UnsignedTypeDef a = 0;
  int empty = 1;
  int neg;
  {
    while (1)
    {
      if (!(luai_ctype_[((unsigned char) (*s)) + 1] & (1 << 3)))
        break;
      s++;
      LUA_Continue28:
      {
        ;
      }

    }

  }
  neg = LUA_PRIVATE_OBJECT_Isneg(&s);
  if ((s[0] == '0') && ((s[1] == 'x') || (s[1] == 'X')))
  {
    {
      s += 2;
      {
        while (1)
        {
          if (!(luai_ctype_[((unsigned char) (*s)) + 1] & (1 << 4)))
            break;
          {
            a = (a * 16) + LUA_OBJECT_HexaValue(*s);
            empty = 0;
          }
          LUA_Continue29:
          {
            s++;
          }

        }

      }
    }
  }
  else
  {
    {
      {
        while (1)
        {
          if (!(luai_ctype_[((unsigned char) (*s)) + 1] & (1 << 1)))
            break;
          {
            int d = (*s) - '0';
            if ((a >= ((LUA_UnsignedTypeDef) (9223372036854775807LL / 10))) && ((a > ((LUA_UnsignedTypeDef) (9223372036854775807LL / 10))) || (d > (((int) (9223372036854775807LL % 10)) + neg))))
            {
              return 0;
            }
            a = (a * 10) + ((unsigned int) d);
            empty = 0;
          }
          LUA_Continue30:
          {
            s++;
          }

        }

      }
    }
  }
  {
    while (1)
    {
      if (!(luai_ctype_[((unsigned char) (*s)) + 1] & (1 << 3)))
        break;
      s++;
      LUA_Continue31:
      {
        ;
      }

    }

  }
  if (empty || ((*s) != '\0'))
  {
    return 0;
  }
  else
  {
    {
      *result = (LUA_IntegerTypeDef) ((neg) ? (0u - a) : (a));
      return s;
    }
  }
}


size_t LUA_OBJECT_Str2Num(const char *s, LUA_TValueTypeDef *o)
{
  LUA_IntegerTypeDef i;
  LUA_NumberTypeDef n;
  const char *e;
  if ((e = LUA_PRIVATE_OBJECT_L_str2int(s, &i)) != 0)
  {
    {
      {
        LUA_TValueTypeDef *io = o;
        io->value_.i = i;
        io->tt_ = 3 | (0 << 4);
      }
      ;
    }
  }
  else
  {
    if ((e = LUA_PRIVATE_OBJECT_L_str2d(s, &n)) != 0)
    {
      {
        {
          LUA_TValueTypeDef *io = o;
          io->value_.n = n;
          io->tt_ = 3 | (1 << 4);
        }
        ;
      }
    }
    else
    {
      return 0;
    }
  }
  return ((size_t) (e - s)) + 1;
}


int LUA_OBJECT_Utf8esc(char *buff, LUA_UInt32TypeDef x)
{
  int n = 1;
  (void) 0;
  if (x < 0x80)
  {
    buff[8 - 1] = (char) x;
  }
  else
  {
    {
      unsigned int mfb = 0x3f;
      while (1)
      {
        {
          buff[8 - (n++)] = (char) (0x80 | (x & 0x3f));
          x >>= 6;
          mfb >>= 1;
        }
        LUA_Continue32:
        {
          if (!(x > mfb))
            break;
        }

      }

      buff[8 - n] = (char) (((~mfb) << 1) | x);
    }
  }
  return n;
}


static int LUA_PRIVATE_OBJECT_TostringbuffFloat(LUA_NumberTypeDef n, char *buff)
{
  int len = snprintf(buff, 64, "%.15g", (double) n);
  LUA_NumberTypeDef check = strtod(buff, 0);
  if (check != n)
  {
    {
      len = snprintf(buff, 64, "%.17g", (double) n);
    }
  }
  if (buff[strspn(buff, "-0123456789")] == '\0')
  {
    {
      buff[len++] = localeconv()->decimal_point[0];
      buff[len++] = '0';
    }
  }
  return len;
}


unsigned LUA_OBJECT_ToStringBuff(const LUA_TValueTypeDef *obj, char *buff)
{
  int len;
  (void) 0;
  if (obj->tt_ == (3 | (0 << 4)))
  {
    (void) 0;
    len = snprintf(buff, 64, "%lld", (long long) obj->value_.i);
  }
  else
  {
    (void) 0;
    len = LUA_PRIVATE_OBJECT_TostringbuffFloat(obj->value_.n, buff);
  }
  (void) 0;
  return (unsigned int) len;
}


LUA_StatusTypeDef LUA_OBJECT_ToString(LUA_StateTypeDef *L, LUA_TValueTypeDef *obj)
{
  char buff[64];
  unsigned len = LUA_OBJECT_ToStringBuff(obj, buff);
  {
    LUA_TValueTypeDef *io = obj;
    LUA_TStringTypeDef *LUA_Value33;
    LUA_StatusTypeDef LUA_Status34 = LUA_STRING_NewLstr(&LUA_Value33, L, buff, len);
    if (LUA_Status34 != 0)
    {
      return LUA_Status34;
    }
    LUA_TStringTypeDef *x_ = LUA_Value33;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  return 0;
}


typedef struct LUA_BuffFSTypeDef
{
  LUA_StateTypeDef *L;
  char *b;
  size_t buffsize;
  size_t blen;
  int err;
  char space[(unsigned int) ((60 + 64) + 95)];
} LUA_BuffFSTypeDef;
static void LUA_PRIVATE_OBJECT_Initbuff(LUA_StateTypeDef *L, LUA_BuffFSTypeDef *buff)
{
  buff->L = L;
  buff->b = buff->space;
  buff->buffsize = sizeof(buff->space);
  buff->blen = 0;
  buff->err = 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OBJECT_Pushbuff(LUA_StateTypeDef *L, void *ud)
{
  LUA_BuffFSTypeDef *buff = (LUA_BuffFSTypeDef *) ud;
  switch (buff->err)
  {
    {
      case 1:
        ;
        LUA_StatusTypeDef LUA_Status35 = LUA_DO_RaiseStatus(L, 4);
        if (LUA_Status35 != 0)
      {
        return LUA_Status35;
      }
        break;

      case 2:
        ;
        if ((buff->buffsize - buff->blen) < 3)
      {
        strcpy((buff->b + buff->blen) - 3, "...");
      }
      else
      {
        {
          strcpy(buff->b + buff->blen, "...");
          buff->blen += 3;
        }
      }

      default:
        ;
      {
        LUA_TStringTypeDef *LUA_Value36;
        LUA_StatusTypeDef LUA_Status37 = LUA_STRING_NewLstr(&LUA_Value36, L, buff->b, buff->blen);
        if (LUA_Status37 != 0)
        {
          return LUA_Status37;
        }
        LUA_TStringTypeDef *ts = LUA_Value36;
        {
          LUA_TValueTypeDef *io = &L->top.p->val;
          LUA_TStringTypeDef *x_ = ts;
          (void) 0;
          io->value_.gc = (LUA_GCObjectTypeDef *) x_;
          io->tt_ = x_->tt | (1 << 6);
          (void) L;
          (void) 0;
        }
        ;
        L->top.p++;
      }

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OBJECT_Clearbuff(const char **pResult, LUA_BuffFSTypeDef *buff)
{
  LUA_StateTypeDef *L = buff->L;
  const char *res;
  LUA_ThreadStatusTypeDef LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_DO_RunProtected(&LUA_Value38, L, LUA_PRIVATE_OBJECT_Pushbuff, buff);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  if (LUA_Value38 != 0)
  {
    res = 0;
  }
  else
  {
    (void) 0;
    (void) 0;
    char *LUA_Value40;
    if (((LUA_TStringTypeDef *) (&(L->top.p - 1)->val)->value_.gc)->shrlen >= 0)
    {
      (void) 0;
      (void) 0;
      LUA_Value40 = (char *) (&((LUA_TStringTypeDef *) (&(L->top.p - 1)->val)->value_.gc)->contents);
    }
    else
    {
      (void) 0;
      (void) 0;
      LUA_Value40 = ((LUA_TStringTypeDef *) (&(L->top.p - 1)->val)->value_.gc)->contents;
    }
    res = LUA_Value40;
  }
  if (buff->b != buff->space)
  {
    LUA_MEM_Free(L, buff->b, buff->buffsize * (sizeof(*buff->b)));
  }
  *pResult = res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OBJECT_Addstr2buff(LUA_BuffFSTypeDef *buff, const char *str, size_t slen)
{
  size_t left = buff->buffsize - buff->blen;
  if (buff->err)
  {
    return 0;
  }
  if (slen > left)
  {
    {
      if (slen > (((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) / 2) - buff->blen))
      {
        {
          memcpy(buff->b + buff->blen, str, left);
          buff->blen = buff->buffsize;
          buff->err = 2;
          return 0;
        }
      }
      else
      {
        {
          size_t newsize = buff->buffsize + slen;
          char *LUA_Value45;
          if (buff->b == buff->space)
          {
            void *LUA_Value41;
            LUA_StatusTypeDef LUA_Status42 = LUA_MEM_ReAlloc(&LUA_Value41, buff->L, 0, ((size_t) 0) * (sizeof(char)), ((size_t) newsize) * (sizeof(char)));
            if (LUA_Status42 != 0)
            {
              return LUA_Status42;
            }
            LUA_Value45 = (char *) LUA_Value41;
          }
          else
          {
            void *LUA_Value43;
            LUA_StatusTypeDef LUA_Status44 = LUA_MEM_ReAlloc(&LUA_Value43, buff->L, buff->b, ((size_t) buff->buffsize) * (sizeof(char)), ((size_t) newsize) * (sizeof(char)));
            if (LUA_Status44 != 0)
            {
              return LUA_Status44;
            }
            LUA_Value45 = (char *) LUA_Value43;
          }
          char *newb = LUA_Value45;
          if (newb == 0)
          {
            {
              buff->err = 1;
              return 0;
            }
          }
          if (buff->b == buff->space)
          {
            memcpy(newb, buff->b, buff->blen);
          }
          buff->b = newb;
          buff->buffsize = newsize;
        }
      }
    }
  }
  memcpy(buff->b + buff->blen, str, slen);
  buff->blen += slen;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OBJECT_Addnum2buff(LUA_BuffFSTypeDef *buff, LUA_TValueTypeDef *num)
{
  char numbuff[64];
  unsigned len = LUA_OBJECT_ToStringBuff(num, numbuff);
  LUA_StatusTypeDef LUA_Status46 = LUA_PRIVATE_OBJECT_Addstr2buff(buff, numbuff, len);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  return 0;
}


LUA_StatusTypeDef LUA_OBJECT_PushVfstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, va_list argp)
{
  LUA_BuffFSTypeDef buff;
  const char *e;
  LUA_PRIVATE_OBJECT_Initbuff(L, &buff);
  {
    while (1)
    {
      if (!((e = strchr(fmt, '%')) != 0))
        break;
      {
        LUA_StatusTypeDef LUA_Status48 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, fmt, (size_t) (e - fmt));
        if (LUA_Status48 != 0)
        {
          return LUA_Status48;
        }
        switch (*(e + 1))
        {
          {
            case 's':
              ;
            {
              const char *s = LUA_VA_char(argp);
              if (s == 0)
              {
                s = "(null)";
              }
              LUA_StatusTypeDef LUA_Status49 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, s, strlen(s));
              if (LUA_Status49 != 0)
              {
                return LUA_Status49;
              }
              break;
            }

            case 'c':
              ;
            {
              char c = (char) LUA_VA_int(argp);
              LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, &c, sizeof(char));
              if (LUA_Status50 != 0)
              {
                return LUA_Status50;
              }
              break;
            }

            case 'd':
              ;
            {
              LUA_TValueTypeDef num;
              {
                LUA_TValueTypeDef *io = &num;
                io->value_.i = LUA_VA_int(argp);
                io->tt_ = 3 | (0 << 4);
              }
              ;
              LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_OBJECT_Addnum2buff(&buff, &num);
              if (LUA_Status51 != 0)
              {
                return LUA_Status51;
              }
              break;
            }

            case 'I':
              ;
            {
              LUA_TValueTypeDef num;
              {
                LUA_TValueTypeDef *io = &num;
                io->value_.i = (LUA_IntegerTypeDef) LUA_VA_l_uacInt(argp);
                io->tt_ = 3 | (0 << 4);
              }
              ;
              LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_OBJECT_Addnum2buff(&buff, &num);
              if (LUA_Status52 != 0)
              {
                return LUA_Status52;
              }
              break;
            }

            case 'f':
              ;
            {
              LUA_TValueTypeDef num;
              {
                LUA_TValueTypeDef *io = &num;
                io->value_.n = (LUA_NumberTypeDef) LUA_VA_l_uacNumber(argp);
                io->tt_ = 3 | (1 << 4);
              }
              ;
              LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_OBJECT_Addnum2buff(&buff, &num);
              if (LUA_Status53 != 0)
              {
                return LUA_Status53;
              }
              break;
            }

            case 'p':
              ;
            {
              char bf[64];
              void *p = LUA_VA_void(argp);
              int len = snprintf(bf, 64, "%p", p);
              LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, bf, (unsigned int) len);
              if (LUA_Status54 != 0)
              {
                return LUA_Status54;
              }
              break;
            }

            case 'U':
              ;
            {
              char bf[8];
              unsigned long arg = LUA_VA_unsigned_long(argp);
              int len = LUA_OBJECT_Utf8esc(bf, (LUA_UInt32TypeDef) arg);
              LUA_StatusTypeDef LUA_Status55 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, (bf + 8) - len, (unsigned int) len);
              if (LUA_Status55 != 0)
              {
                return LUA_Status55;
              }
              break;
            }

            case '%':
              ;
            {
              LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, "%", 1);
              if (LUA_Status56 != 0)
              {
                return LUA_Status56;
              }
              break;
            }

            default:
              ;
            {
              LUA_StatusTypeDef LUA_Status57 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, e, 2);
              if (LUA_Status57 != 0)
              {
                return LUA_Status57;
              }
              break;
            }

          }
        }

        fmt = e + 2;
      }
      LUA_Continue47:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status58 = LUA_PRIVATE_OBJECT_Addstr2buff(&buff, fmt, strlen(fmt));
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  const char *LUA_Value59;
  LUA_StatusTypeDef LUA_Status60 = LUA_PRIVATE_OBJECT_Clearbuff(&LUA_Value59, &buff);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  *pResult = LUA_Value59;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_OBJECT_PushFstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, ...)
{
  int LUA_VaActive = 0;
  const char *msg;
  va_list argp;
  LUA_VaStart(argp, fmt);
  LUA_VaActive = 1;
  const char *LUA_Value61;
  LUA_StatusTypeDef LUA_Status62 = LUA_OBJECT_PushVfstring(&LUA_Value61, L, fmt, argp);
  if (LUA_Status62 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status62;
  }
  msg = LUA_Value61;
  LUA_VaEnd(argp);
  LUA_VaActive = 0;
  if (msg == 0)
  {
    LUA_StatusTypeDef LUA_Status63 = LUA_DO_RaiseStatus(L, 4);
    if (LUA_Status63 != 0)
    {
      if (LUA_VaActive)
        va_end(argp);
      return LUA_Status63;
    }
  }
  *pResult = msg;
  return 0;
  return 0;
}


void LUA_OBJECT_ChunkId(char *out, const char *source, size_t srclen)
{
  size_t bufflen = 60;
  if ((*source) == '=')
  {
    {
      if (srclen <= bufflen)
      {
        memcpy(out, source + 1, srclen * (sizeof(char)));
      }
      else
      {
        {
          memcpy(out, source + 1, (bufflen - 1) * (sizeof(char)));
          out += bufflen - 1;
          *out = '\0';
        }
      }
    }
  }
  else
  {
    if ((*source) == '@')
    {
      {
        if (srclen <= bufflen)
        {
          memcpy(out, source + 1, srclen * (sizeof(char)));
        }
        else
        {
          {
            memcpy(out, "...", (((sizeof("...")) / (sizeof(char))) - 1) * (sizeof(char)));
            out += ((sizeof("...")) / (sizeof(char))) - 1;
            bufflen -= ((sizeof("...")) / (sizeof(char))) - 1;
            memcpy(out, ((source + 1) + srclen) - bufflen, bufflen * (sizeof(char)));
          }
        }
      }
    }
    else
    {
      {
        const char *nl = strchr(source, '\n');
        memcpy(out, "[string \"", (((sizeof("[string \"")) / (sizeof(char))) - 1) * (sizeof(char)));
        out += ((sizeof("[string \"")) / (sizeof(char))) - 1;
        bufflen -= (((sizeof("[string \"...\"]")) / (sizeof(char))) - 1) + 1;
        if ((srclen < bufflen) && (nl == 0))
        {
          {
            memcpy(out, source, srclen * (sizeof(char)));
            out += srclen;
          }
        }
        else
        {
          {
            if (nl != 0)
            {
              srclen = (size_t) (nl - source);
            }
            if (srclen > bufflen)
            {
              srclen = bufflen;
            }
            memcpy(out, source, srclen * (sizeof(char)));
            out += srclen;
            memcpy(out, "...", (((sizeof("...")) / (sizeof(char))) - 1) * (sizeof(char)));
            out += ((sizeof("...")) / (sizeof(char))) - 1;
          }
        }
        memcpy(out, "\"]", ((((sizeof("\"]")) / (sizeof(char))) - 1) + 1) * (sizeof(char)));
      }
    }
  }
}

