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
typedef struct LUA_BlockCntTypeDef
{
  struct LUA_BlockCntTypeDef *previous;
  int firstlabel;
  int firstgoto;
  short nactvar;
  LUA_ByteTypeDef upval;
  LUA_ByteTypeDef isloop;
  LUA_ByteTypeDef insidetbc;
} LUA_BlockCntTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Statement(LUA_LexStateTypeDef *ls);
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Expr(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v);
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Error_expected(LUA_LexStateTypeDef *ls, int token)
{
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_LEX_ToKen2str(&LUA_Value1, ls, token);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  const char *LUA_Value3;
  LUA_StatusTypeDef LUA_Status4 = LUA_OBJECT_PushFstring(&LUA_Value3, ls->L, "%s expected", LUA_Value1);
  if (LUA_Status4 != 0)
  {
    return LUA_Status4;
  }
  LUA_StatusTypeDef LUA_Status5 = LUA_LEX_SyntaxError(ls, LUA_Value3);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Errorlimit(LUA_FuncStateTypeDef *fs, int limit, const char *what)
{
  LUA_StateTypeDef *L = fs->ls->L;
  const char *msg;
  int line = fs->f->linedefined;
  const char *LUA_Value8;
  if (line == 0)
  {
    LUA_Value8 = "main function";
  }
  else
  {
    const char *LUA_Value6;
    LUA_StatusTypeDef LUA_Status7 = LUA_OBJECT_PushFstring(&LUA_Value6, L, "function at line %d", line);
    if (LUA_Status7 != 0)
    {
      return LUA_Status7;
    }
    LUA_Value8 = LUA_Value6;
  }
  const char *where = LUA_Value8;
  const char *LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_OBJECT_PushFstring(&LUA_Value9, L, "too many %s (limit is %d) in %s", what, limit, where);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  msg = LUA_Value9;
  LUA_StatusTypeDef LUA_Status11 = LUA_LEX_SyntaxError(fs->ls, msg);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  return 0;
}


LUA_StatusTypeDef LUA_PARSE_CheckLimit(LUA_FuncStateTypeDef *fs, int v, int l, const char *what)
{
  if (__builtin_expect((v > l) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_PRIVATE_PARSER_Errorlimit(fs, l, what);
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Testnext(int *pResult, LUA_LexStateTypeDef *ls, int c)
{
  if (ls->t.token == c)
  {
    {
      LUA_StatusTypeDef LUA_Status13 = LUA_LEX_Next(ls);
      if (LUA_Status13 != 0)
      {
        return LUA_Status13;
      }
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


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Check(LUA_LexStateTypeDef *ls, int c)
{
  if (ls->t.token != c)
  {
    LUA_StatusTypeDef LUA_Status14 = LUA_PRIVATE_PARSER_Error_expected(ls, c);
    if (LUA_Status14 != 0)
    {
      return LUA_Status14;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Checknext(LUA_LexStateTypeDef *ls, int c)
{
  LUA_StatusTypeDef LUA_Status15 = LUA_PRIVATE_PARSER_Check(ls, c);
  if (LUA_Status15 != 0)
  {
    return LUA_Status15;
  }
  LUA_StatusTypeDef LUA_Status16 = LUA_LEX_Next(ls);
  if (LUA_Status16 != 0)
  {
    return LUA_Status16;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Check_match(LUA_LexStateTypeDef *ls, int what, int who, int where)
{
  int LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value17, ls, what);
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  if (__builtin_expect((!LUA_Value17) != 0, 0))
  {
    {
      if (where == ls->linenumber)
      {
        LUA_StatusTypeDef LUA_Status19 = LUA_PRIVATE_PARSER_Error_expected(ls, what);
        if (LUA_Status19 != 0)
        {
          return LUA_Status19;
        }
      }
      else
      {
        {
          const char *LUA_Value20;
          LUA_StatusTypeDef LUA_Status21 = LUA_LEX_ToKen2str(&LUA_Value20, ls, what);
          if (LUA_Status21 != 0)
          {
            return LUA_Status21;
          }
          const char *LUA_Value22;
          LUA_StatusTypeDef LUA_Status23 = LUA_LEX_ToKen2str(&LUA_Value22, ls, who);
          if (LUA_Status23 != 0)
          {
            return LUA_Status23;
          }
          const char *LUA_Value24;
          LUA_StatusTypeDef LUA_Status25 = LUA_OBJECT_PushFstring(&LUA_Value24, ls->L, "%s expected (to close %s at line %d)", LUA_Value20, LUA_Value22, where);
          if (LUA_Status25 != 0)
          {
            return LUA_Status25;
          }
          LUA_StatusTypeDef LUA_Status26 = LUA_LEX_SyntaxError(ls, LUA_Value24);
          if (LUA_Status26 != 0)
          {
            return LUA_Status26;
          }
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Str_checkname(LUA_TStringTypeDef **pResult, LUA_LexStateTypeDef *ls)
{
  LUA_TStringTypeDef *ts;
  LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_PARSER_Check(ls, TK_NAME);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  ts = ls->t.seminfo.ts;
  LUA_StatusTypeDef LUA_Status28 = LUA_LEX_Next(ls);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  *pResult = ts;
  return 0;
  return 0;
}


static void LUA_PRIVATE_PARSER_Init_exp(LUA_ExpdescTypeDef *e, LUA_ExpkindTypeDef k, int i)
{
  e->f = (e->t = -1);
  e->k = k;
  e->u.info = i;
}


static void LUA_PRIVATE_PARSER_Codestring(LUA_ExpdescTypeDef *e, LUA_TStringTypeDef *s)
{
  e->f = (e->t = -1);
  e->k = VKSTR;
  e->u.strval = s;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Codename(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *e)
{
  LUA_TStringTypeDef *LUA_Value29;
  LUA_StatusTypeDef LUA_Status30 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value29, ls);
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  LUA_PRIVATE_PARSER_Codestring(e, LUA_Value29);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Registerlocalvar(short *pResult, LUA_LexStateTypeDef *ls, LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *varname)
{
  LUA_ProtoTypeDef *f = fs->f;
  int oldsize = f->sizelocvars;
  void *LUA_Value31;
  LUA_StatusTypeDef LUA_Status32 = LUA_MEM_Growaux(&LUA_Value31, ls->L, f->locvars, fs->ndebugvars, &f->sizelocvars, sizeof(LUA_LocVarTypeDef), (((size_t) 32767) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_LocVarTypeDef)))) ? (32767) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_LocVarTypeDef)))), "local variables");
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  f->locvars = (LUA_LocVarTypeDef *) LUA_Value31;
  {
    while (1)
    {
      if (!(oldsize < f->sizelocvars))
        break;
      f->locvars[oldsize++].varname = 0;
      LUA_Continue33:
      {
        ;
      }

    }

  }
  f->locvars[fs->ndebugvars].varname = varname;
  f->locvars[fs->ndebugvars].startpc = fs->pc;
  if ((f->marked & (1 << 5)) && (varname->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status34 = LUA_GC_Barrier(ls->L, (LUA_GCObjectTypeDef *) f, (LUA_GCObjectTypeDef *) varname);
    if (LUA_Status34 != 0)
    {
      return LUA_Status34;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  *pResult = fs->ndebugvars++;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_New_varkind(int *pResult, LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name, LUA_ByteTypeDef kind)
{
  LUA_StateTypeDef *L = ls->L;
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_DyndataTypeDef *dyd = ls->dyd;
  LUA_VardescTypeDef *var;
  void *LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_MEM_Growaux(&LUA_Value35, L, dyd->actvar.arr, dyd->actvar.n + 1, &dyd->actvar.size, sizeof(LUA_VardescTypeDef), (((size_t) 32767) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_VardescTypeDef)))) ? (32767) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_VardescTypeDef)))), "variable declarations");
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  dyd->actvar.arr = (LUA_VardescTypeDef *) LUA_Value35;
  var = &dyd->actvar.arr[dyd->actvar.n++];
  var->vd.kind = kind;
  var->vd.name = name;
  *pResult = (dyd->actvar.n - 1) - fs->firstlocal;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_New_localvar(int *pResult, LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name)
{
  int LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value37, ls, name, 0);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  *pResult = LUA_Value37;
  return 0;
  return 0;
}


static LUA_VardescTypeDef *LUA_PRIVATE_PARSER_Getlocalvardesc(LUA_FuncStateTypeDef *fs, int vidx)
{
  return &fs->ls->dyd->actvar.arr[fs->firstlocal + vidx];
}


static LUA_ByteTypeDef LUA_PRIVATE_PARSER_Reglevel(LUA_FuncStateTypeDef *fs, int nvar)
{
  {
    while (1)
    {
      if (!((nvar--) > 0))
        break;
      {
        LUA_VardescTypeDef *vd = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, nvar);
        if (vd->vd.kind <= 3)
        {
          return (LUA_ByteTypeDef) (vd->vd.ridx + 1);
        }
      }
      LUA_Continue39:
      {
        ;
      }

    }

  }
  return 0;
}


LUA_ByteTypeDef LUA_PARSE_NvarStack(LUA_FuncStateTypeDef *fs)
{
  return LUA_PRIVATE_PARSER_Reglevel(fs, fs->nactvar);
}


static LUA_LocVarTypeDef *LUA_PRIVATE_PARSER_Localdebuginfo(LUA_FuncStateTypeDef *fs, int vidx)
{
  LUA_VardescTypeDef *vd = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, vidx);
  if (!(vd->vd.kind <= 3))
  {
    return 0;
  }
  else
  {
    {
      int idx = vd->vd.pidx;
      (void) 0;
      return &fs->f->locvars[idx];
    }
  }
}


static void LUA_PRIVATE_PARSER_Init_var(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int vidx)
{
  e->f = (e->t = -1);
  e->k = VLOCAL;
  e->u.var.vidx = (short) vidx;
  e->u.var.ridx = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, vidx)->vd.ridx;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Check_readonly(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *e)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_TStringTypeDef *varname = 0;
  switch (e->k)
  {
    {
      case VCONST:
        ;
      {
        varname = ls->dyd->actvar.arr[e->u.info].vd.name;
        break;
      }

      case VLOCAL:
        ;

      case VVARGVAR:
        ;
      {
        LUA_VardescTypeDef *vardesc = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, e->u.var.vidx);
        if (vardesc->vd.kind != 0)
        {
          varname = vardesc->vd.name;
        }
        break;
      }

      case VUPVAL:
        ;
      {
        LUA_UpvaldescTypeDef *up = &fs->f->upvalues[e->u.info];
        if (up->kind != 0)
        {
          varname = up->name;
        }
        break;
      }

      case VVARGIND:
        ;
      {
        fs->f->flag |= 2;
        e->k = VINDEXED;
      }

      case VINDEXUP:
        ;

      case VINDEXSTR:
        ;

      case VINDEXED:
        ;
      {
        if (e->u.ind.ro)
        {
          (void) 0;
          (void) 0;
          varname = (LUA_TStringTypeDef *) (&fs->f->k[e->u.ind.keystr])->value_.gc;
        }
        break;
      }

      default:
        ;
        (void) 0;
        return 0;

    }
  }

  if (varname)
  {
    LUA_StatusTypeDef LUA_Status40 = LUA_CODE_SemError(ls, "attempt to assign to const variable '%s'", (varname->shrlen >= 0) ? ((char *) (&varname->contents)) : (varname->contents));
    if (LUA_Status40 != 0)
    {
      return LUA_Status40;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Adjustlocalvars(LUA_LexStateTypeDef *ls, int nvars)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int LUA_PRIVATE_PARSER_Reglevel = LUA_PARSE_NvarStack(fs);
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < nvars))
        break;
      {
        int vidx = fs->nactvar++;
        LUA_VardescTypeDef *var = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, vidx);
        var->vd.ridx = (LUA_ByteTypeDef) (LUA_PRIVATE_PARSER_Reglevel++);
        short LUA_Value42;
        LUA_StatusTypeDef LUA_Status43 = LUA_PRIVATE_PARSER_Registerlocalvar(&LUA_Value42, ls, fs, var->vd.name);
        if (LUA_Status43 != 0)
        {
          return LUA_Status43;
        }
        var->vd.pidx = LUA_Value42;
        LUA_StatusTypeDef LUA_Status44 = LUA_PARSE_CheckLimit(fs, LUA_PRIVATE_PARSER_Reglevel, 200, "local variables");
        if (LUA_Status44 != 0)
        {
          return LUA_Status44;
        }
      }
      LUA_Continue41:
      {
        i++;
      }

    }

  }
  return 0;
}


static void LUA_PRIVATE_PARSER_Removevars(LUA_FuncStateTypeDef *fs, int tolevel)
{
  fs->ls->dyd->actvar.n -= fs->nactvar - tolevel;
  {
    while (1)
    {
      if (!(fs->nactvar > tolevel))
        break;
      {
        LUA_LocVarTypeDef *var = LUA_PRIVATE_PARSER_Localdebuginfo(fs, --fs->nactvar);
        if (var)
        {
          var->endpc = fs->pc;
        }
      }
      LUA_Continue45:
      {
        ;
      }

    }

  }
}


static int LUA_PRIVATE_PARSER_Searchupvalue(LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *name)
{
  int i;
  LUA_UpvaldescTypeDef *up = fs->f->upvalues;
  {
    i = 0;
    while (1)
    {
      if (!(i < fs->nups))
        break;
      {
        if (up[i].name == name)
        {
          return i;
        }
      }
      LUA_Continue46:
      {
        i++;
      }

    }

  }
  return -1;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Allocupvalue(LUA_UpvaldescTypeDef **pResult, LUA_FuncStateTypeDef *fs)
{
  LUA_ProtoTypeDef *f = fs->f;
  int oldsize = f->sizeupvalues;
  LUA_StatusTypeDef LUA_Status47 = LUA_PARSE_CheckLimit(fs, fs->nups + 1, 255, "upvalues");
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  void *LUA_Value48;
  LUA_StatusTypeDef LUA_Status49 = LUA_MEM_Growaux(&LUA_Value48, fs->ls->L, f->upvalues, fs->nups, &f->sizeupvalues, sizeof(LUA_UpvaldescTypeDef), (((size_t) 255) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_UpvaldescTypeDef)))) ? (255) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_UpvaldescTypeDef)))), "upvalues");
  if (LUA_Status49 != 0)
  {
    return LUA_Status49;
  }
  f->upvalues = (LUA_UpvaldescTypeDef *) LUA_Value48;
  {
    while (1)
    {
      if (!(oldsize < f->sizeupvalues))
        break;
      f->upvalues[oldsize++].name = 0;
      LUA_Continue50:
      {
        ;
      }

    }

  }
  *pResult = &f->upvalues[fs->nups++];
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Newupvalue(int *pResult, LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *name, LUA_ExpdescTypeDef *v)
{
  LUA_UpvaldescTypeDef *LUA_Value51;
  LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_PARSER_Allocupvalue(&LUA_Value51, fs);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  LUA_UpvaldescTypeDef *up = LUA_Value51;
  LUA_FuncStateTypeDef *prev = fs->prev;
  if (v->k == VLOCAL)
  {
    {
      up->instack = 1;
      up->idx = v->u.var.ridx;
      up->kind = LUA_PRIVATE_PARSER_Getlocalvardesc(prev, v->u.var.vidx)->vd.kind;
      (void) 0;
    }
  }
  else
  {
    {
      up->instack = 0;
      up->idx = (LUA_ByteTypeDef) v->u.info;
      up->kind = prev->f->upvalues[v->u.info].kind;
      (void) 0;
    }
  }
  up->name = name;
  if ((fs->f->marked & (1 << 5)) && (name->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status53 = LUA_GC_Barrier(fs->ls->L, (LUA_GCObjectTypeDef *) fs->f, (LUA_GCObjectTypeDef *) name);
    if (LUA_Status53 != 0)
    {
      return LUA_Status53;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  *pResult = fs->nups - 1;
  return 0;
  return 0;
}


static int LUA_PRIVATE_PARSER_Searchvar(LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *n, LUA_ExpdescTypeDef *var)
{
  int i;
  {
    i = ((int) fs->nactvar) - 1;
    while (1)
    {
      if (!(i >= 0))
        break;
      {
        LUA_VardescTypeDef *vd = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, i);
        if (vd->vd.kind >= 5)
        {
          {
            if (vd->vd.name == 0)
            {
              {
                if (var->u.info < 0)
                {
                  var->u.info = fs->firstlocal + i;
                }
              }
            }
            else
            {
              {
                if (n == vd->vd.name)
                {
                  {
                    LUA_PRIVATE_PARSER_Init_exp(var, VGLOBAL, fs->firstlocal + i);
                    return VGLOBAL;
                  }
                }
                else
                {
                  if (var->u.info == (-1))
                  {
                    var->u.info = -2;
                  }
                }
              }
            }
          }
        }
        else
        {
          if (n == vd->vd.name)
          {
            {
              if (vd->vd.kind == 4)
              {
                LUA_PRIVATE_PARSER_Init_exp(var, VCONST, fs->firstlocal + i);
              }
              else
              {
                {
                  LUA_PRIVATE_PARSER_Init_var(fs, var, i);
                  if (vd->vd.kind == 2)
                  {
                    var->k = VVARGVAR;
                  }
                }
              }
              return (int) var->k;
            }
          }
        }
      }
      LUA_Continue54:
      {
        i--;
      }

    }

  }
  return -1;
}


static void LUA_PRIVATE_PARSER_Markupval(LUA_FuncStateTypeDef *fs, int level)
{
  LUA_BlockCntTypeDef *bl = fs->bl;
  {
    while (1)
    {
      if (!(bl->nactvar > level))
        break;
      bl = bl->previous;
      LUA_Continue55:
      {
        ;
      }

    }

  }
  bl->upval = 1;
  fs->needclose = 1;
}


static void LUA_PRIVATE_PARSER_Marktobeclosed(LUA_FuncStateTypeDef *fs)
{
  LUA_BlockCntTypeDef *bl = fs->bl;
  bl->upval = 1;
  bl->insidetbc = 1;
  fs->needclose = 1;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Singlevaraux(LUA_FuncStateTypeDef *fs, LUA_TStringTypeDef *n, LUA_ExpdescTypeDef *var, int base)
{
  int v = LUA_PRIVATE_PARSER_Searchvar(fs, n, var);
  if (v >= 0)
  {
    {
      if (!base)
      {
        {
          if (var->k == VVARGVAR)
          {
            LUA_CODE_Vapar2Local(fs, var);
          }
          if (var->k == VLOCAL)
          {
            LUA_PRIVATE_PARSER_Markupval(fs, var->u.var.vidx);
          }
        }
      }
    }
  }
  else
  {
    {
      int idx = LUA_PRIVATE_PARSER_Searchupvalue(fs, n);
      if (idx < 0)
      {
        {
          if (fs->prev != 0)
          {
            LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_PARSER_Singlevaraux(fs->prev, n, var, 0);
            if (LUA_Status56 != 0)
            {
              return LUA_Status56;
            }
          }
          if ((var->k == VLOCAL) || (var->k == VUPVAL))
          {
            int LUA_Value57;
            LUA_StatusTypeDef LUA_Status58 = LUA_PRIVATE_PARSER_Newupvalue(&LUA_Value57, fs, n, var);
            if (LUA_Status58 != 0)
            {
              return LUA_Status58;
            }
            idx = LUA_Value57;
          }
          else
          {
            return 0;
          }
        }
      }
      LUA_PRIVATE_PARSER_Init_exp(var, VUPVAL, idx);
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Buildglobal(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *varname, LUA_ExpdescTypeDef *var)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef key;
  LUA_PRIVATE_PARSER_Init_exp(var, VGLOBAL, -1);
  LUA_StatusTypeDef LUA_Status59 = LUA_PRIVATE_PARSER_Singlevaraux(fs, ls->envn, var, 1);
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  if (var->k == VGLOBAL)
  {
    LUA_StatusTypeDef LUA_Status60 = LUA_CODE_SemError(ls, "%s is global when accessing variable '%s'", "_ENV", (varname->shrlen >= 0) ? ((char *) (&varname->contents)) : (varname->contents));
    if (LUA_Status60 != 0)
    {
      return LUA_Status60;
    }
  }
  LUA_StatusTypeDef LUA_Status61 = LUA_CODE_Exp2AnyRegup(fs, var);
  if (LUA_Status61 != 0)
  {
    return LUA_Status61;
  }
  LUA_PRIVATE_PARSER_Codestring(&key, varname);
  LUA_StatusTypeDef LUA_Status62 = LUA_CODE_IndexEd(fs, var, &key);
  if (LUA_Status62 != 0)
  {
    return LUA_Status62;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Buildvar(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *varname, LUA_ExpdescTypeDef *var)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_PRIVATE_PARSER_Init_exp(var, VGLOBAL, -1);
  LUA_StatusTypeDef LUA_Status63 = LUA_PRIVATE_PARSER_Singlevaraux(fs, varname, var, 1);
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  if (var->k == VGLOBAL)
  {
    {
      int info = var->u.info;
      if (info == (-2))
      {
        LUA_StatusTypeDef LUA_Status64 = LUA_CODE_SemError(ls, "variable '%s' not declared", (varname->shrlen >= 0) ? ((char *) (&varname->contents)) : (varname->contents));
        if (LUA_Status64 != 0)
        {
          return LUA_Status64;
        }
      }
      LUA_StatusTypeDef LUA_Status65 = LUA_PRIVATE_PARSER_Buildglobal(ls, varname, var);
      if (LUA_Status65 != 0)
      {
        return LUA_Status65;
      }
      if ((info != (-1)) && (ls->dyd->actvar.arr[info].vd.kind == 6))
      {
        var->u.ind.ro = 1;
      }
      else
      {
        (void) 0;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Singlevar(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *var)
{
  LUA_TStringTypeDef *LUA_Value66;
  LUA_StatusTypeDef LUA_Status67 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value66, ls);
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_PARSER_Buildvar(ls, LUA_Value66, var);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Adjust_assign(LUA_LexStateTypeDef *ls, int nvars, int nexps, LUA_ExpdescTypeDef *e)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int needed = nvars - nexps;
  LUA_StatusTypeDef LUA_Status69 = LUA_CODE_CheckStack(fs, needed);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  if ((e->k == VCALL) || (e->k == VVARARG))
  {
    {
      int extra = needed + 1;
      if (extra < 0)
      {
        extra = 0;
      }
      LUA_StatusTypeDef LUA_Status70 = LUA_CODE_SetReturns(fs, e, extra);
      if (LUA_Status70 != 0)
      {
        return LUA_Status70;
      }
    }
  }
  else
  {
    {
      if (e->k != VVOID)
      {
        LUA_StatusTypeDef LUA_Status71 = LUA_CODE_Exp2NextReg(fs, e);
        if (LUA_Status71 != 0)
        {
          return LUA_Status71;
        }
      }
      if (needed > 0)
      {
        LUA_StatusTypeDef LUA_Status72 = LUA_CODE_Nil(fs, fs->freereg, needed);
        if (LUA_Status72 != 0)
        {
          return LUA_Status72;
        }
      }
    }
  }
  if (needed > 0)
  {
    LUA_StatusTypeDef LUA_Status73 = LUA_CODE_Reserveregs(fs, needed);
    if (LUA_Status73 != 0)
    {
      return LUA_Status73;
    }
  }
  else
  {
    fs->freereg = (LUA_ByteTypeDef) (fs->freereg + needed);
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Jumpscopeerror(LUA_LexStateTypeDef *ls, LUA_LabeldescTypeDef *gt)
{
  LUA_TStringTypeDef *tsname = LUA_PRIVATE_PARSER_Getlocalvardesc(ls->fs, gt->nactvar)->vd.name;
  const char *varname = (tsname != 0) ? ((tsname->shrlen >= 0) ? ((char *) (&tsname->contents)) : (tsname->contents)) : ("*");
  LUA_StatusTypeDef LUA_Status74 = LUA_CODE_SemError(ls, "<goto %s> at line %d jumps into the scope of '%s'", (gt->name->shrlen >= 0) ? ((char *) (&gt->name->contents)) : (gt->name->contents), gt->line, varname);
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Closegoto(LUA_LexStateTypeDef *ls, int g, LUA_LabeldescTypeDef *label, int bup)
{
  int i;
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_LabellistTypeDef *gl = &ls->dyd->gt;
  LUA_LabeldescTypeDef *gt = &gl->arr[g];
  (void) 0;
  if (__builtin_expect((gt->nactvar < label->nactvar) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status75 = LUA_PRIVATE_PARSER_Jumpscopeerror(ls, gt);
    if (LUA_Status75 != 0)
    {
      return LUA_Status75;
    }
  }
  if (gt->close || ((label->nactvar < gt->nactvar) && bup))
  {
    {
      LUA_ByteTypeDef stklevel = LUA_PRIVATE_PARSER_Reglevel(fs, label->nactvar);
      fs->f->code[gt->pc + 1] = fs->f->code[gt->pc];
      fs->f->code[gt->pc] = ((((((LUA_InstructionTypeDef) OP_CLOSE) << 0) | (((LUA_InstructionTypeDef) stklevel) << (0 + 7))) | (((LUA_InstructionTypeDef) 0) << (((0 + 7) + 8) + 1))) | (((LUA_InstructionTypeDef) 0) << ((((0 + 7) + 8) + 1) + 8))) | (((LUA_InstructionTypeDef) 0) << ((0 + 7) + 8));
      gt->pc++;
    }
  }
  LUA_StatusTypeDef LUA_Status76 = LUA_CODE_PAtChlIsT(ls->fs, gt->pc, label->pc);
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  {
    i = g;
    while (1)
    {
      if (!(i < (gl->n - 1)))
        break;
      gl->arr[i] = gl->arr[i + 1];
      LUA_Continue77:
      {
        i++;
      }

    }

  }
  gl->n--;
  return 0;
}


static LUA_LabeldescTypeDef *LUA_PRIVATE_PARSER_Findlabel(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name, int ilb)
{
  LUA_DyndataTypeDef *dyd = ls->dyd;
  {
    while (1)
    {
      if (!(ilb < dyd->label.n))
        break;
      {
        LUA_LabeldescTypeDef *lb = &dyd->label.arr[ilb];
        if (lb->name == name)
        {
          return lb;
        }
      }
      LUA_Continue78:
      {
        ilb++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Newlabelentry(int *pResult, LUA_LexStateTypeDef *ls, LUA_LabellistTypeDef *l, LUA_TStringTypeDef *name, int line, int pc)
{
  int n = l->n;
  void *LUA_Value79;
  LUA_StatusTypeDef LUA_Status80 = LUA_MEM_Growaux(&LUA_Value79, ls->L, l->arr, n, &l->size, sizeof(LUA_LabeldescTypeDef), (((size_t) 32767) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_LabeldescTypeDef)))) ? (32767) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_LabeldescTypeDef)))), "labels/gotos");
  if (LUA_Status80 != 0)
  {
    return LUA_Status80;
  }
  l->arr = (LUA_LabeldescTypeDef *) LUA_Value79;
  l->arr[n].name = name;
  l->arr[n].line = line;
  l->arr[n].nactvar = ls->fs->nactvar;
  l->arr[n].close = 0;
  l->arr[n].pc = pc;
  l->n = n + 1;
  *pResult = n;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Newgotoentry(int *pResult, LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int LUA_Value81;
  LUA_StatusTypeDef LUA_Status82 = LUA_CODE_Jump(&LUA_Value81, fs);
  if (LUA_Status82 != 0)
  {
    return LUA_Status82;
  }
  int pc = LUA_Value81;
  int LUA_Value83;
  LUA_StatusTypeDef LUA_Status84 = LUA_CODE_CodeABCk(&LUA_Value83, fs, OP_CLOSE, 0, 1, 0, 0);
  if (LUA_Status84 != 0)
  {
    return LUA_Status84;
  }
  LUA_Value83;
  int LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_PARSER_Newlabelentry(&LUA_Value85, ls, &ls->dyd->gt, name, line, pc);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  *pResult = LUA_Value85;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Createlabel(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name, int line, int last)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_LabellistTypeDef *ll = &ls->dyd->label;
  int LUA_Value87;
  LUA_StatusTypeDef LUA_Status88 = LUA_PRIVATE_PARSER_Newlabelentry(&LUA_Value87, ls, ll, name, line, LUA_CODE_GetLabel(fs));
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  int l = LUA_Value87;
  if (last)
  {
    {
      ll->arr[l].nactvar = fs->bl->nactvar;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Solvegotos(LUA_FuncStateTypeDef *fs, LUA_BlockCntTypeDef *bl)
{
  LUA_LexStateTypeDef *ls = fs->ls;
  LUA_LabellistTypeDef *gl = &ls->dyd->gt;
  int outlevel = LUA_PRIVATE_PARSER_Reglevel(fs, bl->nactvar);
  int igt = bl->firstgoto;
  {
    while (1)
    {
      if (!(igt < gl->n))
        break;
      {
        LUA_LabeldescTypeDef *gt = &gl->arr[igt];
        LUA_LabeldescTypeDef *lb = LUA_PRIVATE_PARSER_Findlabel(ls, gt->name, bl->firstlabel);
        if (lb != 0)
        {
          LUA_StatusTypeDef LUA_Status90 = LUA_PRIVATE_PARSER_Closegoto(ls, igt, lb, bl->upval);
          if (LUA_Status90 != 0)
          {
            return LUA_Status90;
          }
        }
        else
        {
          {
            if (bl->upval && (LUA_PRIVATE_PARSER_Reglevel(fs, gt->nactvar) > outlevel))
            {
              gt->close = 1;
            }
            gt->nactvar = bl->nactvar;
            igt++;
          }
        }
      }
      LUA_Continue89:
      {
        ;
      }

    }

  }
  ls->dyd->label.n = bl->firstlabel;
  return 0;
}


static void LUA_PRIVATE_PARSER_Enterblock(LUA_FuncStateTypeDef *fs, LUA_BlockCntTypeDef *bl, LUA_ByteTypeDef isloop)
{
  bl->isloop = isloop;
  bl->nactvar = fs->nactvar;
  bl->firstlabel = fs->ls->dyd->label.n;
  bl->firstgoto = fs->ls->dyd->gt.n;
  bl->upval = 0;
  bl->insidetbc = (fs->bl != 0) && fs->bl->insidetbc;
  bl->previous = fs->bl;
  fs->bl = bl;
  (void) 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Undefgoto(LUA_LexStateTypeDef *ls, LUA_LabeldescTypeDef *gt)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status91 = LUA_CODE_SemError(ls, "no visible label '%s' for <goto> at line %d", (gt->name->shrlen >= 0) ? ((char *) (&gt->name->contents)) : (gt->name->contents), gt->line);
  if (LUA_Status91 != 0)
  {
    return LUA_Status91;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Leaveblock(LUA_FuncStateTypeDef *fs)
{
  LUA_BlockCntTypeDef *bl = fs->bl;
  LUA_LexStateTypeDef *ls = fs->ls;
  LUA_ByteTypeDef stklevel = LUA_PRIVATE_PARSER_Reglevel(fs, bl->nactvar);
  if (bl->previous && bl->upval)
  {
    int LUA_Value92;
    LUA_StatusTypeDef LUA_Status93 = LUA_CODE_CodeABCk(&LUA_Value92, fs, OP_CLOSE, stklevel, 0, 0, 0);
    if (LUA_Status93 != 0)
    {
      return LUA_Status93;
    }
    LUA_Value92;
  }
  fs->freereg = stklevel;
  LUA_PRIVATE_PARSER_Removevars(fs, bl->nactvar);
  (void) 0;
  if (bl->isloop == 2)
  {
    LUA_StatusTypeDef LUA_Status94 = LUA_PRIVATE_PARSER_Createlabel(ls, ls->brkn, 0, 0);
    if (LUA_Status94 != 0)
    {
      return LUA_Status94;
    }
  }
  LUA_StatusTypeDef LUA_Status95 = LUA_PRIVATE_PARSER_Solvegotos(fs, bl);
  if (LUA_Status95 != 0)
  {
    return LUA_Status95;
  }
  if (bl->previous == 0)
  {
    {
      if (bl->firstgoto < ls->dyd->gt.n)
      {
        LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_PARSER_Undefgoto(ls, &ls->dyd->gt.arr[bl->firstgoto]);
        if (LUA_Status96 != 0)
        {
          return LUA_Status96;
        }
      }
    }
  }
  fs->bl = bl->previous;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Addprototype(LUA_ProtoTypeDef **pResult, LUA_LexStateTypeDef *ls)
{
  LUA_ProtoTypeDef *clp;
  LUA_StateTypeDef *L = ls->L;
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ProtoTypeDef *f = fs->f;
  if (fs->np >= f->sizep)
  {
    {
      int oldsize = f->sizep;
      void *LUA_Value97;
      LUA_StatusTypeDef LUA_Status98 = LUA_MEM_Growaux(&LUA_Value97, L, f->p, fs->np, &f->sizep, sizeof(LUA_ProtoTypeDef *), (((size_t) ((1 << ((8 + 8) + 1)) - 1)) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_ProtoTypeDef *)))) ? ((1 << ((8 + 8) + 1)) - 1) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_ProtoTypeDef *)))), "functions");
      if (LUA_Status98 != 0)
      {
        return LUA_Status98;
      }
      f->p = (LUA_ProtoTypeDef **) LUA_Value97;
      {
        while (1)
        {
          if (!(oldsize < f->sizep))
            break;
          f->p[oldsize++] = 0;
          LUA_Continue99:
          {
            ;
          }

        }

      }
    }
  }
  LUA_ProtoTypeDef *LUA_Value100;
  LUA_StatusTypeDef LUA_Status101 = LUA_FUNC_NewProTo(&LUA_Value100, L);
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  f->p[fs->np++] = (clp = LUA_Value100);
  if ((f->marked & (1 << 5)) && (clp->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status102 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) f, (LUA_GCObjectTypeDef *) clp);
    if (LUA_Status102 != 0)
    {
      return LUA_Status102;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  *pResult = clp;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Codeclosure(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  LUA_FuncStateTypeDef *fs = ls->fs->prev;
  int LUA_Value103;
  LUA_StatusTypeDef LUA_Status104 = LUA_CODE_CodeABx(&LUA_Value103, fs, OP_CLOSURE, 0, fs->np - 1);
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  LUA_PRIVATE_PARSER_Init_exp(v, VRELOC, LUA_Value103);
  LUA_StatusTypeDef LUA_Status105 = LUA_CODE_Exp2NextReg(fs, v);
  if (LUA_Status105 != 0)
  {
    return LUA_Status105;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Open_func(LUA_LexStateTypeDef *ls, LUA_FuncStateTypeDef *fs, LUA_BlockCntTypeDef *bl)
{
  LUA_StateTypeDef *L = ls->L;
  LUA_ProtoTypeDef *f = fs->f;
  fs->prev = ls->fs;
  fs->ls = ls;
  ls->fs = fs;
  fs->pc = 0;
  fs->previousline = f->linedefined;
  fs->iwthabs = 0;
  fs->lasttarget = 0;
  fs->freereg = 0;
  fs->nk = 0;
  fs->nabslineinfo = 0;
  fs->np = 0;
  fs->nups = 0;
  fs->ndebugvars = 0;
  fs->nactvar = 0;
  fs->needclose = 0;
  fs->firstlocal = ls->dyd->actvar.n;
  fs->firstlabel = ls->dyd->label.n;
  fs->bl = 0;
  f->source = ls->source;
  if ((f->marked & (1 << 5)) && (f->source->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status106 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) f, (LUA_GCObjectTypeDef *) f->source);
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
  f->maxstacksize = 2;
  LUA_TableTypeDef *LUA_Value107;
  LUA_StatusTypeDef LUA_Status108 = LUA_TABLE_New(&LUA_Value107, L);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  fs->kcache = LUA_Value107;
  (void) 0;
  LUA_StatusTypeDef LUA_Status109 = LUA_DO_Anchorobj(L, ls->h, (LUA_GCObjectTypeDef *) fs->kcache);
  if (LUA_Status109 != 0)
  {
    return LUA_Status109;
  }
  LUA_PRIVATE_PARSER_Enterblock(fs, bl, 0);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Close_func(LUA_LexStateTypeDef *ls)
{
  LUA_StateTypeDef *L = ls->L;
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ProtoTypeDef *f = fs->f;
  LUA_TValueTypeDef temp;
  LUA_StatusTypeDef LUA_Status110 = LUA_CODE_Ret(fs, LUA_PARSE_NvarStack(fs), 0);
  if (LUA_Status110 != 0)
  {
    return LUA_Status110;
  }
  LUA_StatusTypeDef LUA_Status111 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status111 != 0)
  {
    return LUA_Status111;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status112 = LUA_CODE_FinIsH(fs);
  if (LUA_Status112 != 0)
  {
    return LUA_Status112;
  }
  void *LUA_Value113;
  LUA_StatusTypeDef LUA_Status114 = LUA_MEM_ShrinkvecToR(&LUA_Value113, L, f->code, &f->sizecode, fs->pc, sizeof(LUA_InstructionTypeDef));
  if (LUA_Status114 != 0)
  {
    return LUA_Status114;
  }
  f->code = (LUA_InstructionTypeDef *) LUA_Value113;
  void *LUA_Value115;
  LUA_StatusTypeDef LUA_Status116 = LUA_MEM_ShrinkvecToR(&LUA_Value115, L, f->lineinfo, &f->sizelineinfo, fs->pc, sizeof(LUA_SignedByteTypeDef));
  if (LUA_Status116 != 0)
  {
    return LUA_Status116;
  }
  f->lineinfo = (LUA_SignedByteTypeDef *) LUA_Value115;
  void *LUA_Value117;
  LUA_StatusTypeDef LUA_Status118 = LUA_MEM_ShrinkvecToR(&LUA_Value117, L, f->abslineinfo, &f->sizeabslineinfo, fs->nabslineinfo, sizeof(LUA_AbsLineInfoTypeDef));
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  f->abslineinfo = (LUA_AbsLineInfoTypeDef *) LUA_Value117;
  void *LUA_Value119;
  LUA_StatusTypeDef LUA_Status120 = LUA_MEM_ShrinkvecToR(&LUA_Value119, L, f->k, &f->sizek, fs->nk, sizeof(LUA_TValueTypeDef));
  if (LUA_Status120 != 0)
  {
    return LUA_Status120;
  }
  f->k = (LUA_TValueTypeDef *) LUA_Value119;
  void *LUA_Value121;
  LUA_StatusTypeDef LUA_Status122 = LUA_MEM_ShrinkvecToR(&LUA_Value121, L, f->p, &f->sizep, fs->np, sizeof(LUA_ProtoTypeDef *));
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  f->p = (LUA_ProtoTypeDef **) LUA_Value121;
  void *LUA_Value123;
  LUA_StatusTypeDef LUA_Status124 = LUA_MEM_ShrinkvecToR(&LUA_Value123, L, f->locvars, &f->sizelocvars, fs->ndebugvars, sizeof(LUA_LocVarTypeDef));
  if (LUA_Status124 != 0)
  {
    return LUA_Status124;
  }
  f->locvars = (LUA_LocVarTypeDef *) LUA_Value123;
  void *LUA_Value125;
  LUA_StatusTypeDef LUA_Status126 = LUA_MEM_ShrinkvecToR(&LUA_Value125, L, f->upvalues, &f->sizeupvalues, fs->nups, sizeof(LUA_UpvaldescTypeDef));
  if (LUA_Status126 != 0)
  {
    return LUA_Status126;
  }
  f->upvalues = (LUA_UpvaldescTypeDef *) LUA_Value125;
  {
    LUA_TValueTypeDef *io = &temp;
    LUA_TableTypeDef *x_ = fs->kcache;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = (5 | (0 << 4)) | (1 << 6);
    (void) L;
    (void) 0;
  }
  ;
  LUA_StatusTypeDef LUA_Status127 = LUA_TABLE_Set(L, ls->h, &temp, &L->l_G->nilvalue);
  if (LUA_Status127 != 0)
  {
    return LUA_Status127;
  }
  ls->fs = fs->prev;
  {
    if (L->l_G->GCdebt <= 0)
    {
      {
        (void) 0;
        LUA_StatusTypeDef LUA_Status128 = LUA_GC_Step(L);
        if (LUA_Status128 != 0)
        {
          return LUA_Status128;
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


static int LUA_PRIVATE_PARSER_Block_follow(LUA_LexStateTypeDef *ls, int withuntil)
{
  switch (ls->t.token)
  {
    {
      case TK_ELSE:
        ;

      case TK_ELSEIF:
        ;

      case TK_END:
        ;

      case TK_EOS:
        ;
        return 1;

      case TK_UNTIL:
        ;
        return withuntil;

      default:
        ;
        return 0;

    }
  }

}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Statlist(LUA_LexStateTypeDef *ls)
{
  {
    while (1)
    {
      if (!(!LUA_PRIVATE_PARSER_Block_follow(ls, 1)))
        break;
      {
        if (ls->t.token == TK_RETURN)
        {
          {
            LUA_StatusTypeDef LUA_Status130 = LUA_PRIVATE_PARSER_Statement(ls);
            if (LUA_Status130 != 0)
            {
              return LUA_Status130;
            }
            return 0;
          }
        }
        LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_PARSER_Statement(ls);
        if (LUA_Status131 != 0)
        {
          return LUA_Status131;
        }
      }
      LUA_Continue129:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Fieldsel(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef key;
  LUA_StatusTypeDef LUA_Status132 = LUA_CODE_Exp2AnyRegup(fs, v);
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  LUA_StatusTypeDef LUA_Status133 = LUA_LEX_Next(ls);
  if (LUA_Status133 != 0)
  {
    return LUA_Status133;
  }
  LUA_StatusTypeDef LUA_Status134 = LUA_PRIVATE_PARSER_Codename(ls, &key);
  if (LUA_Status134 != 0)
  {
    return LUA_Status134;
  }
  LUA_StatusTypeDef LUA_Status135 = LUA_CODE_IndexEd(fs, v, &key);
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Yindex(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  LUA_StatusTypeDef LUA_Status136 = LUA_LEX_Next(ls);
  if (LUA_Status136 != 0)
  {
    return LUA_Status136;
  }
  LUA_StatusTypeDef LUA_Status137 = LUA_PRIVATE_PARSER_Expr(ls, v);
  if (LUA_Status137 != 0)
  {
    return LUA_Status137;
  }
  LUA_StatusTypeDef LUA_Status138 = LUA_CODE_Exp2val(ls->fs, v);
  if (LUA_Status138 != 0)
  {
    return LUA_Status138;
  }
  LUA_StatusTypeDef LUA_Status139 = LUA_PRIVATE_PARSER_Checknext(ls, ']');
  if (LUA_Status139 != 0)
  {
    return LUA_Status139;
  }
  return 0;
}


typedef struct LUA_ConsControlTypeDef
{
  LUA_ExpdescTypeDef v;
  LUA_ExpdescTypeDef *t;
  int nh;
  int na;
  int tostore;
  int maxtostore;
} LUA_ConsControlTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Recfield(LUA_LexStateTypeDef *ls, LUA_ConsControlTypeDef *cc)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ByteTypeDef reg = ls->fs->freereg;
  LUA_ExpdescTypeDef tab;
  LUA_ExpdescTypeDef key;
  LUA_ExpdescTypeDef val;
  if (ls->t.token == TK_NAME)
  {
    LUA_StatusTypeDef LUA_Status140 = LUA_PRIVATE_PARSER_Codename(ls, &key);
    if (LUA_Status140 != 0)
    {
      return LUA_Status140;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status141 = LUA_PRIVATE_PARSER_Yindex(ls, &key);
    if (LUA_Status141 != 0)
    {
      return LUA_Status141;
    }
  }
  cc->nh++;
  LUA_StatusTypeDef LUA_Status142 = LUA_PRIVATE_PARSER_Checknext(ls, '=');
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  tab = *cc->t;
  LUA_StatusTypeDef LUA_Status143 = LUA_CODE_IndexEd(fs, &tab, &key);
  if (LUA_Status143 != 0)
  {
    return LUA_Status143;
  }
  LUA_StatusTypeDef LUA_Status144 = LUA_PRIVATE_PARSER_Expr(ls, &val);
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  LUA_StatusTypeDef LUA_Status145 = LUA_CODE_SToRevar(fs, &tab, &val);
  if (LUA_Status145 != 0)
  {
    return LUA_Status145;
  }
  fs->freereg = reg;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Closelistfield(LUA_FuncStateTypeDef *fs, LUA_ConsControlTypeDef *cc)
{
  (void) 0;
  LUA_StatusTypeDef LUA_Status146 = LUA_CODE_Exp2NextReg(fs, &cc->v);
  if (LUA_Status146 != 0)
  {
    return LUA_Status146;
  }
  cc->v.k = VVOID;
  if (cc->tostore >= cc->maxtostore)
  {
    {
      LUA_StatusTypeDef LUA_Status147 = LUA_CODE_SetLIsT(fs, cc->t->u.info, cc->na, cc->tostore);
      if (LUA_Status147 != 0)
      {
        return LUA_Status147;
      }
      cc->na += cc->tostore;
      cc->tostore = 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Lastlistfield(LUA_FuncStateTypeDef *fs, LUA_ConsControlTypeDef *cc)
{
  if (cc->tostore == 0)
  {
    return 0;
  }
  if ((cc->v.k == VCALL) || (cc->v.k == VVARARG))
  {
    {
      LUA_StatusTypeDef LUA_Status148 = LUA_CODE_SetReturns(fs, &cc->v, -1);
      if (LUA_Status148 != 0)
      {
        return LUA_Status148;
      }
      LUA_StatusTypeDef LUA_Status149 = LUA_CODE_SetLIsT(fs, cc->t->u.info, cc->na, -1);
      if (LUA_Status149 != 0)
      {
        return LUA_Status149;
      }
      cc->na--;
    }
  }
  else
  {
    {
      if (cc->v.k != VVOID)
      {
        LUA_StatusTypeDef LUA_Status150 = LUA_CODE_Exp2NextReg(fs, &cc->v);
        if (LUA_Status150 != 0)
        {
          return LUA_Status150;
        }
      }
      LUA_StatusTypeDef LUA_Status151 = LUA_CODE_SetLIsT(fs, cc->t->u.info, cc->na, cc->tostore);
      if (LUA_Status151 != 0)
      {
        return LUA_Status151;
      }
    }
  }
  cc->na += cc->tostore;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Listfield(LUA_LexStateTypeDef *ls, LUA_ConsControlTypeDef *cc)
{
  LUA_StatusTypeDef LUA_Status152 = LUA_PRIVATE_PARSER_Expr(ls, &cc->v);
  if (LUA_Status152 != 0)
  {
    return LUA_Status152;
  }
  cc->tostore++;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Field(LUA_LexStateTypeDef *ls, LUA_ConsControlTypeDef *cc)
{
  switch (ls->t.token)
  {
    {
      case TK_NAME:
        ;
      {
        int LUA_Value153;
        LUA_StatusTypeDef LUA_Status154 = LUA_LEX_Lookahead(&LUA_Value153, ls);
        if (LUA_Status154 != 0)
        {
          return LUA_Status154;
        }
        if (LUA_Value153 != '=')
        {
          LUA_StatusTypeDef LUA_Status155 = LUA_PRIVATE_PARSER_Listfield(ls, cc);
          if (LUA_Status155 != 0)
          {
            return LUA_Status155;
          }
        }
        else
        {
          LUA_StatusTypeDef LUA_Status156 = LUA_PRIVATE_PARSER_Recfield(ls, cc);
          if (LUA_Status156 != 0)
          {
            return LUA_Status156;
          }
        }
        break;
      }

      case '[':
        ;
      {
        LUA_StatusTypeDef LUA_Status157 = LUA_PRIVATE_PARSER_Recfield(ls, cc);
        if (LUA_Status157 != 0)
        {
          return LUA_Status157;
        }
        break;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status158 = LUA_PRIVATE_PARSER_Listfield(ls, cc);
        if (LUA_Status158 != 0)
        {
          return LUA_Status158;
        }
        break;
      }

    }
  }

  return 0;
}


static int LUA_PRIVATE_PARSER_Maxtostore(LUA_FuncStateTypeDef *fs)
{
  int numfreeregs = ((1 << 8) - 1) - fs->freereg;
  if (numfreeregs >= 160)
  {
    return numfreeregs / 5;
  }
  else
  {
    if (numfreeregs >= 80)
    {
      return 10;
    }
    else
    {
      return 1;
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Constructor(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *t)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int line = ls->linenumber;
  int LUA_Value159;
  LUA_StatusTypeDef LUA_Status160 = LUA_CODE_CodevABCk(&LUA_Value159, fs, OP_NEWTABLE, 0, 0, 0, 0);
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  int pc = LUA_Value159;
  LUA_ConsControlTypeDef cc;
  int LUA_Value161;
  LUA_StatusTypeDef LUA_Status162 = LUA_CODE_Code(&LUA_Value161, fs, 0);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  LUA_Value161;
  cc.na = (cc.nh = (cc.tostore = 0));
  cc.t = t;
  LUA_PRIVATE_PARSER_Init_exp(t, VNONRELOC, fs->freereg);
  LUA_StatusTypeDef LUA_Status163 = LUA_CODE_Reserveregs(fs, 1);
  if (LUA_Status163 != 0)
  {
    return LUA_Status163;
  }
  LUA_PRIVATE_PARSER_Init_exp(&cc.v, VVOID, 0);
  LUA_StatusTypeDef LUA_Status164 = LUA_PRIVATE_PARSER_Checknext(ls, '{');
  if (LUA_Status164 != 0)
  {
    return LUA_Status164;
  }
  cc.maxtostore = LUA_PRIVATE_PARSER_Maxtostore(fs);
  while (1)
  {
    {
      if (ls->t.token == '}')
      {
        break;
      }
      if (cc.v.k != VVOID)
      {
        LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_PARSER_Closelistfield(fs, &cc);
        if (LUA_Status166 != 0)
        {
          return LUA_Status166;
        }
      }
      LUA_StatusTypeDef LUA_Status167 = LUA_PRIVATE_PARSER_Field(ls, &cc);
      if (LUA_Status167 != 0)
      {
        return LUA_Status167;
      }
      LUA_StatusTypeDef LUA_Status168 = LUA_PARSE_CheckLimit(fs, (cc.tostore + cc.na) + cc.nh, 2147483647 / 2, "items in a constructor");
      if (LUA_Status168 != 0)
      {
        return LUA_Status168;
      }
    }
    LUA_Continue165:
    {
      int LUA_Value169;
      LUA_StatusTypeDef LUA_Status170 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value169, ls, ',');
      if (LUA_Status170 != 0)
      {
        return LUA_Status170;
      }
      int LUA_Value173 = !(!LUA_Value169);
      if (!LUA_Value173)
      {
        int LUA_Value171;
        LUA_StatusTypeDef LUA_Status172 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value171, ls, ';');
        if (LUA_Status172 != 0)
        {
          return LUA_Status172;
        }
        LUA_Value173 = !(!LUA_Value171);
      }
      if (!LUA_Value173)
        break;
    }

  }

  LUA_StatusTypeDef LUA_Status174 = LUA_PRIVATE_PARSER_Check_match(ls, '}', '{', line);
  if (LUA_Status174 != 0)
  {
    return LUA_Status174;
  }
  LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_PARSER_Lastlistfield(fs, &cc);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  LUA_CODE_SetTableSize(fs, pc, t->u.info, cc.na, cc.nh);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Setvararg(LUA_FuncStateTypeDef *fs)
{
  fs->f->flag |= 1;
  int LUA_Value176;
  LUA_StatusTypeDef LUA_Status177 = LUA_CODE_CodeABCk(&LUA_Value176, fs, OP_VARARGPREP, 0, 0, 0, 0);
  if (LUA_Status177 != 0)
  {
    return LUA_Status177;
  }
  LUA_Value176;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Parlist(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ProtoTypeDef *f = fs->f;
  int nparams = 0;
  int varargk = 0;
  if (ls->t.token != ')')
  {
    {
      while (1)
      {
        {
          switch (ls->t.token)
          {
            {
              case TK_NAME:
                ;
              {
                LUA_TStringTypeDef *LUA_Value179;
                LUA_StatusTypeDef LUA_Status180 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value179, ls);
                if (LUA_Status180 != 0)
                {
                  return LUA_Status180;
                }
                int LUA_Value181;
                LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value181, ls, LUA_Value179);
                if (LUA_Status182 != 0)
                {
                  return LUA_Status182;
                }
                LUA_Value181;
                nparams++;
                break;
              }

              case TK_DOTS:
                ;
              {
                varargk = 1;
                LUA_StatusTypeDef LUA_Status183 = LUA_LEX_Next(ls);
                if (LUA_Status183 != 0)
                {
                  return LUA_Status183;
                }
                if (ls->t.token == TK_NAME)
                {
                  LUA_TStringTypeDef *LUA_Value184;
                  LUA_StatusTypeDef LUA_Status185 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value184, ls);
                  if (LUA_Status185 != 0)
                  {
                    return LUA_Status185;
                  }
                  int LUA_Value186;
                  LUA_StatusTypeDef LUA_Status187 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value186, ls, LUA_Value184, 2);
                  if (LUA_Status187 != 0)
                  {
                    return LUA_Status187;
                  }
                  LUA_Value186;
                }
                else
                {
                  LUA_TStringTypeDef *LUA_Value188;
                  LUA_StatusTypeDef LUA_Status189 = LUA_LEX_NewString(&LUA_Value188, ls, "(vararg table)", ((sizeof("(vararg table)")) / (sizeof(char))) - 1);
                  if (LUA_Status189 != 0)
                  {
                    return LUA_Status189;
                  }
                  int LUA_Value190;
                  LUA_StatusTypeDef LUA_Status191 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value190, ls, LUA_Value188);
                  if (LUA_Status191 != 0)
                  {
                    return LUA_Status191;
                  }
                  LUA_Value190;
                }
                ;
                break;
              }

              default:
                ;
                LUA_StatusTypeDef LUA_Status192 = LUA_LEX_SyntaxError(ls, "<name> or '...' expected");
                if (LUA_Status192 != 0)
              {
                return LUA_Status192;
              }

            }
          }

        }
        LUA_Continue178:
        {
          int LUA_Value195 = !(!(!varargk));
          if (LUA_Value195)
          {
            int LUA_Value193;
            LUA_StatusTypeDef LUA_Status194 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value193, ls, ',');
            if (LUA_Status194 != 0)
            {
              return LUA_Status194;
            }
            LUA_Value195 = !(!LUA_Value193);
          }
          if (!LUA_Value195)
            break;
        }

      }

    }
  }
  LUA_StatusTypeDef LUA_Status196 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, nparams);
  if (LUA_Status196 != 0)
  {
    return LUA_Status196;
  }
  f->numparams = (LUA_ByteTypeDef) fs->nactvar;
  if (varargk)
  {
    {
      LUA_StatusTypeDef LUA_Status197 = LUA_PRIVATE_PARSER_Setvararg(fs);
      if (LUA_Status197 != 0)
      {
        return LUA_Status197;
      }
      LUA_StatusTypeDef LUA_Status198 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, 1);
      if (LUA_Status198 != 0)
      {
        return LUA_Status198;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status199 = LUA_CODE_Reserveregs(fs, fs->nactvar);
  if (LUA_Status199 != 0)
  {
    return LUA_Status199;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Body(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *e, int ismethod, int line)
{
  LUA_FuncStateTypeDef new_fs;
  LUA_BlockCntTypeDef bl;
  LUA_ProtoTypeDef *LUA_Value200;
  LUA_StatusTypeDef LUA_Status201 = LUA_PRIVATE_PARSER_Addprototype(&LUA_Value200, ls);
  if (LUA_Status201 != 0)
  {
    return LUA_Status201;
  }
  new_fs.f = LUA_Value200;
  new_fs.f->linedefined = line;
  LUA_StatusTypeDef LUA_Status202 = LUA_PRIVATE_PARSER_Open_func(ls, &new_fs, &bl);
  if (LUA_Status202 != 0)
  {
    return LUA_Status202;
  }
  LUA_StatusTypeDef LUA_Status203 = LUA_PRIVATE_PARSER_Checknext(ls, '(');
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  if (ismethod)
  {
    {
      LUA_TStringTypeDef *LUA_Value204;
      LUA_StatusTypeDef LUA_Status205 = LUA_LEX_NewString(&LUA_Value204, ls, "self", ((sizeof("self")) / (sizeof(char))) - 1);
      if (LUA_Status205 != 0)
      {
        return LUA_Status205;
      }
      int LUA_Value206;
      LUA_StatusTypeDef LUA_Status207 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value206, ls, LUA_Value204);
      if (LUA_Status207 != 0)
      {
        return LUA_Status207;
      }
      LUA_Value206;
      ;
      LUA_StatusTypeDef LUA_Status208 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, 1);
      if (LUA_Status208 != 0)
      {
        return LUA_Status208;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status209 = LUA_PRIVATE_PARSER_Parlist(ls);
  if (LUA_Status209 != 0)
  {
    return LUA_Status209;
  }
  LUA_StatusTypeDef LUA_Status210 = LUA_PRIVATE_PARSER_Checknext(ls, ')');
  if (LUA_Status210 != 0)
  {
    return LUA_Status210;
  }
  LUA_StatusTypeDef LUA_Status211 = LUA_PRIVATE_PARSER_Statlist(ls);
  if (LUA_Status211 != 0)
  {
    return LUA_Status211;
  }
  new_fs.f->lastlinedefined = ls->linenumber;
  LUA_StatusTypeDef LUA_Status212 = LUA_PRIVATE_PARSER_Check_match(ls, TK_END, TK_FUNCTION, line);
  if (LUA_Status212 != 0)
  {
    return LUA_Status212;
  }
  LUA_StatusTypeDef LUA_Status213 = LUA_PRIVATE_PARSER_Codeclosure(ls, e);
  if (LUA_Status213 != 0)
  {
    return LUA_Status213;
  }
  LUA_StatusTypeDef LUA_Status214 = LUA_PRIVATE_PARSER_Close_func(ls);
  if (LUA_Status214 != 0)
  {
    return LUA_Status214;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Explist(int *pResult, LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  int n = 1;
  LUA_StatusTypeDef LUA_Status215 = LUA_PRIVATE_PARSER_Expr(ls, v);
  if (LUA_Status215 != 0)
  {
    return LUA_Status215;
  }
  {
    while (1)
    {
      int LUA_Value219;
      LUA_StatusTypeDef LUA_Status220 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value219, ls, ',');
      if (LUA_Status220 != 0)
      {
        return LUA_Status220;
      }
      if (!LUA_Value219)
        break;
      {
        LUA_StatusTypeDef LUA_Status217 = LUA_CODE_Exp2NextReg(ls->fs, v);
        if (LUA_Status217 != 0)
        {
          return LUA_Status217;
        }
        LUA_StatusTypeDef LUA_Status218 = LUA_PRIVATE_PARSER_Expr(ls, v);
        if (LUA_Status218 != 0)
        {
          return LUA_Status218;
        }
        n++;
      }
      LUA_Continue216:
      {
        ;
      }

    }

  }
  *pResult = n;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Funcargs(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *f)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef args;
  int base;
  int nparams;
  int line = ls->linenumber;
  switch (ls->t.token)
  {
    {
      case '(':
        ;
      {
        LUA_StatusTypeDef LUA_Status221 = LUA_LEX_Next(ls);
        if (LUA_Status221 != 0)
        {
          return LUA_Status221;
        }
        if (ls->t.token == ')')
        {
          args.k = VVOID;
        }
        else
        {
          {
            int LUA_Value222;
            LUA_StatusTypeDef LUA_Status223 = LUA_PRIVATE_PARSER_Explist(&LUA_Value222, ls, &args);
            if (LUA_Status223 != 0)
            {
              return LUA_Status223;
            }
            LUA_Value222;
            if ((args.k == VCALL) || (args.k == VVARARG))
            {
              LUA_StatusTypeDef LUA_Status224 = LUA_CODE_SetReturns(fs, &args, -1);
              if (LUA_Status224 != 0)
              {
                return LUA_Status224;
              }
            }
          }
        }
        LUA_StatusTypeDef LUA_Status225 = LUA_PRIVATE_PARSER_Check_match(ls, ')', '(', line);
        if (LUA_Status225 != 0)
        {
          return LUA_Status225;
        }
        break;
      }

      case '{':
        ;
      {
        LUA_StatusTypeDef LUA_Status226 = LUA_PRIVATE_PARSER_Constructor(ls, &args);
        if (LUA_Status226 != 0)
        {
          return LUA_Status226;
        }
        break;
      }

      case TK_STRING:
        ;
      {
        LUA_PRIVATE_PARSER_Codestring(&args, ls->t.seminfo.ts);
        LUA_StatusTypeDef LUA_Status227 = LUA_LEX_Next(ls);
        if (LUA_Status227 != 0)
        {
          return LUA_Status227;
        }
        break;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status228 = LUA_LEX_SyntaxError(ls, "function arguments expected");
        if (LUA_Status228 != 0)
        {
          return LUA_Status228;
        }
        return 0;
      }

    }
  }

  (void) 0;
  base = f->u.info;
  if ((args.k == VCALL) || (args.k == VVARARG))
  {
    nparams = -1;
  }
  else
  {
    {
      if (args.k != VVOID)
      {
        LUA_StatusTypeDef LUA_Status229 = LUA_CODE_Exp2NextReg(fs, &args);
        if (LUA_Status229 != 0)
        {
          return LUA_Status229;
        }
      }
      nparams = fs->freereg - (base + 1);
    }
  }
  int LUA_Value230;
  LUA_StatusTypeDef LUA_Status231 = LUA_CODE_CodeABCk(&LUA_Value230, fs, OP_CALL, base, nparams + 1, 2, 0);
  if (LUA_Status231 != 0)
  {
    return LUA_Status231;
  }
  LUA_PRIVATE_PARSER_Init_exp(f, VCALL, LUA_Value230);
  LUA_StatusTypeDef LUA_Status232 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status232 != 0)
  {
    return LUA_Status232;
  }
  fs->freereg = (LUA_ByteTypeDef) (base + 1);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Primaryexp(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  switch (ls->t.token)
  {
    {
      case '(':
        ;
      {
        int line = ls->linenumber;
        LUA_StatusTypeDef LUA_Status233 = LUA_LEX_Next(ls);
        if (LUA_Status233 != 0)
        {
          return LUA_Status233;
        }
        LUA_StatusTypeDef LUA_Status234 = LUA_PRIVATE_PARSER_Expr(ls, v);
        if (LUA_Status234 != 0)
        {
          return LUA_Status234;
        }
        LUA_StatusTypeDef LUA_Status235 = LUA_PRIVATE_PARSER_Check_match(ls, ')', '(', line);
        if (LUA_Status235 != 0)
        {
          return LUA_Status235;
        }
        LUA_StatusTypeDef LUA_Status236 = LUA_CODE_DIsChargevars(ls->fs, v);
        if (LUA_Status236 != 0)
        {
          return LUA_Status236;
        }
        return 0;
      }

      case TK_NAME:
        ;
      {
        LUA_StatusTypeDef LUA_Status237 = LUA_PRIVATE_PARSER_Singlevar(ls, v);
        if (LUA_Status237 != 0)
        {
          return LUA_Status237;
        }
        return 0;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status238 = LUA_LEX_SyntaxError(ls, "unexpected symbol");
        if (LUA_Status238 != 0)
        {
          return LUA_Status238;
        }
      }

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Suffixedexp(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_StatusTypeDef LUA_Status239 = LUA_PRIVATE_PARSER_Primaryexp(ls, v);
  if (LUA_Status239 != 0)
  {
    return LUA_Status239;
  }
  {
    while (1)
    {
      if (!1)
        break;
      {
        switch (ls->t.token)
        {
          {
            case '.':
              ;
            {
              LUA_StatusTypeDef LUA_Status241 = LUA_PRIVATE_PARSER_Fieldsel(ls, v);
              if (LUA_Status241 != 0)
              {
                return LUA_Status241;
              }
              break;
            }

            case '[':
              ;
            {
              LUA_ExpdescTypeDef key;
              LUA_StatusTypeDef LUA_Status242 = LUA_CODE_Exp2AnyRegup(fs, v);
              if (LUA_Status242 != 0)
              {
                return LUA_Status242;
              }
              LUA_StatusTypeDef LUA_Status243 = LUA_PRIVATE_PARSER_Yindex(ls, &key);
              if (LUA_Status243 != 0)
              {
                return LUA_Status243;
              }
              LUA_StatusTypeDef LUA_Status244 = LUA_CODE_IndexEd(fs, v, &key);
              if (LUA_Status244 != 0)
              {
                return LUA_Status244;
              }
              break;
            }

            case ':':
              ;
            {
              LUA_ExpdescTypeDef key;
              LUA_StatusTypeDef LUA_Status245 = LUA_LEX_Next(ls);
              if (LUA_Status245 != 0)
              {
                return LUA_Status245;
              }
              LUA_StatusTypeDef LUA_Status246 = LUA_PRIVATE_PARSER_Codename(ls, &key);
              if (LUA_Status246 != 0)
              {
                return LUA_Status246;
              }
              LUA_StatusTypeDef LUA_Status247 = LUA_CODE_Self(fs, v, &key);
              if (LUA_Status247 != 0)
              {
                return LUA_Status247;
              }
              LUA_StatusTypeDef LUA_Status248 = LUA_PRIVATE_PARSER_Funcargs(ls, v);
              if (LUA_Status248 != 0)
              {
                return LUA_Status248;
              }
              break;
            }

            case '(':
              ;

            case TK_STRING:
              ;

            case '{':
              ;
            {
              LUA_StatusTypeDef LUA_Status249 = LUA_CODE_Exp2NextReg(fs, v);
              if (LUA_Status249 != 0)
              {
                return LUA_Status249;
              }
              LUA_StatusTypeDef LUA_Status250 = LUA_PRIVATE_PARSER_Funcargs(ls, v);
              if (LUA_Status250 != 0)
              {
                return LUA_Status250;
              }
              break;
            }

            default:
              ;
              return 0;

          }
        }

      }
      LUA_Continue240:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Simpleexp(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  switch (ls->t.token)
  {
    {
      case TK_FLT:
        ;
      {
        LUA_PRIVATE_PARSER_Init_exp(v, VKFLT, 0);
        v->u.nval = ls->t.seminfo.r;
        break;
      }

      case TK_INT:
        ;
      {
        LUA_PRIVATE_PARSER_Init_exp(v, VKINT, 0);
        v->u.ival = ls->t.seminfo.i;
        break;
      }

      case TK_STRING:
        ;
      {
        LUA_PRIVATE_PARSER_Codestring(v, ls->t.seminfo.ts);
        break;
      }

      case TK_NIL:
        ;
      {
        LUA_PRIVATE_PARSER_Init_exp(v, VNIL, 0);
        break;
      }

      case TK_TRUE:
        ;
      {
        LUA_PRIVATE_PARSER_Init_exp(v, VTRUE, 0);
        break;
      }

      case TK_FALSE:
        ;
      {
        LUA_PRIVATE_PARSER_Init_exp(v, VFALSE, 0);
        break;
      }

      case TK_DOTS:
        ;
      {
        LUA_FuncStateTypeDef *fs = ls->fs;
        {
          if (!(fs->f->flag & (1 | 2)))
          {
            LUA_StatusTypeDef LUA_Status251 = LUA_LEX_SyntaxError(ls, "cannot use '...' outside a vararg function");
            if (LUA_Status251 != 0)
            {
              return LUA_Status251;
            }
          }
        }
        ;
        int LUA_Value252;
        LUA_StatusTypeDef LUA_Status253 = LUA_CODE_CodeABCk(&LUA_Value252, fs, OP_VARARG, 0, fs->f->numparams, 1, 0);
        if (LUA_Status253 != 0)
        {
          return LUA_Status253;
        }
        LUA_PRIVATE_PARSER_Init_exp(v, VVARARG, LUA_Value252);
        break;
      }

      case '{':
        ;
      {
        LUA_StatusTypeDef LUA_Status254 = LUA_PRIVATE_PARSER_Constructor(ls, v);
        if (LUA_Status254 != 0)
        {
          return LUA_Status254;
        }
        return 0;
      }

      case TK_FUNCTION:
        ;
      {
        LUA_StatusTypeDef LUA_Status255 = LUA_LEX_Next(ls);
        if (LUA_Status255 != 0)
        {
          return LUA_Status255;
        }
        LUA_StatusTypeDef LUA_Status256 = LUA_PRIVATE_PARSER_Body(ls, v, 0, ls->linenumber);
        if (LUA_Status256 != 0)
        {
          return LUA_Status256;
        }
        return 0;
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status257 = LUA_PRIVATE_PARSER_Suffixedexp(ls, v);
        if (LUA_Status257 != 0)
        {
          return LUA_Status257;
        }
        return 0;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status258 = LUA_LEX_Next(ls);
  if (LUA_Status258 != 0)
  {
    return LUA_Status258;
  }
  return 0;
}


static LUA_UnOprTypeDef LUA_PRIVATE_PARSER_Getunopr(int op)
{
  switch (op)
  {
    {
      case TK_NOT:
        ;
        return OPR_NOT;

      case '-':
        ;
        return OPR_MINUS;

      case '~':
        ;
        return OPR_BNOT;

      case '#':
        ;
        return OPR_LEN;

      default:
        ;
        return OPR_NOUNOPR;

    }
  }

}


static LUA_BinOprTypeDef LUA_PRIVATE_PARSER_Getbinopr(int op)
{
  switch (op)
  {
    {
      case '+':
        ;
        return OPR_ADD;

      case '-':
        ;
        return OPR_SUB;

      case '*':
        ;
        return OPR_MUL;

      case '%':
        ;
        return OPR_MOD;

      case '^':
        ;
        return OPR_POW;

      case '/':
        ;
        return OPR_DIV;

      case TK_IDIV:
        ;
        return OPR_IDIV;

      case '&':
        ;
        return OPR_BAND;

      case '|':
        ;
        return OPR_BOR;

      case '~':
        ;
        return OPR_BXOR;

      case TK_SHL:
        ;
        return OPR_SHL;

      case TK_SHR:
        ;
        return OPR_SHR;

      case TK_CONCAT:
        ;
        return OPR_CONCAT;

      case TK_NE:
        ;
        return OPR_NE;

      case TK_EQ:
        ;
        return OPR_EQ;

      case '<':
        ;
        return OPR_LT;

      case TK_LE:
        ;
        return OPR_LE;

      case '>':
        ;
        return OPR_GT;

      case TK_GE:
        ;
        return OPR_GE;

      case TK_AND:
        ;
        return OPR_AND;

      case TK_OR:
        ;
        return OPR_OR;

      default:
        ;
        return OPR_NOBINOPR;

    }
  }

}


static const struct 
{
  LUA_ByteTypeDef left;
  LUA_ByteTypeDef right;
} priority[] = {{10, 10}, {10, 10}, {11, 11}, {11, 11}, {14, 13}, {11, 11}, {11, 11}, {6, 6}, {4, 4}, {5, 5}, {7, 7}, {7, 7}, {9, 8}, {3, 3}, {3, 3}, {3, 3}, {3, 3}, {3, 3}, {3, 3}, {2, 2}, {1, 1}};
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Subexpr(LUA_BinOprTypeDef *pResult, LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v, int limit)
{
  LUA_BinOprTypeDef op;
  LUA_UnOprTypeDef uop;
  LUA_StatusTypeDef LUA_Status259 = LUA_STATE_IncCStack(ls->L);
  if (LUA_Status259 != 0)
  {
    return LUA_Status259;
  }
  uop = LUA_PRIVATE_PARSER_Getunopr(ls->t.token);
  if (uop != OPR_NOUNOPR)
  {
    {
      int line = ls->linenumber;
      LUA_StatusTypeDef LUA_Status260 = LUA_LEX_Next(ls);
      if (LUA_Status260 != 0)
      {
        return LUA_Status260;
      }
      LUA_BinOprTypeDef LUA_Value261;
      LUA_StatusTypeDef LUA_Status262 = LUA_PRIVATE_PARSER_Subexpr(&LUA_Value261, ls, v, 12);
      if (LUA_Status262 != 0)
      {
        return LUA_Status262;
      }
      LUA_Value261;
      LUA_StatusTypeDef LUA_Status263 = LUA_CODE_PRefIx(ls->fs, uop, v, line);
      if (LUA_Status263 != 0)
      {
        return LUA_Status263;
      }
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status264 = LUA_PRIVATE_PARSER_Simpleexp(ls, v);
    if (LUA_Status264 != 0)
    {
      return LUA_Status264;
    }
  }
  op = LUA_PRIVATE_PARSER_Getbinopr(ls->t.token);
  {
    while (1)
    {
      if (!((op != OPR_NOBINOPR) && (priority[op].left > limit)))
        break;
      {
        LUA_ExpdescTypeDef v2;
        LUA_BinOprTypeDef nextop;
        int line = ls->linenumber;
        LUA_StatusTypeDef LUA_Status266 = LUA_LEX_Next(ls);
        if (LUA_Status266 != 0)
        {
          return LUA_Status266;
        }
        LUA_StatusTypeDef LUA_Status267 = LUA_CODE_Infix(ls->fs, op, v);
        if (LUA_Status267 != 0)
        {
          return LUA_Status267;
        }
        LUA_BinOprTypeDef LUA_Value268;
        LUA_StatusTypeDef LUA_Status269 = LUA_PRIVATE_PARSER_Subexpr(&LUA_Value268, ls, &v2, priority[op].right);
        if (LUA_Status269 != 0)
        {
          return LUA_Status269;
        }
        nextop = LUA_Value268;
        LUA_StatusTypeDef LUA_Status270 = LUA_CODE_Posfix(ls->fs, op, v, &v2, line);
        if (LUA_Status270 != 0)
        {
          return LUA_Status270;
        }
        op = nextop;
      }
      LUA_Continue265:
      {
        ;
      }

    }

  }
  ls->L->nCcalls--;
  *pResult = op;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Expr(LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  LUA_BinOprTypeDef LUA_Value271;
  LUA_StatusTypeDef LUA_Status272 = LUA_PRIVATE_PARSER_Subexpr(&LUA_Value271, ls, v, 0);
  if (LUA_Status272 != 0)
  {
    return LUA_Status272;
  }
  LUA_Value271;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Block(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_BlockCntTypeDef bl;
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl, 0);
  LUA_StatusTypeDef LUA_Status273 = LUA_PRIVATE_PARSER_Statlist(ls);
  if (LUA_Status273 != 0)
  {
    return LUA_Status273;
  }
  LUA_StatusTypeDef LUA_Status274 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status274 != 0)
  {
    return LUA_Status274;
  }
  return 0;
}


struct LHS_assign
{
  struct LHS_assign *prev;
  LUA_ExpdescTypeDef v;
};
static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Check_conflict(LUA_LexStateTypeDef *ls, struct LHS_assign *lh, LUA_ExpdescTypeDef *v)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ByteTypeDef extra = fs->freereg;
  int conflict = 0;
  {
    while (1)
    {
      if (!lh)
        break;
      {
        if ((VINDEXED <= lh->v.k) && (lh->v.k <= VINDEXSTR))
        {
          {
            if (lh->v.k == VINDEXUP)
            {
              {
                if ((v->k == VUPVAL) && (lh->v.u.ind.t == v->u.info))
                {
                  {
                    conflict = 1;
                    lh->v.k = VINDEXSTR;
                    lh->v.u.ind.t = extra;
                  }
                }
              }
            }
            else
            {
              {
                if ((v->k == VLOCAL) && (lh->v.u.ind.t == v->u.var.ridx))
                {
                  {
                    conflict = 1;
                    lh->v.u.ind.t = extra;
                  }
                }
                if (((lh->v.k == VINDEXED) && (v->k == VLOCAL)) && (lh->v.u.ind.idx == v->u.var.ridx))
                {
                  {
                    conflict = 1;
                    lh->v.u.ind.idx = extra;
                  }
                }
              }
            }
          }
        }
      }
      LUA_Continue275:
      {
        lh = lh->prev;
      }

    }

  }
  if (conflict)
  {
    {
      if (v->k == VLOCAL)
      {
        int LUA_Value276;
        LUA_StatusTypeDef LUA_Status277 = LUA_CODE_CodeABCk(&LUA_Value276, fs, OP_MOVE, extra, v->u.var.ridx, 0, 0);
        if (LUA_Status277 != 0)
        {
          return LUA_Status277;
        }
        LUA_Value276;
      }
      else
      {
        int LUA_Value278;
        LUA_StatusTypeDef LUA_Status279 = LUA_CODE_CodeABCk(&LUA_Value278, fs, OP_GETUPVAL, extra, v->u.info, 0, 0);
        if (LUA_Status279 != 0)
        {
          return LUA_Status279;
        }
        LUA_Value278;
      }
      LUA_StatusTypeDef LUA_Status280 = LUA_CODE_Reserveregs(fs, 1);
      if (LUA_Status280 != 0)
      {
        return LUA_Status280;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Storevartop(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var)
{
  LUA_ExpdescTypeDef e;
  LUA_PRIVATE_PARSER_Init_exp(&e, VNONRELOC, fs->freereg - 1);
  LUA_StatusTypeDef LUA_Status281 = LUA_CODE_SToRevar(fs, var, &e);
  if (LUA_Status281 != 0)
  {
    return LUA_Status281;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Restassign(LUA_LexStateTypeDef *ls, struct LHS_assign *lh, int nvars)
{
  LUA_ExpdescTypeDef e;
  {
    if (!((VLOCAL <= lh->v.k) && (lh->v.k <= VINDEXSTR)))
    {
      LUA_StatusTypeDef LUA_Status282 = LUA_LEX_SyntaxError(ls, "syntax error");
      if (LUA_Status282 != 0)
      {
        return LUA_Status282;
      }
    }
  }
  ;
  LUA_StatusTypeDef LUA_Status283 = LUA_PRIVATE_PARSER_Check_readonly(ls, &lh->v);
  if (LUA_Status283 != 0)
  {
    return LUA_Status283;
  }
  int LUA_Value284;
  LUA_StatusTypeDef LUA_Status285 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value284, ls, ',');
  if (LUA_Status285 != 0)
  {
    return LUA_Status285;
  }
  if (LUA_Value284)
  {
    {
      struct LHS_assign nv;
      nv.prev = lh;
      LUA_StatusTypeDef LUA_Status286 = LUA_PRIVATE_PARSER_Suffixedexp(ls, &nv.v);
      if (LUA_Status286 != 0)
      {
        return LUA_Status286;
      }
      if (!((VINDEXED <= nv.v.k) && (nv.v.k <= VINDEXSTR)))
      {
        LUA_StatusTypeDef LUA_Status287 = LUA_PRIVATE_PARSER_Check_conflict(ls, lh, &nv.v);
        if (LUA_Status287 != 0)
        {
          return LUA_Status287;
        }
      }
      LUA_StatusTypeDef LUA_Status288 = LUA_STATE_IncCStack(ls->L);
      if (LUA_Status288 != 0)
      {
        return LUA_Status288;
      }
      LUA_StatusTypeDef LUA_Status289 = LUA_PRIVATE_PARSER_Restassign(ls, &nv, nvars + 1);
      if (LUA_Status289 != 0)
      {
        return LUA_Status289;
      }
      ls->L->nCcalls--;
    }
  }
  else
  {
    {
      int nexps;
      LUA_StatusTypeDef LUA_Status290 = LUA_PRIVATE_PARSER_Checknext(ls, '=');
      if (LUA_Status290 != 0)
      {
        return LUA_Status290;
      }
      int LUA_Value291;
      LUA_StatusTypeDef LUA_Status292 = LUA_PRIVATE_PARSER_Explist(&LUA_Value291, ls, &e);
      if (LUA_Status292 != 0)
      {
        return LUA_Status292;
      }
      nexps = LUA_Value291;
      if (nexps != nvars)
      {
        LUA_StatusTypeDef LUA_Status293 = LUA_PRIVATE_PARSER_Adjust_assign(ls, nvars, nexps, &e);
        if (LUA_Status293 != 0)
        {
          return LUA_Status293;
        }
      }
      else
      {
        {
          LUA_CODE_SetOneret(ls->fs, &e);
          LUA_StatusTypeDef LUA_Status294 = LUA_CODE_SToRevar(ls->fs, &lh->v, &e);
          if (LUA_Status294 != 0)
          {
            return LUA_Status294;
          }
          return 0;
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status295 = LUA_PRIVATE_PARSER_Storevartop(ls->fs, &lh->v);
  if (LUA_Status295 != 0)
  {
    return LUA_Status295;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Cond(int *pResult, LUA_LexStateTypeDef *ls)
{
  LUA_ExpdescTypeDef v;
  LUA_StatusTypeDef LUA_Status296 = LUA_PRIVATE_PARSER_Expr(ls, &v);
  if (LUA_Status296 != 0)
  {
    return LUA_Status296;
  }
  if (v.k == VNIL)
  {
    v.k = VFALSE;
  }
  LUA_StatusTypeDef LUA_Status297 = LUA_CODE_Goiftrue(ls->fs, &v);
  if (LUA_Status297 != 0)
  {
    return LUA_Status297;
  }
  *pResult = v.f;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Gotostat(LUA_LexStateTypeDef *ls, int line)
{
  LUA_TStringTypeDef *LUA_Value298;
  LUA_StatusTypeDef LUA_Status299 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value298, ls);
  if (LUA_Status299 != 0)
  {
    return LUA_Status299;
  }
  LUA_TStringTypeDef *name = LUA_Value298;
  int LUA_Value300;
  LUA_StatusTypeDef LUA_Status301 = LUA_PRIVATE_PARSER_Newgotoentry(&LUA_Value300, ls, name, line);
  if (LUA_Status301 != 0)
  {
    return LUA_Status301;
  }
  LUA_Value300;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Breakstat(LUA_LexStateTypeDef *ls, int line)
{
  LUA_BlockCntTypeDef *bl;
  {
    bl = ls->fs->bl;
    while (1)
    {
      if (!(bl != 0))
        break;
      {
        if (bl->isloop)
        {
          goto ok;
        }
      }
      LUA_Continue302:
      {
        bl = bl->previous;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status303 = LUA_LEX_SyntaxError(ls, "break outside loop");
  if (LUA_Status303 != 0)
  {
    return LUA_Status303;
  }
  ok:
  {
    bl->isloop = 2;
  }

  LUA_StatusTypeDef LUA_Status304 = LUA_LEX_Next(ls);
  if (LUA_Status304 != 0)
  {
    return LUA_Status304;
  }
  int LUA_Value305;
  LUA_StatusTypeDef LUA_Status306 = LUA_PRIVATE_PARSER_Newgotoentry(&LUA_Value305, ls, ls->brkn, line);
  if (LUA_Status306 != 0)
  {
    return LUA_Status306;
  }
  LUA_Value305;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Checkrepeated(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name)
{
  LUA_LabeldescTypeDef *lb = LUA_PRIVATE_PARSER_Findlabel(ls, name, ls->fs->firstlabel);
  if (__builtin_expect((lb != 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status307 = LUA_CODE_SemError(ls, "label '%s' already defined on line %d", (name->shrlen >= 0) ? ((char *) (&name->contents)) : (name->contents), lb->line);
    if (LUA_Status307 != 0)
    {
      return LUA_Status307;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Labelstat(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *name, int line)
{
  LUA_StatusTypeDef LUA_Status308 = LUA_PRIVATE_PARSER_Checknext(ls, TK_DBCOLON);
  if (LUA_Status308 != 0)
  {
    return LUA_Status308;
  }
  {
    while (1)
    {
      if (!((ls->t.token == ';') || (ls->t.token == TK_DBCOLON)))
        break;
      LUA_StatusTypeDef LUA_Status310 = LUA_PRIVATE_PARSER_Statement(ls);
      if (LUA_Status310 != 0)
      {
        return LUA_Status310;
      }
      LUA_Continue309:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status311 = LUA_PRIVATE_PARSER_Checkrepeated(ls, name);
  if (LUA_Status311 != 0)
  {
    return LUA_Status311;
  }
  LUA_StatusTypeDef LUA_Status312 = LUA_PRIVATE_PARSER_Createlabel(ls, name, line, LUA_PRIVATE_PARSER_Block_follow(ls, 0));
  if (LUA_Status312 != 0)
  {
    return LUA_Status312;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Whilestat(LUA_LexStateTypeDef *ls, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int whileinit;
  int condexit;
  LUA_BlockCntTypeDef bl;
  LUA_StatusTypeDef LUA_Status313 = LUA_LEX_Next(ls);
  if (LUA_Status313 != 0)
  {
    return LUA_Status313;
  }
  whileinit = LUA_CODE_GetLabel(fs);
  int LUA_Value314;
  LUA_StatusTypeDef LUA_Status315 = LUA_PRIVATE_PARSER_Cond(&LUA_Value314, ls);
  if (LUA_Status315 != 0)
  {
    return LUA_Status315;
  }
  condexit = LUA_Value314;
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl, 1);
  LUA_StatusTypeDef LUA_Status316 = LUA_PRIVATE_PARSER_Checknext(ls, TK_DO);
  if (LUA_Status316 != 0)
  {
    return LUA_Status316;
  }
  LUA_StatusTypeDef LUA_Status317 = LUA_PRIVATE_PARSER_Block(ls);
  if (LUA_Status317 != 0)
  {
    return LUA_Status317;
  }
  int LUA_Value318;
  LUA_StatusTypeDef LUA_Status319 = LUA_CODE_Jump(&LUA_Value318, fs);
  if (LUA_Status319 != 0)
  {
    return LUA_Status319;
  }
  LUA_StatusTypeDef LUA_Status320 = LUA_CODE_PAtChlIsT(fs, LUA_Value318, whileinit);
  if (LUA_Status320 != 0)
  {
    return LUA_Status320;
  }
  LUA_StatusTypeDef LUA_Status321 = LUA_PRIVATE_PARSER_Check_match(ls, TK_END, TK_WHILE, line);
  if (LUA_Status321 != 0)
  {
    return LUA_Status321;
  }
  LUA_StatusTypeDef LUA_Status322 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status322 != 0)
  {
    return LUA_Status322;
  }
  LUA_StatusTypeDef LUA_Status323 = LUA_CODE_PAtChToHere(fs, condexit);
  if (LUA_Status323 != 0)
  {
    return LUA_Status323;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Repeatstat(LUA_LexStateTypeDef *ls, int line)
{
  int condexit;
  LUA_FuncStateTypeDef *fs = ls->fs;
  int repeat_init = LUA_CODE_GetLabel(fs);
  LUA_BlockCntTypeDef bl1;
  LUA_BlockCntTypeDef bl2;
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl1, 1);
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl2, 0);
  LUA_StatusTypeDef LUA_Status324 = LUA_LEX_Next(ls);
  if (LUA_Status324 != 0)
  {
    return LUA_Status324;
  }
  LUA_StatusTypeDef LUA_Status325 = LUA_PRIVATE_PARSER_Statlist(ls);
  if (LUA_Status325 != 0)
  {
    return LUA_Status325;
  }
  LUA_StatusTypeDef LUA_Status326 = LUA_PRIVATE_PARSER_Check_match(ls, TK_UNTIL, TK_REPEAT, line);
  if (LUA_Status326 != 0)
  {
    return LUA_Status326;
  }
  int LUA_Value327;
  LUA_StatusTypeDef LUA_Status328 = LUA_PRIVATE_PARSER_Cond(&LUA_Value327, ls);
  if (LUA_Status328 != 0)
  {
    return LUA_Status328;
  }
  condexit = LUA_Value327;
  if (bl2.upval)
  {
    {
      int LUA_Value329;
      LUA_StatusTypeDef LUA_Status330 = LUA_CODE_Jump(&LUA_Value329, fs);
      if (LUA_Status330 != 0)
      {
        return LUA_Status330;
      }
      int exit = LUA_Value329;
      LUA_StatusTypeDef LUA_Status331 = LUA_CODE_PAtChToHere(fs, condexit);
      if (LUA_Status331 != 0)
      {
        return LUA_Status331;
      }
      int LUA_Value332;
      LUA_StatusTypeDef LUA_Status333 = LUA_CODE_CodeABCk(&LUA_Value332, fs, OP_CLOSE, LUA_PRIVATE_PARSER_Reglevel(fs, bl2.nactvar), 0, 0, 0);
      if (LUA_Status333 != 0)
      {
        return LUA_Status333;
      }
      LUA_Value332;
      int LUA_Value334;
      LUA_StatusTypeDef LUA_Status335 = LUA_CODE_Jump(&LUA_Value334, fs);
      if (LUA_Status335 != 0)
      {
        return LUA_Status335;
      }
      condexit = LUA_Value334;
      LUA_StatusTypeDef LUA_Status336 = LUA_CODE_PAtChToHere(fs, exit);
      if (LUA_Status336 != 0)
      {
        return LUA_Status336;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status337 = LUA_CODE_PAtChlIsT(fs, condexit, repeat_init);
  if (LUA_Status337 != 0)
  {
    return LUA_Status337;
  }
  LUA_StatusTypeDef LUA_Status338 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status338 != 0)
  {
    return LUA_Status338;
  }
  LUA_StatusTypeDef LUA_Status339 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status339 != 0)
  {
    return LUA_Status339;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Exp1(LUA_LexStateTypeDef *ls)
{
  LUA_ExpdescTypeDef e;
  LUA_StatusTypeDef LUA_Status340 = LUA_PRIVATE_PARSER_Expr(ls, &e);
  if (LUA_Status340 != 0)
  {
    return LUA_Status340;
  }
  LUA_StatusTypeDef LUA_Status341 = LUA_CODE_Exp2NextReg(ls->fs, &e);
  if (LUA_Status341 != 0)
  {
    return LUA_Status341;
  }
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Fixforjump(LUA_FuncStateTypeDef *fs, int pc, int dest, int back)
{
  LUA_InstructionTypeDef *jmp = &fs->f->code[pc];
  int offset = dest - (pc + 1);
  if (back)
  {
    offset = -offset;
  }
  if (__builtin_expect((offset > ((1 << ((8 + 8) + 1)) - 1)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status342 = LUA_LEX_SyntaxError(fs->ls, "control structure too long");
    if (LUA_Status342 != 0)
    {
      return LUA_Status342;
    }
  }
  *jmp = ((*jmp) & (~((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << ((0 + 7) + 8)))) | ((((LUA_InstructionTypeDef) offset) << ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << ((0 + 7) + 8)));
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Forbody(LUA_LexStateTypeDef *ls, int base, int line, int nvars, int isgen)
{
  static const LUA_OpCodeTypeDef forprep[2] = {OP_FORPREP, OP_TFORPREP};
  static const LUA_OpCodeTypeDef forloop[2] = {OP_FORLOOP, OP_TFORLOOP};
  LUA_BlockCntTypeDef bl;
  LUA_FuncStateTypeDef *fs = ls->fs;
  int prep;
  int endfor;
  LUA_StatusTypeDef LUA_Status343 = LUA_PRIVATE_PARSER_Checknext(ls, TK_DO);
  if (LUA_Status343 != 0)
  {
    return LUA_Status343;
  }
  int LUA_Value344;
  LUA_StatusTypeDef LUA_Status345 = LUA_CODE_CodeABx(&LUA_Value344, fs, forprep[isgen], base, 0);
  if (LUA_Status345 != 0)
  {
    return LUA_Status345;
  }
  prep = LUA_Value344;
  fs->freereg--;
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl, 0);
  LUA_StatusTypeDef LUA_Status346 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, nvars);
  if (LUA_Status346 != 0)
  {
    return LUA_Status346;
  }
  LUA_StatusTypeDef LUA_Status347 = LUA_CODE_Reserveregs(fs, nvars);
  if (LUA_Status347 != 0)
  {
    return LUA_Status347;
  }
  LUA_StatusTypeDef LUA_Status348 = LUA_PRIVATE_PARSER_Block(ls);
  if (LUA_Status348 != 0)
  {
    return LUA_Status348;
  }
  LUA_StatusTypeDef LUA_Status349 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status349 != 0)
  {
    return LUA_Status349;
  }
  LUA_StatusTypeDef LUA_Status350 = LUA_PRIVATE_PARSER_Fixforjump(fs, prep, LUA_CODE_GetLabel(fs), 0);
  if (LUA_Status350 != 0)
  {
    return LUA_Status350;
  }
  if (isgen)
  {
    {
      int LUA_Value351;
      LUA_StatusTypeDef LUA_Status352 = LUA_CODE_CodeABCk(&LUA_Value351, fs, OP_TFORCALL, base, 0, nvars, 0);
      if (LUA_Status352 != 0)
      {
        return LUA_Status352;
      }
      LUA_Value351;
      LUA_StatusTypeDef LUA_Status353 = LUA_CODE_Fixline(fs, line);
      if (LUA_Status353 != 0)
      {
        return LUA_Status353;
      }
    }
  }
  int LUA_Value354;
  LUA_StatusTypeDef LUA_Status355 = LUA_CODE_CodeABx(&LUA_Value354, fs, forloop[isgen], base, 0);
  if (LUA_Status355 != 0)
  {
    return LUA_Status355;
  }
  endfor = LUA_Value354;
  LUA_StatusTypeDef LUA_Status356 = LUA_PRIVATE_PARSER_Fixforjump(fs, endfor, prep + 1, 1);
  if (LUA_Status356 != 0)
  {
    return LUA_Status356;
  }
  LUA_StatusTypeDef LUA_Status357 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status357 != 0)
  {
    return LUA_Status357;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Fornum(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *varname, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int base = fs->freereg;
  LUA_TStringTypeDef *LUA_Value358;
  LUA_StatusTypeDef LUA_Status359 = LUA_LEX_NewString(&LUA_Value358, ls, "(for state)", ((sizeof("(for state)")) / (sizeof(char))) - 1);
  if (LUA_Status359 != 0)
  {
    return LUA_Status359;
  }
  int LUA_Value360;
  LUA_StatusTypeDef LUA_Status361 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value360, ls, LUA_Value358);
  if (LUA_Status361 != 0)
  {
    return LUA_Status361;
  }
  LUA_Value360;
  ;
  LUA_TStringTypeDef *LUA_Value362;
  LUA_StatusTypeDef LUA_Status363 = LUA_LEX_NewString(&LUA_Value362, ls, "(for state)", ((sizeof("(for state)")) / (sizeof(char))) - 1);
  if (LUA_Status363 != 0)
  {
    return LUA_Status363;
  }
  int LUA_Value364;
  LUA_StatusTypeDef LUA_Status365 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value364, ls, LUA_Value362);
  if (LUA_Status365 != 0)
  {
    return LUA_Status365;
  }
  LUA_Value364;
  ;
  int LUA_Value366;
  LUA_StatusTypeDef LUA_Status367 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value366, ls, varname, 1);
  if (LUA_Status367 != 0)
  {
    return LUA_Status367;
  }
  LUA_Value366;
  LUA_StatusTypeDef LUA_Status368 = LUA_PRIVATE_PARSER_Checknext(ls, '=');
  if (LUA_Status368 != 0)
  {
    return LUA_Status368;
  }
  LUA_StatusTypeDef LUA_Status369 = LUA_PRIVATE_PARSER_Exp1(ls);
  if (LUA_Status369 != 0)
  {
    return LUA_Status369;
  }
  LUA_StatusTypeDef LUA_Status370 = LUA_PRIVATE_PARSER_Checknext(ls, ',');
  if (LUA_Status370 != 0)
  {
    return LUA_Status370;
  }
  LUA_StatusTypeDef LUA_Status371 = LUA_PRIVATE_PARSER_Exp1(ls);
  if (LUA_Status371 != 0)
  {
    return LUA_Status371;
  }
  int LUA_Value372;
  LUA_StatusTypeDef LUA_Status373 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value372, ls, ',');
  if (LUA_Status373 != 0)
  {
    return LUA_Status373;
  }
  if (LUA_Value372)
  {
    LUA_StatusTypeDef LUA_Status374 = LUA_PRIVATE_PARSER_Exp1(ls);
    if (LUA_Status374 != 0)
    {
      return LUA_Status374;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status375 = LUA_CODE_Int(fs, fs->freereg, 1);
      if (LUA_Status375 != 0)
      {
        return LUA_Status375;
      }
      LUA_StatusTypeDef LUA_Status376 = LUA_CODE_Reserveregs(fs, 1);
      if (LUA_Status376 != 0)
      {
        return LUA_Status376;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status377 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, 2);
  if (LUA_Status377 != 0)
  {
    return LUA_Status377;
  }
  LUA_StatusTypeDef LUA_Status378 = LUA_PRIVATE_PARSER_Forbody(ls, base, line, 1, 0);
  if (LUA_Status378 != 0)
  {
    return LUA_Status378;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Forlist(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *indexname)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef e;
  int nvars = 4;
  int line;
  int base = fs->freereg;
  LUA_TStringTypeDef *LUA_Value379;
  LUA_StatusTypeDef LUA_Status380 = LUA_LEX_NewString(&LUA_Value379, ls, "(for state)", ((sizeof("(for state)")) / (sizeof(char))) - 1);
  if (LUA_Status380 != 0)
  {
    return LUA_Status380;
  }
  int LUA_Value381;
  LUA_StatusTypeDef LUA_Status382 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value381, ls, LUA_Value379);
  if (LUA_Status382 != 0)
  {
    return LUA_Status382;
  }
  LUA_Value381;
  ;
  LUA_TStringTypeDef *LUA_Value383;
  LUA_StatusTypeDef LUA_Status384 = LUA_LEX_NewString(&LUA_Value383, ls, "(for state)", ((sizeof("(for state)")) / (sizeof(char))) - 1);
  if (LUA_Status384 != 0)
  {
    return LUA_Status384;
  }
  int LUA_Value385;
  LUA_StatusTypeDef LUA_Status386 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value385, ls, LUA_Value383);
  if (LUA_Status386 != 0)
  {
    return LUA_Status386;
  }
  LUA_Value385;
  ;
  LUA_TStringTypeDef *LUA_Value387;
  LUA_StatusTypeDef LUA_Status388 = LUA_LEX_NewString(&LUA_Value387, ls, "(for state)", ((sizeof("(for state)")) / (sizeof(char))) - 1);
  if (LUA_Status388 != 0)
  {
    return LUA_Status388;
  }
  int LUA_Value389;
  LUA_StatusTypeDef LUA_Status390 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value389, ls, LUA_Value387);
  if (LUA_Status390 != 0)
  {
    return LUA_Status390;
  }
  LUA_Value389;
  ;
  int LUA_Value391;
  LUA_StatusTypeDef LUA_Status392 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value391, ls, indexname, 1);
  if (LUA_Status392 != 0)
  {
    return LUA_Status392;
  }
  LUA_Value391;
  {
    while (1)
    {
      int LUA_Value398;
      LUA_StatusTypeDef LUA_Status399 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value398, ls, ',');
      if (LUA_Status399 != 0)
      {
        return LUA_Status399;
      }
      if (!LUA_Value398)
        break;
      {
        LUA_TStringTypeDef *LUA_Value394;
        LUA_StatusTypeDef LUA_Status395 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value394, ls);
        if (LUA_Status395 != 0)
        {
          return LUA_Status395;
        }
        int LUA_Value396;
        LUA_StatusTypeDef LUA_Status397 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value396, ls, LUA_Value394);
        if (LUA_Status397 != 0)
        {
          return LUA_Status397;
        }
        LUA_Value396;
        nvars++;
      }
      LUA_Continue393:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status400 = LUA_PRIVATE_PARSER_Checknext(ls, TK_IN);
  if (LUA_Status400 != 0)
  {
    return LUA_Status400;
  }
  line = ls->linenumber;
  int LUA_Value401;
  LUA_StatusTypeDef LUA_Status402 = LUA_PRIVATE_PARSER_Explist(&LUA_Value401, ls, &e);
  if (LUA_Status402 != 0)
  {
    return LUA_Status402;
  }
  LUA_StatusTypeDef LUA_Status403 = LUA_PRIVATE_PARSER_Adjust_assign(ls, 4, LUA_Value401, &e);
  if (LUA_Status403 != 0)
  {
    return LUA_Status403;
  }
  LUA_StatusTypeDef LUA_Status404 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, 3);
  if (LUA_Status404 != 0)
  {
    return LUA_Status404;
  }
  LUA_PRIVATE_PARSER_Marktobeclosed(fs);
  LUA_StatusTypeDef LUA_Status405 = LUA_CODE_CheckStack(fs, 2);
  if (LUA_Status405 != 0)
  {
    return LUA_Status405;
  }
  LUA_StatusTypeDef LUA_Status406 = LUA_PRIVATE_PARSER_Forbody(ls, base, line, nvars - 3, 1);
  if (LUA_Status406 != 0)
  {
    return LUA_Status406;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Forstat(LUA_LexStateTypeDef *ls, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_TStringTypeDef *varname;
  LUA_BlockCntTypeDef bl;
  LUA_PRIVATE_PARSER_Enterblock(fs, &bl, 1);
  LUA_StatusTypeDef LUA_Status407 = LUA_LEX_Next(ls);
  if (LUA_Status407 != 0)
  {
    return LUA_Status407;
  }
  LUA_TStringTypeDef *LUA_Value408;
  LUA_StatusTypeDef LUA_Status409 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value408, ls);
  if (LUA_Status409 != 0)
  {
    return LUA_Status409;
  }
  varname = LUA_Value408;
  switch (ls->t.token)
  {
    {
      case '=':
        ;
        LUA_StatusTypeDef LUA_Status410 = LUA_PRIVATE_PARSER_Fornum(ls, varname, line);
        if (LUA_Status410 != 0)
      {
        return LUA_Status410;
      }
        break;

      case ',':
        ;

      case TK_IN:
        ;
        LUA_StatusTypeDef LUA_Status411 = LUA_PRIVATE_PARSER_Forlist(ls, varname);
        if (LUA_Status411 != 0)
      {
        return LUA_Status411;
      }
        break;

      default:
        ;
        LUA_StatusTypeDef LUA_Status412 = LUA_LEX_SyntaxError(ls, "'=' or 'in' expected");
        if (LUA_Status412 != 0)
      {
        return LUA_Status412;
      }

    }
  }

  LUA_StatusTypeDef LUA_Status413 = LUA_PRIVATE_PARSER_Check_match(ls, TK_END, TK_FOR, line);
  if (LUA_Status413 != 0)
  {
    return LUA_Status413;
  }
  LUA_StatusTypeDef LUA_Status414 = LUA_PRIVATE_PARSER_Leaveblock(fs);
  if (LUA_Status414 != 0)
  {
    return LUA_Status414;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Test_then_block(LUA_LexStateTypeDef *ls, int *escapelist)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int condtrue;
  LUA_StatusTypeDef LUA_Status415 = LUA_LEX_Next(ls);
  if (LUA_Status415 != 0)
  {
    return LUA_Status415;
  }
  int LUA_Value416;
  LUA_StatusTypeDef LUA_Status417 = LUA_PRIVATE_PARSER_Cond(&LUA_Value416, ls);
  if (LUA_Status417 != 0)
  {
    return LUA_Status417;
  }
  condtrue = LUA_Value416;
  LUA_StatusTypeDef LUA_Status418 = LUA_PRIVATE_PARSER_Checknext(ls, TK_THEN);
  if (LUA_Status418 != 0)
  {
    return LUA_Status418;
  }
  LUA_StatusTypeDef LUA_Status419 = LUA_PRIVATE_PARSER_Block(ls);
  if (LUA_Status419 != 0)
  {
    return LUA_Status419;
  }
  if ((ls->t.token == TK_ELSE) || (ls->t.token == TK_ELSEIF))
  {
    int LUA_Value420;
    LUA_StatusTypeDef LUA_Status421 = LUA_CODE_Jump(&LUA_Value420, fs);
    if (LUA_Status421 != 0)
    {
      return LUA_Status421;
    }
    LUA_StatusTypeDef LUA_Status422 = LUA_CODE_Concat(fs, escapelist, LUA_Value420);
    if (LUA_Status422 != 0)
    {
      return LUA_Status422;
    }
  }
  LUA_StatusTypeDef LUA_Status423 = LUA_CODE_PAtChToHere(fs, condtrue);
  if (LUA_Status423 != 0)
  {
    return LUA_Status423;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Ifstat(LUA_LexStateTypeDef *ls, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int escapelist = -1;
  LUA_StatusTypeDef LUA_Status424 = LUA_PRIVATE_PARSER_Test_then_block(ls, &escapelist);
  if (LUA_Status424 != 0)
  {
    return LUA_Status424;
  }
  {
    while (1)
    {
      if (!(ls->t.token == TK_ELSEIF))
        break;
      LUA_StatusTypeDef LUA_Status426 = LUA_PRIVATE_PARSER_Test_then_block(ls, &escapelist);
      if (LUA_Status426 != 0)
      {
        return LUA_Status426;
      }
      LUA_Continue425:
      {
        ;
      }

    }

  }
  int LUA_Value427;
  LUA_StatusTypeDef LUA_Status428 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value427, ls, TK_ELSE);
  if (LUA_Status428 != 0)
  {
    return LUA_Status428;
  }
  if (LUA_Value427)
  {
    LUA_StatusTypeDef LUA_Status429 = LUA_PRIVATE_PARSER_Block(ls);
    if (LUA_Status429 != 0)
    {
      return LUA_Status429;
    }
  }
  LUA_StatusTypeDef LUA_Status430 = LUA_PRIVATE_PARSER_Check_match(ls, TK_END, TK_IF, line);
  if (LUA_Status430 != 0)
  {
    return LUA_Status430;
  }
  LUA_StatusTypeDef LUA_Status431 = LUA_CODE_PAtChToHere(fs, escapelist);
  if (LUA_Status431 != 0)
  {
    return LUA_Status431;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Localfunc(LUA_LexStateTypeDef *ls)
{
  LUA_ExpdescTypeDef b;
  LUA_FuncStateTypeDef *fs = ls->fs;
  int fvar = fs->nactvar;
  LUA_TStringTypeDef *LUA_Value432;
  LUA_StatusTypeDef LUA_Status433 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value432, ls);
  if (LUA_Status433 != 0)
  {
    return LUA_Status433;
  }
  int LUA_Value434;
  LUA_StatusTypeDef LUA_Status435 = LUA_PRIVATE_PARSER_New_localvar(&LUA_Value434, ls, LUA_Value432);
  if (LUA_Status435 != 0)
  {
    return LUA_Status435;
  }
  LUA_Value434;
  LUA_StatusTypeDef LUA_Status436 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, 1);
  if (LUA_Status436 != 0)
  {
    return LUA_Status436;
  }
  LUA_StatusTypeDef LUA_Status437 = LUA_PRIVATE_PARSER_Body(ls, &b, 0, ls->linenumber);
  if (LUA_Status437 != 0)
  {
    return LUA_Status437;
  }
  LUA_PRIVATE_PARSER_Localdebuginfo(fs, fvar)->startpc = fs->pc;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Getvarattribute(LUA_ByteTypeDef *pResult, LUA_LexStateTypeDef *ls, LUA_ByteTypeDef df)
{
  int LUA_Value438;
  LUA_StatusTypeDef LUA_Status439 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value438, ls, '<');
  if (LUA_Status439 != 0)
  {
    return LUA_Status439;
  }
  if (LUA_Value438)
  {
    {
      LUA_TStringTypeDef *LUA_Value440;
      LUA_StatusTypeDef LUA_Status441 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value440, ls);
      if (LUA_Status441 != 0)
      {
        return LUA_Status441;
      }
      LUA_TStringTypeDef *ts = LUA_Value440;
      const char *attr = (ts->shrlen >= 0) ? ((char *) (&ts->contents)) : (ts->contents);
      LUA_StatusTypeDef LUA_Status442 = LUA_PRIVATE_PARSER_Checknext(ls, '>');
      if (LUA_Status442 != 0)
      {
        return LUA_Status442;
      }
      if (strcmp(attr, "const") == 0)
      {
        *pResult = 1;
        return 0;
      }
      else
      {
        if (strcmp(attr, "close") == 0)
        {
          *pResult = 3;
          return 0;
        }
        else
        {
          LUA_StatusTypeDef LUA_Status443 = LUA_CODE_SemError(ls, "unknown attribute '%s'", attr);
          if (LUA_Status443 != 0)
          {
            return LUA_Status443;
          }
        }
      }
    }
  }
  *pResult = df;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Checktoclose(LUA_FuncStateTypeDef *fs, int level)
{
  if (level != (-1))
  {
    {
      LUA_PRIVATE_PARSER_Marktobeclosed(fs);
      int LUA_Value444;
      LUA_StatusTypeDef LUA_Status445 = LUA_CODE_CodeABCk(&LUA_Value444, fs, OP_TBC, LUA_PRIVATE_PARSER_Reglevel(fs, level), 0, 0, 0);
      if (LUA_Status445 != 0)
      {
        return LUA_Status445;
      }
      LUA_Value444;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Localstat(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int toclose = -1;
  LUA_VardescTypeDef *var;
  int vidx;
  int nvars = 0;
  int nexps;
  LUA_ExpdescTypeDef e;
  LUA_ByteTypeDef LUA_Value446;
  LUA_StatusTypeDef LUA_Status447 = LUA_PRIVATE_PARSER_Getvarattribute(&LUA_Value446, ls, 0);
  if (LUA_Status447 != 0)
  {
    return LUA_Status447;
  }
  LUA_ByteTypeDef defkind = LUA_Value446;
  while (1)
  {
    {
      LUA_TStringTypeDef *LUA_Value449;
      LUA_StatusTypeDef LUA_Status450 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value449, ls);
      if (LUA_Status450 != 0)
      {
        return LUA_Status450;
      }
      LUA_TStringTypeDef *vname = LUA_Value449;
      LUA_ByteTypeDef LUA_Value451;
      LUA_StatusTypeDef LUA_Status452 = LUA_PRIVATE_PARSER_Getvarattribute(&LUA_Value451, ls, defkind);
      if (LUA_Status452 != 0)
      {
        return LUA_Status452;
      }
      LUA_ByteTypeDef kind = LUA_Value451;
      int LUA_Value453;
      LUA_StatusTypeDef LUA_Status454 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value453, ls, vname, kind);
      if (LUA_Status454 != 0)
      {
        return LUA_Status454;
      }
      vidx = LUA_Value453;
      if (kind == 3)
      {
        {
          if (toclose != (-1))
          {
            LUA_StatusTypeDef LUA_Status455 = LUA_CODE_SemError(ls, "multiple to-be-closed variables in local list");
            if (LUA_Status455 != 0)
            {
              return LUA_Status455;
            }
          }
          toclose = fs->nactvar + nvars;
        }
      }
      nvars++;
    }
    LUA_Continue448:
    {
      int LUA_Value456;
      LUA_StatusTypeDef LUA_Status457 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value456, ls, ',');
      if (LUA_Status457 != 0)
      {
        return LUA_Status457;
      }
      if (!LUA_Value456)
        break;
    }

  }

  int LUA_Value458;
  LUA_StatusTypeDef LUA_Status459 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value458, ls, '=');
  if (LUA_Status459 != 0)
  {
    return LUA_Status459;
  }
  if (LUA_Value458)
  {
    int LUA_Value460;
    LUA_StatusTypeDef LUA_Status461 = LUA_PRIVATE_PARSER_Explist(&LUA_Value460, ls, &e);
    if (LUA_Status461 != 0)
    {
      return LUA_Status461;
    }
    nexps = LUA_Value460;
  }
  else
  {
    {
      e.k = VVOID;
      nexps = 0;
    }
  }
  var = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, vidx);
  if (((nvars == nexps) && (var->vd.kind == 1)) && LUA_CODE_Exp2const(fs, &e, &var->k))
  {
    {
      var->vd.kind = 4;
      LUA_StatusTypeDef LUA_Status462 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, nvars - 1);
      if (LUA_Status462 != 0)
      {
        return LUA_Status462;
      }
      fs->nactvar++;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status463 = LUA_PRIVATE_PARSER_Adjust_assign(ls, nvars, nexps, &e);
      if (LUA_Status463 != 0)
      {
        return LUA_Status463;
      }
      LUA_StatusTypeDef LUA_Status464 = LUA_PRIVATE_PARSER_Adjustlocalvars(ls, nvars);
      if (LUA_Status464 != 0)
      {
        return LUA_Status464;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status465 = LUA_PRIVATE_PARSER_Checktoclose(fs, toclose);
  if (LUA_Status465 != 0)
  {
    return LUA_Status465;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Getglobalattribute(LUA_ByteTypeDef *pResult, LUA_LexStateTypeDef *ls, LUA_ByteTypeDef df)
{
  LUA_ByteTypeDef LUA_Value466;
  LUA_StatusTypeDef LUA_Status467 = LUA_PRIVATE_PARSER_Getvarattribute(&LUA_Value466, ls, df);
  if (LUA_Status467 != 0)
  {
    return LUA_Status467;
  }
  LUA_ByteTypeDef kind = LUA_Value466;
  switch (kind)
  {
    {
      case 3:
        ;
        LUA_StatusTypeDef LUA_Status468 = LUA_CODE_SemError(ls, "global variables cannot be to-be-closed");
        if (LUA_Status468 != 0)
      {
        return LUA_Status468;
      }
        *pResult = kind;
        return 0;

      case 1:
        ;
        *pResult = 6;
        return 0;

      default:
        ;
        *pResult = kind;
        return 0;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Checkglobal(LUA_LexStateTypeDef *ls, LUA_TStringTypeDef *varname, int line)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef var;
  int k;
  LUA_StatusTypeDef LUA_Status469 = LUA_PRIVATE_PARSER_Buildglobal(ls, varname, &var);
  if (LUA_Status469 != 0)
  {
    return LUA_Status469;
  }
  k = var.u.ind.keystr;
  LUA_StatusTypeDef LUA_Status470 = LUA_CODE_CodeCheckGlobal(fs, &var, k, line);
  if (LUA_Status470 != 0)
  {
    return LUA_Status470;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Initglobal(LUA_LexStateTypeDef *ls, int nvars, int firstidx, int n, int line)
{
  if (n == nvars)
  {
    {
      LUA_ExpdescTypeDef e;
      int LUA_Value471;
      LUA_StatusTypeDef LUA_Status472 = LUA_PRIVATE_PARSER_Explist(&LUA_Value471, ls, &e);
      if (LUA_Status472 != 0)
      {
        return LUA_Status472;
      }
      int nexps = LUA_Value471;
      LUA_StatusTypeDef LUA_Status473 = LUA_PRIVATE_PARSER_Adjust_assign(ls, nvars, nexps, &e);
      if (LUA_Status473 != 0)
      {
        return LUA_Status473;
      }
    }
  }
  else
  {
    {
      LUA_FuncStateTypeDef *fs = ls->fs;
      LUA_ExpdescTypeDef var;
      LUA_TStringTypeDef *varname = LUA_PRIVATE_PARSER_Getlocalvardesc(fs, firstidx + n)->vd.name;
      LUA_StatusTypeDef LUA_Status474 = LUA_PRIVATE_PARSER_Buildglobal(ls, varname, &var);
      if (LUA_Status474 != 0)
      {
        return LUA_Status474;
      }
      LUA_StatusTypeDef LUA_Status475 = LUA_STATE_IncCStack(ls->L);
      if (LUA_Status475 != 0)
      {
        return LUA_Status475;
      }
      LUA_StatusTypeDef LUA_Status476 = LUA_PRIVATE_PARSER_Initglobal(ls, nvars, firstidx, n + 1, line);
      if (LUA_Status476 != 0)
      {
        return LUA_Status476;
      }
      ls->L->nCcalls--;
      LUA_StatusTypeDef LUA_Status477 = LUA_PRIVATE_PARSER_Checkglobal(ls, varname, line);
      if (LUA_Status477 != 0)
      {
        return LUA_Status477;
      }
      LUA_StatusTypeDef LUA_Status478 = LUA_PRIVATE_PARSER_Storevartop(fs, &var);
      if (LUA_Status478 != 0)
      {
        return LUA_Status478;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Globalnames(LUA_LexStateTypeDef *ls, LUA_ByteTypeDef defkind)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  int nvars = 0;
  int lastidx;
  while (1)
  {
    {
      LUA_TStringTypeDef *LUA_Value480;
      LUA_StatusTypeDef LUA_Status481 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value480, ls);
      if (LUA_Status481 != 0)
      {
        return LUA_Status481;
      }
      LUA_TStringTypeDef *vname = LUA_Value480;
      LUA_ByteTypeDef LUA_Value482;
      LUA_StatusTypeDef LUA_Status483 = LUA_PRIVATE_PARSER_Getglobalattribute(&LUA_Value482, ls, defkind);
      if (LUA_Status483 != 0)
      {
        return LUA_Status483;
      }
      LUA_ByteTypeDef kind = LUA_Value482;
      int LUA_Value484;
      LUA_StatusTypeDef LUA_Status485 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value484, ls, vname, kind);
      if (LUA_Status485 != 0)
      {
        return LUA_Status485;
      }
      lastidx = LUA_Value484;
      nvars++;
    }
    LUA_Continue479:
    {
      int LUA_Value486;
      LUA_StatusTypeDef LUA_Status487 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value486, ls, ',');
      if (LUA_Status487 != 0)
      {
        return LUA_Status487;
      }
      if (!LUA_Value486)
        break;
    }

  }

  int LUA_Value488;
  LUA_StatusTypeDef LUA_Status489 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value488, ls, '=');
  if (LUA_Status489 != 0)
  {
    return LUA_Status489;
  }
  if (LUA_Value488)
  {
    LUA_StatusTypeDef LUA_Status490 = LUA_PRIVATE_PARSER_Initglobal(ls, nvars, (lastidx - nvars) + 1, 0, ls->linenumber);
    if (LUA_Status490 != 0)
    {
      return LUA_Status490;
    }
  }
  fs->nactvar = (short) (fs->nactvar + nvars);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Globalstat(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ByteTypeDef LUA_Value491;
  LUA_StatusTypeDef LUA_Status492 = LUA_PRIVATE_PARSER_Getglobalattribute(&LUA_Value491, ls, 5);
  if (LUA_Status492 != 0)
  {
    return LUA_Status492;
  }
  LUA_ByteTypeDef defkind = LUA_Value491;
  int LUA_Value493;
  LUA_StatusTypeDef LUA_Status494 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value493, ls, '*');
  if (LUA_Status494 != 0)
  {
    return LUA_Status494;
  }
  if (!LUA_Value493)
  {
    LUA_StatusTypeDef LUA_Status495 = LUA_PRIVATE_PARSER_Globalnames(ls, defkind);
    if (LUA_Status495 != 0)
    {
      return LUA_Status495;
    }
  }
  else
  {
    {
      int LUA_Value496;
      LUA_StatusTypeDef LUA_Status497 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value496, ls, 0, defkind);
      if (LUA_Status497 != 0)
      {
        return LUA_Status497;
      }
      LUA_Value496;
      fs->nactvar++;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Globalfunc(LUA_LexStateTypeDef *ls, int line)
{
  LUA_ExpdescTypeDef var;
  LUA_ExpdescTypeDef b;
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_TStringTypeDef *LUA_Value498;
  LUA_StatusTypeDef LUA_Status499 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value498, ls);
  if (LUA_Status499 != 0)
  {
    return LUA_Status499;
  }
  LUA_TStringTypeDef *fname = LUA_Value498;
  int LUA_Value500;
  LUA_StatusTypeDef LUA_Status501 = LUA_PRIVATE_PARSER_New_varkind(&LUA_Value500, ls, fname, 5);
  if (LUA_Status501 != 0)
  {
    return LUA_Status501;
  }
  LUA_Value500;
  fs->nactvar++;
  LUA_StatusTypeDef LUA_Status502 = LUA_PRIVATE_PARSER_Buildglobal(ls, fname, &var);
  if (LUA_Status502 != 0)
  {
    return LUA_Status502;
  }
  LUA_StatusTypeDef LUA_Status503 = LUA_PRIVATE_PARSER_Body(ls, &b, 0, ls->linenumber);
  if (LUA_Status503 != 0)
  {
    return LUA_Status503;
  }
  LUA_StatusTypeDef LUA_Status504 = LUA_PRIVATE_PARSER_Checkglobal(ls, fname, line);
  if (LUA_Status504 != 0)
  {
    return LUA_Status504;
  }
  LUA_StatusTypeDef LUA_Status505 = LUA_CODE_SToRevar(fs, &var, &b);
  if (LUA_Status505 != 0)
  {
    return LUA_Status505;
  }
  LUA_StatusTypeDef LUA_Status506 = LUA_CODE_Fixline(fs, line);
  if (LUA_Status506 != 0)
  {
    return LUA_Status506;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Globalstatfunc(LUA_LexStateTypeDef *ls, int line)
{
  LUA_StatusTypeDef LUA_Status507 = LUA_LEX_Next(ls);
  if (LUA_Status507 != 0)
  {
    return LUA_Status507;
  }
  int LUA_Value508;
  LUA_StatusTypeDef LUA_Status509 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value508, ls, TK_FUNCTION);
  if (LUA_Status509 != 0)
  {
    return LUA_Status509;
  }
  if (LUA_Value508)
  {
    LUA_StatusTypeDef LUA_Status510 = LUA_PRIVATE_PARSER_Globalfunc(ls, line);
    if (LUA_Status510 != 0)
    {
      return LUA_Status510;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status511 = LUA_PRIVATE_PARSER_Globalstat(ls);
    if (LUA_Status511 != 0)
    {
      return LUA_Status511;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Funcname(int *pResult, LUA_LexStateTypeDef *ls, LUA_ExpdescTypeDef *v)
{
  int ismethod = 0;
  LUA_StatusTypeDef LUA_Status512 = LUA_PRIVATE_PARSER_Singlevar(ls, v);
  if (LUA_Status512 != 0)
  {
    return LUA_Status512;
  }
  {
    while (1)
    {
      if (!(ls->t.token == '.'))
        break;
      LUA_StatusTypeDef LUA_Status514 = LUA_PRIVATE_PARSER_Fieldsel(ls, v);
      if (LUA_Status514 != 0)
      {
        return LUA_Status514;
      }
      LUA_Continue513:
      {
        ;
      }

    }

  }
  if (ls->t.token == ':')
  {
    {
      ismethod = 1;
      LUA_StatusTypeDef LUA_Status515 = LUA_PRIVATE_PARSER_Fieldsel(ls, v);
      if (LUA_Status515 != 0)
      {
        return LUA_Status515;
      }
    }
  }
  *pResult = ismethod;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Funcstat(LUA_LexStateTypeDef *ls, int line)
{
  int ismethod;
  LUA_ExpdescTypeDef v;
  LUA_ExpdescTypeDef b;
  LUA_StatusTypeDef LUA_Status516 = LUA_LEX_Next(ls);
  if (LUA_Status516 != 0)
  {
    return LUA_Status516;
  }
  int LUA_Value517;
  LUA_StatusTypeDef LUA_Status518 = LUA_PRIVATE_PARSER_Funcname(&LUA_Value517, ls, &v);
  if (LUA_Status518 != 0)
  {
    return LUA_Status518;
  }
  ismethod = LUA_Value517;
  LUA_StatusTypeDef LUA_Status519 = LUA_PRIVATE_PARSER_Check_readonly(ls, &v);
  if (LUA_Status519 != 0)
  {
    return LUA_Status519;
  }
  LUA_StatusTypeDef LUA_Status520 = LUA_PRIVATE_PARSER_Body(ls, &b, ismethod, line);
  if (LUA_Status520 != 0)
  {
    return LUA_Status520;
  }
  LUA_StatusTypeDef LUA_Status521 = LUA_CODE_SToRevar(ls->fs, &v, &b);
  if (LUA_Status521 != 0)
  {
    return LUA_Status521;
  }
  LUA_StatusTypeDef LUA_Status522 = LUA_CODE_Fixline(ls->fs, line);
  if (LUA_Status522 != 0)
  {
    return LUA_Status522;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Exprstat(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  struct LHS_assign v;
  LUA_StatusTypeDef LUA_Status523 = LUA_PRIVATE_PARSER_Suffixedexp(ls, &v.v);
  if (LUA_Status523 != 0)
  {
    return LUA_Status523;
  }
  if ((ls->t.token == '=') || (ls->t.token == ','))
  {
    {
      v.prev = 0;
      LUA_StatusTypeDef LUA_Status524 = LUA_PRIVATE_PARSER_Restassign(ls, &v, 1);
      if (LUA_Status524 != 0)
      {
        return LUA_Status524;
      }
    }
  }
  else
  {
    {
      LUA_InstructionTypeDef *inst;
      {
        if (!(v.v.k == VCALL))
        {
          LUA_StatusTypeDef LUA_Status525 = LUA_LEX_SyntaxError(ls, "syntax error");
          if (LUA_Status525 != 0)
          {
            return LUA_Status525;
          }
        }
      }
      ;
      inst = &fs->f->code[(&v.v)->u.info];
      *inst = ((*inst) & (~((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)))) | ((((LUA_InstructionTypeDef) 1) << ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << ((((0 + 7) + 8) + 1) + 8)));
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Retstat(LUA_LexStateTypeDef *ls)
{
  LUA_FuncStateTypeDef *fs = ls->fs;
  LUA_ExpdescTypeDef e;
  int nret;
  int first = LUA_PARSE_NvarStack(fs);
  if (LUA_PRIVATE_PARSER_Block_follow(ls, 1) || (ls->t.token == ';'))
  {
    nret = 0;
  }
  else
  {
    {
      int LUA_Value526;
      LUA_StatusTypeDef LUA_Status527 = LUA_PRIVATE_PARSER_Explist(&LUA_Value526, ls, &e);
      if (LUA_Status527 != 0)
      {
        return LUA_Status527;
      }
      nret = LUA_Value526;
      if ((e.k == VCALL) || (e.k == VVARARG))
      {
        {
          LUA_StatusTypeDef LUA_Status528 = LUA_CODE_SetReturns(fs, &e, -1);
          if (LUA_Status528 != 0)
          {
            return LUA_Status528;
          }
          if (((e.k == VCALL) && (nret == 1)) && (!fs->bl->insidetbc))
          {
            {
              fs->f->code[(&e)->u.info] = (fs->f->code[(&e)->u.info] & (~((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) | ((((LUA_InstructionTypeDef) OP_TAILCALL) << 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
              (void) 0;
            }
          }
          nret = -1;
        }
      }
      else
      {
        {
          if (nret == 1)
          {
            int LUA_Value529;
            LUA_StatusTypeDef LUA_Status530 = LUA_CODE_Exp2AnyReg(&LUA_Value529, fs, &e);
            if (LUA_Status530 != 0)
            {
              return LUA_Status530;
            }
            first = LUA_Value529;
          }
          else
          {
            {
              LUA_StatusTypeDef LUA_Status531 = LUA_CODE_Exp2NextReg(fs, &e);
              if (LUA_Status531 != 0)
              {
                return LUA_Status531;
              }
              (void) 0;
            }
          }
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status532 = LUA_CODE_Ret(fs, first, nret);
  if (LUA_Status532 != 0)
  {
    return LUA_Status532;
  }
  int LUA_Value533;
  LUA_StatusTypeDef LUA_Status534 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value533, ls, ';');
  if (LUA_Status534 != 0)
  {
    return LUA_Status534;
  }
  LUA_Value533;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Statement(LUA_LexStateTypeDef *ls)
{
  int line = ls->linenumber;
  LUA_StatusTypeDef LUA_Status535 = LUA_STATE_IncCStack(ls->L);
  if (LUA_Status535 != 0)
  {
    return LUA_Status535;
  }
  switch (ls->t.token)
  {
    {
      case ';':
        ;
      {
        LUA_StatusTypeDef LUA_Status536 = LUA_LEX_Next(ls);
        if (LUA_Status536 != 0)
        {
          return LUA_Status536;
        }
        break;
      }

      case TK_IF:
        ;
      {
        LUA_StatusTypeDef LUA_Status537 = LUA_PRIVATE_PARSER_Ifstat(ls, line);
        if (LUA_Status537 != 0)
        {
          return LUA_Status537;
        }
        break;
      }

      case TK_WHILE:
        ;
      {
        LUA_StatusTypeDef LUA_Status538 = LUA_PRIVATE_PARSER_Whilestat(ls, line);
        if (LUA_Status538 != 0)
        {
          return LUA_Status538;
        }
        break;
      }

      case TK_DO:
        ;
      {
        LUA_StatusTypeDef LUA_Status539 = LUA_LEX_Next(ls);
        if (LUA_Status539 != 0)
        {
          return LUA_Status539;
        }
        LUA_StatusTypeDef LUA_Status540 = LUA_PRIVATE_PARSER_Block(ls);
        if (LUA_Status540 != 0)
        {
          return LUA_Status540;
        }
        LUA_StatusTypeDef LUA_Status541 = LUA_PRIVATE_PARSER_Check_match(ls, TK_END, TK_DO, line);
        if (LUA_Status541 != 0)
        {
          return LUA_Status541;
        }
        break;
      }

      case TK_FOR:
        ;
      {
        LUA_StatusTypeDef LUA_Status542 = LUA_PRIVATE_PARSER_Forstat(ls, line);
        if (LUA_Status542 != 0)
        {
          return LUA_Status542;
        }
        break;
      }

      case TK_REPEAT:
        ;
      {
        LUA_StatusTypeDef LUA_Status543 = LUA_PRIVATE_PARSER_Repeatstat(ls, line);
        if (LUA_Status543 != 0)
        {
          return LUA_Status543;
        }
        break;
      }

      case TK_FUNCTION:
        ;
      {
        LUA_StatusTypeDef LUA_Status544 = LUA_PRIVATE_PARSER_Funcstat(ls, line);
        if (LUA_Status544 != 0)
        {
          return LUA_Status544;
        }
        break;
      }

      case TK_LOCAL:
        ;
      {
        LUA_StatusTypeDef LUA_Status545 = LUA_LEX_Next(ls);
        if (LUA_Status545 != 0)
        {
          return LUA_Status545;
        }
        int LUA_Value546;
        LUA_StatusTypeDef LUA_Status547 = LUA_PRIVATE_PARSER_Testnext(&LUA_Value546, ls, TK_FUNCTION);
        if (LUA_Status547 != 0)
        {
          return LUA_Status547;
        }
        if (LUA_Value546)
        {
          LUA_StatusTypeDef LUA_Status548 = LUA_PRIVATE_PARSER_Localfunc(ls);
          if (LUA_Status548 != 0)
          {
            return LUA_Status548;
          }
        }
        else
        {
          LUA_StatusTypeDef LUA_Status549 = LUA_PRIVATE_PARSER_Localstat(ls);
          if (LUA_Status549 != 0)
          {
            return LUA_Status549;
          }
        }
        break;
      }

      case TK_GLOBAL:
        ;
      {
        LUA_StatusTypeDef LUA_Status550 = LUA_PRIVATE_PARSER_Globalstatfunc(ls, line);
        if (LUA_Status550 != 0)
        {
          return LUA_Status550;
        }
        break;
      }

      case TK_DBCOLON:
        ;
      {
        LUA_StatusTypeDef LUA_Status551 = LUA_LEX_Next(ls);
        if (LUA_Status551 != 0)
        {
          return LUA_Status551;
        }
        LUA_TStringTypeDef *LUA_Value552;
        LUA_StatusTypeDef LUA_Status553 = LUA_PRIVATE_PARSER_Str_checkname(&LUA_Value552, ls);
        if (LUA_Status553 != 0)
        {
          return LUA_Status553;
        }
        LUA_StatusTypeDef LUA_Status554 = LUA_PRIVATE_PARSER_Labelstat(ls, LUA_Value552, line);
        if (LUA_Status554 != 0)
        {
          return LUA_Status554;
        }
        break;
      }

      case TK_RETURN:
        ;
      {
        LUA_StatusTypeDef LUA_Status555 = LUA_LEX_Next(ls);
        if (LUA_Status555 != 0)
        {
          return LUA_Status555;
        }
        LUA_StatusTypeDef LUA_Status556 = LUA_PRIVATE_PARSER_Retstat(ls);
        if (LUA_Status556 != 0)
        {
          return LUA_Status556;
        }
        break;
      }

      case TK_BREAK:
        ;
      {
        LUA_StatusTypeDef LUA_Status557 = LUA_PRIVATE_PARSER_Breakstat(ls, line);
        if (LUA_Status557 != 0)
        {
          return LUA_Status557;
        }
        break;
      }

      case TK_GOTO:
        ;
      {
        LUA_StatusTypeDef LUA_Status558 = LUA_LEX_Next(ls);
        if (LUA_Status558 != 0)
        {
          return LUA_Status558;
        }
        LUA_StatusTypeDef LUA_Status559 = LUA_PRIVATE_PARSER_Gotostat(ls, line);
        if (LUA_Status559 != 0)
        {
          return LUA_Status559;
        }
        break;
      }

      case TK_NAME:
        ;
      {
        if (ls->t.seminfo.ts == ls->glbn)
        {
          {
            int LUA_Value560;
            LUA_StatusTypeDef LUA_Status561 = LUA_LEX_Lookahead(&LUA_Value560, ls);
            if (LUA_Status561 != 0)
            {
              return LUA_Status561;
            }
            int lk = LUA_Value560;
            if ((((lk == '<') || (lk == TK_NAME)) || (lk == '*')) || (lk == TK_FUNCTION))
            {
              {
                LUA_StatusTypeDef LUA_Status562 = LUA_PRIVATE_PARSER_Globalstatfunc(ls, line);
                if (LUA_Status562 != 0)
                {
                  return LUA_Status562;
                }
                break;
              }
            }
          }
        }
      }

      default:
        ;
      {
        LUA_StatusTypeDef LUA_Status563 = LUA_PRIVATE_PARSER_Exprstat(ls);
        if (LUA_Status563 != 0)
        {
          return LUA_Status563;
        }
        break;
      }

    }
  }

  (void) 0;
  ls->fs->freereg = LUA_PARSE_NvarStack(ls->fs);
  ls->L->nCcalls--;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_PARSER_Mainfunc(LUA_LexStateTypeDef *ls, LUA_FuncStateTypeDef *fs)
{
  LUA_BlockCntTypeDef bl;
  LUA_UpvaldescTypeDef *env;
  LUA_StatusTypeDef LUA_Status564 = LUA_PRIVATE_PARSER_Open_func(ls, fs, &bl);
  if (LUA_Status564 != 0)
  {
    return LUA_Status564;
  }
  LUA_StatusTypeDef LUA_Status565 = LUA_PRIVATE_PARSER_Setvararg(fs);
  if (LUA_Status565 != 0)
  {
    return LUA_Status565;
  }
  LUA_UpvaldescTypeDef *LUA_Value566;
  LUA_StatusTypeDef LUA_Status567 = LUA_PRIVATE_PARSER_Allocupvalue(&LUA_Value566, fs);
  if (LUA_Status567 != 0)
  {
    return LUA_Status567;
  }
  env = LUA_Value566;
  env->instack = 1;
  env->idx = 0;
  env->kind = 0;
  env->name = ls->envn;
  if ((fs->f->marked & (1 << 5)) && (env->name->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status568 = LUA_GC_Barrier(ls->L, (LUA_GCObjectTypeDef *) fs->f, (LUA_GCObjectTypeDef *) env->name);
    if (LUA_Status568 != 0)
    {
      return LUA_Status568;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status569 = LUA_LEX_Next(ls);
  if (LUA_Status569 != 0)
  {
    return LUA_Status569;
  }
  LUA_StatusTypeDef LUA_Status570 = LUA_PRIVATE_PARSER_Statlist(ls);
  if (LUA_Status570 != 0)
  {
    return LUA_Status570;
  }
  LUA_StatusTypeDef LUA_Status571 = LUA_PRIVATE_PARSER_Check(ls, TK_EOS);
  if (LUA_Status571 != 0)
  {
    return LUA_Status571;
  }
  LUA_StatusTypeDef LUA_Status572 = LUA_PRIVATE_PARSER_Close_func(ls);
  if (LUA_Status572 != 0)
  {
    return LUA_Status572;
  }
  return 0;
}


LUA_StatusTypeDef LUA_PARSE_Parser(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, LUA_TableTypeDef *anchor, LUA_MbufferTypeDef *buff, LUA_DyndataTypeDef *dyd, const char *name, int firstchar)
{
  LUA_LexStateTypeDef lexstate;
  LUA_FuncStateTypeDef funcstate;
  LUA_LClosureTypeDef *cl;
  lexstate.h = anchor;
  LUA_LClosureTypeDef *LUA_Value573;
  LUA_StatusTypeDef LUA_Status574 = LUA_FUNC_NewLClosure(&LUA_Value573, L, 1);
  if (LUA_Status574 != 0)
  {
    return LUA_Status574;
  }
  cl = LUA_Value573;
  (void) 0;
  LUA_StatusTypeDef LUA_Status575 = LUA_DO_Anchorobj(L, anchor, (LUA_GCObjectTypeDef *) cl);
  if (LUA_Status575 != 0)
  {
    return LUA_Status575;
  }
  LUA_ProtoTypeDef *LUA_Value576;
  LUA_StatusTypeDef LUA_Status577 = LUA_FUNC_NewProTo(&LUA_Value576, L);
  if (LUA_Status577 != 0)
  {
    return LUA_Status577;
  }
  funcstate.f = (cl->p = LUA_Value576);
  if ((cl->marked & (1 << 5)) && (cl->p->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status578 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) cl, (LUA_GCObjectTypeDef *) cl->p);
    if (LUA_Status578 != 0)
    {
      return LUA_Status578;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  LUA_TStringTypeDef *LUA_Value579;
  LUA_StatusTypeDef LUA_Status580 = LUA_STRING_New(&LUA_Value579, L, name);
  if (LUA_Status580 != 0)
  {
    return LUA_Status580;
  }
  funcstate.f->source = LUA_Value579;
  if ((funcstate.f->marked & (1 << 5)) && (funcstate.f->source->marked & ((1 << 3) | (1 << 4))))
  {
    (void) 0;
    (void) 0;
    LUA_StatusTypeDef LUA_Status581 = LUA_GC_Barrier(L, (LUA_GCObjectTypeDef *) funcstate.f, (LUA_GCObjectTypeDef *) funcstate.f->source);
    if (LUA_Status581 != 0)
    {
      return LUA_Status581;
    }
    0;
  }
  else
  {
    (void) 0;
  }
  (void) 0;
  lexstate.buff = buff;
  lexstate.dyd = dyd;
  dyd->actvar.n = (dyd->gt.n = (dyd->label.n = 0));
  LUA_StatusTypeDef LUA_Status582 = LUA_LEX_SetInput(L, &lexstate, z, funcstate.f->source, firstchar);
  if (LUA_Status582 != 0)
  {
    return LUA_Status582;
  }
  LUA_StatusTypeDef LUA_Status583 = LUA_PRIVATE_PARSER_Mainfunc(&lexstate, &funcstate);
  if (LUA_Status583 != 0)
  {
    return LUA_Status583;
  }
  (void) 0;
  (void) 0;
  *pResult = cl;
  return 0;
  return 0;
}

