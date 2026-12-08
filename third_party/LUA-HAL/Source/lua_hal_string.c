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
int LUA_STRING_Eqstr(LUA_TStringTypeDef *a, LUA_TStringTypeDef *b)
{
  size_t len1;
  size_t len2;
  char *LUA_Value1;
  if (a->shrlen >= 0)
  {
    (void) (len1 = (size_t) a->shrlen);
    LUA_Value1 = (char *) (&a->contents);
  }
  else
  {
    (void) (len1 = a->u.lnglen);
    LUA_Value1 = a->contents;
  }
  const char *s1 = LUA_Value1;
  char *LUA_Value2;
  if (b->shrlen >= 0)
  {
    (void) (len2 = (size_t) b->shrlen);
    LUA_Value2 = (char *) (&b->contents);
  }
  else
  {
    (void) (len2 = b->u.lnglen);
    LUA_Value2 = b->contents;
  }
  const char *s2 = LUA_Value2;
  return (len1 == len2) && (memcmp(s1, s2, len1) == 0);
}


static unsigned LUA_PRIVATE_STRING_LuaS_hash(const char *str, size_t l, unsigned seed)
{
  unsigned int h = seed ^ ((unsigned int) l);
  {
    while (1)
    {
      if (!(l > 0))
        break;
      h ^= ((h << 5) + (h >> 2)) + ((LUA_ByteTypeDef) str[l - 1]);
      LUA_Continue3:
      {
        l--;
      }

    }

  }
  return h;
}


unsigned LUA_STRING_Hashlongstr(LUA_TStringTypeDef *ts)
{
  (void) 0;
  if (ts->extra == 0)
  {
    {
      size_t len = ts->u.lnglen;
      (void) 0;
      ts->hash = LUA_PRIVATE_STRING_LuaS_hash(ts->contents, len, ts->hash);
      ts->extra = 1;
    }
  }
  return ts->hash;
}


static void LUA_PRIVATE_STRING_Tablerehash(LUA_TStringTypeDef **vect, int osize, int nsize)
{
  int i;
  {
    i = osize;
    while (1)
    {
      if (!(i < nsize))
        break;
      vect[i] = 0;
      LUA_Continue4:
      {
        i++;
      }

    }

  }
  {
    i = 0;
    while (1)
    {
      if (!(i < osize))
        break;
      {
        LUA_TStringTypeDef *p = vect[i];
        vect[i] = 0;
        {
          while (1)
          {
            if (!p)
              break;
            {
              LUA_TStringTypeDef *hnext = p->u.hnext;
              (void) 0;
              unsigned int h = ((unsigned int) p->hash) & ((unsigned int) (nsize - 1));
              p->u.hnext = vect[h];
              vect[h] = p;
              p = hnext;
            }
            LUA_Continue6:
            {
              ;
            }

          }

        }
      }
      LUA_Continue5:
      {
        i++;
      }

    }

  }
}


LUA_StatusTypeDef LUA_STRING_ReSize(LUA_StateTypeDef *L, int nsize)
{
  LUA_StringtableTypeDef *tb = &L->l_G->strt;
  int osize = tb->size;
  LUA_TStringTypeDef **newvect;
  if (nsize < osize)
  {
    LUA_PRIVATE_STRING_Tablerehash(tb->hash, osize, nsize);
  }
  void *LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_MEM_ReAlloc(&LUA_Value7, L, tb->hash, ((size_t) osize) * (sizeof(LUA_TStringTypeDef *)), ((size_t) nsize) * (sizeof(LUA_TStringTypeDef *)));
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  newvect = (LUA_TStringTypeDef **) LUA_Value7;
  if (__builtin_expect((newvect == 0) != 0, 0))
  {
    {
      if (nsize < osize)
      {
        LUA_PRIVATE_STRING_Tablerehash(tb->hash, nsize, osize);
      }
    }
  }
  else
  {
    {
      tb->hash = newvect;
      tb->size = nsize;
      if (nsize > osize)
      {
        LUA_PRIVATE_STRING_Tablerehash(newvect, osize, nsize);
      }
    }
  }
  return 0;
}


void LUA_STRING_Clearcache(LUA_Global_StateTypeDef *g)
{
  int i;
  int j;
  {
    i = 0;
    while (1)
    {
      if (!(i < 53))
        break;
      {
        j = 0;
        while (1)
        {
          if (!(j < 2))
            break;
          {
            if (g->strcache[i][j]->marked & ((1 << 3) | (1 << 4)))
            {
              g->strcache[i][j] = g->memerrmsg;
            }
          }
          LUA_Continue10:
          {
            j++;
          }

        }

      }
      LUA_Continue9:
      {
        i++;
      }

    }

  }
}


LUA_StatusTypeDef LUA_STRING_Init(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  int i;
  int j;
  LUA_StringtableTypeDef *tb = &L->l_G->strt;
  void *LUA_Value11;
  LUA_StatusTypeDef LUA_Status12 = LUA_MEM_MAlloc(&LUA_Value11, L, ((size_t) 128) * (sizeof(LUA_TStringTypeDef *)), 0);
  if (LUA_Status12 != 0)
  {
    return LUA_Status12;
  }
  tb->hash = (LUA_TStringTypeDef **) LUA_Value11;
  LUA_PRIVATE_STRING_Tablerehash(tb->hash, 0, 128);
  tb->size = 128;
  LUA_TStringTypeDef *LUA_Value13;
  LUA_StatusTypeDef LUA_Status14 = LUA_STRING_NewLstr(&LUA_Value13, L, "not enough memory", ((sizeof("not enough memory")) / (sizeof(char))) - 1);
  if (LUA_Status14 != 0)
  {
    return LUA_Status14;
  }
  g->memerrmsg = LUA_Value13;
  (void) 0;
  LUA_GC_Fix(L, (LUA_GCObjectTypeDef *) g->memerrmsg);
  {
    i = 0;
    while (1)
    {
      if (!(i < 53))
        break;
      {
        j = 0;
        while (1)
        {
          if (!(j < 2))
            break;
          g->strcache[i][j] = g->memerrmsg;
          LUA_Continue16:
          {
            j++;
          }

        }

      }
      LUA_Continue15:
      {
        i++;
      }

    }

  }
  return 0;
}


size_t LUA_STRING_SizeLngstr(size_t len, int kind)
{
  switch (kind)
  {
    {
      case -1:
        ;
        return offsetof(LUA_TStringTypeDef, falloc) + ((len + 1) * (sizeof(char)));

      case -2:
        ;
        return offsetof(LUA_TStringTypeDef, falloc);

      default:
        ;
        (void) 0;
        return sizeof(LUA_TStringTypeDef);

    }
  }

}


static LUA_StatusTypeDef LUA_PRIVATE_STRING_Createstrobj(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, size_t totalsize, LUA_ByteTypeDef tag, unsigned h)
{
  LUA_TStringTypeDef *ts;
  LUA_GCObjectTypeDef *o;
  LUA_GCObjectTypeDef *LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_GC_NewObj(&LUA_Value17, L, tag, totalsize);
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  o = LUA_Value17;
  (void) 0;
  ts = (LUA_TStringTypeDef *) o;
  ts->hash = h;
  ts->extra = 0;
  *pResult = ts;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_STRING_CreateLngstrobj(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, size_t l)
{
  size_t totalsize = LUA_STRING_SizeLngstr(l, -1);
  LUA_TStringTypeDef *LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_PRIVATE_STRING_Createstrobj(&LUA_Value19, L, totalsize, 4 | (1 << 4), L->l_G->seed);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  LUA_TStringTypeDef *ts = LUA_Value19;
  ts->u.lnglen = l;
  ts->shrlen = -1;
  ts->contents = ((char *) ts) + offsetof(LUA_TStringTypeDef, falloc);
  ts->contents[l] = '\0';
  *pResult = ts;
  return 0;
  return 0;
}


void LUA_STRING_Remove(LUA_StateTypeDef *L, LUA_TStringTypeDef *ts)
{
  LUA_StringtableTypeDef *tb = &L->l_G->strt;
  (void) 0;
  LUA_TStringTypeDef **p = &tb->hash[((unsigned int) ts->hash) & ((unsigned int) (tb->size - 1))];
  {
    while (1)
    {
      if (!((*p) != ts))
        break;
      p = &(*p)->u.hnext;
      LUA_Continue21:
      {
        ;
      }

    }

  }
  *p = (*p)->u.hnext;
  tb->nuse--;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRING_Growstrtab(LUA_StateTypeDef *L, LUA_StringtableTypeDef *tb)
{
  if (__builtin_expect((tb->nuse == 2147483647) != 0, 0))
  {
    {
      LUA_StatusTypeDef LUA_Status22 = LUA_GC_Fullgc(L, 1);
      if (LUA_Status22 != 0)
      {
        return LUA_Status22;
      }
      if (tb->nuse == 2147483647)
      {
        LUA_StatusTypeDef LUA_Status23 = LUA_DO_RaiseStatus(L, 4);
        if (LUA_Status23 != 0)
        {
          return LUA_Status23;
        }
      }
    }
  }
  if (tb->size <= (((int) ((((size_t) 2147483647) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_TStringTypeDef *)))) ? (2147483647) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_TStringTypeDef *)))))) / 2))
  {
    LUA_StatusTypeDef LUA_Status24 = LUA_STRING_ReSize(L, tb->size * 2);
    if (LUA_Status24 != 0)
    {
      return LUA_Status24;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_STRING_Internshrstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *str, size_t l)
{
  LUA_TStringTypeDef *ts;
  LUA_Global_StateTypeDef *g = L->l_G;
  LUA_StringtableTypeDef *tb = &g->strt;
  unsigned int h = LUA_PRIVATE_STRING_LuaS_hash(str, l, g->seed);
  (void) 0;
  LUA_TStringTypeDef **list = &tb->hash[((unsigned int) h) & ((unsigned int) (tb->size - 1))];
  (void) 0;
  {
    ts = *list;
    while (1)
    {
      if (!(ts != 0))
        break;
      {
        int LUA_Value26 = !(!(l == ((unsigned int) ts->shrlen)));
        if (LUA_Value26)
        {
          (void) 0;
          LUA_Value26 = !(!(memcmp(str, (char *) (&ts->contents), l * (sizeof(char))) == 0));
        }
        if (LUA_Value26)
        {
          {
            if (ts->marked & (g->currentwhite ^ ((1 << 3) | (1 << 4))))
            {
              ts->marked ^= (1 << 3) | (1 << 4);
            }
            *pResult = ts;
            return 0;
          }
        }
      }
      LUA_Continue25:
      {
        ts = ts->u.hnext;
      }

    }

  }
  if (tb->nuse >= tb->size)
  {
    {
      LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_STRING_Growstrtab(L, tb);
      if (LUA_Status27 != 0)
      {
        return LUA_Status27;
      }
      (void) 0;
      list = &tb->hash[((unsigned int) h) & ((unsigned int) (tb->size - 1))];
    }
  }
  LUA_TStringTypeDef *LUA_Value28;
  LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_STRING_Createstrobj(&LUA_Value28, L, offsetof(LUA_TStringTypeDef, contents) + ((l + 1) * (sizeof(char))), 4 | (0 << 4), h);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  ts = LUA_Value28;
  ts->shrlen = (LUA_SignedByteTypeDef) l;
  (void) 0;
  ((char *) (&ts->contents))[l] = '\0';
  (void) 0;
  memcpy((char *) (&ts->contents), str, l * (sizeof(char)));
  ts->u.hnext = *list;
  *list = ts;
  tb->nuse++;
  *pResult = ts;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_STRING_NewLstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *str, size_t l)
{
  if (l <= 40)
  {
    LUA_TStringTypeDef *LUA_Value30;
    LUA_StatusTypeDef LUA_Status31 = LUA_PRIVATE_STRING_Internshrstr(&LUA_Value30, L, str, l);
    if (LUA_Status31 != 0)
    {
      return LUA_Status31;
    }
    *pResult = LUA_Value30;
    return 0;
  }
  else
  {
    {
      LUA_TStringTypeDef *ts;
      if (__builtin_expect(((l * (sizeof(char))) >= ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - (sizeof(LUA_TStringTypeDef)))) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status32 = LUA_MEM_ToObig(L);
        if (LUA_Status32 != 0)
        {
          return LUA_Status32;
        }
      }
      LUA_TStringTypeDef *LUA_Value33;
      LUA_StatusTypeDef LUA_Status34 = LUA_STRING_CreateLngstrobj(&LUA_Value33, L, l);
      if (LUA_Status34 != 0)
      {
        return LUA_Status34;
      }
      ts = LUA_Value33;
      (void) 0;
      memcpy(ts->contents, str, l * (sizeof(char)));
      *pResult = ts;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_STRING_New(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *str)
{
  unsigned int i = ((unsigned int) (((uintmax_t) str) & 4294967295U)) % 53;
  int j;
  LUA_TStringTypeDef **p = L->l_G->strcache[i];
  {
    j = 0;
    while (1)
    {
      if (!(j < 2))
        break;
      {
        if (strcmp(str, (p[j]->shrlen >= 0) ? ((char *) (&p[j]->contents)) : (p[j]->contents)) == 0)
        {
          *pResult = p[j];
          return 0;
        }
      }
      LUA_Continue35:
      {
        j++;
      }

    }

  }
  {
    j = 2 - 1;
    while (1)
    {
      if (!(j > 0))
        break;
      p[j] = p[j - 1];
      LUA_Continue36:
      {
        j--;
      }

    }

  }
  LUA_TStringTypeDef *LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_STRING_NewLstr(&LUA_Value37, L, str, strlen(str));
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  p[0] = LUA_Value37;
  *pResult = p[0];
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_STRING_NewUdata(LUA_UdataTypeDef **pResult, LUA_StateTypeDef *L, size_t s, unsigned short nuvalue)
{
  LUA_UdataTypeDef *u;
  int i;
  LUA_GCObjectTypeDef *o;
  if (__builtin_expect((s > ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - ((nuvalue == 0) ? (offsetof(LUA_Udata0TypeDef, bindata)) : (offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * nuvalue))))) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status39 = LUA_MEM_ToObig(L);
    if (LUA_Status39 != 0)
    {
      return LUA_Status39;
    }
  }
  LUA_GCObjectTypeDef *LUA_Value40;
  LUA_StatusTypeDef LUA_Status41 = LUA_GC_NewObj(&LUA_Value40, L, 7 | (0 << 4), ((nuvalue == 0) ? (offsetof(LUA_Udata0TypeDef, bindata)) : (offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * nuvalue))) + s);
  if (LUA_Status41 != 0)
  {
    return LUA_Status41;
  }
  o = LUA_Value40;
  (void) 0;
  u = (LUA_UdataTypeDef *) o;
  u->len = s;
  u->nuvalue = nuvalue;
  u->metatable = 0;
  {
    i = 0;
    while (1)
    {
      if (!(i < nuvalue))
        break;
      (&u->uv[i].uv)->tt_ = 0 | (0 << 4);
      LUA_Continue42:
      {
        i++;
      }

    }

  }
  *pResult = u;
  return 0;
  return 0;
}


struct NewExt
{
  LUA_SignedByteTypeDef kind;
  const char *s;
  size_t len;
  LUA_TStringTypeDef *ts;
};
static LUA_StatusTypeDef LUA_PRIVATE_STRING_F_newext(LUA_StateTypeDef *L, void *ud)
{
  struct NewExt *ne = (struct NewExt *) ud;
  size_t size = LUA_STRING_SizeLngstr(0, ne->kind);
  LUA_TStringTypeDef *LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_STRING_Createstrobj(&LUA_Value43, L, size, 4 | (1 << 4), L->l_G->seed);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  ne->ts = LUA_Value43;
  return 0;
}


LUA_StatusTypeDef LUA_STRING_NewExtlstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *s, size_t len, LUA_AllocTypeDef falloc, void *ud)
{
  struct NewExt ne;
  if (!falloc)
  {
    {
      ne.kind = -2;
      LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_STRING_F_newext(L, &ne);
      if (LUA_Status45 != 0)
      {
        return LUA_Status45;
      }
    }
  }
  else
  {
    {
      ne.kind = -3;
      LUA_ThreadStatusTypeDef LUA_Value46;
      LUA_StatusTypeDef LUA_Status47 = LUA_DO_RunProtected(&LUA_Value46, L, LUA_PRIVATE_STRING_F_newext, &ne);
      if (LUA_Status47 != 0)
      {
        return LUA_Status47;
      }
      if (LUA_Value46 != 0)
      {
        {
          (*falloc)(ud, (void *) s, len + 1, 0);
          LUA_StatusTypeDef LUA_Status48 = LUA_DO_RaiseStatus(L, 4);
          if (LUA_Status48 != 0)
          {
            return LUA_Status48;
          }
        }
      }
      ne.ts->falloc = falloc;
      ne.ts->ud = ud;
    }
  }
  ne.ts->shrlen = ne.kind;
  ne.ts->u.lnglen = len;
  ne.ts->contents = (char *) s;
  *pResult = ne.ts;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_STRING_Normstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, LUA_TStringTypeDef *ts)
{
  size_t len = ts->u.lnglen;
  if (len > 40)
  {
    *pResult = ts;
    return 0;
  }
  else
  {
    {
      (void) 0;
      const char *str = ts->contents;
      LUA_TStringTypeDef *LUA_Value49;
      LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_STRING_Internshrstr(&LUA_Value49, L, str, len);
      if (LUA_Status50 != 0)
      {
        return LUA_Status50;
      }
      *pResult = LUA_Value49;
      return 0;
    }
  }
  return 0;
}

