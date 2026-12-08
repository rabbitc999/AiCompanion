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
static const char udatatypename[] = "userdata";
const char * const luaT_typenames_[(9 + 1) + 2] = {"no value", "nil", "boolean", udatatypename, "number", "string", "table", "function", udatatypename, "thread", "upvalue", "proto"};
LUA_StatusTypeDef LUA_TM_Init(LUA_StateTypeDef *L)
{
  static const char * const luaT_eventname[] = {"__index", "__newindex", "__gc", "__mode", "__len", "__eq", "__add", "__sub", "__mul", "__mod", "__pow", "__div", "__idiv", "__band", "__bor", "__bxor", "__shl", "__shr", "__unm", "__bnot", "__lt", "__le", "__concat", "__call", "__close"};
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < TM_N))
        break;
      {
        LUA_TStringTypeDef *LUA_Value2;
        LUA_StatusTypeDef LUA_Status3 = LUA_STRING_New(&LUA_Value2, L, luaT_eventname[i]);
        if (LUA_Status3 != 0)
        {
          return LUA_Status3;
        }
        L->l_G->tmname[i] = LUA_Value2;
        (void) 0;
        LUA_GC_Fix(L, (LUA_GCObjectTypeDef *) L->l_G->tmname[i]);
      }
      LUA_Continue1:
      {
        i++;
      }

    }

  }
  return 0;
}


const LUA_TValueTypeDef *LUA_TM_GetTm(LUA_TableTypeDef *events, LUA_TMSTypeDef event, LUA_TStringTypeDef *ename)
{
  const LUA_TValueTypeDef *tm = LUA_TABLE_HGetShortstr(events, ename);
  (void) 0;
  if ((tm->tt_ & 0x0F) == 0)
  {
    {
      events->flags |= (LUA_ByteTypeDef) (1u << event);
      return 0;
    }
  }
  else
  {
    return tm;
  }
}


const LUA_TValueTypeDef *LUA_TM_GetTmbyobj(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, LUA_TMSTypeDef event)
{
  LUA_TableTypeDef *mt;
  switch (o->tt_ & 0x0F)
  {
    {
      case 5:
        ;
        (void) 0;
        (void) 0;
        mt = ((LUA_TableTypeDef *) o->value_.gc)->metatable;
        break;

      case 7:
        ;
        (void) 0;
        (void) 0;
        mt = ((LUA_UdataTypeDef *) o->value_.gc)->metatable;
        break;

      default:
        ;
        mt = L->l_G->mt[o->tt_ & 0x0F];

    }
  }

  return (mt) ? (LUA_TABLE_HGetShortstr(mt, L->l_G->tmname[event])) : (&L->l_G->nilvalue);
}


LUA_StatusTypeDef LUA_TM_ObjTypeName(const char **pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *o)
{
  LUA_TableTypeDef *mt;
  int LUA_Value4 = !(!(o->tt_ == ((5 | (0 << 4)) | (1 << 6))));
  if (LUA_Value4)
  {
    (void) 0;
    (void) 0;
    LUA_Value4 = !(!((mt = ((LUA_TableTypeDef *) o->value_.gc)->metatable) != 0));
  }
  int LUA_Value6 = !(!LUA_Value4);
  if (!LUA_Value6)
  {
    int LUA_Value5 = !(!(o->tt_ == ((7 | (0 << 4)) | (1 << 6))));
    if (LUA_Value5)
    {
      (void) 0;
      (void) 0;
      LUA_Value5 = !(!((mt = ((LUA_UdataTypeDef *) o->value_.gc)->metatable) != 0));
    }
    LUA_Value6 = !(!LUA_Value5);
  }
  if (LUA_Value6)
  {
    {
      LUA_TStringTypeDef *LUA_Value7;
      LUA_StatusTypeDef LUA_Status8 = LUA_STRING_New(&LUA_Value7, L, "__name");
      if (LUA_Status8 != 0)
      {
        return LUA_Status8;
      }
      const LUA_TValueTypeDef *name = LUA_TABLE_HGetShortstr(mt, LUA_Value7);
      if ((name->tt_ & 0x0F) == 4)
      {
        (void) 0;
        (void) 0;
        char *LUA_Value9;
        if (((LUA_TStringTypeDef *) name->value_.gc)->shrlen >= 0)
        {
          (void) 0;
          (void) 0;
          LUA_Value9 = (char *) (&((LUA_TStringTypeDef *) name->value_.gc)->contents);
        }
        else
        {
          (void) 0;
          (void) 0;
          LUA_Value9 = ((LUA_TStringTypeDef *) name->value_.gc)->contents;
        }
        *pResult = LUA_Value9;
        return 0;
      }
    }
  }
  *pResult = luaT_typenames_[(o->tt_ & 0x0F) + 1];
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_TM_CallTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *f, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, const LUA_TValueTypeDef *p3)
{
  LUA_StkIdTypeDef func = L->top.p;
  {
    LUA_TValueTypeDef *io1 = &func->val;
    const LUA_TValueTypeDef *io2 = f;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(func + 1)->val;
    const LUA_TValueTypeDef *io2 = p1;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(func + 2)->val;
    const LUA_TValueTypeDef *io2 = p2;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(func + 3)->val;
    const LUA_TValueTypeDef *io2 = p3;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  L->top.p = func + 4;
  if (!(L->ci->callstatus & ((1u << (12 + 3)) | (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1))))
  {
    LUA_StatusTypeDef LUA_Status10 = LUA_DO_Call(L, func, 0);
    if (LUA_Status10 != 0)
    {
      return LUA_Status10;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status11 = LUA_DO_CallNoYield(L, func, 0);
    if (LUA_Status11 != 0)
    {
      return LUA_Status11;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_CallTMres(LUA_ByteTypeDef *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *f, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res)
{
  ptrdiff_t result = ((char *) res) - ((char *) L->stack.p);
  LUA_StkIdTypeDef func = L->top.p;
  {
    LUA_TValueTypeDef *io1 = &func->val;
    const LUA_TValueTypeDef *io2 = f;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(func + 1)->val;
    const LUA_TValueTypeDef *io2 = p1;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(func + 2)->val;
    const LUA_TValueTypeDef *io2 = p2;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  L->top.p += 3;
  if (!(L->ci->callstatus & ((1u << (12 + 3)) | (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1))))
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_DO_Call(L, func, 1);
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status13 = LUA_DO_CallNoYield(L, func, 1);
    if (LUA_Status13 != 0)
    {
      return LUA_Status13;
    }
  }
  res = (LUA_StkIdTypeDef) (((char *) L->stack.p) + result);
  {
    LUA_TValueTypeDef *io1 = &res->val;
    const LUA_TValueTypeDef *io2 = &(--L->top.p)->val;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  *pResult = (&res->val)->tt_ & 0x3F;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TM_CallbinTM(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res, LUA_TMSTypeDef event)
{
  const LUA_TValueTypeDef *tm = LUA_TM_GetTmbyobj(L, p1, event);
  if ((tm->tt_ & 0x0F) == 0)
  {
    tm = LUA_TM_GetTmbyobj(L, p2, event);
  }
  if ((tm->tt_ & 0x0F) == 0)
  {
    *pResult = -1;
    return 0;
  }
  else
  {
    LUA_ByteTypeDef LUA_Value14;
    LUA_StatusTypeDef LUA_Status15 = LUA_TM_CallTMres(&LUA_Value14, L, tm, p1, p2, res);
    if (LUA_Status15 != 0)
    {
      return LUA_Status15;
    }
    *pResult = LUA_Value14;
    return 0;
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_TrybinTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res, LUA_TMSTypeDef event)
{
  int LUA_Value16;
  LUA_StatusTypeDef LUA_Status17 = LUA_PRIVATE_TM_CallbinTM(&LUA_Value16, L, p1, p2, res, event);
  if (LUA_Status17 != 0)
  {
    return LUA_Status17;
  }
  if (__builtin_expect((LUA_Value16 < 0) != 0, 0))
  {
    {
      switch (event)
      {
        {
          case TM_BAND:
            ;

          case TM_BOR:
            ;

          case TM_BXOR:
            ;

          case TM_SHL:
            ;

          case TM_SHR:
            ;

          case TM_BNOT:
            ;
          {
            if (((p1->tt_ & 0x0F) == 3) && ((p2->tt_ & 0x0F) == 3))
            {
              LUA_StatusTypeDef LUA_Status18 = LUA_DEBUG_ToIntError(L, p1, p2);
              if (LUA_Status18 != 0)
              {
                return LUA_Status18;
              }
            }
            else
            {
              LUA_StatusTypeDef LUA_Status19 = LUA_DEBUG_OpintError(L, p1, p2, "perform bitwise operation on");
              if (LUA_Status19 != 0)
              {
                return LUA_Status19;
              }
            }
          }

          default:
            ;
            LUA_StatusTypeDef LUA_Status20 = LUA_DEBUG_OpintError(L, p1, p2, "perform arithmetic on");
            if (LUA_Status20 != 0)
          {
            return LUA_Status20;
          }

        }
      }

    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_TryConcatTM(LUA_StateTypeDef *L)
{
  LUA_StkIdTypeDef p1 = L->top.p - 2;
  int LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_PRIVATE_TM_CallbinTM(&LUA_Value21, L, &p1->val, &(p1 + 1)->val, p1, TM_CONCAT);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  if (__builtin_expect((LUA_Value21 < 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status23 = LUA_DEBUG_ConcatError(L, &p1->val, &(p1 + 1)->val);
    if (LUA_Status23 != 0)
    {
      return LUA_Status23;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_TrybinassocTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, int flip, LUA_StkIdTypeDef res, LUA_TMSTypeDef event)
{
  if (flip)
  {
    LUA_StatusTypeDef LUA_Status24 = LUA_TM_TrybinTM(L, p2, p1, res, event);
    if (LUA_Status24 != 0)
    {
      return LUA_Status24;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status25 = LUA_TM_TrybinTM(L, p1, p2, res, event);
    if (LUA_Status25 != 0)
    {
      return LUA_Status25;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_TrybiniTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, LUA_IntegerTypeDef i2, int flip, LUA_StkIdTypeDef res, LUA_TMSTypeDef event)
{
  LUA_TValueTypeDef aux;
  {
    LUA_TValueTypeDef *io = &aux;
    io->value_.i = i2;
    io->tt_ = 3 | (0 << 4);
  }
  ;
  LUA_StatusTypeDef LUA_Status26 = LUA_TM_TrybinassocTM(L, p1, &aux, flip, res, event);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_CallOrderTM(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_TMSTypeDef event)
{
  int LUA_Value27;
  LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_TM_CallbinTM(&LUA_Value27, L, p1, p2, L->top.p, event);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  int tag = LUA_Value27;
  if (tag >= 0)
  {
    *pResult = !((tag == (1 | (0 << 4))) || ((tag & 0x0F) == 0));
    return 0;
  }
  LUA_StatusTypeDef LUA_Status29 = LUA_DEBUG_OrderError(L, p1, p2);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  *pResult = 0;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_TM_CallOrderiTM(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, int v2, int flip, int isfloat, LUA_TMSTypeDef event)
{
  LUA_TValueTypeDef aux;
  const LUA_TValueTypeDef *p2;
  if (isfloat)
  {
    {
      {
        LUA_TValueTypeDef *io = &aux;
        io->value_.n = (LUA_NumberTypeDef) v2;
        io->tt_ = 3 | (1 << 4);
      }
      ;
    }
  }
  else
  {
    {
      LUA_TValueTypeDef *io = &aux;
      io->value_.i = v2;
      io->tt_ = 3 | (0 << 4);
    }
  }
  ;
  if (flip)
  {
    {
      p2 = p1;
      p1 = &aux;
    }
  }
  else
  {
    p2 = &aux;
  }
  int LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_TM_CallOrderTM(&LUA_Value30, L, p1, p2, event);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  *pResult = LUA_Value30;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TM_Createvarargtab(LUA_StateTypeDef *L, LUA_StkIdTypeDef f, int n)
{
  int i;
  LUA_TValueTypeDef key;
  LUA_TValueTypeDef value;
  LUA_TableTypeDef *LUA_Value32;
  LUA_StatusTypeDef LUA_Status33 = LUA_TABLE_New(&LUA_Value32, L);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  LUA_TableTypeDef *t = LUA_Value32;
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
  LUA_StatusTypeDef LUA_Status34 = LUA_TABLE_ReSize(L, t, (unsigned int) n, 1);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  {
    LUA_TValueTypeDef *io = &key;
    LUA_TStringTypeDef *LUA_Value35;
    LUA_StatusTypeDef LUA_Status36 = LUA_STRING_New(&LUA_Value35, L, "n");
    if (LUA_Status36 != 0)
    {
      return LUA_Status36;
    }
    LUA_TStringTypeDef *x_ = LUA_Value35;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io = &value;
    io->value_.i = n;
    io->tt_ = 3 | (0 << 4);
  }
  ;
  LUA_StatusTypeDef LUA_Status37 = LUA_TABLE_Set(L, t, &key, &value);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_StatusTypeDef LUA_Status39 = LUA_TABLE_SetInt(L, t, i + 1, &(f + i)->val);
      if (LUA_Status39 != 0)
      {
        return LUA_Status39;
      }
      LUA_Continue38:
      {
        i++;
      }

    }

  }
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status40 = LUA_GC_Step(L);
        if (LUA_Status40 != 0)
        {
          return LUA_Status40;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TM_Buildhiddenargs(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, const LUA_ProtoTypeDef *p, int totalargs, int nfixparams, int nextra)
{
  int i;
  ci->u.l.nextraargs = nextra;
  if (__builtin_expect(((L->stack_last.p - L->top.p) <= (p->maxstacksize + 1)) != 0, 0))
  {
    {
      (void) 0;
      int LUA_Value41;
      LUA_StatusTypeDef LUA_Status42 = LUA_DO_GrowStack(&LUA_Value41, L, p->maxstacksize + 1, 1);
      if (LUA_Status42 != 0)
      {
        return LUA_Status42;
      }
      LUA_Value41;
      (void) 0;
    }
  }
  else
  {
    {
      (void) 0;
    }
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(L->top.p++)->val;
    const LUA_TValueTypeDef *io2 = &ci->func.p->val;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    i = 1;
    while (1)
    {
      if (!(i <= nfixparams))
        break;
      {
        {
          LUA_TValueTypeDef *io1 = &(L->top.p++)->val;
          const LUA_TValueTypeDef *io2 = &(ci->func.p + i)->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        (&(ci->func.p + i)->val)->tt_ = 0 | (0 << 4);
      }
      LUA_Continue43:
      {
        i++;
      }

    }

  }
  ci->func.p += totalargs + 1;
  ci->top.p += totalargs + 1;
  return 0;
}


LUA_StatusTypeDef LUA_TM_Adjustvarargs(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, const LUA_ProtoTypeDef *p)
{
  int totalargs = ((int) (L->top.p - ci->func.p)) - 1;
  int nfixparams = p->numparams;
  int nextra = totalargs - nfixparams;
  if (p->flag & 2)
  {
    {
      (void) 0;
      LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_TM_Createvarargtab(L, (ci->func.p + nfixparams) + 1, nextra);
      if (LUA_Status44 != 0)
      {
        return LUA_Status44;
      }
      {
        LUA_TValueTypeDef *io1 = &((ci->func.p + nfixparams) + 1)->val;
        const LUA_TValueTypeDef *io2 = &(L->top.p - 1)->val;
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
      LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_TM_Buildhiddenargs(L, ci, p, totalargs, nfixparams, nextra);
      if (LUA_Status45 != 0)
      {
        return LUA_Status45;
      }
      (&((ci->func.p + nfixparams) + 1)->val)->tt_ = 0 | (0 << 4);
      (void) 0;
    }
  }
  return 0;
}


void LUA_TM_GetVararg(LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef ra, LUA_TValueTypeDef *rc)
{
  int nextra = ci->u.l.nextraargs;
  LUA_IntegerTypeDef n;
  int LUA_Value46;
  if (__builtin_expect((rc->tt_ == (3 | (0 << 4))) != 0, 1))
  {
    (void) 0;
    *(&n) = rc->value_.i;
    LUA_Value46 = 1;
  }
  else
  {
    LUA_Value46 = LUA_VM_ToIntegerNs(rc, &n, F2Ieq);
  }
  if (LUA_Value46)
  {
    {
      if ((((LUA_UnsignedTypeDef) n) - 1) < ((unsigned int) nextra))
      {
        {
          LUA_StkIdTypeDef slot = ((ci->func.p - nextra) + ((int) n)) - 1;
          {
            LUA_TValueTypeDef *io1 = &ra->val;
            const LUA_TValueTypeDef *io2 = &slot->val;
            io1->value_ = io2->value_;
            io1->tt_ = io2->tt_;
            (void) ((LUA_StateTypeDef *) 0);
            (void) 0;
            (void) 0;
          }
          ;
          return;
        }
      }
    }
  }
  else
  {
    if ((rc->tt_ & 0x0F) == 4)
    {
      {
        size_t len;
        (void) 0;
        (void) 0;
        char *LUA_Value47;
        if (((LUA_TStringTypeDef *) rc->value_.gc)->shrlen >= 0)
        {
          (void) 0;
          (void) 0;
          (void) (len = (size_t) ((LUA_TStringTypeDef *) rc->value_.gc)->shrlen);
          (void) 0;
          (void) 0;
          LUA_Value47 = (char *) (&((LUA_TStringTypeDef *) rc->value_.gc)->contents);
        }
        else
        {
          (void) 0;
          (void) 0;
          (void) (len = ((LUA_TStringTypeDef *) rc->value_.gc)->u.lnglen);
          (void) 0;
          (void) 0;
          LUA_Value47 = ((LUA_TStringTypeDef *) rc->value_.gc)->contents;
        }
        const char *s = LUA_Value47;
        if ((len == 1) && (s[0] == 'n'))
        {
          {
            {
              LUA_TValueTypeDef *io = &ra->val;
              io->value_.i = nextra;
              io->tt_ = 3 | (0 << 4);
            }
            ;
            return;
          }
        }
      }
    }
  }
  (&ra->val)->tt_ = 0 | (0 << 4);
}


static LUA_StatusTypeDef LUA_PRIVATE_TM_Getnumargs(int *pResult, LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_TableTypeDef *h)
{
  if (h == 0)
  {
    *pResult = ci->u.l.nextraargs;
    return 0;
  }
  else
  {
    {
      LUA_TValueTypeDef res;
      LUA_TStringTypeDef *LUA_Value48;
      LUA_StatusTypeDef LUA_Status49 = LUA_STRING_New(&LUA_Value48, L, "n");
      if (LUA_Status49 != 0)
      {
        return LUA_Status49;
      }
      int LUA_Value50 = !(!(LUA_TABLE_GetShortstr(h, LUA_Value48, &res) != (3 | (0 << 4))));
      if (!LUA_Value50)
      {
        (void) 0;
        LUA_Value50 = !(!(((LUA_UnsignedTypeDef) (&res)->value_.i) > ((unsigned int) (2147483647 / 2))));
      }
      if (LUA_Value50)
      {
        LUA_StatusTypeDef LUA_Status51 = LUA_DEBUG_RunError(L, "vararg table has no proper 'n'");
        if (LUA_Status51 != 0)
        {
          return LUA_Status51;
        }
      }
      (void) 0;
      *pResult = (int) (&res)->value_.i;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TM_GetVarargs(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef where, int wanted, int vatab)
{
  LUA_TableTypeDef *LUA_Value52;
  if (vatab < 0)
  {
    LUA_Value52 = 0;
  }
  else
  {
    (void) 0;
    (void) 0;
    LUA_Value52 = (LUA_TableTypeDef *) (&((ci->func.p + vatab) + 1)->val)->value_.gc;
  }
  LUA_TableTypeDef *h = LUA_Value52;
  int LUA_Value53;
  LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_TM_Getnumargs(&LUA_Value53, L, ci, h);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  int nargs = LUA_Value53;
  int i;
  int touse;
  if (wanted < 0)
  {
    {
      touse = (wanted = nargs);
      if (__builtin_expect(((L->stack_last.p - L->top.p) <= nargs) != 0, 0))
      {
        {
          ptrdiff_t t__ = ((char *) where) - ((char *) L->stack.p);
          int LUA_Value55;
          LUA_StatusTypeDef LUA_Status56 = LUA_DO_GrowStack(&LUA_Value55, L, nargs, 1);
          if (LUA_Status56 != 0)
          {
            return LUA_Status56;
          }
          LUA_Value55;
          where = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
        }
      }
      else
      {
        {
          (void) 0;
        }
      }
      ;
      L->top.p = where + nargs;
    }
  }
  else
  {
    touse = (nargs > wanted) ? (wanted) : (nargs);
  }
  if (h == 0)
  {
    {
      {
        i = 0;
        while (1)
        {
          if (!(i < touse))
            break;
          {
            LUA_TValueTypeDef *io1 = &(where + i)->val;
            const LUA_TValueTypeDef *io2 = &((ci->func.p - nargs) + i)->val;
            io1->value_ = io2->value_;
            io1->tt_ = io2->tt_;
            (void) L;
            (void) 0;
            (void) 0;
          }
          LUA_Continue57:
          {
            i++;
          }

        }

      }
      ;
    }
  }
  else
  {
    {
      {
        i = 0;
        while (1)
        {
          if (!(i < touse))
            break;
          {
            LUA_ByteTypeDef tag = LUA_TABLE_GetInt(h, i + 1, &(where + i)->val);
            if ((tag & 0x0F) == 0)
            {
              (&(where + i)->val)->tt_ = 0 | (0 << 4);
            }
          }
          LUA_Continue58:
          {
            i++;
          }

        }

      }
    }
  }
  {
    while (1)
    {
      if (!(i < wanted))
        break;
      (&(where + i)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue59:
      {
        i++;
      }

    }

  }
  return 0;
}

