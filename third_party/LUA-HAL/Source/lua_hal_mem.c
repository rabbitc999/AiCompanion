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
LUA_StatusTypeDef LUA_MEM_Growaux(void **pResult, LUA_StateTypeDef *L, void *block, int nelems, int *psize, unsigned size_elems, int limit, const char *what)
{
  void *newblock;
  int size = *psize;
  if ((nelems + 1) <= size)
  {
    *pResult = block;
    return 0;
  }
  if (size >= (limit / 2))
  {
    {
      if (__builtin_expect((size >= limit) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status1 = LUA_DEBUG_RunError(L, "too many %s (limit is %d)", what, limit);
        if (LUA_Status1 != 0)
        {
          return LUA_Status1;
        }
      }
      size = limit;
    }
  }
  else
  {
    {
      size *= 2;
      if (size < 4)
      {
        size = 4;
      }
    }
  }
  (void) 0;
  void *LUA_Value2;
  LUA_StatusTypeDef LUA_Status3 = LUA_MEM_SafereAlloc(&LUA_Value2, L, block, ((size_t) (*psize)) * size_elems, ((size_t) size) * size_elems);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  newblock = LUA_Value2;
  *psize = size;
  *pResult = newblock;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_MEM_ShrinkvecToR(void **pResult, LUA_StateTypeDef *L, void *block, int *size, int final_n, unsigned size_elem)
{
  void *newblock;
  size_t oldsize = ((size_t) (*size)) * size_elem;
  size_t newsize = ((size_t) final_n) * size_elem;
  (void) 0;
  void *LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_MEM_SafereAlloc(&LUA_Value4, L, block, oldsize, newsize);
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  newblock = LUA_Value4;
  *size = final_n;
  *pResult = newblock;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_MEM_ToObig(LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status6 = LUA_DEBUG_RunError(L, "memory allocation error: block too big");
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  return 0;
}


void LUA_MEM_Free(LUA_StateTypeDef *L, void *block, size_t osize)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  (*g->frealloc)(g->ud, block, osize, 0);
  g->GCdebt += (LUA_MemSizeTypeDef) osize;
}


static LUA_StatusTypeDef LUA_PRIVATE_MEM_Tryagain(void **pResult, LUA_StateTypeDef *L, void *block, size_t osize, size_t nsize)
{
  LUA_Global_StateTypeDef *g = L->l_G;
  if ((((&g->nilvalue)->tt_ & 0x0F) == 0) && (!g->gcstopem))
  {
    {
      LUA_StatusTypeDef LUA_Status7 = LUA_GC_Fullgc(L, 1);
      if (LUA_Status7 != 0)
      {
        return LUA_Status7;
      }
      *pResult = (*g->frealloc)(g->ud, block, osize, nsize);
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


LUA_StatusTypeDef LUA_MEM_ReAlloc(void **pResult, LUA_StateTypeDef *L, void *block, size_t osize, size_t nsize)
{
  void *newblock;
  LUA_Global_StateTypeDef *g = L->l_G;
  (void) 0;
  newblock = (*g->frealloc)(g->ud, block, osize, nsize);
  if (__builtin_expect(((newblock == 0) && (nsize > 0)) != 0, 0))
  {
    {
      void *LUA_Value8;
      LUA_StatusTypeDef LUA_Status9 = LUA_PRIVATE_MEM_Tryagain(&LUA_Value8, L, block, osize, nsize);
      if (LUA_Status9 != 0)
      {
        return LUA_Status9;
      }
      newblock = LUA_Value8;
      if (newblock == 0)
      {
        *pResult = 0;
        return 0;
      }
    }
  }
  (void) 0;
  g->GCdebt -= ((LUA_MemSizeTypeDef) nsize) - ((LUA_MemSizeTypeDef) osize);
  *pResult = newblock;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_MEM_SafereAlloc(void **pResult, LUA_StateTypeDef *L, void *block, size_t osize, size_t nsize)
{
  void *LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_MEM_ReAlloc(&LUA_Value10, L, block, osize, nsize);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  void *newblock = LUA_Value10;
  if (__builtin_expect(((newblock == 0) && (nsize > 0)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status12 = LUA_DO_RaiseStatus(L, 4);
    if (LUA_Status12 != 0)
    {
      return LUA_Status12;
    }
  }
  *pResult = newblock;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_MEM_MAlloc(void **pResult, LUA_StateTypeDef *L, size_t size, int tag)
{
  if (size == 0)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      LUA_Global_StateTypeDef *g = L->l_G;
      void *newblock = (*g->frealloc)(g->ud, 0, (size_t) tag, size);
      if (__builtin_expect((newblock == 0) != 0, 0))
      {
        {
          void *LUA_Value13;
          LUA_StatusTypeDef LUA_Status14 = LUA_PRIVATE_MEM_Tryagain(&LUA_Value13, L, 0, (size_t) tag, size);
          if (LUA_Status14 != 0)
          {
            return LUA_Status14;
          }
          newblock = LUA_Value13;
          if (newblock == 0)
          {
            LUA_StatusTypeDef LUA_Status15 = LUA_DO_RaiseStatus(L, 4);
            if (LUA_Status15 != 0)
            {
              return LUA_Status15;
            }
          }
        }
      }
      g->GCdebt -= (LUA_MemSizeTypeDef) size;
      *pResult = newblock;
      return 0;
    }
  }
  return 0;
}

