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
LUA_StatusTypeDef LUA_ZIO_Fill(int *pResult, LUA_ZIOTypeDef *z)
{
  size_t size;
  LUA_StateTypeDef *L = z->L;
  const char *buff;
  (void) 0;
  unsigned int LUA_Dispatch1 = L->VMDispatchEnabled;
  L->VMDispatchEnabled = 0;
  const char *LUA_Value2;
  LUA_StatusTypeDef LUA_Status3 = z->reader(&LUA_Value2, L, z->data, &size);
  L->VMDispatchEnabled = LUA_Dispatch1;
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  buff = LUA_Value2;
  (void) 0;
  if ((buff == 0) || (size == 0))
  {
    *pResult = -1;
    return 0;
  }
  z->n = size - 1;
  z->p = buff;
  *pResult = (unsigned char) (*(z->p++));
  return 0;
  return 0;
}


void LUA_ZIO_Init(LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, LUA_ReaderTypeDef reader, void *data)
{
  z->L = L;
  z->reader = reader;
  z->data = data;
  z->n = 0;
  z->p = 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_ZIO_Checkbuffer(int *pResult, LUA_ZIOTypeDef *z)
{
  if (z->n == 0)
  {
    {
      int LUA_Value4;
      LUA_StatusTypeDef LUA_Status5 = LUA_ZIO_Fill(&LUA_Value4, z);
      if (LUA_Status5 != 0)
      {
        return LUA_Status5;
      }
      if (LUA_Value4 == (-1))
      {
        *pResult = 0;
        return 0;
      }
      else
      {
        {
          z->n++;
          z->p--;
        }
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_ZIO_Read(size_t *pResult, LUA_ZIOTypeDef *z, void *b, size_t n)
{
  {
    while (1)
    {
      if (!n)
        break;
      {
        size_t m;
        int LUA_Value7;
        LUA_StatusTypeDef LUA_Status8 = LUA_PRIVATE_ZIO_Checkbuffer(&LUA_Value7, z);
        if (LUA_Status8 != 0)
        {
          return LUA_Status8;
        }
        if (!LUA_Value7)
        {
          *pResult = n;
          return 0;
        }
        m = (n <= z->n) ? (n) : (z->n);
        memcpy(b, z->p, m);
        z->n -= m;
        z->p += m;
        b = ((char *) b) + m;
        n -= m;
      }
      LUA_Continue6:
      {
        ;
      }

    }

  }
  *pResult = 0;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_ZIO_GetAddR(const void **pResult, LUA_ZIOTypeDef *z, size_t n)
{
  const void *res;
  int LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_PRIVATE_ZIO_Checkbuffer(&LUA_Value9, z);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  if (!LUA_Value9)
  {
    *pResult = 0;
    return 0;
  }
  if (z->n < n)
  {
    *pResult = 0;
    return 0;
  }
  res = z->p;
  z->n -= n;
  z->p += n;
  *pResult = res;
  return 0;
  return 0;
}

