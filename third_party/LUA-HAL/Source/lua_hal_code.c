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
static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodesJ(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int sj, int k);
LUA_StatusTypeDef LUA_CODE_SemError(LUA_LexStateTypeDef *ls, const char *fmt, ...)
{
  int LUA_VaActive = 0;
  const char *msg;
  va_list argp;
  {
    LUA_VaStart(argp, fmt);
    LUA_VaActive = 1;
    const char *LUA_Value1;
    LUA_StatusTypeDef LUA_Status2 = LUA_OBJECT_PushVfstring(&LUA_Value1, ls->L, fmt, argp);
    if (LUA_Status2 != 0)
    {
      if (LUA_VaActive)
        va_end(argp);
      return LUA_Status2;
    }
    msg = LUA_Value1;
    LUA_VaEnd(argp);
    LUA_VaActive = 0;
    if (msg == 0)
    {
      LUA_StatusTypeDef LUA_Status3 = LUA_DO_RaiseStatus(ls->L, 4);
      if (LUA_Status3 != 0)
      {
        if (LUA_VaActive)
          va_end(argp);
        return LUA_Status3;
      }
    }
  }
  ;
  ls->t.token = 0;
  ls->linenumber = ls->lastline;
  LUA_StatusTypeDef LUA_Status4 = LUA_LEX_SyntaxError(ls, msg);
  if (LUA_Status4 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status4;
  }
  return 0;
}


static int LUA_PRIVATE_CODE_Tonumeral(const LUA_ExpdescTypeDef *e, LUA_TValueTypeDef *v)
{
  if (e->t != e->f)
  {
    return 0;
  }
  switch (e->k)
  {
    {
      case VKINT:
        ;
        if (v)
      {
        {
          LUA_TValueTypeDef *io = v;
          io->value_.i = e->u.ival;
          io->tt_ = 3 | (0 << 4);
        }
      }
        ;
        return 1;

      case VKFLT:
        ;
        if (v)
      {
        {
          LUA_TValueTypeDef *io = v;
          io->value_.n = e->u.nval;
          io->tt_ = 3 | (1 << 4);
        }
      }
        ;
        return 1;

      default:
        ;
        return 0;

    }
  }

}


static LUA_TValueTypeDef *LUA_PRIVATE_CODE_Const2val(LUA_FuncStateTypeDef *fs, const LUA_ExpdescTypeDef *e)
{
  (void) 0;
  return &fs->ls->dyd->actvar.arr[e->u.info].k;
}


int LUA_CODE_Exp2const(LUA_FuncStateTypeDef *fs, const LUA_ExpdescTypeDef *e, LUA_TValueTypeDef *v)
{
  if (e->t != e->f)
  {
    return 0;
  }
  switch (e->k)
  {
    {
      case VFALSE:
        ;
        v->tt_ = 1 | (0 << 4);
        return 1;

      case VTRUE:
        ;
        v->tt_ = 1 | (1 << 4);
        return 1;

      case VNIL:
        ;
        v->tt_ = 0 | (0 << 4);
        return 1;

      case VKSTR:
        ;
      {
        {
          LUA_TValueTypeDef *io = v;
          LUA_TStringTypeDef *x_ = e->u.strval;
          (void) 0;
          io->value_.gc = (LUA_GCObjectTypeDef *) x_;
          io->tt_ = x_->tt | (1 << 6);
          (void) fs->ls->L;
          (void) 0;
        }
        ;
        return 1;
      }

      case VCONST:
        ;
      {
        {
          LUA_TValueTypeDef *io1 = v;
          const LUA_TValueTypeDef *io2 = LUA_PRIVATE_CODE_Const2val(fs, e);
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) fs->ls->L;
          (void) 0;
          (void) 0;
        }
        ;
        return 1;
      }

      default:
        ;
        return LUA_PRIVATE_CODE_Tonumeral(e, v);

    }
  }

}


static LUA_InstructionTypeDef *LUA_PRIVATE_CODE_Previousinstruction(LUA_FuncStateTypeDef *fs)
{
  static const LUA_InstructionTypeDef invalidinstruction = ~((LUA_InstructionTypeDef) 0);
  if (fs->pc > fs->lasttarget)
  {
    return &fs->f->code[fs->pc - 1];
  }
  else
  {
    return (LUA_InstructionTypeDef *) (&invalidinstruction);
  }
}


LUA_StatusTypeDef LUA_CODE_Nil(LUA_FuncStateTypeDef *fs, int from, int n)
{
  int l = (from + n) - 1;
  LUA_InstructionTypeDef *previous = LUA_PRIVATE_CODE_Previousinstruction(fs);
  if (((LUA_OpCodeTypeDef) (((*previous) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_LOADNIL)
  {
    {
      int pfrom = (int) (((*previous) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
      (void) 0;
      int pl = pfrom + ((int) (((*previous) >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
      if (((pfrom <= from) && (from <= (pl + 1))) || ((from <= pfrom) && (pfrom <= (l + 1))))
      {
        {
          if (pfrom < from)
          {
            from = pfrom;
          }
          if (pl > l)
          {
            l = pl;
          }
          *previous = ((*previous) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)))) | ((((LUA_InstructionTypeDef) from) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)));
          *previous = ((*previous) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)))) | ((((LUA_InstructionTypeDef) (l - from)) << (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)));
          return 0;
        }
      }
    }
  }
  int LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_CODE_CodeABCk(&LUA_Value5, fs, OP_LOADNIL, from, n - 1, 0, 0);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  LUA_Value5;
  return 0;
}


static int LUA_PRIVATE_CODE_Getjump(LUA_FuncStateTypeDef *fs, int pc)
{
  (void) 0;
  int offset = ((int) ((fs->f->code[pc] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1);
  if (offset == (-1))
  {
    return -1;
  }
  else
  {
    return (pc + 1) + offset;
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Fixjump(LUA_FuncStateTypeDef *fs, int pc, int dest)
{
  LUA_InstructionTypeDef *jmp = &fs->f->code[pc];
  int offset = dest - (pc + 1);
  (void) 0;
  if (!(((-(((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) <= offset) && (offset <= (((1 << (((8 + 8) + 1) + 8)) - 1) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)))))
  {
    LUA_StatusTypeDef LUA_Status7 = LUA_LEX_SyntaxError(fs->ls, "control structure too long");
    if (LUA_Status7 != 0)
    {
      return LUA_Status7;
    }
  }
  (void) 0;
  *jmp = ((*jmp) & (~((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << (0 + 7)))) | ((((LUA_InstructionTypeDef) ((unsigned int) (offset + (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)))) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << (0 + 7)));
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Concat(LUA_FuncStateTypeDef *fs, int *l1, int l2)
{
  if (l2 == (-1))
  {
    return 0;
  }
  else
  {
    if ((*l1) == (-1))
    {
      *l1 = l2;
    }
    else
    {
      {
        int list = *l1;
        int next;
        {
          while (1)
          {
            if (!((next = LUA_PRIVATE_CODE_Getjump(fs, list)) != (-1)))
              break;
            list = next;
            LUA_Continue8:
            {
              ;
            }

          }

        }
        LUA_StatusTypeDef LUA_Status9 = LUA_PRIVATE_CODE_Fixjump(fs, list, l2);
        if (LUA_Status9 != 0)
        {
          return LUA_Status9;
        }
      }
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Jump(int *pResult, LUA_FuncStateTypeDef *fs)
{
  int LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_PRIVATE_CODE_CodesJ(&LUA_Value10, fs, OP_JMP, -1, 0);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  *pResult = LUA_Value10;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Ret(LUA_FuncStateTypeDef *fs, int first, int nret)
{
  LUA_OpCodeTypeDef op;
  switch (nret)
  {
    {
      case 0:
        ;
        op = OP_RETURN0;
        break;

      case 1:
        ;
        op = OP_RETURN1;
        break;

      default:
        ;
        op = OP_RETURN;
        break;

    }
  }

  LUA_StatusTypeDef LUA_Status12 = LUA_PARSE_CheckLimit(fs, nret + 1, (1 << 8) - 1, "returns");
  if (LUA_Status12 != 0)
  {
    return LUA_Status12;
  }
  int LUA_Value13;
  LUA_StatusTypeDef LUA_Status14 = LUA_CODE_CodeABCk(&LUA_Value13, fs, op, first, nret + 1, 0, 0);
  if (LUA_Status14 != 0)
  {
    return LUA_Status14;
  }
  LUA_Value13;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Condjump(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef op, int A, int B, int C, int k)
{
  int LUA_Value15;
  LUA_StatusTypeDef LUA_Status16 = LUA_CODE_CodeABCk(&LUA_Value15, fs, op, A, B, C, k);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  LUA_Value15;
  int LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_CODE_Jump(&LUA_Value17, fs);
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  *pResult = LUA_Value17;
  return 0;
  return 0;
}


int LUA_CODE_GetLabel(LUA_FuncStateTypeDef *fs)
{
  fs->lasttarget = fs->pc;
  return fs->pc;
}


static LUA_InstructionTypeDef *LUA_PRIVATE_CODE_Getjumpcontrol(LUA_FuncStateTypeDef *fs, int pc)
{
  LUA_InstructionTypeDef *pi = &fs->f->code[pc];
  if ((pc >= 1) && (luaP_opmodes[(LUA_OpCodeTypeDef) (((*(pi - 1)) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))] & (1 << 4)))
  {
    return pi - 1;
  }
  else
  {
    return pi;
  }
}


static int LUA_PRIVATE_CODE_Patchtestreg(LUA_FuncStateTypeDef *fs, int node, int reg)
{
  LUA_InstructionTypeDef *i = LUA_PRIVATE_CODE_Getjumpcontrol(fs, node);
  if (((LUA_OpCodeTypeDef) (((*i) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) != OP_TESTSET)
  {
    return 0;
  }
  int LUA_Value19 = !(!(reg != ((1 << 8) - 1)));
  if (LUA_Value19)
  {
    (void) 0;
    LUA_Value19 = !(!(reg != ((int) (((*i) >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)))));
  }
  if (LUA_Value19)
  {
    *i = ((*i) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)))) | ((((LUA_InstructionTypeDef) reg) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)));
  }
  else
  {
    {
      (void) 0;
      *i = ((((((LUA_InstructionTypeDef) OP_TEST) << 0) | (((LUA_InstructionTypeDef) ((int) (((*i) >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)))) << (0 + 7))) | (((LUA_InstructionTypeDef) 0) << (((0 + 7) + 8) + 1))) | (((LUA_InstructionTypeDef) 0) << ((((0 + 7) + 8) + 1) + 8))) | (((LUA_InstructionTypeDef) ((int) (((*i) >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0)))) << ((0 + 7) + 8));
    }
  }
  return 1;
}


static void LUA_PRIVATE_CODE_Removevalues(LUA_FuncStateTypeDef *fs, int list)
{
  {
    while (1)
    {
      if (!(list != (-1)))
        break;
      LUA_PRIVATE_CODE_Patchtestreg(fs, list, (1 << 8) - 1);
      LUA_Continue20:
      {
        list = LUA_PRIVATE_CODE_Getjump(fs, list);
      }

    }

  }
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Patchlistaux(LUA_FuncStateTypeDef *fs, int list, int vtarget, int reg, int dtarget)
{
  {
    while (1)
    {
      if (!(list != (-1)))
        break;
      {
        int next = LUA_PRIVATE_CODE_Getjump(fs, list);
        if (LUA_PRIVATE_CODE_Patchtestreg(fs, list, reg))
        {
          LUA_StatusTypeDef LUA_Status22 = LUA_PRIVATE_CODE_Fixjump(fs, list, vtarget);
          if (LUA_Status22 != 0)
          {
            return LUA_Status22;
          }
        }
        else
        {
          LUA_StatusTypeDef LUA_Status23 = LUA_PRIVATE_CODE_Fixjump(fs, list, dtarget);
          if (LUA_Status23 != 0)
          {
            return LUA_Status23;
          }
        }
        list = next;
      }
      LUA_Continue21:
      {
        ;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_PAtChlIsT(LUA_FuncStateTypeDef *fs, int list, int target)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status24 = LUA_PRIVATE_CODE_Patchlistaux(fs, list, target, (1 << 8) - 1, target);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_PAtChToHere(LUA_FuncStateTypeDef *fs, int list)
{
  int hr = LUA_CODE_GetLabel(fs);
  LUA_StatusTypeDef LUA_Status25 = LUA_CODE_PAtChlIsT(fs, list, hr);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Savelineinfo(LUA_FuncStateTypeDef *fs, LUA_ProtoTypeDef *f, int line)
{
  int linedif = line - fs->previousline;
  int pc = fs->pc - 1;
  if ((abs(linedif) >= 0x80) || ((fs->iwthabs++) >= 128))
  {
    {
      void *LUA_Value26;
      LUA_StatusTypeDef LUA_Status27 = LUA_MEM_Growaux(&LUA_Value26, fs->ls->L, f->abslineinfo, fs->nabslineinfo, &f->sizeabslineinfo, sizeof(LUA_AbsLineInfoTypeDef), (((size_t) 2147483647) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_AbsLineInfoTypeDef)))) ? (2147483647) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_AbsLineInfoTypeDef)))), "lines");
      if (LUA_Status27 != 0)
      {
        return LUA_Status27;
      }
      f->abslineinfo = (LUA_AbsLineInfoTypeDef *) LUA_Value26;
      f->abslineinfo[fs->nabslineinfo].pc = pc;
      f->abslineinfo[fs->nabslineinfo++].line = line;
      linedif = -0x80;
      fs->iwthabs = 1;
    }
  }
  void *LUA_Value28;
  LUA_StatusTypeDef LUA_Status29 = LUA_MEM_Growaux(&LUA_Value28, fs->ls->L, f->lineinfo, pc, &f->sizelineinfo, sizeof(LUA_SignedByteTypeDef), (((size_t) 2147483647) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_SignedByteTypeDef)))) ? (2147483647) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_SignedByteTypeDef)))), "opcodes");
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  f->lineinfo = (LUA_SignedByteTypeDef *) LUA_Value28;
  f->lineinfo[pc] = (LUA_SignedByteTypeDef) linedif;
  fs->previousline = line;
  return 0;
}


static void LUA_PRIVATE_CODE_Removelastlineinfo(LUA_FuncStateTypeDef *fs)
{
  LUA_ProtoTypeDef *f = fs->f;
  int pc = fs->pc - 1;
  if (f->lineinfo[pc] != (-0x80))
  {
    {
      fs->previousline -= f->lineinfo[pc];
      fs->iwthabs--;
    }
  }
  else
  {
    {
      (void) 0;
      fs->nabslineinfo--;
      fs->iwthabs = 128 + 1;
    }
  }
}


static void LUA_PRIVATE_CODE_Removelastinstruction(LUA_FuncStateTypeDef *fs)
{
  LUA_PRIVATE_CODE_Removelastlineinfo(fs);
  fs->pc--;
}


LUA_StatusTypeDef LUA_CODE_Code(int *pResult, LUA_FuncStateTypeDef *fs, LUA_InstructionTypeDef i)
{
  LUA_ProtoTypeDef *f = fs->f;
  void *LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_MEM_Growaux(&LUA_Value30, fs->ls->L, f->code, fs->pc, &f->sizecode, sizeof(LUA_InstructionTypeDef), (((size_t) 2147483647) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_InstructionTypeDef)))) ? (2147483647) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_InstructionTypeDef)))), "opcodes");
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  f->code = (LUA_InstructionTypeDef *) LUA_Value30;
  f->code[fs->pc++] = i;
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_CODE_Savelineinfo(fs, f, fs->ls->lastline);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  *pResult = fs->pc - 1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_CodeABCk(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int B, int C, int k)
{
  (void) 0;
  (void) 0;
  int LUA_Value33;
  LUA_StatusTypeDef LUA_Status34 = LUA_CODE_Code(&LUA_Value33, fs, ((((((LUA_InstructionTypeDef) o) << 0) | (((LUA_InstructionTypeDef) A) << (0 + 7))) | (((LUA_InstructionTypeDef) B) << (((0 + 7) + 8) + 1))) | (((LUA_InstructionTypeDef) C) << ((((0 + 7) + 8) + 1) + 8))) | (((LUA_InstructionTypeDef) k) << ((0 + 7) + 8)));
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  *pResult = LUA_Value33;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_CodevABCk(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int B, int C, int k)
{
  (void) 0;
  (void) 0;
  int LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_CODE_Code(&LUA_Value35, fs, ((((((LUA_InstructionTypeDef) o) << 0) | (((LUA_InstructionTypeDef) A) << (0 + 7))) | (((LUA_InstructionTypeDef) B) << (((0 + 7) + 8) + 1))) | (((LUA_InstructionTypeDef) C) << ((((0 + 7) + 8) + 1) + 6))) | (((LUA_InstructionTypeDef) k) << ((0 + 7) + 8)));
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  *pResult = LUA_Value35;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_CodeABx(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int Bc)
{
  (void) 0;
  (void) 0;
  int LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_CODE_Code(&LUA_Value37, fs, ((((LUA_InstructionTypeDef) o) << 0) | (((LUA_InstructionTypeDef) A) << (0 + 7))) | (((LUA_InstructionTypeDef) Bc) << ((0 + 7) + 8)));
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  *pResult = LUA_Value37;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodeAsBx(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int Bc)
{
  int b = Bc + (((1 << ((8 + 8) + 1)) - 1) >> 1);
  (void) 0;
  (void) 0;
  int LUA_Value39;
  LUA_StatusTypeDef LUA_Status40 = LUA_CODE_Code(&LUA_Value39, fs, ((((LUA_InstructionTypeDef) o) << 0) | (((LUA_InstructionTypeDef) A) << (0 + 7))) | (((LUA_InstructionTypeDef) b) << ((0 + 7) + 8)));
  if (LUA_Status40 != 0)
  {
    return LUA_Status40;
  }
  *pResult = LUA_Value39;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodesJ(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int sj, int k)
{
  int j = sj + (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1);
  (void) 0;
  (void) 0;
  int LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_CODE_Code(&LUA_Value41, fs, ((((LUA_InstructionTypeDef) o) << 0) | (((LUA_InstructionTypeDef) j) << (0 + 7))) | (((LUA_InstructionTypeDef) k) << ((0 + 7) + 8)));
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  *pResult = LUA_Value41;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codeextraarg(int *pResult, LUA_FuncStateTypeDef *fs, int A)
{
  (void) 0;
  int LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_CODE_Code(&LUA_Value43, fs, (((LUA_InstructionTypeDef) OP_EXTRAARG) << 0) | (((LUA_InstructionTypeDef) A) << (0 + 7)));
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  *pResult = LUA_Value43;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_codek(int *pResult, LUA_FuncStateTypeDef *fs, int reg, int k)
{
  if (k <= ((1 << ((8 + 8) + 1)) - 1))
  {
    int LUA_Value45;
    LUA_StatusTypeDef LUA_Status46 = LUA_CODE_CodeABx(&LUA_Value45, fs, OP_LOADK, reg, k);
    if (LUA_Status46 != 0)
    {
      return LUA_Status46;
    }
    *pResult = LUA_Value45;
    return 0;
  }
  else
  {
    {
      int LUA_Value47;
      LUA_StatusTypeDef LUA_Status48 = LUA_CODE_CodeABx(&LUA_Value47, fs, OP_LOADKX, reg, 0);
      if (LUA_Status48 != 0)
      {
        return LUA_Status48;
      }
      int p = LUA_Value47;
      int LUA_Value49;
      LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_CODE_Codeextraarg(&LUA_Value49, fs, k);
      if (LUA_Status50 != 0)
      {
        return LUA_Status50;
      }
      LUA_Value49;
      *pResult = p;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_CheckStack(LUA_FuncStateTypeDef *fs, int n)
{
  int newstack = fs->freereg + n;
  if (newstack > fs->f->maxstacksize)
  {
    {
      LUA_StatusTypeDef LUA_Status51 = LUA_PARSE_CheckLimit(fs, newstack, (1 << 8) - 1, "registers");
      if (LUA_Status51 != 0)
      {
        return LUA_Status51;
      }
      fs->f->maxstacksize = (LUA_ByteTypeDef) newstack;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Reserveregs(LUA_FuncStateTypeDef *fs, int n)
{
  LUA_StatusTypeDef LUA_Status52 = LUA_CODE_CheckStack(fs, n);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  fs->freereg = (LUA_ByteTypeDef) (fs->freereg + n);
  return 0;
}


static void LUA_PRIVATE_CODE_Freereg(LUA_FuncStateTypeDef *fs, int reg)
{
  if (reg >= LUA_PARSE_NvarStack(fs))
  {
    {
      fs->freereg--;
      (void) 0;
    }
  }
}


static void LUA_PRIVATE_CODE_Freeregs(LUA_FuncStateTypeDef *fs, int r1, int r2)
{
  if (r1 > r2)
  {
    {
      LUA_PRIVATE_CODE_Freereg(fs, r1);
      LUA_PRIVATE_CODE_Freereg(fs, r2);
    }
  }
  else
  {
    {
      LUA_PRIVATE_CODE_Freereg(fs, r2);
      LUA_PRIVATE_CODE_Freereg(fs, r1);
    }
  }
}


static void LUA_PRIVATE_CODE_Freeexp(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if (e->k == VNONRELOC)
  {
    LUA_PRIVATE_CODE_Freereg(fs, e->u.info);
  }
}


static void LUA_PRIVATE_CODE_Freeexps(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2)
{
  int r1 = (e1->k == VNONRELOC) ? (e1->u.info) : (-1);
  int r2 = (e2->k == VNONRELOC) ? (e2->u.info) : (-1);
  LUA_PRIVATE_CODE_Freeregs(fs, r1, r2);
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Addk(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ProtoTypeDef *f, LUA_TValueTypeDef *v)
{
  LUA_StateTypeDef *L = fs->ls->L;
  int oldsize = f->sizek;
  int k = fs->nk;
  void *LUA_Value53;
  LUA_StatusTypeDef LUA_Status54 = LUA_MEM_Growaux(&LUA_Value53, L, f->k, k, &f->sizek, sizeof(LUA_TValueTypeDef), (((size_t) ((1 << (((8 + 8) + 1) + 8)) - 1)) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_TValueTypeDef)))) ? ((1 << (((8 + 8) + 1) + 8)) - 1) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_TValueTypeDef)))), "constants");
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  f->k = (LUA_TValueTypeDef *) LUA_Value53;
  {
    while (1)
    {
      if (!(oldsize < f->sizek))
        break;
      (&f->k[oldsize++])->tt_ = 0 | (0 << 4);
      LUA_Continue55:
      {
        ;
      }

    }

  }
  {
    LUA_TValueTypeDef *io1 = &f->k[k];
    const LUA_TValueTypeDef *io2 = v;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) L;
    (void) 0;
    (void) 0;
  }
  ;
  fs->nk++;
  if (v->tt_ & (1 << 6))
  {
    int LUA_Value56 = !(!(f->marked & (1 << 5)));
    if (LUA_Value56)
    {
      (void) 0;
      LUA_Value56 = !(!(v->value_.gc->marked & ((1 << 3) | (1 << 4))));
    }
    if (LUA_Value56)
    {
      (void) 0;
      (void) 0;
      (void) 0;
      LUA_StatusTypeDef LUA_Status57 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) f, (LUA_GCObjectTypeDef *) v->value_.gc);
      if (LUA_Status57 != 0)
      {
        return LUA_Status57;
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
  *pResult = k;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_K2proto(int *pResult, LUA_FuncStateTypeDef *fs, LUA_TValueTypeDef *key, LUA_TValueTypeDef *v)
{
  LUA_TValueTypeDef val;
  LUA_ProtoTypeDef *f = fs->f;
  int tag = LUA_TABLE_Get(fs->kcache, key, &val);
  if (!((tag & 0x0F) == 0))
  {
    {
      (void) 0;
      int k = (int) (&val)->value_.i;
      (void) 0;
      *pResult = k;
      return 0;
    }
  }
  else
  {
    {
      int LUA_Value58;
      LUA_StatusTypeDef LUA_Status59 = LUA_PRIVATE_CODE_Addk(&LUA_Value58, fs, f, v);
      if (LUA_Status59 != 0)
      {
        return LUA_Status59;
      }
      int k = LUA_Value58;
      {
        LUA_TValueTypeDef *io = &val;
        io->value_.i = k;
        io->tt_ = 3 | (0 << 4);
      }
      ;
      LUA_StatusTypeDef LUA_Status60 = LUA_TABLE_Set(fs->ls->L, fs->kcache, key, &val);
      if (LUA_Status60 != 0)
      {
        return LUA_Status60;
      }
      *pResult = k;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_StringK(int *pResult, LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *s)
{
  LUA_TValueTypeDef o;
  {
    LUA_TValueTypeDef *io = &o;
    LUA_TStringTypeDef *x_ = s;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) fs->ls->L;
    (void) 0;
  }
  ;
  int LUA_Value61;
  LUA_StatusTypeDef LUA_Status62 = LUA_PRIVATE_CODE_K2proto(&LUA_Value61, fs, &o, &o);
  if (LUA_Status62 != 0)
  {
    return LUA_Status62;
  }
  *pResult = LUA_Value61;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_intK(int *pResult, LUA_FuncStateTypeDef *fs, LUA_IntegerTypeDef n)
{
  LUA_TValueTypeDef o;
  {
    LUA_TValueTypeDef *io = &o;
    io->value_.i = n;
    io->tt_ = 3 | (0 << 4);
  }
  ;
  int LUA_Value63;
  LUA_StatusTypeDef LUA_Status64 = LUA_PRIVATE_CODE_K2proto(&LUA_Value63, fs, &o, &o);
  if (LUA_Status64 != 0)
  {
    return LUA_Status64;
  }
  *pResult = LUA_Value63;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_numberK(int *pResult, LUA_FuncStateTypeDef *fs, LUA_NumberTypeDef r)
{
  LUA_TValueTypeDef o;
  LUA_TValueTypeDef kv;
  {
    LUA_TValueTypeDef *io = &o;
    io->value_.n = r;
    io->tt_ = 3 | (1 << 4);
  }
  ;
  if (r == 0)
  {
    {
      {
        LUA_TValueTypeDef *io = &kv;
        io->value_.p = fs;
        io->tt_ = 2 | (0 << 4);
      }
      ;
      int LUA_Value65;
      LUA_StatusTypeDef LUA_Status66 = LUA_PRIVATE_CODE_K2proto(&LUA_Value65, fs, &kv, &o);
      if (LUA_Status66 != 0)
      {
        return LUA_Status66;
      }
      *pResult = LUA_Value65;
      return 0;
    }
  }
  else
  {
    {
      const int nbm = DBL_MANT_DIG;
      const LUA_NumberTypeDef q = ldexp(1.0, (-nbm) + 1);
      const LUA_NumberTypeDef k = r * (1 + q);
      LUA_IntegerTypeDef ik;
      {
        LUA_TValueTypeDef *io = &kv;
        io->value_.n = k;
        io->tt_ = 3 | (1 << 4);
      }
      ;
      if (!LUA_VM_FltToInteger(k, &ik, F2Ieq))
      {
        {
          int LUA_Value67;
          LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_CODE_K2proto(&LUA_Value67, fs, &kv, &o);
          if (LUA_Status68 != 0)
          {
            return LUA_Status68;
          }
          int n = LUA_Value67;
          int LUA_Value69;
          LUA_StatusTypeDef LUA_Status70 = LUA_VM_EqualObj(&LUA_Value69, 0, &fs->f->k[n], &o);
          if (LUA_Status70 != 0)
          {
            return LUA_Status70;
          }
          if (LUA_Value69)
          {
            *pResult = n;
            return 0;
          }
        }
      }
      int LUA_Value71;
      LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_CODE_Addk(&LUA_Value71, fs, fs->f, &o);
      if (LUA_Status72 != 0)
      {
        return LUA_Status72;
      }
      *pResult = LUA_Value71;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_BoolF(int *pResult, LUA_FuncStateTypeDef *fs)
{
  LUA_TValueTypeDef o;
  (&o)->tt_ = 1 | (0 << 4);
  int LUA_Value73;
  LUA_StatusTypeDef LUA_Status74 = LUA_PRIVATE_CODE_K2proto(&LUA_Value73, fs, &o, &o);
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  *pResult = LUA_Value73;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_BoolT(int *pResult, LUA_FuncStateTypeDef *fs)
{
  LUA_TValueTypeDef o;
  (&o)->tt_ = 1 | (1 << 4);
  int LUA_Value75;
  LUA_StatusTypeDef LUA_Status76 = LUA_PRIVATE_CODE_K2proto(&LUA_Value75, fs, &o, &o);
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  *pResult = LUA_Value75;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_NilK(int *pResult, LUA_FuncStateTypeDef *fs)
{
  LUA_StateTypeDef *L = fs->ls->L;
  LUA_TValueTypeDef k;
  {
    LUA_TValueTypeDef *io = &k;
    LUA_TableTypeDef *x_ = fs->kcache;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  int LUA_Value77;
  LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_CODE_K2proto(&LUA_Value77, fs, &k, &L->l_G->nilvalue);
  if (LUA_Status78 != 0)
  {
    return LUA_Status78;
  }
  *pResult = LUA_Value77;
  return 0;
  return 0;
}


static int LUA_PRIVATE_CODE_FitsC(LUA_IntegerTypeDef i)
{
  return (((LUA_UnsignedTypeDef) i) + (((1 << 8) - 1) >> 1)) <= ((unsigned int) ((1 << 8) - 1));
}


static int LUA_PRIVATE_CODE_FitsBx(LUA_IntegerTypeDef i)
{
  return ((-(((1 << ((8 + 8) + 1)) - 1) >> 1)) <= i) && (i <= (((1 << ((8 + 8) + 1)) - 1) - (((1 << ((8 + 8) + 1)) - 1) >> 1)));
}


LUA_StatusTypeDef LUA_CODE_Int(LUA_FuncStateTypeDef *fs, int reg, LUA_IntegerTypeDef i)
{
  if (LUA_PRIVATE_CODE_FitsBx(i))
  {
    int LUA_Value79;
    LUA_StatusTypeDef LUA_Status80 = LUA_PRIVATE_CODE_CodeAsBx(&LUA_Value79, fs, OP_LOADI, reg, (int) i);
    if (LUA_Status80 != 0)
    {
      return LUA_Status80;
    }
    LUA_Value79;
  }
  else
  {
    int LUA_Value81;
    LUA_StatusTypeDef LUA_Status82 = LUA_PRIVATE_CODE_LuaK_intK(&LUA_Value81, fs, i);
    if (LUA_Status82 != 0)
    {
      return LUA_Status82;
    }
    int LUA_Value83;
    LUA_StatusTypeDef LUA_Status84 = LUA_PRIVATE_CODE_LuaK_codek(&LUA_Value83, fs, reg, LUA_Value81);
    if (LUA_Status84 != 0)
    {
      return LUA_Status84;
    }
    LUA_Value83;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_float(LUA_FuncStateTypeDef *fs, int reg, LUA_NumberTypeDef f)
{
  LUA_IntegerTypeDef fi;
  if (LUA_VM_FltToInteger(f, &fi, F2Ieq) && LUA_PRIVATE_CODE_FitsBx(fi))
  {
    int LUA_Value85;
    LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_CODE_CodeAsBx(&LUA_Value85, fs, OP_LOADF, reg, (int) fi);
    if (LUA_Status86 != 0)
    {
      return LUA_Status86;
    }
    LUA_Value85;
  }
  else
  {
    int LUA_Value87;
    LUA_StatusTypeDef LUA_Status88 = LUA_PRIVATE_CODE_LuaK_numberK(&LUA_Value87, fs, f);
    if (LUA_Status88 != 0)
    {
      return LUA_Status88;
    }
    int LUA_Value89;
    LUA_StatusTypeDef LUA_Status90 = LUA_PRIVATE_CODE_LuaK_codek(&LUA_Value89, fs, reg, LUA_Value87);
    if (LUA_Status90 != 0)
    {
      return LUA_Status90;
    }
    LUA_Value89;
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_CodeCheckGlobal(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var, int k, int line)
{
  int LUA_Value91;
  LUA_StatusTypeDef LUA_Status92 = LUA_CODE_Exp2AnyReg(&LUA_Value91, fs, var);
  if (LUA_Status92 != 0)
  {
    return LUA_Status92;
  }
  LUA_Value91;
  LUA_StatusTypeDef LUA_Status93 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status93 != 0)
  {
    return LUA_Status93;
  }
  k = (k >= ((1 << ((8 + 8) + 1)) - 1)) ? (0) : (k + 1);
  int LUA_Value94;
  LUA_StatusTypeDef LUA_Status95 = LUA_CODE_CodeABx(&LUA_Value94, fs, OP_ERRNNIL, var->u.info, k);
  if (LUA_Status95 != 0)
  {
    return LUA_Status95;
  }
  LUA_Value94;
  LUA_StatusTypeDef LUA_Status96 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status96 != 0)
  {
    return LUA_Status96;
  }
  LUA_PRIVATE_CODE_Freeexp(fs, var);
  return 0;
}


static void LUA_PRIVATE_CODE_Const2exp(LUA_TValueTypeDef *v, LUA_ExpdescTypeDef *e)
{
  switch (v->tt_ & 0x3F)
  {
    {
      case 3 | (0 << 4):
        ;
        e->k = VKINT;
        (void) 0;
        e->u.ival = v->value_.i;
        break;

      case 3 | (1 << 4):
        ;
        e->k = VKFLT;
        (void) 0;
        e->u.nval = v->value_.n;
        break;

      case 1 | (0 << 4):
        ;
        e->k = VFALSE;
        break;

      case 1 | (1 << 4):
        ;
        e->k = VTRUE;
        break;

      case 0 | (0 << 4):
        ;
        e->k = VNIL;
        break;

      case 4 | (0 << 4):
        ;

      case 4 | (1 << 4):
        ;
        e->k = VKSTR;
        (void) 0;
        (void) 0;
        e->u.strval = (LUA_TStringTypeDef *) v->value_.gc;
        break;

      default:
        ;
        (void) 0;

    }
  }

}


LUA_StatusTypeDef LUA_CODE_SetReturns(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int nresults)
{
  LUA_InstructionTypeDef *pc = &fs->f->code[e->u.info];
  LUA_StatusTypeDef LUA_Status97 = LUA_PARSE_CheckLimit(fs, nresults + 1, (1 << 8) - 1, "multiple results");
  if (LUA_Status97 != 0)
  {
    return LUA_Status97;
  }
  if (e->k == VCALL)
  {
    *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)))) | ((((LUA_InstructionTypeDef) (nresults + 1)) << ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)));
  }
  else
  {
    {
      (void) 0;
      *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)))) | ((((LUA_InstructionTypeDef) (nresults + 1)) << ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)));
      *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)))) | ((((LUA_InstructionTypeDef) fs->freereg) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)));
      LUA_StatusTypeDef LUA_Status98 = LUA_CODE_Reserveregs(fs, 1);
      if (LUA_Status98 != 0)
      {
        return LUA_Status98;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Str2K(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  (void) 0;
  int LUA_Value99;
  LUA_StatusTypeDef LUA_Status100 = LUA_PRIVATE_CODE_StringK(&LUA_Value99, fs, e->u.strval);
  if (LUA_Status100 != 0)
  {
    return LUA_Status100;
  }
  e->u.info = LUA_Value99;
  e->k = VK;
  *pResult = e->u.info;
  return 0;
  return 0;
}


void LUA_CODE_SetOneret(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if (e->k == VCALL)
  {
    {
      (void) 0;
      e->k = VNONRELOC;
      e->u.info = (int) ((fs->f->code[e->u.info] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
    }
  }
  else
  {
    if (e->k == VVARARG)
    {
      {
        fs->f->code[e->u.info] = (fs->f->code[e->u.info] & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)))) | ((((LUA_InstructionTypeDef) 2) << ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)));
        e->k = VRELOC;
      }
    }
  }
}


void LUA_CODE_Vapar2Local(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var)
{
  fs->f->flag |= 2;
  var->k = VLOCAL;
}


LUA_StatusTypeDef LUA_CODE_DIsChargevars(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  switch (e->k)
  {
    {
      case VCONST:
        ;
      {
        LUA_PRIVATE_CODE_Const2exp(LUA_PRIVATE_CODE_Const2val(fs, e), e);
        break;
      }

      case VVARGVAR:
        ;
      {
        LUA_CODE_Vapar2Local(fs, e);
      }

      case VLOCAL:
        ;
      {
        int temp = e->u.var.ridx;
        e->u.info = temp;
        e->k = VNONRELOC;
        break;
      }

      case VUPVAL:
        ;
      {
        int LUA_Value101;
        LUA_StatusTypeDef LUA_Status102 = LUA_CODE_CodeABCk(&LUA_Value101, fs, OP_GETUPVAL, 0, e->u.info, 0, 0);
        if (LUA_Status102 != 0)
        {
          return LUA_Status102;
        }
        e->u.info = LUA_Value101;
        e->k = VRELOC;
        break;
      }

      case VINDEXUP:
        ;
      {
        int LUA_Value103;
        LUA_StatusTypeDef LUA_Status104 = LUA_CODE_CodeABCk(&LUA_Value103, fs, OP_GETTABUP, 0, e->u.ind.t, e->u.ind.idx, 0);
        if (LUA_Status104 != 0)
        {
          return LUA_Status104;
        }
        e->u.info = LUA_Value103;
        e->k = VRELOC;
        break;
      }

      case VINDEXI:
        ;
      {
        LUA_PRIVATE_CODE_Freereg(fs, e->u.ind.t);
        int LUA_Value105;
        LUA_StatusTypeDef LUA_Status106 = LUA_CODE_CodeABCk(&LUA_Value105, fs, OP_GETI, 0, e->u.ind.t, e->u.ind.idx, 0);
        if (LUA_Status106 != 0)
        {
          return LUA_Status106;
        }
        e->u.info = LUA_Value105;
        e->k = VRELOC;
        break;
      }

      case VINDEXSTR:
        ;
      {
        LUA_PRIVATE_CODE_Freereg(fs, e->u.ind.t);
        int LUA_Value107;
        LUA_StatusTypeDef LUA_Status108 = LUA_CODE_CodeABCk(&LUA_Value107, fs, OP_GETFIELD, 0, e->u.ind.t, e->u.ind.idx, 0);
        if (LUA_Status108 != 0)
        {
          return LUA_Status108;
        }
        e->u.info = LUA_Value107;
        e->k = VRELOC;
        break;
      }

      case VINDEXED:
        ;
      {
        LUA_PRIVATE_CODE_Freeregs(fs, e->u.ind.t, e->u.ind.idx);
        int LUA_Value109;
        LUA_StatusTypeDef LUA_Status110 = LUA_CODE_CodeABCk(&LUA_Value109, fs, OP_GETTABLE, 0, e->u.ind.t, e->u.ind.idx, 0);
        if (LUA_Status110 != 0)
        {
          return LUA_Status110;
        }
        e->u.info = LUA_Value109;
        e->k = VRELOC;
        break;
      }

      case VVARGIND:
        ;
      {
        LUA_PRIVATE_CODE_Freeregs(fs, e->u.ind.t, e->u.ind.idx);
        int LUA_Value111;
        LUA_StatusTypeDef LUA_Status112 = LUA_CODE_CodeABCk(&LUA_Value111, fs, OP_GETVARG, 0, e->u.ind.t, e->u.ind.idx, 0);
        if (LUA_Status112 != 0)
        {
          return LUA_Status112;
        }
        e->u.info = LUA_Value111;
        e->k = VRELOC;
        break;
      }

      case VVARARG:
        ;

      case VCALL:
        ;
      {
        LUA_CODE_SetOneret(fs, e);
        break;
      }

      default:
        ;
        break;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Discharge2reg(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int reg)
{
  LUA_StatusTypeDef LUA_Status113 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  switch (e->k)
  {
    {
      case VNIL:
        ;
      {
        LUA_StatusTypeDef LUA_Status114 = LUA_CODE_Nil(fs, reg, 1);
        if (LUA_Status114 != 0)
        {
          return LUA_Status114;
        }
        break;
      }

      case VFALSE:
        ;
      {
        int LUA_Value115;
        LUA_StatusTypeDef LUA_Status116 = LUA_CODE_CodeABCk(&LUA_Value115, fs, OP_LOADFALSE, reg, 0, 0, 0);
        if (LUA_Status116 != 0)
        {
          return LUA_Status116;
        }
        LUA_Value115;
        break;
      }

      case VTRUE:
        ;
      {
        int LUA_Value117;
        LUA_StatusTypeDef LUA_Status118 = LUA_CODE_CodeABCk(&LUA_Value117, fs, OP_LOADTRUE, reg, 0, 0, 0);
        if (LUA_Status118 != 0)
        {
          return LUA_Status118;
        }
        LUA_Value117;
        break;
      }

      case VKSTR:
        ;
      {
        int LUA_Value119;
        LUA_StatusTypeDef LUA_Status120 = LUA_PRIVATE_CODE_Str2K(&LUA_Value119, fs, e);
        if (LUA_Status120 != 0)
        {
          return LUA_Status120;
        }
        LUA_Value119;
      }

      case VK:
        ;
      {
        int LUA_Value121;
        LUA_StatusTypeDef LUA_Status122 = LUA_PRIVATE_CODE_LuaK_codek(&LUA_Value121, fs, reg, e->u.info);
        if (LUA_Status122 != 0)
        {
          return LUA_Status122;
        }
        LUA_Value121;
        break;
      }

      case VKFLT:
        ;
      {
        LUA_StatusTypeDef LUA_Status123 = LUA_PRIVATE_CODE_LuaK_float(fs, reg, e->u.nval);
        if (LUA_Status123 != 0)
        {
          return LUA_Status123;
        }
        break;
      }

      case VKINT:
        ;
      {
        LUA_StatusTypeDef LUA_Status124 = LUA_CODE_Int(fs, reg, e->u.ival);
        if (LUA_Status124 != 0)
        {
          return LUA_Status124;
        }
        break;
      }

      case VRELOC:
        ;
      {
        LUA_InstructionTypeDef *pc = &fs->f->code[e->u.info];
        *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)))) | ((((LUA_InstructionTypeDef) reg) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)));
        break;
      }

      case VNONRELOC:
        ;
      {
        if (reg != e->u.info)
        {
          int LUA_Value125;
          LUA_StatusTypeDef LUA_Status126 = LUA_CODE_CodeABCk(&LUA_Value125, fs, OP_MOVE, reg, e->u.info, 0, 0);
          if (LUA_Status126 != 0)
          {
            return LUA_Status126;
          }
          LUA_Value125;
        }
        break;
      }

      default:
        ;
      {
        (void) 0;
        return 0;
      }

    }
  }

  e->u.info = reg;
  e->k = VNONRELOC;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Discharge2anyreg(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if (e->k != VNONRELOC)
  {
    {
      LUA_StatusTypeDef LUA_Status127 = LUA_CODE_Reserveregs(fs, 1);
      if (LUA_Status127 != 0)
      {
        return LUA_Status127;
      }
      LUA_StatusTypeDef LUA_Status128 = LUA_PRIVATE_CODE_Discharge2reg(fs, e, fs->freereg - 1);
      if (LUA_Status128 != 0)
      {
        return LUA_Status128;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Code_loadbool(int *pResult, LUA_FuncStateTypeDef *fs, int A, LUA_OpCodeTypeDef op)
{
  LUA_CODE_GetLabel(fs);
  int LUA_Value129;
  LUA_StatusTypeDef LUA_Status130 = LUA_CODE_CodeABCk(&LUA_Value129, fs, op, A, 0, 0, 0);
  if (LUA_Status130 != 0)
  {
    return LUA_Status130;
  }
  *pResult = LUA_Value129;
  return 0;
  return 0;
}


static int LUA_PRIVATE_CODE_Need_value(LUA_FuncStateTypeDef *fs, int list)
{
  {
    while (1)
    {
      if (!(list != (-1)))
        break;
      {
        LUA_InstructionTypeDef i = *LUA_PRIVATE_CODE_Getjumpcontrol(fs, list);
        if (((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) != OP_TESTSET)
        {
          return 1;
        }
      }
      LUA_Continue131:
      {
        list = LUA_PRIVATE_CODE_Getjump(fs, list);
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Exp2reg(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int reg)
{
  LUA_StatusTypeDef LUA_Status132 = LUA_PRIVATE_CODE_Discharge2reg(fs, e, reg);
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  if (e->k == VJMP)
  {
    LUA_StatusTypeDef LUA_Status133 = LUA_CODE_Concat(fs, &e->t, e->u.info);
    if (LUA_Status133 != 0)
    {
      return LUA_Status133;
    }
  }
  if (e->t != e->f)
  {
    {
      int final;
      int p_f = -1;
      int p_t = -1;
      if (LUA_PRIVATE_CODE_Need_value(fs, e->t) || LUA_PRIVATE_CODE_Need_value(fs, e->f))
      {
        {
          int LUA_Value136;
          if (e->k == VJMP)
          {
            LUA_Value136 = -1;
          }
          else
          {
            int LUA_Value134;
            LUA_StatusTypeDef LUA_Status135 = LUA_CODE_Jump(&LUA_Value134, fs);
            if (LUA_Status135 != 0)
            {
              return LUA_Status135;
            }
            LUA_Value136 = LUA_Value134;
          }
          int fj = LUA_Value136;
          int LUA_Value137;
          LUA_StatusTypeDef LUA_Status138 = LUA_PRIVATE_CODE_Code_loadbool(&LUA_Value137, fs, reg, OP_LFALSESKIP);
          if (LUA_Status138 != 0)
          {
            return LUA_Status138;
          }
          p_f = LUA_Value137;
          int LUA_Value139;
          LUA_StatusTypeDef LUA_Status140 = LUA_PRIVATE_CODE_Code_loadbool(&LUA_Value139, fs, reg, OP_LOADTRUE);
          if (LUA_Status140 != 0)
          {
            return LUA_Status140;
          }
          p_t = LUA_Value139;
          LUA_StatusTypeDef LUA_Status141 = LUA_CODE_PAtChToHere(fs, fj);
          if (LUA_Status141 != 0)
          {
            return LUA_Status141;
          }
        }
      }
      final = LUA_CODE_GetLabel(fs);
      LUA_StatusTypeDef LUA_Status142 = LUA_PRIVATE_CODE_Patchlistaux(fs, e->f, final, reg, p_f);
      if (LUA_Status142 != 0)
      {
        return LUA_Status142;
      }
      LUA_StatusTypeDef LUA_Status143 = LUA_PRIVATE_CODE_Patchlistaux(fs, e->t, final, reg, p_t);
      if (LUA_Status143 != 0)
      {
        return LUA_Status143;
      }
    }
  }
  e->f = (e->t = -1);
  e->u.info = reg;
  e->k = VNONRELOC;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Exp2NextReg(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  LUA_StatusTypeDef LUA_Status144 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  LUA_PRIVATE_CODE_Freeexp(fs, e);
  LUA_StatusTypeDef LUA_Status145 = LUA_CODE_Reserveregs(fs, 1);
  if (LUA_Status145 != 0)
  {
    return LUA_Status145;
  }
  LUA_StatusTypeDef LUA_Status146 = LUA_PRIVATE_CODE_Exp2reg(fs, e, fs->freereg - 1);
  if (LUA_Status146 != 0)
  {
    return LUA_Status146;
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Exp2AnyReg(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  LUA_StatusTypeDef LUA_Status147 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status147 != 0)
  {
    return LUA_Status147;
  }
  if (e->k == VNONRELOC)
  {
    {
      if (!(e->t != e->f))
      {
        *pResult = e->u.info;
        return 0;
      }
      if (e->u.info >= LUA_PARSE_NvarStack(fs))
      {
        {
          LUA_StatusTypeDef LUA_Status148 = LUA_PRIVATE_CODE_Exp2reg(fs, e, e->u.info);
          if (LUA_Status148 != 0)
          {
            return LUA_Status148;
          }
          *pResult = e->u.info;
          return 0;
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status149 = LUA_CODE_Exp2NextReg(fs, e);
  if (LUA_Status149 != 0)
  {
    return LUA_Status149;
  }
  *pResult = e->u.info;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Exp2AnyRegup(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if (((e->k != VUPVAL) && (e->k != VVARGVAR)) || (e->t != e->f))
  {
    int LUA_Value150;
    LUA_StatusTypeDef LUA_Status151 = LUA_CODE_Exp2AnyReg(&LUA_Value150, fs, e);
    if (LUA_Status151 != 0)
    {
      return LUA_Status151;
    }
    LUA_Value150;
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Exp2val(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if ((e->k == VJMP) || (e->t != e->f))
  {
    int LUA_Value152;
    LUA_StatusTypeDef LUA_Status153 = LUA_CODE_Exp2AnyReg(&LUA_Value152, fs, e);
    if (LUA_Status153 != 0)
    {
      return LUA_Status153;
    }
    LUA_Value152;
  }
  else
  {
    LUA_StatusTypeDef LUA_Status154 = LUA_CODE_DIsChargevars(fs, e);
    if (LUA_Status154 != 0)
    {
      return LUA_Status154;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_exp2K(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  if (!(e->t != e->f))
  {
    {
      int info;
      switch (e->k)
      {
        {
          case VTRUE:
            ;
            int LUA_Value155;
            LUA_StatusTypeDef LUA_Status156 = LUA_PRIVATE_CODE_BoolT(&LUA_Value155, fs);
            if (LUA_Status156 != 0)
          {
            return LUA_Status156;
          }
            info = LUA_Value155;
            break;

          case VFALSE:
            ;
            int LUA_Value157;
            LUA_StatusTypeDef LUA_Status158 = LUA_PRIVATE_CODE_BoolF(&LUA_Value157, fs);
            if (LUA_Status158 != 0)
          {
            return LUA_Status158;
          }
            info = LUA_Value157;
            break;

          case VNIL:
            ;
            int LUA_Value159;
            LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_CODE_NilK(&LUA_Value159, fs);
            if (LUA_Status160 != 0)
          {
            return LUA_Status160;
          }
            info = LUA_Value159;
            break;

          case VKINT:
            ;
            int LUA_Value161;
            LUA_StatusTypeDef LUA_Status162 = LUA_PRIVATE_CODE_LuaK_intK(&LUA_Value161, fs, e->u.ival);
            if (LUA_Status162 != 0)
          {
            return LUA_Status162;
          }
            info = LUA_Value161;
            break;

          case VKFLT:
            ;
            int LUA_Value163;
            LUA_StatusTypeDef LUA_Status164 = LUA_PRIVATE_CODE_LuaK_numberK(&LUA_Value163, fs, e->u.nval);
            if (LUA_Status164 != 0)
          {
            return LUA_Status164;
          }
            info = LUA_Value163;
            break;

          case VKSTR:
            ;
            int LUA_Value165;
            LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_CODE_StringK(&LUA_Value165, fs, e->u.strval);
            if (LUA_Status166 != 0)
          {
            return LUA_Status166;
          }
            info = LUA_Value165;
            break;

          case VK:
            ;
            info = e->u.info;
            break;

          default:
            ;
            *pResult = 0;
            return 0;

        }
      }

      if (info <= ((1 << 8) - 1))
      {
        {
          e->k = VK;
          e->u.info = info;
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Exp2RK(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  int LUA_Value167;
  LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_CODE_LuaK_exp2K(&LUA_Value167, fs, e);
  if (LUA_Status168 != 0)
  {
    return LUA_Status168;
  }
  if (LUA_Value167)
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    {
      int LUA_Value169;
      LUA_StatusTypeDef LUA_Status170 = LUA_CODE_Exp2AnyReg(&LUA_Value169, fs, e);
      if (LUA_Status170 != 0)
      {
        return LUA_Status170;
      }
      LUA_Value169;
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodeABRK(LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int B, LUA_ExpdescTypeDef *ec)
{
  int LUA_Value171;
  LUA_StatusTypeDef LUA_Status172 = LUA_PRIVATE_CODE_Exp2RK(&LUA_Value171, fs, ec);
  if (LUA_Status172 != 0)
  {
    return LUA_Status172;
  }
  int k = LUA_Value171;
  int LUA_Value173;
  LUA_StatusTypeDef LUA_Status174 = LUA_CODE_CodeABCk(&LUA_Value173, fs, o, A, B, ec->u.info, k);
  if (LUA_Status174 != 0)
  {
    return LUA_Status174;
  }
  LUA_Value173;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_SToRevar(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var, LUA_ExpdescTypeDef *ex)
{
  switch (var->k)
  {
    {
      case VLOCAL:
        ;
      {
        LUA_PRIVATE_CODE_Freeexp(fs, ex);
        LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_CODE_Exp2reg(fs, ex, var->u.var.ridx);
        if (LUA_Status175 != 0)
        {
          return LUA_Status175;
        }
        return 0;
      }

      case VUPVAL:
        ;
      {
        int LUA_Value176;
        LUA_StatusTypeDef LUA_Status177 = LUA_CODE_Exp2AnyReg(&LUA_Value176, fs, ex);
        if (LUA_Status177 != 0)
        {
          return LUA_Status177;
        }
        int e = LUA_Value176;
        int LUA_Value178;
        LUA_StatusTypeDef LUA_Status179 = LUA_CODE_CodeABCk(&LUA_Value178, fs, OP_SETUPVAL, e, var->u.info, 0, 0);
        if (LUA_Status179 != 0)
        {
          return LUA_Status179;
        }
        LUA_Value178;
        break;
      }

      case VINDEXUP:
        ;
      {
        LUA_StatusTypeDef LUA_Status180 = LUA_PRIVATE_CODE_CodeABRK(fs, OP_SETTABUP, var->u.ind.t, var->u.ind.idx, ex);
        if (LUA_Status180 != 0)
        {
          return LUA_Status180;
        }
        break;
      }

      case VINDEXI:
        ;
      {
        LUA_StatusTypeDef LUA_Status181 = LUA_PRIVATE_CODE_CodeABRK(fs, OP_SETI, var->u.ind.t, var->u.ind.idx, ex);
        if (LUA_Status181 != 0)
        {
          return LUA_Status181;
        }
        break;
      }

      case VINDEXSTR:
        ;
      {
        LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_CODE_CodeABRK(fs, OP_SETFIELD, var->u.ind.t, var->u.ind.idx, ex);
        if (LUA_Status182 != 0)
        {
          return LUA_Status182;
        }
        break;
      }

      case VVARGIND:
        ;
      {
        fs->f->flag |= 2;
      }

      case VINDEXED:
        ;
      {
        LUA_StatusTypeDef LUA_Status183 = LUA_PRIVATE_CODE_CodeABRK(fs, OP_SETTABLE, var->u.ind.t, var->u.ind.idx, ex);
        if (LUA_Status183 != 0)
        {
          return LUA_Status183;
        }
        break;
      }

      default:
        ;
        (void) 0;

    }
  }

  LUA_PRIVATE_CODE_Freeexp(fs, ex);
  return 0;
}


static void LUA_PRIVATE_CODE_Negatecondition(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  LUA_InstructionTypeDef *pc = LUA_PRIVATE_CODE_Getjumpcontrol(fs, e->u.info);
  (void) 0;
  *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)))) | ((((LUA_InstructionTypeDef) (((int) (((*pc) >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0))) ^ 1)) << ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)));
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Jumponcond(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int cond)
{
  if (e->k == VRELOC)
  {
    {
      LUA_InstructionTypeDef ie = fs->f->code[e->u.info];
      if (((LUA_OpCodeTypeDef) ((ie >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_NOT)
      {
        {
          LUA_PRIVATE_CODE_Removelastinstruction(fs);
          (void) 0;
          int LUA_Value184;
          LUA_StatusTypeDef LUA_Status185 = LUA_PRIVATE_CODE_Condjump(&LUA_Value184, fs, OP_TEST, (int) ((ie >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)), 0, 0, !cond);
          if (LUA_Status185 != 0)
          {
            return LUA_Status185;
          }
          *pResult = LUA_Value184;
          return 0;
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status186 = LUA_PRIVATE_CODE_Discharge2anyreg(fs, e);
  if (LUA_Status186 != 0)
  {
    return LUA_Status186;
  }
  LUA_PRIVATE_CODE_Freeexp(fs, e);
  int LUA_Value187;
  LUA_StatusTypeDef LUA_Status188 = LUA_PRIVATE_CODE_Condjump(&LUA_Value187, fs, OP_TESTSET, (1 << 8) - 1, e->u.info, 0, cond);
  if (LUA_Status188 != 0)
  {
    return LUA_Status188;
  }
  *pResult = LUA_Value187;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Goiftrue(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  int pc;
  LUA_StatusTypeDef LUA_Status189 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status189 != 0)
  {
    return LUA_Status189;
  }
  switch (e->k)
  {
    {
      case VJMP:
        ;
      {
        LUA_PRIVATE_CODE_Negatecondition(fs, e);
        pc = e->u.info;
        break;
      }

      case VK:
        ;

      case VKFLT:
        ;

      case VKINT:
        ;

      case VKSTR:
        ;

      case VTRUE:
        ;
      {
        pc = -1;
        break;
      }

      default:
        ;
      {
        int LUA_Value190;
        LUA_StatusTypeDef LUA_Status191 = LUA_PRIVATE_CODE_Jumponcond(&LUA_Value190, fs, e, 0);
        if (LUA_Status191 != 0)
        {
          return LUA_Status191;
        }
        pc = LUA_Value190;
        break;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status192 = LUA_CODE_Concat(fs, &e->f, pc);
  if (LUA_Status192 != 0)
  {
    return LUA_Status192;
  }
  LUA_StatusTypeDef LUA_Status193 = LUA_CODE_PAtChToHere(fs, e->t);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  e->t = -1;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_LuaK_goiffalse(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  int pc;
  LUA_StatusTypeDef LUA_Status194 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status194 != 0)
  {
    return LUA_Status194;
  }
  switch (e->k)
  {
    {
      case VJMP:
        ;
      {
        pc = e->u.info;
        break;
      }

      case VNIL:
        ;

      case VFALSE:
        ;
      {
        pc = -1;
        break;
      }

      default:
        ;
      {
        int LUA_Value195;
        LUA_StatusTypeDef LUA_Status196 = LUA_PRIVATE_CODE_Jumponcond(&LUA_Value195, fs, e, 1);
        if (LUA_Status196 != 0)
        {
          return LUA_Status196;
        }
        pc = LUA_Value195;
        break;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status197 = LUA_CODE_Concat(fs, &e->t, pc);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  LUA_StatusTypeDef LUA_Status198 = LUA_CODE_PAtChToHere(fs, e->f);
  if (LUA_Status198 != 0)
  {
    return LUA_Status198;
  }
  e->f = -1;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codenot(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  switch (e->k)
  {
    {
      case VNIL:
        ;

      case VFALSE:
        ;
      {
        e->k = VTRUE;
        break;
      }

      case VK:
        ;

      case VKFLT:
        ;

      case VKINT:
        ;

      case VKSTR:
        ;

      case VTRUE:
        ;
      {
        e->k = VFALSE;
        break;
      }

      case VJMP:
        ;
      {
        LUA_PRIVATE_CODE_Negatecondition(fs, e);
        break;
      }

      case VRELOC:
        ;

      case VNONRELOC:
        ;
      {
        LUA_StatusTypeDef LUA_Status199 = LUA_PRIVATE_CODE_Discharge2anyreg(fs, e);
        if (LUA_Status199 != 0)
        {
          return LUA_Status199;
        }
        LUA_PRIVATE_CODE_Freeexp(fs, e);
        int LUA_Value200;
        LUA_StatusTypeDef LUA_Status201 = LUA_CODE_CodeABCk(&LUA_Value200, fs, OP_NOT, 0, e->u.info, 0, 0);
        if (LUA_Status201 != 0)
        {
          return LUA_Status201;
        }
        e->u.info = LUA_Value200;
        e->k = VRELOC;
        break;
      }

      default:
        ;
        (void) 0;

    }
  }

  {
    int temp = e->f;
    e->f = e->t;
    e->t = temp;
  }
  LUA_PRIVATE_CODE_Removevalues(fs, e->f);
  LUA_PRIVATE_CODE_Removevalues(fs, e->t);
  return 0;
}


static int LUA_PRIVATE_CODE_IsKstr(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e)
{
  return (((e->k == VK) && (!(e->t != e->f))) && (e->u.info <= ((1 << 8) - 1))) && ((&fs->f->k[e->u.info])->tt_ == ((4 | (0 << 4)) | (1 << 6)));
}


static int LUA_PRIVATE_CODE_IsKint(LUA_ExpdescTypeDef *e)
{
  return (e->k == VKINT) && (!(e->t != e->f));
}


static int LUA_PRIVATE_CODE_IsCint(LUA_ExpdescTypeDef *e)
{
  return LUA_PRIVATE_CODE_IsKint(e) && (((LUA_UnsignedTypeDef) e->u.ival) <= ((LUA_UnsignedTypeDef) ((1 << 8) - 1)));
}


static int LUA_PRIVATE_CODE_IsSCint(LUA_ExpdescTypeDef *e)
{
  return LUA_PRIVATE_CODE_IsKint(e) && LUA_PRIVATE_CODE_FitsC(e->u.ival);
}


static int LUA_PRIVATE_CODE_IsSCnumber(LUA_ExpdescTypeDef *e, int *pi, int *isfloat)
{
  LUA_IntegerTypeDef i;
  if (e->k == VKINT)
  {
    i = e->u.ival;
  }
  else
  {
    if ((e->k == VKFLT) && LUA_VM_FltToInteger(e->u.nval, &i, F2Ieq))
    {
      *isfloat = 1;
    }
    else
    {
      return 0;
    }
  }
  if ((!(e->t != e->f)) && LUA_PRIVATE_CODE_FitsC(i))
  {
    {
      *pi = ((int) i) + (((1 << 8) - 1) >> 1);
      return 1;
    }
  }
  else
  {
    return 0;
  }
}


LUA_StatusTypeDef LUA_CODE_Self(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, LUA_ExpdescTypeDef *key)
{
  int ereg;
  int base;
  int LUA_Value202;
  LUA_StatusTypeDef LUA_Status203 = LUA_CODE_Exp2AnyReg(&LUA_Value202, fs, e);
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  LUA_Value202;
  ereg = e->u.info;
  LUA_PRIVATE_CODE_Freeexp(fs, e);
  base = (e->u.info = fs->freereg);
  e->k = VNONRELOC;
  LUA_StatusTypeDef LUA_Status204 = LUA_CODE_Reserveregs(fs, 2);
  if (LUA_Status204 != 0)
  {
    return LUA_Status204;
  }
  (void) 0;
  int LUA_Value207 = !(!(key->u.strval->shrlen >= 0));
  if (LUA_Value207)
  {
    int LUA_Value205;
    LUA_StatusTypeDef LUA_Status206 = LUA_PRIVATE_CODE_LuaK_exp2K(&LUA_Value205, fs, key);
    if (LUA_Status206 != 0)
    {
      return LUA_Status206;
    }
    LUA_Value207 = !(!LUA_Value205);
  }
  if (LUA_Value207)
  {
    {
      int LUA_Value208;
      LUA_StatusTypeDef LUA_Status209 = LUA_CODE_CodeABCk(&LUA_Value208, fs, OP_SELF, base, ereg, key->u.info, 0);
      if (LUA_Status209 != 0)
      {
        return LUA_Status209;
      }
      LUA_Value208;
    }
  }
  else
  {
    {
      int LUA_Value210;
      LUA_StatusTypeDef LUA_Status211 = LUA_CODE_Exp2AnyReg(&LUA_Value210, fs, key);
      if (LUA_Status211 != 0)
      {
        return LUA_Status211;
      }
      LUA_Value210;
      int LUA_Value212;
      LUA_StatusTypeDef LUA_Status213 = LUA_CODE_CodeABCk(&LUA_Value212, fs, OP_MOVE, base + 1, ereg, 0, 0);
      if (LUA_Status213 != 0)
      {
        return LUA_Status213;
      }
      LUA_Value212;
      int LUA_Value214;
      LUA_StatusTypeDef LUA_Status215 = LUA_CODE_CodeABCk(&LUA_Value214, fs, OP_GETTABLE, base, ereg, key->u.info, 0);
      if (LUA_Status215 != 0)
      {
        return LUA_Status215;
      }
      LUA_Value214;
    }
  }
  LUA_PRIVATE_CODE_Freeexp(fs, key);
  return 0;
}


static void LUA_PRIVATE_CODE_Fillidxk(LUA_ExpdescTypeDef *t, int idx, LUA_ExpkindTypeDef k)
{
  t->u.ind.idx = (LUA_ByteTypeDef) idx;
  t->k = k;
}


LUA_StatusTypeDef LUA_CODE_IndexEd(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *t, LUA_ExpdescTypeDef *k)
{
  int keystr = -1;
  if (k->k == VKSTR)
  {
    int LUA_Value216;
    LUA_StatusTypeDef LUA_Status217 = LUA_PRIVATE_CODE_Str2K(&LUA_Value216, fs, k);
    if (LUA_Status217 != 0)
    {
      return LUA_Status217;
    }
    keystr = LUA_Value216;
  }
  (void) 0;
  if ((t->k == VUPVAL) && (!LUA_PRIVATE_CODE_IsKstr(fs, k)))
  {
    int LUA_Value218;
    LUA_StatusTypeDef LUA_Status219 = LUA_CODE_Exp2AnyReg(&LUA_Value218, fs, t);
    if (LUA_Status219 != 0)
    {
      return LUA_Status219;
    }
    LUA_Value218;
  }
  if (t->k == VUPVAL)
  {
    {
      LUA_ByteTypeDef temp = (LUA_ByteTypeDef) t->u.info;
      t->u.ind.t = temp;
      (void) 0;
      LUA_PRIVATE_CODE_Fillidxk(t, k->u.info, VINDEXUP);
    }
  }
  else
  {
    if (t->k == VVARGVAR)
    {
      {
        int LUA_Value220;
        LUA_StatusTypeDef LUA_Status221 = LUA_CODE_Exp2AnyReg(&LUA_Value220, fs, k);
        if (LUA_Status221 != 0)
        {
          return LUA_Status221;
        }
        int kreg = LUA_Value220;
        LUA_ByteTypeDef vreg = (LUA_ByteTypeDef) t->u.var.ridx;
        (void) 0;
        t->u.ind.t = vreg;
        LUA_PRIVATE_CODE_Fillidxk(t, kreg, VVARGIND);
      }
    }
    else
    {
      {
        LUA_ByteTypeDef temp = (LUA_ByteTypeDef) ((t->k == VLOCAL) ? (t->u.var.ridx) : (t->u.info));
        t->u.ind.t = temp;
        if (LUA_PRIVATE_CODE_IsKstr(fs, k))
        {
          LUA_PRIVATE_CODE_Fillidxk(t, k->u.info, VINDEXSTR);
        }
        else
        {
          if (LUA_PRIVATE_CODE_IsCint(k))
          {
            LUA_PRIVATE_CODE_Fillidxk(t, (int) k->u.ival, VINDEXI);
          }
          else
          {
            int LUA_Value222;
            LUA_StatusTypeDef LUA_Status223 = LUA_CODE_Exp2AnyReg(&LUA_Value222, fs, k);
            if (LUA_Status223 != 0)
            {
              return LUA_Status223;
            }
            LUA_PRIVATE_CODE_Fillidxk(t, LUA_Value222, VINDEXED);
          }
        }
      }
    }
  }
  t->u.ind.keystr = keystr;
  t->u.ind.ro = 0;
  return 0;
}


static int LUA_PRIVATE_CODE_Validop(int op, LUA_TValueTypeDef *v1, LUA_TValueTypeDef *v2)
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
        LUA_IntegerTypeDef i;
        return LUA_VM_ToIntegerNs(v1, &i, F2Ieq) && LUA_VM_ToIntegerNs(v2, &i, F2Ieq);
      }

      case 5:
        ;

      case 6:
        ;

      case 3:
        ;
        (void) 0;
        LUA_NumberTypeDef LUA_Value224;
        if (v2->tt_ == (3 | (0 << 4)))
      {
        (void) 0;
        LUA_Value224 = (LUA_NumberTypeDef) v2->value_.i;
      }
      else
      {
        (void) 0;
        LUA_Value224 = v2->value_.n;
      }
        return LUA_Value224 != 0;

      default:
        ;
        return 1;

    }
  }

}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Constfolding(int *pResult, LUA_FuncStateTypeDef *fs, int op, LUA_ExpdescTypeDef *e1, const LUA_ExpdescTypeDef *e2)
{
  LUA_TValueTypeDef v1;
  LUA_TValueTypeDef v2;
  LUA_TValueTypeDef res;
  if (((!LUA_PRIVATE_CODE_Tonumeral(e1, &v1)) || (!LUA_PRIVATE_CODE_Tonumeral(e2, &v2))) || (!LUA_PRIVATE_CODE_Validop(op, &v1, &v2)))
  {
    *pResult = 0;
    return 0;
  }
  int LUA_Value225;
  LUA_StatusTypeDef LUA_Status226 = LUA_OBJECT_RawArith(&LUA_Value225, fs->ls->L, op, &v1, &v2, &res);
  if (LUA_Status226 != 0)
  {
    return LUA_Status226;
  }
  LUA_Value225;
  if ((&res)->tt_ == (3 | (0 << 4)))
  {
    {
      e1->k = VKINT;
      (void) 0;
      e1->u.ival = (&res)->value_.i;
    }
  }
  else
  {
    {
      (void) 0;
      LUA_NumberTypeDef n = (&res)->value_.n;
      if ((!(n == n)) || (n == 0))
      {
        *pResult = 0;
        return 0;
      }
      e1->k = VKFLT;
      e1->u.nval = n;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


inline static LUA_OpCodeTypeDef LUA_PRIVATE_CODE_Binopr2op(LUA_BinOprTypeDef opr, LUA_BinOprTypeDef baser, LUA_OpCodeTypeDef base)
{
  (void) 0;
  return (LUA_OpCodeTypeDef) ((((int) opr) - ((int) baser)) + ((int) base));
}


inline static LUA_OpCodeTypeDef LUA_PRIVATE_CODE_Unopr2op(LUA_UnOprTypeDef opr)
{
  return (LUA_OpCodeTypeDef) ((((int) opr) - ((int) OPR_MINUS)) + ((int) OP_UNM));
}


inline static LUA_TMSTypeDef LUA_PRIVATE_CODE_Binopr2TM(LUA_BinOprTypeDef opr)
{
  (void) 0;
  return (LUA_TMSTypeDef) ((((int) opr) - ((int) OPR_ADD)) + ((int) TM_ADD));
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codeunexpval(LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef op, LUA_ExpdescTypeDef *e, int line)
{
  int LUA_Value227;
  LUA_StatusTypeDef LUA_Status228 = LUA_CODE_Exp2AnyReg(&LUA_Value227, fs, e);
  if (LUA_Status228 != 0)
  {
    return LUA_Status228;
  }
  int r = LUA_Value227;
  LUA_PRIVATE_CODE_Freeexp(fs, e);
  int LUA_Value229;
  LUA_StatusTypeDef LUA_Status230 = LUA_CODE_CodeABCk(&LUA_Value229, fs, op, 0, r, 0, 0);
  if (LUA_Status230 != 0)
  {
    return LUA_Status230;
  }
  e->u.info = LUA_Value229;
  e->k = VRELOC;
  LUA_StatusTypeDef LUA_Status231 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status231 != 0)
  {
    return LUA_Status231;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Finishbinexpval(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, LUA_OpCodeTypeDef op, int v2, int flip, int line, LUA_OpCodeTypeDef mmop, LUA_TMSTypeDef event)
{
  int LUA_Value232;
  LUA_StatusTypeDef LUA_Status233 = LUA_CODE_Exp2AnyReg(&LUA_Value232, fs, e1);
  if (LUA_Status233 != 0)
  {
    return LUA_Status233;
  }
  int v1 = LUA_Value232;
  int LUA_Value234;
  LUA_StatusTypeDef LUA_Status235 = LUA_CODE_CodeABCk(&LUA_Value234, fs, op, 0, v1, v2, 0);
  if (LUA_Status235 != 0)
  {
    return LUA_Status235;
  }
  int pc = LUA_Value234;
  LUA_PRIVATE_CODE_Freeexps(fs, e1, e2);
  e1->u.info = pc;
  e1->k = VRELOC;
  LUA_StatusTypeDef LUA_Status236 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status236 != 0)
  {
    return LUA_Status236;
  }
  int LUA_Value237;
  LUA_StatusTypeDef LUA_Status238 = LUA_CODE_CodeABCk(&LUA_Value237, fs, mmop, v1, v2, (int) event, flip);
  if (LUA_Status238 != 0)
  {
    return LUA_Status238;
  }
  LUA_Value237;
  LUA_StatusTypeDef LUA_Status239 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status239 != 0)
  {
    return LUA_Status239;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codebinexpval(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int line)
{
  LUA_OpCodeTypeDef op = LUA_PRIVATE_CODE_Binopr2op(opr, OPR_ADD, OP_ADD);
  int LUA_Value240;
  LUA_StatusTypeDef LUA_Status241 = LUA_CODE_Exp2AnyReg(&LUA_Value240, fs, e2);
  if (LUA_Status241 != 0)
  {
    return LUA_Status241;
  }
  int v2 = LUA_Value240;
  (void) 0;
  (void) 0;
  LUA_StatusTypeDef LUA_Status242 = LUA_PRIVATE_CODE_Finishbinexpval(fs, e1, e2, op, v2, 0, line, OP_MMBIN, LUA_PRIVATE_CODE_Binopr2TM(opr));
  if (LUA_Status242 != 0)
  {
    return LUA_Status242;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codebini(LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef op, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int flip, int line, LUA_TMSTypeDef event)
{
  int v2 = ((int) e2->u.ival) + (((1 << 8) - 1) >> 1);
  (void) 0;
  LUA_StatusTypeDef LUA_Status243 = LUA_PRIVATE_CODE_Finishbinexpval(fs, e1, e2, op, v2, flip, line, OP_MMBINI, event);
  if (LUA_Status243 != 0)
  {
    return LUA_Status243;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodebinK(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int flip, int line)
{
  LUA_TMSTypeDef event = LUA_PRIVATE_CODE_Binopr2TM(opr);
  int v2 = e2->u.info;
  LUA_OpCodeTypeDef op = LUA_PRIVATE_CODE_Binopr2op(opr, OPR_ADD, OP_ADDK);
  LUA_StatusTypeDef LUA_Status244 = LUA_PRIVATE_CODE_Finishbinexpval(fs, e1, e2, op, v2, flip, line, OP_MMBINK, event);
  if (LUA_Status244 != 0)
  {
    return LUA_Status244;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Finishbinexpneg(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, LUA_OpCodeTypeDef op, int line, LUA_TMSTypeDef event)
{
  if (!LUA_PRIVATE_CODE_IsKint(e2))
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      LUA_IntegerTypeDef i2 = e2->u.ival;
      if (!(LUA_PRIVATE_CODE_FitsC(i2) && LUA_PRIVATE_CODE_FitsC(-i2)))
      {
        *pResult = 0;
        return 0;
      }
      else
      {
        {
          int v2 = (int) i2;
          LUA_StatusTypeDef LUA_Status245 = LUA_PRIVATE_CODE_Finishbinexpval(fs, e1, e2, op, (-v2) + (((1 << 8) - 1) >> 1), 0, line, OP_MMBINI, event);
          if (LUA_Status245 != 0)
          {
            return LUA_Status245;
          }
          fs->f->code[fs->pc - 1] = (fs->f->code[fs->pc - 1] & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)))) | ((((LUA_InstructionTypeDef) (v2 + (((1 << 8) - 1) >> 1))) << (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)));
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  return 0;
}


static void LUA_PRIVATE_CODE_Swapexps(LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2)
{
  LUA_ExpdescTypeDef temp = *e1;
  *e1 = *e2;
  *e2 = temp;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_CodebinNoK(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int flip, int line)
{
  if (flip)
  {
    LUA_PRIVATE_CODE_Swapexps(e1, e2);
  }
  LUA_StatusTypeDef LUA_Status246 = LUA_PRIVATE_CODE_Codebinexpval(fs, opr, e1, e2, line);
  if (LUA_Status246 != 0)
  {
    return LUA_Status246;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codearith(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int flip, int line)
{
  int LUA_Value249 = !(!LUA_PRIVATE_CODE_Tonumeral(e2, 0));
  if (LUA_Value249)
  {
    int LUA_Value247;
    LUA_StatusTypeDef LUA_Status248 = LUA_PRIVATE_CODE_LuaK_exp2K(&LUA_Value247, fs, e2);
    if (LUA_Status248 != 0)
    {
      return LUA_Status248;
    }
    LUA_Value249 = !(!LUA_Value247);
  }
  if (LUA_Value249)
  {
    LUA_StatusTypeDef LUA_Status250 = LUA_PRIVATE_CODE_CodebinK(fs, opr, e1, e2, flip, line);
    if (LUA_Status250 != 0)
    {
      return LUA_Status250;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status251 = LUA_PRIVATE_CODE_CodebinNoK(fs, opr, e1, e2, flip, line);
    if (LUA_Status251 != 0)
    {
      return LUA_Status251;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codecommutative(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef op, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int line)
{
  int flip = 0;
  if (LUA_PRIVATE_CODE_Tonumeral(e1, 0))
  {
    {
      LUA_PRIVATE_CODE_Swapexps(e1, e2);
      flip = 1;
    }
  }
  if ((op == OPR_ADD) && LUA_PRIVATE_CODE_IsSCint(e2))
  {
    LUA_StatusTypeDef LUA_Status252 = LUA_PRIVATE_CODE_Codebini(fs, OP_ADDI, e1, e2, flip, line, TM_ADD);
    if (LUA_Status252 != 0)
    {
      return LUA_Status252;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status253 = LUA_PRIVATE_CODE_Codearith(fs, op, e1, e2, flip, line);
    if (LUA_Status253 != 0)
    {
      return LUA_Status253;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codebitwise(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int line)
{
  int flip = 0;
  if (e1->k == VKINT)
  {
    {
      LUA_PRIVATE_CODE_Swapexps(e1, e2);
      flip = 1;
    }
  }
  int LUA_Value256 = !(!(e2->k == VKINT));
  if (LUA_Value256)
  {
    int LUA_Value254;
    LUA_StatusTypeDef LUA_Status255 = LUA_PRIVATE_CODE_LuaK_exp2K(&LUA_Value254, fs, e2);
    if (LUA_Status255 != 0)
    {
      return LUA_Status255;
    }
    LUA_Value256 = !(!LUA_Value254);
  }
  if (LUA_Value256)
  {
    LUA_StatusTypeDef LUA_Status257 = LUA_PRIVATE_CODE_CodebinK(fs, opr, e1, e2, flip, line);
    if (LUA_Status257 != 0)
    {
      return LUA_Status257;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status258 = LUA_PRIVATE_CODE_CodebinNoK(fs, opr, e1, e2, flip, line);
    if (LUA_Status258 != 0)
    {
      return LUA_Status258;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codeorder(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2)
{
  int r1;
  int r2;
  int im;
  int isfloat = 0;
  LUA_OpCodeTypeDef op;
  if (LUA_PRIVATE_CODE_IsSCnumber(e2, &im, &isfloat))
  {
    {
      int LUA_Value259;
      LUA_StatusTypeDef LUA_Status260 = LUA_CODE_Exp2AnyReg(&LUA_Value259, fs, e1);
      if (LUA_Status260 != 0)
      {
        return LUA_Status260;
      }
      r1 = LUA_Value259;
      r2 = im;
      op = LUA_PRIVATE_CODE_Binopr2op(opr, OPR_LT, OP_LTI);
    }
  }
  else
  {
    if (LUA_PRIVATE_CODE_IsSCnumber(e1, &im, &isfloat))
    {
      {
        int LUA_Value261;
        LUA_StatusTypeDef LUA_Status262 = LUA_CODE_Exp2AnyReg(&LUA_Value261, fs, e2);
        if (LUA_Status262 != 0)
        {
          return LUA_Status262;
        }
        r1 = LUA_Value261;
        r2 = im;
        op = LUA_PRIVATE_CODE_Binopr2op(opr, OPR_LT, OP_GTI);
      }
    }
    else
    {
      {
        int LUA_Value263;
        LUA_StatusTypeDef LUA_Status264 = LUA_CODE_Exp2AnyReg(&LUA_Value263, fs, e1);
        if (LUA_Status264 != 0)
        {
          return LUA_Status264;
        }
        r1 = LUA_Value263;
        int LUA_Value265;
        LUA_StatusTypeDef LUA_Status266 = LUA_CODE_Exp2AnyReg(&LUA_Value265, fs, e2);
        if (LUA_Status266 != 0)
        {
          return LUA_Status266;
        }
        r2 = LUA_Value265;
        op = LUA_PRIVATE_CODE_Binopr2op(opr, OPR_LT, OP_LT);
      }
    }
  }
  LUA_PRIVATE_CODE_Freeexps(fs, e1, e2);
  int LUA_Value267;
  LUA_StatusTypeDef LUA_Status268 = LUA_PRIVATE_CODE_Condjump(&LUA_Value267, fs, op, r1, r2, isfloat, 1);
  if (LUA_Status268 != 0)
  {
    return LUA_Status268;
  }
  e1->u.info = LUA_Value267;
  e1->k = VJMP;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codeeq(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2)
{
  int r1;
  int r2;
  int im;
  int isfloat = 0;
  LUA_OpCodeTypeDef op;
  if (e1->k != VNONRELOC)
  {
    {
      (void) 0;
      LUA_PRIVATE_CODE_Swapexps(e1, e2);
    }
  }
  int LUA_Value269;
  LUA_StatusTypeDef LUA_Status270 = LUA_CODE_Exp2AnyReg(&LUA_Value269, fs, e1);
  if (LUA_Status270 != 0)
  {
    return LUA_Status270;
  }
  r1 = LUA_Value269;
  if (LUA_PRIVATE_CODE_IsSCnumber(e2, &im, &isfloat))
  {
    {
      op = OP_EQI;
      r2 = im;
    }
  }
  else
  {
    int LUA_Value271;
    LUA_StatusTypeDef LUA_Status272 = LUA_PRIVATE_CODE_Exp2RK(&LUA_Value271, fs, e2);
    if (LUA_Status272 != 0)
    {
      return LUA_Status272;
    }
    if (LUA_Value271)
    {
      {
        op = OP_EQK;
        r2 = e2->u.info;
      }
    }
    else
    {
      {
        op = OP_EQ;
        int LUA_Value273;
        LUA_StatusTypeDef LUA_Status274 = LUA_CODE_Exp2AnyReg(&LUA_Value273, fs, e2);
        if (LUA_Status274 != 0)
        {
          return LUA_Status274;
        }
        r2 = LUA_Value273;
      }
    }
  }
  LUA_PRIVATE_CODE_Freeexps(fs, e1, e2);
  int LUA_Value275;
  LUA_StatusTypeDef LUA_Status276 = LUA_PRIVATE_CODE_Condjump(&LUA_Value275, fs, op, r1, r2, isfloat, opr == OPR_EQ);
  if (LUA_Status276 != 0)
  {
    return LUA_Status276;
  }
  e1->u.info = LUA_Value275;
  e1->k = VJMP;
  return 0;
}


LUA_StatusTypeDef LUA_CODE_PRefIx(LUA_FuncStateTypeDef *fs, LUA_UnOprTypeDef opr, LUA_ExpdescTypeDef *e, int line)
{
  static const LUA_ExpdescTypeDef ef = {VKINT, {0}, -1, -1};
  LUA_StatusTypeDef LUA_Status277 = LUA_CODE_DIsChargevars(fs, e);
  if (LUA_Status277 != 0)
  {
    return LUA_Status277;
  }
  switch (opr)
  {
    {
      case OPR_MINUS:
        ;

      case OPR_BNOT:
        ;
        int LUA_Value278;
        LUA_StatusTypeDef LUA_Status279 = LUA_PRIVATE_CODE_Constfolding(&LUA_Value278, fs, (int) (opr + 12), e, &ef);
        if (LUA_Status279 != 0)
      {
        return LUA_Status279;
      }
        if (LUA_Value278)
      {
        break;
      }

      case OPR_LEN:
        ;
        LUA_StatusTypeDef LUA_Status280 = LUA_PRIVATE_CODE_Codeunexpval(fs, LUA_PRIVATE_CODE_Unopr2op(opr), e, line);
        if (LUA_Status280 != 0)
      {
        return LUA_Status280;
      }
        break;

      case OPR_NOT:
        ;
        LUA_StatusTypeDef LUA_Status281 = LUA_PRIVATE_CODE_Codenot(fs, e);
        if (LUA_Status281 != 0)
      {
        return LUA_Status281;
      }
        break;

      default:
        ;
        (void) 0;

    }
  }

  return 0;
}


LUA_StatusTypeDef LUA_CODE_Infix(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef op, LUA_ExpdescTypeDef *v)
{
  LUA_StatusTypeDef LUA_Status282 = LUA_CODE_DIsChargevars(fs, v);
  if (LUA_Status282 != 0)
  {
    return LUA_Status282;
  }
  switch (op)
  {
    {
      case OPR_AND:
        ;
      {
        LUA_StatusTypeDef LUA_Status283 = LUA_CODE_Goiftrue(fs, v);
        if (LUA_Status283 != 0)
        {
          return LUA_Status283;
        }
        break;
      }

      case OPR_OR:
        ;
      {
        LUA_StatusTypeDef LUA_Status284 = LUA_PRIVATE_CODE_LuaK_goiffalse(fs, v);
        if (LUA_Status284 != 0)
        {
          return LUA_Status284;
        }
        break;
      }

      case OPR_CONCAT:
        ;
      {
        LUA_StatusTypeDef LUA_Status285 = LUA_CODE_Exp2NextReg(fs, v);
        if (LUA_Status285 != 0)
        {
          return LUA_Status285;
        }
        break;
      }

      case OPR_ADD:
        ;

      case OPR_SUB:
        ;

      case OPR_MUL:
        ;

      case OPR_DIV:
        ;

      case OPR_IDIV:
        ;

      case OPR_MOD:
        ;

      case OPR_POW:
        ;

      case OPR_BAND:
        ;

      case OPR_BOR:
        ;

      case OPR_BXOR:
        ;

      case OPR_SHL:
        ;

      case OPR_SHR:
        ;
      {
        if (!LUA_PRIVATE_CODE_Tonumeral(v, 0))
        {
          int LUA_Value286;
          LUA_StatusTypeDef LUA_Status287 = LUA_CODE_Exp2AnyReg(&LUA_Value286, fs, v);
          if (LUA_Status287 != 0)
          {
            return LUA_Status287;
          }
          LUA_Value286;
        }
        break;
      }

      case OPR_EQ:
        ;

      case OPR_NE:
        ;
      {
        if (!LUA_PRIVATE_CODE_Tonumeral(v, 0))
        {
          int LUA_Value288;
          LUA_StatusTypeDef LUA_Status289 = LUA_PRIVATE_CODE_Exp2RK(&LUA_Value288, fs, v);
          if (LUA_Status289 != 0)
          {
            return LUA_Status289;
          }
          LUA_Value288;
        }
        break;
      }

      case OPR_LT:
        ;

      case OPR_LE:
        ;

      case OPR_GT:
        ;

      case OPR_GE:
        ;
      {
        int dummy;
        int dummy2;
        if (!LUA_PRIVATE_CODE_IsSCnumber(v, &dummy, &dummy2))
        {
          int LUA_Value290;
          LUA_StatusTypeDef LUA_Status291 = LUA_CODE_Exp2AnyReg(&LUA_Value290, fs, v);
          if (LUA_Status291 != 0)
          {
            return LUA_Status291;
          }
          LUA_Value290;
        }
        break;
      }

      default:
        ;
        (void) 0;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_CODE_Codeconcat(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int line)
{
  LUA_InstructionTypeDef *ie2 = LUA_PRIVATE_CODE_Previousinstruction(fs);
  if (((LUA_OpCodeTypeDef) (((*ie2) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_CONCAT)
  {
    {
      (void) 0;
      int n = (int) (((*ie2) >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
      (void) 0;
      LUA_PRIVATE_CODE_Freeexp(fs, e2);
      *ie2 = ((*ie2) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)))) | ((((LUA_InstructionTypeDef) e1->u.info) << (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (0 + 7)));
      *ie2 = ((*ie2) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)))) | ((((LUA_InstructionTypeDef) (n + 1)) << (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << (((0 + 7) + 8) + 1)));
    }
  }
  else
  {
    {
      int LUA_Value292;
      LUA_StatusTypeDef LUA_Status293 = LUA_CODE_CodeABCk(&LUA_Value292, fs, OP_CONCAT, e1->u.info, 2, 0, 0);
      if (LUA_Status293 != 0)
      {
        return LUA_Status293;
      }
      LUA_Value292;
      LUA_PRIVATE_CODE_Freeexp(fs, e2);
      LUA_StatusTypeDef LUA_Status294 = LUA_CODE_Fixline(fs, line);
      if (LUA_Status294 != 0)
      {
        return LUA_Status294;
      }
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_CODE_Posfix(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef opr, LUA_ExpdescTypeDef *e1, LUA_ExpdescTypeDef *e2, int line)
{
  LUA_StatusTypeDef LUA_Status295 = LUA_CODE_DIsChargevars(fs, e2);
  if (LUA_Status295 != 0)
  {
    return LUA_Status295;
  }
  int LUA_Value298 = !(!(opr <= OPR_SHR));
  if (LUA_Value298)
  {
    int LUA_Value296;
    LUA_StatusTypeDef LUA_Status297 = LUA_PRIVATE_CODE_Constfolding(&LUA_Value296, fs, (int) (opr + 0), e1, e2);
    if (LUA_Status297 != 0)
    {
      return LUA_Status297;
    }
    LUA_Value298 = !(!LUA_Value296);
  }
  if (LUA_Value298)
  {
    return 0;
  }
  switch (opr)
  {
    {
      case OPR_AND:
        ;
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status299 = LUA_CODE_Concat(fs, &e2->f, e1->f);
        if (LUA_Status299 != 0)
        {
          return LUA_Status299;
        }
        *e1 = *e2;
        break;
      }

      case OPR_OR:
        ;
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status300 = LUA_CODE_Concat(fs, &e2->t, e1->t);
        if (LUA_Status300 != 0)
        {
          return LUA_Status300;
        }
        *e1 = *e2;
        break;
      }

      case OPR_CONCAT:
        ;
      {
        LUA_StatusTypeDef LUA_Status301 = LUA_CODE_Exp2NextReg(fs, e2);
        if (LUA_Status301 != 0)
        {
          return LUA_Status301;
        }
        LUA_StatusTypeDef LUA_Status302 = LUA_PRIVATE_CODE_Codeconcat(fs, e1, e2, line);
        if (LUA_Status302 != 0)
        {
          return LUA_Status302;
        }
        break;
      }

      case OPR_ADD:
        ;

      case OPR_MUL:
        ;
      {
        LUA_StatusTypeDef LUA_Status303 = LUA_PRIVATE_CODE_Codecommutative(fs, opr, e1, e2, line);
        if (LUA_Status303 != 0)
        {
          return LUA_Status303;
        }
        break;
      }

      case OPR_SUB:
        ;
      {
        int LUA_Value304;
        LUA_StatusTypeDef LUA_Status305 = LUA_PRIVATE_CODE_Finishbinexpneg(&LUA_Value304, fs, e1, e2, OP_ADDI, line, TM_SUB);
        if (LUA_Status305 != 0)
        {
          return LUA_Status305;
        }
        if (LUA_Value304)
        {
          break;
        }
      }

      case OPR_DIV:
        ;

      case OPR_IDIV:
        ;

      case OPR_MOD:
        ;

      case OPR_POW:
        ;
      {
        LUA_StatusTypeDef LUA_Status306 = LUA_PRIVATE_CODE_Codearith(fs, opr, e1, e2, 0, line);
        if (LUA_Status306 != 0)
        {
          return LUA_Status306;
        }
        break;
      }

      case OPR_BAND:
        ;

      case OPR_BOR:
        ;

      case OPR_BXOR:
        ;
      {
        LUA_StatusTypeDef LUA_Status307 = LUA_PRIVATE_CODE_Codebitwise(fs, opr, e1, e2, line);
        if (LUA_Status307 != 0)
        {
          return LUA_Status307;
        }
        break;
      }

      case OPR_SHL:
        ;
      {
        if (LUA_PRIVATE_CODE_IsSCint(e1))
        {
          {
            LUA_PRIVATE_CODE_Swapexps(e1, e2);
            LUA_StatusTypeDef LUA_Status308 = LUA_PRIVATE_CODE_Codebini(fs, OP_SHLI, e1, e2, 1, line, TM_SHL);
            if (LUA_Status308 != 0)
            {
              return LUA_Status308;
            }
          }
        }
        else
        {
          int LUA_Value309;
          LUA_StatusTypeDef LUA_Status310 = LUA_PRIVATE_CODE_Finishbinexpneg(&LUA_Value309, fs, e1, e2, OP_SHRI, line, TM_SHL);
          if (LUA_Status310 != 0)
          {
            return LUA_Status310;
          }
          if (LUA_Value309)
          {
            {
              ;
            }
          }
          else
          {
            LUA_StatusTypeDef LUA_Status311 = LUA_PRIVATE_CODE_Codebinexpval(fs, opr, e1, e2, line);
            if (LUA_Status311 != 0)
            {
              return LUA_Status311;
            }
          }
        }
        break;
      }

      case OPR_SHR:
        ;
      {
        if (LUA_PRIVATE_CODE_IsSCint(e2))
        {
          LUA_StatusTypeDef LUA_Status312 = LUA_PRIVATE_CODE_Codebini(fs, OP_SHRI, e1, e2, 0, line, TM_SHR);
          if (LUA_Status312 != 0)
          {
            return LUA_Status312;
          }
        }
        else
        {
          LUA_StatusTypeDef LUA_Status313 = LUA_PRIVATE_CODE_Codebinexpval(fs, opr, e1, e2, line);
          if (LUA_Status313 != 0)
          {
            return LUA_Status313;
          }
        }
        break;
      }

      case OPR_EQ:
        ;

      case OPR_NE:
        ;
      {
        LUA_StatusTypeDef LUA_Status314 = LUA_PRIVATE_CODE_Codeeq(fs, opr, e1, e2);
        if (LUA_Status314 != 0)
        {
          return LUA_Status314;
        }
        break;
      }

      case OPR_GT:
        ;

      case OPR_GE:
        ;
      {
        LUA_PRIVATE_CODE_Swapexps(e1, e2);
        opr = (LUA_BinOprTypeDef) ((opr - OPR_GT) + OPR_LT);
      }

      case OPR_LT:
        ;

      case OPR_LE:
        ;
      {
        LUA_StatusTypeDef LUA_Status315 = LUA_PRIVATE_CODE_Codeorder(fs, opr, e1, e2);
        if (LUA_Status315 != 0)
        {
          return LUA_Status315;
        }
        break;
      }

      default:
        ;
        (void) 0;

    }
  }

  return 0;
}


LUA_StatusTypeDef LUA_CODE_Fixline(LUA_FuncStateTypeDef *fs, int line)
{
  LUA_PRIVATE_CODE_Removelastlineinfo(fs);
  LUA_StatusTypeDef LUA_Status316 = LUA_PRIVATE_CODE_Savelineinfo(fs, fs->f, line);
  if (LUA_Status316 != 0)
  {
    return LUA_Status316;
  }
  return 0;
}


void LUA_CODE_SetTableSize(LUA_FuncStateTypeDef *fs, int pc, int ra, int asize, int hsize)
{
  LUA_InstructionTypeDef *inst = &fs->f->code[pc];
  int extra = asize / (((1 << 10) - 1) + 1);
  int rc = asize % (((1 << 10) - 1) + 1);
  int k = extra > 0;
  hsize = (hsize != 0) ? (LUA_OBJECT_Ceillog2((unsigned int) hsize) + 1) : (0);
  *inst = ((((((LUA_InstructionTypeDef) OP_NEWTABLE) << 0) | (((LUA_InstructionTypeDef) ra) << (0 + 7))) | (((LUA_InstructionTypeDef) hsize) << (((0 + 7) + 8) + 1))) | (((LUA_InstructionTypeDef) rc) << ((((0 + 7) + 8) + 1) + 6))) | (((LUA_InstructionTypeDef) k) << ((0 + 7) + 8));
  *(inst + 1) = (((LUA_InstructionTypeDef) OP_EXTRAARG) << 0) | (((LUA_InstructionTypeDef) extra) << (0 + 7));
}


LUA_StatusTypeDef LUA_CODE_SetLIsT(LUA_FuncStateTypeDef *fs, int base, int nelems, int tostore)
{
  (void) 0;
  if (tostore == (-1))
  {
    tostore = 0;
  }
  if (nelems <= ((1 << 10) - 1))
  {
    int LUA_Value317;
    LUA_StatusTypeDef LUA_Status318 = LUA_CODE_CodevABCk(&LUA_Value317, fs, OP_SETLIST, base, tostore, nelems, 0);
    if (LUA_Status318 != 0)
    {
      return LUA_Status318;
    }
    LUA_Value317;
  }
  else
  {
    {
      int extra = nelems / (((1 << 10) - 1) + 1);
      nelems %= ((1 << 10) - 1) + 1;
      int LUA_Value319;
      LUA_StatusTypeDef LUA_Status320 = LUA_CODE_CodevABCk(&LUA_Value319, fs, OP_SETLIST, base, tostore, nelems, 1);
      if (LUA_Status320 != 0)
      {
        return LUA_Status320;
      }
      LUA_Value319;
      int LUA_Value321;
      LUA_StatusTypeDef LUA_Status322 = LUA_PRIVATE_CODE_Codeextraarg(&LUA_Value321, fs, extra);
      if (LUA_Status322 != 0)
      {
        return LUA_Status322;
      }
      LUA_Value321;
    }
  }
  fs->freereg = (LUA_ByteTypeDef) (base + 1);
  return 0;
}


static int LUA_PRIVATE_CODE_Finaltarget(LUA_InstructionTypeDef *code, int i)
{
  int count;
  {
    count = 0;
    while (1)
    {
      if (!(count < 100))
        break;
      {
        LUA_InstructionTypeDef pc = code[i];
        if (((LUA_OpCodeTypeDef) ((pc >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) != OP_JMP)
        {
          break;
        }
        else
        {
          (void) 0;
          i += (((int) ((pc >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + 1;
        }
      }
      LUA_Continue323:
      {
        count++;
      }

    }

  }
  return i;
}


static const char * const opnames[] = {"MOVE", "LOADI", "LOADF", "LOADK", "LOADKX", "LOADFALSE", "LFALSESKIP", "LOADTRUE", "LOADNIL", "GETUPVAL", "SETUPVAL", "GETTABUP", "GETTABLE", "GETI", "GETFIELD", "SETTABUP", "SETTABLE", "SETI", "SETFIELD", "NEWTABLE", "SELF", "ADDI", "ADDK", "SUBK", "MULK", "MODK", "POWK", "DIVK", "IDIVK", "BANDK", "BORK", "BXORK", "SHLI", "SHRI", "ADD", "SUB", "MUL", "MOD", "POW", "DIV", "IDIV", "BAND", "BOR", "BXOR", "SHL", "SHR", "MMBIN", "MMBINI", "MMBINK", "UNM", "BNOT", "NOT", "LEN", "CONCAT", "CLOSE", "TBC", "JMP", "EQ", "LT", "LE", "EQK", "EQI", "LTI", "LEI", "GTI", "GEI", "TEST", "TESTSET", "CALL", "TAILCALL", "RETURN", "RETURN0", "RETURN1", "FORLOOP", "FORPREP", "TFORPREP", "TFORCALL", "TFORLOOP", "SETLIST", "CLOSURE", "VARARG", "GETVARG", "ERRNNIL", "VARARGPREP", "EXTRAARG", 0};
LUA_StatusTypeDef LUA_CODE_FinIsH(LUA_FuncStateTypeDef *fs)
{
  int i;
  LUA_ProtoTypeDef *p = fs->f;
  if (p->flag & 2)
  {
    p->flag &= (LUA_ByteTypeDef) (~1);
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < fs->pc))
        break;
      {
        LUA_InstructionTypeDef *pc = &p->code[i];
        (void) 0;
        switch ((LUA_OpCodeTypeDef) (((*pc) >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0)))
        {
          {
            case OP_RETURN0:
              ;

            case OP_RETURN1:
              ;
            {
              if (!(fs->needclose || (p->flag & 1)))
              {
                break;
              }
              *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) | ((((LUA_InstructionTypeDef) OP_RETURN) << 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
            }

            case OP_RETURN:
              ;

            case OP_TAILCALL:
              ;
            {
              if (fs->needclose)
              {
                *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)))) | ((((LUA_InstructionTypeDef) 1) << ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)));
              }
              if (p->flag & 1)
              {
                *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)))) | ((((LUA_InstructionTypeDef) (p->numparams + 1)) << ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)));
              }
              break;
            }

            case OP_GETVARG:
              ;
            {
              if (p->flag & 2)
              {
                *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) | ((((LUA_InstructionTypeDef) OP_GETTABLE) << 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
              }
              break;
            }

            case OP_VARARG:
              ;
            {
              if (p->flag & 2)
              {
                *pc = ((*pc) & (~((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)))) | ((((LUA_InstructionTypeDef) 1) << ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << ((0 + 7) + 8)));
              }
              break;
            }

            case OP_JMP:
              ;
            {
              int target = LUA_PRIVATE_CODE_Finaltarget(p->code, i);
              LUA_StatusTypeDef LUA_Status325 = LUA_PRIVATE_CODE_Fixjump(fs, i, target);
              if (LUA_Status325 != 0)
              {
                return LUA_Status325;
              }
              break;
            }

            default:
              ;
              break;

          }
        }

      }
      LUA_Continue324:
      {
        i++;
      }

    }

  }
  return 0;
}

