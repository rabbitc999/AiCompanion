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
static LUA_StatusTypeDef LUA_PRIVATE_GC_Reallymarkobject(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *o);
static LUA_StatusTypeDef LUA_PRIVATE_GC_Atomic(LUA_StateTypeDef *L);
static LUA_StatusTypeDef LUA_PRIVATE_GC_Entersweep(LUA_StateTypeDef *L);
static LUA_StatusTypeDef LUA_PRIVATE_GC_Objsize(LUA_MemSizeTypeDef *pResult, LUA_GCObjectTypeDef *o)
{
  LUA_UnsignedMemSizeTypeDef res;
  switch (o->tt)
  {
    {
      case 5 | (0 << 4):
        ;
      {
        (void) 0;
        res = LUA_TABLE_Size((LUA_TableTypeDef *) o);
        break;
      }

      case 6 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_LClosureTypeDef *cl = &((LUA_ClosureTypeDef *) o)->l;
        res = offsetof(LUA_LClosureTypeDef, upvals) + ((sizeof(LUA_UpValTypeDef *)) * ((unsigned int) cl->nupvalues));
        break;
      }

      case 6 | (2 << 4):
        ;
      {
        (void) 0;
        LUA_CClosureTypeDef *cl = &((LUA_ClosureTypeDef *) o)->c;
        res = offsetof(LUA_CClosureTypeDef, upvalue) + ((sizeof(LUA_TValueTypeDef)) * ((unsigned int) cl->nupvalues));
        break;
      }

      case 7 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UdataTypeDef *u = (LUA_UdataTypeDef *) o;
        res = ((u->nuvalue == 0) ? (offsetof(LUA_Udata0TypeDef, bindata)) : (offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * u->nuvalue))) + u->len;
        break;
      }

      case (9 + 1) | (0 << 4):
        ;
      {
        (void) 0;
        res = LUA_FUNC_ProToSize((LUA_ProtoTypeDef *) o);
        break;
      }

      case 8 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UnsignedMemSizeTypeDef LUA_Value1;
        LUA_StatusTypeDef LUA_Status2 = LUA_STATE_ThreadSize(&LUA_Value1, (LUA_StateTypeDef *) o);
        if (LUA_Status2 != 0)
        {
          return LUA_Status2;
        }
        res = LUA_Value1;
        break;
      }

      case 4 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) o;
        res = offsetof(LUA_TStringTypeDef, contents) + ((((unsigned int) ts->shrlen) + 1) * (sizeof(char)));
        break;
      }

      case 4 | (1 << 4):
        ;
      {
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) o;
        res = LUA_STRING_SizeLngstr(ts->u.lnglen, ts->shrlen);
        break;
      }

      case 9 | (0 << 4):
        ;
      {
        res = sizeof(LUA_UpValTypeDef);
        break;
      }

      default:
        ;
        res = 0;
        (void) 0;

    }
  }

  *pResult = (LUA_MemSizeTypeDef) res;
  return 0;
  return 0;
}


static LUA_GCObjectTypeDef **LUA_PRIVATE_GC_Getgclist(LUA_GCObjectTypeDef *o)
{
  switch (o->tt)
  {
    {
      case 5 | (0 << 4):
        ;
        (void) 0;
        return &((LUA_TableTypeDef *) o)->gclist;

      case 6 | (0 << 4):
        ;
        (void) 0;
        return &(&((LUA_ClosureTypeDef *) o)->l)->gclist;

      case 6 | (2 << 4):
        ;
        (void) 0;
        return &(&((LUA_ClosureTypeDef *) o)->c)->gclist;

      case 8 | (0 << 4):
        ;
        (void) 0;
        return &((LUA_StateTypeDef *) o)->gclist;

      case (9 + 1) | (0 << 4):
        ;
        (void) 0;
        return &((LUA_ProtoTypeDef *) o)->gclist;

      case 7 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UdataTypeDef *u = (LUA_UdataTypeDef *) o;
        (void) 0;
        return &u->gclist;
      }

      default:
        ;
        (void) 0;
        return 0;

    }
  }

}


static void LUA_PRIVATE_GC_Linkgclist_(LUA_GCObjectTypeDef *o, LUA_GCObjectTypeDef **pnext, LUA_GCObjectTypeDef **list)
{
  (void) 0;
  *pnext = *list;
  *list = o;
  o->marked &= (LUA_ByteTypeDef) (~((1 << 5) | ((1 << 3) | (1 << 4))));
}


static void LUA_PRIVATE_GC_Clearkey(LUA_NodeTypeDef *n)
{
  (void) 0;
  if (n->u.key_tt & (1 << 6))
  {
    n->u.key_tt = 9 + 2;
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Iscleared(int *pResult, LUA_Global_StateTypeDef *g, const LUA_GCObjectTypeDef *o)
{
  if (o == 0)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    if ((o->tt & 0x0F) == 4)
    {
      {
        {
          if (o->marked & ((1 << 3) | (1 << 4)))
          {
            (void) 0;
            LUA_StatusTypeDef LUA_Status3 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) o);
            if (LUA_Status3 != 0)
            {
              return LUA_Status3;
            }
          }
        }
        ;
        *pResult = 0;
        return 0;
      }
    }
    else
    {
      *pResult = o->marked & ((1 << 3) | (1 << 4));
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_GC_Barrier(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o, LUA_GCObjectTypeDef *v)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  if (g->gcstate <= 2)
  {
    {
      LUA_StatusTypeDef LUA_Status4 = LUA_PRIVATE_GC_Reallymarkobject(g, v);
      if (LUA_Status4 != 0)
      {
        return LUA_Status4;
      }
      if ((o->marked & 7) > 1)
      {
        {
          (void) 0;
          v->marked = (LUA_ByteTypeDef) ((v->marked & (~7)) | 2);
        }
      }
    }
  }
  else
  {
    {
      (void) 0;
      if (g->gckind != 1)
      {
        o->marked = (LUA_ByteTypeDef) ((o->marked & (~((1 << 5) | ((1 << 3) | (1 << 4))))) | ((LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)))));
      }
    }
  }
  return 0;
}


void LUA_GC_Barrierback(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  (void) 0;
  if ((o->marked & 7) == 6)
  {
    o->marked &= (LUA_ByteTypeDef) (~((1 << 5) | ((1 << 3) | (1 << 4))));
  }
  else
  {
    (void) 0;
    LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) o, LUA_PRIVATE_GC_Getgclist(o), &g->grayagain);
  }
  if ((o->marked & 7) > 1)
  {
    o->marked = (LUA_ByteTypeDef) ((o->marked & (~7)) | 5);
  }
}


void LUA_GC_Fix(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  o->marked &= (LUA_ByteTypeDef) (~((1 << 5) | ((1 << 3) | (1 << 4))));
  o->marked = (LUA_ByteTypeDef) ((o->marked & (~7)) | 4);
  g->allgc = o->next;
  o->next = g->fixedgc;
  g->fixedgc = o;
}


LUA_StatusTypeDef LUA_GC_NewObjdt(LUA_GCObjectTypeDef **pResult, LUA_StateTypeDef *L, LUA_ByteTypeDef tt, size_t sz, size_t offset)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  void *LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_MEM_MAlloc(&LUA_Value5, L, sz, tt & 0x0F);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  char *p = (char *) LUA_Value5;
  LUA_GCObjectTypeDef *o = (LUA_GCObjectTypeDef *) (p + offset);
  o->marked = (LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)));
  o->tt = tt;
  o->next = g->allgc;
  g->allgc = o;
  *pResult = o;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_GC_NewObj(LUA_GCObjectTypeDef **pResult, LUA_StateTypeDef *L, LUA_ByteTypeDef tt, size_t sz)
{
  LUA_GCObjectTypeDef *LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_GC_NewObjdt(&LUA_Value7, L, tt, sz, 0);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  *pResult = LUA_Value7;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Reallymarkobject(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *o)
{
  LUA_MemSizeTypeDef LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_GC_Objsize(&LUA_Value9, o);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  g->GCmarked += LUA_Value9;
  switch (o->tt)
  {
    {
      case 4 | (0 << 4):
        ;

      case 4 | (1 << 4):
        ;
      {
        o->marked = (LUA_ByteTypeDef) ((o->marked & (~((1 << 3) | (1 << 4)))) | (1 << 5));
        break;
      }

      case 9 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UpValTypeDef *uv = (LUA_UpValTypeDef *) o;
        if (uv->v.p != (&uv->u.value))
        {
          uv->marked &= (LUA_ByteTypeDef) (~((1 << 5) | ((1 << 3) | (1 << 4))));
        }
        else
        {
          uv->marked = (LUA_ByteTypeDef) ((uv->marked & (~((1 << 3) | (1 << 4)))) | (1 << 5));
        }
        {
          (void) (&g->mainth.l);
          (void) 0;
          int LUA_Value11 = !(!(uv->v.p->tt_ & (1 << 6)));
          if (LUA_Value11)
          {
            (void) 0;
            LUA_Value11 = !(!(uv->v.p->value_.gc->marked & ((1 << 3) | (1 << 4))));
          }
          if (LUA_Value11)
          {
            (void) 0;
            LUA_StatusTypeDef LUA_Status12 = LUA_PRIVATE_GC_Reallymarkobject(g, uv->v.p->value_.gc);
            if (LUA_Status12 != 0)
            {
              return LUA_Status12;
            }
          }
        }
        ;
        break;
      }

      case 7 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UdataTypeDef *u = (LUA_UdataTypeDef *) o;
        if (u->nuvalue == 0)
        {
          {
            {
              if (u->metatable)
              {
                {
                  if (u->metatable->marked & ((1 << 3) | (1 << 4)))
                  {
                    (void) 0;
                    LUA_StatusTypeDef LUA_Status13 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) u->metatable);
                    if (LUA_Status13 != 0)
                    {
                      return LUA_Status13;
                    }
                  }
                }
              }
              ;
            }
            ;
            u->marked = (LUA_ByteTypeDef) ((u->marked & (~((1 << 3) | (1 << 4)))) | (1 << 5));
            break;
          }
        }
      }

      case 6 | (0 << 4):
        ;

      case 6 | (2 << 4):
        ;

      case 5 | (0 << 4):
        ;

      case 8 | (0 << 4):
        ;

      case (9 + 1) | (0 << 4):
        ;
      {
        (void) 0;
        LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) o, LUA_PRIVATE_GC_Getgclist(o), &g->gray);
        break;
      }

      default:
        ;
        (void) 0;
        break;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Markmt(LUA_Global_StateTypeDef *g)
{
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < 9))
        break;
      {
        if (g->mt[i])
        {
          {
            if (g->mt[i]->marked & ((1 << 3) | (1 << 4)))
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status15 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) g->mt[i]);
              if (LUA_Status15 != 0)
              {
                return LUA_Status15;
              }
            }
          }
        }
        ;
      }
      LUA_Continue14:
      {
        i++;
      }

    }

  }
  ;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Markbeingfnz(LUA_Global_StateTypeDef *g)
{
  LUA_GCObjectTypeDef *o;
  {
    o = g->tobefnz;
    while (1)
    {
      if (!(o != 0))
        break;
      {
        if (o->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status17 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) o);
          if (LUA_Status17 != 0)
          {
            return LUA_Status17;
          }
        }
      }
      LUA_Continue16:
      {
        o = o->next;
      }

    }

  }
  ;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Remarkupvals(LUA_Global_StateTypeDef *g)
{
  LUA_StateTypeDef *thread;
  LUA_StateTypeDef **p = &g->twups;
  {
    while (1)
    {
      if (!((thread = *p) != 0))
        break;
      {
        if ((!(thread->marked & ((1 << 3) | (1 << 4)))) && (thread->openupval != 0))
        {
          p = &thread->twups;
        }
        else
        {
          {
            LUA_UpValTypeDef *uv;
            (void) 0;
            *p = thread->twups;
            thread->twups = thread;
            {
              uv = thread->openupval;
              while (1)
              {
                if (!(uv != 0))
                  break;
                {
                  (void) 0;
                  if (!(uv->marked & ((1 << 3) | (1 << 4))))
                  {
                    {
                      (void) 0;
                      {
                        (void) (&g->mainth.l);
                        (void) 0;
                        int LUA_Value20 = !(!(uv->v.p->tt_ & (1 << 6)));
                        if (LUA_Value20)
                        {
                          (void) 0;
                          LUA_Value20 = !(!(uv->v.p->value_.gc->marked & ((1 << 3) | (1 << 4))));
                        }
                        if (LUA_Value20)
                        {
                          (void) 0;
                          LUA_StatusTypeDef LUA_Status21 = LUA_PRIVATE_GC_Reallymarkobject(g, uv->v.p->value_.gc);
                          if (LUA_Status21 != 0)
                          {
                            return LUA_Status21;
                          }
                        }
                      }
                      ;
                    }
                  }
                }
                LUA_Continue19:
                {
                  uv = uv->u.open.next;
                }

              }

            }
          }
        }
      }
      LUA_Continue18:
      {
        ;
      }

    }

  }
  return 0;
}


static void LUA_PRIVATE_GC_Cleargraylists(LUA_Global_StateTypeDef *g)
{
  g->gray = (g->grayagain = 0);
  g->weak = (g->allweak = (g->ephemeron = 0));
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Restartcollection(LUA_Global_StateTypeDef *g)
{
  LUA_PRIVATE_GC_Cleargraylists(g);
  g->GCmarked = 0;
  {
    if ((&g->mainth.l)->marked & ((1 << 3) | (1 << 4)))
    {
      (void) 0;
      LUA_StatusTypeDef LUA_Status22 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) (&g->mainth.l));
      if (LUA_Status22 != 0)
      {
        return LUA_Status22;
      }
    }
  }
  ;
  {
    (void) (&g->mainth.l);
    (void) 0;
    int LUA_Value23 = !(!((&g->l_registry)->tt_ & (1 << 6)));
    if (LUA_Value23)
    {
      (void) 0;
      LUA_Value23 = !(!((&g->l_registry)->value_.gc->marked & ((1 << 3) | (1 << 4))));
    }
    if (LUA_Value23)
    {
      (void) 0;
      LUA_StatusTypeDef LUA_Status24 = LUA_PRIVATE_GC_Reallymarkobject(g, (&g->l_registry)->value_.gc);
      if (LUA_Status24 != 0)
      {
        return LUA_Status24;
      }
    }
  }
  ;
  LUA_StatusTypeDef LUA_Status25 = LUA_PRIVATE_GC_Markmt(g);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  LUA_StatusTypeDef LUA_Status26 = LUA_PRIVATE_GC_Markbeingfnz(g);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  return 0;
}


static void LUA_PRIVATE_GC_Genlink(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *o)
{
  (void) 0;
  if ((o->marked & 7) == 5)
  {
    {
      (void) 0;
      LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) o, LUA_PRIVATE_GC_Getgclist(o), &g->grayagain);
    }
  }
  else
  {
    if ((o->marked & 7) == 6)
    {
      o->marked = (LUA_ByteTypeDef) ((o->marked & (~7)) | 4);
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traverseweakvalue(LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h)
{
  LUA_NodeTypeDef *n;
  LUA_NodeTypeDef *limit = &h->node[(size_t) (1u << h->lsizenode)];
  int hasclears = h->asize > 0;
  {
    n = &h->node[0];
    while (1)
    {
      if (!(n < limit))
        break;
      {
        if (((&n->i_val)->tt_ & 0x0F) == 0)
        {
          LUA_PRIVATE_GC_Clearkey(n);
        }
        else
        {
          {
            (void) 0;
            {
              if ((n->u.key_tt & (1 << 6)) && (n->u.key_val.gc->marked & ((1 << 3) | (1 << 4))))
              {
                LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_GC_Reallymarkobject(g, n->u.key_val.gc);
                if (LUA_Status28 != 0)
                {
                  return LUA_Status28;
                }
              }
            }
            ;
            int LUA_Value32 = !(!(!hasclears));
            if (LUA_Value32)
            {
              struct LUA_GCObjectTypeDef *LUA_Value29;
              if ((&n->i_val)->tt_ & (1 << 6))
              {
                (void) 0;
                LUA_Value29 = (&n->i_val)->value_.gc;
              }
              else
              {
                LUA_Value29 = 0;
              }
              int LUA_Value30;
              LUA_StatusTypeDef LUA_Status31 = LUA_PRIVATE_GC_Iscleared(&LUA_Value30, g, LUA_Value29);
              if (LUA_Status31 != 0)
              {
                return LUA_Status31;
              }
              LUA_Value32 = !(!LUA_Value30);
            }
            if (LUA_Value32)
            {
              hasclears = 1;
            }
          }
        }
      }
      LUA_Continue27:
      {
        n++;
      }

    }

  }
  if (g->gcstate == 0)
  {
    (void) 0;
    LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->grayagain);
  }
  else
  {
    if (hasclears)
    {
      (void) 0;
      LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->weak);
    }
    else
    {
      (void) 0;
      LUA_PRIVATE_GC_Genlink(g, (LUA_GCObjectTypeDef *) h);
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traversearray(int *pResult, LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h)
{
  unsigned asize = h->asize;
  int marked = 0;
  unsigned i;
  {
    i = 0;
    while (1)
    {
      if (!(i < asize))
        break;
      {
        LUA_GCObjectTypeDef *o = ((*((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + i)) & (1 << 6)) ? (((h->array - 1) - i)->gc) : (0);
        if ((o != 0) && (o->marked & ((1 << 3) | (1 << 4))))
        {
          {
            marked = 1;
            LUA_StatusTypeDef LUA_Status34 = LUA_PRIVATE_GC_Reallymarkobject(g, o);
            if (LUA_Status34 != 0)
            {
              return LUA_Status34;
            }
          }
        }
      }
      LUA_Continue33:
      {
        i++;
      }

    }

  }
  *pResult = marked;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traverseephemeron(int *pResult, LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h, int inv)
{
  int hasclears = 0;
  int hasww = 0;
  unsigned int i;
  unsigned int nsize = 1u << h->lsizenode;
  int LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_PRIVATE_GC_Traversearray(&LUA_Value35, g, h);
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  int marked = LUA_Value35;
  {
    i = 0;
    while (1)
    {
      if (!(i < nsize))
        break;
      {
        LUA_NodeTypeDef *n = (inv) ? (&h->node[(nsize - 1) - i]) : (&h->node[i]);
        if (((&n->i_val)->tt_ & 0x0F) == 0)
        {
          LUA_PRIVATE_GC_Clearkey(n);
        }
        else
        {
          int LUA_Value38;
          LUA_StatusTypeDef LUA_Status39 = LUA_PRIVATE_GC_Iscleared(&LUA_Value38, g, (n->u.key_tt & (1 << 6)) ? (n->u.key_val.gc) : (0));
          if (LUA_Status39 != 0)
          {
            return LUA_Status39;
          }
          if (LUA_Value38)
          {
            {
              hasclears = 1;
              int LUA_Value40 = !(!((&n->i_val)->tt_ & (1 << 6)));
              if (LUA_Value40)
              {
                (void) 0;
                LUA_Value40 = !(!((&n->i_val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
              }
              if (LUA_Value40)
              {
                hasww = 1;
              }
            }
          }
          else
          {
            int LUA_Value41 = !(!((&n->i_val)->tt_ & (1 << 6)));
            if (LUA_Value41)
            {
              (void) 0;
              LUA_Value41 = !(!((&n->i_val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
            }
            if (LUA_Value41)
            {
              {
                marked = 1;
                (void) 0;
                LUA_StatusTypeDef LUA_Status42 = LUA_PRIVATE_GC_Reallymarkobject(g, (&n->i_val)->value_.gc);
                if (LUA_Status42 != 0)
                {
                  return LUA_Status42;
                }
              }
            }
          }
        }
      }
      LUA_Continue37:
      {
        i++;
      }

    }

  }
  if (g->gcstate == 0)
  {
    (void) 0;
    LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->grayagain);
  }
  else
  {
    if (hasww)
    {
      (void) 0;
      LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->ephemeron);
    }
    else
    {
      if (hasclears)
      {
        (void) 0;
        LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->allweak);
      }
      else
      {
        (void) 0;
        LUA_PRIVATE_GC_Genlink(g, (LUA_GCObjectTypeDef *) h);
      }
    }
  }
  *pResult = marked;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traversestrongtable(LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h)
{
  LUA_NodeTypeDef *n;
  LUA_NodeTypeDef *limit = &h->node[(size_t) (1u << h->lsizenode)];
  int LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_GC_Traversearray(&LUA_Value43, g, h);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  LUA_Value43;
  {
    n = &h->node[0];
    while (1)
    {
      if (!(n < limit))
        break;
      {
        if (((&n->i_val)->tt_ & 0x0F) == 0)
        {
          LUA_PRIVATE_GC_Clearkey(n);
        }
        else
        {
          {
            (void) 0;
            {
              if ((n->u.key_tt & (1 << 6)) && (n->u.key_val.gc->marked & ((1 << 3) | (1 << 4))))
              {
                LUA_StatusTypeDef LUA_Status46 = LUA_PRIVATE_GC_Reallymarkobject(g, n->u.key_val.gc);
                if (LUA_Status46 != 0)
                {
                  return LUA_Status46;
                }
              }
            }
            ;
            {
              (void) (&g->mainth.l);
              (void) 0;
              int LUA_Value47 = !(!((&n->i_val)->tt_ & (1 << 6)));
              if (LUA_Value47)
              {
                (void) 0;
                LUA_Value47 = !(!((&n->i_val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
              }
              if (LUA_Value47)
              {
                (void) 0;
                LUA_StatusTypeDef LUA_Status48 = LUA_PRIVATE_GC_Reallymarkobject(g, (&n->i_val)->value_.gc);
                if (LUA_Status48 != 0)
                {
                  return LUA_Status48;
                }
              }
            }
            ;
          }
        }
      }
      LUA_Continue45:
      {
        n++;
      }

    }

  }
  (void) 0;
  LUA_PRIVATE_GC_Genlink(g, (LUA_GCObjectTypeDef *) h);
  return 0;
}


static int LUA_PRIVATE_GC_Getmode(LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h)
{
  const LUA_TValueTypeDef *mode = ((h->metatable == 0) || (h->metatable->flags & (1u << TM_MODE))) ? (0) : (LUA_TM_GetTm(h->metatable, TM_MODE, g->tmname[TM_MODE]));
  if ((mode == 0) || (!((mode->tt_ & 0x0F) == 4)))
  {
    return 0;
  }
  else
  {
    {
      (void) 0;
      (void) 0;
      char *LUA_Value49;
      if (((LUA_TStringTypeDef *) mode->value_.gc)->shrlen >= 0)
      {
        (void) 0;
        (void) 0;
        LUA_Value49 = (char *) (&((LUA_TStringTypeDef *) mode->value_.gc)->contents);
      }
      else
      {
        (void) 0;
        (void) 0;
        LUA_Value49 = ((LUA_TStringTypeDef *) mode->value_.gc)->contents;
      }
      const char *smode = LUA_Value49;
      const char *weakkey = strchr(smode, 'k');
      const char *weakvalue = strchr(smode, 'v');
      return ((weakkey != 0) << 1) | (weakvalue != 0);
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traversetable(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_TableTypeDef *h)
{
  {
    if (h->metatable)
    {
      {
        if (h->metatable->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) h->metatable);
          if (LUA_Status50 != 0)
          {
            return LUA_Status50;
          }
        }
      }
    }
    ;
  }
  ;
  switch (LUA_PRIVATE_GC_Getmode(g, h))
  {
    {
      case 0:
        ;
        LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_GC_Traversestrongtable(g, h);
        if (LUA_Status51 != 0)
      {
        return LUA_Status51;
      }
        break;

      case 1:
        ;
        LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_GC_Traverseweakvalue(g, h);
        if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
        break;

      case 2:
        ;
        int LUA_Value53;
        LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_GC_Traverseephemeron(&LUA_Value53, g, h, 0);
        if (LUA_Status54 != 0)
      {
        return LUA_Status54;
      }
        LUA_Value53;
        break;

      case 3:
        ;
        if (g->gcstate == 0)
      {
        (void) 0;
        LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->grayagain);
      }
      else
      {
        (void) 0;
        LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) h, &h->gclist, &g->allweak);
      }
        break;

    }
  }

  *pResult = (LUA_MemSizeTypeDef) ((1 + (2 * (1u << h->lsizenode))) + h->asize);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traverseudata(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_UdataTypeDef *u)
{
  int i;
  {
    if (u->metatable)
    {
      {
        if (u->metatable->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status55 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) u->metatable);
          if (LUA_Status55 != 0)
          {
            return LUA_Status55;
          }
        }
      }
    }
    ;
  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < u->nuvalue))
        break;
      {
        (void) (&g->mainth.l);
        (void) 0;
        int LUA_Value57 = !(!((&u->uv[i].uv)->tt_ & (1 << 6)));
        if (LUA_Value57)
        {
          (void) 0;
          LUA_Value57 = !(!((&u->uv[i].uv)->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value57)
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status58 = LUA_PRIVATE_GC_Reallymarkobject(g, (&u->uv[i].uv)->value_.gc);
          if (LUA_Status58 != 0)
          {
            return LUA_Status58;
          }
        }
      }
      LUA_Continue56:
      {
        i++;
      }

    }

  }
  ;
  (void) 0;
  LUA_PRIVATE_GC_Genlink(g, (LUA_GCObjectTypeDef *) u);
  *pResult = 1 + u->nuvalue;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traverseproto(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_ProtoTypeDef *f)
{
  int i;
  {
    if (f->source)
    {
      {
        if (f->source->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status59 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) f->source);
          if (LUA_Status59 != 0)
          {
            return LUA_Status59;
          }
        }
      }
    }
    ;
  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < f->sizek))
        break;
      {
        (void) (&g->mainth.l);
        (void) 0;
        int LUA_Value61 = !(!((&f->k[i])->tt_ & (1 << 6)));
        if (LUA_Value61)
        {
          (void) 0;
          LUA_Value61 = !(!((&f->k[i])->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value61)
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status62 = LUA_PRIVATE_GC_Reallymarkobject(g, (&f->k[i])->value_.gc);
          if (LUA_Status62 != 0)
          {
            return LUA_Status62;
          }
        }
      }
      LUA_Continue60:
      {
        i++;
      }

    }

  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < f->sizeupvalues))
        break;
      {
        if (f->upvalues[i].name)
        {
          {
            if (f->upvalues[i].name->marked & ((1 << 3) | (1 << 4)))
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status64 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) f->upvalues[i].name);
              if (LUA_Status64 != 0)
              {
                return LUA_Status64;
              }
            }
          }
        }
        ;
      }
      LUA_Continue63:
      {
        i++;
      }

    }

  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < f->sizep))
        break;
      {
        if (f->p[i])
        {
          {
            if (f->p[i]->marked & ((1 << 3) | (1 << 4)))
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status66 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) f->p[i]);
              if (LUA_Status66 != 0)
              {
                return LUA_Status66;
              }
            }
          }
        }
        ;
      }
      LUA_Continue65:
      {
        i++;
      }

    }

  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < f->sizelocvars))
        break;
      {
        if (f->locvars[i].varname)
        {
          {
            if (f->locvars[i].varname->marked & ((1 << 3) | (1 << 4)))
            {
              (void) 0;
              LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) f->locvars[i].varname);
              if (LUA_Status68 != 0)
              {
                return LUA_Status68;
              }
            }
          }
        }
        ;
      }
      LUA_Continue67:
      {
        i++;
      }

    }

  }
  ;
  *pResult = (((1 + f->sizek) + f->sizeupvalues) + f->sizep) + f->sizelocvars;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_TraverseCclosure(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_CClosureTypeDef *cl)
{
  int i;
  {
    i = 0;
    while (1)
    {
      if (!(i < cl->nupvalues))
        break;
      {
        (void) (&g->mainth.l);
        (void) 0;
        int LUA_Value70 = !(!((&cl->upvalue[i])->tt_ & (1 << 6)));
        if (LUA_Value70)
        {
          (void) 0;
          LUA_Value70 = !(!((&cl->upvalue[i])->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value70)
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status71 = LUA_PRIVATE_GC_Reallymarkobject(g, (&cl->upvalue[i])->value_.gc);
          if (LUA_Status71 != 0)
          {
            return LUA_Status71;
          }
        }
      }
      LUA_Continue69:
      {
        i++;
      }

    }

  }
  ;
  *pResult = 1 + cl->nupvalues;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_TraverseLclosure(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_LClosureTypeDef *cl)
{
  int i;
  {
    if (cl->p)
    {
      {
        if (cl->p->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status72 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) cl->p);
          if (LUA_Status72 != 0)
          {
            return LUA_Status72;
          }
        }
      }
    }
    ;
  }
  ;
  {
    i = 0;
    while (1)
    {
      if (!(i < cl->nupvalues))
        break;
      {
        LUA_UpValTypeDef *uv = cl->upvals[i];
        {
          if (uv)
          {
            {
              if (uv->marked & ((1 << 3) | (1 << 4)))
              {
                (void) 0;
                LUA_StatusTypeDef LUA_Status74 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) uv);
                if (LUA_Status74 != 0)
                {
                  return LUA_Status74;
                }
              }
            }
          }
          ;
        }
        ;
      }
      LUA_Continue73:
      {
        i++;
      }

    }

  }
  *pResult = 1 + cl->nupvalues;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Traversethread(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g, LUA_StateTypeDef *th)
{
  LUA_UpValTypeDef *uv;
  LUA_StkIdTypeDef o = th->stack.p;
  if (((th->marked & 7) > 1) || (g->gcstate == 0))
  {
    (void) 0;
    LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) th, &th->gclist, &g->grayagain);
  }
  if (o == 0)
  {
    *pResult = 0;
    return 0;
  }
  (void) 0;
  {
    while (1)
    {
      if (!(o < th->top.p))
        break;
      {
        (void) (&g->mainth.l);
        (void) 0;
        int LUA_Value76 = !(!((&o->val)->tt_ & (1 << 6)));
        if (LUA_Value76)
        {
          (void) 0;
          LUA_Value76 = !(!((&o->val)->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value76)
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_GC_Reallymarkobject(g, (&o->val)->value_.gc);
          if (LUA_Status77 != 0)
          {
            return LUA_Status77;
          }
        }
      }
      LUA_Continue75:
      {
        o++;
      }

    }

  }
  ;
  {
    uv = th->openupval;
    while (1)
    {
      if (!(uv != 0))
        break;
      {
        if (uv->marked & ((1 << 3) | (1 << 4)))
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status79 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) uv);
          if (LUA_Status79 != 0)
          {
            return LUA_Status79;
          }
        }
      }
      LUA_Continue78:
      {
        uv = uv->u.open.next;
      }

    }

  }
  ;
  if (g->gcstate == 2)
  {
    {
      if (!g->gcemergency)
      {
        LUA_StatusTypeDef LUA_Status80 = LUA_DO_ShrinkStack(th);
        if (LUA_Status80 != 0)
        {
          return LUA_Status80;
        }
      }
      {
        o = th->top.p;
        while (1)
        {
          if (!(o < (th->stack_last.p + 5)))
            break;
          (&o->val)->tt_ = 0 | (0 << 4);
          LUA_Continue81:
          {
            o++;
          }

        }

      }
      if ((!(th->twups != th)) && (th->openupval != 0))
      {
        {
          th->twups = g->twups;
          g->twups = th;
        }
      }
    }
  }
  *pResult = 1 + (th->top.p - th->stack.p);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Propagatemark(LUA_MemSizeTypeDef *pResult, LUA_Global_StateTypeDef *g)
{
  LUA_GCObjectTypeDef *o = g->gray;
  (void) 0;
  o->marked |= 1 << 5;
  g->gray = *LUA_PRIVATE_GC_Getgclist(o);
  switch (o->tt)
  {
    {
      case 5 | (0 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value82;
        LUA_StatusTypeDef LUA_Status83 = LUA_PRIVATE_GC_Traversetable(&LUA_Value82, g, (LUA_TableTypeDef *) o);
        if (LUA_Status83 != 0)
      {
        return LUA_Status83;
      }
        *pResult = LUA_Value82;
        return 0;

      case 7 | (0 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value84;
        LUA_StatusTypeDef LUA_Status85 = LUA_PRIVATE_GC_Traverseudata(&LUA_Value84, g, (LUA_UdataTypeDef *) o);
        if (LUA_Status85 != 0)
      {
        return LUA_Status85;
      }
        *pResult = LUA_Value84;
        return 0;

      case 6 | (0 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value86;
        LUA_StatusTypeDef LUA_Status87 = LUA_PRIVATE_GC_TraverseLclosure(&LUA_Value86, g, &((LUA_ClosureTypeDef *) o)->l);
        if (LUA_Status87 != 0)
      {
        return LUA_Status87;
      }
        *pResult = LUA_Value86;
        return 0;

      case 6 | (2 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value88;
        LUA_StatusTypeDef LUA_Status89 = LUA_PRIVATE_GC_TraverseCclosure(&LUA_Value88, g, &((LUA_ClosureTypeDef *) o)->c);
        if (LUA_Status89 != 0)
      {
        return LUA_Status89;
      }
        *pResult = LUA_Value88;
        return 0;

      case (9 + 1) | (0 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value90;
        LUA_StatusTypeDef LUA_Status91 = LUA_PRIVATE_GC_Traverseproto(&LUA_Value90, g, (LUA_ProtoTypeDef *) o);
        if (LUA_Status91 != 0)
      {
        return LUA_Status91;
      }
        *pResult = LUA_Value90;
        return 0;

      case 8 | (0 << 4):
        ;
        (void) 0;
        LUA_MemSizeTypeDef LUA_Value92;
        LUA_StatusTypeDef LUA_Status93 = LUA_PRIVATE_GC_Traversethread(&LUA_Value92, g, (LUA_StateTypeDef *) o);
        if (LUA_Status93 != 0)
      {
        return LUA_Status93;
      }
        *pResult = LUA_Value92;
        return 0;

      default:
        ;
        (void) 0;
        *pResult = 0;
        return 0;

    }
  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Propagateall(LUA_Global_StateTypeDef *g)
{
  {
    while (1)
    {
      if (!g->gray)
        break;
      LUA_MemSizeTypeDef LUA_Value95;
      LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_GC_Propagatemark(&LUA_Value95, g);
      if (LUA_Status96 != 0)
      {
        return LUA_Status96;
      }
      LUA_Value95;
      LUA_Continue94:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Convergeephemerons(LUA_Global_StateTypeDef *g)
{
  int changed;
  int dir = 0;
  while (1)
  {
    {
      LUA_GCObjectTypeDef *w;
      LUA_GCObjectTypeDef *next = g->ephemeron;
      g->ephemeron = 0;
      changed = 0;
      {
        while (1)
        {
          if (!((w = next) != 0))
            break;
          {
            (void) 0;
            LUA_TableTypeDef *h = (LUA_TableTypeDef *) w;
            next = h->gclist;
            (void) 0;
            h->marked |= 1 << 5;
            int LUA_Value99;
            LUA_StatusTypeDef LUA_Status100 = LUA_PRIVATE_GC_Traverseephemeron(&LUA_Value99, g, h, dir);
            if (LUA_Status100 != 0)
            {
              return LUA_Status100;
            }
            if (LUA_Value99)
            {
              {
                LUA_StatusTypeDef LUA_Status101 = LUA_PRIVATE_GC_Propagateall(g);
                if (LUA_Status101 != 0)
                {
                  return LUA_Status101;
                }
                changed = 1;
              }
            }
          }
          LUA_Continue98:
          {
            ;
          }

        }

      }
      dir = !dir;
    }
    LUA_Continue97:
    {
      if (!changed)
        break;
    }

  }

  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Clearbykeys(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *l)
{
  {
    while (1)
    {
      if (!l)
        break;
      {
        (void) 0;
        LUA_TableTypeDef *h = (LUA_TableTypeDef *) l;
        LUA_NodeTypeDef *limit = &h->node[(size_t) (1u << h->lsizenode)];
        LUA_NodeTypeDef *n;
        {
          n = &h->node[0];
          while (1)
          {
            if (!(n < limit))
              break;
            {
              int LUA_Value104;
              LUA_StatusTypeDef LUA_Status105 = LUA_PRIVATE_GC_Iscleared(&LUA_Value104, g, (n->u.key_tt & (1 << 6)) ? (n->u.key_val.gc) : (0));
              if (LUA_Status105 != 0)
              {
                return LUA_Status105;
              }
              if (LUA_Value104)
              {
                (&n->i_val)->tt_ = 0 | (1 << 4);
              }
              if (((&n->i_val)->tt_ & 0x0F) == 0)
              {
                LUA_PRIVATE_GC_Clearkey(n);
              }
            }
            LUA_Continue103:
            {
              n++;
            }

          }

        }
      }
      LUA_Continue102:
      {
        (void) 0;
        l = ((LUA_TableTypeDef *) l)->gclist;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Clearbyvalues(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *l, LUA_GCObjectTypeDef *f)
{
  {
    while (1)
    {
      if (!(l != f))
        break;
      {
        (void) 0;
        LUA_TableTypeDef *h = (LUA_TableTypeDef *) l;
        LUA_NodeTypeDef *n;
        LUA_NodeTypeDef *limit = &h->node[(size_t) (1u << h->lsizenode)];
        unsigned int i;
        unsigned int asize = h->asize;
        {
          i = 0;
          while (1)
          {
            if (!(i < asize))
              break;
            {
              LUA_GCObjectTypeDef *o = ((*((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + i)) & (1 << 6)) ? (((h->array - 1) - i)->gc) : (0);
              int LUA_Value108;
              LUA_StatusTypeDef LUA_Status109 = LUA_PRIVATE_GC_Iscleared(&LUA_Value108, g, o);
              if (LUA_Status109 != 0)
              {
                return LUA_Status109;
              }
              if (LUA_Value108)
              {
                *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + i) = 0 | (1 << 4);
              }
            }
            LUA_Continue107:
            {
              i++;
            }

          }

        }
        {
          n = &h->node[0];
          while (1)
          {
            if (!(n < limit))
              break;
            {
              struct LUA_GCObjectTypeDef *LUA_Value111;
              if ((&n->i_val)->tt_ & (1 << 6))
              {
                (void) 0;
                LUA_Value111 = (&n->i_val)->value_.gc;
              }
              else
              {
                LUA_Value111 = 0;
              }
              int LUA_Value112;
              LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_GC_Iscleared(&LUA_Value112, g, LUA_Value111);
              if (LUA_Status113 != 0)
              {
                return LUA_Status113;
              }
              if (LUA_Value112)
              {
                (&n->i_val)->tt_ = 0 | (1 << 4);
              }
              if (((&n->i_val)->tt_ & 0x0F) == 0)
              {
                LUA_PRIVATE_GC_Clearkey(n);
              }
            }
            LUA_Continue110:
            {
              n++;
            }

          }

        }
      }
      LUA_Continue106:
      {
        (void) 0;
        l = ((LUA_TableTypeDef *) l)->gclist;
      }

    }

  }
  return 0;
}


static void LUA_PRIVATE_GC_Freeupval(LUA_StateTypeDef *L, LUA_UpValTypeDef *uv)
{
  if (uv->v.p != (&uv->u.value))
  {
    LUA_FUNC_Unlinkupval(uv);
  }
  LUA_MEM_Free(L, uv, sizeof(*uv));
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Freeobj(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o)
{
  (void) 0;
  switch (o->tt)
  {
    {
      case (9 + 1) | (0 << 4):
        ;
        (void) 0;
        LUA_FUNC_FreeproTo(L, (LUA_ProtoTypeDef *) o);
        break;

      case 9 | (0 << 4):
        ;
        (void) 0;
        LUA_PRIVATE_GC_Freeupval(L, (LUA_UpValTypeDef *) o);
        break;

      case 6 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_LClosureTypeDef *cl = &((LUA_ClosureTypeDef *) o)->l;
        LUA_MEM_Free(L, cl, offsetof(LUA_LClosureTypeDef, upvals) + ((sizeof(LUA_UpValTypeDef *)) * ((unsigned int) cl->nupvalues)));
        break;
      }

      case 6 | (2 << 4):
        ;
      {
        (void) 0;
        LUA_CClosureTypeDef *cl = &((LUA_ClosureTypeDef *) o)->c;
        LUA_MEM_Free(L, cl, offsetof(LUA_CClosureTypeDef, upvalue) + ((sizeof(LUA_TValueTypeDef)) * ((unsigned int) cl->nupvalues)));
        break;
      }

      case 5 | (0 << 4):
        ;
        (void) 0;
        LUA_StatusTypeDef LUA_Status114 = LUA_TABLE_Free(L, (LUA_TableTypeDef *) o);
        if (LUA_Status114 != 0)
      {
        return LUA_Status114;
      }
        break;

      case 8 | (0 << 4):
        ;
        (void) 0;
        LUA_StatusTypeDef LUA_Status115 = LUA_STATE_FreeThread(L, (LUA_StateTypeDef *) o);
        if (LUA_Status115 != 0)
      {
        return LUA_Status115;
      }
        break;

      case 7 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_UdataTypeDef *u = (LUA_UdataTypeDef *) o;
        LUA_MEM_Free(L, o, ((u->nuvalue == 0) ? (offsetof(LUA_Udata0TypeDef, bindata)) : (offsetof(LUA_UdataTypeDef, uv) + ((sizeof(LUA_UValueTypeDef)) * u->nuvalue))) + u->len);
        break;
      }

      case 4 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) o;
        LUA_STRING_Remove(L, ts);
        LUA_MEM_Free(L, ts, offsetof(LUA_TStringTypeDef, contents) + ((((unsigned int) ts->shrlen) + 1) * (sizeof(char))));
        break;
      }

      case 4 | (1 << 4):
        ;
      {
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) o;
        if (ts->shrlen == (-3))
        {
          (*ts->falloc)(ts->ud, ts->contents, ts->u.lnglen + 1, 0);
        }
        LUA_MEM_Free(L, ts, LUA_STRING_SizeLngstr(ts->u.lnglen, ts->shrlen));
        break;
      }

      default:
        ;
        (void) 0;

    }
  }

  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Sweeplist(LUA_GCObjectTypeDef ***pResult, LUA_StateTypeDef *L, LUA_GCObjectTypeDef **p, LUA_MemSizeTypeDef countin)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  int ow = g->currentwhite ^ ((1 << 3) | (1 << 4));
  int white = (LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)));
  {
    while (1)
    {
      if (!(((*p) != 0) && ((countin--) > 0)))
        break;
      {
        LUA_GCObjectTypeDef *curr = *p;
        int marked = curr->marked;
        if (marked & ow)
        {
          {
            *p = curr->next;
            LUA_StatusTypeDef LUA_Status117 = LUA_PRIVATE_GC_Freeobj(L, curr);
            if (LUA_Status117 != 0)
            {
              return LUA_Status117;
            }
          }
        }
        else
        {
          {
            curr->marked = (LUA_ByteTypeDef) (((marked & (~(((1 << 5) | ((1 << 3) | (1 << 4))) | 7))) | white) | 0);
            p = &curr->next;
          }
        }
      }
      LUA_Continue116:
      {
        ;
      }

    }

  }
  *pResult = ((*p) == 0) ? (0) : (p);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Sweeptolive(LUA_GCObjectTypeDef ***pResult, LUA_StateTypeDef *L, LUA_GCObjectTypeDef **p)
{
  LUA_GCObjectTypeDef **old = p;
  while (1)
  {
    {
      LUA_GCObjectTypeDef **LUA_Value119;
      LUA_StatusTypeDef LUA_Status120 = LUA_PRIVATE_GC_Sweeplist(&LUA_Value119, L, p, 1);
      if (LUA_Status120 != 0)
      {
        return LUA_Status120;
      }
      p = LUA_Value119;
    }
    LUA_Continue118:
    {
      if (!(p == old))
        break;
    }

  }

  *pResult = p;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_CheckSizes(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  if (!g->gcemergency)
  {
    {
      if (g->strt.nuse < (g->strt.size / 4))
      {
        LUA_StatusTypeDef LUA_Status121 = LUA_STRING_ReSize(L, g->strt.size / 2);
        if (LUA_Status121 != 0)
        {
          return LUA_Status121;
        }
      }
    }
  }
  return 0;
}


static LUA_GCObjectTypeDef *LUA_PRIVATE_GC_Udata2finalize(LUA_Global_StateTypeDef *g)
{
  LUA_GCObjectTypeDef *o = g->tobefnz;
  (void) 0;
  g->tobefnz = o->next;
  o->next = g->allgc;
  g->allgc = o;
  o->marked &= (LUA_ByteTypeDef) (~(1 << 6));
  if ((3 <= g->gcstate) && (g->gcstate <= 6))
  {
    o->marked = (LUA_ByteTypeDef) ((o->marked & (~((1 << 5) | ((1 << 3) | (1 << 4))))) | ((LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)))));
  }
  else
  {
    if ((o->marked & 7) == 3)
    {
      g->firstold1 = o;
    }
  }
  return o;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Dothecall(LUA_StateTypeDef *L, void *ud)
{
  (void) ud;
  LUA_StatusTypeDef LUA_Status122 = LUA_DO_CallNoYield(L, L->top.p - 2, 0);
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_GCTM(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  const LUA_TValueTypeDef *tm;
  LUA_TValueTypeDef v;
  (void) 0;
  {
    LUA_TValueTypeDef *io = &v;
    LUA_GCObjectTypeDef *i_g = LUA_PRIVATE_GC_Udata2finalize(g);
    io->value_.gc = i_g;
    io->tt_ = i_g->tt | (1 << 6);
  }
  ;
  tm = LUA_TM_GetTmbyobj(L, &v, TM_GC);
  if (!((tm->tt_ & 0x0F) == 0))
  {
    {
      LUA_ThreadStatusTypeDef status;
      LUA_ByteTypeDef oldah = L->allowhook;
      LUA_ByteTypeDef oldgcstp = g->gcstp;
      g->gcstp |= 2;
      L->allowhook = 0;
      {
        LUA_TValueTypeDef *io1 = &(L->top.p++)->val;
        const LUA_TValueTypeDef *io2 = tm;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      {
        LUA_TValueTypeDef *io1 = &(L->top.p++)->val;
        const LUA_TValueTypeDef *io2 = &v;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) L;
        (void) 0;
        (void) 0;
      }
      ;
      L->ci->callstatus |= ((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1;
      LUA_ThreadStatusTypeDef LUA_Value123;
      LUA_StatusTypeDef LUA_Status124 = LUA_DO_PCall(&LUA_Value123, L, LUA_PRIVATE_GC_Dothecall, 0, ((char *) (L->top.p - 2)) - ((char *) L->stack.p), 0);
      if (LUA_Status124 != 0)
      {
        return LUA_Status124;
      }
      status = LUA_Value123;
      L->ci->callstatus &= ~(((((((((((LUA_UInt32TypeDef) (1u << (12 + 3))) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1) << 1);
      L->allowhook = oldah;
      g->gcstp = oldgcstp;
      if (__builtin_expect((status != 0) != 0, 0))
      {
        {
          LUA_StatusTypeDef LUA_Status125 = LUA_STATE_WarnError(L, "__gc");
          if (LUA_Status125 != 0)
          {
            return LUA_Status125;
          }
          L->top.p--;
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Callallpendingfinalizers(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  {
    while (1)
    {
      if (!g->tobefnz)
        break;
      LUA_StatusTypeDef LUA_Status127 = LUA_PRIVATE_GC_GCTM(L);
      if (LUA_Status127 != 0)
      {
        return LUA_Status127;
      }
      LUA_Continue126:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_GCObjectTypeDef **LUA_PRIVATE_GC_Findlast(LUA_GCObjectTypeDef **p)
{
  {
    while (1)
    {
      if (!((*p) != 0))
        break;
      p = &(*p)->next;
      LUA_Continue128:
      {
        ;
      }

    }

  }
  return p;
}


static void LUA_PRIVATE_GC_Separatetobefnz(LUA_Global_StateTypeDef *g, int all)
{
  LUA_GCObjectTypeDef *curr;
  LUA_GCObjectTypeDef **p = &g->finobj;
  LUA_GCObjectTypeDef **lastnext = LUA_PRIVATE_GC_Findlast(&g->tobefnz);
  {
    while (1)
    {
      if (!((curr = *p) != g->finobjold1))
        break;
      {
        (void) 0;
        if (!((curr->marked & ((1 << 3) | (1 << 4))) || all))
        {
          p = &curr->next;
        }
        else
        {
          {
            if (curr == g->finobjsur)
            {
              g->finobjsur = curr->next;
            }
            *p = curr->next;
            curr->next = *lastnext;
            *lastnext = curr;
            lastnext = &curr->next;
          }
        }
      }
      LUA_Continue129:
      {
        ;
      }

    }

  }
}


static void LUA_PRIVATE_GC_Checkpointer(LUA_GCObjectTypeDef **p, LUA_GCObjectTypeDef *o)
{
  if (o == (*p))
  {
    *p = o->next;
  }
}


static void LUA_PRIVATE_GC_Correctpointers(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *o)
{
  LUA_PRIVATE_GC_Checkpointer(&g->survival, o);
  LUA_PRIVATE_GC_Checkpointer(&g->old1, o);
  LUA_PRIVATE_GC_Checkpointer(&g->reallyold, o);
  LUA_PRIVATE_GC_Checkpointer(&g->firstold1, o);
}


LUA_StatusTypeDef LUA_GC_CheckFinalizer(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o, LUA_TableTypeDef *mt)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  if (((o->marked & (1 << 6)) || ((((mt == 0) || (mt->flags & (1u << TM_GC))) ? (0) : (LUA_TM_GetTm(mt, TM_GC, g->tmname[TM_GC]))) == 0)) || (g->gcstp & 4))
  {
    return 0;
  }
  else
  {
    {
      LUA_GCObjectTypeDef **p;
      if ((3 <= g->gcstate) && (g->gcstate <= 6))
      {
        {
          o->marked = (LUA_ByteTypeDef) ((o->marked & (~((1 << 5) | ((1 << 3) | (1 << 4))))) | ((LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)))));
          if (g->sweepgc == (&o->next))
          {
            LUA_GCObjectTypeDef **LUA_Value130;
            LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_GC_Sweeptolive(&LUA_Value130, L, g->sweepgc);
            if (LUA_Status131 != 0)
            {
              return LUA_Status131;
            }
            g->sweepgc = LUA_Value130;
          }
        }
      }
      else
      {
        LUA_PRIVATE_GC_Correctpointers(g, o);
      }
      {
        p = &g->allgc;
        while (1)
        {
          if (!((*p) != o))
            break;
          {
          }
          LUA_Continue132:
          {
            p = &(*p)->next;
          }

        }

      }
      *p = o->next;
      o->next = g->finobj;
      g->finobj = o;
      o->marked |= 1 << 6;
    }
  }
  return 0;
}


static void LUA_PRIVATE_GC_Setpause(LUA_Global_StateTypeDef *g)
{
  LUA_MemSizeTypeDef threshold = LUA_OBJECT_Applyparam(g->gcparams[3], g->GCmarked);
  LUA_MemSizeTypeDef debt = threshold - (g->GCtotalbytes - g->GCdebt);
  if (debt < 0)
  {
    debt = 0;
  }
  LUA_STATE_SetDebt(g, debt);
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Sweep2old(LUA_StateTypeDef *L, LUA_GCObjectTypeDef **p)
{
  LUA_GCObjectTypeDef *curr;
  LUA_Global_StateTypeDef *g = L->l_G;
  {
    while (1)
    {
      if (!((curr = *p) != 0))
        break;
      {
        if (curr->marked & ((1 << 3) | (1 << 4)))
        {
          {
            (void) 0;
            *p = curr->next;
            LUA_StatusTypeDef LUA_Status134 = LUA_PRIVATE_GC_Freeobj(L, curr);
            if (LUA_Status134 != 0)
            {
              return LUA_Status134;
            }
          }
        }
        else
        {
          {
            curr->marked = (LUA_ByteTypeDef) ((curr->marked & (~7)) | 4);
            if (curr->tt == (8 | (0 << 4)))
            {
              {
                (void) 0;
                LUA_StateTypeDef *th = (LUA_StateTypeDef *) curr;
                (void) 0;
                LUA_PRIVATE_GC_Linkgclist_((LUA_GCObjectTypeDef *) th, &th->gclist, &g->grayagain);
              }
            }
            else
            {
              int LUA_Value135 = !(!(curr->tt == (9 | (0 << 4))));
              if (LUA_Value135)
              {
                (void) 0;
                (void) 0;
                LUA_Value135 = !(!(((LUA_UpValTypeDef *) curr)->v.p != (&((LUA_UpValTypeDef *) curr)->u.value)));
              }
              if (LUA_Value135)
              {
                curr->marked &= (LUA_ByteTypeDef) (~((1 << 5) | ((1 << 3) | (1 << 4))));
              }
              else
              {
                (void) 0;
                curr->marked |= 1 << 5;
              }
            }
            p = &curr->next;
          }
        }
      }
      LUA_Continue133:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Sweepgen(LUA_GCObjectTypeDef ***pResult, LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef **p, LUA_GCObjectTypeDef *limit, LUA_GCObjectTypeDef **pfirstold1, LUA_MemSizeTypeDef *paddedold)
{
  static const LUA_ByteTypeDef nextage[] = {1, 3, 3, 4, 4, 5, 6};
  LUA_MemSizeTypeDef addedold = 0;
  int white = (LUA_ByteTypeDef) (g->currentwhite & ((1 << 3) | (1 << 4)));
  LUA_GCObjectTypeDef *curr;
  {
    while (1)
    {
      if (!((curr = *p) != limit))
        break;
      {
        if (curr->marked & ((1 << 3) | (1 << 4)))
        {
          {
            (void) 0;
            *p = curr->next;
            LUA_StatusTypeDef LUA_Status137 = LUA_PRIVATE_GC_Freeobj(L, curr);
            if (LUA_Status137 != 0)
            {
              return LUA_Status137;
            }
          }
        }
        else
        {
          {
            int age = curr->marked & 7;
            if (age == 0)
            {
              {
                int marked = curr->marked & (~(((1 << 5) | ((1 << 3) | (1 << 4))) | 7));
                curr->marked = (LUA_ByteTypeDef) ((marked | 1) | white);
              }
            }
            else
            {
              {
                (void) 0;
                curr->marked = (LUA_ByteTypeDef) ((curr->marked & (~7)) | nextage[age]);
                if ((curr->marked & 7) == 3)
                {
                  {
                    LUA_MemSizeTypeDef LUA_Value138;
                    LUA_StatusTypeDef LUA_Status139 = LUA_PRIVATE_GC_Objsize(&LUA_Value138, curr);
                    if (LUA_Status139 != 0)
                    {
                      return LUA_Status139;
                    }
                    addedold += LUA_Value138;
                    if ((*pfirstold1) == 0)
                    {
                      *pfirstold1 = curr;
                    }
                  }
                }
              }
            }
            p = &curr->next;
          }
        }
      }
      LUA_Continue136:
      {
        ;
      }

    }

  }
  *paddedold += addedold;
  *pResult = p;
  return 0;
  return 0;
}


static LUA_GCObjectTypeDef **LUA_PRIVATE_GC_Correctgraylist(LUA_GCObjectTypeDef **p)
{
  LUA_GCObjectTypeDef *curr;
  {
    while (1)
    {
      if (!((curr = *p) != 0))
        break;
      {
        LUA_GCObjectTypeDef **next = LUA_PRIVATE_GC_Getgclist(curr);
        if (curr->marked & ((1 << 3) | (1 << 4)))
        {
          goto remove;
        }
        else
        {
          if ((curr->marked & 7) == 5)
          {
            {
              (void) 0;
              (void) 0;
              curr->marked |= 1 << 5;
              curr->marked = (LUA_ByteTypeDef) ((curr->marked & (~7)) | 6);
              goto remain;
            }
          }
          else
          {
            if (curr->tt == (8 | (0 << 4)))
            {
              {
                (void) 0;
                goto remain;
              }
            }
            else
            {
              {
                (void) 0;
                if ((curr->marked & 7) == 6)
                {
                  curr->marked = (LUA_ByteTypeDef) ((curr->marked & (~7)) | 4);
                }
                (void) 0;
                curr->marked |= 1 << 5;
                goto remove;
              }
            }
          }
        }
        remove:
        {
          *p = *next;
        }

        goto LUA_Continue140;
        remain:
        {
          p = next;
        }

        goto LUA_Continue140;
      }
      LUA_Continue140:
      {
        ;
      }

    }

  }
  return p;
}


static void LUA_PRIVATE_GC_Correctgraylists(LUA_Global_StateTypeDef *g)
{
  LUA_GCObjectTypeDef **list = LUA_PRIVATE_GC_Correctgraylist(&g->grayagain);
  *list = g->weak;
  g->weak = 0;
  list = LUA_PRIVATE_GC_Correctgraylist(list);
  *list = g->allweak;
  g->allweak = 0;
  list = LUA_PRIVATE_GC_Correctgraylist(list);
  *list = g->ephemeron;
  g->ephemeron = 0;
  LUA_PRIVATE_GC_Correctgraylist(list);
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Markold(LUA_Global_StateTypeDef *g, LUA_GCObjectTypeDef *from, LUA_GCObjectTypeDef *to)
{
  LUA_GCObjectTypeDef *p;
  {
    p = from;
    while (1)
    {
      if (!(p != to))
        break;
      {
        if ((p->marked & 7) == 3)
        {
          {
            (void) 0;
            p->marked = (LUA_ByteTypeDef) ((p->marked & (~7)) | 4);
            if (p->marked & (1 << 5))
            {
              LUA_StatusTypeDef LUA_Status142 = LUA_PRIVATE_GC_Reallymarkobject(g, p);
              if (LUA_Status142 != 0)
              {
                return LUA_Status142;
              }
            }
          }
        }
      }
      LUA_Continue141:
      {
        p = p->next;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Finishgencycle(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_PRIVATE_GC_Correctgraylists(g);
  LUA_StatusTypeDef LUA_Status143 = LUA_PRIVATE_GC_CheckSizes(L, g);
  if (LUA_Status143 != 0)
  {
    return LUA_Status143;
  }
  g->gcstate = 0;
  int LUA_Value146 = !(!((g->tobefnz != 0) && (!g->gcemergency)));
  if (LUA_Value146)
  {
    int LUA_Value144;
    LUA_StatusTypeDef LUA_Status145 = LUA_DO_CheckMinStack(&LUA_Value144, L);
    if (LUA_Status145 != 0)
    {
      return LUA_Status145;
    }
    LUA_Value146 = !(!LUA_Value144);
  }
  if (LUA_Value146)
  {
    LUA_StatusTypeDef LUA_Status147 = LUA_PRIVATE_GC_Callallpendingfinalizers(L);
    if (LUA_Status147 != 0)
    {
      return LUA_Status147;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Minor2inc(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g, LUA_ByteTypeDef kind)
{
  g->GCmajorminor = g->GCmarked;
  g->gckind = kind;
  g->reallyold = (g->old1 = (g->survival = 0));
  g->finobjrold = (g->finobjold1 = (g->finobjsur = 0));
  LUA_StatusTypeDef LUA_Status148 = LUA_PRIVATE_GC_Entersweep(L);
  if (LUA_Status148 != 0)
  {
    return LUA_Status148;
  }
  LUA_STATE_SetDebt(g, LUA_OBJECT_Applyparam(g->gcparams[5], 100));
  return 0;
}


static int LUA_PRIVATE_GC_Checkminormajor(LUA_Global_StateTypeDef *g)
{
  LUA_MemSizeTypeDef limit = LUA_OBJECT_Applyparam(g->gcparams[2], g->GCmajorminor);
  if (limit == 0)
  {
    return 0;
  }
  return g->GCmarked >= limit;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Youngcollection(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_MemSizeTypeDef addedold1 = 0;
  LUA_MemSizeTypeDef marked = g->GCmarked;
  LUA_GCObjectTypeDef **psurvival;
  LUA_GCObjectTypeDef *dummy;
  (void) 0;
  if (g->firstold1)
  {
    {
      LUA_StatusTypeDef LUA_Status149 = LUA_PRIVATE_GC_Markold(g, g->firstold1, g->reallyold);
      if (LUA_Status149 != 0)
      {
        return LUA_Status149;
      }
      g->firstold1 = 0;
    }
  }
  LUA_StatusTypeDef LUA_Status150 = LUA_PRIVATE_GC_Markold(g, g->finobj, g->finobjrold);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  LUA_StatusTypeDef LUA_Status151 = LUA_PRIVATE_GC_Markold(g, g->tobefnz, 0);
  if (LUA_Status151 != 0)
  {
    return LUA_Status151;
  }
  LUA_StatusTypeDef LUA_Status152 = LUA_PRIVATE_GC_Atomic(L);
  if (LUA_Status152 != 0)
  {
    return LUA_Status152;
  }
  g->gcstate = 3;
  LUA_GCObjectTypeDef **LUA_Value153;
  LUA_StatusTypeDef LUA_Status154 = LUA_PRIVATE_GC_Sweepgen(&LUA_Value153, L, g, &g->allgc, g->survival, &g->firstold1, &addedold1);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  psurvival = LUA_Value153;
  LUA_GCObjectTypeDef **LUA_Value155;
  LUA_StatusTypeDef LUA_Status156 = LUA_PRIVATE_GC_Sweepgen(&LUA_Value155, L, g, psurvival, g->old1, &g->firstold1, &addedold1);
  if (LUA_Status156 != 0)
  {
    return LUA_Status156;
  }
  LUA_Value155;
  g->reallyold = g->old1;
  g->old1 = *psurvival;
  g->survival = g->allgc;
  dummy = 0;
  LUA_GCObjectTypeDef **LUA_Value157;
  LUA_StatusTypeDef LUA_Status158 = LUA_PRIVATE_GC_Sweepgen(&LUA_Value157, L, g, &g->finobj, g->finobjsur, &dummy, &addedold1);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  psurvival = LUA_Value157;
  LUA_GCObjectTypeDef **LUA_Value159;
  LUA_StatusTypeDef LUA_Status160 = LUA_PRIVATE_GC_Sweepgen(&LUA_Value159, L, g, psurvival, g->finobjold1, &dummy, &addedold1);
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  LUA_Value159;
  g->finobjrold = g->finobjold1;
  g->finobjold1 = *psurvival;
  g->finobjsur = g->finobj;
  LUA_GCObjectTypeDef **LUA_Value161;
  LUA_StatusTypeDef LUA_Status162 = LUA_PRIVATE_GC_Sweepgen(&LUA_Value161, L, g, &g->tobefnz, 0, &dummy, &addedold1);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  LUA_Value161;
  g->GCmarked = marked + addedold1;
  if (LUA_PRIVATE_GC_Checkminormajor(g))
  {
    {
      LUA_StatusTypeDef LUA_Status163 = LUA_PRIVATE_GC_Minor2inc(L, g, 2);
      if (LUA_Status163 != 0)
      {
        return LUA_Status163;
      }
      g->GCmarked = 0;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status164 = LUA_PRIVATE_GC_Finishgencycle(L, g);
    if (LUA_Status164 != 0)
    {
      return LUA_Status164;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Atomic2gen(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_PRIVATE_GC_Cleargraylists(g);
  g->gcstate = 3;
  LUA_StatusTypeDef LUA_Status165 = LUA_PRIVATE_GC_Sweep2old(L, &g->allgc);
  if (LUA_Status165 != 0)
  {
    return LUA_Status165;
  }
  g->reallyold = (g->old1 = (g->survival = g->allgc));
  g->firstold1 = 0;
  LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_GC_Sweep2old(L, &g->finobj);
  if (LUA_Status166 != 0)
  {
    return LUA_Status166;
  }
  g->finobjrold = (g->finobjold1 = (g->finobjsur = g->finobj));
  LUA_StatusTypeDef LUA_Status167 = LUA_PRIVATE_GC_Sweep2old(L, &g->tobefnz);
  if (LUA_Status167 != 0)
  {
    return LUA_Status167;
  }
  g->gckind = 1;
  g->GCmajorminor = g->GCmarked;
  g->GCmarked = 0;
  LUA_StatusTypeDef LUA_Status168 = LUA_PRIVATE_GC_Finishgencycle(L, g);
  if (LUA_Status168 != 0)
  {
    return LUA_Status168;
  }
  return 0;
}


static void LUA_PRIVATE_GC_Setminordebt(LUA_Global_StateTypeDef *g)
{
  LUA_STATE_SetDebt(g, LUA_OBJECT_Applyparam(g->gcparams[0], g->GCmajorminor));
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Entergen(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_StatusTypeDef LUA_Status169 = LUA_GC_RuntilState(L, 8, 1);
  if (LUA_Status169 != 0)
  {
    return LUA_Status169;
  }
  LUA_StatusTypeDef LUA_Status170 = LUA_GC_RuntilState(L, 0, 1);
  if (LUA_Status170 != 0)
  {
    return LUA_Status170;
  }
  LUA_StatusTypeDef LUA_Status171 = LUA_PRIVATE_GC_Atomic(L);
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  LUA_StatusTypeDef LUA_Status172 = LUA_PRIVATE_GC_Atomic2gen(L, g);
  if (LUA_Status172 != 0)
  {
    return LUA_Status172;
  }
  LUA_PRIVATE_GC_Setminordebt(g);
  return 0;
}


LUA_StatusTypeDef LUA_GC_Changemode(LUA_StateTypeDef *L, int newmode)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  if (g->gckind == 2)
  {
    g->gckind = 0;
  }
  if (newmode != g->gckind)
  {
    {
      if (newmode == 0)
      {
        LUA_StatusTypeDef LUA_Status173 = LUA_PRIVATE_GC_Minor2inc(L, g, 0);
        if (LUA_Status173 != 0)
        {
          return LUA_Status173;
        }
      }
      else
      {
        {
          (void) 0;
          LUA_StatusTypeDef LUA_Status174 = LUA_PRIVATE_GC_Entergen(L, g);
          if (LUA_Status174 != 0)
          {
            return LUA_Status174;
          }
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Fullgen(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_GC_Minor2inc(L, g, 0);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  LUA_StatusTypeDef LUA_Status176 = LUA_PRIVATE_GC_Entergen(L, g);
  if (LUA_Status176 != 0)
  {
    return LUA_Status176;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Checkmajorminor(int *pResult, LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  if (g->gckind == 2)
  {
    {
      LUA_MemSizeTypeDef numbytes = g->GCtotalbytes - g->GCdebt;
      LUA_MemSizeTypeDef addedbytes = numbytes - g->GCmajorminor;
      LUA_MemSizeTypeDef limit = LUA_OBJECT_Applyparam(g->gcparams[1], addedbytes);
      LUA_MemSizeTypeDef tobecollected = numbytes - g->GCmarked;
      if (tobecollected > limit)
      {
        {
          LUA_StatusTypeDef LUA_Status177 = LUA_PRIVATE_GC_Atomic2gen(L, g);
          if (LUA_Status177 != 0)
          {
            return LUA_Status177;
          }
          LUA_PRIVATE_GC_Setminordebt(g);
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  g->GCmajorminor = g->GCmarked;
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Entersweep(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  g->gcstate = 3;
  (void) 0;
  LUA_GCObjectTypeDef **LUA_Value178;
  LUA_StatusTypeDef LUA_Status179 = LUA_PRIVATE_GC_Sweeptolive(&LUA_Value178, L, &g->allgc);
  if (LUA_Status179 != 0)
  {
    return LUA_Status179;
  }
  g->sweepgc = LUA_Value178;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Deletelist(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *p, LUA_GCObjectTypeDef *limit)
{
  {
    while (1)
    {
      if (!(p != limit))
        break;
      {
        LUA_GCObjectTypeDef *next = p->next;
        LUA_StatusTypeDef LUA_Status181 = LUA_PRIVATE_GC_Freeobj(L, p);
        if (LUA_Status181 != 0)
        {
          return LUA_Status181;
        }
        p = next;
      }
      LUA_Continue180:
      {
        ;
      }

    }

  }
  return 0;
}


LUA_StatusTypeDef LUA_GC_Freeallobjects(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  g->gcstp = 4;
  LUA_StatusTypeDef LUA_Status182 = LUA_GC_Changemode(L, 0);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  LUA_PRIVATE_GC_Separatetobefnz(g, 1);
  (void) 0;
  LUA_StatusTypeDef LUA_Status183 = LUA_PRIVATE_GC_Callallpendingfinalizers(L);
  if (LUA_Status183 != 0)
  {
    return LUA_Status183;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status184 = LUA_PRIVATE_GC_Deletelist(L, g->allgc, (LUA_GCObjectTypeDef *) (&g->mainth.l));
  if (LUA_Status184 != 0)
  {
    return LUA_Status184;
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status185 = LUA_PRIVATE_GC_Deletelist(L, g->fixedgc, 0);
  if (LUA_Status185 != 0)
  {
    return LUA_Status185;
  }
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Atomic(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  LUA_GCObjectTypeDef *origweak;
  LUA_GCObjectTypeDef *origall;
  LUA_GCObjectTypeDef *grayagain = g->grayagain;
  g->grayagain = 0;
  (void) 0;
  (void) 0;
  g->gcstate = 2;
  {
    if (L->marked & ((1 << 3) | (1 << 4)))
    {
      (void) 0;
      LUA_StatusTypeDef LUA_Status186 = LUA_PRIVATE_GC_Reallymarkobject(g, (LUA_GCObjectTypeDef *) L);
      if (LUA_Status186 != 0)
      {
        return LUA_Status186;
      }
    }
  }
  ;
  {
    (void) (&g->mainth.l);
    (void) 0;
    int LUA_Value187 = !(!((&g->l_registry)->tt_ & (1 << 6)));
    if (LUA_Value187)
    {
      (void) 0;
      LUA_Value187 = !(!((&g->l_registry)->value_.gc->marked & ((1 << 3) | (1 << 4))));
    }
    if (LUA_Value187)
    {
      (void) 0;
      LUA_StatusTypeDef LUA_Status188 = LUA_PRIVATE_GC_Reallymarkobject(g, (&g->l_registry)->value_.gc);
      if (LUA_Status188 != 0)
      {
        return LUA_Status188;
      }
    }
  }
  ;
  LUA_StatusTypeDef LUA_Status189 = LUA_PRIVATE_GC_Markmt(g);
  if (LUA_Status189 != 0)
  {
    return LUA_Status189;
  }
  LUA_StatusTypeDef LUA_Status190 = LUA_PRIVATE_GC_Propagateall(g);
  if (LUA_Status190 != 0)
  {
    return LUA_Status190;
  }
  LUA_StatusTypeDef LUA_Status191 = LUA_PRIVATE_GC_Remarkupvals(g);
  if (LUA_Status191 != 0)
  {
    return LUA_Status191;
  }
  LUA_StatusTypeDef LUA_Status192 = LUA_PRIVATE_GC_Propagateall(g);
  if (LUA_Status192 != 0)
  {
    return LUA_Status192;
  }
  g->gray = grayagain;
  LUA_StatusTypeDef LUA_Status193 = LUA_PRIVATE_GC_Propagateall(g);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  LUA_StatusTypeDef LUA_Status194 = LUA_PRIVATE_GC_Convergeephemerons(g);
  if (LUA_Status194 != 0)
  {
    return LUA_Status194;
  }
  LUA_StatusTypeDef LUA_Status195 = LUA_PRIVATE_GC_Clearbyvalues(g, g->weak, 0);
  if (LUA_Status195 != 0)
  {
    return LUA_Status195;
  }
  LUA_StatusTypeDef LUA_Status196 = LUA_PRIVATE_GC_Clearbyvalues(g, g->allweak, 0);
  if (LUA_Status196 != 0)
  {
    return LUA_Status196;
  }
  origweak = g->weak;
  origall = g->allweak;
  LUA_PRIVATE_GC_Separatetobefnz(g, 0);
  LUA_StatusTypeDef LUA_Status197 = LUA_PRIVATE_GC_Markbeingfnz(g);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  LUA_StatusTypeDef LUA_Status198 = LUA_PRIVATE_GC_Propagateall(g);
  if (LUA_Status198 != 0)
  {
    return LUA_Status198;
  }
  LUA_StatusTypeDef LUA_Status199 = LUA_PRIVATE_GC_Convergeephemerons(g);
  if (LUA_Status199 != 0)
  {
    return LUA_Status199;
  }
  LUA_StatusTypeDef LUA_Status200 = LUA_PRIVATE_GC_Clearbykeys(g, g->ephemeron);
  if (LUA_Status200 != 0)
  {
    return LUA_Status200;
  }
  LUA_StatusTypeDef LUA_Status201 = LUA_PRIVATE_GC_Clearbykeys(g, g->allweak);
  if (LUA_Status201 != 0)
  {
    return LUA_Status201;
  }
  LUA_StatusTypeDef LUA_Status202 = LUA_PRIVATE_GC_Clearbyvalues(g, g->weak, origweak);
  if (LUA_Status202 != 0)
  {
    return LUA_Status202;
  }
  LUA_StatusTypeDef LUA_Status203 = LUA_PRIVATE_GC_Clearbyvalues(g, g->allweak, origall);
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  LUA_STRING_Clearcache(g);
  g->currentwhite = (LUA_ByteTypeDef) (g->currentwhite ^ ((1 << 3) | (1 << 4)));
  (void) 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Sweepstep(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g, LUA_ByteTypeDef nextstate, LUA_GCObjectTypeDef **nextlist, int fast)
{
  if (g->sweepgc)
  {
    LUA_GCObjectTypeDef **LUA_Value204;
    LUA_StatusTypeDef LUA_Status205 = LUA_PRIVATE_GC_Sweeplist(&LUA_Value204, L, g->sweepgc, (fast) ? ((LUA_MemSizeTypeDef) ((((LUA_UnsignedMemSizeTypeDef) 1) << (((int) ((sizeof(LUA_MemSizeTypeDef)) * CHAR_BIT)) - 1)) - 1)) : (20));
    if (LUA_Status205 != 0)
    {
      return LUA_Status205;
    }
    g->sweepgc = LUA_Value204;
  }
  else
  {
    {
      g->gcstate = nextstate;
      g->sweepgc = nextlist;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Singlestep(LUA_MemSizeTypeDef *pResult, LUA_StateTypeDef *L, int fast)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  LUA_MemSizeTypeDef stepresult;
  (void) 0;
  g->gcstopem = 1;
  switch (g->gcstate)
  {
    {
      case 8:
        ;
      {
        LUA_StatusTypeDef LUA_Status206 = LUA_PRIVATE_GC_Restartcollection(g);
        if (LUA_Status206 != 0)
        {
          return LUA_Status206;
        }
        g->gcstate = 0;
        stepresult = 1;
        break;
      }

      case 0:
        ;
      {
        if (fast || (g->gray == 0))
        {
          {
            g->gcstate = 1;
            stepresult = 1;
          }
        }
        else
        {
          LUA_MemSizeTypeDef LUA_Value207;
          LUA_StatusTypeDef LUA_Status208 = LUA_PRIVATE_GC_Propagatemark(&LUA_Value207, g);
          if (LUA_Status208 != 0)
          {
            return LUA_Status208;
          }
          stepresult = LUA_Value207;
        }
        break;
      }

      case 1:
        ;
      {
        LUA_StatusTypeDef LUA_Status209 = LUA_PRIVATE_GC_Atomic(L);
        if (LUA_Status209 != 0)
        {
          return LUA_Status209;
        }
        int LUA_Value210;
        LUA_StatusTypeDef LUA_Status211 = LUA_PRIVATE_GC_Checkmajorminor(&LUA_Value210, L, g);
        if (LUA_Status211 != 0)
        {
          return LUA_Status211;
        }
        if (LUA_Value210)
        {
          stepresult = -1;
        }
        else
        {
          {
            LUA_StatusTypeDef LUA_Status212 = LUA_PRIVATE_GC_Entersweep(L);
            if (LUA_Status212 != 0)
            {
              return LUA_Status212;
            }
            stepresult = -2;
          }
        }
        break;
      }

      case 3:
        ;
      {
        LUA_StatusTypeDef LUA_Status213 = LUA_PRIVATE_GC_Sweepstep(L, g, 4, &g->finobj, fast);
        if (LUA_Status213 != 0)
        {
          return LUA_Status213;
        }
        stepresult = 20;
        break;
      }

      case 4:
        ;
      {
        LUA_StatusTypeDef LUA_Status214 = LUA_PRIVATE_GC_Sweepstep(L, g, 5, &g->tobefnz, fast);
        if (LUA_Status214 != 0)
        {
          return LUA_Status214;
        }
        stepresult = 20;
        break;
      }

      case 5:
        ;
      {
        LUA_StatusTypeDef LUA_Status215 = LUA_PRIVATE_GC_Sweepstep(L, g, 6, 0, fast);
        if (LUA_Status215 != 0)
        {
          return LUA_Status215;
        }
        stepresult = 20;
        break;
      }

      case 6:
        ;
      {
        LUA_StatusTypeDef LUA_Status216 = LUA_PRIVATE_GC_CheckSizes(L, g);
        if (LUA_Status216 != 0)
        {
          return LUA_Status216;
        }
        g->gcstate = 7;
        stepresult = 20;
        break;
      }

      case 7:
        ;
      {
        int LUA_Value219 = !(!(g->tobefnz && (!g->gcemergency)));
        if (LUA_Value219)
        {
          int LUA_Value217;
          LUA_StatusTypeDef LUA_Status218 = LUA_DO_CheckMinStack(&LUA_Value217, L);
          if (LUA_Status218 != 0)
          {
            return LUA_Status218;
          }
          LUA_Value219 = !(!LUA_Value217);
        }
        if (LUA_Value219)
        {
          {
            g->gcstopem = 0;
            LUA_StatusTypeDef LUA_Status220 = LUA_PRIVATE_GC_GCTM(L);
            if (LUA_Status220 != 0)
            {
              return LUA_Status220;
            }
            stepresult = 10;
          }
        }
        else
        {
          {
            g->gcstate = 8;
            stepresult = -3;
          }
        }
        break;
      }

      default:
        ;
        (void) 0;
        *pResult = 0;
        return 0;

    }
  }

  g->gcstopem = 0;
  *pResult = stepresult;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_GC_RuntilState(LUA_StateTypeDef *L, int state, int fast)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  {
    while (1)
    {
      if (!(state != g->gcstate))
        break;
      LUA_MemSizeTypeDef LUA_Value222;
      LUA_StatusTypeDef LUA_Status223 = LUA_PRIVATE_GC_Singlestep(&LUA_Value222, L, fast);
      if (LUA_Status223 != 0)
      {
        return LUA_Status223;
      }
      LUA_Value222;
      LUA_Continue221:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Incstep(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  LUA_MemSizeTypeDef stepsize = LUA_OBJECT_Applyparam(g->gcparams[5], 100);
  LUA_MemSizeTypeDef work2do = LUA_OBJECT_Applyparam(g->gcparams[4], stepsize / ((int) (sizeof(void *))));
  LUA_MemSizeTypeDef stres;
  int fast = work2do == 0;
  while (1)
  {
    {
      LUA_MemSizeTypeDef LUA_Value225;
      LUA_StatusTypeDef LUA_Status226 = LUA_PRIVATE_GC_Singlestep(&LUA_Value225, L, fast);
      if (LUA_Status226 != 0)
      {
        return LUA_Status226;
      }
      stres = LUA_Value225;
      if (stres == (-1))
      {
        return 0;
      }
      else
      {
        if ((stres == (-3)) || ((stres == (-2)) && (!fast)))
        {
          break;
        }
        else
        {
          work2do -= stres;
        }
      }
    }
    LUA_Continue224:
    {
      if (!(fast || (work2do > 0)))
        break;
    }

  }

  if (g->gcstate == 8)
  {
    LUA_PRIVATE_GC_Setpause(g);
  }
  else
  {
    LUA_STATE_SetDebt(g, stepsize);
  }
  return 0;
}


LUA_StatusTypeDef LUA_GC_Step(LUA_StateTypeDef *L)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  if (!(g->gcstp == 0))
  {
    {
      if (g->gcstp & 1)
      {
        LUA_STATE_SetDebt(g, 20000);
      }
    }
  }
  else
  {
    {
      (void) 0;
      switch (g->gckind)
      {
        {
          case 0:
            ;

          case 2:
            ;
            LUA_StatusTypeDef LUA_Status227 = LUA_PRIVATE_GC_Incstep(L, g);
            if (LUA_Status227 != 0)
          {
            return LUA_Status227;
          }
            break;

          case 1:
            ;
            LUA_StatusTypeDef LUA_Status228 = LUA_PRIVATE_GC_Youngcollection(L, g);
            if (LUA_Status228 != 0)
          {
            return LUA_Status228;
          }
            LUA_PRIVATE_GC_Setminordebt(g);
            break;

        }
      }

      (void) 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_GC_Fullinc(LUA_StateTypeDef *L, LUA_Global_StateTypeDef *g)
{
  if (g->gcstate <= 2)
  {
    LUA_StatusTypeDef LUA_Status229 = LUA_PRIVATE_GC_Entersweep(L);
    if (LUA_Status229 != 0)
    {
      return LUA_Status229;
    }
  }
  LUA_StatusTypeDef LUA_Status230 = LUA_GC_RuntilState(L, 8, 1);
  if (LUA_Status230 != 0)
  {
    return LUA_Status230;
  }
  LUA_StatusTypeDef LUA_Status231 = LUA_GC_RuntilState(L, 7, 1);
  if (LUA_Status231 != 0)
  {
    return LUA_Status231;
  }
  LUA_StatusTypeDef LUA_Status232 = LUA_GC_RuntilState(L, 8, 1);
  if (LUA_Status232 != 0)
  {
    return LUA_Status232;
  }
  LUA_PRIVATE_GC_Setpause(g);
  return 0;
}


LUA_StatusTypeDef LUA_GC_Fullgc(LUA_StateTypeDef *L, int isemergency)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  g->gcemergency = (LUA_ByteTypeDef) isemergency;
  switch (g->gckind)
  {
    {
      case 1:
        ;
        LUA_StatusTypeDef LUA_Status233 = LUA_PRIVATE_GC_Fullgen(L, g);
        if (LUA_Status233 != 0)
      {
        return LUA_Status233;
      }
        break;

      case 0:
        ;
        LUA_StatusTypeDef LUA_Status234 = LUA_PRIVATE_GC_Fullinc(L, g);
        if (LUA_Status234 != 0)
      {
        return LUA_Status234;
      }
        break;

      case 2:
        ;
        g->gckind = 0;
        LUA_StatusTypeDef LUA_Status235 = LUA_PRIVATE_GC_Fullinc(L, g);
        if (LUA_Status235 != 0)
      {
        return LUA_Status235;
      }
        g->gckind = 2;
        break;

    }
  }

  g->gcemergency = 0;
  return 0;
}

