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
  LUA_NodeTypeDef *dummy;
  LUA_NodeTypeDef follows_pNode;
} LUA_Limbox_auxTypeDef;
typedef union 
{
  LUA_NodeTypeDef *lastfree;
  char padding[offsetof(LUA_Limbox_auxTypeDef, follows_pNode)];
} LUA_LimboxTypeDef;
static const LUA_NodeTypeDef dummynode_ = {{{0}, 0 | (1 << 4), 9 + 2, 0, {0}}};
static const LUA_TValueTypeDef absentkey = {{0}, 0 | (2 << 4)};
static LUA_NodeTypeDef *LUA_PRIVATE_TABLE_Hashint(const LUA_TableTypeDef *t, LUA_IntegerTypeDef i)
{
  LUA_UnsignedTypeDef ui = (LUA_UnsignedTypeDef) i;
  if (ui <= ((unsigned int) 2147483647))
  {
    return &t->node[((int) ui) % ((int) (((1u << t->lsizenode) - 1) | 1))];
  }
  else
  {
    return &t->node[ui % (((1u << t->lsizenode) - 1u) | 1u)];
  }
}


static unsigned LUA_PRIVATE_TABLE_L_hashfloat(LUA_NumberTypeDef n)
{
  int i;
  LUA_IntegerTypeDef ni;
  n = frexp(n, &i) * (-((LUA_NumberTypeDef) (-2147483648)));
  int LUA_Value1 = !(!((n >= ((double) LLONG_MIN)) && (n < (-((double) LLONG_MIN)))));
  if (LUA_Value1)
  {
    *(&ni) = (long long) n;
    LUA_Value1 = !(!1);
  }
  if (!LUA_Value1)
  {
    {
      (void) 0;
      return 0;
    }
  }
  else
  {
    {
      unsigned int u = ((unsigned int) i) + ((unsigned int) ni);
      return (u <= ((unsigned int) 2147483647)) ? (u) : (~u);
    }
  }
}


static LUA_NodeTypeDef *LUA_PRIVATE_TABLE_MainpositionTV(const LUA_TableTypeDef *t, const LUA_TValueTypeDef *key)
{
  switch (key->tt_ & 0x3F)
  {
    {
      case 3 | (0 << 4):
        ;
      {
        (void) 0;
        LUA_IntegerTypeDef i = key->value_.i;
        return LUA_PRIVATE_TABLE_Hashint(t, i);
      }

      case 3 | (1 << 4):
        ;
      {
        (void) 0;
        LUA_NumberTypeDef n = key->value_.n;
        return &t->node[LUA_PRIVATE_TABLE_L_hashfloat(n) % (((1u << t->lsizenode) - 1u) | 1u)];
      }

      case 4 | (0 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) key->value_.gc;
        (void) 0;
        return &t->node[((unsigned int) ts->hash) & ((unsigned int) ((1u << t->lsizenode) - 1))];
      }

      case 4 | (1 << 4):
        ;
      {
        (void) 0;
        (void) 0;
        LUA_TStringTypeDef *ts = (LUA_TStringTypeDef *) key->value_.gc;
        (void) 0;
        return &t->node[((unsigned int) LUA_STRING_Hashlongstr(ts)) & ((unsigned int) ((1u << t->lsizenode) - 1))];
      }

      case 1 | (0 << 4):
        ;
        (void) 0;
        return &t->node[((unsigned int) 0) & ((unsigned int) ((1u << t->lsizenode) - 1))];

      case 1 | (1 << 4):
        ;
        (void) 0;
        return &t->node[((unsigned int) 1) & ((unsigned int) ((1u << t->lsizenode) - 1))];

      case 2 | (0 << 4):
        ;
      {
        (void) 0;
        void *p = key->value_.p;
        return &t->node[((unsigned int) (((uintmax_t) p) & 4294967295U)) % (((1u << t->lsizenode) - 1u) | 1u)];
      }

      case 6 | (1 << 4):
        ;
      {
        (void) 0;
        LUA_CFunctionTypeDef f = key->value_.f;
        return &t->node[((unsigned int) (((uintmax_t) f) & 4294967295U)) % (((1u << t->lsizenode) - 1u) | 1u)];
      }

      default:
        ;
      {
        (void) 0;
        LUA_GCObjectTypeDef *o = key->value_.gc;
        return &t->node[((unsigned int) (((uintmax_t) o) & 4294967295U)) % (((1u << t->lsizenode) - 1u) | 1u)];
      }

    }
  }

}


inline static LUA_NodeTypeDef *LUA_PRIVATE_TABLE_Mainpositionfromnode(const LUA_TableTypeDef *t, LUA_NodeTypeDef *nd)
{
  LUA_TValueTypeDef key;
  {
    LUA_TValueTypeDef *io_ = &key;
    const LUA_NodeTypeDef *n_ = nd;
    io_->value_ = n_->u.key_val;
    io_->tt_ = n_->u.key_tt;
    (void) ((LUA_StateTypeDef *) 0);
    (void) 0;
  }
  ;
  return LUA_PRIVATE_TABLE_MainpositionTV(t, &key);
}


static int LUA_PRIVATE_TABLE_Equalkey(const LUA_TValueTypeDef *k1, const LUA_NodeTypeDef *n2, int deadok)
{
  if (k1->tt_ != n2->u.key_tt)
  {
    {
      if ((n2->u.key_tt == ((4 | (0 << 4)) | (1 << 6))) && (k1->tt_ == ((4 | (1 << 4)) | (1 << 6))))
      {
        {
          (void) 0;
          (void) 0;
          (void) 0;
          return LUA_STRING_Eqstr((LUA_TStringTypeDef *) k1->value_.gc, (LUA_TStringTypeDef *) n2->u.key_val.gc);
        }
      }
      else
      {
        if ((deadok && (n2->u.key_tt == (9 + 2))) && (k1->tt_ & (1 << 6)))
        {
          {
            (void) 0;
            return k1->value_.gc == n2->u.key_val.gc;
          }
        }
        else
        {
          return 0;
        }
      }
    }
  }
  else
  {
    {
      switch (n2->u.key_tt)
      {
        {
          case 0 | (0 << 4):
            ;

          case 1 | (0 << 4):
            ;

          case 1 | (1 << 4):
            ;
            return 1;

          case 3 | (0 << 4):
            ;
            (void) 0;
            return k1->value_.i == n2->u.key_val.i;

          case 3 | (1 << 4):
            ;
            (void) 0;
            return k1->value_.n == n2->u.key_val.n;

          case 2 | (0 << 4):
            ;
            (void) 0;
            return k1->value_.p == n2->u.key_val.p;

          case 6 | (1 << 4):
            ;
            (void) 0;
            return k1->value_.f == n2->u.key_val.f;

          case (4 | (1 << 4)) | (1 << 6):
            ;
            (void) 0;
            (void) 0;
            (void) 0;
            return LUA_STRING_Eqstr((LUA_TStringTypeDef *) k1->value_.gc, (LUA_TStringTypeDef *) n2->u.key_val.gc);

          default:
            ;
            (void) 0;
            return k1->value_.gc == n2->u.key_val.gc;

        }
      }

    }
  }
}


static const LUA_TValueTypeDef *LUA_PRIVATE_TABLE_Getgeneric(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, int deadok)
{
  LUA_NodeTypeDef *n = LUA_PRIVATE_TABLE_MainpositionTV(t, key);
  {
    while (1)
    {
      if (!1)
        break;
      {
        if (LUA_PRIVATE_TABLE_Equalkey(key, n, deadok))
        {
          return &n->i_val;
        }
        else
        {
          {
            int nx = n->u.next;
            if (nx == 0)
            {
              return &absentkey;
            }
            n += nx;
          }
        }
      }
      LUA_Continue2:
      {
        ;
      }

    }

  }
}


static unsigned LUA_PRIVATE_TABLE_Checkrange(LUA_IntegerTypeDef k, unsigned limit)
{
  return ((((LUA_UnsignedTypeDef) k) - 1u) < limit) ? ((unsigned int) k) : (0);
}


static unsigned LUA_PRIVATE_TABLE_Keyinarray(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key)
{
  unsigned LUA_Value3;
  if (key->tt_ == (3 | (0 << 4)))
  {
    (void) 0;
    LUA_Value3 = LUA_PRIVATE_TABLE_Checkrange(key->value_.i, t->asize);
  }
  else
  {
    LUA_Value3 = 0;
  }
  return LUA_Value3;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLE_Findindex(unsigned *pResult, LUA_StateTypeDef *L, LUA_TableTypeDef *t, LUA_TValueTypeDef *key, unsigned asize)
{
  unsigned int i;
  if ((key->tt_ & 0x0F) == 0)
  {
    *pResult = 0;
    return 0;
  }
  i = LUA_PRIVATE_TABLE_Keyinarray(t, key);
  if (i != 0)
  {
    *pResult = i;
    return 0;
  }
  else
  {
    {
      const LUA_TValueTypeDef *n = LUA_PRIVATE_TABLE_Getgeneric(t, key, 1);
      if (__builtin_expect((n->tt_ == (0 | (2 << 4))) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status4 = LUA_DEBUG_RunError(L, "invalid key to 'next'");
        if (LUA_Status4 != 0)
        {
          return LUA_Status4;
        }
      }
      i = (unsigned int) (((LUA_NodeTypeDef *) n) - (&t->node[0]));
      *pResult = (i + 1) + asize;
      return 0;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TABLE_Next(int *pResult, LUA_StateTypeDef *L, LUA_TableTypeDef *t, LUA_StkIdTypeDef key)
{
  unsigned int asize = t->asize;
  unsigned LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_PRIVATE_TABLE_Findindex(&LUA_Value5, L, t, &key->val, asize);
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  unsigned int i = LUA_Value5;
  {
    while (1)
    {
      if (!(i < asize))
        break;
      {
        LUA_ByteTypeDef tag = *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + i);
        if (!((tag & 0x0F) == 0))
        {
          {
            {
              LUA_TValueTypeDef *io = &key->val;
              io->value_.i = ((int) i) + 1;
              io->tt_ = 3 | (0 << 4);
            }
            ;
            (&(key + 1)->val)->tt_ = tag;
            (&(key + 1)->val)->value_ = *((t->array - 1) - i);
            *pResult = 1;
            return 0;
          }
        }
      }
      LUA_Continue7:
      {
        i++;
      }

    }

  }
  {
    i -= asize;
    while (1)
    {
      if (!(i < (1u << t->lsizenode)))
        break;
      {
        if (!(((&(&t->node[i])->i_val)->tt_ & 0x0F) == 0))
        {
          {
            LUA_NodeTypeDef *n = &t->node[i];
            {
              LUA_TValueTypeDef *io_ = &key->val;
              const LUA_NodeTypeDef *n_ = n;
              io_->value_ = n_->u.key_val;
              io_->tt_ = n_->u.key_tt;
              (void) L;
              (void) 0;
            }
            ;
            {
              LUA_TValueTypeDef *io1 = &(key + 1)->val;
              const LUA_TValueTypeDef *io2 = &n->i_val;
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
            ;
            *pResult = 1;
            return 0;
          }
        }
      }
      LUA_Continue8:
      {
        i++;
      }

    }

  }
  *pResult = 0;
  return 0;
  return 0;
}


static size_t LUA_PRIVATE_TABLE_Sizehash(LUA_TableTypeDef *t)
{
  return (((size_t) (1u << t->lsizenode)) * (sizeof(LUA_NodeTypeDef))) + ((t->lsizenode >= 3) ? (sizeof(LUA_LimboxTypeDef)) : (0));
}


static void LUA_PRIVATE_TABLE_Freehash(LUA_StateTypeDef *L, LUA_TableTypeDef *t)
{
  if (!(t->flags & (1 << 6)))
  {
    {
      char *arr = ((char *) t->node) - ((t->lsizenode >= 3) ? (sizeof(LUA_LimboxTypeDef)) : (0));
      LUA_MEM_Free(L, arr, LUA_PRIVATE_TABLE_Sizehash(t) * (sizeof(*arr)));
    }
  }
}


static int LUA_PRIVATE_TABLE_Insertkey(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value);
static void LUA_PRIVATE_TABLE_Newcheckedkey(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value);
typedef struct 
{
  unsigned total;
  unsigned na;
  int deleted;
  unsigned nums[(((int) ((sizeof(int)) * CHAR_BIT)) - 1) + 1];
} LUA_CountersTypeDef;
static unsigned LUA_PRIVATE_TABLE_Computesizes(LUA_CountersTypeDef *ct)
{
  int i;
  unsigned int twotoi;
  unsigned int a = 0;
  unsigned int na = 0;
  unsigned int optimal = 0;
  {
    i = 0;
    twotoi = 1;
    while (1)
    {
      if (!((twotoi > 0) && (((size_t) twotoi) <= (((size_t) ct->na) * 3))))
        break;
      {
        unsigned nums = ct->nums[i];
        a += nums;
        if ((nums > 0) && (((size_t) twotoi) <= (((size_t) a) * 3)))
        {
          {
            optimal = twotoi;
            na = a;
          }
        }
      }
      LUA_Continue9:
      {
        i++;
        twotoi *= 2;
      }

    }

  }
  ct->na = na;
  return optimal;
}


static void LUA_PRIVATE_TABLE_Countint(LUA_IntegerTypeDef key, LUA_CountersTypeDef *ct)
{
  unsigned int k = LUA_PRIVATE_TABLE_Checkrange(key, ((1u << (((int) ((sizeof(int)) * CHAR_BIT)) - 1)) < (((size_t) (~((size_t) 0))) / ((sizeof(LUA_ValueTypeDef)) + 1))) ? (1u << (((int) ((sizeof(int)) * CHAR_BIT)) - 1)) : ((unsigned int) (((size_t) (~((size_t) 0))) / ((sizeof(LUA_ValueTypeDef)) + 1))));
  if (k != 0)
  {
    {
      ct->nums[LUA_OBJECT_Ceillog2(k)]++;
      ct->na++;
    }
  }
}


inline static int LUA_PRIVATE_TABLE_Arraykeyisempty(const LUA_TableTypeDef *t, unsigned key)
{
  int tag = *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + (key - 1));
  return (tag & 0x0F) == 0;
}


static void LUA_PRIVATE_TABLE_Numusearray(const LUA_TableTypeDef *t, LUA_CountersTypeDef *ct)
{
  int lg;
  unsigned int ttlg;
  unsigned int ause = 0;
  unsigned int i = 1;
  unsigned int asize = t->asize;
  {
    lg = 0;
    ttlg = 1;
    while (1)
    {
      if (!(lg <= (((int) ((sizeof(int)) * CHAR_BIT)) - 1)))
        break;
      {
        unsigned int lc = 0;
        unsigned int lim = ttlg;
        if (lim > asize)
        {
          {
            lim = asize;
            if (i > lim)
            {
              break;
            }
          }
        }
        {
          while (1)
          {
            if (!(i <= lim))
              break;
            {
              if (!LUA_PRIVATE_TABLE_Arraykeyisempty(t, i))
              {
                lc++;
              }
            }
            LUA_Continue11:
            {
              i++;
            }

          }

        }
        ct->nums[lg] += lc;
        ause += lc;
      }
      LUA_Continue10:
      {
        lg++;
        ttlg *= 2;
      }

    }

  }
  ct->total += ause;
  ct->na += ause;
}


static void LUA_PRIVATE_TABLE_Numusehash(const LUA_TableTypeDef *t, LUA_CountersTypeDef *ct)
{
  unsigned i = 1u << t->lsizenode;
  unsigned total = 0;
  {
    while (1)
    {
      if (!(i--))
        break;
      {
        LUA_NodeTypeDef *n = &t->node[i];
        if (((&n->i_val)->tt_ & 0x0F) == 0)
        {
          {
            (void) 0;
            ct->deleted = 1;
          }
        }
        else
        {
          {
            total++;
            if (n->u.key_tt == (3 | (0 << 4)))
            {
              LUA_PRIVATE_TABLE_Countint(n->u.key_val.i, ct);
            }
          }
        }
      }
      LUA_Continue12:
      {
        ;
      }

    }

  }
  ct->total += total;
}


static size_t LUA_PRIVATE_TABLE_Concretesize(unsigned int size)
{
  if (size == 0)
  {
    return 0;
  }
  else
  {
    return (size * ((sizeof(LUA_ValueTypeDef)) + 1)) + (sizeof(unsigned));
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLE_Resizearray(LUA_ValueTypeDef **pResult, LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned oldasize, unsigned newasize)
{
  if (oldasize == newasize)
  {
    *pResult = t->array;
    return 0;
  }
  else
  {
    if (newasize == 0)
    {
      {
        LUA_ValueTypeDef *op = t->array - oldasize;
        LUA_MEM_Free(L, op, LUA_PRIVATE_TABLE_Concretesize(oldasize));
        *pResult = 0;
        return 0;
      }
    }
    else
    {
      {
        size_t newasizeb = LUA_PRIVATE_TABLE_Concretesize(newasize);
        void *LUA_Value13;
        LUA_StatusTypeDef LUA_Status14 = LUA_MEM_ReAlloc(&LUA_Value13, L, 0, ((size_t) 0) * (sizeof(LUA_ByteTypeDef)), ((size_t) newasizeb) * (sizeof(LUA_ByteTypeDef)));
        if (LUA_Status14 != 0)
        {
          return LUA_Status14;
        }
        LUA_ValueTypeDef *np = (LUA_ValueTypeDef *) ((LUA_ByteTypeDef *) LUA_Value13);
        if (np == 0)
        {
          *pResult = 0;
          return 0;
        }
        np += newasize;
        if (oldasize > 0)
        {
          {
            size_t oldasizeb = LUA_PRIVATE_TABLE_Concretesize(oldasize);
            LUA_ValueTypeDef *op = t->array;
            unsigned tomove = (oldasize < newasize) ? (oldasize) : (newasize);
            size_t tomoveb = (oldasize < newasize) ? (oldasizeb) : (newasizeb);
            (void) 0;
            memcpy(np - tomove, op - tomove, tomoveb);
            LUA_MEM_Free(L, op - oldasize, oldasizeb);
          }
        }
        *pResult = np;
        return 0;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLE_Setnodevector(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned size)
{
  if (size == 0)
  {
    {
      t->node = (LUA_NodeTypeDef *) (&dummynode_);
      t->lsizenode = 0;
      t->flags |= 1 << 6;
    }
  }
  else
  {
    {
      int i;
      int lsize = LUA_OBJECT_Ceillog2(size);
      if ((lsize > ((((int) ((sizeof(int)) * CHAR_BIT)) - 1) - 1)) || ((1 << lsize) > ((((size_t) (1 << ((((int) ((sizeof(int)) * CHAR_BIT)) - 1) - 1))) <= (((size_t) (~((size_t) 0))) / (sizeof(LUA_NodeTypeDef)))) ? (1 << ((((int) ((sizeof(int)) * CHAR_BIT)) - 1) - 1)) : ((int) (((size_t) (~((size_t) 0))) / (sizeof(LUA_NodeTypeDef)))))))
      {
        LUA_StatusTypeDef LUA_Status15 = LUA_DEBUG_RunError(L, "table overflow");
        if (LUA_Status15 != 0)
        {
          return LUA_Status15;
        }
      }
      size = 1u << lsize;
      if (lsize < 3)
      {
        void *LUA_Value16;
        LUA_StatusTypeDef LUA_Status17 = LUA_MEM_MAlloc(&LUA_Value16, L, ((size_t) size) * (sizeof(LUA_NodeTypeDef)), 0);
        if (LUA_Status17 != 0)
        {
          return LUA_Status17;
        }
        t->node = (LUA_NodeTypeDef *) LUA_Value16;
      }
      else
      {
        {
          size_t bsize = (size * (sizeof(LUA_NodeTypeDef))) + (sizeof(LUA_LimboxTypeDef));
          void *LUA_Value18;
          LUA_StatusTypeDef LUA_Status19 = LUA_MEM_MAlloc(&LUA_Value18, L, ((size_t) bsize) * (sizeof(char)), 0);
          if (LUA_Status19 != 0)
          {
            return LUA_Status19;
          }
          char *node = (char *) LUA_Value18;
          t->node = (LUA_NodeTypeDef *) (node + (sizeof(LUA_LimboxTypeDef)));
          (((LUA_LimboxTypeDef *) t->node) - 1)->lastfree = &t->node[size];
        }
      }
      t->lsizenode = (LUA_ByteTypeDef) lsize;
      t->flags &= (LUA_ByteTypeDef) (~(1 << 6));
      {
        i = 0;
        while (1)
        {
          if (!(i < ((int) size)))
            break;
          {
            LUA_NodeTypeDef *n = &t->node[i];
            n->u.next = 0;
            n->u.key_tt = 0;
            (&n->i_val)->tt_ = 0 | (1 << 4);
          }
          LUA_Continue20:
          {
            i++;
          }

        }

      }
    }
  }
  return 0;
}


static void LUA_PRIVATE_TABLE_Reinserthash(LUA_StateTypeDef *L, LUA_TableTypeDef *ot, LUA_TableTypeDef *t)
{
  unsigned j;
  unsigned size = 1u << ot->lsizenode;
  {
    j = 0;
    while (1)
    {
      if (!(j < size))
        break;
      {
        LUA_NodeTypeDef *old = &ot->node[j];
        if (!(((&old->i_val)->tt_ & 0x0F) == 0))
        {
          {
            LUA_TValueTypeDef k;
            {
              LUA_TValueTypeDef *io_ = &k;
              const LUA_NodeTypeDef *n_ = old;
              io_->value_ = n_->u.key_val;
              io_->tt_ = n_->u.key_tt;
              (void) L;
              (void) 0;
            }
            ;
            LUA_PRIVATE_TABLE_Newcheckedkey(t, &k, &old->i_val);
          }
        }
      }
      LUA_Continue21:
      {
        j++;
      }

    }

  }
}


static void LUA_PRIVATE_TABLE_Exchangehashpart(LUA_TableTypeDef *t1, LUA_TableTypeDef *t2)
{
  LUA_ByteTypeDef lsizenode = t1->lsizenode;
  LUA_NodeTypeDef *node = t1->node;
  int bitdummy1 = t1->flags & (1 << 6);
  t1->lsizenode = t2->lsizenode;
  t1->node = t2->node;
  t1->flags = (LUA_ByteTypeDef) ((t1->flags & ((LUA_ByteTypeDef) (~(1 << 6)))) | (t2->flags & (1 << 6)));
  t2->lsizenode = lsizenode;
  t2->node = node;
  t2->flags = (LUA_ByteTypeDef) ((t2->flags & ((LUA_ByteTypeDef) (~(1 << 6)))) | bitdummy1);
}


static void LUA_PRIVATE_TABLE_ReinsertOldSlice(LUA_TableTypeDef *t, unsigned oldasize, unsigned newasize)
{
  unsigned i;
  {
    i = newasize;
    while (1)
    {
      if (!(i < oldasize))
        break;
      {
        LUA_ByteTypeDef tag = *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + i);
        if (!((tag & 0x0F) == 0))
        {
          {
            LUA_TValueTypeDef key;
            LUA_TValueTypeDef aux;
            {
              LUA_TValueTypeDef *io = &key;
              io->value_.i = ((LUA_IntegerTypeDef) i) + 1;
              io->tt_ = 3 | (0 << 4);
            }
            ;
            (&aux)->tt_ = tag;
            (&aux)->value_ = *((t->array - 1) - i);
            LUA_PRIVATE_TABLE_Insertkey(t, &key, &aux);
          }
        }
      }
      LUA_Continue22:
      {
        i++;
      }

    }

  }
}


static void LUA_PRIVATE_TABLE_ClearNewSlice(LUA_TableTypeDef *t, unsigned oldasize, unsigned newasize)
{
  {
    while (1)
    {
      if (!(oldasize < newasize))
        break;
      *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + oldasize) = 0 | (1 << 4);
      LUA_Continue23:
      {
        oldasize++;
      }

    }

  }
}


LUA_StatusTypeDef LUA_TABLE_ReSize(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned newasize, unsigned nhsize)
{
  LUA_TableTypeDef newt;
  unsigned oldasize = t->asize;
  LUA_ValueTypeDef *newarray;
  if (newasize > (((1u << (((int) ((sizeof(int)) * CHAR_BIT)) - 1)) < (((size_t) (~((size_t) 0))) / ((sizeof(LUA_ValueTypeDef)) + 1))) ? (1u << (((int) ((sizeof(int)) * CHAR_BIT)) - 1)) : ((unsigned int) (((size_t) (~((size_t) 0))) / ((sizeof(LUA_ValueTypeDef)) + 1)))))
  {
    LUA_StatusTypeDef LUA_Status24 = LUA_DEBUG_RunError(L, "table overflow");
    if (LUA_Status24 != 0)
    {
      return LUA_Status24;
    }
  }
  newt.flags = 0;
  LUA_StatusTypeDef LUA_Status25 = LUA_PRIVATE_TABLE_Setnodevector(L, &newt, nhsize);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  if (newasize < oldasize)
  {
    {
      LUA_PRIVATE_TABLE_Exchangehashpart(t, &newt);
      LUA_PRIVATE_TABLE_ReinsertOldSlice(t, oldasize, newasize);
      LUA_PRIVATE_TABLE_Exchangehashpart(t, &newt);
    }
  }
  LUA_ValueTypeDef *LUA_Value26;
  LUA_StatusTypeDef LUA_Status27 = LUA_PRIVATE_TABLE_Resizearray(&LUA_Value26, L, t, oldasize, newasize);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  newarray = LUA_Value26;
  if (__builtin_expect(((newarray == 0) && (newasize > 0)) != 0, 0))
  {
    {
      LUA_PRIVATE_TABLE_Freehash(L, &newt);
      LUA_StatusTypeDef LUA_Status28 = LUA_DO_RaiseStatus(L, 4);
      if (LUA_Status28 != 0)
      {
        return LUA_Status28;
      }
    }
  }
  LUA_PRIVATE_TABLE_Exchangehashpart(t, &newt);
  t->array = newarray;
  t->asize = newasize;
  if (newarray != 0)
  {
    *((unsigned *) t->array) = newasize / 2u;
  }
  LUA_PRIVATE_TABLE_ClearNewSlice(t, oldasize, newasize);
  LUA_PRIVATE_TABLE_Reinserthash(L, &newt, t);
  LUA_PRIVATE_TABLE_Freehash(L, &newt);
  return 0;
}


LUA_StatusTypeDef LUA_TABLE_ReSizeArray(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned int nasize)
{
  unsigned nsize = (t->flags & (1 << 6)) ? (0) : (1u << t->lsizenode);
  LUA_StatusTypeDef LUA_Status29 = LUA_TABLE_ReSize(L, t, nasize, nsize);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLE_Rehash(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *ek)
{
  unsigned asize;
  LUA_CountersTypeDef ct;
  unsigned i;
  unsigned nsize;
  {
    i = 0;
    while (1)
    {
      if (!(i <= (((int) ((sizeof(int)) * CHAR_BIT)) - 1)))
        break;
      ct.nums[i] = 0;
      LUA_Continue30:
      {
        i++;
      }

    }

  }
  ct.na = 0;
  ct.deleted = 0;
  ct.total = 1;
  if (ek->tt_ == (3 | (0 << 4)))
  {
    (void) 0;
    LUA_PRIVATE_TABLE_Countint(ek->value_.i, &ct);
  }
  LUA_PRIVATE_TABLE_Numusehash(t, &ct);
  if (ct.na == 0)
  {
    {
      asize = t->asize;
    }
  }
  else
  {
    {
      LUA_PRIVATE_TABLE_Numusearray(t, &ct);
      asize = LUA_PRIVATE_TABLE_Computesizes(&ct);
    }
  }
  nsize = ct.total - ct.na;
  if (ct.deleted)
  {
    {
      nsize += nsize >> 2;
    }
  }
  LUA_StatusTypeDef LUA_Status31 = LUA_TABLE_ReSize(L, t, asize, nsize);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  return 0;
}


LUA_StatusTypeDef LUA_TABLE_New(LUA_TableTypeDef **pResult, LUA_StateTypeDef *L)
{
  LUA_GCObjectTypeDef *LUA_Value32;
  LUA_StatusTypeDef LUA_Status33 = LUA_GC_NewObj(&LUA_Value32, L, 5 | (0 << 4), sizeof(LUA_TableTypeDef));
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  LUA_GCObjectTypeDef *o = LUA_Value32;
  (void) 0;
  LUA_TableTypeDef *t = (LUA_TableTypeDef *) o;
  t->metatable = 0;
  t->flags = (LUA_ByteTypeDef) (~((~0u) << (TM_EQ + 1)));
  t->array = 0;
  t->asize = 0;
  LUA_StatusTypeDef LUA_Status34 = LUA_PRIVATE_TABLE_Setnodevector(L, t, 0);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  *pResult = t;
  return 0;
  return 0;
}


LUA_UnsignedMemSizeTypeDef LUA_TABLE_Size(LUA_TableTypeDef *t)
{
  LUA_UnsignedMemSizeTypeDef sz = ((LUA_UnsignedMemSizeTypeDef) (sizeof(LUA_TableTypeDef))) + LUA_PRIVATE_TABLE_Concretesize(t->asize);
  if (!(t->flags & (1 << 6)))
  {
    sz += LUA_PRIVATE_TABLE_Sizehash(t);
  }
  return sz;
}


LUA_StatusTypeDef LUA_TABLE_Free(LUA_StateTypeDef *L, LUA_TableTypeDef *t)
{
  LUA_PRIVATE_TABLE_Freehash(L, t);
  LUA_ValueTypeDef *LUA_Value35;
  LUA_StatusTypeDef LUA_Status36 = LUA_PRIVATE_TABLE_Resizearray(&LUA_Value35, L, t, t->asize, 0);
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  LUA_Value35;
  LUA_MEM_Free(L, t, sizeof(*t));
  return 0;
}


static LUA_NodeTypeDef *LUA_PRIVATE_TABLE_Getfreepos(LUA_TableTypeDef *t)
{
  if (t->lsizenode >= 3)
  {
    {
      {
        while (1)
        {
          if (!((((LUA_LimboxTypeDef *) t->node) - 1)->lastfree > t->node))
            break;
          {
            LUA_NodeTypeDef *free = --(((LUA_LimboxTypeDef *) t->node) - 1)->lastfree;
            if (free->u.key_tt == 0)
            {
              return free;
            }
          }
          LUA_Continue37:
          {
            ;
          }

        }

      }
    }
  }
  else
  {
    {
      unsigned i = 1u << t->lsizenode;
      {
        while (1)
        {
          if (!(i--))
            break;
          {
            LUA_NodeTypeDef *free = &t->node[i];
            if (free->u.key_tt == 0)
            {
              return free;
            }
          }
          LUA_Continue38:
          {
            ;
          }

        }

      }
    }
  }
  return 0;
}


static int LUA_PRIVATE_TABLE_Insertkey(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value)
{
  LUA_NodeTypeDef *mp = LUA_PRIVATE_TABLE_MainpositionTV(t, key);
  (void) 0;
  if ((!(((&mp->i_val)->tt_ & 0x0F) == 0)) || (t->flags & (1 << 6)))
  {
    {
      LUA_NodeTypeDef *othern;
      LUA_NodeTypeDef *f = LUA_PRIVATE_TABLE_Getfreepos(t);
      if (f == 0)
      {
        return 0;
      }
      (void) 0;
      othern = LUA_PRIVATE_TABLE_Mainpositionfromnode(t, mp);
      if (othern != mp)
      {
        {
          {
            while (1)
            {
              if (!((othern + othern->u.next) != mp))
                break;
              othern += othern->u.next;
              LUA_Continue39:
              {
                ;
              }

            }

          }
          othern->u.next = (int) (f - othern);
          *f = *mp;
          if (mp->u.next != 0)
          {
            {
              f->u.next += (int) (mp - f);
              mp->u.next = 0;
            }
          }
          (&mp->i_val)->tt_ = 0 | (1 << 4);
        }
      }
      else
      {
        {
          if (mp->u.next != 0)
          {
            f->u.next = (int) ((mp + mp->u.next) - f);
          }
          else
          {
            (void) 0;
          }
          mp->u.next = (int) (f - mp);
          mp = f;
        }
      }
    }
  }
  {
    LUA_NodeTypeDef *n_ = mp;
    const LUA_TValueTypeDef *io_ = key;
    n_->u.key_val = io_->value_;
    n_->u.key_tt = io_->tt_;
  }
  ;
  (void) 0;
  {
    LUA_TValueTypeDef *io1 = &mp->i_val;
    const LUA_TValueTypeDef *io2 = value;
    io1->value_ = io2->value_;
    io1->tt_ = io2->tt_;
    (void) ((LUA_StateTypeDef *) 0);
    (void) 0;
    (void) 0;
  }
  ;
  return 1;
}


static void LUA_PRIVATE_TABLE_Newcheckedkey(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value)
{
  unsigned i = LUA_PRIVATE_TABLE_Keyinarray(t, key);
  if (i > 0)
  {
    *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + (i - 1)) = value->tt_;
    *((t->array - 1) - (i - 1)) = value->value_;
  }
  else
  {
    {
      int done = LUA_PRIVATE_TABLE_Insertkey(t, key, value);
      (void) 0;
      (void) done;
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_TABLE_LuaH_newkey(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value)
{
  if (!((value->tt_ & 0x0F) == 0))
  {
    {
      int done = LUA_PRIVATE_TABLE_Insertkey(t, key, value);
      if (!done)
      {
        {
          LUA_StatusTypeDef LUA_Status40 = LUA_PRIVATE_TABLE_Rehash(L, t, key);
          if (LUA_Status40 != 0)
          {
            return LUA_Status40;
          }
          LUA_PRIVATE_TABLE_Newcheckedkey(t, key, value);
        }
      }
      if (key->tt_ & (1 << 6))
      {
        (void) 0;
        int LUA_Value41 = !(!(((LUA_GCObjectTypeDef *) t)->marked & (1 << 5)));
        if (LUA_Value41)
        {
          (void) 0;
          LUA_Value41 = !(!(key->value_.gc->marked & ((1 << 3) | (1 << 4))));
        }
        if (LUA_Value41)
        {
          (void) 0;
          LUA_GC_Barrierback(L, (LUA_GCObjectTypeDef *) t);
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
      (void) 0;
    }
  }
  return 0;
}


static const LUA_TValueTypeDef *LUA_PRIVATE_TABLE_Getintfromhash(LUA_TableTypeDef *t, LUA_IntegerTypeDef key)
{
  LUA_NodeTypeDef *n = LUA_PRIVATE_TABLE_Hashint(t, key);
  (void) 0;
  {
    while (1)
    {
      if (!1)
        break;
      {
        if ((n->u.key_tt == (3 | (0 << 4))) && (n->u.key_val.i == key))
        {
          return &n->i_val;
        }
        else
        {
          {
            int nx = n->u.next;
            if (nx == 0)
            {
              break;
            }
            n += nx;
          }
        }
      }
      LUA_Continue42:
      {
        ;
      }

    }

  }
  return &absentkey;
}


static int LUA_PRIVATE_TABLE_Hashkeyisempty(LUA_TableTypeDef *t, LUA_UnsignedTypeDef key)
{
  const LUA_TValueTypeDef *val = LUA_PRIVATE_TABLE_Getintfromhash(t, (LUA_IntegerTypeDef) key);
  return (val->tt_ & 0x0F) == 0;
}


static LUA_ByteTypeDef LUA_PRIVATE_TABLE_Finishnodeget(const LUA_TValueTypeDef *val, LUA_TValueTypeDef *res)
{
  if (!((val->tt_ & 0x0F) == 0))
  {
    {
      {
        LUA_TValueTypeDef *io1 = res;
        const LUA_TValueTypeDef *io2 = val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) ((LUA_StateTypeDef *) 0);
        (void) 0;
        (void) 0;
      }
      ;
    }
  }
  return val->tt_ & 0x3F;
}


LUA_ByteTypeDef LUA_TABLE_GetInt(LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *res)
{
  unsigned k = LUA_PRIVATE_TABLE_Checkrange(key, t->asize);
  if (k > 0)
  {
    {
      LUA_ByteTypeDef tag = *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + (k - 1));
      if (!((tag & 0x0F) == 0))
      {
        res->tt_ = tag;
        res->value_ = *((t->array - 1) - (k - 1));
      }
      return tag;
    }
  }
  else
  {
    return LUA_PRIVATE_TABLE_Finishnodeget(LUA_PRIVATE_TABLE_Getintfromhash(t, key), res);
  }
}


const LUA_TValueTypeDef *LUA_TABLE_HGetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key)
{
  (void) 0;
  LUA_NodeTypeDef *n = &t->node[((unsigned int) key->hash) & ((unsigned int) ((1u << t->lsizenode) - 1))];
  (void) 0;
  {
    while (1)
    {
      if (!1)
        break;
      {
        int LUA_Value44 = !(!(n->u.key_tt == ((4 | (0 << 4)) | (1 << 6))));
        if (LUA_Value44)
        {
          (void) 0;
          (void) 0;
          LUA_Value44 = !(!(((LUA_TStringTypeDef *) n->u.key_val.gc) == key));
        }
        if (LUA_Value44)
        {
          return &n->i_val;
        }
        else
        {
          {
            int nx = n->u.next;
            if (nx == 0)
            {
              return &absentkey;
            }
            n += nx;
          }
        }
      }
      LUA_Continue43:
      {
        ;
      }

    }

  }
}


LUA_ByteTypeDef LUA_TABLE_GetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *res)
{
  return LUA_PRIVATE_TABLE_Finishnodeget(LUA_TABLE_HGetShortstr(t, key), res);
}


static const LUA_TValueTypeDef *LUA_PRIVATE_TABLE_Hgetlongstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key)
{
  LUA_TValueTypeDef ko;
  (void) 0;
  {
    LUA_TValueTypeDef *io = &ko;
    LUA_TStringTypeDef *x_ = key;
    (void) 0;
    io->value_.gc = (LUA_GCObjectTypeDef *) x_;
    io->tt_ = x_->tt | (1 << 6);
    (void) ((LUA_StateTypeDef *) 0);
    (void) 0;
  }
  ;
  return LUA_PRIVATE_TABLE_Getgeneric(t, &ko, 0);
}


static const LUA_TValueTypeDef *LUA_PRIVATE_TABLE_Hgetstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key)
{
  if (key->shrlen >= 0)
  {
    return LUA_TABLE_HGetShortstr(t, key);
  }
  else
  {
    return LUA_PRIVATE_TABLE_Hgetlongstr(t, key);
  }
}


LUA_ByteTypeDef LUA_TABLE_GetStr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *res)
{
  return LUA_PRIVATE_TABLE_Finishnodeget(LUA_PRIVATE_TABLE_Hgetstr(t, key), res);
}


LUA_ByteTypeDef LUA_TABLE_Get(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *res)
{
  const LUA_TValueTypeDef *slot;
  switch (key->tt_ & 0x3F)
  {
    {
      case 4 | (0 << 4):
        ;
        (void) 0;
        (void) 0;
        slot = LUA_TABLE_HGetShortstr(t, (LUA_TStringTypeDef *) key->value_.gc);
        break;

      case 3 | (0 << 4):
        ;
        (void) 0;
        return LUA_TABLE_GetInt(t, key->value_.i, res);

      case 0 | (0 << 4):
        ;
        slot = &absentkey;
        break;

      case 3 | (1 << 4):
        ;
      {
        LUA_IntegerTypeDef k;
        (void) 0;
        if (LUA_VM_FltToInteger(key->value_.n, &k, F2Ieq))
        {
          return LUA_TABLE_GetInt(t, k, res);
        }
      }

      default:
        ;
        slot = LUA_PRIVATE_TABLE_Getgeneric(t, key, 0);
        break;

    }
  }

  return LUA_PRIVATE_TABLE_Finishnodeget(slot, res);
}


static int LUA_PRIVATE_TABLE_Retpsetcode(LUA_TableTypeDef *t, const LUA_TValueTypeDef *slot)
{
  if (slot->tt_ == (0 | (2 << 4)))
  {
    return 1;
  }
  else
  {
    return ((int) (((LUA_NodeTypeDef *) slot) - t->node)) + 3;
  }
}


static int LUA_PRIVATE_TABLE_Finishnodeset(LUA_TableTypeDef *t, const LUA_TValueTypeDef *slot, LUA_TValueTypeDef *val)
{
  if (!((slot->tt_ & 0x0F) == 0))
  {
    {
      {
        LUA_TValueTypeDef *io1 = (LUA_TValueTypeDef *) slot;
        const LUA_TValueTypeDef *io2 = val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) ((LUA_StateTypeDef *) 0);
        (void) 0;
        (void) 0;
      }
      ;
      return 0;
    }
  }
  else
  {
    return LUA_PRIVATE_TABLE_Retpsetcode(t, slot);
  }
}


static int LUA_PRIVATE_TABLE_Rawfinishnodeset(const LUA_TValueTypeDef *slot, LUA_TValueTypeDef *val)
{
  if (slot->tt_ == (0 | (2 << 4)))
  {
    return 0;
  }
  else
  {
    {
      {
        LUA_TValueTypeDef *io1 = (LUA_TValueTypeDef *) slot;
        const LUA_TValueTypeDef *io2 = val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) ((LUA_StateTypeDef *) 0);
        (void) 0;
        (void) 0;
      }
      ;
      return 1;
    }
  }
}


int LUA_TABLE_PSetInt(LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *val)
{
  (void) 0;
  return LUA_PRIVATE_TABLE_Finishnodeset(t, LUA_PRIVATE_TABLE_Getintfromhash(t, key), val);
}


static int LUA_PRIVATE_TABLE_Psetint(LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *val)
{
  int hres;
  {
    LUA_TableTypeDef *h = t;
    LUA_UnsignedTypeDef u = ((LUA_UnsignedTypeDef) key) - 1u;
    if (u < h->asize)
    {
      {
        LUA_ByteTypeDef *tag = (((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u;
        if (((h->metatable == 0) || (h->metatable->flags & (1u << TM_NEWINDEX))) || (!(((*tag) & 0x0F) == 0)))
        {
          {
            *tag = val->tt_;
            *((h->array - 1) - u) = val->value_;
            hres = 0;
          }
        }
        else
        {
          hres = ~((int) u);
        }
      }
    }
    else
    {
      {
        hres = LUA_TABLE_PSetInt(h, key, val);
      }
    }
  }
  ;
  return hres;
}


int LUA_TABLE_PSetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *val)
{
  const LUA_TValueTypeDef *slot = LUA_TABLE_HGetShortstr(t, key);
  if (!((slot->tt_ & 0x0F) == 0))
  {
    {
      {
        LUA_TValueTypeDef *io1 = (LUA_TValueTypeDef *) slot;
        const LUA_TValueTypeDef *io2 = val;
        io1->value_ = io2->value_;
        io1->tt_ = io2->tt_;
        (void) ((LUA_StateTypeDef *) 0);
        (void) 0;
        (void) 0;
      }
      ;
      return 0;
    }
  }
  else
  {
    if ((t->metatable == 0) || (t->metatable->flags & (1u << TM_NEWINDEX)))
    {
      {
        if ((val->tt_ & 0x0F) == 0)
        {
          return 0;
        }
        if ((slot->tt_ == (0 | (2 << 4))) && (!((t->marked & (1 << 5)) && (key->marked & ((1 << 3) | (1 << 4))))))
        {
          {
            LUA_TValueTypeDef tk;
            {
              LUA_TValueTypeDef *io = &tk;
              LUA_TStringTypeDef *x_ = key;
              (void) 0;
              io->value_.gc = (LUA_GCObjectTypeDef *) x_;
              io->tt_ = x_->tt | (1 << 6);
              (void) ((LUA_StateTypeDef *) 0);
              (void) 0;
            }
            ;
            if (LUA_PRIVATE_TABLE_Insertkey(t, &tk, val))
            {
              {
                t->flags &= (LUA_ByteTypeDef) (~((LUA_ByteTypeDef) (~((~0u) << (TM_EQ + 1)))));
                return 0;
              }
            }
          }
        }
      }
    }
  }
  return LUA_PRIVATE_TABLE_Retpsetcode(t, slot);
}


int LUA_TABLE_PSetStr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *val)
{
  if (key->shrlen >= 0)
  {
    return LUA_TABLE_PSetShortstr(t, key, val);
  }
  else
  {
    return LUA_PRIVATE_TABLE_Finishnodeset(t, LUA_PRIVATE_TABLE_Hgetlongstr(t, key), val);
  }
}


int LUA_TABLE_PSet(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *val)
{
  switch (key->tt_ & 0x3F)
  {
    {
      case 4 | (0 << 4):
        ;
        (void) 0;
        (void) 0;
        return LUA_TABLE_PSetShortstr(t, (LUA_TStringTypeDef *) key->value_.gc, val);

      case 3 | (0 << 4):
        ;
        (void) 0;
        return LUA_PRIVATE_TABLE_Psetint(t, key->value_.i, val);

      case 0 | (0 << 4):
        ;
        return 1;

      case 3 | (1 << 4):
        ;
      {
        LUA_IntegerTypeDef k;
        (void) 0;
        if (LUA_VM_FltToInteger(key->value_.n, &k, F2Ieq))
        {
          return LUA_PRIVATE_TABLE_Psetint(t, k, val);
        }
      }

      default:
        ;
        return LUA_PRIVATE_TABLE_Finishnodeset(t, LUA_PRIVATE_TABLE_Getgeneric(t, key, 0), val);

    }
  }

}


LUA_StatusTypeDef LUA_TABLE_FinIsHSet(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value, int hres)
{
  (void) 0;
  if (hres == 1)
  {
    {
      LUA_TValueTypeDef aux;
      const LUA_TValueTypeDef *actk = key;
      if (__builtin_expect(((key->tt_ & 0x0F) == 0) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status45 = LUA_DEBUG_RunError(L, "table index is nil");
        if (LUA_Status45 != 0)
        {
          return LUA_Status45;
        }
      }
      else
      {
        if (key->tt_ == (3 | (1 << 4)))
        {
          {
            (void) 0;
            LUA_NumberTypeDef f = key->value_.n;
            LUA_IntegerTypeDef k;
            if (LUA_VM_FltToInteger(f, &k, F2Ieq))
            {
              {
                {
                  LUA_TValueTypeDef *io = &aux;
                  io->value_.i = k;
                  io->tt_ = 3 | (0 << 4);
                }
                ;
                actk = &aux;
              }
            }
            else
            {
              if (__builtin_expect((!(f == f)) != 0, 0))
              {
                LUA_StatusTypeDef LUA_Status46 = LUA_DEBUG_RunError(L, "table index is NaN");
                if (LUA_Status46 != 0)
                {
                  return LUA_Status46;
                }
              }
            }
          }
        }
        else
        {
          int LUA_Value47 = !(!(key->tt_ == ((4 | (1 << 4)) | (1 << 6))));
          if (LUA_Value47)
          {
            (void) 0;
            (void) 0;
            LUA_Value47 = !(!(((LUA_TStringTypeDef *) key->value_.gc)->shrlen != (-1)));
          }
          if (LUA_Value47)
          {
            {
              (void) 0;
              (void) 0;
              LUA_TStringTypeDef *LUA_Value48;
              LUA_StatusTypeDef LUA_Status49 = LUA_STRING_Normstr(&LUA_Value48, L, (LUA_TStringTypeDef *) key->value_.gc);
              if (LUA_Status49 != 0)
              {
                return LUA_Status49;
              }
              LUA_TStringTypeDef *ts = LUA_Value48;
              {
                LUA_TValueTypeDef *io = &(L->top.p++)->val;
                LUA_TStringTypeDef *x_ = ts;
                (void) 0;
                io->value_.gc = (LUA_GCObjectTypeDef *) x_;
                io->tt_ = x_->tt | (1 << 6);
                (void) L;
                (void) 0;
              }
              ;
              LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_TABLE_LuaH_newkey(L, t, &(L->top.p - 1)->val, value);
              if (LUA_Status50 != 0)
              {
                return LUA_Status50;
              }
              L->top.p--;
              return 0;
            }
          }
        }
      }
      LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_TABLE_LuaH_newkey(L, t, actk, value);
      if (LUA_Status51 != 0)
      {
        return LUA_Status51;
      }
    }
  }
  else
  {
    if (hres > 0)
    {
      {
        {
          LUA_TValueTypeDef *io1 = &(&t->node[hres - 3])->i_val;
          const LUA_TValueTypeDef *io2 = value;
          io1->value_ = io2->value_;
          io1->tt_ = io2->tt_;
          (void) L;
          (void) 0;
          (void) 0;
        }
        ;
      }
    }
    else
    {
      {
        hres = ~hres;
        *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + ((unsigned int) hres)) = value->tt_;
        *((t->array - 1) - ((unsigned int) hres)) = value->value_;
      }
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TABLE_Set(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value)
{
  int hres = LUA_TABLE_PSet(t, key, value);
  if (hres != 0)
  {
    LUA_StatusTypeDef LUA_Status52 = LUA_TABLE_FinIsHSet(L, t, key, value, hres);
    if (LUA_Status52 != 0)
    {
      return LUA_Status52;
    }
  }
  return 0;
}


LUA_StatusTypeDef LUA_TABLE_SetInt(LUA_StateTypeDef *L, LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *value)
{
  unsigned ik = LUA_PRIVATE_TABLE_Checkrange(key, t->asize);
  if (ik > 0)
  {
    *((((LUA_ByteTypeDef *) t->array) + (sizeof(unsigned))) + (ik - 1)) = value->tt_;
    *((t->array - 1) - (ik - 1)) = value->value_;
  }
  else
  {
    {
      int ok = LUA_PRIVATE_TABLE_Rawfinishnodeset(LUA_PRIVATE_TABLE_Getintfromhash(t, key), value);
      if (!ok)
      {
        {
          LUA_TValueTypeDef k;
          {
            LUA_TValueTypeDef *io = &k;
            io->value_.i = key;
            io->tt_ = 3 | (0 << 4);
          }
          ;
          LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_TABLE_LuaH_newkey(L, t, &k, value);
          if (LUA_Status53 != 0)
          {
            return LUA_Status53;
          }
        }
      }
    }
  }
  return 0;
}


static LUA_UnsignedTypeDef LUA_PRIVATE_TABLE_Hash_search(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned asize)
{
  LUA_UnsignedTypeDef i = asize + 1;
  unsigned rnd = L->l_G->seed;
  int n = (asize > 0) ? (LUA_OBJECT_Ceillog2(asize)) : (0);
  unsigned mask = (1u << n) - 1;
  unsigned incr = (rnd & mask) + 1;
  LUA_UnsignedTypeDef j = (incr <= (((LUA_UnsignedTypeDef) 9223372036854775807LL) - i)) ? (i + incr) : (i + 1);
  rnd >>= n;
  {
    while (1)
    {
      if (!(!LUA_PRIVATE_TABLE_Hashkeyisempty(t, j)))
        break;
      {
        i = j;
        if (j <= ((((LUA_UnsignedTypeDef) 9223372036854775807LL) / 2) - 1))
        {
          {
            j = (j * 2) + (rnd & 1);
            rnd >>= 1;
          }
        }
        else
        {
          {
            j = 9223372036854775807LL;
            if (LUA_PRIVATE_TABLE_Hashkeyisempty(t, j))
            {
              break;
            }
            else
            {
              return j;
            }
          }
        }
      }
      LUA_Continue54:
      {
        ;
      }

    }

  }
  {
    while (1)
    {
      if (!((j - i) > 1u))
        break;
      {
        LUA_UnsignedTypeDef m = (i + j) / 2;
        if (LUA_PRIVATE_TABLE_Hashkeyisempty(t, m))
        {
          j = m;
        }
        else
        {
          i = m;
        }
      }
      LUA_Continue55:
      {
        ;
      }

    }

  }
  return i;
}


static unsigned int LUA_PRIVATE_TABLE_Binsearch(LUA_TableTypeDef *array, unsigned int i, unsigned int j)
{
  (void) 0;
  {
    while (1)
    {
      if (!((j - i) > 1u))
        break;
      {
        unsigned int m = (i + j) / 2;
        if (LUA_PRIVATE_TABLE_Arraykeyisempty(array, m))
        {
          j = m;
        }
        else
        {
          i = m;
        }
      }
      LUA_Continue56:
      {
        ;
      }

    }

  }
  return i;
}


static LUA_UnsignedTypeDef LUA_PRIVATE_TABLE_Newhint(LUA_TableTypeDef *t, unsigned hint)
{
  (void) 0;
  *((unsigned *) t->array) = hint;
  return hint;
}


LUA_UnsignedTypeDef LUA_TABLE_GetN(LUA_StateTypeDef *L, LUA_TableTypeDef *t)
{
  unsigned asize = t->asize;
  if (asize > 0)
  {
    {
      const unsigned maxvicinity = 4;
      unsigned limit = *((unsigned *) t->array);
      if (limit == 0)
      {
        limit = 1;
      }
      if (LUA_PRIVATE_TABLE_Arraykeyisempty(t, limit))
      {
        {
          unsigned i;
          {
            i = 0;
            while (1)
            {
              if (!((i < maxvicinity) && (limit > 1)))
                break;
              {
                limit--;
                if (!LUA_PRIVATE_TABLE_Arraykeyisempty(t, limit))
                {
                  return LUA_PRIVATE_TABLE_Newhint(t, limit);
                }
              }
              LUA_Continue57:
              {
                i++;
              }

            }

          }
          return LUA_PRIVATE_TABLE_Newhint(t, LUA_PRIVATE_TABLE_Binsearch(t, 0, limit));
        }
      }
      else
      {
        {
          unsigned i;
          {
            i = 0;
            while (1)
            {
              if (!((i < maxvicinity) && (limit < asize)))
                break;
              {
                limit++;
                if (LUA_PRIVATE_TABLE_Arraykeyisempty(t, limit))
                {
                  return LUA_PRIVATE_TABLE_Newhint(t, limit - 1);
                }
              }
              LUA_Continue58:
              {
                i++;
              }

            }

          }
          if (LUA_PRIVATE_TABLE_Arraykeyisempty(t, asize))
          {
            {
              return LUA_PRIVATE_TABLE_Newhint(t, LUA_PRIVATE_TABLE_Binsearch(t, limit, asize));
            }
          }
        }
      }
      *((unsigned *) t->array) = asize;
    }
  }
  (void) 0;
  if ((t->flags & (1 << 6)) || LUA_PRIVATE_TABLE_Hashkeyisempty(t, asize + 1))
  {
    return asize;
  }
  else
  {
    return LUA_PRIVATE_TABLE_Hash_search(L, t, asize);
  }
}

