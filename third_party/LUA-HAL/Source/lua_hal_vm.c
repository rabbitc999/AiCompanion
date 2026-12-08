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
static int LUA_PRIVATE_VM_L_strton(const LUA_TValueTypeDef *obj, LUA_TValueTypeDef *result)
{
  (void) 0;
  if (!((obj->tt_ & 0x0F) == 4))
  {
    return 0;
  }
  else
  {
    {
      (void) 0;
      (void) 0;
      LUA_TStringTypeDef *st = (LUA_TStringTypeDef *) obj->value_.gc;
      size_t stlen;
      char *LUA_Value1;
      if (st->shrlen >= 0)
      {
        (void) (stlen = (size_t) st->shrlen);
        LUA_Value1 = (char *) (&st->contents);
      }
      else
      {
        (void) (stlen = st->u.lnglen);
        LUA_Value1 = st->contents;
      }
      const char *s = LUA_Value1;
      return LUA_OBJECT_Str2Num(s, result) == (stlen + 1);
    }
  }
}


int LUA_VM_ToNumber(const LUA_TValueTypeDef *obj, LUA_NumberTypeDef *n)
{
  LUA_TValueTypeDef v;
  if (obj->tt_ == (3 | (0 << 4)))
  {
    {
      (void) 0;
      *n = (LUA_NumberTypeDef) obj->value_.i;
      return 1;
    }
  }
  else
  {
    if (LUA_PRIVATE_VM_L_strton(obj, &v))
    {
      {
        (void) 0;
        LUA_NumberTypeDef LUA_Value2;
        if ((&v)->tt_ == (3 | (0 << 4)))
        {
          (void) 0;
          LUA_Value2 = (LUA_NumberTypeDef) (&v)->value_.i;
        }
        else
        {
          (void) 0;
          LUA_Value2 = (&v)->value_.n;
        }
        *n = LUA_Value2;
        return 1;
      }
    }
    else
    {
      return 0;
    }
  }
}


int LUA_VM_FltToInteger(LUA_NumberTypeDef n, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode)
{
  LUA_NumberTypeDef f = floor(n);
  if (n != f)
  {
    {
      if (mode == F2Ieq)
      {
        return 0;
      }
      else
      {
        if (mode == F2Iceil)
        {
          f += 1;
        }
      }
    }
  }
  int LUA_Value3 = !(!((f >= ((double) LLONG_MIN)) && (f < (-((double) LLONG_MIN)))));
  if (LUA_Value3)
  {
    *p = (long long) f;
    LUA_Value3 = !(!1);
  }
  return LUA_Value3;
}


int LUA_VM_ToIntegerNs(const LUA_TValueTypeDef *obj, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode)
{
  if (obj->tt_ == (3 | (1 << 4)))
  {
    (void) 0;
    return LUA_VM_FltToInteger(obj->value_.n, p, mode);
  }
  else
  {
    if (obj->tt_ == (3 | (0 << 4)))
    {
      {
        (void) 0;
        *p = obj->value_.i;
        return 1;
      }
    }
    else
    {
      return 0;
    }
  }
}


int LUA_VM_ToInteger(const LUA_TValueTypeDef *obj, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode)
{
  LUA_TValueTypeDef v;
  if (LUA_PRIVATE_VM_L_strton(obj, &v))
  {
    obj = &v;
  }
  return LUA_VM_ToIntegerNs(obj, p, mode);
}


static LUA_StatusTypeDef LUA_PRIVATE_VM_Forlimit(int *pResult, LUA_StateTypeDef *L, LUA_IntegerTypeDef init, const LUA_TValueTypeDef *lim, LUA_IntegerTypeDef *p, LUA_IntegerTypeDef step)
{
  if (!LUA_VM_ToInteger(lim, p, (step < 0) ? (F2Iceil) : (F2Ifloor)))
  {
    {
      LUA_NumberTypeDef flim;
      int LUA_Value4;
      if (lim->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        *(&flim) = lim->value_.n;
        LUA_Value4 = 1;
      }
      else
      {
        LUA_Value4 = LUA_VM_ToNumber(lim, &flim);
      }
      if (!LUA_Value4)
      {
        LUA_StatusTypeDef LUA_Status5 = LUA_DEBUG_ForError(L, lim, "limit");
        if (LUA_Status5 != 0)
        {
          return LUA_Status5;
        }
      }
      if (0 < flim)
      {
        {
          if (step < 0)
          {
            *pResult = 1;
            return 0;
          }
          *p = 9223372036854775807LL;
        }
      }
      else
      {
        {
          if (step > 0)
          {
            *pResult = 1;
            return 0;
          }
          *p = LLONG_MIN;
        }
      }
    }
  }
  *pResult = (step > 0) ? (init > (*p)) : (init < (*p));
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_VM_Forprep(int *pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef ra)
{
  LUA_TValueTypeDef *pinit = &ra->val;
  LUA_TValueTypeDef *plimit = &(ra + 1)->val;
  LUA_TValueTypeDef *pstep = &(ra + 2)->val;
  if ((pinit->tt_ == (3 | (0 << 4))) && (pstep->tt_ == (3 | (0 << 4))))
  {
    {
      (void) 0;
      LUA_IntegerTypeDef init = pinit->value_.i;
      (void) 0;
      LUA_IntegerTypeDef step = pstep->value_.i;
      LUA_IntegerTypeDef limit;
      if (step == 0)
      {
        LUA_StatusTypeDef LUA_Status6 = LUA_DEBUG_RunError(L, "'for' step is zero");
        if (LUA_Status6 != 0)
        {
          return LUA_Status6;
        }
      }
      int LUA_Value7;
      LUA_StatusTypeDef LUA_Status8 = LUA_PRIVATE_VM_Forlimit(&LUA_Value7, L, init, plimit, &limit, step);
      if (LUA_Status8 != 0)
      {
        return LUA_Status8;
      }
      if (LUA_Value7)
      {
        *pResult = 1;
        return 0;
      }
      else
      {
        {
          LUA_UnsignedTypeDef count;
          if (step > 0)
          {
            {
              count = ((LUA_UnsignedTypeDef) limit) - ((LUA_UnsignedTypeDef) init);
              if (step != 1)
              {
                count /= (LUA_UnsignedTypeDef) step;
              }
            }
          }
          else
          {
            {
              count = ((LUA_UnsignedTypeDef) init) - ((LUA_UnsignedTypeDef) limit);
              count /= ((LUA_UnsignedTypeDef) (-(step + 1))) + 1u;
            }
          }
          {
            LUA_TValueTypeDef *io = &ra->val;
            (void) 0;
            io->value_.i = (LUA_IntegerTypeDef) count;
          }
          ;
          {
            LUA_TValueTypeDef *io = &(ra + 1)->val;
            io->value_.i = step;
            io->tt_ = 3 | (0 << 4);
          }
          ;
          {
            LUA_TValueTypeDef *io = &(ra + 2)->val;
            (void) 0;
            io->value_.i = init;
          }
          ;
        }
      }
    }
  }
  else
  {
    {
      LUA_NumberTypeDef init;
      LUA_NumberTypeDef limit;
      LUA_NumberTypeDef step;
      int LUA_Value9;
      if (plimit->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        *(&limit) = plimit->value_.n;
        LUA_Value9 = 1;
      }
      else
      {
        LUA_Value9 = LUA_VM_ToNumber(plimit, &limit);
      }
      if (__builtin_expect((!LUA_Value9) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status10 = LUA_DEBUG_ForError(L, plimit, "limit");
        if (LUA_Status10 != 0)
        {
          return LUA_Status10;
        }
      }
      int LUA_Value11;
      if (pstep->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        *(&step) = pstep->value_.n;
        LUA_Value11 = 1;
      }
      else
      {
        LUA_Value11 = LUA_VM_ToNumber(pstep, &step);
      }
      if (__builtin_expect((!LUA_Value11) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status12 = LUA_DEBUG_ForError(L, pstep, "step");
        if (LUA_Status12 != 0)
        {
          return LUA_Status12;
        }
      }
      int LUA_Value13;
      if (pinit->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        *(&init) = pinit->value_.n;
        LUA_Value13 = 1;
      }
      else
      {
        LUA_Value13 = LUA_VM_ToNumber(pinit, &init);
      }
      if (__builtin_expect((!LUA_Value13) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status14 = LUA_DEBUG_ForError(L, pinit, "initial value");
        if (LUA_Status14 != 0)
        {
          return LUA_Status14;
        }
      }
      if (step == 0)
      {
        LUA_StatusTypeDef LUA_Status15 = LUA_DEBUG_RunError(L, "'for' step is zero");
        if (LUA_Status15 != 0)
        {
          return LUA_Status15;
        }
      }
      if ((0 < step) ? (limit < init) : (init < limit))
      {
        *pResult = 1;
        return 0;
      }
      else
      {
        {
          {
            LUA_TValueTypeDef *io = &ra->val;
            io->value_.n = limit;
            io->tt_ = 3 | (1 << 4);
          }
          ;
          {
            LUA_TValueTypeDef *io = &(ra + 1)->val;
            io->value_.n = step;
            io->tt_ = 3 | (1 << 4);
          }
          ;
          {
            LUA_TValueTypeDef *io = &(ra + 2)->val;
            io->value_.n = init;
            io->tt_ = 3 | (1 << 4);
          }
          ;
        }
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static int LUA_PRIVATE_VM_Floatforloop(LUA_StateTypeDef *L, LUA_StkIdTypeDef ra)
{
  (void) 0;
  LUA_NumberTypeDef step = (&(ra + 1)->val)->value_.n;
  (void) 0;
  LUA_NumberTypeDef limit = (&ra->val)->value_.n;
  (void) 0;
  LUA_NumberTypeDef idx = (&(ra + 2)->val)->value_.n;
  (void) L;
  idx = idx + step;
  if ((0 < step) ? (idx <= limit) : (limit <= idx))
  {
    {
      {
        LUA_TValueTypeDef *io = &(ra + 2)->val;
        (void) 0;
        io->value_.n = idx;
      }
      ;
      return 1;
    }
  }
  else
  {
    return 0;
  }
}


LUA_StatusTypeDef LUA_VM_FinIsHGet(LUA_ByteTypeDef *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, LUA_TValueTypeDef *key, LUA_StkIdTypeDef val, LUA_ByteTypeDef tag)
{
  int loop;
  const LUA_TValueTypeDef *tm;
  {
    loop = 0;
    while (1)
    {
      if (!(loop < 2000))
        break;
      {
        if (tag == (0 | (3 << 4)))
        {
          {
            (void) 0;
            tm = LUA_TM_GetTmbyobj(L, t, TM_INDEX);
            if (__builtin_expect(((tm->tt_ & 0x0F) == 0) != 0, 0))
            {
              LUA_StatusTypeDef LUA_Status17 = LUA_DEBUG_TypeError(L, t, "index");
              if (LUA_Status17 != 0)
              {
                return LUA_Status17;
              }
            }
          }
        }
        else
        {
          {
            (void) 0;
            (void) 0;
            int LUA_Value18 = !(!(((LUA_TableTypeDef *) t->value_.gc)->metatable == 0));
            if (!LUA_Value18)
            {
              (void) 0;
              (void) 0;
              LUA_Value18 = !(!(((LUA_TableTypeDef *) t->value_.gc)->metatable->flags & (1u << TM_INDEX)));
            }
            const LUA_TValueTypeDef *LUA_Value19;
            if (LUA_Value18)
            {
              LUA_Value19 = 0;
            }
            else
            {
              (void) 0;
              (void) 0;
              LUA_Value19 = LUA_TM_GetTm(((LUA_TableTypeDef *) t->value_.gc)->metatable, TM_INDEX, L->l_G->tmname[TM_INDEX]);
            }
            tm = LUA_Value19;
            if (tm == 0)
            {
              {
                (&val->val)->tt_ = 0 | (0 << 4);
                *pResult = 0 | (0 << 4);
                return 0;
              }
            }
          }
        }
        if ((tm->tt_ & 0x0F) == 6)
        {
          {
            LUA_ByteTypeDef LUA_Value20;
            LUA_StatusTypeDef LUA_Status21 = LUA_TM_CallTMres(&LUA_Value20, L, tm, t, key, val);
            if (LUA_Status21 != 0)
            {
              return LUA_Status21;
            }
            tag = LUA_Value20;
            *pResult = tag;
            return 0;
          }
        }
        t = tm;
        int LUA_Value22;
        if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
        {
          LUA_Value22 = 0 | (3 << 4);
        }
        else
        {
          (void) 0;
          (void) 0;
          LUA_Value22 = LUA_TABLE_Get((LUA_TableTypeDef *) t->value_.gc, key, &val->val);
        }
        tag = LUA_Value22;
        if (!((tag & 0x0F) == 0))
        {
          *pResult = tag;
          return 0;
        }
      }
      LUA_Continue16:
      {
        loop++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status23 = LUA_DEBUG_RunError(L, "'__index' chain too long; possible loop");
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  *pResult = 0;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_VM_FinIsHSet(LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, LUA_TValueTypeDef *key, LUA_TValueTypeDef *val, int hres)
{
  int loop;
  {
    loop = 0;
    while (1)
    {
      if (!(loop < 2000))
        break;
      {
        const LUA_TValueTypeDef *tm;
        if (hres != 2)
        {
          {
            (void) 0;
            (void) 0;
            LUA_TableTypeDef *h = (LUA_TableTypeDef *) t->value_.gc;
            tm = ((h->metatable == 0) || (h->metatable->flags & (1u << TM_NEWINDEX))) ? (0) : (LUA_TM_GetTm(h->metatable, TM_NEWINDEX, L->l_G->tmname[TM_NEWINDEX]));
            if (tm == 0)
            {
              {
                {
                  LUA_TValueTypeDef *io = &L->top.p->val;
                  LUA_TableTypeDef *x_ = h;
                  (void) 0;
                  io->value_.gc = (LUA_GCObjectTypeDef *) x_;
                  io->tt_ = (5 | (0 << 4)) | (1 << 6);
                  (void) L;
                  (void) 0;
                }
                ;
                L->top.p++;
                LUA_StatusTypeDef LUA_Status25 = LUA_TABLE_FinIsHSet(L, h, key, val, hres);
                if (LUA_Status25 != 0)
                {
                  return LUA_Status25;
                }
                L->top.p--;
                h->flags &= (LUA_ByteTypeDef) (~((LUA_ByteTypeDef) (~((~0u) << (TM_EQ + 1)))));
                if (val->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value26 = !(!(((LUA_GCObjectTypeDef *) h)->marked & (1 << 5)));
                  if (LUA_Value26)
                  {
                    (void) 0;
                    LUA_Value26 = !(!(val->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value26)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) h);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
                return 0;
              }
            }
          }
        }
        else
        {
          {
            tm = LUA_TM_GetTmbyobj(L, t, TM_NEWINDEX);
            if (__builtin_expect(((tm->tt_ & 0x0F) == 0) != 0, 0))
            {
              LUA_StatusTypeDef LUA_Status27 = LUA_DEBUG_TypeError(L, t, "index");
              if (LUA_Status27 != 0)
              {
                return LUA_Status27;
              }
            }
          }
        }
        if ((tm->tt_ & 0x0F) == 6)
        {
          {
            LUA_StatusTypeDef LUA_Status28 = LUA_TM_CallTM(L, tm, t, key, val);
            if (LUA_Status28 != 0)
            {
              return LUA_Status28;
            }
            return 0;
          }
        }
        t = tm;
        if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
        {
          hres = 2;
        }
        else
        {
          {
            (void) 0;
            (void) 0;
            LUA_TableTypeDef *h = (LUA_TableTypeDef *) t->value_.gc;
            hres = LUA_TABLE_PSet(h, key, val);
            if (hres == 0)
            {
              {
                if (val->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value29 = !(!(((LUA_GCObjectTypeDef *) h)->marked & (1 << 5)));
                  if (LUA_Value29)
                  {
                    (void) 0;
                    LUA_Value29 = !(!(val->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value29)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) h);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
                return 0;
              }
            }
          }
        }
      }
      LUA_Continue24:
      {
        loop++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status30 = LUA_DEBUG_RunError(L, "'__newindex' chain too long; possible loop");
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  return 0;
}


static int LUA_PRIVATE_VM_L_strcmp(const LUA_TStringTypeDef *ts1, const LUA_TStringTypeDef *ts2)
{
  size_t rl1;
  char *LUA_Value31;
  if (ts1->shrlen >= 0)
  {
    (void) (rl1 = (size_t) ts1->shrlen);
    LUA_Value31 = (char *) (&ts1->contents);
  }
  else
  {
    (void) (rl1 = ts1->u.lnglen);
    LUA_Value31 = ts1->contents;
  }
  const char *s1 = LUA_Value31;
  size_t rl2;
  char *LUA_Value32;
  if (ts2->shrlen >= 0)
  {
    (void) (rl2 = (size_t) ts2->shrlen);
    LUA_Value32 = (char *) (&ts2->contents);
  }
  else
  {
    (void) (rl2 = ts2->u.lnglen);
    LUA_Value32 = ts2->contents;
  }
  const char *s2 = LUA_Value32;
  {
    while (1)
    {
      if (!1)
        break;
      {
        int temp = strcoll(s1, s2);
        if (temp != 0)
        {
          return temp;
        }
        else
        {
          {
            size_t zl1 = strlen(s1);
            size_t zl2 = strlen(s2);
            if (zl2 == rl2)
            {
              return (zl1 == rl1) ? (0) : (1);
            }
            else
            {
              if (zl1 == rl1)
              {
                return -1;
              }
            }
            zl1++;
            zl2++;
            s1 += zl1;
            rl1 -= zl1;
            s2 += zl2;
            rl2 -= zl2;
          }
        }
      }
      LUA_Continue33:
      {
        ;
      }

    }

  }
}


inline static int LUA_PRIVATE_VM_LTintfloat(LUA_IntegerTypeDef i, LUA_NumberTypeDef f)
{
  if (((((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG) + ((LUA_UnsignedTypeDef) i)) <= (2 * (((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG)))
  {
    return ((LUA_NumberTypeDef) i) < f;
  }
  else
  {
    {
      LUA_IntegerTypeDef fi;
      if (LUA_VM_FltToInteger(f, &fi, F2Iceil))
      {
        return i < fi;
      }
      else
      {
        return f > 0;
      }
    }
  }
}


inline static int LUA_PRIVATE_VM_LEintfloat(LUA_IntegerTypeDef i, LUA_NumberTypeDef f)
{
  if (((((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG) + ((LUA_UnsignedTypeDef) i)) <= (2 * (((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG)))
  {
    return ((LUA_NumberTypeDef) i) <= f;
  }
  else
  {
    {
      LUA_IntegerTypeDef fi;
      if (LUA_VM_FltToInteger(f, &fi, F2Ifloor))
      {
        return i <= fi;
      }
      else
      {
        return f > 0;
      }
    }
  }
}


inline static int LUA_PRIVATE_VM_LTfloatint(LUA_NumberTypeDef f, LUA_IntegerTypeDef i)
{
  if (((((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG) + ((LUA_UnsignedTypeDef) i)) <= (2 * (((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG)))
  {
    return f < ((LUA_NumberTypeDef) i);
  }
  else
  {
    {
      LUA_IntegerTypeDef fi;
      if (LUA_VM_FltToInteger(f, &fi, F2Ifloor))
      {
        return fi < i;
      }
      else
      {
        return f < 0;
      }
    }
  }
}


inline static int LUA_PRIVATE_VM_LEfloatint(LUA_NumberTypeDef f, LUA_IntegerTypeDef i)
{
  if (((((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG) + ((LUA_UnsignedTypeDef) i)) <= (2 * (((LUA_UnsignedTypeDef) 1) << DBL_MANT_DIG)))
  {
    return f <= ((LUA_NumberTypeDef) i);
  }
  else
  {
    {
      LUA_IntegerTypeDef fi;
      if (LUA_VM_FltToInteger(f, &fi, F2Iceil))
      {
        return fi <= i;
      }
      else
      {
        return f < 0;
      }
    }
  }
}


inline static int LUA_PRIVATE_VM_LTnum(const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  (void) 0;
  if (l->tt_ == (3 | (0 << 4)))
  {
    {
      (void) 0;
      LUA_IntegerTypeDef li = l->value_.i;
      if (r->tt_ == (3 | (0 << 4)))
      {
        (void) 0;
        return li < r->value_.i;
      }
      else
      {
        (void) 0;
        return LUA_PRIVATE_VM_LTintfloat(li, r->value_.n);
      }
    }
  }
  else
  {
    {
      (void) 0;
      LUA_NumberTypeDef lf = l->value_.n;
      if (r->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        return lf < r->value_.n;
      }
      else
      {
        (void) 0;
        return LUA_PRIVATE_VM_LTfloatint(lf, r->value_.i);
      }
    }
  }
}


inline static int LUA_PRIVATE_VM_LEnum(const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  (void) 0;
  if (l->tt_ == (3 | (0 << 4)))
  {
    {
      (void) 0;
      LUA_IntegerTypeDef li = l->value_.i;
      if (r->tt_ == (3 | (0 << 4)))
      {
        (void) 0;
        return li <= r->value_.i;
      }
      else
      {
        (void) 0;
        return LUA_PRIVATE_VM_LEintfloat(li, r->value_.n);
      }
    }
  }
  else
  {
    {
      (void) 0;
      LUA_NumberTypeDef lf = l->value_.n;
      if (r->tt_ == (3 | (1 << 4)))
      {
        (void) 0;
        return lf <= r->value_.n;
      }
      else
      {
        (void) 0;
        return LUA_PRIVATE_VM_LEfloatint(lf, r->value_.i);
      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_VM_Lessthanothers(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  (void) 0;
  if (((l->tt_ & 0x0F) == 4) && ((r->tt_ & 0x0F) == 4))
  {
    (void) 0;
    (void) 0;
    (void) 0;
    (void) 0;
    *pResult = LUA_PRIVATE_VM_L_strcmp((LUA_TStringTypeDef *) l->value_.gc, (LUA_TStringTypeDef *) r->value_.gc) < 0;
    return 0;
  }
  else
  {
    int LUA_Value34;
    LUA_StatusTypeDef LUA_Status35 = LUA_TM_CallOrderTM(&LUA_Value34, L, l, r, TM_LT);
    if (LUA_Status35 != 0)
    {
      return LUA_Status35;
    }
    *pResult = LUA_Value34;
    return 0;
  }
  return 0;
}


LUA_StatusTypeDef LUA_VM_Lessthan(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  if (((l->tt_ & 0x0F) == 3) && ((r->tt_ & 0x0F) == 3))
  {
    *pResult = LUA_PRIVATE_VM_LTnum(l, r);
    return 0;
  }
  else
  {
    int LUA_Value36;
    LUA_StatusTypeDef LUA_Status37 = LUA_PRIVATE_VM_Lessthanothers(&LUA_Value36, L, l, r);
    if (LUA_Status37 != 0)
    {
      return LUA_Status37;
    }
    *pResult = LUA_Value36;
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_VM_Lessequalothers(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  (void) 0;
  if (((l->tt_ & 0x0F) == 4) && ((r->tt_ & 0x0F) == 4))
  {
    (void) 0;
    (void) 0;
    (void) 0;
    (void) 0;
    *pResult = LUA_PRIVATE_VM_L_strcmp((LUA_TStringTypeDef *) l->value_.gc, (LUA_TStringTypeDef *) r->value_.gc) <= 0;
    return 0;
  }
  else
  {
    int LUA_Value38;
    LUA_StatusTypeDef LUA_Status39 = LUA_TM_CallOrderTM(&LUA_Value38, L, l, r, TM_LE);
    if (LUA_Status39 != 0)
    {
      return LUA_Status39;
    }
    *pResult = LUA_Value38;
    return 0;
  }
  return 0;
}


LUA_StatusTypeDef LUA_VM_LessEqual(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r)
{
  if (((l->tt_ & 0x0F) == 3) && ((r->tt_ & 0x0F) == 3))
  {
    *pResult = LUA_PRIVATE_VM_LEnum(l, r);
    return 0;
  }
  else
  {
    int LUA_Value40;
    LUA_StatusTypeDef LUA_Status41 = LUA_PRIVATE_VM_Lessequalothers(&LUA_Value40, L, l, r);
    if (LUA_Status41 != 0)
    {
      return LUA_Status41;
    }
    *pResult = LUA_Value40;
    return 0;
  }
  return 0;
}


LUA_StatusTypeDef LUA_VM_EqualObj(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *t1, const LUA_TValueTypeDef *t2)
{
  const LUA_TValueTypeDef *tm;
  if ((t1->tt_ & 0x0F) != (t2->tt_ & 0x0F))
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    if ((t1->tt_ & 0x3F) != (t2->tt_ & 0x3F))
    {
      {
        switch (t1->tt_ & 0x3F)
        {
          {
            case 3 | (0 << 4):
              ;
            {
              LUA_IntegerTypeDef i2;
              (void) 0;
              int LUA_Value42 = !(!LUA_VM_FltToInteger(t2->value_.n, &i2, F2Ieq));
              if (LUA_Value42)
              {
                (void) 0;
                LUA_Value42 = !(!(t1->value_.i == i2));
              }
              *pResult = LUA_Value42;
              return 0;
            }

            case 3 | (1 << 4):
              ;
            {
              LUA_IntegerTypeDef i1;
              (void) 0;
              int LUA_Value43 = !(!LUA_VM_FltToInteger(t1->value_.n, &i1, F2Ieq));
              if (LUA_Value43)
              {
                (void) 0;
                LUA_Value43 = !(!(i1 == t2->value_.i));
              }
              *pResult = LUA_Value43;
              return 0;
            }

            case 4 | (0 << 4):
              ;

            case 4 | (1 << 4):
              ;
            {
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              *pResult = LUA_STRING_Eqstr((LUA_TStringTypeDef *) t1->value_.gc, (LUA_TStringTypeDef *) t2->value_.gc);
              return 0;
            }

            default:
              ;
              *pResult = 0;
              return 0;

          }
        }

      }
    }
    else
    {
      {
        switch (t1->tt_ & 0x3F)
        {
          {
            case 0 | (0 << 4):
              ;

            case 1 | (0 << 4):
              ;

            case 1 | (1 << 4):
              ;
              *pResult = 1;
              return 0;

            case 3 | (0 << 4):
              ;
              (void) 0;
              (void) 0;
              *pResult = t1->value_.i == t2->value_.i;
              return 0;

            case 3 | (1 << 4):
              ;
              (void) 0;
              (void) 0;
              *pResult = t1->value_.n == t2->value_.n;
              return 0;

            case 2 | (0 << 4):
              ;
              (void) 0;
              (void) 0;
              *pResult = t1->value_.p == t2->value_.p;
              return 0;

            case 4 | (0 << 4):
              ;
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              *pResult = ((LUA_TStringTypeDef *) t1->value_.gc) == ((LUA_TStringTypeDef *) t2->value_.gc);
              return 0;

            case 4 | (1 << 4):
              ;
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              *pResult = LUA_STRING_Eqstr((LUA_TStringTypeDef *) t1->value_.gc, (LUA_TStringTypeDef *) t2->value_.gc);
              return 0;

            case 7 | (0 << 4):
              ;
            {
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              if (((LUA_UdataTypeDef *) t1->value_.gc) == ((LUA_UdataTypeDef *) t2->value_.gc))
              {
                *pResult = 1;
                return 0;
              }
              else
              {
                if (L == 0)
                {
                  *pResult = 0;
                  return 0;
                }
              }
              (void) 0;
              (void) 0;
              int LUA_Value44 = !(!(((LUA_UdataTypeDef *) t1->value_.gc)->metatable == 0));
              if (!LUA_Value44)
              {
                (void) 0;
                (void) 0;
                LUA_Value44 = !(!(((LUA_UdataTypeDef *) t1->value_.gc)->metatable->flags & (1u << TM_EQ)));
              }
              const LUA_TValueTypeDef *LUA_Value45;
              if (LUA_Value44)
              {
                LUA_Value45 = 0;
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value45 = LUA_TM_GetTm(((LUA_UdataTypeDef *) t1->value_.gc)->metatable, TM_EQ, L->l_G->tmname[TM_EQ]);
              }
              tm = LUA_Value45;
              if (tm == 0)
              {
                (void) 0;
                (void) 0;
                int LUA_Value46 = !(!(((LUA_UdataTypeDef *) t2->value_.gc)->metatable == 0));
                if (!LUA_Value46)
                {
                  (void) 0;
                  (void) 0;
                  LUA_Value46 = !(!(((LUA_UdataTypeDef *) t2->value_.gc)->metatable->flags & (1u << TM_EQ)));
                }
                const LUA_TValueTypeDef *LUA_Value47;
                if (LUA_Value46)
                {
                  LUA_Value47 = 0;
                }
                else
                {
                  (void) 0;
                  (void) 0;
                  LUA_Value47 = LUA_TM_GetTm(((LUA_UdataTypeDef *) t2->value_.gc)->metatable, TM_EQ, L->l_G->tmname[TM_EQ]);
                }
                tm = LUA_Value47;
              }
              break;
            }

            case 5 | (0 << 4):
              ;
            {
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              if (((LUA_TableTypeDef *) t1->value_.gc) == ((LUA_TableTypeDef *) t2->value_.gc))
              {
                *pResult = 1;
                return 0;
              }
              else
              {
                if (L == 0)
                {
                  *pResult = 0;
                  return 0;
                }
              }
              (void) 0;
              (void) 0;
              int LUA_Value48 = !(!(((LUA_TableTypeDef *) t1->value_.gc)->metatable == 0));
              if (!LUA_Value48)
              {
                (void) 0;
                (void) 0;
                LUA_Value48 = !(!(((LUA_TableTypeDef *) t1->value_.gc)->metatable->flags & (1u << TM_EQ)));
              }
              const LUA_TValueTypeDef *LUA_Value49;
              if (LUA_Value48)
              {
                LUA_Value49 = 0;
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value49 = LUA_TM_GetTm(((LUA_TableTypeDef *) t1->value_.gc)->metatable, TM_EQ, L->l_G->tmname[TM_EQ]);
              }
              tm = LUA_Value49;
              if (tm == 0)
              {
                (void) 0;
                (void) 0;
                int LUA_Value50 = !(!(((LUA_TableTypeDef *) t2->value_.gc)->metatable == 0));
                if (!LUA_Value50)
                {
                  (void) 0;
                  (void) 0;
                  LUA_Value50 = !(!(((LUA_TableTypeDef *) t2->value_.gc)->metatable->flags & (1u << TM_EQ)));
                }
                const LUA_TValueTypeDef *LUA_Value51;
                if (LUA_Value50)
                {
                  LUA_Value51 = 0;
                }
                else
                {
                  (void) 0;
                  (void) 0;
                  LUA_Value51 = LUA_TM_GetTm(((LUA_TableTypeDef *) t2->value_.gc)->metatable, TM_EQ, L->l_G->tmname[TM_EQ]);
                }
                tm = LUA_Value51;
              }
              break;
            }

            case 6 | (1 << 4):
              ;
              (void) 0;
              (void) 0;
              *pResult = t1->value_.f == t2->value_.f;
              return 0;

            default:
              ;
              (void) 0;
              (void) 0;
              *pResult = t1->value_.gc == t2->value_.gc;
              return 0;

          }
        }

        if (tm == 0)
        {
          *pResult = 0;
          return 0;
        }
        else
        {
          {
            LUA_ByteTypeDef LUA_Value52;
            LUA_StatusTypeDef LUA_Status53 = LUA_TM_CallTMres(&LUA_Value52, L, tm, t1, t2, L->top.p);
            if (LUA_Status53 != 0)
            {
              return LUA_Status53;
            }
            int tag = LUA_Value52;
            *pResult = !((tag == (1 | (0 << 4))) || ((tag & 0x0F) == 0));
            return 0;
          }
        }
      }
    }
  }
  return 0;
}


static void LUA_PRIVATE_VM_Copy2buff(LUA_StkIdTypeDef top, int n, char *buff)
{
  size_t tl = 0;
  while (1)
  {
    {
      (void) 0;
      (void) 0;
      LUA_TStringTypeDef *st = (LUA_TStringTypeDef *) (&(top - n)->val)->value_.gc;
      size_t l;
      char *LUA_Value55;
      if (st->shrlen >= 0)
      {
        (void) (l = (size_t) st->shrlen);
        LUA_Value55 = (char *) (&st->contents);
      }
      else
      {
        (void) (l = st->u.lnglen);
        LUA_Value55 = st->contents;
      }
      const char *s = LUA_Value55;
      memcpy(buff + tl, s, l * (sizeof(char)));
      tl += l;
    }
    LUA_Continue54:
    {
      if (!((--n) > 0))
        break;
    }

  }

}


LUA_StatusTypeDef LUA_VM_Concat(LUA_StateTypeDef *L, int total)
{
  if (total == 1)
  {
    return 0;
  }
  while (1)
  {
    {
      LUA_StkIdTypeDef top = L->top.p;
      int n = 2;
      int LUA_Value60 = !(!(!((((&(top - 2)->val)->tt_ & 0x0F) == 4) || (((&(top - 2)->val)->tt_ & 0x0F) == 3))));
      if (!LUA_Value60)
      {
        int LUA_Value59 = !(!(((&(top - 1)->val)->tt_ & 0x0F) == 4));
        if (!LUA_Value59)
        {
          int LUA_Value58 = !(!(((&(top - 1)->val)->tt_ & 0x0F) == 3));
          if (LUA_Value58)
          {
            LUA_StatusTypeDef LUA_Status57 = LUA_OBJECT_ToString(L, &(top - 1)->val);
            if (LUA_Status57 != 0)
            {
              return LUA_Status57;
            }
            0;
            LUA_Value58 = !(!1);
          }
          LUA_Value59 = !(!LUA_Value58);
        }
        LUA_Value60 = !(!(!LUA_Value59));
      }
      if (LUA_Value60)
      {
        LUA_StatusTypeDef LUA_Status61 = LUA_TM_TryConcatTM(L);
        if (LUA_Status61 != 0)
        {
          return LUA_Status61;
        }
      }
      else
      {
        int LUA_Value62 = !(!((&(top - 1)->val)->tt_ == ((4 | (0 << 4)) | (1 << 6))));
        if (LUA_Value62)
        {
          (void) 0;
          (void) 0;
          LUA_Value62 = !(!(((LUA_TStringTypeDef *) (&(top - 1)->val)->value_.gc)->shrlen == 0));
        }
        if (LUA_Value62)
        {
          int LUA_Value65 = !(!(((&(top - 2)->val)->tt_ & 0x0F) == 4));
          if (!LUA_Value65)
          {
            int LUA_Value64 = !(!(((&(top - 2)->val)->tt_ & 0x0F) == 3));
            if (LUA_Value64)
            {
              LUA_StatusTypeDef LUA_Status63 = LUA_OBJECT_ToString(L, &(top - 2)->val);
              if (LUA_Status63 != 0)
              {
                return LUA_Status63;
              }
              0;
              LUA_Value64 = !(!1);
            }
            LUA_Value65 = !(!LUA_Value64);
          }
          (void) LUA_Value65;
        }
        else
        {
          int LUA_Value66 = !(!((&(top - 2)->val)->tt_ == ((4 | (0 << 4)) | (1 << 6))));
          if (LUA_Value66)
          {
            (void) 0;
            (void) 0;
            LUA_Value66 = !(!(((LUA_TStringTypeDef *) (&(top - 2)->val)->value_.gc)->shrlen == 0));
          }
          if (LUA_Value66)
          {
            {
              {
                LUA_TValueTypeDef *io1 = &(top - 2)->val;
                const LUA_TValueTypeDef *io2 = &(top - 1)->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
            }
          }
          else
          {
            {
              (void) 0;
              (void) 0;
              size_t LUA_Value67;
              if (((LUA_TStringTypeDef *) (&(top - 1)->val)->value_.gc)->shrlen >= 0)
              {
                (void) 0;
                (void) 0;
                LUA_Value67 = (size_t) ((LUA_TStringTypeDef *) (&(top - 1)->val)->value_.gc)->shrlen;
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value67 = ((LUA_TStringTypeDef *) (&(top - 1)->val)->value_.gc)->u.lnglen;
              }
              size_t tl = LUA_Value67;
              LUA_TStringTypeDef *ts;
              {
                n = 1;
                while (1)
                {
                  int LUA_Value74 = !(!(n < total));
                  if (LUA_Value74)
                  {
                    int LUA_Value73 = !(!(((&((top - n) - 1)->val)->tt_ & 0x0F) == 4));
                    if (!LUA_Value73)
                    {
                      int LUA_Value72 = !(!(((&((top - n) - 1)->val)->tt_ & 0x0F) == 3));
                      if (LUA_Value72)
                      {
                        LUA_StatusTypeDef LUA_Status71 = LUA_OBJECT_ToString(L, &((top - n) - 1)->val);
                        if (LUA_Status71 != 0)
                        {
                          return LUA_Status71;
                        }
                        0;
                        LUA_Value72 = !(!1);
                      }
                      LUA_Value73 = !(!LUA_Value72);
                    }
                    LUA_Value74 = !(!LUA_Value73);
                  }
                  if (!LUA_Value74)
                    break;
                  {
                    (void) 0;
                    (void) 0;
                    size_t LUA_Value69;
                    if (((LUA_TStringTypeDef *) (&((top - n) - 1)->val)->value_.gc)->shrlen >= 0)
                    {
                      (void) 0;
                      (void) 0;
                      LUA_Value69 = (size_t) ((LUA_TStringTypeDef *) (&((top - n) - 1)->val)->value_.gc)->shrlen;
                    }
                    else
                    {
                      (void) 0;
                      (void) 0;
                      LUA_Value69 = ((LUA_TStringTypeDef *) (&((top - n) - 1)->val)->value_.gc)->u.lnglen;
                    }
                    size_t l = LUA_Value69;
                    if (__builtin_expect((l >= (((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - (sizeof(LUA_TStringTypeDef))) - tl)) != 0, 0))
                    {
                      {
                        L->top.p = top - total;
                        LUA_StatusTypeDef LUA_Status70 = LUA_DEBUG_RunError(L, "string length overflow");
                        if (LUA_Status70 != 0)
                        {
                          return LUA_Status70;
                        }
                      }
                    }
                    tl += l;
                  }
                  LUA_Continue68:
                  {
                    n++;
                  }

                }

              }
              if (tl <= 40)
              {
                {
                  char buff[40];
                  LUA_PRIVATE_VM_Copy2buff(top, n, buff);
                  LUA_TStringTypeDef *LUA_Value75;
                  LUA_StatusTypeDef LUA_Status76 = LUA_STRING_NewLstr(&LUA_Value75, L, buff, tl);
                  if (LUA_Status76 != 0)
                  {
                    return LUA_Status76;
                  }
                  ts = LUA_Value75;
                }
              }
              else
              {
                {
                  LUA_TStringTypeDef *LUA_Value77;
                  LUA_StatusTypeDef LUA_Status78 = LUA_STRING_CreateLngstrobj(&LUA_Value77, L, tl);
                  if (LUA_Status78 != 0)
                  {
                    return LUA_Status78;
                  }
                  ts = LUA_Value77;
                  (void) 0;
                  LUA_PRIVATE_VM_Copy2buff(top, n, ts->contents);
                }
              }
              {
                LUA_TValueTypeDef *io = &(top - n)->val;
                LUA_TStringTypeDef *x_ = ts;
                (void) 0;
                io->value_.gc = (LUA_GCObjectTypeDef *) x_;
                io->tt_ = x_->tt | (1 << 6);
                (void) L;
                (void) 0;
              }
              ;
            }
          }
        }
      }
      total -= n - 1;
      L->top.p -= n - 1;
    }
    LUA_Continue56:
    {
      if (!(total > 1))
        break;
    }

  }

  return 0;
}


LUA_StatusTypeDef LUA_VM_ObjLen(LUA_StateTypeDef *L, LUA_StkIdTypeDef ra, const LUA_TValueTypeDef *rb)
{
  const LUA_TValueTypeDef *tm;
  switch (rb->tt_ & 0x3F)
  {
    {
      case 5 | (0 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_TableTypeDef *h = (LUA_TableTypeDef *) rb->value_.gc;
        tm = ((h->metatable == 0) || (h->metatable->flags & (1u << TM_LEN))) ? (0) : (LUA_TM_GetTm(h->metatable, TM_LEN, L->l_G->tmname[TM_LEN]));
        if (tm)
        {
          break;
        }
        {
          LUA_TValueTypeDef *io = &ra->val;
          io->value_.i = (LUA_IntegerTypeDef) LUA_TABLE_GetN(L, h);
          io->tt_ = 3 | (0 << 4);
        }
        ;
        return 0;
      }

      case 4 | (0 << 4):
        ;
      {
        {
          LUA_TValueTypeDef *io = &ra->val;
          (void) 0;
          (void) 0;
          io->value_.i = ((LUA_TStringTypeDef *) rb->value_.gc)->shrlen;
          io->tt_ = 3 | (0 << 4);
        }
        ;
        return 0;
      }

      case 4 | (1 << 4):
        ;
      {
        {
          LUA_TValueTypeDef *io = &ra->val;
          (void) 0;
          (void) 0;
          io->value_.i = (LUA_IntegerTypeDef) ((LUA_TStringTypeDef *) rb->value_.gc)->u.lnglen;
          io->tt_ = 3 | (0 << 4);
        }
        ;
        return 0;
      }

      default:
        ;
      {
        tm = LUA_TM_GetTmbyobj(L, rb, TM_LEN);
        if (__builtin_expect(((tm->tt_ & 0x0F) == 0) != 0, 0))
        {
          LUA_StatusTypeDef LUA_Status79 = LUA_DEBUG_TypeError(L, rb, "get length of");
          if (LUA_Status79 != 0)
          {
            return LUA_Status79;
          }
        }
        break;
      }

    }
  }

  LUA_ByteTypeDef LUA_Value80;
  LUA_StatusTypeDef LUA_Status81 = LUA_TM_CallTMres(&LUA_Value80, L, tm, rb, rb, ra);
  if (LUA_Status81 != 0)
  {
    return LUA_Status81;
  }
  LUA_Value80;
  return 0;
}


LUA_StatusTypeDef LUA_VM_IdIv(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, LUA_IntegerTypeDef m, LUA_IntegerTypeDef n)
{
  if ((LUA_ENABLE_FAST_PATHS && (n != 0)) && ((((LUA_UnsignedTypeDef) m) | ((LUA_UnsignedTypeDef) n)) <= 4294967295U))
  {
    *pResult = (LUA_IntegerTypeDef) (((unsigned int) m) / ((unsigned int) n));
    return 0;
  }
  if (__builtin_expect(((((LUA_UnsignedTypeDef) n) + 1u) <= 1u) != 0, 0))
  {
    {
      if (n == 0)
      {
        LUA_StatusTypeDef LUA_Status82 = LUA_DEBUG_RunError(L, "attempt to divide by zero");
        if (LUA_Status82 != 0)
        {
          return LUA_Status82;
        }
      }
      *pResult = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) m));
      return 0;
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef q = m / n;
      if (((m ^ n) < 0) && ((m % n) != 0))
      {
        q -= 1;
      }
      *pResult = q;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_VM_Mod(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, LUA_IntegerTypeDef m, LUA_IntegerTypeDef n)
{
  if ((LUA_ENABLE_FAST_PATHS && (n != 0)) && ((((LUA_UnsignedTypeDef) m) | ((LUA_UnsignedTypeDef) n)) <= 4294967295U))
  {
    *pResult = (LUA_IntegerTypeDef) (((unsigned int) m) % ((unsigned int) n));
    return 0;
  }
  if (__builtin_expect(((((LUA_UnsignedTypeDef) n) + 1u) <= 1u) != 0, 0))
  {
    {
      if (n == 0)
      {
        LUA_StatusTypeDef LUA_Status83 = LUA_DEBUG_RunError(L, "attempt to perform 'n%%0'");
        if (LUA_Status83 != 0)
        {
          return LUA_Status83;
        }
      }
      *pResult = 0;
      return 0;
    }
  }
  else
  {
    {
      LUA_IntegerTypeDef r = m % n;
      if ((r != 0) && ((r ^ n) < 0))
      {
        r += n;
      }
      *pResult = r;
      return 0;
    }
  }
  return 0;
}


LUA_NumberTypeDef LUA_VM_Modf(LUA_StateTypeDef *L, LUA_NumberTypeDef m, LUA_NumberTypeDef n)
{
  LUA_NumberTypeDef r;
  {
    (void) L;
    r = fmod(m, n);
    if ((r > 0) ? (n < 0) : ((r < 0) && (n > 0)))
    {
      r += n;
    }
  }
  ;
  return r;
}


LUA_IntegerTypeDef LUA_VM_Shiftl(LUA_IntegerTypeDef x, LUA_IntegerTypeDef y)
{
  if (y < 0)
  {
    {
      if (y <= (-((int) ((sizeof(LUA_IntegerTypeDef)) * CHAR_BIT))))
      {
        return 0;
      }
      else
      {
        return (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) >> ((LUA_UnsignedTypeDef) (-y)));
      }
    }
  }
  else
  {
    {
      if (y >= ((int) ((sizeof(LUA_IntegerTypeDef)) * CHAR_BIT)))
      {
        return 0;
      }
      else
      {
        return (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) << ((LUA_UnsignedTypeDef) y));
      }
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_VM_Pushclosure(LUA_StateTypeDef *L, LUA_ProtoTypeDef *p, LUA_UpValTypeDef **encup, LUA_StkIdTypeDef base, LUA_StkIdTypeDef ra)
{
  int nup = p->sizeupvalues;
  LUA_UpvaldescTypeDef *uv = p->upvalues;
  int i;
  LUA_LClosureTypeDef *LUA_Value84;
  LUA_StatusTypeDef LUA_Status85 = LUA_FUNC_NewLClosure(&LUA_Value84, L, nup);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  LUA_LClosureTypeDef *ncl = LUA_Value84;
  ncl->p = p;
  {
    LUA_TValueTypeDef *io = &ra->val;
    LUA_LClosureTypeDef *x_ = ncl;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (6 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < nup))
        break;
      {
        if (uv[i].instack)
        {
          LUA_UpValTypeDef *LUA_Value87;
          LUA_StatusTypeDef LUA_Status88 = LUA_FUNC_Findupval(&LUA_Value87, L, base + uv[i].idx);
          if (LUA_Status88 != 0)
          {
            return LUA_Status88;
          }
          ncl->upvals[i] = LUA_Value87;
        }
        else
        {
          ncl->upvals[i] = encup[uv[i].idx];
        }
        if ((ncl->marked & (1 << 5)) && (ncl->upvals[i]->marked & ((1 << 3) | (1 << 4))))
        {
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status89 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) ncl, (LUA_GCObjectTypeDef *) ncl->upvals[i]);
          if (LUA_Status89 != 0)
          {
            return LUA_Status89;
          }
          0;
        }
        else
        {
          (void) 0;
        }
        (void) 0;
      }
      LUA_Continue86:
      {
        i++;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_VM_FinIsHOp(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  LUA_StkIdTypeDef base = ci->func.p + 1;
  LUA_InstructionTypeDef inst = *(ci->u.l.savedpc - 1);
  LUA_OpCodeTypeDef op = (LUA_OpCodeTypeDef) ((inst >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
  switch (op)
  {
    {
      case OP_MMBIN:
        ;

      case OP_MMBINI:
        ;

      case OP_MMBINK:
        ;
      {
        {
          LUA_TValueTypeDef *io1 = &(base + ((int) (((*(ci->u.l.savedpc - 2)) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
          const LUA_TValueTypeDef *io2 = &(--L->top.p)->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        break;
      }

      case OP_UNM:
        ;

      case OP_BNOT:
        ;

      case OP_LEN:
        ;

      case OP_GETTABUP:
        ;

      case OP_GETTABLE:
        ;

      case OP_GETI:
        ;

      case OP_GETFIELD:
        ;

      case OP_SELF:
        ;
      {
        {
          LUA_TValueTypeDef *io1 = &(base + ((int) ((inst >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
          const LUA_TValueTypeDef *io2 = &(--L->top.p)->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        break;
      }

      case OP_LT:
        ;

      case OP_LE:
        ;

      case OP_LTI:
        ;

      case OP_LEI:
        ;

      case OP_GTI:
        ;

      case OP_GEI:
        ;

      case OP_EQ:
        ;
      {
        int res = !(((&(L->top.p - 1)->val)->tt_ == (1 | (0 << 4))) || (((&(L->top.p - 1)->val)->tt_ & 0x0F) == 0));
        L->top.p--;
        (void) 0;
        if (res != ((int) ((inst >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
        {
          ci->u.l.savedpc++;
        }
        break;
      }

      case OP_CONCAT:
        ;
      {
        LUA_StkIdTypeDef top = L->top.p - 1;
        int a = (int) ((inst >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
        int total = (int) ((top - 1) - (base + a));
        {
          LUA_TValueTypeDef *io1 = &(top - 2)->val;
          const LUA_TValueTypeDef *io2 = &top->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        L->top.p = top - 1;
        LUA_StatusTypeDef LUA_Status90 = LUA_VM_Concat(L, total);
        if (LUA_Status90 != 0)
        {
          return LUA_Status90;
        }
        break;
      }

      case OP_CLOSE:
        ;
      {
        ci->u.l.savedpc--;
        break;
      }

      case OP_RETURN:
        ;
      {
        LUA_StkIdTypeDef ra = base + ((int) ((inst >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
        L->top.p = ra + ci->u2.nres;
        ci->u.l.savedpc--;
        break;
      }

      default:
        ;
      {
        (void) 0;
        break;
      }

    }
  }

  return 0;
}


inline static LUA_CallInfoTypeDef *LUA_PRIVATE_VM_Fastluacall(LUA_StateTypeDef *L, LUA_StkIdTypeDef function, int nresults)
{
  LUA_CallInfoTypeDef *callee;
  LUA_ProtoTypeDef *prototype;
  int narg;
  if ((!LUA_ENABLE_FAST_PATHS) || (!((&function->val)->tt_ == ((6 | (0 << 4)) | (1 << 6)))))
  {
    return 0;
  }
  callee = L->ci->next;
  if (callee == 0)
  {
    return 0;
  }
  (void) 0;
  (void) 0;
  prototype = (&((LUA_ClosureTypeDef *) (&function->val)->value_.gc)->l)->p;
  if ((L->stack_last.p - L->top.p) <= prototype->maxstacksize)
  {
    return 0;
  }
  narg = ((int) (L->top.p - function)) - 1;
  {
    while (1)
    {
      if (!(narg < prototype->numparams))
        break;
      (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue91:
      {
        narg++;
      }

    }

  }
  callee->func.p = function;
  callee->top.p = (function + 1) + prototype->maxstacksize;
  callee->callstatus = (unsigned int) (nresults + 1);
  callee->u.l.savedpc = prototype->code;
  L->ci = callee;
  return callee;
}


inline static int LUA_PRIVATE_VM_Fastloopcandidate(const LUA_InstructionTypeDef *loop)
{
  (void) 0;
  const LUA_InstructionTypeDef *body = (loop + 1) - ((int) (((*loop) >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0)));
  int skipped;
  {
    skipped = 0;
    while (1)
    {
      if (!(skipped < 3))
        break;
      {
        switch ((LUA_OpCodeTypeDef) (((*body) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0)))
        {
          {
            case OP_MOVE:
              ;

            case OP_GETUPVAL:
              ;

            case OP_LOADI:
              ;

            case OP_LOADK:
              ;
              break;

            case OP_ADDI:
              ;

            case OP_ADD:
              ;

            case OP_SUB:
              ;

            case OP_MUL:
              ;

            case OP_MOD:
              ;

            case OP_IDIV:
              ;

            case OP_ADDK:
              ;

            case OP_SUBK:
              ;

            case OP_MULK:
              ;

            case OP_MODK:
              ;

            case OP_IDIVK:
              ;

            case OP_BAND:
              ;

            case OP_BOR:
              ;

            case OP_BXOR:
              ;

            case OP_BANDK:
              ;

            case OP_BORK:
              ;

            case OP_BXORK:
              ;

            case OP_GETTABLE:
              ;

            case OP_GETI:
              ;

            case OP_SETTABLE:
              ;

            case OP_SETI:
              ;
              return 1;

            default:
              ;
              return 0;

          }
        }

      }
      LUA_Continue92:
      {
        skipped++;
        body++;
      }

    }

  }
  return 0;
}


inline static LUA_CallInfoTypeDef *LUA_PRIVATE_VM_Fastindex(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *caller, const LUA_TValueTypeDef *table, const LUA_TValueTypeDef *key)
{
  const LUA_TValueTypeDef *method;
  LUA_ProtoTypeDef *prototype;
  LUA_CallInfoTypeDef *callee;
  LUA_StkIdTypeDef function;
  int narg;
  if (!LUA_ENABLE_FAST_PATHS)
  {
    return 0;
  }
  int LUA_Value93 = !(!(!(table->tt_ == ((5 | (0 << 4)) | (1 << 6)))));
  if (!LUA_Value93)
  {
    (void) 0;
    (void) 0;
    LUA_Value93 = !(!(((LUA_TableTypeDef *) table->value_.gc)->metatable == 0));
  }
  if (LUA_Value93)
  {
    return 0;
  }
  (void) 0;
  (void) 0;
  int LUA_Value94 = !(!(((LUA_TableTypeDef *) table->value_.gc)->metatable == 0));
  if (!LUA_Value94)
  {
    (void) 0;
    (void) 0;
    LUA_Value94 = !(!(((LUA_TableTypeDef *) table->value_.gc)->metatable->flags & (1u << TM_INDEX)));
  }
  const LUA_TValueTypeDef *LUA_Value95;
  if (LUA_Value94)
  {
    LUA_Value95 = 0;
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value95 = LUA_TM_GetTm(((LUA_TableTypeDef *) table->value_.gc)->metatable, TM_INDEX, L->l_G->tmname[TM_INDEX]);
  }
  method = LUA_Value95;
  if ((method == 0) || (!(method->tt_ == ((6 | (0 << 4)) | (1 << 6)))))
  {
    return 0;
  }
  callee = caller->next;
  if (callee == 0)
  {
    return 0;
  }
  function = caller->top.p;
  (void) 0;
  (void) 0;
  prototype = (&((LUA_ClosureTypeDef *) method->value_.gc)->l)->p;
  if ((L->stack_last.p - (function + 3)) <= prototype->maxstacksize)
  {
    return 0;
  }
  {
    LUA_TValueTypeDef *io1 = &function->val;
    const LUA_TValueTypeDef *io2 = method;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(function + 1)->val;
    const LUA_TValueTypeDef *io2 = table;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(function + 2)->val;
    const LUA_TValueTypeDef *io2 = key;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  L->top.p = function + 3;
  {
    narg = 2;
    while (1)
    {
      if (!(narg < prototype->numparams))
        break;
      (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue96:
      {
        narg++;
      }

    }

  }
  callee->func.p = function;
  callee->top.p = (function + 1) + prototype->maxstacksize;
  callee->callstatus = 2;
  callee->u.l.savedpc = prototype->code;
  caller->callstatus |= (((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1;
  L->ci = callee;
  return callee;
}


LUA_StatusTypeDef LUA_VM_ExecUte(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci)
{
  unsigned int LUA_PreviousDispatch = L->VMDispatchEnabled;
  L->VMDispatchEnabled = 1;
  LUA_LClosureTypeDef *cl;
  LUA_TValueTypeDef *k;
  LUA_StkIdTypeDef base;
  const LUA_InstructionTypeDef *pc;
  int trap;
  startfunc:
  {
    trap = L->hookmask;
  }

  returning:
  {
    (void) 0;
    (void) 0;
    cl = &((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l;
  }

  k = cl->p->k;
  pc = ci->u.l.savedpc;
  if (__builtin_expect(trap != 0, 0))
  {
    int LUA_Value97;
    LUA_StatusTypeDef LUA_Status98 = LUA_DEBUG_TraceCall(&LUA_Value97, L);
    if (LUA_Status98 != 0)
    {
      if (LUA_Status98 == LUA_CONTROL_DISPATCH)
      {
        ci = L->ci;
        goto startfunc;
      }
      L->VMDispatchEnabled = LUA_PreviousDispatch;
      return LUA_Status98;
    }
    trap = LUA_Value97;
  }
  base = ci->func.p + 1;
  {
    while (1)
    {
      if (!1)
        break;
      {
        LUA_InstructionTypeDef i;
        if (((LUA_ENABLE_FAST_PATHS && (!trap)) && (((LUA_OpCodeTypeDef) (((*pc) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_FORLOOP)) && LUA_PRIVATE_VM_Fastloopcandidate(pc))
        {
          {
            pc = LUA_VM_Runfast(L, ci, cl, k, pc);
            trap = ci->u.l.trap;
          }
        }
        {
          if (__builtin_expect(trap != 0, 0))
          {
            {
              int LUA_Value100;
              LUA_StatusTypeDef LUA_Status101 = LUA_DEBUG_TraceExec(&LUA_Value100, L, pc);
              if (LUA_Status101 != 0)
              {
                if (LUA_Status101 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status101;
              }
              trap = LUA_Value100;
              base = ci->func.p + 1;
            }
          }
          i = *(pc++);
        }
        ;
        (void) 0;
        (void) 0;
        (void) 0;
        switch ((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0)))
        {
          {
            case OP_MOVE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              {
                LUA_TValueTypeDef *io1 = &ra->val;
                (void) 0;
                const LUA_TValueTypeDef *io2 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              break;
            }

            case OP_LOADI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_IntegerTypeDef b = ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) - (((1 << ((8 + 8) + 1)) - 1) >> 1);
              {
                LUA_TValueTypeDef *io = &ra->val;
                io->value_.i = b;
                io->tt_ = 3 | (0 << 4);
              }
              ;
              break;
            }

            case OP_LOADF:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int b = ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) - (((1 << ((8 + 8) + 1)) - 1) >> 1);
              {
                LUA_TValueTypeDef *io = &ra->val;
                io->value_.n = (LUA_NumberTypeDef) b;
                io->tt_ = 3 | (1 << 4);
              }
              ;
              break;
            }

            case OP_LOADK:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = k + ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0)));
              {
                LUA_TValueTypeDef *io1 = &ra->val;
                const LUA_TValueTypeDef *io2 = rb;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              break;
            }

            case OP_LOADKX:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_TValueTypeDef *rb;
              (void) 0;
              rb = k + ((int) (((*pc) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)));
              pc++;
              {
                LUA_TValueTypeDef *io1 = &ra->val;
                const LUA_TValueTypeDef *io2 = rb;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              break;
            }

            case OP_LOADFALSE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (&ra->val)->tt_ = 1 | (0 << 4);
              break;
            }

            case OP_LFALSESKIP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (&ra->val)->tt_ = 1 | (0 << 4);
              pc++;
              break;
            }

            case OP_LOADTRUE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (&ra->val)->tt_ = 1 | (1 << 4);
              break;
            }

            case OP_LOADNIL:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              while (1)
              {
                {
                  (&(ra++)->val)->tt_ = 0 | (0 << 4);
                }
                LUA_Continue102:
                {
                  if (!(b--))
                    break;
                }

              }

              break;
            }

            case OP_GETUPVAL:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              {
                LUA_TValueTypeDef *io1 = &ra->val;
                const LUA_TValueTypeDef *io2 = cl->upvals[b]->v.p;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              break;
            }

            case OP_SETUPVAL:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_UpValTypeDef *uv = cl->upvals[(int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))];
              {
                LUA_TValueTypeDef *io1 = uv->v.p;
                const LUA_TValueTypeDef *io2 = &ra->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              if ((&ra->val)->tt_ & (1 << 6))
              {
                int LUA_Value103 = !(!(uv->marked & (1 << 5)));
                if (LUA_Value103)
                {
                  (void) 0;
                  LUA_Value103 = !(!((&ra->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
                }
                if (LUA_Value103)
                {
                  (void) 0;
                  (void) 0;
                  (void) 0;
                  LUA_StatusTypeDef LUA_Status104 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) uv, (LUA_GCObjectTypeDef *) (&ra->val)->value_.gc);
                  if (LUA_Status104 != 0)
                  {
                    if (LUA_Status104 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status104;
                  }
                  0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
              }
              else
              {
                (void) 0;
              }
              (void) 0;
              break;
            }

            case OP_GETTABUP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *upval = cl->upvals[(int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))]->v.p;
              (void) 0;
              LUA_TValueTypeDef *rc = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *key = (LUA_TStringTypeDef *) rc->value_.gc;
              LUA_ByteTypeDef tag;
              int LUA_Value105;
              if (!(upval->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                LUA_Value105 = 0 | (3 << 4);
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value105 = LUA_TABLE_GetShortstr((LUA_TableTypeDef *) upval->value_.gc, key, &ra->val);
              }
              tag = LUA_Value105;
              if ((tag & 0x0F) == 0)
              {
                while (1)
                {
                  {
                    LUA_CallInfoTypeDef *nextframe = LUA_PRIVATE_VM_Fastindex(L, ci, upval, rc);
                    if (nextframe != 0)
                    {
                      {
                        ci->u.l.savedpc = pc;
                        ci = nextframe;
                        goto startfunc;
                      }
                    }
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    LUA_ByteTypeDef LUA_Value107;
                    LUA_StatusTypeDef LUA_Status108 = LUA_VM_FinIsHGet(&LUA_Value107, L, upval, rc, ra, tag);
                    if (LUA_Status108 != 0)
                    {
                      if (LUA_Status108 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status108;
                    }
                    LUA_Value107;
                    trap = ci->u.l.trap;
                  }
                  LUA_Continue106:
                  {
                    if (!0)
                      break;
                  }

                }

              }
              break;
            }

            case OP_GETTABLE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              LUA_TValueTypeDef *rc = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              LUA_ByteTypeDef tag;
              if (rc->tt_ == (3 | (0 << 4)))
              {
                {
                  if (!(rb->tt_ == ((5 | (0 << 4)) | (1 << 6))))
                  {
                    tag = 0 | (3 << 4);
                  }
                  else
                  {
                    {
                      {
                        (void) 0;
                        (void) 0;
                        LUA_TableTypeDef *h = (LUA_TableTypeDef *) rb->value_.gc;
                        (void) 0;
                        LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) rc->value_.i) - 1u;
                        if (u < h->asize)
                        {
                          {
                            tag = *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u);
                            if (!((tag & 0x0F) == 0))
                            {
                              {
                                (&ra->val)->tt_ = tag;
                                (&ra->val)->value_ = *((h->array - 1) - u);
                              }
                            }
                          }
                        }
                        else
                        {
                          {
                            (void) 0;
                            tag = LUA_TABLE_GetInt(h, rc->value_.i, &ra->val);
                          }
                        }
                      }
                      ;
                    }
                  }
                  ;
                }
              }
              else
              {
                int LUA_Value109;
                if (!(rb->tt_ == ((5 | (0 << 4)) | (1 << 6))))
                {
                  LUA_Value109 = 0 | (3 << 4);
                }
                else
                {
                  (void) 0;
                  (void) 0;
                  LUA_Value109 = LUA_TABLE_Get((LUA_TableTypeDef *) rb->value_.gc, rc, &ra->val);
                }
                tag = LUA_Value109;
              }
              if ((tag & 0x0F) == 0)
              {
                while (1)
                {
                  {
                    LUA_CallInfoTypeDef *nextframe = LUA_PRIVATE_VM_Fastindex(L, ci, rb, rc);
                    if (nextframe != 0)
                    {
                      {
                        ci->u.l.savedpc = pc;
                        ci = nextframe;
                        goto startfunc;
                      }
                    }
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    LUA_ByteTypeDef LUA_Value111;
                    LUA_StatusTypeDef LUA_Status112 = LUA_VM_FinIsHGet(&LUA_Value111, L, rb, rc, ra, tag);
                    if (LUA_Status112 != 0)
                    {
                      if (LUA_Status112 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status112;
                    }
                    LUA_Value111;
                    trap = ci->u.l.trap;
                  }
                  LUA_Continue110:
                  {
                    if (!0)
                      break;
                  }

                }

              }
              break;
            }

            case OP_GETI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              int c = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_ByteTypeDef tag;
              if (!(rb->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                tag = 0 | (3 << 4);
              }
              else
              {
                {
                  {
                    (void) 0;
                    (void) 0;
                    LUA_TableTypeDef *h = (LUA_TableTypeDef *) rb->value_.gc;
                    LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) c) - 1u;
                    if (u < h->asize)
                    {
                      {
                        tag = *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u);
                        if (!((tag & 0x0F) == 0))
                        {
                          {
                            (&ra->val)->tt_ = tag;
                            (&ra->val)->value_ = *((h->array - 1) - u);
                          }
                        }
                      }
                    }
                    else
                    {
                      {
                        tag = LUA_TABLE_GetInt(h, c, &ra->val);
                      }
                    }
                  }
                  ;
                }
              }
              ;
              if ((tag & 0x0F) == 0)
              {
                {
                  LUA_TValueTypeDef key;
                  {
                    LUA_TValueTypeDef *io = &key;
                    io->value_.i = c;
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                  while (1)
                  {
                    {
                      LUA_CallInfoTypeDef *nextframe = LUA_PRIVATE_VM_Fastindex(L, ci, rb, &key);
                      if (nextframe != 0)
                      {
                        {
                          ci->u.l.savedpc = pc;
                          ci = nextframe;
                          goto startfunc;
                        }
                      }
                      ci->u.l.savedpc = pc;
                      L->top.p = ci->top.p;
                      LUA_ByteTypeDef LUA_Value114;
                      LUA_StatusTypeDef LUA_Status115 = LUA_VM_FinIsHGet(&LUA_Value114, L, rb, &key, ra, tag);
                      if (LUA_Status115 != 0)
                      {
                        if (LUA_Status115 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status115;
                      }
                      LUA_Value114;
                      trap = ci->u.l.trap;
                    }
                    LUA_Continue113:
                    {
                      if (!0)
                        break;
                    }

                  }

                }
              }
              break;
            }

            case OP_GETFIELD:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              LUA_TValueTypeDef *rc = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *key = (LUA_TStringTypeDef *) rc->value_.gc;
              LUA_ByteTypeDef tag;
              int LUA_Value116;
              if (!(rb->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                LUA_Value116 = 0 | (3 << 4);
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value116 = LUA_TABLE_GetShortstr((LUA_TableTypeDef *) rb->value_.gc, key, &ra->val);
              }
              tag = LUA_Value116;
              if ((tag & 0x0F) == 0)
              {
                while (1)
                {
                  {
                    LUA_CallInfoTypeDef *nextframe = LUA_PRIVATE_VM_Fastindex(L, ci, rb, rc);
                    if (nextframe != 0)
                    {
                      {
                        ci->u.l.savedpc = pc;
                        ci = nextframe;
                        goto startfunc;
                      }
                    }
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    LUA_ByteTypeDef LUA_Value118;
                    LUA_StatusTypeDef LUA_Status119 = LUA_VM_FinIsHGet(&LUA_Value118, L, rb, rc, ra, tag);
                    if (LUA_Status119 != 0)
                    {
                      if (LUA_Status119 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status119;
                    }
                    LUA_Value118;
                    trap = ci->u.l.trap;
                  }
                  LUA_Continue117:
                  {
                    if (!0)
                      break;
                  }

                }

              }
              break;
            }

            case OP_SETTABUP:
              ;
            {
              int hres;
              LUA_TValueTypeDef *upval = cl->upvals[(int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))]->v.p;
              (void) 0;
              LUA_TValueTypeDef *rb = k + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_TValueTypeDef *LUA_Value120;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                (void) 0;
                LUA_Value120 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              }
              else
              {
                (void) 0;
                LUA_Value120 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              }
              LUA_TValueTypeDef *rc = LUA_Value120;
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *key = (LUA_TStringTypeDef *) rb->value_.gc;
              int LUA_Value121;
              if (!(upval->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                LUA_Value121 = 2;
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value121 = LUA_TABLE_PSetShortstr((LUA_TableTypeDef *) upval->value_.gc, key, rc);
              }
              hres = LUA_Value121;
              if (hres == 0)
              {
                if (rc->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value122 = !(!(upval->value_.gc->marked & (1 << 5)));
                  if (LUA_Value122)
                  {
                    (void) 0;
                    LUA_Value122 = !(!(rc->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value122)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, upval->value_.gc);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
              }
              else
              {
                ci->u.l.savedpc = pc;
                L->top.p = ci->top.p;
                LUA_StatusTypeDef LUA_Status123 = LUA_VM_FinIsHSet(L, upval, rb, rc, hres);
                if (LUA_Status123 != 0)
                {
                  if (LUA_Status123 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status123;
                }
                0;
                trap = ci->u.l.trap;
              }
              break;
            }

            case OP_SETTABLE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int hres;
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              LUA_TValueTypeDef *LUA_Value124;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                (void) 0;
                LUA_Value124 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              }
              else
              {
                (void) 0;
                LUA_Value124 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              }
              LUA_TValueTypeDef *rc = LUA_Value124;
              if (rb->tt_ == (3 | (0 << 4)))
              {
                {
                  if (!((&ra->val)->tt_ == ((5 | (0 << 4)) | (1 << 6))))
                  {
                    hres = 2;
                  }
                  else
                  {
                    {
                      {
                        (void) 0;
                        (void) 0;
                        LUA_TableTypeDef *h = (LUA_TableTypeDef *) (&ra->val)->value_.gc;
                        (void) 0;
                        LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) rb->value_.i) - 1u;
                        if (u < h->asize)
                        {
                          {
                            LUA_ByteTypeDef *tag = (((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u;
                            if (((h->metatable == 0) || (h->metatable->flags & (1u << TM_NEWINDEX))) || (!(((*tag) & 0x0F) == 0)))
                            {
                              {
                                *tag = rc->tt_;
                                *((h->array - 1) - u) = rc->value_;
                                hres = 0;
                              }
                            }
                            else
                            {
                              hres = ~((int) u);
                            }
                          }
                        }
                        else
                        {
                          {
                            (void) 0;
                            hres = LUA_TABLE_PSetInt(h, rb->value_.i, rc);
                          }
                        }
                      }
                      ;
                    }
                  }
                  ;
                }
              }
              else
              {
                {
                  int LUA_Value125;
                  if (!((&ra->val)->tt_ == ((5 | (0 << 4)) | (1 << 6))))
                  {
                    LUA_Value125 = 2;
                  }
                  else
                  {
                    (void) 0;
                    (void) 0;
                    LUA_Value125 = LUA_TABLE_PSet((LUA_TableTypeDef *) (&ra->val)->value_.gc, rb, rc);
                  }
                  hres = LUA_Value125;
                }
              }
              if (hres == 0)
              {
                if (rc->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value126 = !(!((&ra->val)->value_.gc->marked & (1 << 5)));
                  if (LUA_Value126)
                  {
                    (void) 0;
                    LUA_Value126 = !(!(rc->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value126)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, (&ra->val)->value_.gc);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
              }
              else
              {
                ci->u.l.savedpc = pc;
                L->top.p = ci->top.p;
                LUA_StatusTypeDef LUA_Status127 = LUA_VM_FinIsHSet(L, &ra->val, rb, rc, hres);
                if (LUA_Status127 != 0)
                {
                  if (LUA_Status127 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status127;
                }
                0;
                trap = ci->u.l.trap;
              }
              break;
            }

            case OP_SETI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int hres;
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_TValueTypeDef *LUA_Value128;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                (void) 0;
                LUA_Value128 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              }
              else
              {
                (void) 0;
                LUA_Value128 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              }
              LUA_TValueTypeDef *rc = LUA_Value128;
              if (!((&ra->val)->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                hres = 2;
              }
              else
              {
                {
                  {
                    (void) 0;
                    (void) 0;
                    LUA_TableTypeDef *h = (LUA_TableTypeDef *) (&ra->val)->value_.gc;
                    LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) b) - 1u;
                    if (u < h->asize)
                    {
                      {
                        LUA_ByteTypeDef *tag = (((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u;
                        if (((h->metatable == 0) || (h->metatable->flags & (1u << TM_NEWINDEX))) || (!(((*tag) & 0x0F) == 0)))
                        {
                          {
                            *tag = rc->tt_;
                            *((h->array - 1) - u) = rc->value_;
                            hres = 0;
                          }
                        }
                        else
                        {
                          hres = ~((int) u);
                        }
                      }
                    }
                    else
                    {
                      {
                        hres = LUA_TABLE_PSetInt(h, b, rc);
                      }
                    }
                  }
                  ;
                }
              }
              ;
              if (hres == 0)
              {
                if (rc->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value129 = !(!((&ra->val)->value_.gc->marked & (1 << 5)));
                  if (LUA_Value129)
                  {
                    (void) 0;
                    LUA_Value129 = !(!(rc->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value129)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, (&ra->val)->value_.gc);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
              }
              else
              {
                {
                  LUA_TValueTypeDef key;
                  {
                    LUA_TValueTypeDef *io = &key;
                    io->value_.i = b;
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                  ci->u.l.savedpc = pc;
                  L->top.p = ci->top.p;
                  LUA_StatusTypeDef LUA_Status130 = LUA_VM_FinIsHSet(L, &ra->val, &key, rc, hres);
                  if (LUA_Status130 != 0)
                  {
                    if (LUA_Status130 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status130;
                  }
                  0;
                  trap = ci->u.l.trap;
                }
              }
              break;
            }

            case OP_SETFIELD:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int hres;
              (void) 0;
              LUA_TValueTypeDef *rb = k + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_TValueTypeDef *LUA_Value131;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                (void) 0;
                LUA_Value131 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              }
              else
              {
                (void) 0;
                LUA_Value131 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              }
              LUA_TValueTypeDef *rc = LUA_Value131;
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *key = (LUA_TStringTypeDef *) rb->value_.gc;
              int LUA_Value132;
              if (!((&ra->val)->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                LUA_Value132 = 2;
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value132 = LUA_TABLE_PSetShortstr((LUA_TableTypeDef *) (&ra->val)->value_.gc, key, rc);
              }
              hres = LUA_Value132;
              if (hres == 0)
              {
                if (rc->tt_ & (1 << 6))
                {
                  (void) 0;
                  int LUA_Value133 = !(!((&ra->val)->value_.gc->marked & (1 << 5)));
                  if (LUA_Value133)
                  {
                    (void) 0;
                    LUA_Value133 = !(!(rc->value_.gc->marked & ((1 << 3) | (1 << 4))));
                  }
                  if (LUA_Value133)
                  {
                    (void) 0;
                    LUA_GC_Barrierback(L, (&ra->val)->value_.gc);
                  }
                  else
                  {
                    (void) 0;
                  }
                  (void) 0;
                }
                else
                {
                  (void) 0;
                }
                (void) 0;
              }
              else
              {
                ci->u.l.savedpc = pc;
                L->top.p = ci->top.p;
                LUA_StatusTypeDef LUA_Status134 = LUA_VM_FinIsHSet(L, &ra->val, rb, rc, hres);
                if (LUA_Status134 != 0)
                {
                  if (LUA_Status134 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status134;
                }
                0;
                trap = ci->u.l.trap;
              }
              break;
            }

            case OP_NEWTABLE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              unsigned b = (unsigned int) ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 6)) << 0)));
              (void) 0;
              unsigned c = (unsigned int) ((int) ((i >> ((((0 + 7) + 8) + 1) + 6)) & ((~((~((LUA_InstructionTypeDef) 0)) << 10)) << 0)));
              LUA_TableTypeDef *t;
              if (b > 0)
              {
                b = 1u << (b - 1);
              }
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                {
                  (void) 0;
                  (void) 0;
                  c += ((unsigned int) ((int) (((*pc) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)))) * (((1 << 10) - 1) + 1);
                }
              }
              pc++;
              L->top.p = ra + 1;
              LUA_TableTypeDef *LUA_Value135;
              LUA_StatusTypeDef LUA_Status136 = LUA_TABLE_New(&LUA_Value135, L);
              if (LUA_Status136 != 0)
              {
                if (LUA_Status136 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status136;
              }
              t = LUA_Value135;
              {
                LUA_TValueTypeDef *io = &ra->val;
                LUA_TableTypeDef *x_ = t;
                (void) 0;
                io->value_.gc = (LUA_GCObjectTypeDef *) x_;
                io->tt_ = (5 | (0 << 4)) | (1 << 6);
                (void) L;
                (void) 0;
              }
              ;
              if ((b != 0) || (c != 0))
              {
                LUA_StatusTypeDef LUA_Status137 = LUA_TABLE_ReSize(L, t, c, b);
                if (LUA_Status137 != 0)
                {
                  if (LUA_Status137 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status137;
                }
              }
              {
                {
                  if (L->l_G->GCdebt <= 0)
                  {
                    {
                      ci->u.l.savedpc = pc;
                      L->top.p = ra + 1;
                      LUA_StatusTypeDef LUA_Status138 = LUA_GC_Step(L);
                      if (LUA_Status138 != 0)
                      {
                        if (LUA_Status138 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status138;
                      }
                      trap = ci->u.l.trap;
                    }
                  }
                  ;
                  (void) 0;
                }
                ;
                {
                  (void) 0;
                  (void) 0;
                }
                ;
              }
              ;
              break;
            }

            case OP_SELF:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_ByteTypeDef tag;
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              LUA_TValueTypeDef *rc = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *key = (LUA_TStringTypeDef *) rc->value_.gc;
              {
                LUA_TValueTypeDef *io1 = &(ra + 1)->val;
                const LUA_TValueTypeDef *io2 = rb;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              int LUA_Value139;
              if (!(rb->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                LUA_Value139 = 0 | (3 << 4);
              }
              else
              {
                (void) 0;
                (void) 0;
                LUA_Value139 = LUA_TABLE_GetShortstr((LUA_TableTypeDef *) rb->value_.gc, key, &ra->val);
              }
              tag = LUA_Value139;
              if ((tag & 0x0F) == 0)
              {
                while (1)
                {
                  {
                    LUA_CallInfoTypeDef *nextframe = LUA_PRIVATE_VM_Fastindex(L, ci, rb, rc);
                    if (nextframe != 0)
                    {
                      {
                        ci->u.l.savedpc = pc;
                        ci = nextframe;
                        goto startfunc;
                      }
                    }
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    LUA_ByteTypeDef LUA_Value141;
                    LUA_StatusTypeDef LUA_Status142 = LUA_VM_FinIsHGet(&LUA_Value141, L, rb, rc, ra, tag);
                    if (LUA_Status142 != 0)
                    {
                      if (LUA_Status142 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status142;
                    }
                    LUA_Value141;
                    trap = ci->u.l.trap;
                  }
                  LUA_Continue140:
                  {
                    if (!0)
                      break;
                  }

                }

              }
              break;
            }

            case OP_ADDI:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                int imm = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
                if (v1->tt_ == (3 | (0 << 4)))
                {
                  {
                    (void) 0;
                    LUA_IntegerTypeDef iv1 = v1->value_.i;
                    pc++;
                    {
                      LUA_TValueTypeDef *io = ra;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) iv1) + ((LUA_UnsignedTypeDef) imm));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
                else
                {
                  if (v1->tt_ == (3 | (1 << 4)))
                  {
                    {
                      (void) 0;
                      LUA_NumberTypeDef nb = v1->value_.n;
                      LUA_NumberTypeDef fimm = (LUA_NumberTypeDef) imm;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = ra;
                        (void) L;
                        io->value_.n = nb + fimm;
                        io->tt_ = 3 | (1 << 4);
                      }
                      ;
                    }
                  }
                }
              }
              ;
              break;
            }

            case OP_ADDK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) + ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value144;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value144 = 1;
                      }
                      else
                      {
                        int LUA_Value143;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value143 = 1;
                        }
                        else
                        {
                          LUA_Value143 = 0;
                        }
                        LUA_Value144 = LUA_Value143;
                      }
                      int LUA_Value147 = !(!LUA_Value144);
                      if (LUA_Value147)
                      {
                        int LUA_Value146;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value146 = 1;
                        }
                        else
                        {
                          int LUA_Value145;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value145 = 1;
                          }
                          else
                          {
                            LUA_Value145 = 0;
                          }
                          LUA_Value146 = LUA_Value145;
                        }
                        LUA_Value147 = !(!LUA_Value146);
                      }
                      if (LUA_Value147)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 + n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_SUBK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) - ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value149;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value149 = 1;
                      }
                      else
                      {
                        int LUA_Value148;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value148 = 1;
                        }
                        else
                        {
                          LUA_Value148 = 0;
                        }
                        LUA_Value149 = LUA_Value148;
                      }
                      int LUA_Value152 = !(!LUA_Value149);
                      if (LUA_Value152)
                      {
                        int LUA_Value151;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value151 = 1;
                        }
                        else
                        {
                          int LUA_Value150;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value150 = 1;
                          }
                          else
                          {
                            LUA_Value150 = 0;
                          }
                          LUA_Value151 = LUA_Value150;
                        }
                        LUA_Value152 = !(!LUA_Value151);
                      }
                      if (LUA_Value152)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 - n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_MULK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) * ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value154;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value154 = 1;
                      }
                      else
                      {
                        int LUA_Value153;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value153 = 1;
                        }
                        else
                        {
                          LUA_Value153 = 0;
                        }
                        LUA_Value154 = LUA_Value153;
                      }
                      int LUA_Value157 = !(!LUA_Value154);
                      if (LUA_Value157)
                      {
                        int LUA_Value156;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value156 = 1;
                        }
                        else
                        {
                          int LUA_Value155;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value155 = 1;
                          }
                          else
                          {
                            LUA_Value155 = 0;
                          }
                          LUA_Value156 = LUA_Value155;
                        }
                        LUA_Value157 = !(!LUA_Value156);
                      }
                      if (LUA_Value157)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 * n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_MODK:
              ;
            {
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        LUA_IntegerTypeDef LUA_Value158;
                        LUA_StatusTypeDef LUA_Status159 = LUA_VM_Mod(&LUA_Value158, L, i1, i2);
                        if (LUA_Status159 != 0)
                        {
                          if (LUA_Status159 == LUA_CONTROL_DISPATCH)
                          {
                            ci = L->ci;
                            goto startfunc;
                          }
                          L->VMDispatchEnabled = LUA_PreviousDispatch;
                          return LUA_Status159;
                        }
                        io->value_.i = LUA_Value158;
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value161;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value161 = 1;
                      }
                      else
                      {
                        int LUA_Value160;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value160 = 1;
                        }
                        else
                        {
                          LUA_Value160 = 0;
                        }
                        LUA_Value161 = LUA_Value160;
                      }
                      int LUA_Value164 = !(!LUA_Value161);
                      if (LUA_Value164)
                      {
                        int LUA_Value163;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value163 = 1;
                        }
                        else
                        {
                          int LUA_Value162;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value162 = 1;
                          }
                          else
                          {
                            LUA_Value162 = 0;
                          }
                          LUA_Value163 = LUA_Value162;
                        }
                        LUA_Value164 = !(!LUA_Value163);
                      }
                      if (LUA_Value164)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            io->value_.n = LUA_VM_Modf(L, n1, n2);
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_POWK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  LUA_NumberTypeDef n1;
                  LUA_NumberTypeDef n2;
                  int LUA_Value166;
                  if (v1->tt_ == (3 | (1 << 4)))
                  {
                    (void) 0;
                    n1 = v1->value_.n;
                    LUA_Value166 = 1;
                  }
                  else
                  {
                    int LUA_Value165;
                    if (v1->tt_ == (3 | (0 << 4)))
                    {
                      (void) 0;
                      n1 = (LUA_NumberTypeDef) v1->value_.i;
                      LUA_Value165 = 1;
                    }
                    else
                    {
                      LUA_Value165 = 0;
                    }
                    LUA_Value166 = LUA_Value165;
                  }
                  int LUA_Value169 = !(!LUA_Value166);
                  if (LUA_Value169)
                  {
                    int LUA_Value168;
                    if (v2->tt_ == (3 | (1 << 4)))
                    {
                      (void) 0;
                      n2 = v2->value_.n;
                      LUA_Value168 = 1;
                    }
                    else
                    {
                      int LUA_Value167;
                      if (v2->tt_ == (3 | (0 << 4)))
                      {
                        (void) 0;
                        n2 = (LUA_NumberTypeDef) v2->value_.i;
                        LUA_Value167 = 1;
                      }
                      else
                      {
                        LUA_Value167 = 0;
                      }
                      LUA_Value168 = LUA_Value167;
                    }
                    LUA_Value169 = !(!LUA_Value168);
                  }
                  if (LUA_Value169)
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        (void) L;
                        io->value_.n = (n2 == 2) ? (n1 * n1) : (pow(n1, n2));
                        io->tt_ = 3 | (1 << 4);
                      }
                      ;
                    }
                  }
                }
                ;
              }
              ;
              break;
            }

            case OP_DIVK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  LUA_NumberTypeDef n1;
                  LUA_NumberTypeDef n2;
                  int LUA_Value171;
                  if (v1->tt_ == (3 | (1 << 4)))
                  {
                    (void) 0;
                    n1 = v1->value_.n;
                    LUA_Value171 = 1;
                  }
                  else
                  {
                    int LUA_Value170;
                    if (v1->tt_ == (3 | (0 << 4)))
                    {
                      (void) 0;
                      n1 = (LUA_NumberTypeDef) v1->value_.i;
                      LUA_Value170 = 1;
                    }
                    else
                    {
                      LUA_Value170 = 0;
                    }
                    LUA_Value171 = LUA_Value170;
                  }
                  int LUA_Value174 = !(!LUA_Value171);
                  if (LUA_Value174)
                  {
                    int LUA_Value173;
                    if (v2->tt_ == (3 | (1 << 4)))
                    {
                      (void) 0;
                      n2 = v2->value_.n;
                      LUA_Value173 = 1;
                    }
                    else
                    {
                      int LUA_Value172;
                      if (v2->tt_ == (3 | (0 << 4)))
                      {
                        (void) 0;
                        n2 = (LUA_NumberTypeDef) v2->value_.i;
                        LUA_Value172 = 1;
                      }
                      else
                      {
                        LUA_Value172 = 0;
                      }
                      LUA_Value173 = LUA_Value172;
                    }
                    LUA_Value174 = !(!LUA_Value173);
                  }
                  if (LUA_Value174)
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        (void) L;
                        io->value_.n = n1 / n2;
                        io->tt_ = 3 | (1 << 4);
                      }
                      ;
                    }
                  }
                }
                ;
              }
              ;
              break;
            }

            case OP_IDIVK:
              ;
            {
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                (void) 0;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        LUA_IntegerTypeDef LUA_Value175;
                        LUA_StatusTypeDef LUA_Status176 = LUA_VM_IdIv(&LUA_Value175, L, i1, i2);
                        if (LUA_Status176 != 0)
                        {
                          if (LUA_Status176 == LUA_CONTROL_DISPATCH)
                          {
                            ci = L->ci;
                            goto startfunc;
                          }
                          L->VMDispatchEnabled = LUA_PreviousDispatch;
                          return LUA_Status176;
                        }
                        io->value_.i = LUA_Value175;
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value178;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value178 = 1;
                      }
                      else
                      {
                        int LUA_Value177;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value177 = 1;
                        }
                        else
                        {
                          LUA_Value177 = 0;
                        }
                        LUA_Value178 = LUA_Value177;
                      }
                      int LUA_Value181 = !(!LUA_Value178);
                      if (LUA_Value181)
                      {
                        int LUA_Value180;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value180 = 1;
                        }
                        else
                        {
                          int LUA_Value179;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value179 = 1;
                          }
                          else
                          {
                            LUA_Value179 = 0;
                          }
                          LUA_Value180 = LUA_Value179;
                        }
                        LUA_Value181 = !(!LUA_Value180);
                      }
                      if (LUA_Value181)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = floor(n1 / n2);
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_BANDK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                LUA_IntegerTypeDef i1;
                (void) 0;
                LUA_IntegerTypeDef i2 = v2->value_.i;
                int LUA_Value182;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value182 = 1;
                }
                else
                {
                  LUA_Value182 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                if (LUA_Value182)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) & ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_BORK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                LUA_IntegerTypeDef i1;
                (void) 0;
                LUA_IntegerTypeDef i2 = v2->value_.i;
                int LUA_Value183;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value183 = 1;
                }
                else
                {
                  LUA_Value183 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                if (LUA_Value183)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) | ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_BXORK:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                LUA_IntegerTypeDef i1;
                (void) 0;
                LUA_IntegerTypeDef i2 = v2->value_.i;
                int LUA_Value184;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value184 = 1;
                }
                else
                {
                  LUA_Value184 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                if (LUA_Value184)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) ^ ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_SHLI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              int ic = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
              LUA_IntegerTypeDef ib;
              int LUA_Value185;
              if (__builtin_expect((rb->tt_ == (3 | (0 << 4))) != 0, 1))
              {
                (void) 0;
                *(&ib) = rb->value_.i;
                LUA_Value185 = 1;
              }
              else
              {
                LUA_Value185 = LUA_VM_ToIntegerNs(rb, &ib, F2Ieq);
              }
              if (LUA_Value185)
              {
                {
                  pc++;
                  {
                    LUA_TValueTypeDef *io = &ra->val;
                    io->value_.i = LUA_VM_Shiftl(ic, ib);
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                }
              }
              break;
            }

            case OP_SHRI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              int ic = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
              LUA_IntegerTypeDef ib;
              int LUA_Value186;
              if (__builtin_expect((rb->tt_ == (3 | (0 << 4))) != 0, 1))
              {
                (void) 0;
                *(&ib) = rb->value_.i;
                LUA_Value186 = 1;
              }
              else
              {
                LUA_Value186 = LUA_VM_ToIntegerNs(rb, &ib, F2Ieq);
              }
              if (LUA_Value186)
              {
                {
                  pc++;
                  {
                    LUA_TValueTypeDef *io = &ra->val;
                    io->value_.i = LUA_VM_Shiftl(ib, -ic);
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                }
              }
              break;
            }

            case OP_ADD:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) + ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value188;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value188 = 1;
                      }
                      else
                      {
                        int LUA_Value187;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value187 = 1;
                        }
                        else
                        {
                          LUA_Value187 = 0;
                        }
                        LUA_Value188 = LUA_Value187;
                      }
                      int LUA_Value191 = !(!LUA_Value188);
                      if (LUA_Value191)
                      {
                        int LUA_Value190;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value190 = 1;
                        }
                        else
                        {
                          int LUA_Value189;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value189 = 1;
                          }
                          else
                          {
                            LUA_Value189 = 0;
                          }
                          LUA_Value190 = LUA_Value189;
                        }
                        LUA_Value191 = !(!LUA_Value190);
                      }
                      if (LUA_Value191)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 + n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_SUB:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) - ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value193;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value193 = 1;
                      }
                      else
                      {
                        int LUA_Value192;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value192 = 1;
                        }
                        else
                        {
                          LUA_Value192 = 0;
                        }
                        LUA_Value193 = LUA_Value192;
                      }
                      int LUA_Value196 = !(!LUA_Value193);
                      if (LUA_Value196)
                      {
                        int LUA_Value195;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value195 = 1;
                        }
                        else
                        {
                          int LUA_Value194;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value194 = 1;
                          }
                          else
                          {
                            LUA_Value194 = 0;
                          }
                          LUA_Value195 = LUA_Value194;
                        }
                        LUA_Value196 = !(!LUA_Value195);
                      }
                      if (LUA_Value196)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 - n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_MUL:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) * ((LUA_UnsignedTypeDef) i2));
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value198;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value198 = 1;
                      }
                      else
                      {
                        int LUA_Value197;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value197 = 1;
                        }
                        else
                        {
                          LUA_Value197 = 0;
                        }
                        LUA_Value198 = LUA_Value197;
                      }
                      int LUA_Value201 = !(!LUA_Value198);
                      if (LUA_Value201)
                      {
                        int LUA_Value200;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value200 = 1;
                        }
                        else
                        {
                          int LUA_Value199;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value199 = 1;
                          }
                          else
                          {
                            LUA_Value199 = 0;
                          }
                          LUA_Value200 = LUA_Value199;
                        }
                        LUA_Value201 = !(!LUA_Value200);
                      }
                      if (LUA_Value201)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = n1 * n2;
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_MOD:
              ;
            {
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        LUA_IntegerTypeDef LUA_Value202;
                        LUA_StatusTypeDef LUA_Status203 = LUA_VM_Mod(&LUA_Value202, L, i1, i2);
                        if (LUA_Status203 != 0)
                        {
                          if (LUA_Status203 == LUA_CONTROL_DISPATCH)
                          {
                            ci = L->ci;
                            goto startfunc;
                          }
                          L->VMDispatchEnabled = LUA_PreviousDispatch;
                          return LUA_Status203;
                        }
                        io->value_.i = LUA_Value202;
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value205;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value205 = 1;
                      }
                      else
                      {
                        int LUA_Value204;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value204 = 1;
                        }
                        else
                        {
                          LUA_Value204 = 0;
                        }
                        LUA_Value205 = LUA_Value204;
                      }
                      int LUA_Value208 = !(!LUA_Value205);
                      if (LUA_Value208)
                      {
                        int LUA_Value207;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value207 = 1;
                        }
                        else
                        {
                          int LUA_Value206;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value206 = 1;
                          }
                          else
                          {
                            LUA_Value206 = 0;
                          }
                          LUA_Value207 = LUA_Value206;
                        }
                        LUA_Value208 = !(!LUA_Value207);
                      }
                      if (LUA_Value208)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            io->value_.n = LUA_VM_Modf(L, n1, n2);
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_POW:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  LUA_NumberTypeDef n1;
                  LUA_NumberTypeDef n2;
                  int LUA_Value210;
                  if (v1->tt_ == (3 | (1 << 4)))
                  {
                    (void) 0;
                    n1 = v1->value_.n;
                    LUA_Value210 = 1;
                  }
                  else
                  {
                    int LUA_Value209;
                    if (v1->tt_ == (3 | (0 << 4)))
                    {
                      (void) 0;
                      n1 = (LUA_NumberTypeDef) v1->value_.i;
                      LUA_Value209 = 1;
                    }
                    else
                    {
                      LUA_Value209 = 0;
                    }
                    LUA_Value210 = LUA_Value209;
                  }
                  int LUA_Value213 = !(!LUA_Value210);
                  if (LUA_Value213)
                  {
                    int LUA_Value212;
                    if (v2->tt_ == (3 | (1 << 4)))
                    {
                      (void) 0;
                      n2 = v2->value_.n;
                      LUA_Value212 = 1;
                    }
                    else
                    {
                      int LUA_Value211;
                      if (v2->tt_ == (3 | (0 << 4)))
                      {
                        (void) 0;
                        n2 = (LUA_NumberTypeDef) v2->value_.i;
                        LUA_Value211 = 1;
                      }
                      else
                      {
                        LUA_Value211 = 0;
                      }
                      LUA_Value212 = LUA_Value211;
                    }
                    LUA_Value213 = !(!LUA_Value212);
                  }
                  if (LUA_Value213)
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        (void) L;
                        io->value_.n = (n2 == 2) ? (n1 * n1) : (pow(n1, n2));
                        io->tt_ = 3 | (1 << 4);
                      }
                      ;
                    }
                  }
                }
                ;
              }
              ;
              break;
            }

            case OP_DIV:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  LUA_NumberTypeDef n1;
                  LUA_NumberTypeDef n2;
                  int LUA_Value215;
                  if (v1->tt_ == (3 | (1 << 4)))
                  {
                    (void) 0;
                    n1 = v1->value_.n;
                    LUA_Value215 = 1;
                  }
                  else
                  {
                    int LUA_Value214;
                    if (v1->tt_ == (3 | (0 << 4)))
                    {
                      (void) 0;
                      n1 = (LUA_NumberTypeDef) v1->value_.i;
                      LUA_Value214 = 1;
                    }
                    else
                    {
                      LUA_Value214 = 0;
                    }
                    LUA_Value215 = LUA_Value214;
                  }
                  int LUA_Value218 = !(!LUA_Value215);
                  if (LUA_Value218)
                  {
                    int LUA_Value217;
                    if (v2->tt_ == (3 | (1 << 4)))
                    {
                      (void) 0;
                      n2 = v2->value_.n;
                      LUA_Value217 = 1;
                    }
                    else
                    {
                      int LUA_Value216;
                      if (v2->tt_ == (3 | (0 << 4)))
                      {
                        (void) 0;
                        n2 = (LUA_NumberTypeDef) v2->value_.i;
                        LUA_Value216 = 1;
                      }
                      else
                      {
                        LUA_Value216 = 0;
                      }
                      LUA_Value217 = LUA_Value216;
                    }
                    LUA_Value218 = !(!LUA_Value217);
                  }
                  if (LUA_Value218)
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        (void) L;
                        io->value_.n = n1 / n2;
                        io->tt_ = 3 | (1 << 4);
                      }
                      ;
                    }
                  }
                }
                ;
              }
              ;
              break;
            }

            case OP_IDIV:
              ;
            {
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                {
                  if ((v1->tt_ == (3 | (0 << 4))) && (v2->tt_ == (3 | (0 << 4))))
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      (void) 0;
                      LUA_IntegerTypeDef i1 = v1->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef i2 = v2->value_.i;
                      pc++;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        LUA_IntegerTypeDef LUA_Value219;
                        LUA_StatusTypeDef LUA_Status220 = LUA_VM_IdIv(&LUA_Value219, L, i1, i2);
                        if (LUA_Status220 != 0)
                        {
                          if (LUA_Status220 == LUA_CONTROL_DISPATCH)
                          {
                            ci = L->ci;
                            goto startfunc;
                          }
                          L->VMDispatchEnabled = LUA_PreviousDispatch;
                          return LUA_Status220;
                        }
                        io->value_.i = LUA_Value219;
                        io->tt_ = 3 | (0 << 4);
                      }
                      ;
                    }
                  }
                  else
                  {
                    {
                      LUA_NumberTypeDef n1;
                      LUA_NumberTypeDef n2;
                      int LUA_Value222;
                      if (v1->tt_ == (3 | (1 << 4)))
                      {
                        (void) 0;
                        n1 = v1->value_.n;
                        LUA_Value222 = 1;
                      }
                      else
                      {
                        int LUA_Value221;
                        if (v1->tt_ == (3 | (0 << 4)))
                        {
                          (void) 0;
                          n1 = (LUA_NumberTypeDef) v1->value_.i;
                          LUA_Value221 = 1;
                        }
                        else
                        {
                          LUA_Value221 = 0;
                        }
                        LUA_Value222 = LUA_Value221;
                      }
                      int LUA_Value225 = !(!LUA_Value222);
                      if (LUA_Value225)
                      {
                        int LUA_Value224;
                        if (v2->tt_ == (3 | (1 << 4)))
                        {
                          (void) 0;
                          n2 = v2->value_.n;
                          LUA_Value224 = 1;
                        }
                        else
                        {
                          int LUA_Value223;
                          if (v2->tt_ == (3 | (0 << 4)))
                          {
                            (void) 0;
                            n2 = (LUA_NumberTypeDef) v2->value_.i;
                            LUA_Value223 = 1;
                          }
                          else
                          {
                            LUA_Value223 = 0;
                          }
                          LUA_Value224 = LUA_Value223;
                        }
                        LUA_Value225 = !(!LUA_Value224);
                      }
                      if (LUA_Value225)
                      {
                        {
                          LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                          pc++;
                          {
                            LUA_TValueTypeDef *io = &ra->val;
                            (void) L;
                            io->value_.n = floor(n1 / n2);
                            io->tt_ = 3 | (1 << 4);
                          }
                          ;
                        }
                      }
                    }
                  }
                  ;
                }
                ;
              }
              ;
              break;
            }

            case OP_BAND:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                LUA_IntegerTypeDef i1;
                LUA_IntegerTypeDef i2;
                int LUA_Value226;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value226 = 1;
                }
                else
                {
                  LUA_Value226 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                int LUA_Value228 = !(!LUA_Value226);
                if (LUA_Value228)
                {
                  int LUA_Value227;
                  if (__builtin_expect((v2->tt_ == (3 | (0 << 4))) != 0, 1))
                  {
                    (void) 0;
                    *(&i2) = v2->value_.i;
                    LUA_Value227 = 1;
                  }
                  else
                  {
                    LUA_Value227 = LUA_VM_ToIntegerNs(v2, &i2, F2Ieq);
                  }
                  LUA_Value228 = !(!LUA_Value227);
                }
                if (LUA_Value228)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) & ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_BOR:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                LUA_IntegerTypeDef i1;
                LUA_IntegerTypeDef i2;
                int LUA_Value229;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value229 = 1;
                }
                else
                {
                  LUA_Value229 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                int LUA_Value231 = !(!LUA_Value229);
                if (LUA_Value231)
                {
                  int LUA_Value230;
                  if (__builtin_expect((v2->tt_ == (3 | (0 << 4))) != 0, 1))
                  {
                    (void) 0;
                    *(&i2) = v2->value_.i;
                    LUA_Value230 = 1;
                  }
                  else
                  {
                    LUA_Value230 = LUA_VM_ToIntegerNs(v2, &i2, F2Ieq);
                  }
                  LUA_Value231 = !(!LUA_Value230);
                }
                if (LUA_Value231)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) | ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_BXOR:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                LUA_IntegerTypeDef i1;
                LUA_IntegerTypeDef i2;
                int LUA_Value232;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value232 = 1;
                }
                else
                {
                  LUA_Value232 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                int LUA_Value234 = !(!LUA_Value232);
                if (LUA_Value234)
                {
                  int LUA_Value233;
                  if (__builtin_expect((v2->tt_ == (3 | (0 << 4))) != 0, 1))
                  {
                    (void) 0;
                    *(&i2) = v2->value_.i;
                    LUA_Value233 = 1;
                  }
                  else
                  {
                    LUA_Value233 = LUA_VM_ToIntegerNs(v2, &i2, F2Ieq);
                  }
                  LUA_Value234 = !(!LUA_Value233);
                }
                if (LUA_Value234)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) i1) ^ ((LUA_UnsignedTypeDef) i2));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_SHL:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                LUA_IntegerTypeDef i1;
                LUA_IntegerTypeDef i2;
                int LUA_Value235;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value235 = 1;
                }
                else
                {
                  LUA_Value235 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                int LUA_Value237 = !(!LUA_Value235);
                if (LUA_Value237)
                {
                  int LUA_Value236;
                  if (__builtin_expect((v2->tt_ == (3 | (0 << 4))) != 0, 1))
                  {
                    (void) 0;
                    *(&i2) = v2->value_.i;
                    LUA_Value236 = 1;
                  }
                  else
                  {
                    LUA_Value236 = LUA_VM_ToIntegerNs(v2, &i2, F2Ieq);
                  }
                  LUA_Value237 = !(!LUA_Value236);
                }
                if (LUA_Value237)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = LUA_VM_Shiftl(i1, i2);
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_SHR:
              ;
            {
              {
                (void) 0;
                LUA_TValueTypeDef *v1 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                (void) 0;
                LUA_TValueTypeDef *v2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                LUA_IntegerTypeDef i1;
                LUA_IntegerTypeDef i2;
                int LUA_Value238;
                if (__builtin_expect((v1->tt_ == (3 | (0 << 4))) != 0, 1))
                {
                  (void) 0;
                  *(&i1) = v1->value_.i;
                  LUA_Value238 = 1;
                }
                else
                {
                  LUA_Value238 = LUA_VM_ToIntegerNs(v1, &i1, F2Ieq);
                }
                int LUA_Value240 = !(!LUA_Value238);
                if (LUA_Value240)
                {
                  int LUA_Value239;
                  if (__builtin_expect((v2->tt_ == (3 | (0 << 4))) != 0, 1))
                  {
                    (void) 0;
                    *(&i2) = v2->value_.i;
                    LUA_Value239 = 1;
                  }
                  else
                  {
                    LUA_Value239 = LUA_VM_ToIntegerNs(v2, &i2, F2Ieq);
                  }
                  LUA_Value240 = !(!LUA_Value239);
                }
                if (LUA_Value240)
                {
                  {
                    LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                    pc++;
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      io->value_.i = LUA_VM_Shiftl(i1, (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) i2)));
                      io->tt_ = 3 | (0 << 4);
                    }
                    ;
                  }
                }
              }
              ;
              break;
            }

            case OP_MMBIN:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_InstructionTypeDef pi = *(pc - 2);
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              LUA_TMSTypeDef tm = (LUA_TMSTypeDef) ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_StkIdTypeDef result = base + ((int) ((pi >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status241 = LUA_TM_TrybinTM(L, &ra->val, rb, result, tm);
              if (LUA_Status241 != 0)
              {
                if (LUA_Status241 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status241;
              }
              0;
              trap = ci->u.l.trap;
              break;
            }

            case OP_MMBINI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_InstructionTypeDef pi = *(pc - 2);
              (void) 0;
              int imm = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
              (void) 0;
              LUA_TMSTypeDef tm = (LUA_TMSTypeDef) ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int flip = (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0));
              LUA_StkIdTypeDef result = base + ((int) ((pi >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status242 = LUA_TM_TrybiniTM(L, &ra->val, imm, flip, result, tm);
              if (LUA_Status242 != 0)
              {
                if (LUA_Status242 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status242;
              }
              0;
              trap = ci->u.l.trap;
              break;
            }

            case OP_MMBINK:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_InstructionTypeDef pi = *(pc - 2);
              (void) 0;
              LUA_TValueTypeDef *imm = k + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TMSTypeDef tm = (LUA_TMSTypeDef) ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int flip = (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0));
              LUA_StkIdTypeDef result = base + ((int) ((pi >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status243 = LUA_TM_TrybinassocTM(L, &ra->val, imm, flip, result, tm);
              if (LUA_Status243 != 0)
              {
                if (LUA_Status243 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status243;
              }
              0;
              trap = ci->u.l.trap;
              break;
            }

            case OP_UNM:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              LUA_NumberTypeDef nb;
              if (rb->tt_ == (3 | (0 << 4)))
              {
                {
                  (void) 0;
                  LUA_IntegerTypeDef ib = rb->value_.i;
                  {
                    LUA_TValueTypeDef *io = &ra->val;
                    io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) ib));
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                }
              }
              else
              {
                int LUA_Value245;
                if (rb->tt_ == (3 | (1 << 4)))
                {
                  (void) 0;
                  nb = rb->value_.n;
                  LUA_Value245 = 1;
                }
                else
                {
                  int LUA_Value244;
                  if (rb->tt_ == (3 | (0 << 4)))
                  {
                    (void) 0;
                    nb = (LUA_NumberTypeDef) rb->value_.i;
                    LUA_Value244 = 1;
                  }
                  else
                  {
                    LUA_Value244 = 0;
                  }
                  LUA_Value245 = LUA_Value244;
                }
                if (LUA_Value245)
                {
                  {
                    {
                      LUA_TValueTypeDef *io = &ra->val;
                      (void) L;
                      io->value_.n = -nb;
                      io->tt_ = 3 | (1 << 4);
                    }
                    ;
                  }
                }
                else
                {
                  ci->u.l.savedpc = pc;
                  L->top.p = ci->top.p;
                  LUA_StatusTypeDef LUA_Status246 = LUA_TM_TrybinTM(L, rb, rb, ra, TM_UNM);
                  if (LUA_Status246 != 0)
                  {
                    if (LUA_Status246 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status246;
                  }
                  0;
                  trap = ci->u.l.trap;
                }
              }
              break;
            }

            case OP_BNOT:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              LUA_IntegerTypeDef ib;
              int LUA_Value247;
              if (__builtin_expect((rb->tt_ == (3 | (0 << 4))) != 0, 1))
              {
                (void) 0;
                *(&ib) = rb->value_.i;
                LUA_Value247 = 1;
              }
              else
              {
                LUA_Value247 = LUA_VM_ToIntegerNs(rb, &ib, F2Ieq);
              }
              if (LUA_Value247)
              {
                {
                  {
                    LUA_TValueTypeDef *io = &ra->val;
                    io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) (~((LUA_UnsignedTypeDef) 0))) ^ ((LUA_UnsignedTypeDef) ib));
                    io->tt_ = 3 | (0 << 4);
                  }
                  ;
                }
              }
              else
              {
                ci->u.l.savedpc = pc;
                L->top.p = ci->top.p;
                LUA_StatusTypeDef LUA_Status248 = LUA_TM_TrybinTM(L, rb, rb, ra, TM_BNOT);
                if (LUA_Status248 != 0)
                {
                  if (LUA_Status248 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status248;
                }
                0;
                trap = ci->u.l.trap;
              }
              break;
            }

            case OP_NOT:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((rb->tt_ == (1 | (0 << 4))) || ((rb->tt_ & 0x0F) == 0))
              {
                (&ra->val)->tt_ = 1 | (1 << 4);
              }
              else
              {
                (&ra->val)->tt_ = 1 | (0 << 4);
              }
              break;
            }

            case OP_LEN:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              (void) 0;
              LUA_StatusTypeDef LUA_Status249 = LUA_VM_ObjLen(L, ra, &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val);
              if (LUA_Status249 != 0)
              {
                if (LUA_Status249 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status249;
              }
              0;
              trap = ci->u.l.trap;
              break;
            }

            case OP_CONCAT:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int n = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              L->top.p = ra + n;
              ci->u.l.savedpc = pc;
              LUA_StatusTypeDef LUA_Status250 = LUA_VM_Concat(L, n);
              if (LUA_Status250 != 0)
              {
                if (LUA_Status250 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status250;
              }
              0;
              trap = ci->u.l.trap;
              {
                {
                  if (L->l_G->GCdebt <= 0)
                  {
                    {
                      ci->u.l.savedpc = pc;
                      L->top.p = L->top.p;
                      LUA_StatusTypeDef LUA_Status251 = LUA_GC_Step(L);
                      if (LUA_Status251 != 0)
                      {
                        if (LUA_Status251 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status251;
                      }
                      trap = ci->u.l.trap;
                    }
                  }
                  ;
                  (void) 0;
                }
                ;
                {
                  (void) 0;
                  (void) 0;
                }
                ;
              }
              ;
              break;
            }

            case OP_CLOSE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StkIdTypeDef LUA_Value252;
              LUA_StatusTypeDef LUA_Status253 = LUA_FUNC_Close(&LUA_Value252, L, ra, 0, 1);
              if (LUA_Status253 != 0)
              {
                if (LUA_Status253 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status253;
              }
              LUA_Value252;
              trap = ci->u.l.trap;
              break;
            }

            case OP_TBC:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status254 = LUA_FUNC_NewTbcupval(L, ra);
              if (LUA_Status254 != 0)
              {
                if (LUA_Status254 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status254;
              }
              break;
            }

            case OP_JMP:
              ;
            {
              {
                (void) 0;
                pc += (((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 0;
                trap = ci->u.l.trap;
              }
              ;
              break;
            }

            case OP_EQ:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int cond;
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              int LUA_Value255;
              LUA_StatusTypeDef LUA_Status256 = LUA_VM_EqualObj(&LUA_Value255, L, &ra->val, rb);
              if (LUA_Status256 != 0)
              {
                if (LUA_Status256 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status256;
              }
              cond = LUA_Value255;
              trap = ci->u.l.trap;
              if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
              {
                pc++;
              }
              else
              {
                {
                  LUA_InstructionTypeDef ni = *pc;
                  {
                    (void) 0;
                    pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                    trap = ci->u.l.trap;
                  }
                  ;
                }
              }
              ;
              ;
              break;
            }

            case OP_LT:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                if ((ra->tt_ == (3 | (0 << 4))) && (rb->tt_ == (3 | (0 << 4))))
                {
                  {
                    (void) 0;
                    LUA_IntegerTypeDef ia = ra->value_.i;
                    (void) 0;
                    LUA_IntegerTypeDef ib = rb->value_.i;
                    cond = ia < ib;
                  }
                }
                else
                {
                  if (((ra->tt_ & 0x0F) == 3) && ((rb->tt_ & 0x0F) == 3))
                  {
                    cond = LUA_PRIVATE_VM_LTnum(ra, rb);
                  }
                  else
                  {
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    int LUA_Value257;
                    LUA_StatusTypeDef LUA_Status258 = LUA_PRIVATE_VM_Lessthanothers(&LUA_Value257, L, ra, rb);
                    if (LUA_Status258 != 0)
                    {
                      if (LUA_Status258 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status258;
                    }
                    cond = LUA_Value257;
                    trap = ci->u.l.trap;
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_LE:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                if ((ra->tt_ == (3 | (0 << 4))) && (rb->tt_ == (3 | (0 << 4))))
                {
                  {
                    (void) 0;
                    LUA_IntegerTypeDef ia = ra->value_.i;
                    (void) 0;
                    LUA_IntegerTypeDef ib = rb->value_.i;
                    cond = ia <= ib;
                  }
                }
                else
                {
                  if (((ra->tt_ & 0x0F) == 3) && ((rb->tt_ & 0x0F) == 3))
                  {
                    cond = LUA_PRIVATE_VM_LEnum(ra, rb);
                  }
                  else
                  {
                    ci->u.l.savedpc = pc;
                    L->top.p = ci->top.p;
                    int LUA_Value259;
                    LUA_StatusTypeDef LUA_Status260 = LUA_PRIVATE_VM_Lessequalothers(&LUA_Value259, L, ra, rb);
                    if (LUA_Status260 != 0)
                    {
                      if (LUA_Status260 == LUA_CONTROL_DISPATCH)
                      {
                        ci = L->ci;
                        goto startfunc;
                      }
                      L->VMDispatchEnabled = LUA_PreviousDispatch;
                      return LUA_Status260;
                    }
                    cond = LUA_Value259;
                    trap = ci->u.l.trap;
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_EQK:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = k + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int LUA_Value261;
              LUA_StatusTypeDef LUA_Status262 = LUA_VM_EqualObj(&LUA_Value261, 0, &ra->val, rb);
              if (LUA_Status262 != 0)
              {
                if (LUA_Status262 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status262;
              }
              int cond = LUA_Value261;
              if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
              {
                pc++;
              }
              else
              {
                {
                  LUA_InstructionTypeDef ni = *pc;
                  {
                    (void) 0;
                    pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                    trap = ci->u.l.trap;
                  }
                  ;
                }
              }
              ;
              ;
              break;
            }

            case OP_EQI:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int cond;
              (void) 0;
              int im = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
              if ((&ra->val)->tt_ == (3 | (0 << 4)))
              {
                (void) 0;
                cond = (&ra->val)->value_.i == im;
              }
              else
              {
                if ((&ra->val)->tt_ == (3 | (1 << 4)))
                {
                  (void) 0;
                  cond = (&ra->val)->value_.n == ((LUA_NumberTypeDef) im);
                }
                else
                {
                  cond = 0;
                }
              }
              if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
              {
                pc++;
              }
              else
              {
                {
                  LUA_InstructionTypeDef ni = *pc;
                  {
                    (void) 0;
                    pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                    trap = ci->u.l.trap;
                  }
                  ;
                }
              }
              ;
              ;
              break;
            }

            case OP_LTI:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                int im = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
                if (ra->tt_ == (3 | (0 << 4)))
                {
                  (void) 0;
                  cond = ra->value_.i < im;
                }
                else
                {
                  if (ra->tt_ == (3 | (1 << 4)))
                  {
                    {
                      (void) 0;
                      LUA_NumberTypeDef fa = ra->value_.n;
                      LUA_NumberTypeDef fim = (LUA_NumberTypeDef) im;
                      cond = fa < fim;
                    }
                  }
                  else
                  {
                    {
                      (void) 0;
                      int isf = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
                      ci->u.l.savedpc = pc;
                      L->top.p = ci->top.p;
                      int LUA_Value263;
                      LUA_StatusTypeDef LUA_Status264 = LUA_TM_CallOrderiTM(&LUA_Value263, L, ra, im, 0, isf, TM_LT);
                      if (LUA_Status264 != 0)
                      {
                        if (LUA_Status264 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status264;
                      }
                      cond = LUA_Value263;
                      trap = ci->u.l.trap;
                    }
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_LEI:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                int im = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
                if (ra->tt_ == (3 | (0 << 4)))
                {
                  (void) 0;
                  cond = ra->value_.i <= im;
                }
                else
                {
                  if (ra->tt_ == (3 | (1 << 4)))
                  {
                    {
                      (void) 0;
                      LUA_NumberTypeDef fa = ra->value_.n;
                      LUA_NumberTypeDef fim = (LUA_NumberTypeDef) im;
                      cond = fa <= fim;
                    }
                  }
                  else
                  {
                    {
                      (void) 0;
                      int isf = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
                      ci->u.l.savedpc = pc;
                      L->top.p = ci->top.p;
                      int LUA_Value265;
                      LUA_StatusTypeDef LUA_Status266 = LUA_TM_CallOrderiTM(&LUA_Value265, L, ra, im, 0, isf, TM_LE);
                      if (LUA_Status266 != 0)
                      {
                        if (LUA_Status266 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status266;
                      }
                      cond = LUA_Value265;
                      trap = ci->u.l.trap;
                    }
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_GTI:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                int im = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
                if (ra->tt_ == (3 | (0 << 4)))
                {
                  (void) 0;
                  cond = ra->value_.i > im;
                }
                else
                {
                  if (ra->tt_ == (3 | (1 << 4)))
                  {
                    {
                      (void) 0;
                      LUA_NumberTypeDef fa = ra->value_.n;
                      LUA_NumberTypeDef fim = (LUA_NumberTypeDef) im;
                      cond = fa > fim;
                    }
                  }
                  else
                  {
                    {
                      (void) 0;
                      int isf = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
                      ci->u.l.savedpc = pc;
                      L->top.p = ci->top.p;
                      int LUA_Value267;
                      LUA_StatusTypeDef LUA_Status268 = LUA_TM_CallOrderiTM(&LUA_Value267, L, ra, im, 1, isf, TM_LT);
                      if (LUA_Status268 != 0)
                      {
                        if (LUA_Status268 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status268;
                      }
                      cond = LUA_Value267;
                      trap = ci->u.l.trap;
                    }
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_GEI:
              ;
            {
              {
                LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                int cond;
                (void) 0;
                int im = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
                if (ra->tt_ == (3 | (0 << 4)))
                {
                  (void) 0;
                  cond = ra->value_.i >= im;
                }
                else
                {
                  if (ra->tt_ == (3 | (1 << 4)))
                  {
                    {
                      (void) 0;
                      LUA_NumberTypeDef fa = ra->value_.n;
                      LUA_NumberTypeDef fim = (LUA_NumberTypeDef) im;
                      cond = fa >= fim;
                    }
                  }
                  else
                  {
                    {
                      (void) 0;
                      int isf = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
                      ci->u.l.savedpc = pc;
                      L->top.p = ci->top.p;
                      int LUA_Value269;
                      LUA_StatusTypeDef LUA_Status270 = LUA_TM_CallOrderiTM(&LUA_Value269, L, ra, im, 1, isf, TM_LE);
                      if (LUA_Status270 != 0)
                      {
                        if (LUA_Status270 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status270;
                      }
                      cond = LUA_Value269;
                      trap = ci->u.l.trap;
                    }
                  }
                }
                if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
                {
                  pc++;
                }
                else
                {
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                }
                ;
                ;
              }
              ;
              break;
            }

            case OP_TEST:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              int cond = !(((&ra->val)->tt_ == (1 | (0 << 4))) || (((&ra->val)->tt_ & 0x0F) == 0));
              if (cond != ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
              {
                pc++;
              }
              else
              {
                {
                  LUA_InstructionTypeDef ni = *pc;
                  {
                    (void) 0;
                    pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                    trap = ci->u.l.trap;
                  }
                  ;
                }
              }
              ;
              ;
              break;
            }

            case OP_TESTSET:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rb = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if (((rb->tt_ == (1 | (0 << 4))) || ((rb->tt_ & 0x0F) == 0)) == ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))))
              {
                pc++;
              }
              else
              {
                {
                  {
                    LUA_TValueTypeDef *io1 = &ra->val;
                    const LUA_TValueTypeDef *io2 = rb;
                    io1->value_ = io2->value_;
                    io1->tt_ = io2->tt_;
                    (void) L;
                    (void) 0;
                    (void) 0;
                  }
                  ;
                  {
                    LUA_InstructionTypeDef ni = *pc;
                    {
                      (void) 0;
                      pc += (((int) ((ni >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
                      trap = ci->u.l.trap;
                    }
                    ;
                  }
                  ;
                }
              }
              break;
            }

            case OP_CALL:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_CallInfoTypeDef *newci;
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              (void) 0;
              int nresults = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - 1;
              if (b != 0)
              {
                L->top.p = ra + b;
              }
              ci->u.l.savedpc = pc;
              newci = LUA_PRIVATE_VM_Fastluacall(L, ra, nresults);
              if (newci == 0)
              {
                LUA_CallInfoTypeDef *LUA_Value271;
                LUA_StatusTypeDef LUA_Status272 = LUA_DO_PreCall(&LUA_Value271, L, ra, nresults);
                if (LUA_Status272 != 0)
                {
                  if (LUA_Status272 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status272;
                }
                newci = LUA_Value271;
              }
              if (newci == 0)
              {
                trap = ci->u.l.trap;
              }
              else
              {
                {
                  ci = newci;
                  goto startfunc;
                }
              }
              break;
            }

            case OP_TAILCALL:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              int n;
              (void) 0;
              int nparams1 = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              int delta = (nparams1) ? (ci->u.l.nextraargs + nparams1) : (0);
              if (b != 0)
              {
                L->top.p = ra + b;
              }
              else
              {
                b = (int) (L->top.p - ra);
              }
              ci->u.l.savedpc = pc;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                {
                  LUA_StatusTypeDef LUA_Status273 = LUA_FUNC_CloseUpval(L, base);
                  if (LUA_Status273 != 0)
                  {
                    if (LUA_Status273 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status273;
                  }
                  (void) 0;
                  (void) 0;
                }
              }
              int LUA_Value274;
              LUA_StatusTypeDef LUA_Status275 = LUA_DO_PretailCall(&LUA_Value274, L, ci, ra, b, delta);
              if (LUA_Status275 != 0)
              {
                if (LUA_Status275 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status275;
              }
              if ((n = LUA_Value274) < 0)
              {
                goto startfunc;
              }
              else
              {
                {
                  ci->func.p -= delta;
                  LUA_StatusTypeDef LUA_Status276 = LUA_DO_PosCall(L, ci, n);
                  if (LUA_Status276 != 0)
                  {
                    if (LUA_Status276 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status276;
                  }
                  trap = ci->u.l.trap;
                  goto ret;
                }
              }
            }

            case OP_RETURN:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int n = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - 1;
              (void) 0;
              int nparams1 = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              if (n < 0)
              {
                n = (int) (L->top.p - ra);
              }
              ci->u.l.savedpc = pc;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                {
                  ci->u2.nres = n;
                  if (L->top.p < ci->top.p)
                  {
                    L->top.p = ci->top.p;
                  }
                  LUA_StkIdTypeDef LUA_Value277;
                  LUA_StatusTypeDef LUA_Status278 = LUA_FUNC_Close(&LUA_Value277, L, base, 5 + 1, 1);
                  if (LUA_Status278 != 0)
                  {
                    if (LUA_Status278 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status278;
                  }
                  LUA_Value277;
                  trap = ci->u.l.trap;
                  {
                    if (__builtin_expect(trap != 0, 0))
                    {
                      {
                        base = ci->func.p + 1;
                        ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      }
                    }
                  }
                  ;
                }
              }
              if (nparams1)
              {
                ci->func.p -= ci->u.l.nextraargs + nparams1;
              }
              L->top.p = ra + n;
              LUA_StatusTypeDef LUA_Status279 = LUA_DO_PosCall(L, ci, n);
              if (LUA_Status279 != 0)
              {
                if (LUA_Status279 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status279;
              }
              trap = ci->u.l.trap;
              goto ret;
            }

            case OP_RETURN0:
              ;
            {
              if (__builtin_expect(L->hookmask != 0, 0))
              {
                {
                  LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                  L->top.p = ra;
                  ci->u.l.savedpc = pc;
                  LUA_StatusTypeDef LUA_Status280 = LUA_DO_PosCall(L, ci, 0);
                  if (LUA_Status280 != 0)
                  {
                    if (LUA_Status280 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status280;
                  }
                  trap = 1;
                }
              }
              else
              {
                {
                  int nres = ((int) (ci->callstatus & 0xffu)) - 1;
                  L->ci = ci->previous;
                  L->top.p = base - 1;
                  {
                    while (1)
                    {
                      if (!__builtin_expect((nres > 0) != 0, 0))
                        break;
                      (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
                      LUA_Continue281:
                      {
                        nres--;
                      }

                    }

                  }
                }
              }
              goto ret;
            }

            case OP_RETURN1:
              ;
            {
              if (__builtin_expect(L->hookmask != 0, 0))
              {
                {
                  LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                  L->top.p = ra + 1;
                  ci->u.l.savedpc = pc;
                  LUA_StatusTypeDef LUA_Status282 = LUA_DO_PosCall(L, ci, 1);
                  if (LUA_Status282 != 0)
                  {
                    if (LUA_Status282 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status282;
                  }
                  trap = 1;
                }
              }
              else
              {
                {
                  int nres = ((int) (ci->callstatus & 0xffu)) - 1;
                  L->ci = ci->previous;
                  if (nres == 0)
                  {
                    L->top.p = base - 1;
                  }
                  else
                  {
                    {
                      LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      {
                        LUA_TValueTypeDef *io1 = &(base - 1)->val;
                        const LUA_TValueTypeDef *io2 = &ra->val;
                        io1->value_ = io2->value_;
                        io1->tt_ = io2->tt_;
                        (void) L;
                        (void) 0;
                        (void) 0;
                      }
                      ;
                      L->top.p = base;
                      {
                        while (1)
                        {
                          if (!__builtin_expect((nres > 1) != 0, 0))
                            break;
                          (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
                          LUA_Continue283:
                          {
                            nres--;
                          }

                        }

                      }
                    }
                  }
                }
              }
              ret:
              {
                if (ci->callstatus & (((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1))
                {
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return 0;
                }
                else
                {
                  {
                    ci = ci->previous;
                    if (ci->callstatus & ((((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1))
                    {
                      {
                        ci->callstatus &= ~((((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1);
                        LUA_InstructionTypeDef previous = *(ci->u.l.savedpc - 1);
                        LUA_OpCodeTypeDef operation = (LUA_OpCodeTypeDef) ((previous >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
                        if (((operation >= OP_GETTABUP) && (operation <= OP_GETFIELD)) || (operation == OP_SELF))
                        {
                          {
                            LUA_StkIdTypeDef destination = (ci->func.p + 1) + ((int) ((previous >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                            {
                              LUA_TValueTypeDef *io1 = &destination->val;
                              const LUA_TValueTypeDef *io2 = &(--L->top.p)->val;
                              io1->value_ = io2->value_;
                              io1->tt_ = io2->tt_;
                              (void) L;
                              (void) 0;
                              (void) 0;
                            }
                            ;
                          }
                        }
                        else
                        {
                          LUA_StatusTypeDef LUA_Status284 = LUA_VM_FinIsHOp(L);
                          if (LUA_Status284 != 0)
                          {
                            if (LUA_Status284 == LUA_CONTROL_DISPATCH)
                            {
                              ci = L->ci;
                              goto startfunc;
                            }
                            L->VMDispatchEnabled = LUA_PreviousDispatch;
                            return LUA_Status284;
                          }
                        }
                        trap = L->hookmask;
                      }
                    }
                    goto returning;
                  }
                }
              }

            }

            case OP_FORLOOP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((&(ra + 1)->val)->tt_ == (3 | (0 << 4)))
              {
                {
                  (void) 0;
                  LUA_UnsignedTypeDef count = (LUA_UnsignedTypeDef) (&ra->val)->value_.i;
                  if (count > 0)
                  {
                    {
                      (void) 0;
                      LUA_IntegerTypeDef step = (&(ra + 1)->val)->value_.i;
                      (void) 0;
                      LUA_IntegerTypeDef idx = (&(ra + 2)->val)->value_.i;
                      {
                        LUA_TValueTypeDef *io = &ra->val;
                        (void) 0;
                        io->value_.i = (LUA_IntegerTypeDef) (count - 1);
                      }
                      ;
                      idx = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) idx) + ((LUA_UnsignedTypeDef) step));
                      {
                        LUA_TValueTypeDef *io = &(ra + 2)->val;
                        (void) 0;
                        io->value_.i = idx;
                      }
                      ;
                      (void) 0;
                      pc -= (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
                    }
                  }
                }
              }
              else
              {
                if (LUA_PRIVATE_VM_Floatforloop(L, ra))
                {
                  (void) 0;
                  pc -= (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
                }
              }
              trap = ci->u.l.trap;
              break;
            }

            case OP_FORPREP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              int LUA_Value285;
              LUA_StatusTypeDef LUA_Status286 = LUA_PRIVATE_VM_Forprep(&LUA_Value285, L, ra);
              if (LUA_Status286 != 0)
              {
                if (LUA_Status286 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status286;
              }
              if (LUA_Value285)
              {
                (void) 0;
                pc += ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) + 1;
              }
              break;
            }

            case OP_TFORPREP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_TValueTypeDef temp;
              {
                LUA_TValueTypeDef *io1 = &temp;
                const LUA_TValueTypeDef *io2 = &(ra + 3)->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              {
                LUA_TValueTypeDef *io1 = &(ra + 3)->val;
                const LUA_TValueTypeDef *io2 = &(ra + 2)->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              {
                LUA_TValueTypeDef *io1 = &(ra + 2)->val;
                const LUA_TValueTypeDef *io2 = &temp;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              ;
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status287 = LUA_FUNC_NewTbcupval(L, ra + 2);
              if (LUA_Status287 != 0)
              {
                if (LUA_Status287 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status287;
              }
              (void) 0;
              pc += (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
              i = *(pc++);
              (void) 0;
              goto l_tforcall;
            }

            case OP_TFORCALL:
              ;
            {
              l_tforcall:
              {
                {
                  LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                  {
                    LUA_TValueTypeDef *io1 = &(ra + 5)->val;
                    const LUA_TValueTypeDef *io2 = &(ra + 3)->val;
                    io1->value_ = io2->value_;
                    io1->tt_ = io2->tt_;
                    (void) L;
                    (void) 0;
                    (void) 0;
                  }
                  ;
                  {
                    LUA_TValueTypeDef *io1 = &(ra + 4)->val;
                    const LUA_TValueTypeDef *io2 = &(ra + 1)->val;
                    io1->value_ = io2->value_;
                    io1->tt_ = io2->tt_;
                    (void) L;
                    (void) 0;
                    (void) 0;
                  }
                  ;
                  {
                    LUA_TValueTypeDef *io1 = &(ra + 3)->val;
                    const LUA_TValueTypeDef *io2 = &ra->val;
                    io1->value_ = io2->value_;
                    io1->tt_ = io2->tt_;
                    (void) L;
                    (void) 0;
                    (void) 0;
                  }
                  ;
                  L->top.p = (ra + 3) + 3;
                  ci->u.l.savedpc = pc;
                  (void) 0;
                  LUA_StatusTypeDef LUA_Status288 = LUA_DO_Call(L, ra + 3, (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                  if (LUA_Status288 != 0)
                  {
                    if (LUA_Status288 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status288;
                  }
                  0;
                  trap = ci->u.l.trap;
                  {
                    if (__builtin_expect(trap != 0, 0))
                    {
                      {
                        base = ci->func.p + 1;
                        ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                      }
                    }
                  }
                  ;
                  i = *(pc++);
                  (void) 0;
                  goto l_tforloop;
                }
              }

            }

            case OP_TFORLOOP:
              ;
            {
              l_tforloop:
              {
                {
                  LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
                  if (!(((&(ra + 3)->val)->tt_ & 0x0F) == 0))
                  {
                    (void) 0;
                    pc -= (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
                  }
                  break;
                }
              }

            }

            case OP_SETLIST:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              unsigned n = (unsigned int) ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 6)) << 0)));
              (void) 0;
              unsigned last = (unsigned int) ((int) ((i >> ((((0 + 7) + 8) + 1) + 6)) & ((~((~((LUA_InstructionTypeDef) 0)) << 10)) << 0)));
              (void) 0;
              (void) 0;
              LUA_TableTypeDef *h = (LUA_TableTypeDef *) (&ra->val)->value_.gc;
              if (n == 0)
              {
                n = ((unsigned int) (L->top.p - ra)) - 1;
              }
              else
              {
                L->top.p = ci->top.p;
              }
              last += n;
              if ((int) (i & (1u << ((0 + 7) + 8))))
              {
                {
                  (void) 0;
                  last += ((unsigned int) ((int) (((*pc) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)))) * (((1 << 10) - 1) + 1);
                  pc++;
                }
              }
              if (last > h->asize)
              {
                {
                  (void) 0;
                  LUA_StatusTypeDef LUA_Status289 = LUA_TABLE_ReSizeArray(L, h, last);
                  if (LUA_Status289 != 0)
                  {
                    if (LUA_Status289 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status289;
                  }
                }
              }
              {
                while (1)
                {
                  if (!(n > 0))
                    break;
                  {
                    LUA_TValueTypeDef *val = &(ra + n)->val;
                    *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + (last - 1)) = val->tt_;
                    *((h->array - 1) - (last - 1)) = val->value_;
                    last--;
                    if (val->tt_ & (1 << 6))
                    {
                      (void) 0;
                      int LUA_Value291 = !(!(((LUA_GCObjectTypeDef *) h)->marked & (1 << 5)));
                      if (LUA_Value291)
                      {
                        (void) 0;
                        LUA_Value291 = !(!(val->value_.gc->marked & ((1 << 3) | (1 << 4))));
                      }
                      if (LUA_Value291)
                      {
                        (void) 0;
                        LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) h);
                      }
                      else
                      {
                        (void) 0;
                      }
                      (void) 0;
                    }
                    else
                    {
                      (void) 0;
                    }
                    (void) 0;
                  }
                  LUA_Continue290:
                  {
                    n--;
                  }

                }

              }
              break;
            }

            case OP_CLOSURE:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_ProtoTypeDef *p = cl->p->p[(int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))];
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status292 = LUA_PRIVATE_VM_Pushclosure(L, p, cl->upvals, base, ra);
              if (LUA_Status292 != 0)
              {
                if (LUA_Status292 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status292;
              }
              {
                {
                  if (L->l_G->GCdebt <= 0)
                  {
                    {
                      ci->u.l.savedpc = pc;
                      L->top.p = ra + 1;
                      LUA_StatusTypeDef LUA_Status293 = LUA_GC_Step(L);
                      if (LUA_Status293 != 0)
                      {
                        if (LUA_Status293 == LUA_CONTROL_DISPATCH)
                        {
                          ci = L->ci;
                          goto startfunc;
                        }
                        L->VMDispatchEnabled = LUA_PreviousDispatch;
                        return LUA_Status293;
                      }
                      trap = ci->u.l.trap;
                    }
                  }
                  ;
                  (void) 0;
                }
                ;
                {
                  (void) 0;
                  (void) 0;
                }
                ;
              }
              ;
              break;
            }

            case OP_VARARG:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              int n = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - 1;
              int LUA_Value294;
              if ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0)))
              {
                (void) 0;
                LUA_Value294 = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              }
              else
              {
                LUA_Value294 = -1;
              }
              int vatab = LUA_Value294;
              ci->u.l.savedpc = pc;
              L->top.p = ci->top.p;
              LUA_StatusTypeDef LUA_Status295 = LUA_TM_GetVarargs(L, ci, ra, n, vatab);
              if (LUA_Status295 != 0)
              {
                if (LUA_Status295 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status295;
              }
              0;
              trap = ci->u.l.trap;
              break;
            }

            case OP_GETVARG:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              (void) 0;
              LUA_TValueTypeDef *rc = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              LUA_TM_GetVararg(ci, ra, rc);
              break;
            }

            case OP_ERRNNIL:
              ;
            {
              LUA_TValueTypeDef *ra = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if (!((ra->tt_ & 0x0F) == 0))
              {
                ci->u.l.savedpc = pc;
                L->top.p = ci->top.p;
                (void) 0;
                LUA_StatusTypeDef LUA_Status296 = LUA_DEBUG_ErrnNil(L, cl, (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0)));
                if (LUA_Status296 != 0)
                {
                  if (LUA_Status296 == LUA_CONTROL_DISPATCH)
                  {
                    ci = L->ci;
                    goto startfunc;
                  }
                  L->VMDispatchEnabled = LUA_PreviousDispatch;
                  return LUA_Status296;
                }
              }
              break;
            }

            case OP_VARARGPREP:
              ;
            {
              ci->u.l.savedpc = pc;
              LUA_StatusTypeDef LUA_Status297 = LUA_TM_Adjustvarargs(L, ci, cl->p);
              if (LUA_Status297 != 0)
              {
                if (LUA_Status297 == LUA_CONTROL_DISPATCH)
                {
                  ci = L->ci;
                  goto startfunc;
                }
                L->VMDispatchEnabled = LUA_PreviousDispatch;
                return LUA_Status297;
              }
              0;
              trap = ci->u.l.trap;
              if (__builtin_expect(trap != 0, 0))
              {
                {
                  LUA_StatusTypeDef LUA_Status298 = LUA_DO_HookCall(L, ci);
                  if (LUA_Status298 != 0)
                  {
                    if (LUA_Status298 == LUA_CONTROL_DISPATCH)
                    {
                      ci = L->ci;
                      goto startfunc;
                    }
                    L->VMDispatchEnabled = LUA_PreviousDispatch;
                    return LUA_Status298;
                  }
                  L->oldpc = 1;
                }
              }
              base = ci->func.p + 1;
              break;
            }

            case OP_EXTRAARG:
              ;
            {
              (void) 0;
              break;
            }

          }
        }

      }
      LUA_Continue99:
      {
        ;
      }

    }

  }
  L->VMDispatchEnabled = LUA_PreviousDispatch;
  return 0;
}

