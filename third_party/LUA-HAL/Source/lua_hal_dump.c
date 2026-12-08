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
  LUA_WriterTypeDef writer;
  void *data;
  size_t offset;
  int strip;
  int status;
  LUA_TableTypeDef *h;
  LUA_UnsignedTypeDef nstr;
} LUA_DumpStateTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpBlock(LUA_DumpStateTypeDef *D, const void *b, size_t size)
{
  if (D->status == 0)
  {
    {
      (void) 0;
      unsigned int LUA_Dispatch1 = D->L->VMDispatchEnabled;
      D->L->VMDispatchEnabled = 0;
      int LUA_Value2;
      LUA_StatusTypeDef LUA_Status3 = (*D->writer)(&LUA_Value2, D->L, b, size, D->data);
      D->L->VMDispatchEnabled = LUA_Dispatch1;
      if (LUA_Status3 != 0)
      {
        return LUA_Status3;
      }
      D->status = LUA_Value2;
      (void) 0;
      D->offset += size;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpAlign(LUA_DumpStateTypeDef *D, unsigned align)
{
  unsigned padding = align - ((unsigned int) (D->offset % align));
  if (padding < align)
  {
    {
      static LUA_IntegerTypeDef paddingContent = 0;
      (void) 0;
      LUA_StatusTypeDef LUA_Status4 = LUA_PRIVATE_DUMP_DumpBlock(D, &paddingContent, padding);
      if (LUA_Status4 != 0)
      {
        return LUA_Status4;
      }
    }
  }
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpByte(LUA_DumpStateTypeDef *D, int y)
{
  LUA_ByteTypeDef x = (LUA_ByteTypeDef) y;
  LUA_StatusTypeDef LUA_Status5 = LUA_PRIVATE_DUMP_DumpBlock(D, &x, 1 * (sizeof((&x)[0])));
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpVarint(LUA_DumpStateTypeDef *D, LUA_UnsignedTypeDef x)
{
  LUA_ByteTypeDef buff[(((int) ((sizeof(LUA_UnsignedTypeDef)) * CHAR_BIT)) + 6) / 7];
  unsigned n = 1;
  buff[((((int) ((sizeof(LUA_UnsignedTypeDef)) * CHAR_BIT)) + 6) / 7) - 1] = x & 0x7f;
  {
    while (1)
    {
      if (!((x >>= 7) != 0))
        break;
      buff[((((int) ((sizeof(LUA_UnsignedTypeDef)) * CHAR_BIT)) + 6) / 7) - (++n)] = (LUA_ByteTypeDef) ((x & 0x7f) | 0x80);
      LUA_Continue6:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status7 = LUA_PRIVATE_DUMP_DumpBlock(D, (buff + ((((int) ((sizeof(LUA_UnsignedTypeDef)) * CHAR_BIT)) + 6) / 7)) - n, n * (sizeof(((buff + ((((int) ((sizeof(LUA_UnsignedTypeDef)) * CHAR_BIT)) + 6) / 7)) - n)[0])));
  if (LUA_Status7 != 0)
  {
    return LUA_Status7;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpSize(LUA_DumpStateTypeDef *D, size_t sz)
{
  LUA_StatusTypeDef LUA_Status8 = LUA_PRIVATE_DUMP_DumpVarint(D, (LUA_UnsignedTypeDef) sz);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpInt(LUA_DumpStateTypeDef *D, int x)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status9 = LUA_PRIVATE_DUMP_DumpVarint(D, (unsigned int) x);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpNumber(LUA_DumpStateTypeDef *D, LUA_NumberTypeDef x)
{
  LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_DUMP_DumpBlock(D, &x, 1 * (sizeof((&x)[0])));
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpInteger(LUA_DumpStateTypeDef *D, LUA_IntegerTypeDef x)
{
  LUA_UnsignedTypeDef cx = (x >= 0) ? (2u * ((LUA_UnsignedTypeDef) x)) : ((2u * (~((LUA_UnsignedTypeDef) x))) + 1);
  LUA_StatusTypeDef LUA_Status11 = LUA_PRIVATE_DUMP_DumpVarint(D, cx);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpString(LUA_DumpStateTypeDef *D, LUA_TStringTypeDef *ts)
{
  if (ts == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status12 = LUA_PRIVATE_DUMP_DumpVarint(D, 0);
      if (LUA_Status12 != 0)
      {
        return LUA_Status12;
      }
      LUA_StatusTypeDef LUA_Status13 = LUA_PRIVATE_DUMP_DumpVarint(D, 0);
      if (LUA_Status13 != 0)
      {
        return LUA_Status13;
      }
    }
  }
  else
  {
    {
      LUA_TValueTypeDef idx;
      int tag = LUA_TABLE_GetStr(D->h, ts, &idx);
      if (!((tag & 0x0F) == 0))
      {
        {
          LUA_StatusTypeDef LUA_Status14 = LUA_PRIVATE_DUMP_DumpVarint(D, 0);
          if (LUA_Status14 != 0)
          {
            return LUA_Status14;
          }
          (void) 0;
          LUA_StatusTypeDef LUA_Status15 = LUA_PRIVATE_DUMP_DumpVarint(D, (LUA_UnsignedTypeDef) (&idx)->value_.i);
          if (LUA_Status15 != 0)
          {
            return LUA_Status15;
          }
        }
      }
      else
      {
        {
          LUA_TValueTypeDef key;
          LUA_TValueTypeDef value;
          size_t size;
          char *LUA_Value16;
          if (ts->shrlen >= 0)
          {
            (void) (size = (size_t) ts->shrlen);
            LUA_Value16 = (char *) (&ts->contents);
          }
          else
          {
            (void) (size = ts->u.lnglen);
            LUA_Value16 = ts->contents;
          }
          const char *s = LUA_Value16;
          LUA_StatusTypeDef LUA_Status17 = LUA_PRIVATE_DUMP_DumpSize(D, size + 1);
          if (LUA_Status17 != 0)
          {
            return LUA_Status17;
          }
          LUA_StatusTypeDef LUA_Status18 = LUA_PRIVATE_DUMP_DumpBlock(D, s, (size + 1) * (sizeof(s[0])));
          if (LUA_Status18 != 0)
          {
            return LUA_Status18;
          }
          D->nstr++;
          {
            LUA_TValueTypeDef *io = &key;
            LUA_TStringTypeDef *x_ = ts;
            (void) 0;
            io->value_.gc = (LUA_GCObjectTypeDef *) x_;
            io->tt_ = x_->tt | (1 << 6);
            (void) D->L;
            (void) 0;
          }
          ;
          {
            LUA_TValueTypeDef *io = &value;
            io->value_.i = (LUA_IntegerTypeDef) D->nstr;
            io->tt_ = 3 | (0 << 4);
          }
          ;
          LUA_StatusTypeDef LUA_Status19 = LUA_TABLE_Set(D->L, D->h, &key, &value);
          if (LUA_Status19 != 0)
          {
            return LUA_Status19;
          }
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpCode(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_DUMP_DumpInt(D, f->sizecode);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  LUA_StatusTypeDef LUA_Status21 = LUA_PRIVATE_DUMP_DumpAlign(D, sizeof(f->code[0]));
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status22 = LUA_PRIVATE_DUMP_DumpBlock(D, f->code, ((unsigned int) f->sizecode) * (sizeof(f->code[0])));
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpFunction(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f);
static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpConstants(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  int i;
  int n = f->sizek;
  LUA_StatusTypeDef LUA_Status23 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        const LUA_TValueTypeDef *o = &f->k[i];
        int tt = o->tt_ & 0x3F;
        LUA_StatusTypeDef LUA_Status25 = LUA_PRIVATE_DUMP_DumpByte(D, tt);
        if (LUA_Status25 != 0)
        {
          return LUA_Status25;
        }
        switch (tt)
        {
          {
            case 3 | (1 << 4):
              ;
              (void) 0;
              LUA_StatusTypeDef LUA_Status26 = LUA_PRIVATE_DUMP_DumpNumber(D, o->value_.n);
              if (LUA_Status26 != 0)
            {
              return LUA_Status26;
            }
              break;

            case 3 | (0 << 4):
              ;
              (void) 0;
              LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_DUMP_DumpInteger(D, o->value_.i);
              if (LUA_Status27 != 0)
            {
              return LUA_Status27;
            }
              break;

            case 4 | (0 << 4):
              ;

            case 4 | (1 << 4):
              ;
              (void) 0;
              (void) 0;
              LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_DUMP_DumpString(D, (LUA_TStringTypeDef *) o->value_.gc);
              if (LUA_Status28 != 0)
            {
              return LUA_Status28;
            }
              break;

            default:
              ;
              (void) 0;

          }
        }

      }
      LUA_Continue24:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpProtos(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  int i;
  int n = f->sizep;
  LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_StatusTypeDef LUA_Status31 = LUA_PRIVATE_DUMP_DumpFunction(D, f->p[i]);
      if (LUA_Status31 != 0)
      {
        return LUA_Status31;
      }
      LUA_Continue30:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpUpvalues(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  int i;
  int n = f->sizeupvalues;
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_StatusTypeDef LUA_Status34 = LUA_PRIVATE_DUMP_DumpByte(D, f->upvalues[i].instack);
        if (LUA_Status34 != 0)
        {
          return LUA_Status34;
        }
        LUA_StatusTypeDef LUA_Status35 = LUA_PRIVATE_DUMP_DumpByte(D, f->upvalues[i].idx);
        if (LUA_Status35 != 0)
        {
          return LUA_Status35;
        }
        LUA_StatusTypeDef LUA_Status36 = LUA_PRIVATE_DUMP_DumpByte(D, f->upvalues[i].kind);
        if (LUA_Status36 != 0)
        {
          return LUA_Status36;
        }
      }
      LUA_Continue33:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpDebug(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  int i;
  int n;
  n = (D->strip) ? (0) : (f->sizelineinfo);
  LUA_StatusTypeDef LUA_Status37 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  if (f->lineinfo != 0)
  {
    LUA_StatusTypeDef LUA_Status38 = LUA_PRIVATE_DUMP_DumpBlock(D, f->lineinfo, ((unsigned int) n) * (sizeof(f->lineinfo[0])));
    if (LUA_Status38 != 0)
    {
      return LUA_Status38;
    }
  }
  n = (D->strip) ? (0) : (f->sizeabslineinfo);
  LUA_StatusTypeDef LUA_Status39 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  if (n > 0)
  {
    {
      LUA_StatusTypeDef LUA_Status40 = LUA_PRIVATE_DUMP_DumpAlign(D, sizeof(int));
      if (LUA_Status40 != 0)
      {
        return LUA_Status40;
      }
      LUA_StatusTypeDef LUA_Status41 = LUA_PRIVATE_DUMP_DumpBlock(D, f->abslineinfo, ((unsigned int) n) * (sizeof(f->abslineinfo[0])));
      if (LUA_Status41 != 0)
      {
        return LUA_Status41;
      }
    }
  }
  n = (D->strip) ? (0) : (f->sizelocvars);
  LUA_StatusTypeDef LUA_Status42 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_DUMP_DumpString(D, f->locvars[i].varname);
        if (LUA_Status44 != 0)
        {
          return LUA_Status44;
        }
        LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_DUMP_DumpInt(D, f->locvars[i].startpc);
        if (LUA_Status45 != 0)
        {
          return LUA_Status45;
        }
        LUA_StatusTypeDef LUA_Status46 = LUA_PRIVATE_DUMP_DumpInt(D, f->locvars[i].endpc);
        if (LUA_Status46 != 0)
        {
          return LUA_Status46;
        }
      }
      LUA_Continue43:
      {
        i++;
      }

    }

  }
  n = (D->strip) ? (0) : (f->sizeupvalues);
  LUA_StatusTypeDef LUA_Status47 = LUA_PRIVATE_DUMP_DumpInt(D, n);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_StatusTypeDef LUA_Status49 = LUA_PRIVATE_DUMP_DumpString(D, f->upvalues[i].name);
      if (LUA_Status49 != 0)
      {
        return LUA_Status49;
      }
      LUA_Continue48:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpFunction(LUA_DumpStateTypeDef *D, const LUA_ProtoTypeDef *f)
{
  LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_DUMP_DumpInt(D, f->linedefined);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_DUMP_DumpInt(D, f->lastlinedefined);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_DUMP_DumpByte(D, f->numparams);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_DUMP_DumpByte(D, f->flag);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_DUMP_DumpByte(D, f->maxstacksize);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  LUA_StatusTypeDef LUA_Status55 = LUA_PRIVATE_DUMP_DumpCode(D, f);
  if (LUA_Status55 != 0)
  {
    return LUA_Status55;
  }
  LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_DUMP_DumpConstants(D, f);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  LUA_StatusTypeDef LUA_Status57 = LUA_PRIVATE_DUMP_DumpUpvalues(D, f);
  if (LUA_Status57 != 0)
  {
    return LUA_Status57;
  }
  LUA_StatusTypeDef LUA_Status58 = LUA_PRIVATE_DUMP_DumpProtos(D, f);
  if (LUA_Status58 != 0)
  {
    return LUA_Status58;
  }
  LUA_StatusTypeDef LUA_Status59 = LUA_PRIVATE_DUMP_DumpString(D, (D->strip) ? (0) : (f->source));
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  LUA_StatusTypeDef LUA_Status60 = LUA_PRIVATE_DUMP_DumpDebug(D, f);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_DUMP_DumpHeader(LUA_DumpStateTypeDef *D)
{
  LUA_StatusTypeDef LUA_Status61 = LUA_PRIVATE_DUMP_DumpBlock(D, "\x1bLua", (sizeof("\x1bLua")) - (sizeof(char)));
  if (LUA_Status61 != 0)
  {
    return LUA_Status61;
  }
  LUA_StatusTypeDef LUA_Status62 = LUA_PRIVATE_DUMP_DumpByte(D, (5 * 16) + 5);
  if (LUA_Status62 != 0)
  {
    return LUA_Status62;
  }
  LUA_StatusTypeDef LUA_Status63 = LUA_PRIVATE_DUMP_DumpByte(D, 0);
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  LUA_StatusTypeDef LUA_Status64 = LUA_PRIVATE_DUMP_DumpBlock(D, "\x19\x93\r\n\x1a\n", (sizeof("\x19\x93\r\n\x1a\n")) - (sizeof(char)));
  if (LUA_Status64 != 0)
  {
    return LUA_Status64;
  }
  {
    int i = -0x5678;
    LUA_StatusTypeDef LUA_Status65 = LUA_PRIVATE_DUMP_DumpByte(D, sizeof(int));
    if (LUA_Status65 != 0)
    {
      return LUA_Status65;
    }
    LUA_StatusTypeDef LUA_Status66 = LUA_PRIVATE_DUMP_DumpBlock(D, &i, 1 * (sizeof((&i)[0])));
    if (LUA_Status66 != 0)
    {
      return LUA_Status66;
    }
  }
  ;
  {
    LUA_InstructionTypeDef i = 0x12345678;
    LUA_StatusTypeDef LUA_Status67 = LUA_PRIVATE_DUMP_DumpByte(D, sizeof(LUA_InstructionTypeDef));
    if (LUA_Status67 != 0)
    {
      return LUA_Status67;
    }
    LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_DUMP_DumpBlock(D, &i, 1 * (sizeof((&i)[0])));
    if (LUA_Status68 != 0)
    {
      return LUA_Status68;
    }
  }
  ;
  {
    LUA_IntegerTypeDef i = -0x5678;
    LUA_StatusTypeDef LUA_Status69 = LUA_PRIVATE_DUMP_DumpByte(D, sizeof(LUA_IntegerTypeDef));
    if (LUA_Status69 != 0)
    {
      return LUA_Status69;
    }
    LUA_StatusTypeDef LUA_Status70 = LUA_PRIVATE_DUMP_DumpBlock(D, &i, 1 * (sizeof((&i)[0])));
    if (LUA_Status70 != 0)
    {
      return LUA_Status70;
    }
  }
  ;
  {
    LUA_NumberTypeDef i = (LUA_NumberTypeDef) (-370.5);
    LUA_StatusTypeDef LUA_Status71 = LUA_PRIVATE_DUMP_DumpByte(D, sizeof(LUA_NumberTypeDef));
    if (LUA_Status71 != 0)
    {
      return LUA_Status71;
    }
    LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_DUMP_DumpBlock(D, &i, 1 * (sizeof((&i)[0])));
    if (LUA_Status72 != 0)
    {
      return LUA_Status72;
    }
  }
  ;
  return 0;
}


LUA_StatusTypeDef LUA_CHUNK_Dump(int *pResult, LUA_StateTypeDef *L, const LUA_ProtoTypeDef *f, LUA_WriterTypeDef w, void *data, int strip)
{
  LUA_DumpStateTypeDef D;
  LUA_TableTypeDef *LUA_Value73;
  LUA_StatusTypeDef LUA_Status74 = LUA_TABLE_New(&LUA_Value73, L);
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  D.h = LUA_Value73;
  {
    LUA_TValueTypeDef *io = &L->top.p->val;
    LUA_TableTypeDef *x_ = D.h;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  L->top.p++;
  D.L = L;
  D.writer = w;
  D.offset = 0;
  D.data = data;
  D.strip = strip;
  D.status = 0;
  D.nstr = 0;
  LUA_StatusTypeDef LUA_Status75 = LUA_PRIVATE_DUMP_DumpHeader(&D);
  if (LUA_Status75 != 0)
  {
    return LUA_Status75;
  }
  LUA_StatusTypeDef LUA_Status76 = LUA_PRIVATE_DUMP_DumpByte(&D, f->sizeupvalues);
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_DUMP_DumpFunction(&D, f);
  if (LUA_Status77 != 0)
  {
    return LUA_Status77;
  }
  LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_DUMP_DumpBlock(&D, 0, 0);
  if (LUA_Status78 != 0)
  {
    return LUA_Status78;
  }
  *pResult = D.status;
  return 0;
  return 0;
}

