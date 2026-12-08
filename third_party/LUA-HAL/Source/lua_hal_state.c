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
void LUA_STATE_SetDebt(LUA_Global_StateTypeDef *g, LUA_MemSizeTypeDef debt)
{
  LUA_MemSizeTypeDef tb = g->GCtotalbytes - g->GCdebt;
  (void) 0;
  if (debt > (((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) - tb))
  {
    debt = ((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) - tb;
  }
  g->GCtotalbytes = tb + debt;
  g->GCdebt = debt;
}


LUA_StatusTypeDef LUA_STATE_ExtendCI(LUA_CallInfoTypeDef **pResult, LUA_StateTypeDef *L, int err)
{
  LUA_CallInfoTypeDef *ci;
  void *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_MEM_ReAlloc(&LUA_Value1, L, 0, ((size_t) 0) * (sizeof(LUA_CallInfoTypeDef)), ((size_t) 1) * (sizeof(LUA_CallInfoTypeDef)));
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  ci = (LUA_CallInfoTypeDef *) LUA_Value1;
  if (__builtin_expect((ci == 0) != 0, 0))
  {
    {
      if (err)
      {
        LUA_StatusTypeDef LUA_Status3 = LUA_DO_RaiseStatus(L, 4);
        if (LUA_Status3 != 0)
        {
          return LUA_Status3;
        }
      }
      *pResult = 0;
      return 0;
    }
  }
  ci->next = L->ci->next;
  ci->previous = L->ci;
  L->ci->next = ci;
  if (ci->next)
  {
    ci->next->previous = ci;
  }
  ci->u.l.trap = 0;
  L->nci++;
  *pResult = ci;
  return 0;
  return 0;
}


static void LUA_PRIVATE_STATE_FreeCI(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  LUA_CallInfoTypeDef *next = ci->next;
  ci->next = 0;
  {
    while (1)
    {
      if (!((ci = next) != 0))
        break;
      {
        next = ci->next;
        LUA_MEM_Free(L, ci, sizeof(*ci));
        L->nci--;
      }
      LUA_Continue4:
      {
        ;
      }

    }

  }
}


void LUA_STATE_ShrinkCI(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci = L->ci->next;
  LUA_CallInfoTypeDef *next;
  if (ci == 0)
  {
    return;
  }
  {
    while (1)
    {
      if (!((next = ci->next) != 0))
        break;
      {
        LUA_CallInfoTypeDef *next2 = next->next;
        ci->next = next2;
        L->nci--;
        LUA_MEM_Free(L, next, sizeof(*next));
        if (next2 == 0)
        {
          break;
        }
        else
        {
          {
            next2->previous = ci;
            ci = next2;
          }
        }
      }
      LUA_Continue5:
      {
        ;
      }

    }

  }
}


LUA_StatusTypeDef LUA_STATE_CheckCStack(LUA_StateTypeDef *L)
{
  if ((L->nCcalls & 0xffff) == LUA_MAX_C_CALL_DEPTH)
  {
    LUA_StatusTypeDef LUA_Status6 = LUA_DEBUG_RunError(L, "C stack overflow");
    if (LUA_Status6 != 0)
    {
      return LUA_Status6;
    }
  }
  else
  {
    if ((L->nCcalls & 0xffff) >= (LUA_MAX_C_CALL_DEPTH + (LUA_MAX_C_CALL_DEPTH / 10)))
    {
      LUA_StatusTypeDef LUA_Status7 = LUA_DO_Errerr(L);
      if (LUA_Status7 != 0)
      {
        return LUA_Status7;
      }
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_STATE_IncCStack(LUA_StateTypeDef *L)
{
  L->nCcalls++;
  if (__builtin_expect(((L->nCcalls & 0xffff) >= LUA_MAX_C_CALL_DEPTH) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status8 = LUA_STATE_CheckCStack(L);
    if (LUA_Status8 != 0)
    {
      return LUA_Status8;
    }
  }
  return 0;
}


static void LUA_PRIVATE_STATE_ResetCI(LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci = L->ci = &L->base_ci;
  ci->func.p = L->stack.p;
  (&ci->func.p->val)->tt_ = 0 | (0 << 4);
  ci->top.p = (ci->func.p + 1) + 20;
  ci->u.c.k = 0;
  ci->callstatus = 1u << (12 + 3);
  L->status = 0;
  L->errfunc = 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STATE_Stack_init(LUA_StateTypeDef *L1, LUA_StateTypeDef *L)
{
  int i;
  void *LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_MEM_MAlloc(&LUA_Value9, L, ((size_t) ((2 * 20) + 5)) * (sizeof(LUA_StackValueTypeDef)), 0);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  L1->stack.p = (LUA_StackValueTypeDef *) LUA_Value9;
  L1->tbclist.p = L1->stack.p;
  {
    i = 0;
    while (1)
    {
      if (!(i < ((2 * 20) + 5)))
        break;
      (&(L1->stack.p + i)->val)->tt_ = 0 | (0 << 4);
      LUA_Continue11:
      {
        i++;
      }

    }

  }
  L1->stack_last.p = L1->stack.p + (2 * 20);
  LUA_PRIVATE_STATE_ResetCI(L1);
  L1->top.p = L1->stack.p + 1;
  return 0;
}


static void LUA_PRIVATE_STATE_Freestack(LUA_StateTypeDef *L)
{
  if (L->stack.p == 0)
  {
    return;
  }
  L->ci = &L->base_ci;
  LUA_PRIVATE_STATE_FreeCI(L);
  (void) 0;
  LUA_MEM_Free(L, L->stack.p, ((size_t) (((int) (L->stack_last.p - L->stack.p)) + 5)) * (sizeof(*L->stack.p)));
}


static LUA_StatusTypeDef LUA_PRIVATE_STATE_Init_registry(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_TValueTypeDef aux;
  LUA_TableTypeDef *LUA_Value12;
  LUA_StatusTypeDef LUA_Status13 = LUA_TABLE_New(&LUA_Value12, L);
  if (LUA_Status13 != 0)
  {
    return LUA_Status13;
  }
  LUA_TableTypeDef *registry = LUA_Value12;
  {
    LUA_TValueTypeDef *io = &g->l_registry;
    LUA_TableTypeDef *x_ = registry;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  LUA_StatusTypeDef LUA_Status14 = LUA_TABLE_ReSize(L, registry, 3, 0);
  if (LUA_Status14 != 0)
  {
    return LUA_Status14;
  }
  (&aux)->tt_ = 1 | (0 << 4);
  LUA_StatusTypeDef LUA_Status15 = LUA_TABLE_SetInt(L, registry, 1, &aux);
  if (LUA_Status15 != 0)
  {
    return LUA_Status15;
  }
  {
    LUA_TValueTypeDef *io = &aux;
    LUA_StateTypeDef *x_ = L;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (8 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  LUA_StatusTypeDef LUA_Status16 = LUA_TABLE_SetInt(L, registry, 3, &aux);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  {
    LUA_TValueTypeDef *io = &aux;
    LUA_TableTypeDef *LUA_Value17;
    LUA_StatusTypeDef LUA_Status18 = LUA_TABLE_New(&LUA_Value17, L);
    if (LUA_Status18 != 0)
    {
      return LUA_Status18;
    }
    LUA_TableTypeDef *x_ = LUA_Value17;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  LUA_StatusTypeDef LUA_Status19 = LUA_TABLE_SetInt(L, registry, 2, &aux);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STATE_F_luaopen(LUA_StateTypeDef *L, void *ud)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) ud;
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_STATE_Stack_init(L, L);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  LUA_StatusTypeDef LUA_Status21 = LUA_PRIVATE_STATE_Init_registry(L, g);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  LUA_StatusTypeDef LUA_Status22 = LUA_STRING_Init(L);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  LUA_StatusTypeDef LUA_Status23 = LUA_TM_Init(L);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  LUA_StatusTypeDef LUA_Status24 = LUA_LEX_Init(L);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  g->gcstp = 0;
  (&g->nilvalue)->tt_ = 0 | (0 << 4);
  (void) L;
  return 0;
}


static void LUA_PRIVATE_STATE_Preinit_thread(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  L->l_G = g;
  L->stack.p = 0;
  L->ci = 0;
  L->nci = 0;
  L->twups = L;
  L->nCcalls = 0;
  L->ProtectedDepth = 0;
  L->VMDispatchEnabled = 0;
  L->hook = 0;
  L->hookmask = 0;
  L->basehookcount = 0;
  L->allowhook = 1;
  L->hookcount = L->basehookcount;
  L->openupval = 0;
  L->status = 0;
  L->errfunc = 0;
  L->oldpc = 0;
  L->base_ci.previous = (L->base_ci.next = 0);
}


LUA_StatusTypeDef LUA_STATE_ThreadSize(LUA_UnsignedMemSizeTypeDef *pResult, LUA_StateTypeDef *L)
{
  LUA_UnsignedMemSizeTypeDef sz = ((LUA_UnsignedMemSizeTypeDef) (sizeof(LUA_LXTypeDef))) + (((unsigned int) L->nci) * (sizeof(LUA_CallInfoTypeDef)));
  if (L->stack.p != 0)
  {
    sz += ((unsigned int) (((int) (L->stack_last.p - L->stack.p)) + 5)) * (sizeof(LUA_StackValueTypeDef));
  }
  *pResult = sz;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STATE_Close_state(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  if (!(((&g->nilvalue)->tt_ & 0x0F) == 0))
  {
    LUA_StatusTypeDef LUA_Status25 = LUA_GC_Freeallobjects(L);
    if (LUA_Status25 != 0)
    {
      return LUA_Status25;
    }
  }
  else
  {
    {
      LUA_PRIVATE_STATE_ResetCI(L);
      LUA_ThreadStatusTypeDef LUA_Value26;
      LUA_StatusTypeDef LUA_Status27 = LUA_DO_CloseProtected(&LUA_Value26, L, 1, 0);
      if (LUA_Status27 != 0)
      {
        return LUA_Status27;
      }
      LUA_Value26;
      L->top.p = L->stack.p + 1;
      LUA_StatusTypeDef LUA_Status28 = LUA_GC_Freeallobjects(L);
      if (LUA_Status28 != 0)
      {
        return LUA_Status28;
      }
      (void) L;
    }
  }
  LUA_MEM_Free(L, L->l_G->strt.hash, ((size_t) L->l_G->strt.size) * (sizeof(*L->l_G->strt.hash)));
  LUA_PRIVATE_STATE_Freestack(L);
  (void) 0;
  (*g->frealloc)(g->ud, g, sizeof(LUA_Global_StateTypeDef), 0);
  return 0;
}


extern LUA_StatusTypeDef LUA_NewThread(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  LUA_GCObjectTypeDef *o;
  LUA_StateTypeDef *L1;
  (void) 0;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status29 = LUA_GC_Step(L);
        if (LUA_Status29 != 0)
        {
          return LUA_Status29;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  LUA_GCObjectTypeDef *LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_GC_NewObjdt(&LUA_Value30, L, 8, sizeof(LUA_LXTypeDef), offsetof(LUA_LXTypeDef, l));
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  o = LUA_Value30;
  (void) 0;
  L1 = (LUA_StateTypeDef *) o;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_StateTypeDef *x_ = L1;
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
  LUA_PRIVATE_STATE_Preinit_thread(L1, g);
  L1->hookmask = L->hookmask;
  L1->basehookcount = L->basehookcount;
  L1->hook = L->hook;
  L1->hookcount = L1->basehookcount;
  memcpy((void *) (((char *) L1) - (sizeof(void *))), (void *) (((char *) (&g->mainth.l)) - (sizeof(void *))), sizeof(void *));
  (void) L;
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_STATE_Stack_init(L1, L);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  (void) 0;
  *pResult = L1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_STATE_FreeThread(LUA_StateTypeDef *L, LUA_StateTypeDef *L1)
{
  LUA_LXTypeDef *l = (LUA_LXTypeDef *) (((LUA_ByteTypeDef *) L1) - offsetof(LUA_LXTypeDef, l));
  LUA_StatusTypeDef LUA_Status33 = LUA_FUNC_CloseUpval(L1, L1->stack.p);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  (void) 0;
  (void) L;
  LUA_PRIVATE_STATE_Freestack(L1);
  LUA_MEM_Free(L, l, sizeof(*l));
  return 0;
}


LUA_StatusTypeDef LUA_STATE_ReSetThread(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef status)
{
  LUA_PRIVATE_STATE_ResetCI(L);
  if (status == 1)
  {
    status = 0;
  }
  LUA_ThreadStatusTypeDef LUA_Value34;
  LUA_StatusTypeDef LUA_Status35 = LUA_DO_CloseProtected(&LUA_Value34, L, 1, status);
  if (LUA_Status35 != 0)
  {
    return LUA_Status35;
  }
  status = LUA_Value34;
  if (status != 0)
  {
    LUA_DO_SetErrorObj(L, status, L->stack.p + 1);
  }
  else
  {
    L->top.p = L->stack.p + 1;
  }
  int LUA_Value36;
  LUA_StatusTypeDef LUA_Status37 = LUA_DO_ReAllocStack(&LUA_Value36, L, (int) (L->ci->top.p - L->stack.p), 0);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  LUA_Value36;
  *pResult = status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_CloseThread(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *from)
{
  LUA_ThreadStatusTypeDef status;
  (void) 0;
  L->nCcalls = (from) ? (from->nCcalls & 0xffff) : (0);
  LUA_ThreadStatusTypeDef LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_STATE_ReSetThread(&LUA_Value38, L, L->status);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  status = LUA_Value38;
  if (L == from)
  {
    LUA_StatusTypeDef LUA_Status40 = LUA_DO_ReturnToBase(L, status);
    if (LUA_Status40 != 0)
    {
      return LUA_Status40;
    }
  }
  (void) 0;
  *pResult = (int) status;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_NewState(LUA_StateTypeDef **pResult, LUA_AllocTypeDef f, void *ud, unsigned seed)
{
  *pResult = 0;
  int i;
  LUA_StateTypeDef *L;
  LUA_Global_StateTypeDef *g = (LUA_Global_StateTypeDef *) (*f)(ud, 0, 8, sizeof(LUA_Global_StateTypeDef));
  if (g == 0)
  {
    *pResult = 0;
    if ((*pResult) == 0)
      return LUA_STATUS_MEMORY;
    return 0;
  }
  L = &g->mainth.l;
  L->tt = 8 | (0 << 4);
  g->currentwhite = 1 << 3;
  L->marked = (LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)));
  LUA_PRIVATE_STATE_Preinit_thread(L, g);
  (void) 0;
  g->allgc = (LUA_GCObjectTypeDef *) L;
  L->next = 0;
  L->nCcalls += 0x10000;
  g->frealloc = f;
  g->ud = ud;
  g->warnf = 0;
  g->ud_warn = 0;
  g->seed = seed;
  g->gcstp = 2;
  g->strt.size = (g->strt.nuse = 0);
  g->strt.hash = 0;
  (&g->l_registry)->tt_ = 0 | (0 << 4);
  g->panic = 0;
  g->gcstate = 8;
  g->gckind = 0;
  g->gcstopem = 0;
  g->gcemergency = 0;
  g->finobj = (g->tobefnz = (g->fixedgc = 0));
  g->firstold1 = (g->survival = (g->old1 = (g->reallyold = 0)));
  g->finobjsur = (g->finobjold1 = (g->finobjrold = 0));
  g->sweepgc = 0;
  g->gray = (g->grayagain = 0);
  g->weak = (g->ephemeron = (g->allweak = 0));
  g->twups = 0;
  g->GCtotalbytes = sizeof(LUA_Global_StateTypeDef);
  g->GCmarked = 0;
  g->GCdebt = 0;
  {
    LUA_TValueTypeDef *io = &g->nilvalue;
    io->value_.i = 0;
    io->tt_ = 3 | (0 << 4);
  }
  ;
  g->gcparams[3] = LUA_OBJECT_Codeparam(250);
  g->gcparams[4] = LUA_OBJECT_Codeparam(200);
  g->gcparams[5] = LUA_OBJECT_Codeparam(200 * (sizeof(LUA_TableTypeDef)));
  g->gcparams[0] = LUA_OBJECT_Codeparam(20);
  g->gcparams[2] = LUA_OBJECT_Codeparam(70);
  g->gcparams[1] = LUA_OBJECT_Codeparam(50);
  {
    i = 0;
    while (1)
    {
      if (!(i < 9))
        break;
      g->mt[i] = 0;
      LUA_Continue41:
      {
        i++;
      }

    }

  }
  LUA_ThreadStatusTypeDef LUA_Value42;
  LUA_StatusTypeDef LUA_Status43 = LUA_DO_RunProtected(&LUA_Value42, L, LUA_PRIVATE_STATE_F_luaopen, 0);
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  if (LUA_Value42 != 0)
  {
    {
      LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_STATE_Close_state(L);
      if (LUA_Status44 != 0)
      {
        return LUA_Status44;
      }
      L = 0;
    }
  }
  *pResult = L;
  if ((*pResult) == 0)
    return LUA_STATUS_MEMORY;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_Close(LUA_StateTypeDef *L)
{
  (void) 0;
  L = &L->l_G->mainth.l;
  LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_STATE_Close_state(L);
  if (LUA_Status45 != 0)
  {
    return LUA_Status45;
  }
  return 0;
}


LUA_StatusTypeDef LUA_STATE_Warning(LUA_StateTypeDef *L, const char *msg, int tocont)
{
  LUA_WarnFunctionTypeDef wf = L->l_G->warnf;
  if (wf != 0)
  {
    unsigned int LUA_Dispatch46 = L->VMDispatchEnabled;
    L->VMDispatchEnabled = 0;
    LUA_StatusTypeDef LUA_Status47 = wf(L->l_G->ud_warn, msg, tocont);
    L->VMDispatchEnabled = LUA_Dispatch46;
    if (LUA_Status47 != 0)
    {
      return LUA_Status47;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_STATE_WarnError(LUA_StateTypeDef *L, const char *where)
{
  LUA_TValueTypeDef *errobj = &(L->top.p - 1)->val;
  char *LUA_Value49;
  if ((errobj->tt_ & 0x0F) == 4)
  {
    (void) 0;
    (void) 0;
    char *LUA_Value48;
    if (((LUA_TStringTypeDef *) errobj->value_.gc)->shrlen >= 0)
    {
      (void) 0;
      (void) 0;
      LUA_Value48 = (char *) (&((LUA_TStringTypeDef *) errobj->value_.gc)->contents);
    }
    else
    {
      (void) 0;
      (void) 0;
      LUA_Value48 = ((LUA_TStringTypeDef *) errobj->value_.gc)->contents;
    }
    LUA_Value49 = LUA_Value48;
  }
  else
  {
    LUA_Value49 = "error object is not a string";
  }
  const char *msg = LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_STATE_Warning(L, "error in ", 1);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  LUA_StatusTypeDef LUA_Status51 = LUA_STATE_Warning(L, where, 1);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  LUA_StatusTypeDef LUA_Status52 = LUA_STATE_Warning(L, " (", 1);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  LUA_StatusTypeDef LUA_Status53 = LUA_STATE_Warning(L, msg, 1);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  LUA_StatusTypeDef LUA_Status54 = LUA_STATE_Warning(L, ")", 0);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  return 0;
}

