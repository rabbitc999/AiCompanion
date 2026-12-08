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
static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_execute(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_AUX_OptLString(&LUA_Value1, L, 1, 0, 0);
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  const char *cmd = LUA_Value1;
  int stat;
  errno = 0;
  stat = system(cmd);
  if (cmd != 0)
  {
    int LUA_Value3;
    LUA_StatusTypeDef LUA_Status4 = LUA_AUX_ExecResult(&LUA_Value3, L, stat);
    if (LUA_Status4 != 0)
    {
      return LUA_Status4;
    }
    *pResult = LUA_Value3;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status5 = LUA_PushBoolean(L, stat);
      if (LUA_Status5 != 0)
      {
        return LUA_Status5;
      }
      *pResult = 1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_remove(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value6;
  LUA_StatusTypeDef LUA_Status7 = LUA_AUX_CheckLString(&LUA_Value6, L, 1, 0);
  if (LUA_Status7 != 0)
  {
    return LUA_Status7;
  }
  const char *filename = LUA_Value6;
  errno = 0;
  int LUA_Value8;
  LUA_StatusTypeDef LUA_Status9 = LUA_AUX_FileResult(&LUA_Value8, L, remove(filename) == 0, filename);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  *pResult = LUA_Value8;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_rename(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_AUX_CheckLString(&LUA_Value10, L, 1, 0);
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  const char *fromname = LUA_Value10;
  const char *LUA_Value12;
  LUA_StatusTypeDef LUA_Status13 = LUA_AUX_CheckLString(&LUA_Value12, L, 2, 0);
  if (LUA_Status13 != 0)
  {
    return LUA_Status13;
  }
  const char *toname = LUA_Value12;
  errno = 0;
  int LUA_Value14;
  LUA_StatusTypeDef LUA_Status15 = LUA_AUX_FileResult(&LUA_Value14, L, rename(fromname, toname) == 0, 0);
  if (LUA_Status15 != 0)
  {
    return LUA_Status15;
  }
  *pResult = LUA_Value14;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_tmpname(int *pResult, LUA_StateTypeDef *L)
{
  char buff[L_tmpnam];
  int err;
  {
    err = tmpnam(buff) == 0;
  }
  ;
  if (__builtin_expect(err != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status16 = LUA_AUX_Error(L, "unable to generate a unique filename");
    if (LUA_Status16 != 0)
    {
      return LUA_Status16;
    }
    *pResult = 0;
    return 0;
  }
  const char *LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_PushString(&LUA_Value17, L, buff);
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  LUA_Value17;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_getenv(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value19;
  LUA_StatusTypeDef LUA_Status20 = LUA_AUX_CheckLString(&LUA_Value19, L, 1, 0);
  if (LUA_Status20 != 0)
  {
    return LUA_Status20;
  }
  const char *LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_PushString(&LUA_Value21, L, getenv(LUA_Value19));
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  LUA_Value21;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_clock(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status23 = LUA_PushNumber(L, ((LUA_NumberTypeDef) clock()) / ((LUA_NumberTypeDef) CLOCKS_PER_SEC));
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Setfield(LUA_StateTypeDef *L, const char *key, int value, int delta)
{
  LUA_StatusTypeDef LUA_Status24 = LUA_PushInteger(L, ((LUA_IntegerTypeDef) value) + delta);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_StatusTypeDef LUA_Status25 = LUA_SetField(L, -2, key);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Setboolfield(LUA_StateTypeDef *L, const char *key, int value)
{
  if (value < 0)
  {
    return 0;
  }
  LUA_StatusTypeDef LUA_Status26 = LUA_PushBoolean(L, value);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  LUA_StatusTypeDef LUA_Status27 = LUA_SetField(L, -2, key);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Setallfields(LUA_StateTypeDef *L, struct tm *stm)
{
  LUA_StatusTypeDef LUA_Status28 = LUA_PRIVATE_OSLIB_Setfield(L, "year", stm->tm_year, 1900);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_OSLIB_Setfield(L, "month", stm->tm_mon, 1);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  LUA_StatusTypeDef LUA_Status30 = LUA_PRIVATE_OSLIB_Setfield(L, "day", stm->tm_mday, 0);
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  LUA_StatusTypeDef LUA_Status31 = LUA_PRIVATE_OSLIB_Setfield(L, "hour", stm->tm_hour, 0);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  LUA_StatusTypeDef LUA_Status32 = LUA_PRIVATE_OSLIB_Setfield(L, "min", stm->tm_min, 0);
  if (LUA_Status32 != 0)
  {
    return LUA_Status32;
  }
  LUA_StatusTypeDef LUA_Status33 = LUA_PRIVATE_OSLIB_Setfield(L, "sec", stm->tm_sec, 0);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  LUA_StatusTypeDef LUA_Status34 = LUA_PRIVATE_OSLIB_Setfield(L, "yday", stm->tm_yday, 1);
  if (LUA_Status34 != 0)
  {
    return LUA_Status34;
  }
  LUA_StatusTypeDef LUA_Status35 = LUA_PRIVATE_OSLIB_Setfield(L, "wday", stm->tm_wday, 1);
  if (LUA_Status35 != 0)
  {
    return LUA_Status35;
  }
  LUA_StatusTypeDef LUA_Status36 = LUA_PRIVATE_OSLIB_Setboolfield(L, "isdst", stm->tm_isdst);
  if (LUA_Status36 != 0)
  {
    return LUA_Status36;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Getboolfield(int *pResult, LUA_StateTypeDef *L, const char *key)
{
  int res;
  int LUA_Value37;
  LUA_StatusTypeDef LUA_Status38 = LUA_GetField(&LUA_Value37, L, -1, key);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  int LUA_Value41;
  if (LUA_Value37 == 0)
  {
    LUA_Value41 = -1;
  }
  else
  {
    int LUA_Value39;
    LUA_StatusTypeDef LUA_Status40 = LUA_ToBoolean(&LUA_Value39, L, -1);
    if (LUA_Status40 != 0)
    {
      return LUA_Status40;
    }
    LUA_Value41 = LUA_Value39;
  }
  res = LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  *pResult = res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Getfield(int *pResult, LUA_StateTypeDef *L, const char *key, int d, int delta)
{
  int isnum;
  int LUA_Value43;
  LUA_StatusTypeDef LUA_Status44 = LUA_GetField(&LUA_Value43, L, -1, key);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  int t = LUA_Value43;
  LUA_IntegerTypeDef LUA_Value45;
  LUA_StatusTypeDef LUA_Status46 = LUA_ToIntegerX(&LUA_Value45, L, -1, &isnum);
  if (LUA_Status46 != 0)
  {
    return LUA_Status46;
  }
  LUA_IntegerTypeDef res = LUA_Value45;
  if (!isnum)
  {
    {
      if (__builtin_expect((t != 0) != 0, 0))
      {
        LUA_StatusTypeDef LUA_Status47 = LUA_AUX_Error(L, "field '%s' is not an integer", key);
        if (LUA_Status47 != 0)
        {
          return LUA_Status47;
        }
        *pResult = 0;
        return 0;
      }
      else
      {
        if (__builtin_expect((d < 0) != 0, 0))
        {
          LUA_StatusTypeDef LUA_Status48 = LUA_AUX_Error(L, "field '%s' missing in date table", key);
          if (LUA_Status48 != 0)
          {
            return LUA_Status48;
          }
          *pResult = 0;
          return 0;
        }
      }
      res = d;
    }
  }
  else
  {
    {
      if (!((res >= 0) ? ((res - delta) <= 2147483647) : (((-2147483648) + delta) <= res)))
      {
        LUA_StatusTypeDef LUA_Status49 = LUA_AUX_Error(L, "field '%s' is out-of-bound", key);
        if (LUA_Status49 != 0)
        {
          return LUA_Status49;
        }
        *pResult = 0;
        return 0;
      }
      res -= delta;
    }
  }
  LUA_StatusTypeDef LUA_Status50 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  *pResult = (int) res;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Checkoption(const char **pResult, LUA_StateTypeDef *L, const char *conv, size_t convlen, char *buff)
{
  const char *option = "aAbBcCdDeFgGhHIjmMnprRStTuUVwWxXyYzZ%||EcECExEXEyEYOdOeOHOIOmOMOSOuOUOVOwOWOy";
  unsigned oplen = 1;
  {
    while (1)
    {
      if (!(((*option) != '\0') && (oplen <= convlen)))
        break;
      {
        if ((*option) == '|')
        {
          oplen++;
        }
        else
        {
          if (memcmp(conv, option, oplen) == 0)
          {
            {
              memcpy(buff, conv, oplen);
              buff[oplen] = '\0';
              *pResult = conv + oplen;
              return 0;
            }
          }
        }
      }
      LUA_Continue51:
      {
        option += oplen;
      }

    }

  }
  const char *LUA_Value52;
  LUA_StatusTypeDef LUA_Status53 = LUA_PushFstring(&LUA_Value52, L, "invalid conversion specifier '%%%s'", conv);
  if (LUA_Status53 != 0)
  {
    return LUA_Status53;
  }
  LUA_StatusTypeDef LUA_Status54 = LUA_AUX_ArgError(L, 1, LUA_Value52);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  *pResult = conv;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_L_checktime(time_t *pResult, LUA_StateTypeDef *L, int arg)
{
  LUA_IntegerTypeDef LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_AUX_CheckInteger(&LUA_Value55, L, arg);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  LUA_IntegerTypeDef t = LUA_Value55;
  int LUA_Value58 = !(!__builtin_expect((((time_t) t) == t) != 0, 1));
  if (!LUA_Value58)
  {
    LUA_StatusTypeDef LUA_Status57 = LUA_AUX_ArgError(L, arg, "time out-of-bounds");
    if (LUA_Status57 != 0)
    {
      return LUA_Status57;
    }
    LUA_Value58 = !(!0);
  }
  (void) LUA_Value58;
  *pResult = (time_t) t;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_date(int *pResult, LUA_StateTypeDef *L)
{
  size_t slen;
  const char *LUA_Value59;
  LUA_StatusTypeDef LUA_Status60 = LUA_AUX_OptLString(&LUA_Value59, L, 1, "%c", &slen);
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  const char *s = LUA_Value59;
  int LUA_Value61;
  LUA_StatusTypeDef LUA_Status62 = LUA_Type(&LUA_Value61, L, 2);
  if (LUA_Status62 != 0)
  {
    return LUA_Status62;
  }
  int LUA_Value65;
  if (LUA_Value61 <= 0)
  {
    LUA_Value65 = time(0);
  }
  else
  {
    time_t LUA_Value63;
    LUA_StatusTypeDef LUA_Status64 = LUA_PRIVATE_OSLIB_L_checktime(&LUA_Value63, L, 2);
    if (LUA_Status64 != 0)
    {
      return LUA_Status64;
    }
    LUA_Value65 = LUA_Value63;
  }
  time_t t = LUA_Value65;
  const char *se = s + slen;
  struct tm tmr;
  struct tm *stm;
  if ((*s) == '!')
  {
    {
      (void) (&tmr)->tm_sec;
      stm = gmtime(&t);
      s++;
    }
  }
  else
  {
    (void) (&tmr)->tm_sec;
    stm = localtime(&t);
  }
  if (stm == 0)
  {
    LUA_StatusTypeDef LUA_Status66 = LUA_AUX_Error(L, "date result cannot be represented in this installation");
    if (LUA_Status66 != 0)
    {
      return LUA_Status66;
    }
    *pResult = 0;
    return 0;
  }
  if (strcmp(s, "*t") == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status67 = LUA_CreateTable(L, 0, 9);
      if (LUA_Status67 != 0)
      {
        return LUA_Status67;
      }
      LUA_StatusTypeDef LUA_Status68 = LUA_PRIVATE_OSLIB_Setallfields(L, stm);
      if (LUA_Status68 != 0)
      {
        return LUA_Status68;
      }
    }
  }
  else
  {
    {
      char cc[4];
      LUA_AuxBufferTypeDef b;
      cc[0] = '%';
      LUA_StatusTypeDef LUA_Status69 = LUA_AUX_BuffInit(L, &b);
      if (LUA_Status69 != 0)
      {
        return LUA_Status69;
      }
      {
        while (1)
        {
          if (!(s < se))
            break;
          {
            if ((*s) != '%')
            {
              int LUA_Value73 = !(!((&b)->n < (&b)->size));
              if (!LUA_Value73)
              {
                char *LUA_Value71;
                LUA_StatusTypeDef LUA_Status72 = LUA_AUX_PrepBuffSize(&LUA_Value71, &b, 1);
                if (LUA_Status72 != 0)
                {
                  return LUA_Status72;
                }
                LUA_Value73 = !(!LUA_Value71);
              }
              (void) LUA_Value73;
              (&b)->b[(&b)->n++] = *(s++);
            }
            else
            {
              {
                size_t reslen;
                char *LUA_Value74;
                LUA_StatusTypeDef LUA_Status75 = LUA_AUX_PrepBuffSize(&LUA_Value74, &b, 250);
                if (LUA_Status75 != 0)
                {
                  return LUA_Status75;
                }
                char *buff = LUA_Value74;
                s++;
                const char *LUA_Value76;
                LUA_StatusTypeDef LUA_Status77 = LUA_PRIVATE_OSLIB_Checkoption(&LUA_Value76, L, s, (size_t) (se - s), cc + 1);
                if (LUA_Status77 != 0)
                {
                  return LUA_Status77;
                }
                s = LUA_Value76;
                reslen = strftime(buff, 250, cc, stm);
                (&b)->n += reslen;
              }
            }
          }
          LUA_Continue70:
          {
            ;
          }

        }

      }
      LUA_StatusTypeDef LUA_Status78 = LUA_AUX_PushResult(&b);
      if (LUA_Status78 != 0)
      {
        return LUA_Status78;
      }
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_time(int *pResult, LUA_StateTypeDef *L)
{
  time_t t;
  int LUA_Value79;
  LUA_StatusTypeDef LUA_Status80 = LUA_Type(&LUA_Value79, L, 1);
  if (LUA_Status80 != 0)
  {
    return LUA_Status80;
  }
  if (LUA_Value79 <= 0)
  {
    t = time(0);
  }
  else
  {
    {
      struct tm ts;
      LUA_StatusTypeDef LUA_Status81 = LUA_AUX_CheckType(L, 1, 5);
      if (LUA_Status81 != 0)
      {
        return LUA_Status81;
      }
      LUA_StatusTypeDef LUA_Status82 = LUA_SetTop(L, 1);
      if (LUA_Status82 != 0)
      {
        return LUA_Status82;
      }
      int LUA_Value83;
      LUA_StatusTypeDef LUA_Status84 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value83, L, "year", -1, 1900);
      if (LUA_Status84 != 0)
      {
        return LUA_Status84;
      }
      ts.tm_year = LUA_Value83;
      int LUA_Value85;
      LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value85, L, "month", -1, 1);
      if (LUA_Status86 != 0)
      {
        return LUA_Status86;
      }
      ts.tm_mon = LUA_Value85;
      int LUA_Value87;
      LUA_StatusTypeDef LUA_Status88 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value87, L, "day", -1, 0);
      if (LUA_Status88 != 0)
      {
        return LUA_Status88;
      }
      ts.tm_mday = LUA_Value87;
      int LUA_Value89;
      LUA_StatusTypeDef LUA_Status90 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value89, L, "hour", 12, 0);
      if (LUA_Status90 != 0)
      {
        return LUA_Status90;
      }
      ts.tm_hour = LUA_Value89;
      int LUA_Value91;
      LUA_StatusTypeDef LUA_Status92 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value91, L, "min", 0, 0);
      if (LUA_Status92 != 0)
      {
        return LUA_Status92;
      }
      ts.tm_min = LUA_Value91;
      int LUA_Value93;
      LUA_StatusTypeDef LUA_Status94 = LUA_PRIVATE_OSLIB_Getfield(&LUA_Value93, L, "sec", 0, 0);
      if (LUA_Status94 != 0)
      {
        return LUA_Status94;
      }
      ts.tm_sec = LUA_Value93;
      int LUA_Value95;
      LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_OSLIB_Getboolfield(&LUA_Value95, L, "isdst");
      if (LUA_Status96 != 0)
      {
        return LUA_Status96;
      }
      ts.tm_isdst = LUA_Value95;
      t = mktime(&ts);
      LUA_StatusTypeDef LUA_Status97 = LUA_PRIVATE_OSLIB_Setallfields(L, &ts);
      if (LUA_Status97 != 0)
      {
        return LUA_Status97;
      }
    }
  }
  if ((t != ((time_t) ((LUA_IntegerTypeDef) t))) || (t == ((time_t) (-1))))
  {
    LUA_StatusTypeDef LUA_Status98 = LUA_AUX_Error(L, "time result cannot be represented in this installation");
    if (LUA_Status98 != 0)
    {
      return LUA_Status98;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status99 = LUA_PushInteger(L, (LUA_IntegerTypeDef) t);
  if (LUA_Status99 != 0)
  {
    return LUA_Status99;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_difftime(int *pResult, LUA_StateTypeDef *L)
{
  time_t LUA_Value100;
  LUA_StatusTypeDef LUA_Status101 = LUA_PRIVATE_OSLIB_L_checktime(&LUA_Value100, L, 1);
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  time_t t1 = LUA_Value100;
  time_t LUA_Value102;
  LUA_StatusTypeDef LUA_Status103 = LUA_PRIVATE_OSLIB_L_checktime(&LUA_Value102, L, 2);
  if (LUA_Status103 != 0)
  {
    return LUA_Status103;
  }
  time_t t2 = LUA_Value102;
  LUA_StatusTypeDef LUA_Status104 = LUA_PushNumber(L, (LUA_NumberTypeDef) difftime(t1, t2));
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_setlocale(int *pResult, LUA_StateTypeDef *L)
{
  static const int cat[] = {LC_ALL, LC_COLLATE, LC_CTYPE, LC_MONETARY, LC_NUMERIC, LC_TIME};
  static const char * const catnames[] = {"all", "collate", "ctype", "monetary", "numeric", "time", 0};
  const char *LUA_Value105;
  LUA_StatusTypeDef LUA_Status106 = LUA_AUX_OptLString(&LUA_Value105, L, 1, 0, 0);
  if (LUA_Status106 != 0)
  {
    return LUA_Status106;
  }
  const char *l = LUA_Value105;
  int LUA_Value107;
  LUA_StatusTypeDef LUA_Status108 = LUA_AUX_CheckOption(&LUA_Value107, L, 2, "all", catnames);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  int op = LUA_Value107;
  const char *LUA_Value109;
  LUA_StatusTypeDef LUA_Status110 = LUA_PushString(&LUA_Value109, L, setlocale(cat[op], l));
  if (LUA_Status110 != 0)
  {
    return LUA_Status110;
  }
  LUA_Value109;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OSLIB_Os_exit(int *pResult, LUA_StateTypeDef *L)
{
  int status;
  int LUA_Value111;
  LUA_StatusTypeDef LUA_Status112 = LUA_Type(&LUA_Value111, L, 1);
  if (LUA_Status112 != 0)
  {
    return LUA_Status112;
  }
  if (LUA_Value111 == 1)
  {
    int LUA_Value113;
    LUA_StatusTypeDef LUA_Status114 = LUA_ToBoolean(&LUA_Value113, L, 1);
    if (LUA_Status114 != 0)
    {
      return LUA_Status114;
    }
    status = (LUA_Value113) ? (0) : (1);
  }
  else
  {
    LUA_IntegerTypeDef LUA_Value115;
    LUA_StatusTypeDef LUA_Status116 = LUA_AUX_OptInteger(&LUA_Value115, L, 1, 0);
    if (LUA_Status116 != 0)
    {
      return LUA_Status116;
    }
    status = (int) LUA_Value115;
  }
  int LUA_Value117;
  LUA_StatusTypeDef LUA_Status118 = LUA_ToBoolean(&LUA_Value117, L, 2);
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  if (LUA_Value117)
  {
    LUA_StatusTypeDef LUA_Status119 = LUA_Close(L);
    if (LUA_Status119 != 0)
    {
      return LUA_Status119;
    }
  }
  if (L)
  {
    exit(status);
  }
  *pResult = 0;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef syslib[] = {{"clock", LUA_PRIVATE_OSLIB_Os_clock}, {"date", LUA_PRIVATE_OSLIB_Os_date}, {"difftime", LUA_PRIVATE_OSLIB_Os_difftime}, {"execute", LUA_PRIVATE_OSLIB_Os_execute}, {"exit", LUA_PRIVATE_OSLIB_Os_exit}, {"getenv", LUA_PRIVATE_OSLIB_Os_getenv}, {"remove", LUA_PRIVATE_OSLIB_Os_remove}, {"rename", LUA_PRIVATE_OSLIB_Os_rename}, {"setlocale", LUA_PRIVATE_OSLIB_Os_setlocale}, {"time", LUA_PRIVATE_OSLIB_Os_time}, {"tmpname", LUA_PRIVATE_OSLIB_Os_tmpname}, {0, 0}};
extern LUA_StatusTypeDef LUA_LIB_OpenOs(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status120 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status120 != 0)
  {
    return LUA_Status120;
  }
  0;
  LUA_StatusTypeDef LUA_Status121 = LUA_CreateTable(L, 0, ((sizeof(syslib)) / (sizeof(syslib[0]))) - 1);
  if (LUA_Status121 != 0)
  {
    return LUA_Status121;
  }
  0;
  LUA_StatusTypeDef LUA_Status122 = LUA_AUX_SetFunctions(L, syslib, 0);
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  *pResult = 1;
  return 0;
  return 0;
}

