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
static const char strlocal[] = "local";
static const char strupval[] = "upvalue";
static const char *LUA_PRIVATE_DEBUG_Funcnamefromcall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, const char **name);
static int LUA_PRIVATE_DEBUG_Currentpc(LUA_CallInfoTypeDef *ci)
{
  (void) 0;
  (void) 0;
  (void) 0;
  return ((int) (ci->u.l.savedpc - (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p->code)) - 1;
}


static int LUA_PRIVATE_DEBUG_Getbaseline(const LUA_ProtoTypeDef *f, int pc, int *basepc)
{
  if ((f->sizeabslineinfo == 0) || (pc < f->abslineinfo[0].pc))
  {
    {
      *basepc = -1;
      return f->linedefined;
    }
  }
  else
  {
    {
      int i = (pc / 128) - 1;
      (void) 0;
      {
        while (1)
        {
          if (!(((i + 1) < f->sizeabslineinfo) && (pc >= f->abslineinfo[i + 1].pc)))
            break;
          i++;
          LUA_Continue1:
          {
            ;
          }

        }

      }
      *basepc = f->abslineinfo[i].pc;
      return f->abslineinfo[i].line;
    }
  }
}


int LUA_DEBUG_GetFuncLine(const LUA_ProtoTypeDef *f, int pc)
{
  if (f->lineinfo == 0)
  {
    return -1;
  }
  else
  {
    {
      int basepc;
      int baseline = LUA_PRIVATE_DEBUG_Getbaseline(f, pc, &basepc);
      {
        while (1)
        {
          if (!((basepc++) < pc))
            break;
          {
            (void) 0;
            baseline += f->lineinfo[basepc];
          }
          LUA_Continue2:
          {
            ;
          }

        }

      }
      return baseline;
    }
  }
}


static int LUA_PRIVATE_DEBUG_Getcurrentline(LUA_CallInfoTypeDef *ci)
{
  (void) 0;
  (void) 0;
  return LUA_DEBUG_GetFuncLine((&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p, LUA_PRIVATE_DEBUG_Currentpc(ci));
}


static void LUA_PRIVATE_DEBUG_Settraps(LUA_CallInfoTypeDef *ci)
{
  {
    while (1)
    {
      if (!(ci != 0))
        break;
      if (!(ci->callstatus & (1u << (12 + 3))))
      {
        ci->u.l.trap = 1;
      }
      LUA_Continue3:
      {
        ci = ci->previous;
      }

    }

  }
}


extern LUA_StatusTypeDef LUA_SetHook(LUA_StateTypeDef *L, LUA_HookTypeDef func, int mask, int count)
{
  if ((func == 0) || (mask == 0))
  {
    {
      mask = 0;
      func = 0;
    }
  }
  L->hook = func;
  L->basehookcount = count;
  L->hookcount = L->basehookcount;
  L->hookmask = (LUA_ByteTypeDef) mask;
  if (mask)
  {
    LUA_PRIVATE_DEBUG_Settraps(L->ci);
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_GetHook(LUA_HookTypeDef *pResult, LUA_StateTypeDef *L)
{
  *pResult = L->hook;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetHookMask(int *pResult, LUA_StateTypeDef *L)
{
  *pResult = L->hookmask;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetHookCount(int *pResult, LUA_StateTypeDef *L)
{
  *pResult = L->basehookcount;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_GetStack(int *pResult, LUA_StateTypeDef *L, int level, LUA_DebugTypeDef *ar)
{
  int status;
  LUA_CallInfoTypeDef *ci;
  if (level < 0)
  {
    *pResult = 0;
    return 0;
  }
  (void) 0;
  {
    ci = L->ci;
    while (1)
    {
      if (!((level > 0) && (ci != (&L->base_ci))))
        break;
      level--;
      LUA_Continue4:
      {
        ci = ci->previous;
      }

    }

  }
  if ((level == 0) && (ci != (&L->base_ci)))
  {
    {
      status = 1;
      ar->i_ci = ci;
    }
  }
  else
  {
    status = 0;
  }
  (void) 0;
  *pResult = status;
  return 0;
  return 0;
}


static const char *LUA_PRIVATE_DEBUG_Upvalname(const LUA_ProtoTypeDef *p, int uv)
{
  (void) 0;
  LUA_TStringTypeDef *s = p->upvalues[uv].name;
  if (s == 0)
  {
    return "?";
  }
  else
  {
    return (s->shrlen >= 0) ? ((char *) (&s->contents)) : (s->contents);
  }
}


static const char *LUA_PRIVATE_DEBUG_Findvararg(LUA_CallInfoTypeDef *ci, int n, LUA_StkIdTypeDef *pos)
{
  (void) 0;
  (void) 0;
  if ((&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p->flag & 1)
  {
    {
      int nextra = ci->u.l.nextraargs;
      if (n >= (-nextra))
      {
        {
          *pos = (ci->func.p - nextra) - (n + 1);
          return "(vararg)";
        }
      }
    }
  }
  return 0;
}


const char *LUA_DEBUG_FindLocal(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, int n, LUA_StkIdTypeDef *pos)
{
  LUA_StkIdTypeDef base = ci->func.p + 1;
  const char *name = 0;
  if (!(ci->callstatus & (1u << (12 + 3))))
  {
    {
      if (n < 0)
      {
        return LUA_PRIVATE_DEBUG_Findvararg(ci, n, pos);
      }
      else
      {
        (void) 0;
        (void) 0;
        name = LUA_FUNC_GetLocalName((&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p, n, LUA_PRIVATE_DEBUG_Currentpc(ci));
      }
    }
  }
  if (name == 0)
  {
    {
      LUA_StkIdTypeDef limit = (ci == L->ci) ? (L->top.p) : (ci->next->func.p);
      if (((limit - base) >= n) && (n > 0))
      {
        {
          name = (!(ci->callstatus & (1u << (12 + 3)))) ? ("(temporary)") : ("(C temporary)");
        }
      }
      else
      {
        return 0;
      }
    }
  }
  if (pos)
  {
    *pos = base + (n - 1);
  }
  return name;
}


extern LUA_StatusTypeDef LUA_GetLocal(const char **pResult, LUA_StateTypeDef *L, const LUA_DebugTypeDef *ar, int n)
{
  const char *name;
  (void) 0;
  if (ar == 0)
  {
    {
      if (!((&(L->top.p - 1)->val)->tt_ == ((6 | (0 << 4)) | (1 << 6))))
      {
        name = 0;
      }
      else
      {
        (void) 0;
        (void) 0;
        name = LUA_FUNC_GetLocalName((&((LUA_ClosureTypeDef *) (&(L->top.p - 1)->val)->value_.gc)->l)->p, n, 0);
      }
    }
  }
  else
  {
    {
      LUA_StkIdTypeDef pos = 0;
      name = LUA_DEBUG_FindLocal(L, ar->i_ci, n, &pos);
      if (name)
      {
        {
          {
            LUA_TValueTypeDef *io1 = &L->top.p->val;
            const LUA_TValueTypeDef *io2 = &pos->val;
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
    }
  }
  (void) 0;
  *pResult = name;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_SetLocal(const char **pResult, LUA_StateTypeDef *L, const LUA_DebugTypeDef *ar, int n)
{
  LUA_StkIdTypeDef pos = 0;
  const char *name;
  (void) 0;
  name = LUA_DEBUG_FindLocal(L, ar->i_ci, n, &pos);
  if (name)
  {
    {
      (void) L;
      (void) 0;
      {
        LUA_TValueTypeDef *io1 = &pos->val;
        const LUA_TValueTypeDef *io2 = &(L->top.p - 1)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->top.p--;
    }
  }
  (void) 0;
  *pResult = name;
  return 0;
  return 0;
}


static void LUA_PRIVATE_DEBUG_Funcinfo(LUA_DebugTypeDef *ar, LUA_ClosureTypeDef *cl)
{
  if (!((cl != 0) && (cl->c.tt == (6 | (0 << 4)))))
  {
    {
      ar->source = "=[C]";
      ar->srclen = ((sizeof("=[C]")) / (sizeof(char))) - 1;
      ar->linedefined = -1;
      ar->lastlinedefined = -1;
      ar->what = "C";
    }
  }
  else
  {
    {
      const LUA_ProtoTypeDef *p = cl->l.p;
      if (p->source)
      {
        {
          char *LUA_Value5;
          if (p->source->shrlen >= 0)
          {
            (void) (ar->srclen = (size_t) p->source->shrlen);
            LUA_Value5 = (char *) (&p->source->contents);
          }
          else
          {
            (void) (ar->srclen = p->source->u.lnglen);
            LUA_Value5 = p->source->contents;
          }
          ar->source = LUA_Value5;
        }
      }
      else
      {
        {
          ar->source = "=?";
          ar->srclen = ((sizeof("=?")) / (sizeof(char))) - 1;
        }
      }
      ar->linedefined = p->linedefined;
      ar->lastlinedefined = p->lastlinedefined;
      ar->what = (ar->linedefined == 0) ? ("main") : ("Lua");
    }
  }
  LUA_OBJECT_ChunkId(ar->short_src, ar->source, ar->srclen);
}


static int LUA_PRIVATE_DEBUG_Nextline(const LUA_ProtoTypeDef *p, int currentline, int pc)
{
  if (p->lineinfo[pc] != (-0x80))
  {
    return currentline + p->lineinfo[pc];
  }
  else
  {
    return LUA_DEBUG_GetFuncLine(p, pc);
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_DEBUG_Collectvalidlines(LUA_StateTypeDef *L, LUA_ClosureTypeDef *f)
{
  if (!((f != 0) && (f->c.tt == (6 | (0 << 4)))))
  {
    {
      (&L->top.p->val)->tt_ = 0 | (0 << 4);
      L->top.p++;
      (void) L;
      (void) 0;
    }
  }
  else
  {
    {
      const LUA_ProtoTypeDef *p = f->l.p;
      int currentline = p->linedefined;
      LUA_TableTypeDef *LUA_Value6;
      LUA_StatusTypeDef LUA_Status7 = LUA_TABLE_New(&LUA_Value6, L);
      if (LUA_Status7 != 0)
      {
        return LUA_Status7;
      }
      LUA_TableTypeDef *t = LUA_Value6;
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
      if (p->lineinfo != 0)
      {
        {
          int i;
          LUA_TValueTypeDef v;
          (&v)->tt_ = 1 | (1 << 4);
          if (!(p->flag & (1 | 2)))
          {
            i = 0;
          }
          else
          {
            {
              (void) 0;
              currentline = LUA_PRIVATE_DEBUG_Nextline(p, currentline, 0);
              i = 1;
            }
          }
          {
            while (1)
            {
              if (!(i < p->sizelineinfo))
                break;
              {
                currentline = LUA_PRIVATE_DEBUG_Nextline(p, currentline, i);
                LUA_StatusTypeDef LUA_Status9 = LUA_TABLE_SetInt(L, t, currentline, &v);
                if (LUA_Status9 != 0)
                {
                  return LUA_Status9;
                }
              }
              LUA_Continue8:
              {
                i++;
              }

            }

          }
        }
      }
    }
  }
  return 0;
}


static const char *LUA_PRIVATE_DEBUG_Getfuncname(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, const char **name)
{
  if ((ci != 0) && (!(ci->callstatus & (((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1))))
  {
    return LUA_PRIVATE_DEBUG_Funcnamefromcall(L, ci->previous, name);
  }
  else
  {
    return 0;
  }
}


static int LUA_PRIVATE_DEBUG_Auxgetinfo(LUA_StateTypeDef *L, const char *what, LUA_DebugTypeDef *ar, LUA_ClosureTypeDef *f, LUA_CallInfoTypeDef *ci)
{
  int status = 1;
  {
    while (1)
    {
      if (!(*what))
        break;
      {
        switch (*what)
        {
          {
            case 'S':
              ;
            {
              LUA_PRIVATE_DEBUG_Funcinfo(ar, f);
              break;
            }

            case 'l':
              ;
            {
              ar->currentline = (ci && (!(ci->callstatus & (1u << (12 + 3))))) ? (LUA_PRIVATE_DEBUG_Getcurrentline(ci)) : (-1);
              break;
            }

            case 'u':
              ;
            {
              ar->nups = (f == 0) ? (0) : (f->c.nupvalues);
              if (!((f != 0) && (f->c.tt == (6 | (0 << 4)))))
              {
                {
                  ar->isvararg = 1;
                  ar->nparams = 0;
                }
              }
              else
              {
                {
                  ar->isvararg = (f->l.p->flag & (1 | 2)) ? (1) : (0);
                  ar->nparams = f->l.p->numparams;
                }
              }
              break;
            }

            case 't':
              ;
            {
              if (ci != 0)
              {
                {
                  ar->istailcall = !(!(ci->callstatus & (((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1)));
                  ar->extraargs = (unsigned char) ((ci->callstatus & (0xfu << 8)) >> 8);
                }
              }
              else
              {
                {
                  ar->istailcall = 0;
                  ar->extraargs = 0;
                }
              }
              break;
            }

            case 'n':
              ;
            {
              ar->namewhat = LUA_PRIVATE_DEBUG_Getfuncname(L, ci, &ar->name);
              if (ar->namewhat == 0)
              {
                {
                  ar->namewhat = "";
                  ar->name = 0;
                }
              }
              break;
            }

            case 'r':
              ;
            {
              if ((ci == 0) || (!(ci->callstatus & (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1))))
              {
                ar->ftransfer = (ar->ntransfer = 0);
              }
              else
              {
                {
                  ar->ftransfer = L->transferinfo.ftransfer;
                  ar->ntransfer = L->transferinfo.ntransfer;
                }
              }
              break;
            }

            case 'L':
              ;

            case 'f':
              ;
              break;

            default:
              ;
              status = 0;

          }
        }

      }
      LUA_Continue10:
      {
        what++;
      }

    }

  }
  return status;
}


extern LUA_StatusTypeDef LUA_GetInfo(int *pResult, LUA_StateTypeDef *L, const char *what, LUA_DebugTypeDef *ar)
{
  int status;
  LUA_ClosureTypeDef *cl;
  LUA_CallInfoTypeDef *ci;
  LUA_TValueTypeDef *func;
  (void) 0;
  if ((*what) == '>')
  {
    {
      ci = 0;
      func = &(L->top.p - 1)->val;
      (void) L;
      (void) 0;
      what++;
      L->top.p--;
    }
  }
  else
  {
    {
      ci = ar->i_ci;
      func = &ci->func.p->val;
      (void) 0;
    }
  }
  LUA_ClosureTypeDef *LUA_Value11;
  if ((func->tt_ == ((6 | (0 << 4)) | (1 << 6))) || (func->tt_ == ((6 | (2 << 4)) | (1 << 6))))
  {
    (void) 0;
    (void) 0;
    LUA_Value11 = (LUA_ClosureTypeDef *) func->value_.gc;
  }
  else
  {
    LUA_Value11 = 0;
  }
  cl = LUA_Value11;
  status = LUA_PRIVATE_DEBUG_Auxgetinfo(L, what, ar, cl, ci);
  if (strchr(what, 'f'))
  {
    {
      {
        LUA_TValueTypeDef *io1 = &L->top.p->val;
        const LUA_TValueTypeDef *io2 = func;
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
  if (strchr(what, 'L'))
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_PRIVATE_DEBUG_Collectvalidlines(L, cl);
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
  }
  (void) 0;
  *pResult = status;
  return 0;
  return 0;
}


static int LUA_PRIVATE_DEBUG_Filterpc(int pc, int jmptarget)
{
  if (pc < jmptarget)
  {
    return -1;
  }
  else
  {
    return pc;
  }
}


static int LUA_PRIVATE_DEBUG_Findsetreg(const LUA_ProtoTypeDef *p, int lastpc, int reg)
{
  int pc;
  int setreg = -1;
  int jmptarget = 0;
  if (luaP_opmodes[(LUA_OpCodeTypeDef) ((p->code[lastpc] >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))] & (1 << 7))
  {
    lastpc--;
  }
  {
    pc = 0;
    while (1)
    {
      if (!(pc < lastpc))
        break;
      {
        LUA_InstructionTypeDef i = p->code[pc];
        LUA_OpCodeTypeDef op = (LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
        int a = (int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
        int change;
        switch (op)
        {
          {
            case OP_LOADNIL:
              ;
            {
              (void) 0;
              int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              change = (a <= reg) && (reg <= (a + b));
              break;
            }

            case OP_TFORCALL:
              ;
            {
              change = reg >= (a + 2);
              break;
            }

            case OP_CALL:
              ;

            case OP_TAILCALL:
              ;
            {
              change = reg >= a;
              break;
            }

            case OP_JMP:
              ;
            {
              (void) 0;
              int b = ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1);
              int dest = (pc + 1) + b;
              if ((dest <= lastpc) && (dest > jmptarget))
              {
                jmptarget = dest;
              }
              change = 0;
              break;
            }

            default:
              ;
              change = (luaP_opmodes[op] & (1 << 3)) && (reg == a);
              break;

          }
        }

        if (change)
        {
          setreg = LUA_PRIVATE_DEBUG_Filterpc(pc, jmptarget);
        }
      }
      LUA_Continue13:
      {
        pc++;
      }

    }

  }
  return setreg;
}


static const char *LUA_PRIVATE_DEBUG_Kname(const LUA_ProtoTypeDef *p, int index, const char **name)
{
  LUA_TValueTypeDef *kvalue = &p->k[index];
  if ((kvalue->tt_ & 0x0F) == 4)
  {
    {
      (void) 0;
      (void) 0;
      char *LUA_Value14;
      if (((LUA_TStringTypeDef *) kvalue->value_.gc)->shrlen >= 0)
      {
        (void) 0;
        (void) 0;
        LUA_Value14 = (char *) (&((LUA_TStringTypeDef *) kvalue->value_.gc)->contents);
      }
      else
      {
        (void) 0;
        (void) 0;
        LUA_Value14 = ((LUA_TStringTypeDef *) kvalue->value_.gc)->contents;
      }
      *name = LUA_Value14;
      return "constant";
    }
  }
  else
  {
    {
      *name = "?";
      return 0;
    }
  }
}


static const char *LUA_PRIVATE_DEBUG_Basicgetobjname(const LUA_ProtoTypeDef *p, int *ppc, int reg, const char **name)
{
  int pc = *ppc;
  *name = LUA_FUNC_GetLocalName(p, reg + 1, pc);
  if (*name)
  {
    return strlocal;
  }
  *ppc = (pc = LUA_PRIVATE_DEBUG_Findsetreg(p, pc, reg));
  if (pc != (-1))
  {
    {
      LUA_InstructionTypeDef i = p->code[pc];
      LUA_OpCodeTypeDef op = (LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
      switch (op)
      {
        {
          case OP_MOVE:
            ;
          {
            (void) 0;
            int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
            if (b < ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))
            {
              return LUA_PRIVATE_DEBUG_Basicgetobjname(p, ppc, b, name);
            }
            break;
          }

          case OP_GETUPVAL:
            ;
          {
            (void) 0;
            *name = LUA_PRIVATE_DEBUG_Upvalname(p, (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
            return strupval;
          }

          case OP_LOADK:
            ;
            (void) 0;
            return LUA_PRIVATE_DEBUG_Kname(p, (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0)), name);

          case OP_LOADKX:
            ;
            (void) 0;
            return LUA_PRIVATE_DEBUG_Kname(p, (int) ((p->code[pc + 1] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)), name);

          default:
            ;
            break;

        }
      }

    }
  }
  return 0;
}


static void LUA_PRIVATE_DEBUG_Rname(const LUA_ProtoTypeDef *p, int pc, int c, const char **name)
{
  const char *what = LUA_PRIVATE_DEBUG_Basicgetobjname(p, &pc, c, name);
  if (!(what && ((*what) == 'c')))
  {
    *name = "?";
  }
}


static const char *LUA_PRIVATE_DEBUG_IsEnv(const LUA_ProtoTypeDef *p, int pc, LUA_InstructionTypeDef i, int isup)
{
  (void) 0;
  int t = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
  const char *name;
  if (isup)
  {
    name = LUA_PRIVATE_DEBUG_Upvalname(p, t);
  }
  else
  {
    {
      const char *what = LUA_PRIVATE_DEBUG_Basicgetobjname(p, &pc, t, &name);
      if ((what != strlocal) && (what != strupval))
      {
        name = 0;
      }
    }
  }
  return (name && (strcmp(name, "_ENV") == 0)) ? ("global") : ("field");
}


static const char *LUA_PRIVATE_DEBUG_Getobjname(const LUA_ProtoTypeDef *p, int lastpc, int reg, const char **name)
{
  const char *kind = LUA_PRIVATE_DEBUG_Basicgetobjname(p, &lastpc, reg, name);
  if (kind != 0)
  {
    return kind;
  }
  else
  {
    if (lastpc != (-1))
    {
      {
        LUA_InstructionTypeDef i = p->code[lastpc];
        LUA_OpCodeTypeDef op = (LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
        switch (op)
        {
          {
            case OP_GETTABUP:
              ;
            {
              (void) 0;
              int k = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_PRIVATE_DEBUG_Kname(p, k, name);
              return LUA_PRIVATE_DEBUG_IsEnv(p, lastpc, i, 1);
            }

            case OP_GETTABLE:
              ;

            case OP_GETVARG:
              ;
            {
              (void) 0;
              int k = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_PRIVATE_DEBUG_Rname(p, lastpc, k, name);
              return LUA_PRIVATE_DEBUG_IsEnv(p, lastpc, i, 0);
            }

            case OP_GETI:
              ;
            {
              *name = "integer index";
              return "field";
            }

            case OP_GETFIELD:
              ;
            {
              (void) 0;
              int k = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_PRIVATE_DEBUG_Kname(p, k, name);
              return LUA_PRIVATE_DEBUG_IsEnv(p, lastpc, i, 0);
            }

            case OP_SELF:
              ;
            {
              (void) 0;
              int k = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              LUA_PRIVATE_DEBUG_Kname(p, k, name);
              return "method";
            }

            default:
              ;
              break;

          }
        }

      }
    }
  }
  return 0;
}


static const char *LUA_PRIVATE_DEBUG_Funcnamefromcode(LUA_StateTypeDef *L, const LUA_ProtoTypeDef *p, int pc, const char **name)
{
  LUA_TMSTypeDef tm = (LUA_TMSTypeDef) 0;
  LUA_InstructionTypeDef i = p->code[pc];
  switch ((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0)))
  {
    {
      case OP_CALL:
        ;

      case OP_TAILCALL:
        ;
        return LUA_PRIVATE_DEBUG_Getobjname(p, pc, (int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)), name);

      case OP_TFORCALL:
        ;
      {
        *name = "for iterator";
        return "for iterator";
      }

      case OP_SELF:
        ;

      case OP_GETTABUP:
        ;

      case OP_GETTABLE:
        ;

      case OP_GETI:
        ;

      case OP_GETFIELD:
        ;
        tm = TM_INDEX;
        break;

      case OP_SETTABUP:
        ;

      case OP_SETTABLE:
        ;

      case OP_SETI:
        ;

      case OP_SETFIELD:
        ;
        tm = TM_NEWINDEX;
        break;

      case OP_MMBIN:
        ;

      case OP_MMBINI:
        ;

      case OP_MMBINK:
        ;
      {
        (void) 0;
        tm = (LUA_TMSTypeDef) ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
        break;
      }

      case OP_UNM:
        ;
        tm = TM_UNM;
        break;

      case OP_BNOT:
        ;
        tm = TM_BNOT;
        break;

      case OP_LEN:
        ;
        tm = TM_LEN;
        break;

      case OP_CONCAT:
        ;
        tm = TM_CONCAT;
        break;

      case OP_EQ:
        ;
        tm = TM_EQ;
        break;

      case OP_LT:
        ;

      case OP_LTI:
        ;

      case OP_GTI:
        ;
        tm = TM_LT;
        break;

      case OP_LE:
        ;

      case OP_LEI:
        ;

      case OP_GEI:
        ;
        tm = TM_LE;
        break;

      case OP_CLOSE:
        ;

      case OP_RETURN:
        ;
        tm = TM_CLOSE;
        break;

      default:
        ;
        return 0;

    }
  }

  (void) 0;
  *name = ((char *) (&L->l_G->tmname[tm]->contents)) + 2;
  return "metamethod";
}


static const char *LUA_PRIVATE_DEBUG_Funcnamefromcall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, const char **name)
{
  if (ci->callstatus & (((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1))
  {
    {
      *name = "?";
      return "hook";
    }
  }
  else
  {
    if (ci->callstatus & (((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1))
    {
      {
        *name = "__gc";
        return "metamethod";
      }
    }
    else
    {
      if (!(ci->callstatus & (1u << (12 + 3))))
      {
        (void) 0;
        (void) 0;
        return LUA_PRIVATE_DEBUG_Funcnamefromcode(L, (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p, LUA_PRIVATE_DEBUG_Currentpc(ci), name);
      }
      else
      {
        return 0;
      }
    }
  }
}


static int LUA_PRIVATE_DEBUG_Instack(LUA_CallInfoTypeDef *ci, const LUA_TValueTypeDef *o)
{
  int pos;
  LUA_StkIdTypeDef base = ci->func.p + 1;
  {
    pos = 0;
    while (1)
    {
      if (!((base + pos) < ci->top.p))
        break;
      {
        if (o == (&(base + pos)->val))
        {
          return pos;
        }
      }
      LUA_Continue15:
      {
        pos++;
      }

    }

  }
  return -1;
}


static const char *LUA_PRIVATE_DEBUG_Getupvalname(LUA_CallInfoTypeDef *ci, const LUA_TValueTypeDef *o, const char **name)
{
  (void) 0;
  (void) 0;
  LUA_LClosureTypeDef *c = &((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l;
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < c->nupvalues))
        break;
      {
        if (c->upvals[i]->v.p == o)
        {
          {
            *name = LUA_PRIVATE_DEBUG_Upvalname(c->p, i);
            return strupval;
          }
        }
      }
      LUA_Continue16:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DEBUG_Formatvarinfo(const char **pResult, LUA_StateTypeDef *L, const char *kind, const char *name)
{
  if (kind == 0)
  {
    *pResult = "";
    return 0;
  }
  else
  {
    const char *LUA_Value17;
    LUA_StatusTypeDef LUA_Status18 = LUA_OBJECT_PushFstring(&LUA_Value17, L, " (%s '%s')", kind, name);
    if (LUA_Status18 != 0)
    {
      return LUA_Status18;
    }
    *pResult = LUA_Value17;
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DEBUG_Varinfo(const char **pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *o)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  const char *name = 0;
  const char *kind = 0;
  if (!(ci->callstatus & (1u << (12 + 3))))
  {
    {
      kind = LUA_PRIVATE_DEBUG_Getupvalname(ci, o, &name);
      if (!kind)
      {
        {
          int reg = LUA_PRIVATE_DEBUG_Instack(ci, o);
          if (reg >= 0)
          {
            (void) 0;
            (void) 0;
            kind = LUA_PRIVATE_DEBUG_Getobjname((&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p, LUA_PRIVATE_DEBUG_Currentpc(ci), reg, &name);
          }
        }
      }
    }
  }
  const char *LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_DEBUG_Formatvarinfo(&LUA_Value19, L, kind, name);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  *pResult = LUA_Value19;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DEBUG_Typeerror(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, const char *op, const char *extra)
{
  const char *LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_TM_ObjTypeName(&LUA_Value21, L, o);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  const char *t = LUA_Value21;
  LUA_StatusTypeDef LUA_Status23 = LUA_DEBUG_RunError(L, "attempt to %s a %s value%s", op, t, extra);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_TypeError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, const char *op)
{
  const char *LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_PRIVATE_DEBUG_Varinfo(&LUA_Value24, L, o);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  LUA_StatusTypeDef LUA_Status26 = LUA_PRIVATE_DEBUG_Typeerror(L, o, op, LUA_Value24);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_CallError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  const char *name = 0;
  const char *kind = LUA_PRIVATE_DEBUG_Funcnamefromcall(L, ci, &name);
  const char *LUA_Value31;
  if (kind)
  {
    const char *LUA_Value27;
    LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_DEBUG_Formatvarinfo(&LUA_Value27, L, kind, name);
    if (LUA_Status28 != 0)
    {
      return LUA_Status28;
    }
    LUA_Value31 = LUA_Value27;
  }
  else
  {
    const char *LUA_Value29;
    LUA_StatusTypeDef LUA_Status30 = LUA_PRIVATE_DEBUG_Varinfo(&LUA_Value29, L, o);
    if (LUA_Status30 != 0)
    {
      return LUA_Status30;
    }
    LUA_Value31 = LUA_Value29;
  }
  const char *extra = LUA_Value31;
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_DEBUG_Typeerror(L, o, "call", extra);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_ForError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, const char *what)
{
  const char *LUA_Value33;
  LUA_StatusTypeDef LUA_Status34 = LUA_TM_ObjTypeName(&LUA_Value33, L, o);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  LUA_StatusTypeDef LUA_Status35 = LUA_DEBUG_RunError(L, "bad 'for' %s (number expected, got %s)", what, LUA_Value33);
  if (LUA_Status35 != 0)
  {
    return LUA_Status35;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_ConcatError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2)
{
  if (((p1->tt_ & 0x0F) == 4) || ((p1->tt_ & 0x0F) == 3))
  {
    p1 = p2;
  }
  LUA_StatusTypeDef LUA_Status36 = LUA_DEBUG_TypeError(L, p1, "concatenate");
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_OpintError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, const char *msg)
{
  if (!((p1->tt_ & 0x0F) == 3))
  {
    p2 = p1;
  }
  LUA_StatusTypeDef LUA_Status37 = LUA_DEBUG_TypeError(L, p2, msg);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_ToIntError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2)
{
  LUA_IntegerTypeDef temp;
  if (!LUA_VM_ToIntegerNs(p1, &temp, F2Ieq))
  {
    p2 = p1;
  }
  const char *LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_PRIVATE_DEBUG_Varinfo(&LUA_Value38, L, p2);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  LUA_StatusTypeDef LUA_Status40 = LUA_DEBUG_RunError(L, "number%s has no integer representation", LUA_Value38);
  if (LUA_Status40 != 0)
  {
    return LUA_Status40;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_OrderError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2)
{
  const char *LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_TM_ObjTypeName(&LUA_Value41, L, p1);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  const char *t1 = LUA_Value41;
  const char *LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_TM_ObjTypeName(&LUA_Value43, L, p2);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  const char *t2 = LUA_Value43;
  if (strcmp(t1, t2) == 0)
  {
    LUA_StatusTypeDef LUA_Status45 = LUA_DEBUG_RunError(L, "attempt to compare two %s values", t1);
    if (LUA_Status45 != 0)
    {
      return LUA_Status45;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status46 = LUA_DEBUG_RunError(L, "attempt to compare %s with %s", t1, t2);
    if (LUA_Status46 != 0)
    {
      return LUA_Status46;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_ErrnNil(LUA_StateTypeDef *L, LUA_LClosureTypeDef *cl, int k)
{
  const char *globalname = "?";
  if (k > 0)
  {
    LUA_PRIVATE_DEBUG_Kname(cl->p, k - 1, &globalname);
  }
  LUA_StatusTypeDef LUA_Status47 = LUA_DEBUG_RunError(L, "global '%s' already defined", globalname);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_AddInfo(const char **pResult, LUA_StateTypeDef *L, const char *msg, LUA_TStringTypeDef *src, int line)
{
  if (src == 0)
  {
    const char *LUA_Value48;
    LUA_StatusTypeDef LUA_Status49 = LUA_OBJECT_PushFstring(&LUA_Value48, L, "?:?: %s", msg);
    if (LUA_Status49 != 0)
    {
      return LUA_Status49;
    }
    *pResult = LUA_Value48;
    return 0;
  }
  else
  {
    {
      char buff[60];
      size_t idlen;
      char *LUA_Value50;
      if (src->shrlen >= 0)
      {
        (void) (idlen = (size_t) src->shrlen);
        LUA_Value50 = (char *) (&src->contents);
      }
      else
      {
        (void) (idlen = src->u.lnglen);
        LUA_Value50 = src->contents;
      }
      const char *id = LUA_Value50;
      LUA_OBJECT_ChunkId(buff, id, idlen);
      const char *LUA_Value51;
      LUA_StatusTypeDef LUA_Status52 = LUA_OBJECT_PushFstring(&LUA_Value51, L, "%s:%d: %s", buff, line, msg);
      if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
      *pResult = LUA_Value51;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_ErrorMsg(LUA_StateTypeDef *L)
{
  if (L->errfunc != 0)
  {
    {
      LUA_StkIdTypeDef errfunc = (LUA_StkIdTypeDef) (((char *) L->stack.p) + L->errfunc);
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
      {
        LUA_TValueTypeDef *io1 = &(L->top.p - 1)->val;
        const LUA_TValueTypeDef *io2 = &errfunc->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->top.p++;
      LUA_StatusTypeDef LUA_Status53 = LUA_DO_CallNoYield(L, L->top.p - 2, 1);
      if (LUA_Status53 != 0)
      {
        return LUA_Status53;
      }
    }
  }
  if (((&(L->top.p - 1)->val)->tt_ & 0x0F) == 0)
  {
    {
      {
        LUA_TValueTypeDef *io = &(L->top.p - 1)->val;
        LUA_TStringTypeDef *LUA_Value54;
        LUA_StatusTypeDef LUA_Status55 = LUA_STRING_NewLstr(&LUA_Value54, L, "<no error object>", ((sizeof("<no error object>")) / (sizeof(char))) - 1);
        if (LUA_Status55 != 0)
        {
          return LUA_Status55;
        }
        LUA_TStringTypeDef *x_ = LUA_Value54;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
    }
  }
  LUA_StatusTypeDef LUA_Status56 = LUA_DO_RaiseStatus(L, 2);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_RunError(LUA_StateTypeDef *L, const char *fmt, ...)
{
  int LUA_VaActive = 0;
  LUA_CallInfoTypeDef *ci = L->ci;
  const char *msg;
  va_list argp;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status57 = LUA_GC_Step(L);
        if (LUA_Status57 != 0)
        {
          if (LUA_VaActive)
            va_end(argp);
          return LUA_Status57;
        }
        (void) 0;
      }
    }
    ;
    (void) 0;
  }
  ;
  {
    LUA_VaStart(argp, fmt);
    LUA_VaActive = 1;
    const char *LUA_Value58;
    LUA_StatusTypeDef LUA_Status59 = LUA_OBJECT_PushVfstring(&LUA_Value58, L, fmt, argp);
    if (LUA_Status59 != 0)
    {
      if (LUA_VaActive)
        va_end(argp);
      return LUA_Status59;
    }
    msg = LUA_Value58;
    LUA_VaEnd(argp);
    LUA_VaActive = 0;
    if (msg == 0)
    {
      LUA_StatusTypeDef LUA_Status60 = LUA_DO_RaiseStatus(L, 4);
      if (LUA_Status60 != 0)
      {
        if (LUA_VaActive)
          va_end(argp);
        return LUA_Status60;
      }
    }
  }
  ;
  if (!(ci->callstatus & (1u << (12 + 3))))
  {
    {
      (void) 0;
      (void) 0;
      const char *LUA_Value61;
      LUA_StatusTypeDef LUA_Status62 = LUA_DEBUG_AddInfo(&LUA_Value61, L, msg, (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p->source, LUA_PRIVATE_DEBUG_Getcurrentline(ci));
      if (LUA_Status62 != 0)
      {
        if (LUA_VaActive)
          va_end(argp);
        return LUA_Status62;
      }
      LUA_Value61;
      {
        LUA_TValueTypeDef *io1 = &(L->top.p - 2)->val;
        const LUA_TValueTypeDef *io2 = &(L->top.p - 1)->val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->top.p--;
    }
  }
  LUA_StatusTypeDef LUA_Status63 = LUA_DEBUG_ErrorMsg(L);
  if (LUA_Status63 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status63;
  }
  return 0;
}


static int LUA_PRIVATE_DEBUG_Changedline(const LUA_ProtoTypeDef *p, int oldpc, int newpc)
{
  if (p->lineinfo == 0)
  {
    return 0;
  }
  if ((newpc - oldpc) < (128 / 2))
  {
    {
      int delta = 0;
      int pc = oldpc;
      {
        while (1)
        {
          if (!1)
            break;
          {
            int lineinfo = p->lineinfo[++pc];
            if (lineinfo == (-0x80))
            {
              break;
            }
            delta += lineinfo;
            if (pc == newpc)
            {
              return delta != 0;
            }
          }
          LUA_Continue64:
          {
            ;
          }

        }

      }
    }
  }
  return LUA_DEBUG_GetFuncLine(p, oldpc) != LUA_DEBUG_GetFuncLine(p, newpc);
}


LUA_StatusTypeDef LUA_DEBUG_TraceCall(int *pResult, LUA_StateTypeDef *L)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  (void) 0;
  (void) 0;
  LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p;
  ci->u.l.trap = 1;
  if (ci->u.l.savedpc == p->code)
  {
    {
      if (p->flag & (1 | 2))
      {
        *pResult = 0;
        return 0;
      }
      else
      {
        if (!(ci->callstatus & ((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1)))
        {
          LUA_StatusTypeDef LUA_Status65 = LUA_DO_HookCall(L, ci);
          if (LUA_Status65 != 0)
          {
            return LUA_Status65;
          }
        }
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_DEBUG_TraceExec(int *pResult, LUA_StateTypeDef *L, const LUA_InstructionTypeDef *pc)
{
  LUA_CallInfoTypeDef *ci = L->ci;
  LUA_ByteTypeDef mask = (LUA_ByteTypeDef) L->hookmask;
  (void) 0;
  (void) 0;
  const LUA_ProtoTypeDef *p = (&((LUA_ClosureTypeDef *) (&ci->func.p->val)->value_.gc)->l)->p;
  int counthook;
  if (!(mask & ((1 << 2) | (1 << 3))))
  {
    {
      ci->u.l.trap = 0;
      *pResult = 0;
      return 0;
    }
  }
  pc++;
  ci->u.l.savedpc = pc;
  counthook = (mask & (1 << 3)) && ((--L->hookcount) == 0);
  if (counthook)
  {
    L->hookcount = L->basehookcount;
  }
  else
  {
    if (!(mask & (1 << 2)))
    {
      *pResult = 1;
      return 0;
    }
  }
  if (ci->callstatus & ((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1))
  {
    {
      ci->callstatus &= ~((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1);
      *pResult = 1;
      return 0;
    }
  }
  if (!LUA_P_IsIT(*(ci->u.l.savedpc - 1)))
  {
    L->top.p = ci->top.p;
  }
  if (counthook)
  {
    LUA_StatusTypeDef LUA_Status66 = LUA_DO_Hook(L, 3, -1, 0, 0);
    if (LUA_Status66 != 0)
    {
      return LUA_Status66;
    }
  }
  if (mask & (1 << 2))
  {
    {
      int oldpc = (L->oldpc < p->sizecode) ? (L->oldpc) : (0);
      int npci = ((int) (pc - p->code)) - 1;
      if ((npci <= oldpc) || LUA_PRIVATE_DEBUG_Changedline(p, oldpc, npci))
      {
        {
          int newline = LUA_DEBUG_GetFuncLine(p, npci);
          LUA_StatusTypeDef LUA_Status67 = LUA_DO_Hook(L, 2, newline, 0, 0);
          if (LUA_Status67 != 0)
          {
            return LUA_Status67;
          }
        }
      }
      L->oldpc = npci;
    }
  }
  if (L->status == 1)
  {
    {
      if (counthook)
      {
        L->hookcount = 1;
      }
      ci->callstatus |= (((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1;
      LUA_StatusTypeDef LUA_Status68 = LUA_DO_RaiseStatus(L, 1);
      if (LUA_Status68 != 0)
      {
        return LUA_Status68;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}

