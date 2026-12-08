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
LUA_StatusTypeDef LUA_FUNC_NewCClosure(LUA_CClosureTypeDef **pResult, LUA_StateTypeDef *L, int nupvals)
{
  LUA_GCObjectTypeDef *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_GC_NewObj(&LUA_Value1, L, 6 | (2 << 4), offsetof(LUA_CClosureTypeDef, upvalue) + ((sizeof(LUA_TValueTypeDef)) * ((unsigned int) nupvals)));
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_GCObjectTypeDef *o = LUA_Value1;
  (void) 0;
  LUA_CClosureTypeDef *c = &((LUA_ClosureTypeDef *) o)->c;
  c->nupvalues = (LUA_ByteTypeDef) nupvals;
  *pResult = c;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_FUNC_NewLClosure(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, int nupvals)
{
  LUA_GCObjectTypeDef *LUA_Value3;
  LUA_StatusTypeDef LUA_Status4 = LUA_GC_NewObj(&LUA_Value3, L, 6 | (0 << 4), offsetof(LUA_LClosureTypeDef, upvals) + ((sizeof(LUA_UpValTypeDef *)) * ((unsigned int) nupvals)));
  if (LUA_Status4 != 0)
  {
    return LUA_Status4;
  }
  LUA_GCObjectTypeDef *o = LUA_Value3;
  (void) 0;
  LUA_LClosureTypeDef *c = &((LUA_ClosureTypeDef *) o)->l;
  c->p = 0;
  c->nupvalues = (LUA_ByteTypeDef) nupvals;
  {
    while (1)
    {
      if (!(nupvals--))
        break;
      c->upvals[nupvals] = 0;
      LUA_Continue5:
      {
        ;
      }

    }

  }
  *pResult = c;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_FUNC_InitUpvals(LUA_StateTypeDef *L, LUA_LClosureTypeDef *cl)
{
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < cl->nupvalues))
        break;
      {
        LUA_GCObjectTypeDef *LUA_Value7;
        LUA_StatusTypeDef LUA_Status8 = LUA_GC_NewObj(&LUA_Value7, L, 9 | (0 << 4), sizeof(LUA_UpValTypeDef));
        if (LUA_Status8 != 0)
        {
          return LUA_Status8;
        }
        LUA_GCObjectTypeDef *o = LUA_Value7;
        (void) 0;
        LUA_UpValTypeDef *uv = (LUA_UpValTypeDef *) o;
        uv->v.p = &uv->u.value;
        uv->v.p->tt_ = 0 | (0 << 4);
        cl->upvals[i] = uv;
        if ((cl->marked & (1 << 5)) && (uv->marked & ((1 << 3) | (1 << 4))))
        {
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status9 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) cl, (LUA_GCObjectTypeDef *) uv);
          if (LUA_Status9 != 0)
          {
            return LUA_Status9;
          }
          0;
        }
        else
        {
          (void) 0;
        }
        (void) 0;
      }
      LUA_Continue6:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_FUNC_Newupval(LUA_UpValTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef level, LUA_UpValTypeDef **prev)
{
  LUA_GCObjectTypeDef *LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_GC_NewObj(&LUA_Value10, L, 9 | (0 << 4), sizeof(LUA_UpValTypeDef));
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  LUA_GCObjectTypeDef *o = LUA_Value10;
  (void) 0;
  LUA_UpValTypeDef *uv = (LUA_UpValTypeDef *) o;
  LUA_UpValTypeDef *next = *prev;
  uv->v.p = &level->val;
  uv->u.open.next = next;
  uv->u.open.previous = prev;
  if (next)
  {
    next->u.open.previous = &uv->u.open.next;
  }
  *prev = uv;
  if (!(L->twups != L))
  {
    {
      L->twups = L->l_G->twups;
      L->l_G->twups = L;
    }
  }
  *pResult = uv;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_FUNC_Findupval(LUA_UpValTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef level)
{
  LUA_UpValTypeDef **pp = &L->openupval;
  LUA_UpValTypeDef *p;
  (void) 0;
  {
    while (1)
    {
      int LUA_Value13 = !(!((p = *pp) != 0));
      if (LUA_Value13)
      {
        (void) 0;
        LUA_Value13 = !(!(((LUA_StkIdTypeDef) p->v.p) >= level));
      }
      if (!LUA_Value13)
        break;
      {
        (void) 0;
        (void) 0;
        if (((LUA_StkIdTypeDef) p->v.p) == level)
        {
          *pResult = p;
          return 0;
        }
        pp = &p->u.open.next;
      }
      LUA_Continue12:
      {
        ;
      }

    }

  }
  LUA_UpValTypeDef *LUA_Value14;
  LUA_StatusTypeDef LUA_Status15 = LUA_PRIVATE_FUNC_Newupval(&LUA_Value14, L, level, pp);
  if (LUA_Status15 != 0)
  {
    return LUA_Status15;
  }
  *pResult = LUA_Value14;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_FUNC_Callclosemethod(LUA_StateTypeDef *L, LUA_TValueTypeDef *obj, LUA_TValueTypeDef *err, int yy)
{
  LUA_StkIdTypeDef top = L->top.p;
  LUA_StkIdTypeDef func = top;
  const LUA_TValueTypeDef *tm = LUA_TM_GetTmbyobj(L, obj, TM_CLOSE);
  {
    LUA_TValueTypeDef *io1 = &(top++)->val;
    const LUA_TValueTypeDef *io2 = tm;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  {
    LUA_TValueTypeDef *io1 = &(top++)->val;
    const LUA_TValueTypeDef *io2 = obj;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  if (err != 0)
  {
    {
      LUA_TValueTypeDef *io1 = &(top++)->val;
      const LUA_TValueTypeDef *io2 = err;
      io1->value_ = io2->value_;
      io1->tt_ = io2->tt_;
      (void) L;
      (void) 0;
      (void) 0;
    }
  }
  ;
  L->top.p = top;
  if (yy)
  {
    LUA_StatusTypeDef LUA_Status16 = LUA_DO_Call(L, func, 0);
    if (LUA_Status16 != 0)
    {
      return LUA_Status16;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status17 = LUA_DO_CallNoYield(L, func, 0);
    if (LUA_Status17 != 0)
    {
      return LUA_Status17;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_FUNC_Checkclosemth(LUA_StateTypeDef *L, LUA_StkIdTypeDef level)
{
  const LUA_TValueTypeDef *tm = LUA_TM_GetTmbyobj(L, &level->val, TM_CLOSE);
  if ((tm->tt_ & 0x0F) == 0)
  {
    {
      int idx = (int) (level - L->ci->func.p);
      const char *vname = LUA_DEBUG_FindLocal(L, L->ci, idx, 0);
      if (vname == 0)
      {
        vname = "?";
      }
      LUA_StatusTypeDef LUA_Status18 = LUA_DEBUG_RunError(L, "variable '%s' got a non-closable value", vname);
      if (LUA_Status18 != 0)
      {
        return LUA_Status18;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_FUNC_Prepcallclosemth(LUA_StateTypeDef *L, LUA_StkIdTypeDef level, LUA_ThreadStatusTypeDef status, int yy)
{
  LUA_TValueTypeDef *uv = &level->val;
  LUA_TValueTypeDef *errobj;
  switch (status)
  {
    {
      case 0:
        ;
        L->top.p = level + 1;

      case 5 + 1:
        ;
        errobj = 0;
        break;

      default:
        ;
        errobj = &(level + 1)->val;
        LUA_DO_SetErrorObj(L, status, level + 1);
        break;

    }
  }

  LUA_StatusTypeDef LUA_Status19 = LUA_PRIVATE_FUNC_Callclosemethod(L, uv, errobj, yy);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  return 0;
}


LUA_StatusTypeDef LUA_FUNC_NewTbcupval(LUA_StateTypeDef *L, LUA_StkIdTypeDef level)
{
  (void) 0;
  if (((&level->val)->tt_ == (1 | (0 << 4))) || (((&level->val)->tt_ & 0x0F) == 0))
  {
    return 0;
  }
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_FUNC_Checkclosemth(L, level);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  {
    while (1)
    {
      if (!(((unsigned int) (level - L->tbclist.p)) > 65535))
        break;
      {
        L->tbclist.p += 65535;
        L->tbclist.p->tbclist.delta = 0;
      }
      LUA_Continue21:
      {
        ;
      }

    }

  }
  level->tbclist.delta = (unsigned short) (level - L->tbclist.p);
  L->tbclist.p = level;
  return 0;
}


void LUA_FUNC_Unlinkupval(LUA_UpValTypeDef *uv)
{
  (void) 0;
  *uv->u.open.previous = uv->u.open.next;
  if (uv->u.open.next)
  {
    uv->u.open.next->u.open.previous = uv->u.open.previous;
  }
}


LUA_StatusTypeDef LUA_FUNC_CloseUpval(LUA_StateTypeDef *L, LUA_StkIdTypeDef level)
{
  LUA_UpValTypeDef *uv;
  {
    while (1)
    {
      int LUA_Value25 = !(!((uv = L->openupval) != 0));
      if (LUA_Value25)
      {
        (void) 0;
        LUA_Value25 = !(!(((LUA_StkIdTypeDef) uv->v.p) >= level));
      }
      if (!LUA_Value25)
        break;
      {
        LUA_TValueTypeDef *slot = &uv->u.value;
        (void) 0;
        LUA_FUNC_Unlinkupval(uv);
        {
          LUA_TValueTypeDef *io1 = slot;
          const LUA_TValueTypeDef *io2 = uv->v.p;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
        uv->v.p = slot;
        if (!(uv->marked & ((1 << 3) | (1 << 4))))
        {
          {
            (void) 0;
            uv->marked |= 1 << 5;
            if (slot->tt_ & (1 << 6))
            {
              int LUA_Value23 = !(!(uv->marked & (1 << 5)));
              if (LUA_Value23)
              {
                (void) 0;
                LUA_Value23 = !(!(slot->value_.gc->marked & ((1 << 3) | (1 << 4))));
              }
              if (LUA_Value23)
              {
                (void) 0;
                (void) 0;
                (void) 0;
                LUA_StatusTypeDef LUA_Status24 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) uv, (LUA_GCObjectTypeDef *) slot->value_.gc);
                if (LUA_Status24 != 0)
                {
                  return LUA_Status24;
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
      LUA_Continue22:
      {
        ;
      }

    }

  }
  return 0;
}


static void LUA_PRIVATE_FUNC_Poptbclist(LUA_StateTypeDef *L)
{
  LUA_StkIdTypeDef tbc = L->tbclist.p;
  (void) 0;
  tbc -= tbc->tbclist.delta;
  {
    while (1)
    {
      if (!((tbc > L->stack.p) && (tbc->tbclist.delta == 0)))
        break;
      tbc -= 65535;
      LUA_Continue26:
      {
        ;
      }

    }

  }
  L->tbclist.p = tbc;
}


LUA_StatusTypeDef LUA_FUNC_Close(LUA_StkIdTypeDef *pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef level, LUA_ThreadStatusTypeDef status, int yy)
{
  ptrdiff_t levelrel = ((char *) level) - ((char *) L->stack.p);
  LUA_StatusTypeDef LUA_Status27 = LUA_FUNC_CloseUpval(L, level);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  {
    while (1)
    {
      if (!(L->tbclist.p >= level))
        break;
      {
        LUA_StkIdTypeDef tbc = L->tbclist.p;
        LUA_PRIVATE_FUNC_Poptbclist(L);
        LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_FUNC_Prepcallclosemth(L, tbc, status, yy);
        if (LUA_Status29 != 0)
        {
          return LUA_Status29;
        }
        level = (LUA_StkIdTypeDef) (((char *) L->stack.p) + levelrel);
      }
      LUA_Continue28:
      {
        ;
      }

    }

  }
  *pResult = level;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_FUNC_NewProTo(LUA_ProtoTypeDef **pResult, LUA_StateTypeDef *L)
{
  LUA_GCObjectTypeDef *LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_GC_NewObj(&LUA_Value30, L, (9 + 1) | (0 << 4), sizeof(LUA_ProtoTypeDef));
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  LUA_GCObjectTypeDef *o = LUA_Value30;
  (void) 0;
  LUA_ProtoTypeDef *f = (LUA_ProtoTypeDef *) o;
  f->k = 0;
  f->sizek = 0;
  f->p = 0;
  f->sizep = 0;
  f->code = 0;
  f->sizecode = 0;
  f->lineinfo = 0;
  f->sizelineinfo = 0;
  f->abslineinfo = 0;
  f->sizeabslineinfo = 0;
  f->upvalues = 0;
  f->sizeupvalues = 0;
  f->numparams = 0;
  f->flag = 0;
  f->maxstacksize = 0;
  f->locvars = 0;
  f->sizelocvars = 0;
  f->linedefined = 0;
  f->lastlinedefined = 0;
  f->source = 0;
  *pResult = f;
  return 0;
  return 0;
}


LUA_UnsignedMemSizeTypeDef LUA_FUNC_ProToSize(LUA_ProtoTypeDef *p)
{
  LUA_UnsignedMemSizeTypeDef sz = (((((LUA_UnsignedMemSizeTypeDef) (sizeof(LUA_ProtoTypeDef))) + (((unsigned int) p->sizep) * (sizeof(LUA_ProtoTypeDef *)))) + (((unsigned int) p->sizek) * (sizeof(LUA_TValueTypeDef)))) + (((unsigned int) p->sizelocvars) * (sizeof(LUA_LocVarTypeDef)))) + (((unsigned int) p->sizeupvalues) * (sizeof(LUA_UpvaldescTypeDef)));
  if (!(p->flag & 4))
  {
    {
      sz += ((unsigned int) p->sizecode) * (sizeof(LUA_InstructionTypeDef));
      sz += ((unsigned int) p->sizelineinfo) * (sizeof(LUA_ByteTypeDef));
      sz += ((unsigned int) p->sizeabslineinfo) * (sizeof(LUA_AbsLineInfoTypeDef));
    }
  }
  return sz;
}


void LUA_FUNC_FreeproTo(LUA_StateTypeDef *L, LUA_ProtoTypeDef *f)
{
  if (!(f->flag & 4))
  {
    {
      LUA_MEM_Free(L, f->code, ((size_t) f->sizecode) * (sizeof(*f->code)));
      LUA_MEM_Free(L, f->lineinfo, ((size_t) f->sizelineinfo) * (sizeof(*f->lineinfo)));
      LUA_MEM_Free(L, f->abslineinfo, ((size_t) f->sizeabslineinfo) * (sizeof(*f->abslineinfo)));
    }
  }
  LUA_MEM_Free(L, f->p, ((size_t) f->sizep) * (sizeof(*f->p)));
  LUA_MEM_Free(L, f->k, ((size_t) f->sizek) * (sizeof(*f->k)));
  LUA_MEM_Free(L, f->locvars, ((size_t) f->sizelocvars) * (sizeof(*f->locvars)));
  LUA_MEM_Free(L, f->upvalues, ((size_t) f->sizeupvalues) * (sizeof(*f->upvalues)));
  LUA_MEM_Free(L, f, sizeof(*f));
}


const char *LUA_FUNC_GetLocalName(const LUA_ProtoTypeDef *f, int local_number, int pc)
{
  int i;
  {
    i = 0;
    while (1)
    {
      if (!((i < f->sizelocvars) && (f->locvars[i].startpc <= pc)))
        break;
      {
        if (pc < f->locvars[i].endpc)
        {
          {
            local_number--;
            if (local_number == 0)
            {
              return (f->locvars[i].varname->shrlen >= 0) ? ((char *) (&f->locvars[i].varname->contents)) : (f->locvars[i].varname->contents);
            }
          }
        }
      }
      LUA_Continue32:
      {
        i++;
      }

    }

  }
  return 0;
}

