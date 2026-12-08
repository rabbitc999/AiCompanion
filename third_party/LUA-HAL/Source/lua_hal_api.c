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
const char LUA_Ident[] = "$LuaVersion: Lua 5.5.1  Copyright (C) 1994-2026 Lua.org, PUC-Rio $$LuaAuthors: R. Ierusalimschy, L. H. de Figueiredo, W. Celes $";
static LUA_TValueTypeDef *LUA_PRIVATE_API_Index2value(LUA_StateTypeDef *L, int idx)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  if (idx > 0)
  {
    {
      LUA_StkIdTypeDef o = ci->func.p + idx;
      (void) L;
      (void) 0;
      if (o >= L->top.p)
      {
        return &L->l_G->nilvalue;
      }
      else
      {
        return &o->val;
      }
    }
  }
  else
  {
    if (!(idx <= (-((2147483647 / 2) + 1000))))
    {
      {
        (void) L;
        (void) 0;
        return &(L->top.p + idx)->val;
      }
    }
    else
    {
      if (idx == (-((2147483647 / 2) + 1000)))
      {
        return &L->l_G->l_registry;
      }
      else
      {
        {
          idx = (-((2147483647 / 2) + 1000)) - idx;
          (void) L;
          (void) 0;
          if ((&ci->func.p->val)->tt_ == ((6 | (2 << 4)) | (1 << 6)))
          {
            {
              (void) 0;
              (void) 0;
              LUA_CClosureTypeDef *func = &((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->c;
              return (idx <= func->nupvalues) ? (&func->upvalue[idx - 1]) : (&L->l_G->nilvalue);
            }
          }
          else
          {
            {
              (void) L;
              (void) 0;
              return &L->l_G->nilvalue;
            }
          }
        }
      }
    }
  }
}


static LUA_StkIdTypeDef LUA_PRIVATE_API_Index2stack(LUA_StateTypeDef *L, int idx)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  if (idx > 0)
  {
    {
      LUA_StkIdTypeDef o = ci->func.p + idx;
      (void) L;
      (void) 0;
      return o;
    }
  }
  else
  {
    {
      (void) L;
      (void) 0;
      (void) L;
      (void) 0;
      return L->top.p + idx;
    }
  }
}


extern LUA_StatusTypeDef LUA_CheckStack(int *pResult, LUA_StateTypeDef *L, int n)
{
  int res;
  LUA_CallInfoTypeDef *ci;
  (void) 0;
  ci = L->ci;
  (void) L;
  (void) 0;
  if ((L->stack_last.p - L->top.p) > n)
  {
    res = 1;
  }
  else
  {
    int LUA_Value1;
    LUA_StatusTypeDef LUA_Status2 = LUA_DO_GrowStack(&LUA_Value1, L, n, 0);
    if (LUA_Status2 != 0)
    {
      return LUA_Status2;
    }
    res = LUA_Value1;
  }
  if (res && (ci->top.p < (L->top.p + n)))
  {
    ci->top.p = L->top.p + n;
  }
  (void) 0;
  *pResult = res;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_XMove(LUA_StateTypeDef *from, LUA_StateTypeDef *to, int n)
{
  int i;
  if (from == to)
  {
    return 0;
  }
  (void) 0;
  (void) from;
  (void) 0;
  (void) from;
  (void) 0;
  (void) from;
  (void) 0;
  from->top.p -= n;
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        {
          LUA_TValueTypeDef *io1 = &to->top.p->val;
          const LUA_TValueTypeDef *io2 = &(from->top.p + i)->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) to;
          (void) 0;
          (void) 0;
        }
        ;
        to->top.p++;
      }
      LUA_Continue3:
      {
        i++;
      }

    }

  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AtPanic(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, LUA_CFunctionTypeDef panicf)
{
  LUA_CFunctionTypeDef old;
  (void) 0;
  old = L->l_G->panic;
  L->l_G->panic = panicf;
  (void) 0;
  *pResult = old;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Version(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L)
{
  (void) L;
  *pResult = (5 * 100) + 5;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AbsIndex(int *pResult, LUA_StateTypeDef *L, int idx)
{
  *pResult = ((idx > 0) || (idx <= (-((2147483647 / 2) + 1000)))) ? (idx) : (((int) (L->top.p - L->ci->func.p)) + idx);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetTop(int *pResult, LUA_StateTypeDef *L)
{
  *pResult = (int) (L->top.p - (L->ci->func.p + 1));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetTop(LUA_StateTypeDef *L, int idx)
{
  LUA_CallInfoTypeDef *ci;
  LUA_StkIdTypeDef func;
  LUA_StkIdTypeDef newtop;
  ptrdiff_t diff;
  (void) 0;
  ci = L->ci;
  func = ci->func.p;
  if (idx >= 0)
  {
    {
      (void) L;
      (void) 0;
      diff = ((func + 1) + idx) - L->top.p;
      {
        while (1)
        {
          if (!(diff > 0))
            break;
          (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
          LUA_Continue4:
          {
            diff--;
          }

        }

      }
    }
  }
  else
  {
    {
      (void) L;
      (void) 0;
      diff = idx + 1;
    }
  }
  newtop = L->top.p + diff;
  if ((diff < 0) && (L->tbclist.p >= newtop))
  {
    {
      (void) 0;
      LUA_StkIdTypeDef LUA_Value5;
      LUA_StatusTypeDef LUA_Status6 = LUA_FUNC_Close(&LUA_Value5, L, newtop, 5 + 1, 0);
      if (LUA_Status6 != 0)
      {
        return LUA_Status6;
      }
      newtop = LUA_Value5;
    }
  }
  L->top.p = newtop;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_CloseSlot(LUA_StateTypeDef *L, int idx)
{
  LUA_StkIdTypeDef level;
  (void) 0;
  level = LUA_PRIVATE_API_Index2stack(L, idx);
  (void) L;
  (void) 0;
  LUA_StkIdTypeDef LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_FUNC_Close(&LUA_Value7, L, level, 5 + 1, 0);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  level = LUA_Value7;
  (&level->val)->tt_ = 0 | (0 << 4);
  (void) 0;
  return 0;
}


static void LUA_PRIVATE_API_Reverse(LUA_StateTypeDef *L, LUA_StkIdTypeDef from, LUA_StkIdTypeDef to)
{
  {
    while (1)
    {
      if (!(from < to))
        break;
      {
        LUA_TValueTypeDef temp;
        {
          LUA_TValueTypeDef *io1 = &temp;
          const LUA_TValueTypeDef *io2 = &from->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        {
          LUA_TValueTypeDef *io1 = &from->val;
          const LUA_TValueTypeDef *io2 = &to->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        {
          LUA_TValueTypeDef *io1 = &to->val;
          const LUA_TValueTypeDef *io2 = &temp;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
      }
      LUA_Continue9:
      {
        from++;
        to--;
      }

    }

  }
}


extern LUA_StatusTypeDef LUA_Rotate(LUA_StateTypeDef *L, int idx, int n)
{
  LUA_StkIdTypeDef p;
  LUA_StkIdTypeDef t;
  LUA_StkIdTypeDef m;
  (void) 0;
  t = L->top.p - 1;
  p = LUA_PRIVATE_API_Index2stack(L, idx);
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  m = (n >= 0) ? (t - n) : ((p - n) - 1);
  LUA_PRIVATE_API_Reverse(L, p, m);
  LUA_PRIVATE_API_Reverse(L, m + 1, t);
  LUA_PRIVATE_API_Reverse(L, p, t);
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Copy(LUA_StateTypeDef *L, int fromidx, int toidx)
{
  LUA_TValueTypeDef *fr;
  LUA_TValueTypeDef *to;
  (void) 0;
  fr = LUA_PRIVATE_API_Index2value(L, fromidx);
  to = LUA_PRIVATE_API_Index2value(L, toidx);
  (void) L;
  (void) 0;
  {
    LUA_TValueTypeDef *io1 = to;
    const LUA_TValueTypeDef *io2 = fr;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  if (toidx < (-((2147483647 / 2) + 1000)))
  {
    if (fr->tt_ & (1 << 6))
    {
      (void) 0;
      (void) 0;
      int LUA_Value10 = !(!((&((LUA_ClosureTypeDef *) (&L->ci->func.p->val)->value_.gc)->c)->marked & (1 << 5)));
      if (LUA_Value10)
      {
        (void) 0;
        LUA_Value10 = !(!(fr->value_.gc->marked & ((1 << 3) | (1 << 4))));
      }
      if (LUA_Value10)
      {
        (void) 0;
        (void) 0;
        (void) 0;
        (void) 0;
        (void) 0;
        LUA_StatusTypeDef LUA_Status11 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) (&((LUA_ClosureTypeDef *) (&L->ci->func.p->val)->value_.gc)->c), (LUA_GCObjectTypeDef *) fr->value_.gc);
        if (LUA_Status11 != 0)
        {
          return LUA_Status11;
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
  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushValue(LUA_StateTypeDef *L, int idx)
{
  (void) 0;
  {
    LUA_TValueTypeDef *io1 = &L->top.p->val;
    const LUA_TValueTypeDef *io2 = LUA_PRIVATE_API_Index2value(L, idx);
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Type(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = (o != (&L->l_G->nilvalue)) ? (o->tt_ & 0x0F) : (-1);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_TypeName(const char **pResult, LUA_StateTypeDef *L, int t)
{
  (void) L;
  (void) L;
  (void) 0;
  *pResult = luaT_typenames_[t + 1];
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsCFunction(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = (o->tt_ == (6 | (1 << 4))) || (o->tt_ == ((6 | (2 << 4)) | (1 << 6)));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsInteger(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = o->tt_ == (3 | (0 << 4));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsNumber(int *pResult, LUA_StateTypeDef *L, int idx)
{
  LUA_NumberTypeDef n;
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  int LUA_Value12;
  if (o->tt_ == (3 | (1 << 4)))
  {
    (void) 0;
    *(&n) = o->value_.n;
    LUA_Value12 = 1;
  }
  else
  {
    LUA_Value12 = LUA_VM_ToNumber(o, &n);
  }
  *pResult = LUA_Value12;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsString(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = ((o->tt_ & 0x0F) == 4) || ((o->tt_ & 0x0F) == 3);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsUserdata(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = (o->tt_ == ((7 | (0 << 4)) | (1 << 6))) || (o->tt_ == (2 | (0 << 4)));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_RawEqual(int *pResult, LUA_StateTypeDef *L, int index1, int index2)
{
  const LUA_TValueTypeDef *o1 = LUA_PRIVATE_API_Index2value(L, index1);
  const LUA_TValueTypeDef *o2 = LUA_PRIVATE_API_Index2value(L, index2);
  int LUA_Value15;
  if ((o1 != (&L->l_G->nilvalue)) && (o2 != (&L->l_G->nilvalue)))
  {
    int LUA_Value13;
    LUA_StatusTypeDef LUA_Status14 = LUA_VM_EqualObj(&LUA_Value13, 0, o1, o2);
    if (LUA_Status14 != 0)
    {
      return LUA_Status14;
    }
    LUA_Value15 = LUA_Value13;
  }
  else
  {
    LUA_Value15 = 0;
  }
  *pResult = LUA_Value15;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Arith(LUA_StateTypeDef *L, int op)
{
  (void) 0;
  if ((op != 12) && (op != 13))
  {
    (void) L;
    (void) 0;
  }
  else
  {
    {
      (void) L;
      (void) 0;
      {
        LUA_TValueTypeDef *io1 = &L->top.p->val;
        const LUA_TValueTypeDef *io2 = &(L->top.p - 1)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
    }
  }
  LUA_StatusTypeDef LUA_Status16 = LUA_OBJECT_Arith(L, op, &(L->top.p - 2)->val, &(L->top.p - 1)->val, L->top.p - 2);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  L->top.p--;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Compare(int *pResult, LUA_StateTypeDef *L, int index1, int index2, int op)
{
  const LUA_TValueTypeDef *o1;
  const LUA_TValueTypeDef *o2;
  int i = 0;
  (void) 0;
  o1 = LUA_PRIVATE_API_Index2value(L, index1);
  o2 = LUA_PRIVATE_API_Index2value(L, index2);
  if ((o1 != (&L->l_G->nilvalue)) && (o2 != (&L->l_G->nilvalue)))
  {
    {
      switch (op)
      {
        {
          case 0:
            ;
            int LUA_Value17;
            LUA_StatusTypeDef LUA_Status18 = LUA_VM_EqualObj(&LUA_Value17, L, o1, o2);
            if (LUA_Status18 != 0)
          {
            return LUA_Status18;
          }
            i = LUA_Value17;
            break;

          case 1:
            ;
            int LUA_Value19;
            LUA_StatusTypeDef LUA_Status20 = LUA_VM_Lessthan(&LUA_Value19, L, o1, o2);
            if (LUA_Status20 != 0)
          {
            return LUA_Status20;
          }
            i = LUA_Value19;
            break;

          case 2:
            ;
            int LUA_Value21;
            LUA_StatusTypeDef LUA_Status22 = LUA_VM_LessEqual(&LUA_Value21, L, o1, o2);
            if (LUA_Status22 != 0)
          {
            return LUA_Status22;
          }
            i = LUA_Value21;
            break;

          default:
            ;
            (void) L;
            (void) 0;

        }
      }

    }
  }
  (void) 0;
  *pResult = i;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_NumberToCstring(unsigned *pResult, LUA_StateTypeDef *L, int idx, char *buff)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  if ((o->tt_ & 0x0F) == 3)
  {
    {
      unsigned len = LUA_OBJECT_ToStringBuff(o, buff);
      buff[len++] = '\0';
      *pResult = len;
      return 0;
    }
  }
  else
  {
    *pResult = 0;
    return 0;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_StringToNumber(size_t *pResult, LUA_StateTypeDef *L, const char *s)
{
  size_t sz = LUA_OBJECT_Str2Num(s, &L->top.p->val);
  if (sz != 0)
  {
    L->top.p++;
    (void) L;
    (void) 0;
  }
  *pResult = sz;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToNumberX(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int idx, int *pisnum)
{
  LUA_NumberTypeDef n = 0;
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  int LUA_Value23;
  if (o->tt_ == (3 | (1 << 4)))
  {
    (void) 0;
    *(&n) = o->value_.n;
    LUA_Value23 = 1;
  }
  else
  {
    LUA_Value23 = LUA_VM_ToNumber(o, &n);
  }
  int isnum = LUA_Value23;
  if (pisnum)
  {
    *pisnum = isnum;
  }
  *pResult = n;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToIntegerX(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int idx, int *pisnum)
{
  LUA_IntegerTypeDef res = 0;
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  int LUA_Value24;
  if (__builtin_expect((o->tt_ == (3 | (0 << 4))) != 0, 1))
  {
    (void) 0;
    *(&res) = o->value_.i;
    LUA_Value24 = 1;
  }
  else
  {
    LUA_Value24 = LUA_VM_ToInteger(o, &res, F2Ieq);
  }
  int isnum = LUA_Value24;
  if (pisnum)
  {
    *pisnum = isnum;
  }
  *pResult = res;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToBoolean(int *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = !((o->tt_ == (1 | (0 << 4))) || ((o->tt_ & 0x0F) == 0));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToLString(const char **pResult, LUA_StateTypeDef *L, int idx, size_t *len)
{
  LUA_TValueTypeDef *o;
  (void) 0;
  o = LUA_PRIVATE_API_Index2value(L, idx);
  if (!((o->tt_ & 0x0F) == 4))
  {
    {
      if (!((o->tt_ & 0x0F) == 3))
      {
        {
          if (len != 0)
          {
            *len = 0;
          }
          (void) 0;
          *pResult = 0;
          return 0;
        }
      }
      LUA_StatusTypeDef LUA_Status25 = LUA_OBJECT_ToString(L, o);
      if (LUA_Status25 != 0)
      {
        return LUA_Status25;
      }
      {
        if (L->l_G->GCdebt <= 0)
        {
          {
            (void) 0;
            LUA_StatusTypeDef LUA_Status26 = LUA_GC_Step(L);
            if (LUA_Status26 != 0)
            {
              return LUA_Status26;
            }
            (void) 0;
          }
        }
        ;
        (void) 0;
      }
      ;
      o = LUA_PRIVATE_API_Index2value(L, idx);
    }
  }
  (void) 0;
  if (len != 0)
  {
    (void) 0;
    (void) 0;
    char *LUA_Value27;
    if (((LUA_TStringTypeDef *) o->value_.gc)->shrlen >= 0)
    {
      (void) 0;
      (void) 0;
      (void) (*len = (size_t) ((LUA_TStringTypeDef *) o->value_.gc)->shrlen);
      (void) 0;
      (void) 0;
      LUA_Value27 = (char *) (&((LUA_TStringTypeDef *) o->value_.gc)->contents);
    }
    else
    {
      (void) 0;
      (void) 0;
      (void) (*len = ((LUA_TStringTypeDef *) o->value_.gc)->u.lnglen);
      (void) 0;
      (void) 0;
      LUA_Value27 = ((LUA_TStringTypeDef *) o->value_.gc)->contents;
    }
    *pResult = LUA_Value27;
    return 0;
  }
  else
  {
    (void) 0;
    (void) 0;
    char *LUA_Value28;
    if (((LUA_TStringTypeDef *) o->value_.gc)->shrlen >= 0)
    {
      (void) 0;
      (void) 0;
      LUA_Value28 = (char *) (&((LUA_TStringTypeDef *) o->value_.gc)->contents);
    }
    else
    {
      (void) 0;
      (void) 0;
      LUA_Value28 = ((LUA_TStringTypeDef *) o->value_.gc)->contents;
    }
    *pResult = LUA_Value28;
    return 0;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_Rawlen(LUA_UnsignedTypeDef *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  switch (o->tt_ & 0x3F)
  {
    {
      case 4 | (0 << 4):
        ;
        (void) 0;
        (void) 0;
        *pResult = (LUA_UnsignedTypeDef) ((LUA_TStringTypeDef *) o->value_.gc)->shrlen;
        return 0;

      case 4 | (1 << 4):
        ;
        (void) 0;
        (void) 0;
        *pResult = (LUA_UnsignedTypeDef) ((LUA_TStringTypeDef *) o->value_.gc)->u.lnglen;
        return 0;

      case 7 | (0 << 4):
        ;
        (void) 0;
        (void) 0;
        *pResult = (LUA_UnsignedTypeDef) ((LUA_UdataTypeDef *) o->value_.gc)->len;
        return 0;

      case 5 | (0 << 4):
        ;
      {
        LUA_UnsignedTypeDef res;
        (void) 0;
        (void) 0;
        (void) 0;
        res = LUA_TABLE_GetN(L, (LUA_TableTypeDef *) o->value_.gc);
        (void) 0;
        *pResult = res;
        return 0;
      }

      default:
        ;
        *pResult = 0;
        return 0;

    }
  }

  return 0;
}


extern LUA_StatusTypeDef LUA_ToCFunction(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  if (o->tt_ == (6 | (1 << 4)))
  {
    (void) 0;
    *pResult = o->value_.f;
    return 0;
  }
  else
  {
    if (o->tt_ == ((6 | (2 << 4)) | (1 << 6)))
    {
      (void) 0;
      (void) 0;
      *pResult = (&((LUA_ClosureTypeDef *) o->value_.gc)->c)->f;
      return 0;
    }
    else
    {
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


inline static void *LUA_PRIVATE_API_Touserdata(const LUA_TValueTypeDef *o)
{
  switch (o->tt_ & 0x0F)
  {
    {
      case 7:
        ;
        (void) 0;
        (void) 0;
        (void) 0;
        (void) 0;
        int LUA_Value29;
        if (((LUA_UdataTypeDef *) o->value_.gc)->nuvalue == 0)
      {
        LUA_Value29 = offsetof(LUA_Udata0TypeDef, bindata);
      }
      else
      {
        (void) 0;
        (void) 0;
        LUA_Value29 = offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * ((LUA_UdataTypeDef *) o->value_.gc)->nuvalue);
      }
        return ((char *) ((LUA_UdataTypeDef *) o->value_.gc)) + LUA_Value29;

      case 2:
        ;
        (void) 0;
        return o->value_.p;

      default:
        ;
        return 0;

    }
  }

}


extern LUA_StatusTypeDef LUA_ToUserdata(void **pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  *pResult = LUA_PRIVATE_API_Touserdata(o);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToThread(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  LUA_StateTypeDef *LUA_Value30;
  if (!(o->tt_ == ((8 | (0 << 4)) | (1 << 6))))
  {
    LUA_Value30 = 0;
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value30 = (LUA_StateTypeDef *) o->value_.gc;
  }
  *pResult = LUA_Value30;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_TopOinter(const void **pResult, LUA_StateTypeDef *L, int idx)
{
  const LUA_TValueTypeDef *o = LUA_PRIVATE_API_Index2value(L, idx);
  switch (o->tt_ & 0x3F)
  {
    {
      case 6 | (1 << 4):
        ;
        (void) 0;
        *pResult = (void *) ((size_t) o->value_.f);
        return 0;

      case 7 | (0 << 4):
        ;

      case 2 | (0 << 4):
        ;
        *pResult = LUA_PRIVATE_API_Touserdata(o);
        return 0;

      default:
        ;
      {
        if (o->tt_ & (1 << 6))
        {
          (void) 0;
          *pResult = o->value_.gc;
          return 0;
        }
        else
        {
          *pResult = 0;
          return 0;
        }
      }

    }
  }

  return 0;
}


extern LUA_StatusTypeDef LUA_PushNil(LUA_StateTypeDef *L)
{
  (void) 0;
  (&L->top.p->val)->tt_ = 0 | (0 << 4);
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushNumber(LUA_StateTypeDef *L, LUA_NumberTypeDef n)
{
  (void) 0;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    io->value_.n = n;
    io->tt_ = 3 | (1 << 4);
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushInteger(LUA_StateTypeDef *L, LUA_IntegerTypeDef n)
{
  (void) 0;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    io->value_.i = n;
    io->tt_ = 3 | (0 << 4);
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushLString(const char **pResult, LUA_StateTypeDef *L, const char *s, size_t len)
{
  LUA_TStringTypeDef *ts;
  (void) 0;
  LUA_TStringTypeDef *LUA_Value35;
  if (len == 0)
  {
    LUA_TStringTypeDef *LUA_Value31;
    LUA_StatusTypeDef LUA_Status32 = LUA_STRING_New(&LUA_Value31, L, "");
    if (LUA_Status32 != 0)
    {
      return LUA_Status32;
    }
    LUA_Value35 = LUA_Value31;
  }
  else
  {
    LUA_TStringTypeDef *LUA_Value33;
    LUA_StatusTypeDef LUA_Status34 = LUA_STRING_NewLstr(&LUA_Value33, L, s, len);
    if (LUA_Status34 != 0)
    {
      return LUA_Status34;
    }
    LUA_Value35 = LUA_Value33;
  }
  ts = LUA_Value35;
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
  (void) L;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status36 = LUA_GC_Step(L);
        if (LUA_Status36 != 0)
        {
          return LUA_Status36;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = (ts->shrlen >= 0) ? ((char *) (&ts->contents)) : (ts->contents);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushExternalString(const char **pResult, LUA_StateTypeDef *L, const char *s, size_t len, LUA_AllocTypeDef falloc, void *ud)
{
  LUA_TStringTypeDef *ts;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  LUA_TStringTypeDef *LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_STRING_NewExtlstr(&LUA_Value37, L, s, len, falloc, ud);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  ts = LUA_Value37;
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
  (void) L;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status39 = LUA_GC_Step(L);
        if (LUA_Status39 != 0)
        {
          return LUA_Status39;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = (ts->shrlen >= 0) ? ((char *) (&ts->contents)) : (ts->contents);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushString(const char **pResult, LUA_StateTypeDef *L, const char *s)
{
  (void) 0;
  if (s == 0)
  {
    (&L->top.p->val)->tt_ = 0 | (0 << 4);
  }
  else
  {
    {
      LUA_TStringTypeDef *ts;
      LUA_TStringTypeDef *LUA_Value40;
      LUA_StatusTypeDef LUA_Status41 = LUA_STRING_New(&LUA_Value40, L, s);
      if (LUA_Status41 != 0)
      {
        return LUA_Status41;
      }
      ts = LUA_Value40;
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
      s = (ts->shrlen >= 0) ? ((char *) (&ts->contents)) : (ts->contents);
    }
  }
  L->top.p++;
  (void) L;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status42 = LUA_GC_Step(L);
        if (LUA_Status42 != 0)
        {
          return LUA_Status42;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = s;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushVfstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, va_list argp)
{
  const char *ret;
  (void) 0;
  const char *LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_OBJECT_PushVfstring(&LUA_Value43, L, fmt, argp);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  ret = LUA_Value43;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status45 = LUA_GC_Step(L);
        if (LUA_Status45 != 0)
        {
          return LUA_Status45;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = ret;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushFstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, ...)
{
  int LUA_VaActive = 0;
  const char *ret;
  va_list argp;
  (void) 0;
  {
    LUA_VaStart(argp, fmt);
    LUA_VaActive = 1;
    const char *LUA_Value46;
    LUA_StatusTypeDef LUA_Status47 = LUA_OBJECT_PushVfstring(&LUA_Value46, L, fmt, argp);
    if (LUA_Status47 != 0)
    {
      if (LUA_VaActive)
        va_end(argp);
      return LUA_Status47;
    }
    ret = LUA_Value46;
    LUA_VaEnd(argp);
    LUA_VaActive = 0;
    if (ret == 0)
    {
      LUA_StatusTypeDef LUA_Status48 = LUA_DO_RaiseStatus(L, 4);
      if (LUA_Status48 != 0)
      {
        if (LUA_VaActive)
          va_end(argp);
        return LUA_Status48;
      }
    }
  }
  ;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status49 = LUA_GC_Step(L);
        if (LUA_Status49 != 0)
        {
          if (LUA_VaActive)
            va_end(argp);
          return LUA_Status49;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = ret;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushCClosure(LUA_StateTypeDef *L, LUA_CFunctionTypeDef fn, int n)
{
  (void) 0;
  if (n == 0)
  {
    {
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        io->value_.f = fn;
        io->tt_ = 6 | (1 << 4);
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
    }
  }
  else
  {
    {
      int i;
      LUA_CClosureTypeDef *cl;
      (void) L;
      (void) 0;
      (void) L;
      (void) 0;
      LUA_CClosureTypeDef *LUA_Value50;
      LUA_StatusTypeDef LUA_Status51 = LUA_FUNC_NewCClosure(&LUA_Value50, L, n);
      if (LUA_Status51 != 0)
      {
        return LUA_Status51;
      }
      cl = LUA_Value50;
      cl->f = fn;
      {
        i = 0;
        while (1)
        {
          if (!(i < n))
            break;
          {
            {
              LUA_TValueTypeDef *io1 = &cl->upvalue[i];
              const LUA_TValueTypeDef *io2 = &((L->top.p - n) + i)->val;
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
            ;
            (void) 0;
          }
          LUA_Continue52:
          {
            i++;
          }

        }

      }
      L->top.p -= n;
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        LUA_CClosureTypeDef *x_ = cl;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = (6 | (2 << 4)) | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
      {
        if (L->l_G->GCdebt <= 0)
        {
          {
            (void) 0;
            LUA_StatusTypeDef LUA_Status53 = LUA_GC_Step(L);
            if (LUA_Status53 != 0)
            {
              return LUA_Status53;
            }
            (void) 0;
          }
        }
        ;
        (void) 0;
      }
      ;
    }
  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushBoolean(LUA_StateTypeDef *L, int b)
{
  (void) 0;
  if (b)
  {
    (&L->top.p->val)->tt_ = 1 | (1 << 4);
  }
  else
  {
    (&L->top.p->val)->tt_ = 1 | (0 << 4);
  }
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushLightUserdata(LUA_StateTypeDef *L, void *p)
{
  (void) 0;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    io->value_.p = p;
    io->tt_ = 2 | (0 << 4);
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_PushThread(int *pResult, LUA_StateTypeDef *L)
{
  (void) 0;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_StateTypeDef *x_ = L;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (8 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  *pResult = (&L->l_G->mainth.l) == L;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_API_Auxgetstr(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, const char *k)
{
  LUA_ByteTypeDef tag;
  LUA_TStringTypeDef *LUA_Value54;
  LUA_StatusTypeDef LUA_Status55 = LUA_STRING_New(&LUA_Value54, L, k);
  if (LUA_Status55 != 0)
  {
    return LUA_Status55;
  }
  LUA_TStringTypeDef *str = LUA_Value54;
  int LUA_Value56;
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    LUA_Value56 = 0 | (3 << 4);
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value56 = LUA_TABLE_GetStr((LUA_TableTypeDef *) t->value_.gc, str, &L->top.p->val);
  }
  tag = LUA_Value56;
  if (!((tag & 0x0F) == 0))
  {
    L->top.p++;
    (void) L;
    (void) 0;
  }
  else
  {
    {
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        LUA_TStringTypeDef *x_ = str;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
      LUA_ByteTypeDef LUA_Value57;
      LUA_StatusTypeDef LUA_Status58 = LUA_VM_FinIsHGet(&LUA_Value57, L, t, &(L->top.p - 1)->val, L->top.p - 1, tag);
      if (LUA_Status58 != 0)
      {
        return LUA_Status58;
      }
      tag = LUA_Value57;
    }
  }
  (void) 0;
  *pResult = tag & 0x0F;
  return 0;
  return 0;
}


static void LUA_PRIVATE_API_GetGlobalTable(LUA_StateTypeDef *L, LUA_TValueTypeDef *gt)
{
  (void) 0;
  (void) 0;
  LUA_TableTypeDef *registry = (LUA_TableTypeDef *) (&L->l_G->l_registry)->value_.gc;
  LUA_ByteTypeDef tag = LUA_TABLE_GetInt(registry, 2, gt);
  (void) tag;
  (void) L;
  (void) 0;
}


extern LUA_StatusTypeDef LUA_GetGlobal(int *pResult, LUA_StateTypeDef *L, const char *name)
{
  LUA_TValueTypeDef gt;
  (void) 0;
  LUA_PRIVATE_API_GetGlobalTable(L, &gt);
  int LUA_Value59;
  LUA_StatusTypeDef LUA_Status60 = LUA_PRIVATE_API_Auxgetstr(&LUA_Value59, L, &gt, name);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  *pResult = LUA_Value59;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetTable(int *pResult, LUA_StateTypeDef *L, int idx)
{
  LUA_ByteTypeDef tag;
  LUA_TValueTypeDef *t;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Index2value(L, idx);
  int LUA_Value61;
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    LUA_Value61 = 0 | (3 << 4);
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value61 = LUA_TABLE_Get((LUA_TableTypeDef *) t->value_.gc, &(L->top.p - 1)->val, &(L->top.p - 1)->val);
  }
  tag = LUA_Value61;
  if ((tag & 0x0F) == 0)
  {
    LUA_ByteTypeDef LUA_Value62;
    LUA_StatusTypeDef LUA_Status63 = LUA_VM_FinIsHGet(&LUA_Value62, L, t, &(L->top.p - 1)->val, L->top.p - 1, tag);
    if (LUA_Status63 != 0)
    {
      return LUA_Status63;
    }
    tag = LUA_Value62;
  }
  (void) 0;
  *pResult = tag & 0x0F;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetField(int *pResult, LUA_StateTypeDef *L, int idx, const char *k)
{
  (void) 0;
  int LUA_Value64;
  LUA_StatusTypeDef LUA_Status65 = LUA_PRIVATE_API_Auxgetstr(&LUA_Value64, L, LUA_PRIVATE_API_Index2value(L, idx), k);
  if (LUA_Status65 != 0)
  {
    return LUA_Status65;
  }
  *pResult = LUA_Value64;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetI(int *pResult, LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n)
{
  LUA_TValueTypeDef *t;
  LUA_ByteTypeDef tag;
  (void) 0;
  t = LUA_PRIVATE_API_Index2value(L, idx);
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    tag = 0 | (3 << 4);
  }
  else
  {
    {
      {
        (void) 0;
        (void) 0;
        LUA_TableTypeDef *h = (LUA_TableTypeDef *) t->value_.gc;
        LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) n) - 1u;
        if (u < h->asize)
        {
          {
            tag = *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u);
            if (!((tag & 0x0F) == 0))
            {
              {
                (&L->top.p->val)->tt_ = tag;
                (&L->top.p->val)->value_ = *((h->array - 1) - u);
              }
            }
          }
        }
        else
        {
          {
            tag = LUA_TABLE_GetInt(h, n, &L->top.p->val);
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
        io->value_.i = n;
        io->tt_ = 3 | (0 << 4);
      }
      ;
      LUA_ByteTypeDef LUA_Value66;
      LUA_StatusTypeDef LUA_Status67 = LUA_VM_FinIsHGet(&LUA_Value66, L, t, &key, L->top.p, tag);
      if (LUA_Status67 != 0)
      {
        return LUA_Status67;
      }
      tag = LUA_Value66;
    }
  }
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  *pResult = tag & 0x0F;
  return 0;
  return 0;
}


static int LUA_PRIVATE_API_Finishrawget(LUA_StateTypeDef *L, LUA_ByteTypeDef tag)
{
  if ((tag & 0x0F) == 0)
  {
    (&L->top.p->val)->tt_ = 0 | (0 << 4);
  }
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return tag & 0x0F;
}


inline static LUA_TableTypeDef *LUA_PRIVATE_API_Gettable(LUA_StateTypeDef *L, int idx)
{
  LUA_TValueTypeDef *t = LUA_PRIVATE_API_Index2value(L, idx);
  (void) L;
  (void) 0;
  (void) 0;
  (void) 0;
  return (LUA_TableTypeDef *) t->value_.gc;
}


extern LUA_StatusTypeDef LUA_RawGet(int *pResult, LUA_StateTypeDef *L, int idx)
{
  LUA_TableTypeDef *t;
  LUA_ByteTypeDef tag;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  tag = LUA_TABLE_Get(t, &(L->top.p - 1)->val, &(L->top.p - 1)->val);
  L->top.p--;
  *pResult = LUA_PRIVATE_API_Finishrawget(L, tag);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_RawGetI(int *pResult, LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n)
{
  LUA_TableTypeDef *t;
  LUA_ByteTypeDef tag;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  {
    LUA_TableTypeDef *h = t;
    LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) n) - 1u;
    if (u < h->asize)
    {
      {
        tag = *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u);
        if (!((tag & 0x0F) == 0))
        {
          {
            (&L->top.p->val)->tt_ = tag;
            (&L->top.p->val)->value_ = *((h->array - 1) - u);
          }
        }
      }
    }
    else
    {
      {
        tag = LUA_TABLE_GetInt(h, n, &L->top.p->val);
      }
    }
  }
  ;
  *pResult = LUA_PRIVATE_API_Finishrawget(L, tag);
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_RawGetP(int *pResult, LUA_StateTypeDef *L, int idx, const void *p)
{
  LUA_TableTypeDef *t;
  LUA_TValueTypeDef k;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  {
    LUA_TValueTypeDef *io = &k;
    io->value_.p = (void *) p;
    io->tt_ = 2 | (0 << 4);
  }
  ;
  *pResult = LUA_PRIVATE_API_Finishrawget(L, LUA_TABLE_Get(t, &k, &L->top.p->val));
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_CreateTable(LUA_StateTypeDef *L, int narray, int nrec)
{
  LUA_TableTypeDef *t;
  (void) 0;
  LUA_TableTypeDef *LUA_Value68;
  LUA_StatusTypeDef LUA_Status69 = LUA_TABLE_New(&LUA_Value68, L);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  t = LUA_Value68;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_TableTypeDef *x_ = t;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  if ((narray > 0) || (nrec > 0))
  {
    LUA_StatusTypeDef LUA_Status70 = LUA_TABLE_ReSize(L, t, (unsigned int) narray, (unsigned int) nrec);
    if (LUA_Status70 != 0)
    {
      return LUA_Status70;
    }
  }
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status71 = LUA_GC_Step(L);
        if (LUA_Status71 != 0)
        {
          return LUA_Status71;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetMetatable(int *pResult, LUA_StateTypeDef *L, int objindex)
{
  const LUA_TValueTypeDef *obj;
  LUA_TableTypeDef *mt;
  int res = 0;
  (void) 0;
  obj = LUA_PRIVATE_API_Index2value(L, objindex);
  switch (obj->tt_ & 0x0F)
  {
    {
      case 5:
        ;
        (void) 0;
        (void) 0;
        mt = ((LUA_TableTypeDef *) obj->value_.gc)->metatable;
        break;

      case 7:
        ;
        (void) 0;
        (void) 0;
        mt = ((LUA_UdataTypeDef *) obj->value_.gc)->metatable;
        break;

      default:
        ;
        mt = L->l_G->mt[obj->tt_ & 0x0F];
        break;

    }
  }

  if (mt != 0)
  {
    {
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        LUA_TableTypeDef *x_ = mt;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = (5 | (0 << 4)) | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
      res = 1;
    }
  }
  (void) 0;
  *pResult = res;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetIUserValue(int *pResult, LUA_StateTypeDef *L, int idx, int n)
{
  LUA_TValueTypeDef *o;
  int t;
  (void) 0;
  o = LUA_PRIVATE_API_Index2value(L, idx);
  (void) L;
  (void) 0;
  int LUA_Value72 = !(!(n <= 0));
  if (!LUA_Value72)
  {
    (void) 0;
    (void) 0;
    LUA_Value72 = !(!(n > ((LUA_UdataTypeDef *) o->value_.gc)->nuvalue));
  }
  if (LUA_Value72)
  {
    {
      (&L->top.p->val)->tt_ = 0 | (0 << 4);
      t = -1;
    }
  }
  else
  {
    {
      {
        LUA_TValueTypeDef *io1 = &L->top.p->val;
        (void) 0;
        (void) 0;
        const LUA_TValueTypeDef *io2 = &((LUA_UdataTypeDef *) o->value_.gc)->uv[n - 1].uv;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      t = (&L->top.p->val)->tt_ & 0x0F;
    }
  }
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  *pResult = t;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_API_Auxsetstr(LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, const char *k)
{
  int hres;
  LUA_TStringTypeDef *LUA_Value73;
  LUA_StatusTypeDef LUA_Status74 = LUA_STRING_New(&LUA_Value73, L, k);
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  LUA_TStringTypeDef *str = LUA_Value73;
  (void) L;
  (void) 0;
  int LUA_Value75;
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    LUA_Value75 = 2;
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value75 = LUA_TABLE_PSetStr((LUA_TableTypeDef *) t->value_.gc, str, &(L->top.p - 1)->val);
  }
  hres = LUA_Value75;
  if (hres == 0)
  {
    {
      if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
      {
        (void) 0;
        int LUA_Value76 = !(!(t->value_.gc->marked & (1 << 5)));
        if (LUA_Value76)
        {
          (void) 0;
          LUA_Value76 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value76)
        {
          (void) 0;
          LUA_GC_Barrierback(L, t->value_.gc);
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
      L->top.p--;
    }
  }
  else
  {
    {
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        LUA_TStringTypeDef *x_ = str;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
      LUA_StatusTypeDef LUA_Status77 = LUA_VM_FinIsHSet(L, t, &(L->top.p - 1)->val, &(L->top.p - 2)->val, hres);
      if (LUA_Status77 != 0)
      {
        return LUA_Status77;
      }
      L->top.p -= 2;
    }
  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetGlobal(LUA_StateTypeDef *L, const char *name)
{
  LUA_TValueTypeDef gt;
  (void) 0;
  LUA_PRIVATE_API_GetGlobalTable(L, &gt);
  LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_API_Auxsetstr(L, &gt, name);
  if (LUA_Status78 != 0)
  {
    return LUA_Status78;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_SetTable(LUA_StateTypeDef *L, int idx)
{
  LUA_TValueTypeDef *t;
  int hres;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Index2value(L, idx);
  int LUA_Value79;
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    LUA_Value79 = 2;
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value79 = LUA_TABLE_PSet((LUA_TableTypeDef *) t->value_.gc, &(L->top.p - 2)->val, &(L->top.p - 1)->val);
  }
  hres = LUA_Value79;
  if (hres == 0)
  {
    if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
    {
      (void) 0;
      int LUA_Value80 = !(!(t->value_.gc->marked & (1 << 5)));
      if (LUA_Value80)
      {
        (void) 0;
        LUA_Value80 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
      }
      if (LUA_Value80)
      {
        (void) 0;
        LUA_GC_Barrierback(L, t->value_.gc);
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
    LUA_StatusTypeDef LUA_Status81 = LUA_VM_FinIsHSet(L, t, &(L->top.p - 2)->val, &(L->top.p - 1)->val, hres);
    if (LUA_Status81 != 0)
    {
      return LUA_Status81;
    }
  }
  L->top.p -= 2;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetField(LUA_StateTypeDef *L, int idx, const char *k)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status82 = LUA_PRIVATE_API_Auxsetstr(L, LUA_PRIVATE_API_Index2value(L, idx), k);
  if (LUA_Status82 != 0)
  {
    return LUA_Status82;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_SetI(LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n)
{
  LUA_TValueTypeDef *t;
  int hres;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Index2value(L, idx);
  if (!(t->tt_ == ((5 | (0 << 4)) | (1 << 6))))
  {
    hres = 2;
  }
  else
  {
    {
      {
        (void) 0;
        (void) 0;
        LUA_TableTypeDef *h = (LUA_TableTypeDef *) t->value_.gc;
        LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) n) - 1u;
        if (u < h->asize)
        {
          {
            LUA_ByteTypeDef *tag = (((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u;
            if (((h->metatable == 0) || (h->metatable->flags & (1u << TM_NEWINDEX))) || (!(((*tag) & 0x0F) == 0)))
            {
              {
                *tag = (&(L->top.p - 1)->val)->tt_;
                *((h->array - 1) - u) = (&(L->top.p - 1)->val)->value_;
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
            hres = LUA_TABLE_PSetInt(h, n, &(L->top.p - 1)->val);
          }
        }
      }
      ;
    }
  }
  ;
  if (hres == 0)
  {
    if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
    {
      (void) 0;
      int LUA_Value83 = !(!(t->value_.gc->marked & (1 << 5)));
      if (LUA_Value83)
      {
        (void) 0;
        LUA_Value83 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
      }
      if (LUA_Value83)
      {
        (void) 0;
        LUA_GC_Barrierback(L, t->value_.gc);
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
      LUA_TValueTypeDef temp;
      {
        LUA_TValueTypeDef *io = &temp;
        io->value_.i = n;
        io->tt_ = 3 | (0 << 4);
      }
      ;
      LUA_StatusTypeDef LUA_Status84 = LUA_VM_FinIsHSet(L, t, &temp, &(L->top.p - 1)->val, hres);
      if (LUA_Status84 != 0)
      {
        return LUA_Status84;
      }
    }
  }
  L->top.p--;
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_API_Aux_rawset(LUA_StateTypeDef *L, int idx, LUA_TValueTypeDef *key, int n)
{
  LUA_TableTypeDef *t;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  LUA_StatusTypeDef LUA_Status85 = LUA_TABLE_Set(L, t, key, &(L->top.p - 1)->val);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  t->flags &= (LUA_ByteTypeDef) (~((LUA_ByteTypeDef) (~((~0u) << (TM_EQ + 1)))));
  if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
  {
    (void) 0;
    int LUA_Value86 = !(!(((LUA_GCObjectTypeDef *) t)->marked & (1 << 5)));
    if (LUA_Value86)
    {
      (void) 0;
      LUA_Value86 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
    }
    if (LUA_Value86)
    {
      (void) 0;
      LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) t);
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
  L->top.p -= n;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_RawSet(LUA_StateTypeDef *L, int idx)
{
  LUA_StatusTypeDef LUA_Status87 = LUA_PRIVATE_API_Aux_rawset(L, idx, &(L->top.p - 2)->val, 2);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_RawSetP(LUA_StateTypeDef *L, int idx, const void *p)
{
  LUA_TValueTypeDef k;
  {
    LUA_TValueTypeDef *io = &k;
    io->value_.p = (void *) p;
    io->tt_ = 2 | (0 << 4);
  }
  ;
  LUA_StatusTypeDef LUA_Status88 = LUA_PRIVATE_API_Aux_rawset(L, idx, &k, 1);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_RawSetI(LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n)
{
  LUA_TableTypeDef *t;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  LUA_StatusTypeDef LUA_Status89 = LUA_TABLE_SetInt(L, t, n, &(L->top.p - 1)->val);
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
  {
    (void) 0;
    int LUA_Value90 = !(!(((LUA_GCObjectTypeDef *) t)->marked & (1 << 5)));
    if (LUA_Value90)
    {
      (void) 0;
      LUA_Value90 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
    }
    if (LUA_Value90)
    {
      (void) 0;
      LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) t);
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
  L->top.p--;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetMetatable(int *pResult, LUA_StateTypeDef *L, int objindex)
{
  LUA_TValueTypeDef *obj;
  LUA_TableTypeDef *mt;
  (void) 0;
  (void) L;
  (void) 0;
  obj = LUA_PRIVATE_API_Index2value(L, objindex);
  if (((&(L->top.p - 1)->val)->tt_ & 0x0F) == 0)
  {
    mt = 0;
  }
  else
  {
    {
      (void) L;
      (void) 0;
      (void) 0;
      (void) 0;
      mt = (LUA_TableTypeDef *) (&(L->top.p - 1)->val)->value_.gc;
    }
  }
  switch (obj->tt_ & 0x0F)
  {
    {
      case 5:
        ;
      {
        (void) 0;
        (void) 0;
        ((LUA_TableTypeDef *) obj->value_.gc)->metatable = mt;
        if (mt)
        {
          {
            (void) 0;
            if ((obj->value_.gc->marked & (1 << 5)) && (mt->marked & ((1 << 3) | (1 << 4))))
            {
              (void) 0;
              (void) 0;
              (void) 0;
              LUA_StatusTypeDef LUA_Status91 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) obj->value_.gc, (LUA_GCObjectTypeDef *) mt);
              if (LUA_Status91 != 0)
              {
                return LUA_Status91;
              }
              0;
            }
            else
            {
              (void) 0;
            }
            (void) 0;
            (void) 0;
            LUA_StatusTypeDef LUA_Status92 = LUA_GC_CheckFinalizer(L, obj->value_.gc, mt);
            if (LUA_Status92 != 0)
            {
              return LUA_Status92;
            }
          }
        }
        break;
      }

      case 7:
        ;
      {
        (void) 0;
        (void) 0;
        ((LUA_UdataTypeDef *) obj->value_.gc)->metatable = mt;
        if (mt)
        {
          {
            (void) 0;
            (void) 0;
            if ((((LUA_UdataTypeDef *) obj->value_.gc)->marked & (1 << 5)) && (mt->marked & ((1 << 3) | (1 << 4))))
            {
              (void) 0;
              (void) 0;
              (void) 0;
              (void) 0;
              LUA_StatusTypeDef LUA_Status93 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) ((LUA_UdataTypeDef *) obj->value_.gc), (LUA_GCObjectTypeDef *) mt);
              if (LUA_Status93 != 0)
              {
                return LUA_Status93;
              }
              0;
            }
            else
            {
              (void) 0;
            }
            (void) 0;
            (void) 0;
            LUA_StatusTypeDef LUA_Status94 = LUA_GC_CheckFinalizer(L, obj->value_.gc, mt);
            if (LUA_Status94 != 0)
            {
              return LUA_Status94;
            }
          }
        }
        break;
      }

      default:
        ;
      {
        L->l_G->mt[obj->tt_ & 0x0F] = mt;
        break;
      }

    }
  }

  L->top.p--;
  (void) 0;
  *pResult = 1;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetIUserValue(int *pResult, LUA_StateTypeDef *L, int idx, int n)
{
  LUA_TValueTypeDef *o;
  int res;
  (void) 0;
  (void) L;
  (void) 0;
  o = LUA_PRIVATE_API_Index2value(L, idx);
  (void) L;
  (void) 0;
  (void) 0;
  (void) 0;
  if (!((((unsigned int) n) - 1u) < ((unsigned int) ((LUA_UdataTypeDef *) o->value_.gc)->nuvalue)))
  {
    res = 0;
  }
  else
  {
    {
      {
        (void) 0;
        (void) 0;
        LUA_TValueTypeDef *io1 = &((LUA_UdataTypeDef *) o->value_.gc)->uv[n - 1].uv;
        const LUA_TValueTypeDef *io2 = &(L->top.p - 1)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      if ((&(L->top.p - 1)->val)->tt_ & (1 << 6))
      {
        (void) 0;
        int LUA_Value95 = !(!(o->value_.gc->marked & (1 << 5)));
        if (LUA_Value95)
        {
          (void) 0;
          LUA_Value95 = !(!((&(L->top.p - 1)->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value95)
        {
          (void) 0;
          LUA_GC_Barrierback(L, o->value_.gc);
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
      res = 1;
    }
  }
  L->top.p--;
  (void) 0;
  *pResult = res;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_CallK(LUA_StateTypeDef *L, int nargs, int nresults, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k)
{
  LUA_StkIdTypeDef func;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  func = L->top.p - (nargs + 1);
  if ((k != 0) && ((L->nCcalls & 0xffff0000) == 0))
  {
    {
      L->ci->u.c.k = k;
      L->ci->u.c.ctx = ctx;
      LUA_StatusTypeDef LUA_Status96 = LUA_DO_Call(L, func, nresults);
      if (LUA_Status96 != 0)
      {
        return LUA_Status96;
      }
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status97 = LUA_DO_CallNoYield(L, func, nresults);
    if (LUA_Status97 != 0)
    {
      return LUA_Status97;
    }
  }
  {
    if ((nresults <= (-1)) && (L->ci->top.p < L->top.p))
    {
      L->ci->top.p = L->top.p;
    }
  }
  ;
  (void) 0;
  return 0;
}


struct CallS
{
  LUA_StkIdTypeDef func;
  int nresults;
};
static LUA_StatusTypeDef LUA_PRIVATE_API_F_call(LUA_StateTypeDef *L, void *ud)
{
  struct CallS *c = (struct CallS *) ud;
  LUA_StatusTypeDef LUA_Status98 = LUA_DO_CallNoYield(L, c->func, c->nresults);
  if (LUA_Status98 != 0)
  {
    return LUA_Status98;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_PCallK(int *pResult, LUA_StateTypeDef *L, int nargs, int nresults, int errfunc, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k)
{
  struct CallS c;
  LUA_ThreadStatusTypeDef status;
  ptrdiff_t func;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  if (errfunc == 0)
  {
    func = 0;
  }
  else
  {
    {
      LUA_StkIdTypeDef o = LUA_PRIVATE_API_Index2stack(L, errfunc);
      (void) L;
      (void) 0;
      func = ((char *) o) - ((char *) L->stack.p);
    }
  }
  c.func = L->top.p - (nargs + 1);
  if ((k == 0) || (!((L->nCcalls & 0xffff0000) == 0)))
  {
    {
      c.nresults = nresults;
      LUA_ThreadStatusTypeDef LUA_Value99;
      LUA_StatusTypeDef LUA_Status100 = LUA_DO_PCall(&LUA_Value99, L, LUA_PRIVATE_API_F_call, &c, ((char *) c.func) - ((char *) L->stack.p), func);
      if (LUA_Status100 != 0)
      {
        return LUA_Status100;
      }
      status = LUA_Value99;
    }
  }
  else
  {
    {
      LUA_CallInfoTypeDef *ci = L->ci;
      ci->u.c.k = k;
      ci->u.c.ctx = ctx;
      ci->u2.funcidx = (int) (((char *) c.func) - ((char *) L->stack.p));
      ci->u.c.old_errfunc = L->errfunc;
      L->errfunc = func;
      ci->callstatus = (L->allowhook) ? (ci->callstatus | ((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1)) : (ci->callstatus & (~((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1)));
      ci->callstatus |= (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1;
      LUA_StatusTypeDef LUA_Status101 = LUA_DO_Call(L, c.func, nresults);
      if (LUA_Status101 != 0)
      {
        return LUA_Status101;
      }
      ci->callstatus &= ~((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1);
      L->errfunc = ci->u.c.old_errfunc;
      status = 0;
    }
  }
  {
    if ((nresults <= (-1)) && (L->ci->top.p < L->top.p))
    {
      L->ci->top.p = L->top.p;
    }
  }
  ;
  (void) 0;
  *pResult = (int) status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Load(int *pResult, LUA_StateTypeDef *L, LUA_ReaderTypeDef reader, void *data, const char *chunkname, const char *mode)
{
  LUA_ZIOTypeDef z;
  LUA_ThreadStatusTypeDef status;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status102 = LUA_GC_Step(L);
        if (LUA_Status102 != 0)
        {
          return LUA_Status102;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  if (!chunkname)
  {
    chunkname = "?";
  }
  LUA_ZIO_Init(L, &z, reader, data);
  LUA_ThreadStatusTypeDef LUA_Value103;
  LUA_StatusTypeDef LUA_Status104 = LUA_DO_Protectedparser(&LUA_Value103, L, &z, chunkname, mode);
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  status = LUA_Value103;
  if (status == 0)
  {
    {
      (void) 0;
      (void) 0;
      LUA_LClosureTypeDef *f = &((LUA_ClosureTypeDef *) (&(L->top.p - 1)->val)->value_.gc)->l;
      if (f->nupvalues >= 1)
      {
        {
          LUA_TValueTypeDef gt;
          LUA_PRIVATE_API_GetGlobalTable(L, &gt);
          {
            LUA_TValueTypeDef *io1 = f->upvals[0]->v.p;
            const LUA_TValueTypeDef *io2 = &gt;
            io1->value_ = io2->value_;
            io1->tt_ = io2->tt_;
            (void) L;
            (void) 0;
            (void) 0;
          }
          ;
          if ((&gt)->tt_ & (1 << 6))
          {
            int LUA_Value105 = !(!(f->upvals[0]->marked & (1 << 5)));
            if (LUA_Value105)
            {
              (void) 0;
              LUA_Value105 = !(!((&gt)->value_.gc->marked & ((1 << 3) | (1 << 4))));
            }
            if (LUA_Value105)
            {
              (void) 0;
              (void) 0;
              (void) 0;
              LUA_StatusTypeDef LUA_Status106 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) f->upvals[0], (LUA_GCObjectTypeDef *) (&gt)->value_.gc);
              if (LUA_Status106 != 0)
              {
                return LUA_Status106;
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
        }
      }
    }
  }
  (void) 0;
  *pResult = (int) status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Dump(int *pResult, LUA_StateTypeDef *L, LUA_WriterTypeDef writer, void *data, int strip)
{
  int status;
  ptrdiff_t otop = ((char *) L->top.p) - ((char *) L->stack.p);
  LUA_TValueTypeDef *f = &(L->top.p - 1)->val;
  (void) 0;
  (void) L;
  (void) 0;
  (void) L;
  (void) 0;
  (void) 0;
  (void) 0;
  int LUA_Value107;
  LUA_StatusTypeDef LUA_Status108 = LUA_CHUNK_Dump(&LUA_Value107, L, (&((LUA_ClosureTypeDef *) f->value_.gc)->l)->p, writer, data, strip);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  status = LUA_Value107;
  L->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + otop);
  (void) 0;
  *pResult = status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Status(int *pResult, LUA_StateTypeDef *L)
{
  *pResult = (int) L->status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GC(int *pResult, LUA_StateTypeDef *L, int what, ...)
{
  int LUA_VaActive = 0;
  va_list argp;
  int res = 0;
  LUA_Global_StateTypeDef *g = L->l_G;
  if (g->gcstp & (2 | 4))
  {
    *pResult = -1;
    return 0;
  }
  (void) 0;
  LUA_VaStart(argp, what);
  LUA_VaActive = 1;
  switch (what)
  {
    {
      case 0:
        ;
      {
        g->gcstp = 1;
        break;
      }

      case 1:
        ;
      {
        LUA_STATE_SetDebt(g, 0);
        g->gcstp = 0;
        break;
      }

      case 2:
        ;
      {
        LUA_StatusTypeDef LUA_Status109 = LUA_GC_Fullgc(L, 0);
        if (LUA_Status109 != 0)
        {
          if (LUA_VaActive)
            va_end(argp);
          return LUA_Status109;
        }
        break;
      }

      case 3:
        ;
      {
        res = (int) ((g->GCtotalbytes - g->GCdebt) >> 10);
        break;
      }

      case 4:
        ;
      {
        res = (int) ((g->GCtotalbytes - g->GCdebt) & 0x3ff);
        break;
      }

      case 5:
        ;
      {
        LUA_ByteTypeDef oldstp = g->gcstp;
        LUA_MemSizeTypeDef n = (LUA_MemSizeTypeDef) LUA_VA_size_t(argp);
        LUA_MemSizeTypeDef newdebt;
        int work = 0;
        g->gcstp = 0;
        if (n <= 0)
        {
          newdebt = 0;
        }
        else
        {
          if (g->GCdebt >= (n - ((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1))))
          {
            newdebt = g->GCdebt - n;
          }
          else
          {
            newdebt = -((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1));
          }
        }
        LUA_STATE_SetDebt(g, newdebt);
        {
          if (L->l_G->GCdebt <= 0)
          {
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status110 = LUA_GC_Step(L);
              if (LUA_Status110 != 0)
              {
                if (LUA_VaActive)
                  va_end(argp);
                return LUA_Status110;
              }
              work = 1;
            }
          }
          ;
          (void) 0;
        }
        ;
        if (work && (g->gcstate == 8))
        {
          res = 1;
        }
        g->gcstp = oldstp;
        break;
      }

      case 6:
        ;
      {
        res = g->gcstp == 0;
        break;
      }

      case 7:
        ;
      {
        res = (g->gckind == 0) ? (8) : (7);
        LUA_StatusTypeDef LUA_Status111 = LUA_GC_Changemode(L, 1);
        if (LUA_Status111 != 0)
        {
          if (LUA_VaActive)
            va_end(argp);
          return LUA_Status111;
        }
        break;
      }

      case 8:
        ;
      {
        res = (g->gckind == 0) ? (8) : (7);
        LUA_StatusTypeDef LUA_Status112 = LUA_GC_Changemode(L, 0);
        if (LUA_Status112 != 0)
        {
          if (LUA_VaActive)
            va_end(argp);
          return LUA_Status112;
        }
        break;
      }

      case 9:
        ;
      {
        int param = LUA_VA_int(argp);
        int value = LUA_VA_int(argp);
        (void) L;
        (void) 0;
        res = (int) LUA_OBJECT_Applyparam(g->gcparams[param], 100);
        if (value >= 0)
        {
          g->gcparams[param] = LUA_OBJECT_Codeparam((unsigned int) value);
        }
        break;
      }

      default:
        ;
        res = -1;

    }
  }

  LUA_VaEnd(argp);
  LUA_VaActive = 0;
  (void) 0;
  *pResult = res;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Error(LUA_StateTypeDef *L)
{
  LUA_TValueTypeDef *errobj;
  (void) 0;
  errobj = &(L->top.p - 1)->val;
  (void) L;
  (void) 0;
  int LUA_Value113 = !(!(errobj->tt_ == ((4 | (0 << 4)) | (1 << 6))));
  if (LUA_Value113)
  {
    (void) 0;
    (void) 0;
    (void) 0;
    LUA_Value113 = !(!(((LUA_TStringTypeDef *) errobj->value_.gc) == L->l_G->memerrmsg));
  }
  if (LUA_Value113)
  {
    LUA_StatusTypeDef LUA_Status114 = LUA_DO_RaiseStatus(L, 4);
    if (LUA_Status114 != 0)
    {
      return LUA_Status114;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status115 = LUA_DEBUG_ErrorMsg(L);
    if (LUA_Status115 != 0)
    {
      return LUA_Status115;
    }
  }
  0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Next(int *pResult, LUA_StateTypeDef *L, int idx)
{
  LUA_TableTypeDef *t;
  int more;
  (void) 0;
  (void) L;
  (void) 0;
  t = LUA_PRIVATE_API_Gettable(L, idx);
  int LUA_Value116;
  LUA_StatusTypeDef LUA_Status117 = LUA_TABLE_Next(&LUA_Value116, L, t, L->top.p - 1);
  if (LUA_Status117 != 0)
  {
    return LUA_Status117;
  }
  more = LUA_Value116;
  if (more)
  {
    L->top.p++;
    (void) L;
    (void) 0;
  }
  else
  {
    L->top.p--;
  }
  (void) 0;
  *pResult = more;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_ToClose(LUA_StateTypeDef *L, int idx)
{
  LUA_StkIdTypeDef o;
  (void) 0;
  o = LUA_PRIVATE_API_Index2stack(L, idx);
  (void) L;
  (void) 0;
  LUA_StatusTypeDef LUA_Status118 = LUA_FUNC_NewTbcupval(L, o);
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  L->ci->callstatus |= ((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Concat(LUA_StateTypeDef *L, int n)
{
  (void) 0;
  if (n > 0)
  {
    {
      (void) L;
      (void) 0;
      LUA_StatusTypeDef LUA_Status119 = LUA_VM_Concat(L, n);
      if (LUA_Status119 != 0)
      {
        return LUA_Status119;
      }
      {
        if (L->l_G->GCdebt <= 0)
        {
          {
            (void) 0;
            LUA_StatusTypeDef LUA_Status120 = LUA_GC_Step(L);
            if (LUA_Status120 != 0)
            {
              return LUA_Status120;
            }
            (void) 0;
          }
        }
        ;
        (void) 0;
      }
      ;
    }
  }
  else
  {
    {
      {
        LUA_TValueTypeDef *io = &L->top.p->val;
        LUA_TStringTypeDef *LUA_Value121;
        LUA_StatusTypeDef LUA_Status122 = LUA_STRING_NewLstr(&LUA_Value121, L, "", 0);
        if (LUA_Status122 != 0)
        {
          return LUA_Status122;
        }
        LUA_TStringTypeDef *x_ = LUA_Value121;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
    }
  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Len(LUA_StateTypeDef *L, int idx)
{
  LUA_TValueTypeDef *t;
  (void) 0;
  t = LUA_PRIVATE_API_Index2value(L, idx);
  LUA_StatusTypeDef LUA_Status123 = LUA_VM_ObjLen(L, L->top.p, t);
  if (LUA_Status123 != 0)
  {
    return LUA_Status123;
  }
  L->top.p++;
  (void) L;
  (void) 0;
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetAllocF(LUA_AllocTypeDef *pResult, LUA_StateTypeDef *L, void **ud)
{
  LUA_AllocTypeDef f;
  (void) 0;
  if (ud)
  {
    *ud = L->l_G->ud;
  }
  f = L->l_G->frealloc;
  (void) 0;
  *pResult = f;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetAllocF(LUA_StateTypeDef *L, LUA_AllocTypeDef f, void *ud)
{
  (void) 0;
  L->l_G->ud = ud;
  L->l_G->frealloc = f;
  (void) 0;
  return 0;
}


LUA_StatusTypeDef LUA_SetWarnF(LUA_StateTypeDef *L, LUA_WarnFunctionTypeDef f, void *ud)
{
  (void) 0;
  L->l_G->ud_warn = ud;
  L->l_G->warnf = f;
  (void) 0;
  return 0;
}


LUA_StatusTypeDef LUA_Warning(LUA_StateTypeDef *L, const char *msg, int tocont)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status124 = LUA_STATE_Warning(L, msg, tocont);
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  (void) 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_NewUserdataUV(void **pResult, LUA_StateTypeDef *L, size_t size, int nuvalue)
{
  LUA_UdataTypeDef *u;
  (void) 0;
  (void) L;
  (void) 0;
  LUA_UdataTypeDef *LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_STRING_NewUdata(&LUA_Value125, L, size, (unsigned short) nuvalue);
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  u = LUA_Value125;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_UdataTypeDef *x_ = u;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (7 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  L->top.p++;
  (void) L;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status127 = LUA_GC_Step(L);
        if (LUA_Status127 != 0)
        {
          return LUA_Status127;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  (void) 0;
  *pResult = ((char *) u) + ((u->nuvalue == 0) ? (offsetof(LUA_Udata0TypeDef, bindata)) : (offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * u->nuvalue)));
  return 0;
  return 0;
}


static const char *LUA_PRIVATE_API_Aux_upvalue(LUA_TValueTypeDef *fi, int n, LUA_TValueTypeDef **val, LUA_GCObjectTypeDef **owner)
{
  switch (fi->tt_ & 0x3F)
  {
    {
      case 6 | (2 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_CClosureTypeDef *f = &((LUA_ClosureTypeDef *) fi->value_.gc)->c;
        if (!((((unsigned int) n) - 1u) < ((unsigned int) f->nupvalues)))
        {
          return 0;
        }
        *val = &f->upvalue[n - 1];
        if (owner)
        {
          (void) 0;
          *owner = (LUA_GCObjectTypeDef *) f;
        }
        return "";
      }

      case 6 | (0 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_LClosureTypeDef *f = &((LUA_ClosureTypeDef *) fi->value_.gc)->l;
        LUA_TStringTypeDef *name;
        LUA_ProtoTypeDef *p = f->p;
        if (!((((unsigned int) n) - 1u) < ((unsigned int) p->sizeupvalues)))
        {
          return 0;
        }
        *val = f->upvals[n - 1]->v.p;
        if (owner)
        {
          (void) 0;
          *owner = (LUA_GCObjectTypeDef *) f->upvals[n - 1];
        }
        name = p->upvalues[n - 1].name;
        return (name == 0) ? ("(no name)") : ((name->shrlen >= 0) ? ((char *) (&name->contents)) : (name->contents));
      }

      default:
        ;
        return 0;

    }
  }

}


extern LUA_StatusTypeDef LUA_GetUpvalue(const char **pResult, LUA_StateTypeDef *L, int funcindex, int n)
{
  const char *name;
  LUA_TValueTypeDef *val = 0;
  (void) 0;
  name = LUA_PRIVATE_API_Aux_upvalue(LUA_PRIVATE_API_Index2value(L, funcindex), n, &val, 0);
  if (name)
  {
    {
      {
        LUA_TValueTypeDef *io1 = &L->top.p->val;
        const LUA_TValueTypeDef *io2 = val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->top.p++;
      (void) L;
      (void) 0;
    }
  }
  (void) 0;
  *pResult = name;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetUpvalue(const char **pResult, LUA_StateTypeDef *L, int funcindex, int n)
{
  const char *name;
  LUA_TValueTypeDef *val = 0;
  LUA_GCObjectTypeDef *owner = 0;
  LUA_TValueTypeDef *fi;
  (void) 0;
  fi = LUA_PRIVATE_API_Index2value(L, funcindex);
  (void) L;
  (void) 0;
  name = LUA_PRIVATE_API_Aux_upvalue(fi, n, &val, &owner);
  if (name)
  {
    {
      L->top.p--;
      {
        LUA_TValueTypeDef *io1 = val;
        const LUA_TValueTypeDef *io2 = &L->top.p->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      if (val->tt_ & (1 << 6))
      {
        int LUA_Value128 = !(!(owner->marked & (1 << 5)));
        if (LUA_Value128)
        {
          (void) 0;
          LUA_Value128 = !(!(val->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value128)
        {
          (void) 0;
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status129 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) owner, (LUA_GCObjectTypeDef *) val->value_.gc);
          if (LUA_Status129 != 0)
          {
            return LUA_Status129;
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
    }
  }
  (void) 0;
  *pResult = name;
  return 0;
  return 0;
}


static LUA_UpValTypeDef **LUA_PRIVATE_API_Getupvalref(LUA_StateTypeDef *L, int fidx, int n, LUA_LClosureTypeDef **pf)
{
  static const LUA_UpValTypeDef * const nullup = 0;
  LUA_LClosureTypeDef *f;
  LUA_TValueTypeDef *fi = LUA_PRIVATE_API_Index2value(L, fidx);
  (void) L;
  (void) 0;
  (void) 0;
  (void) 0;
  f = &((LUA_ClosureTypeDef *) fi->value_.gc)->l;
  if (pf)
  {
    *pf = f;
  }
  if ((1 <= n) && (n <= f->p->sizeupvalues))
  {
    return &f->upvals[n - 1];
  }
  else
  {
    return (LUA_UpValTypeDef **) (&nullup);
  }
}


extern LUA_StatusTypeDef LUA_UpvalueId(void **pResult, LUA_StateTypeDef *L, int fidx, int n)
{
  LUA_TValueTypeDef *fi = LUA_PRIVATE_API_Index2value(L, fidx);
  switch (fi->tt_ & 0x3F)
  {
    {
      case 6 | (0 << 4):
        ;
      {
        *pResult = *LUA_PRIVATE_API_Getupvalref(L, fidx, n, 0);
        return 0;
      }

      case 6 | (2 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_CClosureTypeDef *f = &((LUA_ClosureTypeDef *) fi->value_.gc)->c;
        if ((1 <= n) && (n <= f->nupvalues))
        {
          *pResult = &f->upvalue[n - 1];
          return 0;
        }
      }

      case 6 | (1 << 4):
        ;
        *pResult = 0;
        return 0;

      default:
        ;
      {
        (void) L;
        (void) 0;
        *pResult = 0;
        return 0;
      }

    }
  }

  return 0;
}


extern LUA_StatusTypeDef LUA_UpvalueJoin(LUA_StateTypeDef *L, int fidx1, int n1, int fidx2, int n2)
{
  LUA_LClosureTypeDef *f1;
  LUA_UpValTypeDef **up1 = LUA_PRIVATE_API_Getupvalref(L, fidx1, n1, &f1);
  LUA_UpValTypeDef **up2 = LUA_PRIVATE_API_Getupvalref(L, fidx2, n2, 0);
  (void) L;
  (void) 0;
  *up1 = *up2;
  if ((f1->marked & (1 << 5)) && ((*up1)->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status130 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) f1, (LUA_GCObjectTypeDef *) (*up1));
    if (LUA_Status130 != 0)
    {
      return LUA_Status130;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  return 0;
}

