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
typedef struct 
{
  LUA_StateTypeDef *L;
  LUA_ZIOTypeDef *Z;
  const char *name;
  LUA_TableTypeDef *h;
  size_t offset;
  LUA_UnsignedTypeDef nstr;
  LUA_ByteTypeDef fixed;
} LUA_LoadStateTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Error(LUA_LoadStateTypeDef *S, const char *why)
{
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_OBJECT_PushFstring(&LUA_Value1, S->L, "%s: bad binary format (%s)", S->name, why);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_Value1;
  LUA_StatusTypeDef LUA_Status3 = LUA_DO_RaiseStatus(S->L, 3);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadBlock(LUA_LoadStateTypeDef *S, void *b, size_t size)
{
  size_t LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_ZIO_Read(&LUA_Value4, S->Z, b, size);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  if (LUA_Value4 != 0)
  {
    LUA_StatusTypeDef LUA_Status6 = LUA_PRIVATE_UNDUMP_Error(S, "truncated chunk");
    if (LUA_Status6 != 0)
    {
      return LUA_Status6;
    }
  }
  S->offset += size;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadAlign(LUA_LoadStateTypeDef *S, unsigned align)
{
  unsigned padding = align - ((unsigned int) (S->offset % align));
  if (padding < align)
  {
    {
      LUA_IntegerTypeDef paddingContent;
      LUA_StatusTypeDef LUA_Status7 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &paddingContent, padding);
      if (LUA_Status7 != 0)
      {
        return LUA_Status7;
      }
      (void) 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Getaddr_(const void **pResult, LUA_LoadStateTypeDef *S, size_t size)
{
  const void *LUA_Value8;
  LUA_StatusTypeDef LUA_Status9 = LUA_ZIO_GetAddR(&LUA_Value8, S->Z, size);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  const void *block = LUA_Value8;
  S->offset += size;
  if (block == 0)
  {
    LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_UNDUMP_Error(S, "truncated fixed buffer");
    if (LUA_Status10 != 0)
    {
      return LUA_Status10;
    }
  }
  *pResult = block;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadByte(LUA_ByteTypeDef *pResult, LUA_LoadStateTypeDef *S)
{
  int LUA_Value13;
  if ((S->Z->n--) > 0)
  {
    LUA_Value13 = (unsigned char) (*(S->Z->p++));
  }
  else
  {
    int LUA_Value11;
    LUA_StatusTypeDef LUA_Status12 = LUA_ZIO_Fill(&LUA_Value11, S->Z);
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
    LUA_Value13 = LUA_Value11;
  }
  int b = LUA_Value13;
  if (b == (-1))
  {
    LUA_StatusTypeDef LUA_Status14 = LUA_PRIVATE_UNDUMP_Error(S, "truncated chunk");
    if (LUA_Status14 != 0)
    {
      return LUA_Status14;
    }
  }
  S->offset++;
  *pResult = (LUA_ByteTypeDef) b;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadVarint(LUA_UnsignedTypeDef *pResult, LUA_LoadStateTypeDef *S, LUA_UnsignedTypeDef limit)
{
  LUA_UnsignedTypeDef x = 0;
  int b;
  limit >>= 7;
  while (1)
  {
    {
      LUA_ByteTypeDef LUA_Value16;
      LUA_StatusTypeDef LUA_Status17 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value16, S);
      if (LUA_Status17 != 0)
      {
        return LUA_Status17;
      }
      b = LUA_Value16;
      if (x > limit)
      {
        LUA_StatusTypeDef LUA_Status18 = LUA_PRIVATE_UNDUMP_Error(S, "integer overflow");
        if (LUA_Status18 != 0)
        {
          return LUA_Status18;
        }
      }
      x = (x << 7) | (b & 0x7f);
    }
    LUA_Continue15:
    {
      if (!((b & 0x80) != 0))
        break;
    }

  }

  *pResult = x;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadSize(size_t *pResult, LUA_LoadStateTypeDef *S)
{
  LUA_UnsignedTypeDef LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_UNDUMP_LoadVarint(&LUA_Value19, S, ((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL));
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  *pResult = (size_t) LUA_Value19;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadInt(int *pResult, LUA_LoadStateTypeDef *S)
{
  LUA_UnsignedTypeDef LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_PRIVATE_UNDUMP_LoadVarint(&LUA_Value21, S, (size_t) 2147483647);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  *pResult = (int) LUA_Value21;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadNumber(LUA_NumberTypeDef *pResult, LUA_LoadStateTypeDef *S)
{
  LUA_NumberTypeDef x;
  LUA_StatusTypeDef LUA_Status23 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &x, ((size_t) 1) * (sizeof((&x)[0])));
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  *pResult = x;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadInteger(LUA_IntegerTypeDef *pResult, LUA_LoadStateTypeDef *S)
{
  LUA_UnsignedTypeDef LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_PRIVATE_UNDUMP_LoadVarint(&LUA_Value24, S, 18446744073709551615ULL);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  LUA_UnsignedTypeDef cx = LUA_Value24;
  if ((cx & 1) != 0)
  {
    *pResult = (LUA_IntegerTypeDef) (~(cx >> 1));
    return 0;
  }
  else
  {
    *pResult = (LUA_IntegerTypeDef) (cx >> 1);
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadString(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *p, LUA_TStringTypeDef **sl)
{
  LUA_StateTypeDef *L = S->L;
  LUA_TStringTypeDef *ts;
  LUA_TValueTypeDef sv;
  size_t LUA_Value26;
  LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_UNDUMP_LoadSize(&LUA_Value26, S);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  size_t size = LUA_Value26;
  if (size == 0)
  {
    {
      LUA_UnsignedTypeDef LUA_Value28;
      LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_UNDUMP_LoadVarint(&LUA_Value28, S, 18446744073709551615ULL);
      if (LUA_Status29 != 0)
      {
        return LUA_Status29;
      }
      LUA_UnsignedTypeDef idx = LUA_Value28;
      LUA_TValueTypeDef stv;
      if (idx == 0)
      {
        {
          (void) 0;
          return 0;
        }
      }
      if ((LUA_TABLE_GetInt(S->h, (LUA_IntegerTypeDef) idx, &stv) & 0x0F) != 4)
      {
        LUA_StatusTypeDef LUA_Status30 = LUA_PRIVATE_UNDUMP_Error(S, "invalid string index");
        if (LUA_Status30 != 0)
        {
          return LUA_Status30;
        }
      }
      (void) 0;
      (void) 0;
      *sl = (ts = (LUA_TStringTypeDef *) (&stv)->value_.gc);
      if ((p->marked & (1 << 5)) && (ts->marked & ((1 << 3) | (1 << 4))))
      {
        (void) 0;
        (void) 0;
        LUA_StatusTypeDef LUA_Status31 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) p, (LUA_GCObjectTypeDef *) ts);
        if (LUA_Status31 != 0)
        {
          return LUA_Status31;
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
  }
  else
  {
    if ((size -= 1) <= 40)
    {
      {
        char buff[40 + 1];
        LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_UNDUMP_LoadBlock(S, buff, ((size_t) (size + 1)) * (sizeof(buff[0])));
        if (LUA_Status32 != 0)
        {
          return LUA_Status32;
        }
        LUA_TStringTypeDef *LUA_Value33;
        LUA_StatusTypeDef LUA_Status34 = LUA_STRING_NewLstr(&LUA_Value33, L, buff, size);
        if (LUA_Status34 != 0)
        {
          return LUA_Status34;
        }
        *sl = (ts = LUA_Value33);
        if ((p->marked & (1 << 5)) && (ts->marked & ((1 << 3) | (1 << 4))))
        {
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status35 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) p, (LUA_GCObjectTypeDef *) ts);
          if (LUA_Status35 != 0)
          {
            return LUA_Status35;
          }
          0;
        }
        else
        {
          (void) 0;
        }
        (void) 0;
      }
    }
    else
    {
      if (S->fixed)
      {
        {
          const void *LUA_Value36;
          LUA_StatusTypeDef LUA_Status37 = LUA_PRIVATE_UNDUMP_Getaddr_(&LUA_Value36, S, ((size_t) (size + 1)) * (sizeof(char)));
          if (LUA_Status37 != 0)
          {
            return LUA_Status37;
          }
          const char *s = (char *) LUA_Value36;
          LUA_TStringTypeDef *LUA_Value38;
          LUA_StatusTypeDef LUA_Status39 = LUA_STRING_NewExtlstr(&LUA_Value38, L, s, size, 0, 0);
          if (LUA_Status39 != 0)
          {
            return LUA_Status39;
          }
          *sl = (ts = LUA_Value38);
          if ((p->marked & (1 << 5)) && (ts->marked & ((1 << 3) | (1 << 4))))
          {
            (void) 0;
            (void) 0;
            LUA_StatusTypeDef LUA_Status40 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) p, (LUA_GCObjectTypeDef *) ts);
            if (LUA_Status40 != 0)
            {
              return LUA_Status40;
            }
            0;
          }
          else
          {
            (void) 0;
          }
          (void) 0;
        }
      }
      else
      {
        {
          LUA_TStringTypeDef *LUA_Value41;
          LUA_StatusTypeDef LUA_Status42 = LUA_STRING_CreateLngstrobj(&LUA_Value41, L, size);
          if (LUA_Status42 != 0)
          {
            return LUA_Status42;
          }
          *sl = (ts = LUA_Value41);
          if ((p->marked & (1 << 5)) && (ts->marked & ((1 << 3) | (1 << 4))))
          {
            (void) 0;
            (void) 0;
            LUA_StatusTypeDef LUA_Status43 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) p, (LUA_GCObjectTypeDef *) ts);
            if (LUA_Status43 != 0)
            {
              return LUA_Status43;
            }
            0;
          }
          else
          {
            (void) 0;
          }
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_UNDUMP_LoadBlock(S, ts->contents, ((size_t) (size + 1)) * (sizeof((((void) 0, ts->contents))[0])));
          if (LUA_Status44 != 0)
          {
            return LUA_Status44;
          }
        }
      }
    }
  }
  S->nstr++;
  {
    LUA_TValueTypeDef *io = &sv;
    LUA_TStringTypeDef *x_ = ts;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  LUA_StatusTypeDef LUA_Status45 = LUA_TABLE_SetInt(L, S->h, (LUA_IntegerTypeDef) S->nstr, &sv);
  if (LUA_Status45 != 0)
  {
    return LUA_Status45;
  }
  (void) 0;
  if ((((LUA_GCObjectTypeDef *) S->h)->marked & (1 << 5)) && (ts->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) S->h);
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadCode(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int LUA_Value46;
  LUA_StatusTypeDef LUA_Status47 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value46, S);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  int n = LUA_Value46;
  LUA_StatusTypeDef LUA_Status48 = LUA_PRIVATE_UNDUMP_LoadAlign(S, sizeof(f->code[0]));
  if (LUA_Status48 != 0)
  {
    return LUA_Status48;
  }
  if (S->fixed)
  {
    {
      const void *LUA_Value49;
      LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_UNDUMP_Getaddr_(&LUA_Value49, S, ((size_t) n) * (sizeof(LUA_InstructionTypeDef)));
      if (LUA_Status50 != 0)
      {
        return LUA_Status50;
      }
      f->code = (LUA_InstructionTypeDef *) LUA_Value49;
      f->sizecode = n;
    }
  }
  else
  {
    {
      if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_InstructionTypeDef)))))
      {
        LUA_StatusTypeDef LUA_Status51 = LUA_MEM_ToObig(S->L);
        if (LUA_Status51 != 0)
        {
          return LUA_Status51;
        }
        0;
      }
      else
      {
        (void) 0;
      }
      (void) 0;
      void *LUA_Value52;
      LUA_StatusTypeDef LUA_Status53 = LUA_MEM_MAlloc(&LUA_Value52, S->L, ((size_t) n) * (sizeof(LUA_InstructionTypeDef)), 0);
      if (LUA_Status53 != 0)
      {
        return LUA_Status53;
      }
      f->code = (LUA_InstructionTypeDef *) LUA_Value52;
      f->sizecode = n;
      LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_UNDUMP_LoadBlock(S, f->code, ((size_t) n) * (sizeof(f->code[0])));
      if (LUA_Status54 != 0)
      {
        return LUA_Status54;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadFunction(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f);
static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadConstants(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int i;
  int LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value55, S);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  int n = LUA_Value55;
  if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_TValueTypeDef)))))
  {
    LUA_StatusTypeDef LUA_Status57 = LUA_MEM_ToObig(S->L);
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
  void *LUA_Value58;
  LUA_StatusTypeDef LUA_Status59 = LUA_MEM_MAlloc(&LUA_Value58, S->L, ((size_t) n) * (sizeof(LUA_TValueTypeDef)), 0);
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  f->k = (LUA_TValueTypeDef *) LUA_Value58;
  f->sizek = n;
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      (&f->k[i])->tt_ = 0 | (0 << 4);
      LUA_Continue60:
      {
        i++;
      }

    }

  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_TValueTypeDef *o = &f->k[i];
        LUA_ByteTypeDef LUA_Value62;
        LUA_StatusTypeDef LUA_Status63 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value62, S);
        if (LUA_Status63 != 0)
        {
          return LUA_Status63;
        }
        int t = LUA_Value62;
        switch (t)
        {
          {
            case 0 | (0 << 4):
              ;
              o->tt_ = 0 | (0 << 4);
              break;

            case 1 | (0 << 4):
              ;
              o->tt_ = 1 | (0 << 4);
              break;

            case 1 | (1 << 4):
              ;
              o->tt_ = 1 | (1 << 4);
              break;

            case 3 | (1 << 4):
              ;
            {
              LUA_TValueTypeDef *io = o;
              LUA_NumberTypeDef LUA_Value64;
              LUA_StatusTypeDef LUA_Status65 = LUA_PRIVATE_UNDUMP_LoadNumber(&LUA_Value64, S);
              if (LUA_Status65 != 0)
              {
                return LUA_Status65;
              }
              io->value_.n = LUA_Value64;
              io->tt_ = 3 | (1 << 4);
            }
              ;
              break;

            case 3 | (0 << 4):
              ;
            {
              LUA_TValueTypeDef *io = o;
              LUA_IntegerTypeDef LUA_Value66;
              LUA_StatusTypeDef LUA_Status67 = LUA_PRIVATE_UNDUMP_LoadInteger(&LUA_Value66, S);
              if (LUA_Status67 != 0)
              {
                return LUA_Status67;
              }
              io->value_.i = LUA_Value66;
              io->tt_ = 3 | (0 << 4);
            }
              ;
              break;

            case 4 | (0 << 4):
              ;

            case 4 | (1 << 4):
              ;
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_UNDUMP_LoadString(S, f, &f->source);
              if (LUA_Status68 != 0)
              {
                return LUA_Status68;
              }
              if (f->source == 0)
              {
                LUA_StatusTypeDef LUA_Status69 = LUA_PRIVATE_UNDUMP_Error(S, "bad format for constant string");
                if (LUA_Status69 != 0)
                {
                  return LUA_Status69;
                }
              }
              {
                LUA_TValueTypeDef *io = o;
                LUA_TStringTypeDef *x_ = f->source;
                (void) 0;
                io->value_.gc = (LUA_GCObjectTypeDef *) x_;
                io->tt_ = x_->tt | (1 << 6);
                (void) S->L;
                (void) 0;
              }
              ;
              f->source = 0;
              break;
            }

            default:
              ;
              LUA_StatusTypeDef LUA_Status70 = LUA_PRIVATE_UNDUMP_Error(S, "invalid constant");
              if (LUA_Status70 != 0)
            {
              return LUA_Status70;
            }

          }
        }

      }
      LUA_Continue61:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadProtos(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int i;
  int LUA_Value71;
  LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value71, S);
  if (LUA_Status72 != 0)
  {
    return LUA_Status72;
  }
  int n = LUA_Value71;
  if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_ProtoTypeDef *)))))
  {
    LUA_StatusTypeDef LUA_Status73 = LUA_MEM_ToObig(S->L);
    if (LUA_Status73 != 0)
    {
      return LUA_Status73;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  void *LUA_Value74;
  LUA_StatusTypeDef LUA_Status75 = LUA_MEM_MAlloc(&LUA_Value74, S->L, ((size_t) n) * (sizeof(LUA_ProtoTypeDef *)), 0);
  if (LUA_Status75 != 0)
  {
    return LUA_Status75;
  }
  f->p = (LUA_ProtoTypeDef **) LUA_Value74;
  f->sizep = n;
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      f->p[i] = 0;
      LUA_Continue76:
      {
        i++;
      }

    }

  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_ProtoTypeDef *LUA_Value78;
        LUA_StatusTypeDef LUA_Status79 = LUA_FUNC_NewProTo(&LUA_Value78, S->L);
        if (LUA_Status79 != 0)
        {
          return LUA_Status79;
        }
        f->p[i] = LUA_Value78;
        if ((f->marked & (1 << 5)) && (f->p[i]->marked & ((1 << 3) | (1 << 4))))
        {
          (void) 0;
          (void) 0;
          LUA_StatusTypeDef LUA_Status80 = LUA_GC_Barrier(S->L, (LUA_GCObjectTypeDef *) f, (LUA_GCObjectTypeDef *) f->p[i]);
          if (LUA_Status80 != 0)
          {
            return LUA_Status80;
          }
          0;
        }
        else
        {
          (void) 0;
        }
        (void) 0;
        LUA_StatusTypeDef LUA_Status81 = LUA_PRIVATE_UNDUMP_LoadFunction(S, f->p[i]);
        if (LUA_Status81 != 0)
        {
          return LUA_Status81;
        }
      }
      LUA_Continue77:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadUpvalues(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int i;
  int LUA_Value82;
  LUA_StatusTypeDef LUA_Status83 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value82, S);
  if (LUA_Status83 != 0)
  {
    return LUA_Status83;
  }
  int n = LUA_Value82;
  if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_UpvaldescTypeDef)))))
  {
    LUA_StatusTypeDef LUA_Status84 = LUA_MEM_ToObig(S->L);
    if (LUA_Status84 != 0)
    {
      return LUA_Status84;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  void *LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_MEM_MAlloc(&LUA_Value85, S->L, ((size_t) n) * (sizeof(LUA_UpvaldescTypeDef)), 0);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  f->upvalues = (LUA_UpvaldescTypeDef *) LUA_Value85;
  f->sizeupvalues = n;
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      f->upvalues[i].name = 0;
      LUA_Continue87:
      {
        i++;
      }

    }

  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_ByteTypeDef LUA_Value89;
        LUA_StatusTypeDef LUA_Status90 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value89, S);
        if (LUA_Status90 != 0)
        {
          return LUA_Status90;
        }
        f->upvalues[i].instack = LUA_Value89;
        LUA_ByteTypeDef LUA_Value91;
        LUA_StatusTypeDef LUA_Status92 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value91, S);
        if (LUA_Status92 != 0)
        {
          return LUA_Status92;
        }
        f->upvalues[i].idx = LUA_Value91;
        LUA_ByteTypeDef LUA_Value93;
        LUA_StatusTypeDef LUA_Status94 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value93, S);
        if (LUA_Status94 != 0)
        {
          return LUA_Status94;
        }
        f->upvalues[i].kind = LUA_Value93;
      }
      LUA_Continue88:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadDebug(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int i;
  int LUA_Value95;
  LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value95, S);
  if (LUA_Status96 != 0)
  {
    return LUA_Status96;
  }
  int n = LUA_Value95;
  if (S->fixed)
  {
    {
      const void *LUA_Value97;
      LUA_StatusTypeDef LUA_Status98 = LUA_PRIVATE_UNDUMP_Getaddr_(&LUA_Value97, S, ((size_t) n) * (sizeof(LUA_SignedByteTypeDef)));
      if (LUA_Status98 != 0)
      {
        return LUA_Status98;
      }
      f->lineinfo = (LUA_SignedByteTypeDef *) LUA_Value97;
      f->sizelineinfo = n;
    }
  }
  else
  {
    {
      if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_SignedByteTypeDef)))))
      {
        LUA_StatusTypeDef LUA_Status99 = LUA_MEM_ToObig(S->L);
        if (LUA_Status99 != 0)
        {
          return LUA_Status99;
        }
        0;
      }
      else
      {
        (void) 0;
      }
      (void) 0;
      void *LUA_Value100;
      LUA_StatusTypeDef LUA_Status101 = LUA_MEM_MAlloc(&LUA_Value100, S->L, ((size_t) n) * (sizeof(LUA_SignedByteTypeDef)), 0);
      if (LUA_Status101 != 0)
      {
        return LUA_Status101;
      }
      f->lineinfo = (LUA_SignedByteTypeDef *) LUA_Value100;
      f->sizelineinfo = n;
      LUA_StatusTypeDef LUA_Status102 = LUA_PRIVATE_UNDUMP_LoadBlock(S, f->lineinfo, ((size_t) n) * (sizeof(f->lineinfo[0])));
      if (LUA_Status102 != 0)
      {
        return LUA_Status102;
      }
    }
  }
  int LUA_Value103;
  LUA_StatusTypeDef LUA_Status104 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value103, S);
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  n = LUA_Value103;
  if (n > 0)
  {
    {
      LUA_StatusTypeDef LUA_Status105 = LUA_PRIVATE_UNDUMP_LoadAlign(S, sizeof(int));
      if (LUA_Status105 != 0)
      {
        return LUA_Status105;
      }
      if (S->fixed)
      {
        {
          const void *LUA_Value106;
          LUA_StatusTypeDef LUA_Status107 = LUA_PRIVATE_UNDUMP_Getaddr_(&LUA_Value106, S, ((size_t) n) * (sizeof(LUA_AbsLineInfoTypeDef)));
          if (LUA_Status107 != 0)
          {
            return LUA_Status107;
          }
          f->abslineinfo = (LUA_AbsLineInfoTypeDef *) LUA_Value106;
          f->sizeabslineinfo = n;
        }
      }
      else
      {
        {
          if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_AbsLineInfoTypeDef)))))
          {
            LUA_StatusTypeDef LUA_Status108 = LUA_MEM_ToObig(S->L);
            if (LUA_Status108 != 0)
            {
              return LUA_Status108;
            }
            0;
          }
          else
          {
            (void) 0;
          }
          (void) 0;
          void *LUA_Value109;
          LUA_StatusTypeDef LUA_Status110 = LUA_MEM_MAlloc(&LUA_Value109, S->L, ((size_t) n) * (sizeof(LUA_AbsLineInfoTypeDef)), 0);
          if (LUA_Status110 != 0)
          {
            return LUA_Status110;
          }
          f->abslineinfo = (LUA_AbsLineInfoTypeDef *) LUA_Value109;
          f->sizeabslineinfo = n;
          LUA_StatusTypeDef LUA_Status111 = LUA_PRIVATE_UNDUMP_LoadBlock(S, f->abslineinfo, ((size_t) n) * (sizeof(f->abslineinfo[0])));
          if (LUA_Status111 != 0)
          {
            return LUA_Status111;
          }
        }
      }
    }
  }
  int LUA_Value112;
  LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value112, S);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  n = LUA_Value112;
  if (((sizeof(n)) >= (sizeof(size_t))) && ((((size_t) n) + 1) > (((size_t) (~((size_t) 0))) / (sizeof(LUA_LocVarTypeDef)))))
  {
    LUA_StatusTypeDef LUA_Status114 = LUA_MEM_ToObig(S->L);
    if (LUA_Status114 != 0)
    {
      return LUA_Status114;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  void *LUA_Value115;
  LUA_StatusTypeDef LUA_Status116 = LUA_MEM_MAlloc(&LUA_Value115, S->L, ((size_t) n) * (sizeof(LUA_LocVarTypeDef)), 0);
  if (LUA_Status116 != 0)
  {
    return LUA_Status116;
  }
  f->locvars = (LUA_LocVarTypeDef *) LUA_Value115;
  f->sizelocvars = n;
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      f->locvars[i].varname = 0;
      LUA_Continue117:
      {
        i++;
      }

    }

  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_StatusTypeDef LUA_Status119 = LUA_PRIVATE_UNDUMP_LoadString(S, f, &f->locvars[i].varname);
        if (LUA_Status119 != 0)
        {
          return LUA_Status119;
        }
        int LUA_Value120;
        LUA_StatusTypeDef LUA_Status121 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value120, S);
        if (LUA_Status121 != 0)
        {
          return LUA_Status121;
        }
        f->locvars[i].startpc = LUA_Value120;
        int LUA_Value122;
        LUA_StatusTypeDef LUA_Status123 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value122, S);
        if (LUA_Status123 != 0)
        {
          return LUA_Status123;
        }
        f->locvars[i].endpc = LUA_Value122;
      }
      LUA_Continue118:
      {
        i++;
      }

    }

  }
  int LUA_Value124;
  LUA_StatusTypeDef LUA_Status125 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value124, S);
  if (LUA_Status125 != 0)
  {
    return LUA_Status125;
  }
  n = LUA_Value124;
  if (n != 0)
  {
    n = f->sizeupvalues;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_StatusTypeDef LUA_Status127 = LUA_PRIVATE_UNDUMP_LoadString(S, f, &f->upvalues[i].name);
      if (LUA_Status127 != 0)
      {
        return LUA_Status127;
      }
      LUA_Continue126:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_LoadFunction(LUA_LoadStateTypeDef *S, LUA_ProtoTypeDef *f)
{
  int LUA_Value128;
  LUA_StatusTypeDef LUA_Status129 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value128, S);
  if (LUA_Status129 != 0)
  {
    return LUA_Status129;
  }
  f->linedefined = LUA_Value128;
  int LUA_Value130;
  LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_UNDUMP_LoadInt(&LUA_Value130, S);
  if (LUA_Status131 != 0)
  {
    return LUA_Status131;
  }
  f->lastlinedefined = LUA_Value130;
  LUA_ByteTypeDef LUA_Value132;
  LUA_StatusTypeDef LUA_Status133 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value132, S);
  if (LUA_Status133 != 0)
  {
    return LUA_Status133;
  }
  f->numparams = LUA_Value132;
  LUA_ByteTypeDef LUA_Value134;
  LUA_StatusTypeDef LUA_Status135 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value134, S);
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  f->flag = (LUA_ByteTypeDef) (LUA_Value134 & (~4));
  if (S->fixed)
  {
    f->flag |= 4;
  }
  LUA_ByteTypeDef LUA_Value136;
  LUA_StatusTypeDef LUA_Status137 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value136, S);
  if (LUA_Status137 != 0)
  {
    return LUA_Status137;
  }
  f->maxstacksize = LUA_Value136;
  LUA_StatusTypeDef LUA_Status138 = LUA_PRIVATE_UNDUMP_LoadCode(S, f);
  if (LUA_Status138 != 0)
  {
    return LUA_Status138;
  }
  LUA_StatusTypeDef LUA_Status139 = LUA_PRIVATE_UNDUMP_LoadConstants(S, f);
  if (LUA_Status139 != 0)
  {
    return LUA_Status139;
  }
  LUA_StatusTypeDef LUA_Status140 = LUA_PRIVATE_UNDUMP_LoadUpvalues(S, f);
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  LUA_StatusTypeDef LUA_Status141 = LUA_PRIVATE_UNDUMP_LoadProtos(S, f);
  if (LUA_Status141 != 0)
  {
    return LUA_Status141;
  }
  LUA_StatusTypeDef LUA_Status142 = LUA_PRIVATE_UNDUMP_LoadString(S, f, &f->source);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  LUA_StatusTypeDef LUA_Status143 = LUA_PRIVATE_UNDUMP_LoadDebug(S, f);
  if (LUA_Status143 != 0)
  {
    return LUA_Status143;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Checkliteral(LUA_LoadStateTypeDef *S, const char *s, const char *msg)
{
  char buff[(sizeof("\x1bLua")) + (sizeof("\x19\x93\r\n\x1a\n"))];
  size_t len = strlen(s);
  LUA_StatusTypeDef LUA_Status144 = LUA_PRIVATE_UNDUMP_LoadBlock(S, buff, ((size_t) len) * (sizeof(buff[0])));
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  if (memcmp(s, buff, len) != 0)
  {
    LUA_StatusTypeDef LUA_Status145 = LUA_PRIVATE_UNDUMP_Error(S, msg);
    if (LUA_Status145 != 0)
    {
      return LUA_Status145;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Numerror(LUA_LoadStateTypeDef *S, const char *what, const char *tname)
{
  const char *LUA_Value146;
  LUA_StatusTypeDef LUA_Status147 = LUA_OBJECT_PushFstring(&LUA_Value146, S->L, "%s %s mismatch", tname, what);
  if (LUA_Status147 != 0)
  {
    return LUA_Status147;
  }
  const char *msg = LUA_Value146;
  LUA_StatusTypeDef LUA_Status148 = LUA_PRIVATE_UNDUMP_Error(S, msg);
  if (LUA_Status148 != 0)
  {
    return LUA_Status148;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Checknumsize(LUA_LoadStateTypeDef *S, int size, const char *tname)
{
  LUA_ByteTypeDef LUA_Value149;
  LUA_StatusTypeDef LUA_Status150 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value149, S);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  if (size != LUA_Value149)
  {
    LUA_StatusTypeDef LUA_Status151 = LUA_PRIVATE_UNDUMP_Numerror(S, "size", tname);
    if (LUA_Status151 != 0)
    {
      return LUA_Status151;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_Checknumformat(LUA_LoadStateTypeDef *S, int eq, const char *tname)
{
  if (!eq)
  {
    LUA_StatusTypeDef LUA_Status152 = LUA_PRIVATE_UNDUMP_Numerror(S, "format", tname);
    if (LUA_Status152 != 0)
    {
      return LUA_Status152;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UNDUMP_CheckHeader(LUA_LoadStateTypeDef *S)
{
  LUA_StatusTypeDef LUA_Status153 = LUA_PRIVATE_UNDUMP_Checkliteral(S, &"\x1bLua"[1], "not a binary chunk");
  if (LUA_Status153 != 0)
  {
    return LUA_Status153;
  }
  LUA_ByteTypeDef LUA_Value154;
  LUA_StatusTypeDef LUA_Status155 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value154, S);
  if (LUA_Status155 != 0)
  {
    return LUA_Status155;
  }
  if (LUA_Value154 != ((5 * 16) + 5))
  {
    LUA_StatusTypeDef LUA_Status156 = LUA_PRIVATE_UNDUMP_Error(S, "version mismatch");
    if (LUA_Status156 != 0)
    {
      return LUA_Status156;
    }
  }
  LUA_ByteTypeDef LUA_Value157;
  LUA_StatusTypeDef LUA_Status158 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value157, S);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  if (LUA_Value157 != 0)
  {
    LUA_StatusTypeDef LUA_Status159 = LUA_PRIVATE_UNDUMP_Error(S, "format mismatch");
    if (LUA_Status159 != 0)
    {
      return LUA_Status159;
    }
  }
  LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_UNDUMP_Checkliteral(S, "\x19\x93\r\n\x1a\n", "corrupted chunk");
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  {
    int i;
    LUA_StatusTypeDef LUA_Status161 = LUA_PRIVATE_UNDUMP_Checknumsize(S, sizeof(i), "int");
    if (LUA_Status161 != 0)
    {
      return LUA_Status161;
    }
    LUA_StatusTypeDef LUA_Status162 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &i, ((size_t) 1) * (sizeof((&i)[0])));
    if (LUA_Status162 != 0)
    {
      return LUA_Status162;
    }
    LUA_StatusTypeDef LUA_Status163 = LUA_PRIVATE_UNDUMP_Checknumformat(S, i == (-0x5678), "int");
    if (LUA_Status163 != 0)
    {
      return LUA_Status163;
    }
  }
  ;
  {
    LUA_InstructionTypeDef i;
    LUA_StatusTypeDef LUA_Status164 = LUA_PRIVATE_UNDUMP_Checknumsize(S, sizeof(i), "instruction");
    if (LUA_Status164 != 0)
    {
      return LUA_Status164;
    }
    LUA_StatusTypeDef LUA_Status165 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &i, ((size_t) 1) * (sizeof((&i)[0])));
    if (LUA_Status165 != 0)
    {
      return LUA_Status165;
    }
    LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_UNDUMP_Checknumformat(S, i == 0x12345678, "instruction");
    if (LUA_Status166 != 0)
    {
      return LUA_Status166;
    }
  }
  ;
  {
    LUA_IntegerTypeDef i;
    LUA_StatusTypeDef LUA_Status167 = LUA_PRIVATE_UNDUMP_Checknumsize(S, sizeof(i), "Lua integer");
    if (LUA_Status167 != 0)
    {
      return LUA_Status167;
    }
    LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &i, ((size_t) 1) * (sizeof((&i)[0])));
    if (LUA_Status168 != 0)
    {
      return LUA_Status168;
    }
    LUA_StatusTypeDef LUA_Status169 = LUA_PRIVATE_UNDUMP_Checknumformat(S, i == (-0x5678), "Lua integer");
    if (LUA_Status169 != 0)
    {
      return LUA_Status169;
    }
  }
  ;
  {
    LUA_NumberTypeDef i;
    LUA_StatusTypeDef LUA_Status170 = LUA_PRIVATE_UNDUMP_Checknumsize(S, sizeof(i), "Lua number");
    if (LUA_Status170 != 0)
    {
      return LUA_Status170;
    }
    LUA_StatusTypeDef LUA_Status171 = LUA_PRIVATE_UNDUMP_LoadBlock(S, &i, ((size_t) 1) * (sizeof((&i)[0])));
    if (LUA_Status171 != 0)
    {
      return LUA_Status171;
    }
    LUA_StatusTypeDef LUA_Status172 = LUA_PRIVATE_UNDUMP_Checknumformat(S, i == ((LUA_NumberTypeDef) (-370.5)), "Lua number");
    if (LUA_Status172 != 0)
    {
      return LUA_Status172;
    }
  }
  ;
  return 0;
}


LUA_StatusTypeDef LUA_CHUNK_UnDump(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *Z, LUA_TableTypeDef *anchor, const char *name, int fixed)
{
  LUA_LoadStateTypeDef S;
  LUA_LClosureTypeDef *cl;
  if (((*name) == '@') || ((*name) == '='))
  {
    name = name + 1;
  }
  else
  {
    if ((*name) == "\x1bLua"[0])
    {
      name = "binary string";
    }
  }
  S.name = name;
  S.L = L;
  S.Z = Z;
  S.fixed = (LUA_ByteTypeDef) fixed;
  S.offset = 1;
  LUA_StatusTypeDef LUA_Status173 = LUA_PRIVATE_UNDUMP_CheckHeader(&S);
  if (LUA_Status173 != 0)
  {
    return LUA_Status173;
  }
  S.h = anchor;
  S.nstr = 0;
  LUA_ByteTypeDef LUA_Value174;
  LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_UNDUMP_LoadByte(&LUA_Value174, &S);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  LUA_LClosureTypeDef *LUA_Value176;
  LUA_StatusTypeDef LUA_Status177 = LUA_FUNC_NewLClosure(&LUA_Value176, L, LUA_Value174);
  if (LUA_Status177 != 0)
  {
    return LUA_Status177;
  }
  cl = LUA_Value176;
  (void) 0;
  LUA_StatusTypeDef LUA_Status178 = LUA_DO_Anchorobj(L, anchor, (LUA_GCObjectTypeDef *) cl);
  if (LUA_Status178 != 0)
  {
    return LUA_Status178;
  }
  LUA_ProtoTypeDef *LUA_Value179;
  LUA_StatusTypeDef LUA_Status180 = LUA_FUNC_NewProTo(&LUA_Value179, L);
  if (LUA_Status180 != 0)
  {
    return LUA_Status180;
  }
  cl->p = LUA_Value179;
  if ((cl->marked & (1 << 5)) && (cl->p->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status181 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) cl, (LUA_GCObjectTypeDef *) cl->p);
    if (LUA_Status181 != 0)
    {
      return LUA_Status181;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_UNDUMP_LoadFunction(&S, cl->p);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  if (cl->nupvalues != cl->p->sizeupvalues)
  {
    LUA_StatusTypeDef LUA_Status183 = LUA_PRIVATE_UNDUMP_Error(&S, "corrupted chunk");
    if (LUA_Status183 != 0)
    {
      return LUA_Status183;
    }
  }
  ;
  *pResult = cl;
  return 0;
  return 0;
}

