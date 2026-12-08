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
static const char * const luaX_tokens[] = {"and", "break", "do", "else", "elseif", "end", "false", "for", "function", "global", "goto", "if", "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while", "//", "..", "...", "==", ">=", "<=", "~=", "<<", ">>", "::", "<eof>", "<number>", "<integer>", "<name>", "<string>"};
static LUA_StatusTypeDef LUA_PRIVATE_LEX_Lexerror(LUA_LexStateTypeDef *ls, const char *msg, int token);
static LUA_StatusTypeDef LUA_PRIVATE_LEX_Save(LUA_LexStateTypeDef *ls, int c)
{
  LUA_MbufferTypeDef *b = ls->buff;
  if ((b->n + 1) > b->buffsize)
  {
    {
      size_t newsize = b->buffsize;
      ;
      if (newsize >= (((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) / 3) * 2))
      {
        LUA_StatusTypeDef LUA_Status1 = LUA_PRIVATE_LEX_Lexerror(ls, "lexical element too long", 0);
        if (LUA_Status1 != 0)
        {
          return LUA_Status1;
        }
      }
      newsize += newsize >> 1;
      void *LUA_Value2;
      LUA_StatusTypeDef LUA_Status3 = LUA_MEM_SafereAlloc(&LUA_Value2, ls->L, b->buffer, b->buffsize * (sizeof(char)), newsize * (sizeof(char)));
      if (LUA_Status3 != 0)
      {
        return LUA_Status3;
      }
      b->buffer = (char *) LUA_Value2;
      b->buffsize = newsize;
    }
  }
  b->buffer[b->n++] = (char) c;
  return 0;
}


LUA_StatusTypeDef LUA_LEX_Init(LUA_StateTypeDef *L)
{
  int i;
  LUA_TStringTypeDef *LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_STRING_NewLstr(&LUA_Value4, L, "_ENV", ((sizeof("_ENV")) / (sizeof(char))) - 1);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  LUA_TStringTypeDef *e = LUA_Value4;
  (void) 0;
  LUA_GC_Fix(L, (LUA_GCObjectTypeDef *) e);
  {
    i = 0;
    while (1)
    {
      if (!(i < ((int) ((TK_WHILE - (255 + 1)) + 1))))
        break;
      {
        LUA_TStringTypeDef *LUA_Value7;
        LUA_StatusTypeDef LUA_Status8 = LUA_STRING_New(&LUA_Value7, L, luaX_tokens[i]);
        if (LUA_Status8 != 0)
        {
          return LUA_Status8;
        }
        LUA_TStringTypeDef *ts = LUA_Value7;
        (void) 0;
        LUA_GC_Fix(L, (LUA_GCObjectTypeDef *) ts);
        ts->extra = (LUA_ByteTypeDef) (i + 1);
      }
      LUA_Continue6:
      {
        i++;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_ToKen2str(const char **pResult, LUA_LexStateTypeDef *ls, int token)
{
  if (token < (255 + 1))
  {
    {
      if (luai_ctype_[token + 1] & (1 << 2))
      {
        const char *LUA_Value9;
        LUA_StatusTypeDef LUA_Status10 = LUA_OBJECT_PushFstring(&LUA_Value9, ls->L, "'%c'", token);
        if (LUA_Status10 != 0)
        {
          return LUA_Status10;
        }
        *pResult = LUA_Value9;
        return 0;
      }
      else
      {
        const char *LUA_Value11;
        LUA_StatusTypeDef LUA_Status12 = LUA_OBJECT_PushFstring(&LUA_Value11, ls->L, "'<\\%d>'", token);
        if (LUA_Status12 != 0)
        {
          return LUA_Status12;
        }
        *pResult = LUA_Value11;
        return 0;
      }
    }
  }
  else
  {
    {
      const char *s = luaX_tokens[token - (255 + 1)];
      if (token < TK_EOS)
      {
        const char *LUA_Value13;
        LUA_StatusTypeDef LUA_Status14 = LUA_OBJECT_PushFstring(&LUA_Value13, ls->L, "'%s'", s);
        if (LUA_Status14 != 0)
        {
          return LUA_Status14;
        }
        *pResult = LUA_Value13;
        return 0;
      }
      else
      {
        *pResult = s;
        return 0;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_TxtToken(const char **pResult, LUA_LexStateTypeDef *ls, int token)
{
  switch (token)
  {
    {
      case TK_NAME:
        ;

      case TK_STRING:
        ;

      case TK_FLT:
        ;

      case TK_INT:
        ;
        LUA_StatusTypeDef LUA_Status15 = LUA_PRIVATE_LEX_Save(ls, '\0');
        if (LUA_Status15 != 0)
      {
        return LUA_Status15;
      }
        const char *LUA_Value16;
        LUA_StatusTypeDef LUA_Status17 = LUA_OBJECT_PushFstring(&LUA_Value16, ls->L, "'%s'", ls->buff->buffer);
        if (LUA_Status17 != 0)
      {
        return LUA_Status17;
      }
        *pResult = LUA_Value16;
        return 0;

      default:
        ;
        const char *LUA_Value18;
        LUA_StatusTypeDef LUA_Status19 = LUA_LEX_ToKen2str(&LUA_Value18, ls, token);
        if (LUA_Status19 != 0)
      {
        return LUA_Status19;
      }
        *pResult = LUA_Value18;
        return 0;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Lexerror(LUA_LexStateTypeDef *ls, const char *msg, int token)
{
  const char *LUA_Value20;
  LUA_StatusTypeDef LUA_Status21 = LUA_DEBUG_AddInfo(&LUA_Value20, ls->L, msg, ls->source, ls->linenumber);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  msg = LUA_Value20;
  if (token)
  {
    const char *LUA_Value22;
    LUA_StatusTypeDef LUA_Status23 = LUA_PRIVATE_LEX_TxtToken(&LUA_Value22, ls, token);
    if (LUA_Status23 != 0)
    {
      return LUA_Status23;
    }
    const char *LUA_Value24;
    LUA_StatusTypeDef LUA_Status25 = LUA_OBJECT_PushFstring(&LUA_Value24, ls->L, "%s near %s", msg, LUA_Value22);
    if (LUA_Status25 != 0)
    {
      return LUA_Status25;
    }
    LUA_Value24;
  }
  LUA_StatusTypeDef LUA_Status26 = LUA_DO_RaiseStatus(ls->L, 3);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_SyntaxError(LUA_LexStateTypeDef *ls, const char *msg)
{
  LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_LEX_Lexerror(ls, msg, ls->t.token);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Anchorstr(LUA_TStringTypeDef **pResult, LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *ts)
{
  LUA_StateTypeDef *L = ls->L;
  LUA_TValueTypeDef oldts;
  int tag = LUA_TABLE_GetStr(ls->h, ts, &oldts);
  if (!((tag & 0x0F) == 0))
  {
    (void) 0;
    (void) 0;
    *pResult = (LUA_TStringTypeDef *) (&oldts)->value_.gc;
    return 0;
  }
  else
  {
    {
      LUA_TValueTypeDef *stv = &(L->top.p++)->val;
      {
        LUA_TValueTypeDef *io = stv;
        LUA_TStringTypeDef *x_ = ts;
        (void) 0;
        io->value_.gc = (LUA_GCObjectTypeDef *) x_;
        io->tt_ = x_->tt | (1 << 6);
        (void) L;
        (void) 0;
      }
      ;
      LUA_StatusTypeDef LUA_Status28 = LUA_TABLE_Set(L, ls->h, stv, stv);
      if (LUA_Status28 != 0)
      {
        return LUA_Status28;
      }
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
      L->top.p--;
      *pResult = ts;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_NewString(LUA_TStringTypeDef **pResult, LUA_LexStateTypeDef *ls, const char *str, size_t l)
{
  LUA_TStringTypeDef *LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_STRING_NewLstr(&LUA_Value30, ls->L, str, l);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  LUA_TStringTypeDef *LUA_Value32;
  LUA_StatusTypeDef LUA_Status33 = LUA_PRIVATE_LEX_Anchorstr(&LUA_Value32, ls, LUA_Value30);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  *pResult = LUA_Value32;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Inclinenumber(LUA_LexStateTypeDef *ls)
{
  int old = ls->current;
  (void) 0;
  int LUA_Value36;
  if ((ls->z->n--) > 0)
  {
    LUA_Value36 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value34;
    LUA_StatusTypeDef LUA_Status35 = LUA_ZIO_Fill(&LUA_Value34, ls->z);
    if (LUA_Status35 != 0)
    {
      return LUA_Status35;
    }
    LUA_Value36 = LUA_Value34;
  }
  ls->current = LUA_Value36;
  if (((ls->current == '\n') || (ls->current == '\r')) && (ls->current != old))
  {
    int LUA_Value39;
    if ((ls->z->n--) > 0)
    {
      LUA_Value39 = (unsigned char) (*(ls->z->p++));
    }
    else
    {
      int LUA_Value37;
      LUA_StatusTypeDef LUA_Status38 = LUA_ZIO_Fill(&LUA_Value37, ls->z);
      if (LUA_Status38 != 0)
      {
        return LUA_Status38;
      }
      LUA_Value39 = LUA_Value37;
    }
    ls->current = LUA_Value39;
  }
  if ((++ls->linenumber) >= 2147483647)
  {
    LUA_StatusTypeDef LUA_Status40 = LUA_PRIVATE_LEX_Lexerror(ls, "chunk has too many lines", 0);
    if (LUA_Status40 != 0)
    {
      return LUA_Status40;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_SetInput(LUA_StateTypeDef *L, LUA_LexStateTypeDef *ls, LUA_ZIOTypeDef *z, LUA_TStringTypeDef *source, int firstchar)
{
  ls->t.token = 0;
  ls->L = L;
  ls->current = firstchar;
  ls->lookahead.token = TK_EOS;
  ls->z = z;
  ls->fs = 0;
  ls->linenumber = 1;
  ls->lastline = 1;
  ls->source = source;
  LUA_TStringTypeDef *LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_STRING_NewLstr(&LUA_Value41, L, "_ENV", ((sizeof("_ENV")) / (sizeof(char))) - 1);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  ls->envn = LUA_Value41;
  LUA_TStringTypeDef *LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_STRING_NewLstr(&LUA_Value43, L, "break", ((sizeof("break")) / (sizeof(char))) - 1);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  ls->brkn = LUA_Value43;
  LUA_TStringTypeDef *LUA_Value45;
  LUA_StatusTypeDef LUA_Status46 = LUA_STRING_NewLstr(&LUA_Value45, L, "global", ((sizeof("global")) / (sizeof(char))) - 1);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  ls->glbn = LUA_Value45;
  ls->glbn->extra = 0;
  void *LUA_Value47;
  LUA_StatusTypeDef LUA_Status48 = LUA_MEM_SafereAlloc(&LUA_Value47, ls->L, ls->buff->buffer, ls->buff->buffsize * (sizeof(char)), 32 * (sizeof(char)));
  if (LUA_Status48 != 0)
  {
    return LUA_Status48;
  }
  ls->buff->buffer = (char *) LUA_Value47;
  ls->buff->buffsize = 32;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Check_next1(int *pResult, LUA_LexStateTypeDef *ls, int c)
{
  if (ls->current == c)
  {
    {
      int LUA_Value51;
      if ((ls->z->n--) > 0)
      {
        LUA_Value51 = (unsigned char) (*(ls->z->p++));
      }
      else
      {
        int LUA_Value49;
        LUA_StatusTypeDef LUA_Status50 = LUA_ZIO_Fill(&LUA_Value49, ls->z);
        if (LUA_Status50 != 0)
        {
          return LUA_Status50;
        }
        LUA_Value51 = LUA_Value49;
      }
      ls->current = LUA_Value51;
      *pResult = 1;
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


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Check_next2(int *pResult, LUA_LexStateTypeDef *ls, const char *set)
{
  (void) 0;
  if ((ls->current == set[0]) || (ls->current == set[1]))
  {
    {
      LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_LEX_Save(ls, ls->current);
      if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
      0;
      int LUA_Value55;
      if ((ls->z->n--) > 0)
      {
        LUA_Value55 = (unsigned char) (*(ls->z->p++));
      }
      else
      {
        int LUA_Value53;
        LUA_StatusTypeDef LUA_Status54 = LUA_ZIO_Fill(&LUA_Value53, ls->z);
        if (LUA_Status54 != 0)
        {
          return LUA_Status54;
        }
        LUA_Value55 = LUA_Value53;
      }
      ls->current = LUA_Value55;
      *pResult = 1;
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


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Read_numeral(int *pResult, LUA_LexStateTypeDef *ls, LUA_SemInfoTypeDef *seminfo)
{
  LUA_TValueTypeDef obj;
  const char *expo = "Ee";
  int first = ls->current;
  (void) 0;
  LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  0;
  int LUA_Value59;
  if ((ls->z->n--) > 0)
  {
    LUA_Value59 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value57;
    LUA_StatusTypeDef LUA_Status58 = LUA_ZIO_Fill(&LUA_Value57, ls->z);
    if (LUA_Status58 != 0)
    {
      return LUA_Status58;
    }
    LUA_Value59 = LUA_Value57;
  }
  ls->current = LUA_Value59;
  int LUA_Value62 = !(!(first == '0'));
  if (LUA_Value62)
  {
    int LUA_Value60;
    LUA_StatusTypeDef LUA_Status61 = LUA_PRIVATE_LEX_Check_next2(&LUA_Value60, ls, "xX");
    if (LUA_Status61 != 0)
    {
      return LUA_Status61;
    }
    LUA_Value62 = !(!LUA_Value60);
  }
  if (LUA_Value62)
  {
    expo = "Pp";
  }
  {
    while (1)
    {
      if (!1)
        break;
      {
        int LUA_Value64;
        LUA_StatusTypeDef LUA_Status65 = LUA_PRIVATE_LEX_Check_next2(&LUA_Value64, ls, expo);
        if (LUA_Status65 != 0)
        {
          return LUA_Status65;
        }
        if (LUA_Value64)
        {
          int LUA_Value66;
          LUA_StatusTypeDef LUA_Status67 = LUA_PRIVATE_LEX_Check_next2(&LUA_Value66, ls, "-+");
          if (LUA_Status67 != 0)
          {
            return LUA_Status67;
          }
          LUA_Value66;
        }
        else
        {
          if ((luai_ctype_[ls->current + 1] & (1 << 4)) || (ls->current == '.'))
          {
            LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_LEX_Save(ls, ls->current);
            if (LUA_Status68 != 0)
            {
              return LUA_Status68;
            }
            0;
            int LUA_Value71;
            if ((ls->z->n--) > 0)
            {
              LUA_Value71 = (unsigned char) (*(ls->z->p++));
            }
            else
            {
              int LUA_Value69;
              LUA_StatusTypeDef LUA_Status70 = LUA_ZIO_Fill(&LUA_Value69, ls->z);
              if (LUA_Status70 != 0)
              {
                return LUA_Status70;
              }
              LUA_Value71 = LUA_Value69;
            }
            ls->current = LUA_Value71;
          }
          else
          {
            break;
          }
        }
      }
      LUA_Continue63:
      {
        ;
      }

    }

  }
  if (luai_ctype_[ls->current + 1] & (1 << 0))
  {
    LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_LEX_Save(ls, ls->current);
    if (LUA_Status72 != 0)
    {
      return LUA_Status72;
    }
    0;
    int LUA_Value75;
    if ((ls->z->n--) > 0)
    {
      LUA_Value75 = (unsigned char) (*(ls->z->p++));
    }
    else
    {
      int LUA_Value73;
      LUA_StatusTypeDef LUA_Status74 = LUA_ZIO_Fill(&LUA_Value73, ls->z);
      if (LUA_Status74 != 0)
      {
        return LUA_Status74;
      }
      LUA_Value75 = LUA_Value73;
    }
    ls->current = LUA_Value75;
  }
  LUA_StatusTypeDef LUA_Status76 = LUA_PRIVATE_LEX_Save(ls, '\0');
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  if (LUA_OBJECT_Str2Num(ls->buff->buffer, &obj) == 0)
  {
    LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_LEX_Lexerror(ls, "malformed number", TK_FLT);
    if (LUA_Status77 != 0)
    {
      return LUA_Status77;
    }
  }
  if ((&obj)->tt_ == (3 | (0 << 4)))
  {
    {
      (void) 0;
      seminfo->i = (&obj)->value_.i;
      *pResult = TK_INT;
      return 0;
    }
  }
  else
  {
    {
      (void) 0;
      (void) 0;
      seminfo->r = (&obj)->value_.n;
      *pResult = TK_FLT;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Skip_sep(size_t *pResult, LUA_LexStateTypeDef *ls)
{
  size_t count = 0;
  int s = ls->current;
  (void) 0;
  LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status78 != 0)
  {
    return LUA_Status78;
  }
  0;
  int LUA_Value81;
  if ((ls->z->n--) > 0)
  {
    LUA_Value81 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value79;
    LUA_StatusTypeDef LUA_Status80 = LUA_ZIO_Fill(&LUA_Value79, ls->z);
    if (LUA_Status80 != 0)
    {
      return LUA_Status80;
    }
    LUA_Value81 = LUA_Value79;
  }
  ls->current = LUA_Value81;
  {
    while (1)
    {
      if (!(ls->current == '='))
        break;
      {
        LUA_StatusTypeDef LUA_Status83 = LUA_PRIVATE_LEX_Save(ls, ls->current);
        if (LUA_Status83 != 0)
        {
          return LUA_Status83;
        }
        0;
        int LUA_Value86;
        if ((ls->z->n--) > 0)
        {
          LUA_Value86 = (unsigned char) (*(ls->z->p++));
        }
        else
        {
          int LUA_Value84;
          LUA_StatusTypeDef LUA_Status85 = LUA_ZIO_Fill(&LUA_Value84, ls->z);
          if (LUA_Status85 != 0)
          {
            return LUA_Status85;
          }
          LUA_Value86 = LUA_Value84;
        }
        ls->current = LUA_Value86;
        count++;
      }
      LUA_Continue82:
      {
        ;
      }

    }

  }
  *pResult = (ls->current == s) ? (count + 2) : ((count == 0) ? (1) : (0));
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Read_long_string(LUA_LexStateTypeDef *ls, LUA_SemInfoTypeDef *seminfo, size_t sep)
{
  int line = ls->linenumber;
  LUA_StatusTypeDef LUA_Status87 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  0;
  int LUA_Value90;
  if ((ls->z->n--) > 0)
  {
    LUA_Value90 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value88;
    LUA_StatusTypeDef LUA_Status89 = LUA_ZIO_Fill(&LUA_Value88, ls->z);
    if (LUA_Status89 != 0)
    {
      return LUA_Status89;
    }
    LUA_Value90 = LUA_Value88;
  }
  ls->current = LUA_Value90;
  if ((ls->current == '\n') || (ls->current == '\r'))
  {
    LUA_StatusTypeDef LUA_Status91 = LUA_PRIVATE_LEX_Inclinenumber(ls);
    if (LUA_Status91 != 0)
    {
      return LUA_Status91;
    }
  }
  {
    while (1)
    {
      if (!1)
        break;
      {
        switch (ls->current)
        {
          {
            case -1:
              ;
            {
              const char *what = (seminfo) ? ("string") : ("comment");
              const char *LUA_Value93;
              LUA_StatusTypeDef LUA_Status94 = LUA_OBJECT_PushFstring(&LUA_Value93, ls->L, "unfinished long %s (starting at line %d)", what, line);
              if (LUA_Status94 != 0)
              {
                return LUA_Status94;
              }
              const char *msg = LUA_Value93;
              LUA_StatusTypeDef LUA_Status95 = LUA_PRIVATE_LEX_Lexerror(ls, msg, TK_EOS);
              if (LUA_Status95 != 0)
              {
                return LUA_Status95;
              }
              break;
            }

            case ']':
              ;
            {
              size_t LUA_Value96;
              LUA_StatusTypeDef LUA_Status97 = LUA_PRIVATE_LEX_Skip_sep(&LUA_Value96, ls);
              if (LUA_Status97 != 0)
              {
                return LUA_Status97;
              }
              if (LUA_Value96 == sep)
              {
                {
                  LUA_StatusTypeDef LUA_Status98 = LUA_PRIVATE_LEX_Save(ls, ls->current);
                  if (LUA_Status98 != 0)
                  {
                    return LUA_Status98;
                  }
                  0;
                  int LUA_Value101;
                  if ((ls->z->n--) > 0)
                  {
                    LUA_Value101 = (unsigned char) (*(ls->z->p++));
                  }
                  else
                  {
                    int LUA_Value99;
                    LUA_StatusTypeDef LUA_Status100 = LUA_ZIO_Fill(&LUA_Value99, ls->z);
                    if (LUA_Status100 != 0)
                    {
                      return LUA_Status100;
                    }
                    LUA_Value101 = LUA_Value99;
                  }
                  ls->current = LUA_Value101;
                  goto endloop;
                }
              }
              break;
            }

            case '\n':
              ;

            case '\r':
              ;
            {
              LUA_StatusTypeDef LUA_Status102 = LUA_PRIVATE_LEX_Save(ls, '\n');
              if (LUA_Status102 != 0)
              {
                return LUA_Status102;
              }
              LUA_StatusTypeDef LUA_Status103 = LUA_PRIVATE_LEX_Inclinenumber(ls);
              if (LUA_Status103 != 0)
              {
                return LUA_Status103;
              }
              if (!seminfo)
              {
                ls->buff->n = 0;
              }
              break;
            }

            default:
              ;
            {
              if (seminfo)
              {
                LUA_StatusTypeDef LUA_Status104 = LUA_PRIVATE_LEX_Save(ls, ls->current);
                if (LUA_Status104 != 0)
                {
                  return LUA_Status104;
                }
                0;
                int LUA_Value107;
                if ((ls->z->n--) > 0)
                {
                  LUA_Value107 = (unsigned char) (*(ls->z->p++));
                }
                else
                {
                  int LUA_Value105;
                  LUA_StatusTypeDef LUA_Status106 = LUA_ZIO_Fill(&LUA_Value105, ls->z);
                  if (LUA_Status106 != 0)
                  {
                    return LUA_Status106;
                  }
                  LUA_Value107 = LUA_Value105;
                }
                ls->current = LUA_Value107;
              }
              else
              {
                int LUA_Value110;
                if ((ls->z->n--) > 0)
                {
                  LUA_Value110 = (unsigned char) (*(ls->z->p++));
                }
                else
                {
                  int LUA_Value108;
                  LUA_StatusTypeDef LUA_Status109 = LUA_ZIO_Fill(&LUA_Value108, ls->z);
                  if (LUA_Status109 != 0)
                  {
                    return LUA_Status109;
                  }
                  LUA_Value110 = LUA_Value108;
                }
                ls->current = LUA_Value110;
              }
            }

          }
        }

      }
      LUA_Continue92:
      {
        ;
      }

    }

  }
  endloop:
  {
    if (seminfo)
    {
      LUA_TStringTypeDef *LUA_Value111;
      LUA_StatusTypeDef LUA_Status112 = LUA_LEX_NewString(&LUA_Value111, ls, ls->buff->buffer + sep, ls->buff->n - (2 * sep));
      if (LUA_Status112 != 0)
      {
        return LUA_Status112;
      }
      seminfo->ts = LUA_Value111;
    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Esccheck(LUA_LexStateTypeDef *ls, int c, const char *msg)
{
  if (!c)
  {
    {
      if (ls->current != (-1))
      {
        LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_LEX_Save(ls, ls->current);
        if (LUA_Status113 != 0)
        {
          return LUA_Status113;
        }
        0;
        int LUA_Value116;
        if ((ls->z->n--) > 0)
        {
          LUA_Value116 = (unsigned char) (*(ls->z->p++));
        }
        else
        {
          int LUA_Value114;
          LUA_StatusTypeDef LUA_Status115 = LUA_ZIO_Fill(&LUA_Value114, ls->z);
          if (LUA_Status115 != 0)
          {
            return LUA_Status115;
          }
          LUA_Value116 = LUA_Value114;
        }
        ls->current = LUA_Value116;
      }
      LUA_StatusTypeDef LUA_Status117 = LUA_PRIVATE_LEX_Lexerror(ls, msg, TK_STRING);
      if (LUA_Status117 != 0)
      {
        return LUA_Status117;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Gethexa(int *pResult, LUA_LexStateTypeDef *ls)
{
  LUA_StatusTypeDef LUA_Status118 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  0;
  int LUA_Value121;
  if ((ls->z->n--) > 0)
  {
    LUA_Value121 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value119;
    LUA_StatusTypeDef LUA_Status120 = LUA_ZIO_Fill(&LUA_Value119, ls->z);
    if (LUA_Status120 != 0)
    {
      return LUA_Status120;
    }
    LUA_Value121 = LUA_Value119;
  }
  ls->current = LUA_Value121;
  LUA_StatusTypeDef LUA_Status122 = LUA_PRIVATE_LEX_Esccheck(ls, luai_ctype_[ls->current + 1] & (1 << 4), "hexadecimal digit expected");
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  *pResult = LUA_OBJECT_HexaValue(ls->current);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Readhexaesc(int *pResult, LUA_LexStateTypeDef *ls)
{
  int LUA_Value123;
  LUA_StatusTypeDef LUA_Status124 = LUA_PRIVATE_LEX_Gethexa(&LUA_Value123, ls);
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  int r = LUA_Value123;
  int LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_PRIVATE_LEX_Gethexa(&LUA_Value125, ls);
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  r = (r << 4) + LUA_Value125;
  ls->buff->n -= (size_t) 2;
  *pResult = r;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Readutf8esc(LUA_UInt32TypeDef *pResult, LUA_LexStateTypeDef *ls)
{
  LUA_UInt32TypeDef r;
  int i = 4;
  LUA_StatusTypeDef LUA_Status127 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status127 != 0)
  {
    return LUA_Status127;
  }
  0;
  int LUA_Value130;
  if ((ls->z->n--) > 0)
  {
    LUA_Value130 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value128;
    LUA_StatusTypeDef LUA_Status129 = LUA_ZIO_Fill(&LUA_Value128, ls->z);
    if (LUA_Status129 != 0)
    {
      return LUA_Status129;
    }
    LUA_Value130 = LUA_Value128;
  }
  ls->current = LUA_Value130;
  LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_LEX_Esccheck(ls, ls->current == '{', "missing '{'");
  if (LUA_Status131 != 0)
  {
    return LUA_Status131;
  }
  int LUA_Value132;
  LUA_StatusTypeDef LUA_Status133 = LUA_PRIVATE_LEX_Gethexa(&LUA_Value132, ls);
  if (LUA_Status133 != 0)
  {
    return LUA_Status133;
  }
  r = (unsigned int) LUA_Value132;
  {
    while (1)
    {
      LUA_StatusTypeDef LUA_Status136 = LUA_PRIVATE_LEX_Save(ls, ls->current);
      if (LUA_Status136 != 0)
      {
        return LUA_Status136;
      }
      0;
      int LUA_Value139;
      if ((ls->z->n--) > 0)
      {
        LUA_Value139 = (unsigned char) (*(ls->z->p++));
      }
      else
      {
        int LUA_Value137;
        LUA_StatusTypeDef LUA_Status138 = LUA_ZIO_Fill(&LUA_Value137, ls->z);
        if (LUA_Status138 != 0)
        {
          return LUA_Status138;
        }
        LUA_Value139 = LUA_Value137;
      }
      (void) (ls->current = LUA_Value139);
      if (!(luai_ctype_[ls->current + 1] & (1 << 4)))
        break;
      {
        i++;
        LUA_StatusTypeDef LUA_Status135 = LUA_PRIVATE_LEX_Esccheck(ls, r <= (0x7FFFFFFFu >> 4), "UTF-8 value too large");
        if (LUA_Status135 != 0)
        {
          return LUA_Status135;
        }
        r = (r << 4) + LUA_OBJECT_HexaValue(ls->current);
      }
      LUA_Continue134:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status140 = LUA_PRIVATE_LEX_Esccheck(ls, ls->current == '}', "missing '}'");
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  int LUA_Value143;
  if ((ls->z->n--) > 0)
  {
    LUA_Value143 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value141;
    LUA_StatusTypeDef LUA_Status142 = LUA_ZIO_Fill(&LUA_Value141, ls->z);
    if (LUA_Status142 != 0)
    {
      return LUA_Status142;
    }
    LUA_Value143 = LUA_Value141;
  }
  ls->current = LUA_Value143;
  ls->buff->n -= (size_t) i;
  *pResult = r;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Utf8esc(LUA_LexStateTypeDef *ls)
{
  char buff[8];
  LUA_UInt32TypeDef LUA_Value144;
  LUA_StatusTypeDef LUA_Status145 = LUA_PRIVATE_LEX_Readutf8esc(&LUA_Value144, ls);
  if (LUA_Status145 != 0)
  {
    return LUA_Status145;
  }
  int n = LUA_OBJECT_Utf8esc(buff, LUA_Value144);
  {
    while (1)
    {
      if (!(n > 0))
        break;
      LUA_StatusTypeDef LUA_Status147 = LUA_PRIVATE_LEX_Save(ls, buff[8 - n]);
      if (LUA_Status147 != 0)
      {
        return LUA_Status147;
      }
      LUA_Continue146:
      {
        n--;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Readdecesc(int *pResult, LUA_LexStateTypeDef *ls)
{
  int i;
  int r = 0;
  {
    i = 0;
    while (1)
    {
      if (!((i < 3) && (luai_ctype_[ls->current + 1] & (1 << 1))))
        break;
      {
        r = ((10 * r) + ls->current) - '0';
        LUA_StatusTypeDef LUA_Status149 = LUA_PRIVATE_LEX_Save(ls, ls->current);
        if (LUA_Status149 != 0)
        {
          return LUA_Status149;
        }
        0;
        int LUA_Value152;
        if ((ls->z->n--) > 0)
        {
          LUA_Value152 = (unsigned char) (*(ls->z->p++));
        }
        else
        {
          int LUA_Value150;
          LUA_StatusTypeDef LUA_Status151 = LUA_ZIO_Fill(&LUA_Value150, ls->z);
          if (LUA_Status151 != 0)
          {
            return LUA_Status151;
          }
          LUA_Value152 = LUA_Value150;
        }
        ls->current = LUA_Value152;
      }
      LUA_Continue148:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status153 = LUA_PRIVATE_LEX_Esccheck(ls, r <= 255, "decimal escape too large");
  if (LUA_Status153 != 0)
  {
    return LUA_Status153;
  }
  ls->buff->n -= (size_t) i;
  *pResult = r;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Read_string(LUA_LexStateTypeDef *ls, int del, LUA_SemInfoTypeDef *seminfo)
{
  LUA_StatusTypeDef LUA_Status154 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  0;
  int LUA_Value157;
  if ((ls->z->n--) > 0)
  {
    LUA_Value157 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value155;
    LUA_StatusTypeDef LUA_Status156 = LUA_ZIO_Fill(&LUA_Value155, ls->z);
    if (LUA_Status156 != 0)
    {
      return LUA_Status156;
    }
    LUA_Value157 = LUA_Value155;
  }
  ls->current = LUA_Value157;
  {
    while (1)
    {
      if (!(ls->current != del))
        break;
      {
        switch (ls->current)
        {
          {
            case -1:
              ;
              LUA_StatusTypeDef LUA_Status159 = LUA_PRIVATE_LEX_Lexerror(ls, "unfinished string", TK_EOS);
              if (LUA_Status159 != 0)
            {
              return LUA_Status159;
            }
              break;

            case '\n':
              ;

            case '\r':
              ;
              LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_LEX_Lexerror(ls, "unfinished string", TK_STRING);
              if (LUA_Status160 != 0)
            {
              return LUA_Status160;
            }
              break;

            case '\\':
              ;
            {
              int c;
              LUA_StatusTypeDef LUA_Status161 = LUA_PRIVATE_LEX_Save(ls, ls->current);
              if (LUA_Status161 != 0)
              {
                return LUA_Status161;
              }
              0;
              int LUA_Value164;
              if ((ls->z->n--) > 0)
              {
                LUA_Value164 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value162;
                LUA_StatusTypeDef LUA_Status163 = LUA_ZIO_Fill(&LUA_Value162, ls->z);
                if (LUA_Status163 != 0)
                {
                  return LUA_Status163;
                }
                LUA_Value164 = LUA_Value162;
              }
              ls->current = LUA_Value164;
              switch (ls->current)
              {
                {
                  case 'a':
                    ;
                    c = '\a';
                    goto read_save;

                  case 'b':
                    ;
                    c = '\b';
                    goto read_save;

                  case 'f':
                    ;
                    c = '\f';
                    goto read_save;

                  case 'n':
                    ;
                    c = '\n';
                    goto read_save;

                  case 'r':
                    ;
                    c = '\r';
                    goto read_save;

                  case 't':
                    ;
                    c = '\t';
                    goto read_save;

                  case 'v':
                    ;
                    c = '\v';
                    goto read_save;

                  case 'x':
                    ;
                    int LUA_Value165;
                    LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_LEX_Readhexaesc(&LUA_Value165, ls);
                    if (LUA_Status166 != 0)
                  {
                    return LUA_Status166;
                  }
                    c = LUA_Value165;
                    goto read_save;

                  case 'u':
                    ;
                    LUA_StatusTypeDef LUA_Status167 = LUA_PRIVATE_LEX_Utf8esc(ls);
                    if (LUA_Status167 != 0)
                  {
                    return LUA_Status167;
                  }
                    goto no_save;

                  case '\n':
                    ;

                  case '\r':
                    ;
                    LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_LEX_Inclinenumber(ls);
                    if (LUA_Status168 != 0)
                  {
                    return LUA_Status168;
                  }
                    c = '\n';
                    goto only_save;

                  case '\\':
                    ;

                  case '\"':
                    ;

                  case '\'':
                    ;
                    c = ls->current;
                    goto read_save;

                  case -1:
                    ;
                    goto no_save;

                  case 'z':
                    ;
                  {
                    ls->buff->n -= (size_t) 1;
                    int LUA_Value171;
                    if ((ls->z->n--) > 0)
                    {
                      LUA_Value171 = (unsigned char) (*(ls->z->p++));
                    }
                    else
                    {
                      int LUA_Value169;
                      LUA_StatusTypeDef LUA_Status170 = LUA_ZIO_Fill(&LUA_Value169, ls->z);
                      if (LUA_Status170 != 0)
                      {
                        return LUA_Status170;
                      }
                      LUA_Value171 = LUA_Value169;
                    }
                    ls->current = LUA_Value171;
                    {
                      while (1)
                      {
                        if (!(luai_ctype_[ls->current + 1] & (1 << 3)))
                          break;
                        {
                          if ((ls->current == '\n') || (ls->current == '\r'))
                          {
                            LUA_StatusTypeDef LUA_Status173 = LUA_PRIVATE_LEX_Inclinenumber(ls);
                            if (LUA_Status173 != 0)
                            {
                              return LUA_Status173;
                            }
                          }
                          else
                          {
                            int LUA_Value176;
                            if ((ls->z->n--) > 0)
                            {
                              LUA_Value176 = (unsigned char) (*(ls->z->p++));
                            }
                            else
                            {
                              int LUA_Value174;
                              LUA_StatusTypeDef LUA_Status175 = LUA_ZIO_Fill(&LUA_Value174, ls->z);
                              if (LUA_Status175 != 0)
                              {
                                return LUA_Status175;
                              }
                              LUA_Value176 = LUA_Value174;
                            }
                            ls->current = LUA_Value176;
                          }
                        }
                        LUA_Continue172:
                        {
                          ;
                        }

                      }

                    }
                    goto no_save;
                  }

                  default:
                    ;
                  {
                    LUA_StatusTypeDef LUA_Status177 = LUA_PRIVATE_LEX_Esccheck(ls, luai_ctype_[ls->current + 1] & (1 << 1), "invalid escape sequence");
                    if (LUA_Status177 != 0)
                    {
                      return LUA_Status177;
                    }
                    int LUA_Value178;
                    LUA_StatusTypeDef LUA_Status179 = LUA_PRIVATE_LEX_Readdecesc(&LUA_Value178, ls);
                    if (LUA_Status179 != 0)
                    {
                      return LUA_Status179;
                    }
                    c = LUA_Value178;
                    goto only_save;
                  }

                }
              }

              read_save:
              {
                int LUA_Value182;
                if ((ls->z->n--) > 0)
                {
                  LUA_Value182 = (unsigned char) (*(ls->z->p++));
                }
                else
                {
                  int LUA_Value180;
                  LUA_StatusTypeDef LUA_Status181 = LUA_ZIO_Fill(&LUA_Value180, ls->z);
                  if (LUA_Status181 != 0)
                  {
                    return LUA_Status181;
                  }
                  LUA_Value182 = LUA_Value180;
                }
                ls->current = LUA_Value182;
              }

              only_save:
              {
                ls->buff->n -= (size_t) 1;
              }

              LUA_StatusTypeDef LUA_Status183 = LUA_PRIVATE_LEX_Save(ls, c);
              if (LUA_Status183 != 0)
              {
                return LUA_Status183;
              }
              no_save:
              {
                break;
              }

            }

            default:
              ;
              LUA_StatusTypeDef LUA_Status184 = LUA_PRIVATE_LEX_Save(ls, ls->current);
              if (LUA_Status184 != 0)
            {
              return LUA_Status184;
            }
              0;
              int LUA_Value187;
              if ((ls->z->n--) > 0)
            {
              LUA_Value187 = (unsigned char) (*(ls->z->p++));
            }
            else
            {
              int LUA_Value185;
              LUA_StatusTypeDef LUA_Status186 = LUA_ZIO_Fill(&LUA_Value185, ls->z);
              if (LUA_Status186 != 0)
              {
                return LUA_Status186;
              }
              LUA_Value187 = LUA_Value185;
            }
              ls->current = LUA_Value187;

          }
        }

      }
      LUA_Continue158:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status188 = LUA_PRIVATE_LEX_Save(ls, ls->current);
  if (LUA_Status188 != 0)
  {
    return LUA_Status188;
  }
  0;
  int LUA_Value191;
  if ((ls->z->n--) > 0)
  {
    LUA_Value191 = (unsigned char) (*(ls->z->p++));
  }
  else
  {
    int LUA_Value189;
    LUA_StatusTypeDef LUA_Status190 = LUA_ZIO_Fill(&LUA_Value189, ls->z);
    if (LUA_Status190 != 0)
    {
      return LUA_Status190;
    }
    LUA_Value191 = LUA_Value189;
  }
  ls->current = LUA_Value191;
  LUA_TStringTypeDef *LUA_Value192;
  LUA_StatusTypeDef LUA_Status193 = LUA_LEX_NewString(&LUA_Value192, ls, ls->buff->buffer + 1, ls->buff->n - 2);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  seminfo->ts = LUA_Value192;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_LEX_Llex(int *pResult, LUA_LexStateTypeDef *ls, LUA_SemInfoTypeDef *seminfo)
{
  ls->buff->n = 0;
  {
    while (1)
    {
      if (!1)
        break;
      {
        switch (ls->current)
        {
          {
            case '\n':
              ;

            case '\r':
              ;
            {
              LUA_StatusTypeDef LUA_Status195 = LUA_PRIVATE_LEX_Inclinenumber(ls);
              if (LUA_Status195 != 0)
              {
                return LUA_Status195;
              }
              break;
            }

            case ' ':
              ;

            case '\f':
              ;

            case '\t':
              ;

            case '\v':
              ;
            {
              int LUA_Value198;
              if ((ls->z->n--) > 0)
              {
                LUA_Value198 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value196;
                LUA_StatusTypeDef LUA_Status197 = LUA_ZIO_Fill(&LUA_Value196, ls->z);
                if (LUA_Status197 != 0)
                {
                  return LUA_Status197;
                }
                LUA_Value198 = LUA_Value196;
              }
              ls->current = LUA_Value198;
              break;
            }

            case '-':
              ;
            {
              int LUA_Value201;
              if ((ls->z->n--) > 0)
              {
                LUA_Value201 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value199;
                LUA_StatusTypeDef LUA_Status200 = LUA_ZIO_Fill(&LUA_Value199, ls->z);
                if (LUA_Status200 != 0)
                {
                  return LUA_Status200;
                }
                LUA_Value201 = LUA_Value199;
              }
              ls->current = LUA_Value201;
              if (ls->current != '-')
              {
                *pResult = '-';
                return 0;
              }
              int LUA_Value204;
              if ((ls->z->n--) > 0)
              {
                LUA_Value204 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value202;
                LUA_StatusTypeDef LUA_Status203 = LUA_ZIO_Fill(&LUA_Value202, ls->z);
                if (LUA_Status203 != 0)
                {
                  return LUA_Status203;
                }
                LUA_Value204 = LUA_Value202;
              }
              ls->current = LUA_Value204;
              if (ls->current == '[')
              {
                {
                  size_t LUA_Value205;
                  LUA_StatusTypeDef LUA_Status206 = LUA_PRIVATE_LEX_Skip_sep(&LUA_Value205, ls);
                  if (LUA_Status206 != 0)
                  {
                    return LUA_Status206;
                  }
                  size_t sep = LUA_Value205;
                  ls->buff->n = 0;
                  if (sep >= 2)
                  {
                    {
                      LUA_StatusTypeDef LUA_Status207 = LUA_PRIVATE_LEX_Read_long_string(ls, 0, sep);
                      if (LUA_Status207 != 0)
                      {
                        return LUA_Status207;
                      }
                      ls->buff->n = 0;
                      break;
                    }
                  }
                }
              }
              {
                while (1)
                {
                  if (!((!((ls->current == '\n') || (ls->current == '\r'))) && (ls->current != (-1))))
                    break;
                  int LUA_Value211;
                  if ((ls->z->n--) > 0)
                  {
                    LUA_Value211 = (unsigned char) (*(ls->z->p++));
                  }
                  else
                  {
                    int LUA_Value209;
                    LUA_StatusTypeDef LUA_Status210 = LUA_ZIO_Fill(&LUA_Value209, ls->z);
                    if (LUA_Status210 != 0)
                    {
                      return LUA_Status210;
                    }
                    LUA_Value211 = LUA_Value209;
                  }
                  ls->current = LUA_Value211;
                  LUA_Continue208:
                  {
                    ;
                  }

                }

              }
              break;
            }

            case '[':
              ;
            {
              size_t LUA_Value212;
              LUA_StatusTypeDef LUA_Status213 = LUA_PRIVATE_LEX_Skip_sep(&LUA_Value212, ls);
              if (LUA_Status213 != 0)
              {
                return LUA_Status213;
              }
              size_t sep = LUA_Value212;
              if (sep >= 2)
              {
                {
                  LUA_StatusTypeDef LUA_Status214 = LUA_PRIVATE_LEX_Read_long_string(ls, seminfo, sep);
                  if (LUA_Status214 != 0)
                  {
                    return LUA_Status214;
                  }
                  *pResult = TK_STRING;
                  return 0;
                }
              }
              else
              {
                if (sep == 0)
                {
                  LUA_StatusTypeDef LUA_Status215 = LUA_PRIVATE_LEX_Lexerror(ls, "invalid long string delimiter", TK_STRING);
                  if (LUA_Status215 != 0)
                  {
                    return LUA_Status215;
                  }
                }
              }
              *pResult = '[';
              return 0;
            }

            case '=':
              ;
            {
              int LUA_Value218;
              if ((ls->z->n--) > 0)
              {
                LUA_Value218 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value216;
                LUA_StatusTypeDef LUA_Status217 = LUA_ZIO_Fill(&LUA_Value216, ls->z);
                if (LUA_Status217 != 0)
                {
                  return LUA_Status217;
                }
                LUA_Value218 = LUA_Value216;
              }
              ls->current = LUA_Value218;
              int LUA_Value219;
              LUA_StatusTypeDef LUA_Status220 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value219, ls, '=');
              if (LUA_Status220 != 0)
              {
                return LUA_Status220;
              }
              if (LUA_Value219)
              {
                *pResult = TK_EQ;
                return 0;
              }
              else
              {
                *pResult = '=';
                return 0;
              }
            }

            case '<':
              ;
            {
              int LUA_Value223;
              if ((ls->z->n--) > 0)
              {
                LUA_Value223 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value221;
                LUA_StatusTypeDef LUA_Status222 = LUA_ZIO_Fill(&LUA_Value221, ls->z);
                if (LUA_Status222 != 0)
                {
                  return LUA_Status222;
                }
                LUA_Value223 = LUA_Value221;
              }
              ls->current = LUA_Value223;
              int LUA_Value224;
              LUA_StatusTypeDef LUA_Status225 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value224, ls, '=');
              if (LUA_Status225 != 0)
              {
                return LUA_Status225;
              }
              if (LUA_Value224)
              {
                *pResult = TK_LE;
                return 0;
              }
              else
              {
                int LUA_Value226;
                LUA_StatusTypeDef LUA_Status227 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value226, ls, '<');
                if (LUA_Status227 != 0)
                {
                  return LUA_Status227;
                }
                if (LUA_Value226)
                {
                  *pResult = TK_SHL;
                  return 0;
                }
                else
                {
                  *pResult = '<';
                  return 0;
                }
              }
            }

            case '>':
              ;
            {
              int LUA_Value230;
              if ((ls->z->n--) > 0)
              {
                LUA_Value230 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value228;
                LUA_StatusTypeDef LUA_Status229 = LUA_ZIO_Fill(&LUA_Value228, ls->z);
                if (LUA_Status229 != 0)
                {
                  return LUA_Status229;
                }
                LUA_Value230 = LUA_Value228;
              }
              ls->current = LUA_Value230;
              int LUA_Value231;
              LUA_StatusTypeDef LUA_Status232 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value231, ls, '=');
              if (LUA_Status232 != 0)
              {
                return LUA_Status232;
              }
              if (LUA_Value231)
              {
                *pResult = TK_GE;
                return 0;
              }
              else
              {
                int LUA_Value233;
                LUA_StatusTypeDef LUA_Status234 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value233, ls, '>');
                if (LUA_Status234 != 0)
                {
                  return LUA_Status234;
                }
                if (LUA_Value233)
                {
                  *pResult = TK_SHR;
                  return 0;
                }
                else
                {
                  *pResult = '>';
                  return 0;
                }
              }
            }

            case '/':
              ;
            {
              int LUA_Value237;
              if ((ls->z->n--) > 0)
              {
                LUA_Value237 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value235;
                LUA_StatusTypeDef LUA_Status236 = LUA_ZIO_Fill(&LUA_Value235, ls->z);
                if (LUA_Status236 != 0)
                {
                  return LUA_Status236;
                }
                LUA_Value237 = LUA_Value235;
              }
              ls->current = LUA_Value237;
              int LUA_Value238;
              LUA_StatusTypeDef LUA_Status239 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value238, ls, '/');
              if (LUA_Status239 != 0)
              {
                return LUA_Status239;
              }
              if (LUA_Value238)
              {
                *pResult = TK_IDIV;
                return 0;
              }
              else
              {
                *pResult = '/';
                return 0;
              }
            }

            case '~':
              ;
            {
              int LUA_Value242;
              if ((ls->z->n--) > 0)
              {
                LUA_Value242 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value240;
                LUA_StatusTypeDef LUA_Status241 = LUA_ZIO_Fill(&LUA_Value240, ls->z);
                if (LUA_Status241 != 0)
                {
                  return LUA_Status241;
                }
                LUA_Value242 = LUA_Value240;
              }
              ls->current = LUA_Value242;
              int LUA_Value243;
              LUA_StatusTypeDef LUA_Status244 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value243, ls, '=');
              if (LUA_Status244 != 0)
              {
                return LUA_Status244;
              }
              if (LUA_Value243)
              {
                *pResult = TK_NE;
                return 0;
              }
              else
              {
                *pResult = '~';
                return 0;
              }
            }

            case ':':
              ;
            {
              int LUA_Value247;
              if ((ls->z->n--) > 0)
              {
                LUA_Value247 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value245;
                LUA_StatusTypeDef LUA_Status246 = LUA_ZIO_Fill(&LUA_Value245, ls->z);
                if (LUA_Status246 != 0)
                {
                  return LUA_Status246;
                }
                LUA_Value247 = LUA_Value245;
              }
              ls->current = LUA_Value247;
              int LUA_Value248;
              LUA_StatusTypeDef LUA_Status249 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value248, ls, ':');
              if (LUA_Status249 != 0)
              {
                return LUA_Status249;
              }
              if (LUA_Value248)
              {
                *pResult = TK_DBCOLON;
                return 0;
              }
              else
              {
                *pResult = ':';
                return 0;
              }
            }

            case '"':
              ;

            case '\'':
              ;
            {
              LUA_StatusTypeDef LUA_Status250 = LUA_PRIVATE_LEX_Read_string(ls, ls->current, seminfo);
              if (LUA_Status250 != 0)
              {
                return LUA_Status250;
              }
              *pResult = TK_STRING;
              return 0;
            }

            case '.':
              ;
            {
              LUA_StatusTypeDef LUA_Status251 = LUA_PRIVATE_LEX_Save(ls, ls->current);
              if (LUA_Status251 != 0)
              {
                return LUA_Status251;
              }
              0;
              int LUA_Value254;
              if ((ls->z->n--) > 0)
              {
                LUA_Value254 = (unsigned char) (*(ls->z->p++));
              }
              else
              {
                int LUA_Value252;
                LUA_StatusTypeDef LUA_Status253 = LUA_ZIO_Fill(&LUA_Value252, ls->z);
                if (LUA_Status253 != 0)
                {
                  return LUA_Status253;
                }
                LUA_Value254 = LUA_Value252;
              }
              ls->current = LUA_Value254;
              int LUA_Value255;
              LUA_StatusTypeDef LUA_Status256 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value255, ls, '.');
              if (LUA_Status256 != 0)
              {
                return LUA_Status256;
              }
              if (LUA_Value255)
              {
                {
                  int LUA_Value257;
                  LUA_StatusTypeDef LUA_Status258 = LUA_PRIVATE_LEX_Check_next1(&LUA_Value257, ls, '.');
                  if (LUA_Status258 != 0)
                  {
                    return LUA_Status258;
                  }
                  if (LUA_Value257)
                  {
                    *pResult = TK_DOTS;
                    return 0;
                  }
                  else
                  {
                    *pResult = TK_CONCAT;
                    return 0;
                  }
                }
              }
              else
              {
                if (!(luai_ctype_[ls->current + 1] & (1 << 1)))
                {
                  *pResult = '.';
                  return 0;
                }
                else
                {
                  int LUA_Value259;
                  LUA_StatusTypeDef LUA_Status260 = LUA_PRIVATE_LEX_Read_numeral(&LUA_Value259, ls, seminfo);
                  if (LUA_Status260 != 0)
                  {
                    return LUA_Status260;
                  }
                  *pResult = LUA_Value259;
                  return 0;
                }
              }
            }

            case '0':
              ;

            case '1':
              ;

            case '2':
              ;

            case '3':
              ;

            case '4':
              ;

            case '5':
              ;

            case '6':
              ;

            case '7':
              ;

            case '8':
              ;

            case '9':
              ;
            {
              int LUA_Value261;
              LUA_StatusTypeDef LUA_Status262 = LUA_PRIVATE_LEX_Read_numeral(&LUA_Value261, ls, seminfo);
              if (LUA_Status262 != 0)
              {
                return LUA_Status262;
              }
              *pResult = LUA_Value261;
              return 0;
            }

            case -1:
              ;
            {
              *pResult = TK_EOS;
              return 0;
            }

            default:
              ;
            {
              if (luai_ctype_[ls->current + 1] & (1 << 0))
              {
                {
                  LUA_TStringTypeDef *ts;
                  while (1)
                  {
                    {
                      LUA_StatusTypeDef LUA_Status264 = LUA_PRIVATE_LEX_Save(ls, ls->current);
                      if (LUA_Status264 != 0)
                      {
                        return LUA_Status264;
                      }
                      0;
                      int LUA_Value267;
                      if ((ls->z->n--) > 0)
                      {
                        LUA_Value267 = (unsigned char) (*(ls->z->p++));
                      }
                      else
                      {
                        int LUA_Value265;
                        LUA_StatusTypeDef LUA_Status266 = LUA_ZIO_Fill(&LUA_Value265, ls->z);
                        if (LUA_Status266 != 0)
                        {
                          return LUA_Status266;
                        }
                        LUA_Value267 = LUA_Value265;
                      }
                      ls->current = LUA_Value267;
                    }
                    LUA_Continue263:
                    {
                      if (!(luai_ctype_[ls->current + 1] & ((1 << 0) | (1 << 1))))
                        break;
                    }

                  }

                  LUA_TStringTypeDef *LUA_Value268;
                  LUA_StatusTypeDef LUA_Status269 = LUA_STRING_NewLstr(&LUA_Value268, ls->L, ls->buff->buffer, ls->buff->n);
                  if (LUA_Status269 != 0)
                  {
                    return LUA_Status269;
                  }
                  ts = LUA_Value268;
                  if ((ts->shrlen >= 0) && (ts->extra > 0))
                  {
                    *pResult = (ts->extra - 1) + (255 + 1);
                    return 0;
                  }
                  else
                  {
                    {
                      LUA_TStringTypeDef *LUA_Value270;
                      LUA_StatusTypeDef LUA_Status271 = LUA_PRIVATE_LEX_Anchorstr(&LUA_Value270, ls, ts);
                      if (LUA_Status271 != 0)
                      {
                        return LUA_Status271;
                      }
                      seminfo->ts = LUA_Value270;
                      *pResult = TK_NAME;
                      return 0;
                    }
                  }
                }
              }
              else
              {
                {
                  int c = ls->current;
                  int LUA_Value274;
                  if ((ls->z->n--) > 0)
                  {
                    LUA_Value274 = (unsigned char) (*(ls->z->p++));
                  }
                  else
                  {
                    int LUA_Value272;
                    LUA_StatusTypeDef LUA_Status273 = LUA_ZIO_Fill(&LUA_Value272, ls->z);
                    if (LUA_Status273 != 0)
                    {
                      return LUA_Status273;
                    }
                    LUA_Value274 = LUA_Value272;
                  }
                  ls->current = LUA_Value274;
                  *pResult = c;
                  return 0;
                }
              }
            }

          }
        }

      }
      LUA_Continue194:
      {
        ;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_Next(LUA_LexStateTypeDef *ls)
{
  ls->lastline = ls->linenumber;
  if (ls->lookahead.token != TK_EOS)
  {
    {
      ls->t = ls->lookahead;
      ls->lookahead.token = TK_EOS;
    }
  }
  else
  {
    int LUA_Value275;
    LUA_StatusTypeDef LUA_Status276 = LUA_PRIVATE_LEX_Llex(&LUA_Value275, ls, &ls->t.seminfo);
    if (LUA_Status276 != 0)
    {
      return LUA_Status276;
    }
    ls->t.token = LUA_Value275;
  }
  return 0;
}


LUA_StatusTypeDef LUA_LEX_Lookahead(int *pResult, LUA_LexStateTypeDef *ls)
{
  (void) 0;
  int LUA_Value277;
  LUA_StatusTypeDef LUA_Status278 = LUA_PRIVATE_LEX_Llex(&LUA_Value277, ls, &ls->lookahead.seminfo);
  if (LUA_Status278 != 0)
  {
    return LUA_Status278;
  }
  ls->lookahead.token = LUA_Value277;
  *pResult = ls->lookahead.token;
  return 0;
  return 0;
}

