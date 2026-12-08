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
void LUA_DO_SetErrorObj(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode, LUA_StkIdTypeDef oldtop)
{
  if (errcode == 4)
  {
    {
      {
        LUA_TValueTypeDef *io = &oldtop->val;
        LUA_TStringTypeDef *x_ = L->l_G->memerrmsg;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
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
      {
        LUA_TValueTypeDef *io1 = &oldtop->val;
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
  L->top.p = oldtop + 1;
}


LUA_StatusTypeDef LUA_DO_RaiseStatus(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode)
{
  (void) L;
  return errcode;
}


LUA_StatusTypeDef LUA_DO_ReturnToBase(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode)
{
  (void) L;
  return LUA_CONTROL_RETURN_TO_BASE | errcode;
}


LUA_StatusTypeDef LUA_DO_RunProtected(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_PfuncTypeDef f, void *ud)
{
  unsigned int oldnCcalls = L->nCcalls;
  unsigned int previousDispatch = L->VMDispatchEnabled;
  L->VMDispatchEnabled = 0;
  L->ProtectedDepth++;
  int status = f(L, ud);
  L->VMDispatchEnabled = previousDispatch;
  L->ProtectedDepth--;
  L->nCcalls = oldnCcalls;
  if (((status & LUA_CONTROL_RETURN_TO_BASE) != 0) && (L->ProtectedDepth != 0))
    return status;
  *pResult = status & 255;
  return 0;
}


LUA_StatusTypeDef LUA_DO_Errerr(LUA_StateTypeDef *L)
{
  LUA_TStringTypeDef *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_STRING_NewLstr(&LUA_Value1, L, "error in error handling", ((sizeof("error in error handling")) / (sizeof(char))) - 1);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_TStringTypeDef *msg = LUA_Value1;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_TStringTypeDef *x_ = msg;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  L->top.p++;
  LUA_StatusTypeDef LUA_Status3 = LUA_DO_RaiseStatus(L, 5);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DO_CheckMinStack(int *pResult, LUA_StateTypeDef *L)
{
  if ((L->nCcalls & 0xffff) >= (LUA_MAX_C_CALL_DEPTH - 2))
  {
    *pResult = 0;
    return 0;
  }
  int LUA_Value6 = !(!(L->ci->next == 0));
  if (LUA_Value6)
  {
    LUA_CallInfoTypeDef *LUA_Value4;
    LUA_StatusTypeDef LUA_Status5 = LUA_STATE_ExtendCI(&LUA_Value4, L, 0);
    if (LUA_Status5 != 0)
    {
      return LUA_Status5;
    }
    LUA_Value6 = !(!(LUA_Value4 == 0));
  }
  if (LUA_Value6)
  {
    *pResult = 0;
    return 0;
  }
  int LUA_Value9 = !(!(L->ci->next->next == 0));
  if (LUA_Value9)
  {
    LUA_CallInfoTypeDef *LUA_Value7;
    LUA_StatusTypeDef LUA_Status8 = LUA_STATE_ExtendCI(&LUA_Value7, L, 0);
    if (LUA_Status8 != 0)
    {
      return LUA_Status8;
    }
    LUA_Value9 = !(!(LUA_Value7 == 0));
  }
  if (LUA_Value9)
  {
    *pResult = 0;
    return 0;
  }
  if ((L->stack_last.p - L->top.p) >= (2 * 20))
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    int LUA_Value10;
    LUA_StatusTypeDef LUA_Status11 = LUA_DO_GrowStack(&LUA_Value10, L, 2 * 20, 0);
    if (LUA_Status11 != 0)
    {
      return LUA_Status11;
    }
    *pResult = LUA_Value10;
    return 0;
  }
  return 0;
}


static void LUA_PRIVATE_DO_Relstack(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci;
  LUA_UpValTypeDef *up;
  L->top.offset = ((char *) L->top.p) - ((char *) L->stack.p);
  L->tbclist.offset = ((char *) L->tbclist.p) - ((char *) L->stack.p);
  {
    up = L->openupval;
    while (1)
    {
      if (!(up != 0))
        break;
      (void) 0;
      up->v.offset = ((char *) ((LUA_StkIdTypeDef) up->v.p)) - ((char *) L->stack.p);
      LUA_Continue12:
      {
        up = up->u.open.next;
      }

    }

  }
  {
    ci = L->ci;
    while (1)
    {
      if (!(ci != 0))
        break;
      {
        ci->top.offset = ((char *) ci->top.p) - ((char *) L->stack.p);
        ci->func.offset = ((char *) ci->func.p) - ((char *) L->stack.p);
      }
      LUA_Continue13:
      {
        ci = ci->previous;
      }

    }

  }
}


static void LUA_PRIVATE_DO_Correctstack(LUA_StateTypeDef *L, LUA_StkIdTypeDef oldstack)
{
  LUA_CallInfoTypeDef *ci;
  LUA_UpValTypeDef *up;
  (void) oldstack;
  L->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + L->top.offset);
  L->tbclist.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + L->tbclist.offset);
  {
    up = L->openupval;
    while (1)
    {
      if (!(up != 0))
        break;
      up->v.p = &((LUA_StkIdTypeDef) (((char *) L->stack.p) + up->v.offset))->val;
      LUA_Continue14:
      {
        up = up->u.open.next;
      }

    }

  }
  {
    ci = L->ci;
    while (1)
    {
      if (!(ci != 0))
        break;
      {
        ci->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + ci->top.offset);
        ci->func.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + ci->func.offset);
        if (!(ci->callstatus & (1u << (12 + 3))))
        {
          ci->u.l.trap = 1;
        }
      }
      LUA_Continue15:
      {
        ci = ci->previous;
      }

    }

  }
}


LUA_StatusTypeDef LUA_DO_ReAllocStack(int *pResult, LUA_StateTypeDef *L, int newsize, int raiseerror)
{
  int oldsize = (int) (L->stack_last.p - L->stack.p);
  int i;
  LUA_StkIdTypeDef newstack;
  LUA_StkIdTypeDef oldstack = L->stack.p;
  LUA_ByteTypeDef oldgcstop = L->l_G->gcstopem;
  (void) 0;
  LUA_PRIVATE_DO_Relstack(L);
  L->l_G->gcstopem = 1;
  void *LUA_Value16;
  LUA_StatusTypeDef LUA_Status17 = LUA_MEM_ReAlloc(&LUA_Value16, L, oldstack, ((size_t) (oldsize + 5)) * (sizeof(LUA_StackValueTypeDef)), ((size_t) (newsize + 5)) * (sizeof(LUA_StackValueTypeDef)));
  if (LUA_Status17 != 0)
  {
    return LUA_Status17;
  }
  newstack = (LUA_StackValueTypeDef *) LUA_Value16;
  L->l_G->gcstopem = oldgcstop;
  if (__builtin_expect((newstack == 0) != 0, 0))
  {
    {
      LUA_PRIVATE_DO_Correctstack(L, oldstack);
      if (raiseerror)
      {
        LUA_StatusTypeDef LUA_Status18 = LUA_DO_RaiseStatus(L, 4);
        if (LUA_Status18 != 0)
        {
          return LUA_Status18;
        }
      }
      else
      {
        *pResult = 0;
        return 0;
      }
    }
  }
  L->stack.p = newstack;
  LUA_PRIVATE_DO_Correctstack(L, oldstack);
  L->stack_last.p = L->stack.p + newsize;
  {
    i = oldsize + 5;
    while (1)
    {
      if (!(i < (newsize + 5)))
        break;
      (&(newstack + i)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue19:
      {
        i++;
      }

    }

  }
  *pResult = 1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_DO_GrowStack(int *pResult, LUA_StateTypeDef *L, int n, int raiseerror)
{
  int size = (int) (L->stack_last.p - L->stack.p);
  if (__builtin_expect((size > ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)))) != 0, 0))
  {
    {
      (void) 0;
      if (raiseerror)
      {
        LUA_StatusTypeDef LUA_Status20 = LUA_DO_Errerr(L);
        if (LUA_Status20 != 0)
        {
          return LUA_Status20;
        }
      }
      *pResult = 0;
      return 0;
    }
  }
  else
  {
    if (n < ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))))
    {
      {
        int newsize = size + (size >> 1);
        int needed = ((int) (L->top.p - L->stack.p)) + n;
        if (newsize > ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))))
        {
          newsize = (int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200));
        }
        if (newsize < needed)
        {
          newsize = needed;
        }
        if (__builtin_expect((newsize <= ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)))) != 0, 1))
        {
          int LUA_Value21;
          LUA_StatusTypeDef LUA_Status22 = LUA_DO_ReAllocStack(&LUA_Value21, L, newsize, raiseerror);
          if (LUA_Status22 != 0)
          {
            return LUA_Status22;
          }
          *pResult = LUA_Value21;
          return 0;
        }
      }
    }
  }
  int LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_DO_ReAllocStack(&LUA_Value23, L, ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))) + 200, raiseerror);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_Value23;
  if (raiseerror)
  {
    LUA_StatusTypeDef LUA_Status25 = LUA_DEBUG_RunError(L, "stack overflow");
    if (LUA_Status25 != 0)
    {
      return LUA_Status25;
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Stackinuse(int *pResult, LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci;
  int res;
  LUA_StkIdTypeDef lim = L->top.p;
  {
    ci = L->ci;
    while (1)
    {
      if (!(ci != 0))
        break;
      {
        if (lim < ci->top.p)
        {
          lim = ci->top.p;
        }
      }
      LUA_Continue26:
      {
        ci = ci->previous;
      }

    }

  }
  (void) 0;
  res = ((int) (lim - L->stack.p)) + 1;
  if (res < 20)
  {
    res = 20;
  }
  *pResult = res;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_DO_ShrinkStack(LUA_StateTypeDef *L)
{
  int LUA_Value27;
  LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_DO_Stackinuse(&LUA_Value27, L);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  int inuse = LUA_Value27;
  int max = (inuse > (((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))) / 3)) ? ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))) : (inuse * 3);
  if ((inuse <= ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)))) && (((int) (L->stack_last.p - L->stack.p)) > max))
  {
    {
      int nsize = (inuse > (((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))) / 2)) ? ((int) ((1000000 < ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200)) ? (1000000) : ((((size_t) (~((size_t) 0))) / (sizeof(LUA_StackValueTypeDef))) - 200))) : (inuse * 2);
      int LUA_Value29;
      LUA_StatusTypeDef LUA_Status30 = LUA_DO_ReAllocStack(&LUA_Value29, L, nsize, 0);
      if (LUA_Status30 != 0)
      {
        return LUA_Status30;
      }
      LUA_Value29;
    }
  }
  else
  {
    (void) 0;
  }
  LUA_STATE_ShrinkCI(L);
  return 0;
}


LUA_StatusTypeDef LUA_DO_Hook(LUA_StateTypeDef *L, int event, int line, int ftransfer, int ntransfer)
{
  LUA_HookTypeDef hook = L->hook;
  if (hook && L->allowhook)
  {
    {
      LUA_CallInfoTypeDef *ci = L->ci;
      ptrdiff_t top = ((char *) L->top.p) - ((char *) L->stack.p);
      ptrdiff_t ci_top = ((char *) ci->top.p) - ((char *) L->stack.p);
      LUA_DebugTypeDef ar;
      ar.event = event;
      ar.currentline = line;
      ar.i_ci = ci;
      L->transferinfo.ftransfer = ftransfer;
      L->transferinfo.ntransfer = ntransfer;
      if ((!(ci->callstatus & (1u << (12 + 3)))) && (L->top.p < ci->top.p))
      {
        L->top.p = ci->top.p;
      }
      if (__builtin_expect(((L->stack_last.p - L->top.p) <= 20) != 0, 0))
      {
        {
          (void) 0;
          int LUA_Value31;
          LUA_StatusTypeDef LUA_Status32 = LUA_DO_GrowStack(&LUA_Value31, L, 20, 1);
          if (LUA_Status32 != 0)
          {
            return LUA_Status32;
          }
          LUA_Value31;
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
      if (ci->top.p < (L->top.p + 20))
      {
        ci->top.p = L->top.p + 20;
      }
      L->allowhook = 0;
      ci->callstatus |= ((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1;
      (void) 0;
      unsigned int LUA_Dispatch33 = L->VMDispatchEnabled;
      L->VMDispatchEnabled = 0;
      LUA_StatusTypeDef LUA_Status34 = (*hook)(L, &ar);
      L->VMDispatchEnabled = LUA_Dispatch33;
      if (LUA_Status34 != 0)
      {
        return LUA_Status34;
      }
      (void) 0;
      (void) 0;
      L->allowhook = 1;
      ci->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + ci_top);
      L->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + top);
      ci->callstatus &= ~(((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1);
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_DO_HookCall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci)
{
  L->oldpc = 0;
  if (L->hookmask & (1 << 0))
  {
    {
      int event = (ci->callstatus & (((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1)) ? (4) : (0);
      (void) 0;
      (void) 0;
      LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p;
      ci->u.l.savedpc++;
      LUA_StatusTypeDef LUA_Status35 = LUA_DO_Hook(L, event, -1, 1, p->numparams);
      if (LUA_Status35 != 0)
      {
        return LUA_Status35;
      }
      ci->u.l.savedpc--;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Rethook(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, int nres)
{
  if (L->hookmask & (1 << 1))
  {
    {
      LUA_StkIdTypeDef firstres = L->top.p - nres;
      int delta = 0;
      int ftransfer;
      if (!(ci->callstatus & (1u << (12 + 3))))
      {
        {
          (void) 0;
          (void) 0;
          LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p;
          if (p->flag & 1)
          {
            delta = (ci->u.l.nextraargs + p->numparams) + 1;
          }
        }
      }
      ci->func.p += delta;
      ftransfer = (int) (firstres - ci->func.p);
      LUA_StatusTypeDef LUA_Status36 = LUA_DO_Hook(L, 1, -1, ftransfer, nres);
      if (LUA_Status36 != 0)
      {
        return LUA_Status36;
      }
      ci->func.p -= delta;
    }
  }
  if (!((ci = ci->previous)->callstatus & (1u << (12 + 3))))
  {
    (void) 0;
    (void) 0;
    L->oldpc = ((int) (ci->u.l.savedpc - (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p->code)) - 1;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_TryfuncTM(unsigned *pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef func, unsigned status)
{
  const LUA_TValueTypeDef *tm;
  LUA_StkIdTypeDef p;
  tm = LUA_TM_GetTmbyobj(L, &func->val, TM_CALL);
  if (__builtin_expect(((tm->tt_ & 0x0F) == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status37 = LUA_DEBUG_CallError(L, &func->val);
    if (LUA_Status37 != 0)
    {
      return LUA_Status37;
    }
  }
  {
    p = L->top.p;
    while (1)
    {
      if (!(p > func))
        break;
      {
        LUA_TValueTypeDef *io1 = &p->val;
        const LUA_TValueTypeDef *io2 = &(p - 1)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      LUA_Continue38:
      {
        p--;
      }

    }

  }
  ;
  L->top.p++;
  {
    LUA_TValueTypeDef *io1 = &func->val;
    const LUA_TValueTypeDef *io2 = tm;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  if ((status & (0xfu << 8)) == (0xfu << 8))
  {
    LUA_StatusTypeDef LUA_Status39 = LUA_DEBUG_RunError(L, "'__call' chain too long");
    if (LUA_Status39 != 0)
    {
      return LUA_Status39;
    }
  }
  *pResult = status + (1u << 8);
  return 0;
  return 0;
}


inline static void LUA_PRIVATE_DO_Genmoveresults(LUA_StateTypeDef *L, LUA_StkIdTypeDef res, int nres, int wanted)
{
  LUA_StkIdTypeDef firstresult = L->top.p - nres;
  int i;
  if (nres > wanted)
  {
    nres = wanted;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < nres))
        break;
      {
        LUA_TValueTypeDef *io1 = &(res + i)->val;
        const LUA_TValueTypeDef *io2 = &(firstresult + i)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      LUA_Continue40:
      {
        i++;
      }

    }

  }
  ;
  {
    while (1)
    {
      if (!(i < wanted))
        break;
      (&(res + i)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue41:
      {
        i++;
      }

    }

  }
  L->top.p = res + wanted;
}


inline static LUA_StatusTypeDef LUA_PRIVATE_DO_Moveresults(LUA_StateTypeDef *L, LUA_StkIdTypeDef res, int nres, LUA_UInt32TypeDef fwanted)
{
  switch (fwanted)
  {
    {
      case 0 + 1:
        ;
        L->top.p = res;
        return 0;

      case 1 + 1:
        ;
        if (nres == 0)
      {
        (&res->val)->tt_ = 0 | (0 << 4);
      }
      else
      {
        {
          LUA_TValueTypeDef *io1 = &res->val;
          const LUA_TValueTypeDef *io2 = &(L->top.p - nres)->val;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
      }
        ;
        L->top.p = res + 1;
        return 0;

      case (-1) + 1:
        ;
        LUA_PRIVATE_DO_Genmoveresults(L, res, nres, nres);
        break;

      default:
        ;
      {
        int wanted = ((int) (fwanted & 0xffu)) - 1;
        if (fwanted & (((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1))
        {
          {
            L->ci->u2.nres = nres;
            L->ci->callstatus |= (((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1;
            LUA_StkIdTypeDef LUA_Value42;
            LUA_StatusTypeDef LUA_Status43 = LUA_FUNC_Close(&LUA_Value42, L, res, 5 + 1, 1);
            if (LUA_Status43 != 0)
            {
              return LUA_Status43;
            }
            res = LUA_Value42;
            L->ci->callstatus &= ~((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1);
            if (L->hookmask)
            {
              {
                ptrdiff_t savedres = ((char *) res) - ((char *) L->stack.p);
                LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_DO_Rethook(L, L->ci, nres);
                if (LUA_Status44 != 0)
                {
                  return LUA_Status44;
                }
                res = (LUA_StkIdTypeDef) (((char *) L->stack.p) + savedres);
              }
            }
            if (wanted == (-1))
            {
              wanted = nres;
            }
          }
        }
        LUA_PRIVATE_DO_Genmoveresults(L, res, nres, wanted);
        break;
      }

    }
  }

  return 0;
}


LUA_StatusTypeDef LUA_DO_PosCall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, int nres)
{
  LUA_UInt32TypeDef fwanted = ci->callstatus & ((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) | 0xffu);
  if (__builtin_expect(L->hookmask != 0, 0) && (!(fwanted & (((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1))))
  {
    LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_DO_Rethook(L, ci, nres);
    if (LUA_Status45 != 0)
    {
      return LUA_Status45;
    }
  }
  LUA_StatusTypeDef LUA_Status46 = LUA_PRIVATE_DO_Moveresults(L, ci->func.p, nres, fwanted);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  (void) 0;
  L->ci = ci->previous;
  return 0;
}


inline static LUA_StatusTypeDef LUA_PRIVATE_DO_PrepCallInfo(LUA_CallInfoTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef func, unsigned status, LUA_StkIdTypeDef top)
{
  struct LUA_CallInfoTypeDef *LUA_Value49;
  if (L->ci->next)
  {
    LUA_Value49 = L->ci->next;
  }
  else
  {
    LUA_CallInfoTypeDef *LUA_Value47;
    LUA_StatusTypeDef LUA_Status48 = LUA_STATE_ExtendCI(&LUA_Value47, L, 1);
    if (LUA_Status48 != 0)
    {
      return LUA_Status48;
    }
    LUA_Value49 = LUA_Value47;
  }
  LUA_CallInfoTypeDef *ci = L->ci = LUA_Value49;
  ci->func.p = func;
  (void) 0;
  ci->callstatus = status;
  ci->top.p = top;
  *pResult = ci;
  return 0;
  return 0;
}


inline static LUA_StatusTypeDef LUA_PRIVATE_DO_PrecallC(int *pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef func, unsigned status, LUA_CFunctionTypeDef f)
{
  int n;
  LUA_CallInfoTypeDef *ci;
  if (__builtin_expect(((L->stack_last.p - L->top.p) <= 20) != 0, 0))
  {
    {
      ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
      int LUA_Value50;
      LUA_StatusTypeDef LUA_Status51 = LUA_DO_GrowStack(&LUA_Value50, L, 20, 1);
      if (LUA_Status51 != 0)
      {
        return LUA_Status51;
      }
      LUA_Value50;
      func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
    }
  }
  else
  {
    {
      (void) 0;
    }
  }
  ;
  LUA_CallInfoTypeDef *LUA_Value52;
  LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_DO_PrepCallInfo(&LUA_Value52, L, func, status | (1u << (12 + 3)), L->top.p + 20);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  L->ci = (ci = LUA_Value52);
  (void) 0;
  if (__builtin_expect((L->hookmask & (1 << 0)) != 0, 0))
  {
    {
      int narg = ((int) (L->top.p - func)) - 1;
      LUA_StatusTypeDef LUA_Status54 = LUA_DO_Hook(L, 0, -1, 1, narg);
      if (LUA_Status54 != 0)
      {
        return LUA_Status54;
      }
    }
  }
  (void) 0;
  unsigned int LUA_Dispatch55 = L->VMDispatchEnabled;
  L->VMDispatchEnabled = 0;
  int LUA_Value56;
  LUA_StatusTypeDef LUA_Status57 = (*f)(&LUA_Value56, L);
  L->VMDispatchEnabled = LUA_Dispatch55;
  if (LUA_Status57 != 0)
  {
    return LUA_Status57;
  }
  n = LUA_Value56;
  (void) 0;
  (void) L;
  (void) 0;
  LUA_StatusTypeDef LUA_Status58 = LUA_DO_PosCall(L, ci, n);
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  *pResult = n;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_DO_PretailCall(int *pResult, LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef func, int narg1, int delta)
{
  unsigned status = (-1) + 1;
  retry:
  {
    switch ((&func->val)->tt_ & 0x3F)
    {
      {
        case 6 | (2 << 4):
          ;
          (void) 0;
          (void) 0;
          int LUA_Value59;
          LUA_StatusTypeDef LUA_Status60 = LUA_PRIVATE_DO_PrecallC(&LUA_Value59, L, func, status, (&((LUA_ClosureTypeDef *) (&func->val)->value_.gc)->c)->f);
          if (LUA_Status60 != 0)
        {
          return LUA_Status60;
        }
          *pResult = LUA_Value59;
          return 0;

        case 6 | (1 << 4):
          ;
          (void) 0;
          int LUA_Value61;
          LUA_StatusTypeDef LUA_Status62 = LUA_PRIVATE_DO_PrecallC(&LUA_Value61, L, func, status, (&func->val)->value_.f);
          if (LUA_Status62 != 0)
        {
          return LUA_Status62;
        }
          *pResult = LUA_Value61;
          return 0;

        case 6 | (0 << 4):
          ;
        {
          (void) 0;
          (void) 0;
          LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&func->val)->value_.gc)->l)->p;
          int fsize = p->maxstacksize;
          int nfixparams = p->numparams;
          int i;
          if (__builtin_expect(((L->stack_last.p - L->top.p) <= (fsize - delta)) != 0, 0))
          {
            {
              ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
              int LUA_Value63;
              LUA_StatusTypeDef LUA_Status64 = LUA_DO_GrowStack(&LUA_Value63, L, fsize - delta, 1);
              if (LUA_Status64 != 0)
              {
                return LUA_Status64;
              }
              LUA_Value63;
              func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
            }
          }
          else
          {
            {
              (void) 0;
            }
          }
          ;
          ci->func.p -= delta;
          {
            i = 0;
            while (1)
            {
              if (!(i < narg1))
                break;
              {
                LUA_TValueTypeDef *io1 = &(ci->func.p + i)->val;
                const LUA_TValueTypeDef *io2 = &(func + i)->val;
                io1->value_ = io2->value_;
                io1->tt_ = io2->tt_;
                (void) L;
                (void) 0;
                (void) 0;
              }
              LUA_Continue65:
              {
                i++;
              }

            }

          }
          ;
          func = ci->func.p;
          {
            while (1)
            {
              if (!(narg1 <= nfixparams))
                break;
              (&(func + narg1)->val)->tt_ = 0 | (0 << 4);
              LUA_Continue66:
              {
                narg1++;
              }

            }

          }
          ci->top.p = (func + 1) + fsize;
          (void) 0;
          ci->u.l.savedpc = p->code;
          ci->callstatus |= ((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1;
          L->top.p = func + narg1;
          *pResult = -1;
          return 0;
        }

        default:
          ;
        {
          if (__builtin_expect(((L->stack_last.p - L->top.p) <= 1) != 0, 0))
          {
            {
              ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
              int LUA_Value67;
              LUA_StatusTypeDef LUA_Status68 = LUA_DO_GrowStack(&LUA_Value67, L, 1, 1);
              if (LUA_Status68 != 0)
              {
                return LUA_Status68;
              }
              LUA_Value67;
              func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
            }
          }
          else
          {
            {
              (void) 0;
            }
          }
          ;
          unsigned LUA_Value69;
          LUA_StatusTypeDef LUA_Status70 = LUA_PRIVATE_DO_TryfuncTM(&LUA_Value69, L, func, status);
          if (LUA_Status70 != 0)
          {
            return LUA_Status70;
          }
          status = LUA_Value69;
          narg1++;
          goto retry;
        }

      }
    }

  }

  return 0;
}


LUA_StatusTypeDef LUA_DO_PreCall(LUA_CallInfoTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nresults)
{
  unsigned status = (unsigned int) (nresults + 1);
  (void) 0;
  retry:
  {
    switch ((&func->val)->tt_ & 0x3F)
    {
      {
        case 6 | (2 << 4):
          ;
          (void) 0;
          (void) 0;
          int LUA_Value71;
          LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_DO_PrecallC(&LUA_Value71, L, func, status, (&((LUA_ClosureTypeDef *) (&func->val)->value_.gc)->c)->f);
          if (LUA_Status72 != 0)
        {
          return LUA_Status72;
        }
          LUA_Value71;
          *pResult = 0;
          return 0;

        case 6 | (1 << 4):
          ;
          (void) 0;
          int LUA_Value73;
          LUA_StatusTypeDef LUA_Status74 = LUA_PRIVATE_DO_PrecallC(&LUA_Value73, L, func, status, (&func->val)->value_.f);
          if (LUA_Status74 != 0)
        {
          return LUA_Status74;
        }
          LUA_Value73;
          *pResult = 0;
          return 0;

        case 6 | (0 << 4):
          ;
        {
          LUA_CallInfoTypeDef *ci;
          (void) 0;
          (void) 0;
          LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&func->val)->value_.gc)->l)->p;
          int narg = ((int) (L->top.p - func)) - 1;
          int nfixparams = p->numparams;
          int fsize = p->maxstacksize;
          if (__builtin_expect(((L->stack_last.p - L->top.p) <= fsize) != 0, 0))
          {
            {
              ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
              int LUA_Value75;
              LUA_StatusTypeDef LUA_Status76 = LUA_DO_GrowStack(&LUA_Value75, L, fsize, 1);
              if (LUA_Status76 != 0)
              {
                return LUA_Status76;
              }
              LUA_Value75;
              func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
            }
          }
          else
          {
            {
              (void) 0;
            }
          }
          ;
          LUA_CallInfoTypeDef *LUA_Value77;
          LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_DO_PrepCallInfo(&LUA_Value77, L, func, status, (func + 1) + fsize);
          if (LUA_Status78 != 0)
          {
            return LUA_Status78;
          }
          L->ci = (ci = LUA_Value77);
          ci->u.l.savedpc = p->code;
          {
            while (1)
            {
              if (!(narg < nfixparams))
                break;
              (&(L->top.p++)->val)->tt_ = 0 | (0 << 4);
              LUA_Continue79:
              {
                narg++;
              }

            }

          }
          (void) 0;
          *pResult = ci;
          return 0;
        }

        default:
          ;
        {
          if (__builtin_expect(((L->stack_last.p - L->top.p) <= 1) != 0, 0))
          {
            {
              ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
              int LUA_Value80;
              LUA_StatusTypeDef LUA_Status81 = LUA_DO_GrowStack(&LUA_Value80, L, 1, 1);
              if (LUA_Status81 != 0)
              {
                return LUA_Status81;
              }
              LUA_Value80;
              func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
            }
          }
          else
          {
            {
              (void) 0;
            }
          }
          ;
          unsigned LUA_Value82;
          LUA_StatusTypeDef LUA_Status83 = LUA_PRIVATE_DO_TryfuncTM(&LUA_Value82, L, func, status);
          if (LUA_Status83 != 0)
          {
            return LUA_Status83;
          }
          status = LUA_Value82;
          goto retry;
        }

      }
    }

  }

  return 0;
}


inline static LUA_StatusTypeDef LUA_PRIVATE_DO_Ccall(LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults, LUA_UInt32TypeDef inc)
{
  LUA_CallInfoTypeDef *ci;
  L->nCcalls += inc;
  if (__builtin_expect(((L->nCcalls & 0xffff) >= LUA_MAX_C_CALL_DEPTH) != 0, 0))
  {
    {
      if (__builtin_expect(((L->stack_last.p - L->top.p) <= 0) != 0, 0))
      {
        {
          ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
          int LUA_Value84;
          LUA_StatusTypeDef LUA_Status85 = LUA_DO_GrowStack(&LUA_Value84, L, 0, 1);
          if (LUA_Status85 != 0)
          {
            return LUA_Status85;
          }
          LUA_Value84;
          func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
        }
      }
      else
      {
        {
          (void) 0;
        }
      }
      ;
      LUA_StatusTypeDef LUA_Status86 = LUA_STATE_CheckCStack(L);
      if (LUA_Status86 != 0)
      {
        return LUA_Status86;
      }
    }
  }
  LUA_CallInfoTypeDef *LUA_Value87;
  LUA_StatusTypeDef LUA_Status88 = LUA_DO_PreCall(&LUA_Value87, L, func, nResults);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  if ((ci = LUA_Value87) != 0)
  {
    {
      ci->callstatus |= ((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1;
      LUA_StatusTypeDef LUA_Status89 = LUA_VM_ExecUte(L, ci);
      if (LUA_Status89 != 0)
      {
        return LUA_Status89;
      }
    }
  }
  L->nCcalls -= inc;
  return 0;
}


LUA_StatusTypeDef LUA_DO_Call(LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults)
{
  LUA_CallInfoTypeDef *caller = L->ci;
  if (L->VMDispatchEnabled && (!(caller->callstatus & ((1u << (12 + 3)) | (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1)))))
  {
    {
      LUA_CallInfoTypeDef *callee;
      L->nCcalls++;
      if (__builtin_expect(((L->nCcalls & 0xffff) >= LUA_MAX_C_CALL_DEPTH) != 0, 0))
      {
        {
          if (__builtin_expect(((L->stack_last.p - L->top.p) <= 0) != 0, 0))
          {
            {
              ptrdiff_t t__ = ((char *) func) - ((char *) L->stack.p);
              int LUA_Value90;
              LUA_StatusTypeDef LUA_Status91 = LUA_DO_GrowStack(&LUA_Value90, L, 0, 1);
              if (LUA_Status91 != 0)
              {
                return LUA_Status91;
              }
              LUA_Value90;
              func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + t__);
            }
          }
          else
          {
            {
              (void) 0;
            }
          }
          ;
          LUA_StatusTypeDef LUA_Status92 = LUA_STATE_CheckCStack(L);
          if (LUA_Status92 != 0)
          {
            return LUA_Status92;
          }
        }
      }
      LUA_CallInfoTypeDef *LUA_Value93;
      LUA_StatusTypeDef LUA_Status94 = LUA_DO_PreCall(&LUA_Value93, L, func, nResults);
      if (LUA_Status94 != 0)
      {
        return LUA_Status94;
      }
      callee = LUA_Value93;
      L->nCcalls--;
      if (callee != 0)
      {
        {
          caller->callstatus |= (((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1;
          LUA_StatusTypeDef LUA_Status95 = LUA_DO_RaiseStatus(L, LUA_CONTROL_DISPATCH);
          if (LUA_Status95 != 0)
          {
            return LUA_Status95;
          }
        }
      }
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_DO_Ccall(L, func, nResults, 1);
    if (LUA_Status96 != 0)
    {
      return LUA_Status96;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_DO_CallNoYield(LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults)
{
  LUA_StatusTypeDef LUA_Status97 = LUA_PRIVATE_DO_Ccall(L, func, nResults, 0x10000 | 1);
  if (LUA_Status97 != 0)
  {
    return LUA_Status97;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Finishpcallk(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci)
{
  LUA_ThreadStatusTypeDef status = (ci->callstatus >> 12) & 7;
  if (__builtin_expect((status == 0) != 0, 1))
  {
    status = 1;
  }
  else
  {
    {
      LUA_StkIdTypeDef func = (LUA_StkIdTypeDef) (((char *) L->stack.p) + ci->u2.funcidx);
      L->allowhook = (ci->callstatus & ((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1)) ? (1) : (0);
      LUA_StkIdTypeDef LUA_Value98;
      LUA_StatusTypeDef LUA_Status99 = LUA_FUNC_Close(&LUA_Value98, L, func, status, 1);
      if (LUA_Status99 != 0)
      {
        return LUA_Status99;
      }
      func = LUA_Value98;
      LUA_DO_SetErrorObj(L, status, func);
      LUA_StatusTypeDef LUA_Status100 = LUA_DO_ShrinkStack(L);
      if (LUA_Status100 != 0)
      {
        return LUA_Status100;
      }
      (void) 0;
      ci->callstatus = (ci->callstatus & (~(7u << 12))) | (((LUA_UInt32TypeDef) 0) << 12);
    }
  }
  ci->callstatus &= ~((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1);
  L->errfunc = ci->u.c.old_errfunc;
  *pResult = status;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_FinishCcall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci)
{
  int n;
  if (ci->callstatus & ((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1))
  {
    {
      (void) 0;
      n = ci->u2.nres;
    }
  }
  else
  {
    {
      LUA_ThreadStatusTypeDef status = 1;
      LUA_KFunctionTypeDef kf = ci->u.c.k;
      (void) 0;
      if (ci->callstatus & ((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1))
      {
        LUA_ThreadStatusTypeDef LUA_Value101;
        LUA_StatusTypeDef LUA_Status102 = LUA_PRIVATE_DO_Finishpcallk(&LUA_Value101, L, ci);
        if (LUA_Status102 != 0)
        {
          return LUA_Status102;
        }
        status = LUA_Value101;
      }
      {
        if (((-1) <= (-1)) && (L->ci->top.p < L->top.p))
        {
          L->ci->top.p = L->top.p;
        }
      }
      ;
      (void) 0;
      unsigned int LUA_Dispatch103 = L->VMDispatchEnabled;
      L->VMDispatchEnabled = 0;
      int LUA_Value104;
      LUA_StatusTypeDef LUA_Status105 = (*kf)(&LUA_Value104, L, (int) status, ci->u.c.ctx);
      L->VMDispatchEnabled = LUA_Dispatch103;
      if (LUA_Status105 != 0)
      {
        return LUA_Status105;
      }
      n = LUA_Value104;
      (void) 0;
      (void) L;
      (void) 0;
    }
  }
  LUA_StatusTypeDef LUA_Status106 = LUA_DO_PosCall(L, ci, n);
  if (LUA_Status106 != 0)
  {
    return LUA_Status106;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Unroll(LUA_StateTypeDef *L, void *ud)
{
  LUA_CallInfoTypeDef *ci;
  (void) ud;
  {
    while (1)
    {
      if (!((ci = L->ci) != (&L->base_ci)))
        break;
      {
        if (!(!(ci->callstatus & (1u << (12 + 3)))))
        {
          LUA_StatusTypeDef LUA_Status108 = LUA_PRIVATE_DO_FinishCcall(L, ci);
          if (LUA_Status108 != 0)
          {
            if (LUA_Status108 == LUA_CONTROL_DISPATCH)
              goto vm_dispatch;
            return LUA_Status108;
          }
        }
        else
        {
          {
            unsigned int LUA_Dispatch109 = L->VMDispatchEnabled;
            L->VMDispatchEnabled = 1;
            LUA_StatusTypeDef LUA_Status110 = LUA_VM_FinIsHOp(L);
            L->VMDispatchEnabled = LUA_Dispatch109;
            if (LUA_Status110 != 0)
            {
              if (LUA_Status110 == LUA_CONTROL_DISPATCH)
                goto vm_dispatch;
              return LUA_Status110;
            }
            vm_dispatch:
            {
              LUA_StatusTypeDef LUA_Status111 = LUA_VM_ExecUte(L, L->ci);
              if (LUA_Status111 != 0)
              {
                if (LUA_Status111 == LUA_CONTROL_DISPATCH)
                  goto vm_dispatch;
                return LUA_Status111;
              }
            }

          }
        }
      }
      LUA_Continue107:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_CallInfoTypeDef *LUA_PRIVATE_DO_Findpcall(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci;
  {
    ci = L->ci;
    while (1)
    {
      if (!(ci != 0))
        break;
      {
        if (ci->callstatus & ((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1))
        {
          return ci;
        }
      }
      LUA_Continue112:
      {
        ci = ci->previous;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Resume_error(int *pResult, LUA_StateTypeDef *L, const char *msg, int narg)
{
  (void) L;
  (void) 0;
  L->top.p -= narg;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_TStringTypeDef *LUA_Value113;
    LUA_StatusTypeDef LUA_Status114 = LUA_STRING_New(&LUA_Value113, L, msg);
    if (LUA_Status114 != 0)
    {
      return LUA_Status114;
    }
    LUA_TStringTypeDef *x_ = LUA_Value113;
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
  (void) 0;
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Resume(LUA_StateTypeDef *L, void *ud)
{
  int n = *((int *) ud);
  LUA_StkIdTypeDef firstArg = L->top.p - n;
  LUA_CallInfoTypeDef *ci = L->ci;
  if (L->status == 0)
  {
    LUA_StatusTypeDef LUA_Status115 = LUA_PRIVATE_DO_Ccall(L, firstArg - 1, -1, 0);
    if (LUA_Status115 != 0)
    {
      return LUA_Status115;
    }
  }
  else
  {
    {
      (void) 0;
      L->status = 0;
      if (!(ci->callstatus & (1u << (12 + 3))))
      {
        {
          (void) 0;
          ci->u.l.savedpc--;
          L->top.p = firstArg;
          LUA_StatusTypeDef LUA_Status116 = LUA_VM_ExecUte(L, ci);
          if (LUA_Status116 != 0)
          {
            return LUA_Status116;
          }
        }
      }
      else
      {
        {
          if (ci->u.c.k != 0)
          {
            {
              (void) 0;
              unsigned int LUA_Dispatch117 = L->VMDispatchEnabled;
              L->VMDispatchEnabled = 0;
              int LUA_Value118;
              LUA_StatusTypeDef LUA_Status119 = (*ci->u.c.k)(&LUA_Value118, L, 1, ci->u.c.ctx);
              L->VMDispatchEnabled = LUA_Dispatch117;
              if (LUA_Status119 != 0)
              {
                return LUA_Status119;
              }
              n = LUA_Value118;
              (void) 0;
              (void) L;
              (void) 0;
            }
          }
          LUA_StatusTypeDef LUA_Status120 = LUA_DO_PosCall(L, ci, n);
          if (LUA_Status120 != 0)
          {
            return LUA_Status120;
          }
        }
      }
      LUA_StatusTypeDef LUA_Status121 = LUA_PRIVATE_DO_Unroll(L, 0);
      if (LUA_Status121 != 0)
      {
        return LUA_Status121;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_Precover(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef status)
{
  LUA_CallInfoTypeDef *ci;
  {
    while (1)
    {
      if (!((status > 1) && ((ci = LUA_PRIVATE_DO_Findpcall(L)) != 0)))
        break;
      {
        L->ci = ci;
        (void) 0;
        ci->callstatus = (ci->callstatus & (~(7u << 12))) | (((LUA_UInt32TypeDef) status) << 12);
        LUA_ThreadStatusTypeDef LUA_Value123;
        LUA_StatusTypeDef LUA_Status124 = LUA_DO_RunProtected(&LUA_Value123, L, LUA_PRIVATE_DO_Unroll, 0);
        if (LUA_Status124 != 0)
        {
          return LUA_Status124;
        }
        status = LUA_Value123;
      }
      LUA_Continue122:
      {
        ;
      }

    }

  }
  *pResult = status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Resume(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *from, int nargs, int *nresults)
{
  LUA_ThreadStatusTypeDef status;
  (void) 0;
  if (L->status == 0)
  {
    {
      if (L->ci != (&L->base_ci))
      {
        int LUA_Value125;
        LUA_StatusTypeDef LUA_Status126 = LUA_PRIVATE_DO_Resume_error(&LUA_Value125, L, "cannot resume non-suspended coroutine", nargs);
        if (LUA_Status126 != 0)
        {
          return LUA_Status126;
        }
        *pResult = LUA_Value125;
        return 0;
      }
      else
      {
        if ((L->top.p - (L->ci->func.p + 1)) == nargs)
        {
          int LUA_Value127;
          LUA_StatusTypeDef LUA_Status128 = LUA_PRIVATE_DO_Resume_error(&LUA_Value127, L, "cannot resume dead coroutine", nargs);
          if (LUA_Status128 != 0)
          {
            return LUA_Status128;
          }
          *pResult = LUA_Value127;
          return 0;
        }
      }
    }
  }
  else
  {
    if (L->status != 1)
    {
      int LUA_Value129;
      LUA_StatusTypeDef LUA_Status130 = LUA_PRIVATE_DO_Resume_error(&LUA_Value129, L, "cannot resume dead coroutine", nargs);
      if (LUA_Status130 != 0)
      {
        return LUA_Status130;
      }
      *pResult = LUA_Value129;
      return 0;
    }
  }
  L->nCcalls = (from) ? (from->nCcalls & 0xffff) : (0);
  if ((L->nCcalls & 0xffff) >= LUA_MAX_C_CALL_DEPTH)
  {
    int LUA_Value131;
    LUA_StatusTypeDef LUA_Status132 = LUA_PRIVATE_DO_Resume_error(&LUA_Value131, L, "C stack overflow", nargs);
    if (LUA_Status132 != 0)
    {
      return LUA_Status132;
    }
    *pResult = LUA_Value131;
    return 0;
  }
  L->nCcalls++;
  (void) L;
  (void) L;
  (void) 0;
  LUA_ThreadStatusTypeDef LUA_Value133;
  LUA_StatusTypeDef LUA_Status134 = LUA_DO_RunProtected(&LUA_Value133, L, LUA_PRIVATE_DO_Resume, &nargs);
  if (LUA_Status134 != 0)
  {
    return LUA_Status134;
  }
  status = LUA_Value133;
  LUA_ThreadStatusTypeDef LUA_Value135;
  LUA_StatusTypeDef LUA_Status136 = LUA_PRIVATE_DO_Precover(&LUA_Value135, L, status);
  if (LUA_Status136 != 0)
  {
    return LUA_Status136;
  }
  status = LUA_Value135;
  if (__builtin_expect((!(status > 1)) != 0, 1))
  {
    (void) 0;
  }
  else
  {
    {
      L->status = status;
      LUA_DO_SetErrorObj(L, status, L->top.p);
      L->ci->top.p = L->top.p;
    }
  }
  *nresults = (status == 1) ? (L->ci->u2.nyield) : ((int) (L->top.p - (L->ci->func.p + 1)));
  (void) 0;
  *pResult = (int) status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_IsYieldable(int *pResult, LUA_StateTypeDef *L)
{
  *pResult = (L->nCcalls & 0xffff0000) == 0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_YieldK(int *pResult, LUA_StateTypeDef *L, int nresults, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k)
{
  LUA_CallInfoTypeDef *ci;
  (void) L;
  (void) 0;
  ci = L->ci;
  (void) L;
  (void) 0;
  if (__builtin_expect((!((L->nCcalls & 0xffff0000) == 0)) != 0, 0))
  {
    {
      if (L != (&L->l_G->mainth.l))
      {
        LUA_StatusTypeDef LUA_Status137 = LUA_DEBUG_RunError(L, "attempt to yield across a C-call boundary");
        if (LUA_Status137 != 0)
        {
          return LUA_Status137;
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status138 = LUA_DEBUG_RunError(L, "attempt to yield from outside a coroutine");
        if (LUA_Status138 != 0)
        {
          return LUA_Status138;
        }
      }
    }
  }
  L->status = 1;
  ci->u2.nyield = nresults;
  if (!(ci->callstatus & (1u << (12 + 3))))
  {
    {
      (void) 0;
      (void) L;
      (void) 0;
      (void) L;
      (void) 0;
    }
  }
  else
  {
    {
      if ((ci->u.c.k = k) != 0)
      {
        ci->u.c.ctx = ctx;
      }
      LUA_StatusTypeDef LUA_Status139 = LUA_DO_RaiseStatus(L, 1);
      if (LUA_Status139 != 0)
      {
        return LUA_Status139;
      }
    }
  }
  (void) 0;
  (void) 0;
  *pResult = 0;
  return 0;
  return 0;
}


struct CloseP
{
  LUA_StkIdTypeDef level;
  LUA_ThreadStatusTypeDef status;
};
static LUA_StatusTypeDef LUA_PRIVATE_DO_Closepaux(LUA_StateTypeDef *L, void *ud)
{
  struct CloseP *pcl = (struct CloseP *) ud;
  LUA_StkIdTypeDef LUA_Value140;
  LUA_StatusTypeDef LUA_Status141 = LUA_FUNC_Close(&LUA_Value140, L, pcl->level, pcl->status, 0);
  if (LUA_Status141 != 0)
  {
    return LUA_Status141;
  }
  LUA_Value140;
  return 0;
}


LUA_StatusTypeDef LUA_DO_CloseProtected(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, ptrdiff_t level, LUA_ThreadStatusTypeDef status)
{
  LUA_CallInfoTypeDef *old_ci = L->ci;
  LUA_ByteTypeDef old_allowhooks = L->allowhook;
  {
    while (1)
    {
      if (!1)
        break;
      {
        struct CloseP pcl;
        pcl.level = (LUA_StkIdTypeDef) (((char *) L->stack.p) + level);
        pcl.status = status;
        LUA_ThreadStatusTypeDef LUA_Value143;
        LUA_StatusTypeDef LUA_Status144 = LUA_DO_RunProtected(&LUA_Value143, L, &LUA_PRIVATE_DO_Closepaux, &pcl);
        if (LUA_Status144 != 0)
        {
          return LUA_Status144;
        }
        status = LUA_Value143;
        if (__builtin_expect((status == 0) != 0, 1))
        {
          *pResult = pcl.status;
          return 0;
        }
        else
        {
          {
            L->ci = old_ci;
            L->allowhook = old_allowhooks;
          }
        }
      }
      LUA_Continue142:
      {
        ;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_DO_PCall(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_PfuncTypeDef func, void *u, ptrdiff_t old_top, ptrdiff_t ef)
{
  LUA_ThreadStatusTypeDef status;
  LUA_CallInfoTypeDef *old_ci = L->ci;
  LUA_ByteTypeDef old_allowhooks = L->allowhook;
  ptrdiff_t old_errfunc = L->errfunc;
  L->errfunc = ef;
  LUA_ThreadStatusTypeDef LUA_Value145;
  LUA_StatusTypeDef LUA_Status146 = LUA_DO_RunProtected(&LUA_Value145, L, func, u);
  if (LUA_Status146 != 0)
  {
    return LUA_Status146;
  }
  status = LUA_Value145;
  if (__builtin_expect((status != 0) != 0, 0))
  {
    {
      L->ci = old_ci;
      L->allowhook = old_allowhooks;
      LUA_ThreadStatusTypeDef LUA_Value147;
      LUA_StatusTypeDef LUA_Status148 = LUA_DO_CloseProtected(&LUA_Value147, L, old_top, status);
      if (LUA_Status148 != 0)
      {
        return LUA_Status148;
      }
      status = LUA_Value147;
      LUA_DO_SetErrorObj(L, status, (LUA_StkIdTypeDef) (((char *) L->stack.p) + old_top));
      LUA_StatusTypeDef LUA_Status149 = LUA_DO_ShrinkStack(L);
      if (LUA_Status149 != 0)
      {
        return LUA_Status149;
      }
    }
  }
  L->errfunc = old_errfunc;
  *pResult = status;
  return 0;
  return 0;
}


struct SParser
{
  LUA_ZIOTypeDef *z;
  LUA_MbufferTypeDef buff;
  LUA_DyndataTypeDef dyd;
  const char *mode;
  const char *name;
};
static LUA_StatusTypeDef LUA_PRIVATE_DO_Checkmode(LUA_StateTypeDef *L, const char *mode, const char *x)
{
  if (strchr(mode, x[0]) == 0)
  {
    {
      const char *LUA_Value150;
      LUA_StatusTypeDef LUA_Status151 = LUA_OBJECT_PushFstring(&LUA_Value150, L, "attempt to load a %s chunk (mode is '%s')", x, mode);
      if (LUA_Status151 != 0)
      {
        return LUA_Status151;
      }
      LUA_Value150;
      LUA_StatusTypeDef LUA_Status152 = LUA_DO_RaiseStatus(L, 3);
      if (LUA_Status152 != 0)
      {
        return LUA_Status152;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DO_F_parser(LUA_StateTypeDef *L, void *ud)
{
  LUA_LClosureTypeDef *cl;
  struct SParser *p = (struct SParser *) ud;
  const char *mode = (p->mode) ? (p->mode) : ("bt");
  int c;
  LUA_TableTypeDef *anchor;
  ptrdiff_t otop = ((char *) L->top.p) - ((char *) L->stack.p);
  if (__builtin_expect(((L->stack_last.p - L->top.p) <= 2) != 0, 0))
  {
    {
      (void) 0;
      int LUA_Value153;
      LUA_StatusTypeDef LUA_Status154 = LUA_DO_GrowStack(&LUA_Value153, L, 2, 1);
      if (LUA_Status154 != 0)
      {
        return LUA_Status154;
      }
      LUA_Value153;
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
  LUA_TableTypeDef *LUA_Value155;
  LUA_StatusTypeDef LUA_Status156 = LUA_TABLE_New(&LUA_Value155, L);
  if (LUA_Status156 != 0)
  {
    return LUA_Status156;
  }
  anchor = LUA_Value155;
  {
    LUA_TValueTypeDef *io = &(L->top.p++)->val;
    LUA_TableTypeDef *x_ = anchor;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  int LUA_Value159;
  if ((p->z->n--) > 0)
  {
    LUA_Value159 = (unsigned char) (*(p->z->p++));
  }
  else
  {
    int LUA_Value157;
    LUA_StatusTypeDef LUA_Status158 = LUA_ZIO_Fill(&LUA_Value157, p->z);
    if (LUA_Status158 != 0)
    {
      return LUA_Status158;
    }
    LUA_Value159 = LUA_Value157;
  }
  c = LUA_Value159;
  if (c == "\x1bLua"[0])
  {
    {
      int fixed = 0;
      if (strchr(mode, 'B') != 0)
      {
        fixed = 1;
      }
      else
      {
        LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_DO_Checkmode(L, mode, "binary");
        if (LUA_Status160 != 0)
        {
          return LUA_Status160;
        }
      }
      LUA_LClosureTypeDef *LUA_Value161;
      LUA_StatusTypeDef LUA_Status162 = LUA_CHUNK_UnDump(&LUA_Value161, L, p->z, anchor, p->name, fixed);
      if (LUA_Status162 != 0)
      {
        return LUA_Status162;
      }
      cl = LUA_Value161;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status163 = LUA_PRIVATE_DO_Checkmode(L, mode, "text");
      if (LUA_Status163 != 0)
      {
        return LUA_Status163;
      }
      LUA_LClosureTypeDef *LUA_Value164;
      LUA_StatusTypeDef LUA_Status165 = LUA_PARSE_Parser(&LUA_Value164, L, p->z, anchor, &p->buff, &p->dyd, p->name, c);
      if (LUA_Status165 != 0)
      {
        return LUA_Status165;
      }
      cl = LUA_Value164;
    }
  }
  L->top.p = (LUA_StkIdTypeDef) (((char *) L->stack.p) + otop);
  {
    LUA_TValueTypeDef *io = &(L->top.p++)->val;
    LUA_LClosureTypeDef *x_ = cl;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (6 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  (void) 0;
  LUA_StatusTypeDef LUA_Status166 = LUA_FUNC_InitUpvals(L, cl);
  if (LUA_Status166 != 0)
  {
    return LUA_Status166;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DO_Anchorobj(LUA_StateTypeDef *L, LUA_TableTypeDef *anchor, LUA_GCObjectTypeDef *obj)
{
  {
    LUA_TValueTypeDef *io = &(L->top.p++)->val;
    LUA_GCObjectTypeDef *i_g = obj;
    io->value_.gc = i_g;
    io->tt_ = i_g->tt | (1 << 6);
  }
  ;
  LUA_StatusTypeDef LUA_Status167 = LUA_TABLE_Set(L, anchor, &(L->top.p - 1)->val, &(L->top.p - 1)->val);
  if (LUA_Status167 != 0)
  {
    return LUA_Status167;
  }
  L->top.p--;
  return 0;
}


LUA_StatusTypeDef LUA_DO_Protectedparser(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, const char *name, const char *mode)
{
  struct SParser p;
  LUA_ThreadStatusTypeDef status;
  L->nCcalls += 0x10000;
  p.z = z;
  p.name = name;
  p.mode = mode;
  p.dyd.actvar.arr = 0;
  p.dyd.actvar.size = 0;
  p.dyd.gt.arr = 0;
  p.dyd.gt.size = 0;
  p.dyd.label.arr = 0;
  p.dyd.label.size = 0;
  (&p.buff)->buffer = 0;
  (&p.buff)->buffsize = 0;
  LUA_ThreadStatusTypeDef LUA_Value168;
  LUA_StatusTypeDef LUA_Status169 = LUA_DO_PCall(&LUA_Value168, L, LUA_PRIVATE_DO_F_parser, &p, ((char *) L->top.p) - ((char *) L->stack.p), L->errfunc);
  if (LUA_Status169 != 0)
  {
    return LUA_Status169;
  }
  status = LUA_Value168;
  void *LUA_Value170;
  LUA_StatusTypeDef LUA_Status171 = LUA_MEM_SafereAlloc(&LUA_Value170, L, (&p.buff)->buffer, (&p.buff)->buffsize * (sizeof(char)), 0 * (sizeof(char)));
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  (&p.buff)->buffer = (char *) LUA_Value170;
  (&p.buff)->buffsize = 0;
  LUA_MEM_Free(L, p.dyd.actvar.arr, ((size_t) p.dyd.actvar.size) * (sizeof(*p.dyd.actvar.arr)));
  LUA_MEM_Free(L, p.dyd.gt.arr, ((size_t) p.dyd.gt.size) * (sizeof(*p.dyd.gt.arr)));
  LUA_MEM_Free(L, p.dyd.label.arr, ((size_t) p.dyd.label.size) * (sizeof(*p.dyd.label.arr)));
  L->nCcalls -= 0x10000;
  *pResult = status;
  return 0;
  return 0;
}

