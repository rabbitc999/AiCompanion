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
static const char * const CLIBS = "_CLIBS";
static void LUA_PRIVATE_OADLIB_Lsys_unloadlib(void *lib);
static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Lsys_load(void **pResult, LUA_StateTypeDef *L, const char *path, int seeglb);
static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Lsys_sym(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, void *lib, const char *sym);
static void LUA_PRIVATE_OADLIB_Lsys_unloadlib(void *lib)
{
  (void) lib;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Lsys_load(void **pResult, LUA_StateTypeDef *L, const char *path, int seeglb)
{
  (void) path;
  (void) seeglb;
  const char *LUA_Value1;
  LUA_StatusTypeDef LUA_Status2 = LUA_PushString(&LUA_Value1, L, "dynamic libraries not enabled; check your Lua installation");
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  LUA_Value1;
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Lsys_sym(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, void *lib, const char *sym)
{
  (void) lib;
  (void) sym;
  const char *LUA_Value3;
  LUA_StatusTypeDef LUA_Status4 = LUA_PushString(&LUA_Value3, L, "dynamic libraries not enabled; check your Lua installation");
  if (LUA_Status4 != 0)
  {
    return LUA_Status4;
  }
  LUA_Value3;
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Noenv(int *pResult, LUA_StateTypeDef *L)
{
  int b;
  int LUA_Value5;
  LUA_StatusTypeDef LUA_Status6 = LUA_GetField(&LUA_Value5, L, -((2147483647 / 2) + 1000), "LUA_NOENV");
  if (LUA_Status6 != 0)
  {
    return LUA_Status6;
  }
  LUA_Value5;
  int LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_ToBoolean(&LUA_Value7, L, -1);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  b = LUA_Value7;
  LUA_StatusTypeDef LUA_Status9 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status9 != 0)
  {
    return LUA_Status9;
  }
  *pResult = b;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Setpath(LUA_StateTypeDef *L, const char *fieldname, const char *envname, const char *dft)
{
  const char *dftmark;
  const char *LUA_Value10;
  LUA_StatusTypeDef LUA_Status11 = LUA_PushFstring(&LUA_Value10, L, "%s%s", envname, "_5_5");
  if (LUA_Status11 != 0)
  {
    return LUA_Status11;
  }
  const char *nver = LUA_Value10;
  const char *path = getenv(nver);
  if (path == 0)
  {
    path = getenv(envname);
  }
  int LUA_Value14 = !(!(path == 0));
  if (!LUA_Value14)
  {
    int LUA_Value12;
    LUA_StatusTypeDef LUA_Status13 = LUA_PRIVATE_OADLIB_Noenv(&LUA_Value12, L);
    if (LUA_Status13 != 0)
    {
      return LUA_Status13;
    }
    LUA_Value14 = !(!LUA_Value12);
  }
  if (LUA_Value14)
  {
    const char *LUA_Value15;
    LUA_StatusTypeDef LUA_Status16 = LUA_PushExternalString(&LUA_Value15, L, dft, strlen(dft), 0, 0);
    if (LUA_Status16 != 0)
    {
      return LUA_Status16;
    }
    LUA_Value15;
  }
  else
  {
    if ((dftmark = strstr(path, ";;")) == 0)
    {
      const char *LUA_Value17;
      LUA_StatusTypeDef LUA_Status18 = LUA_PushString(&LUA_Value17, L, path);
      if (LUA_Status18 != 0)
      {
        return LUA_Status18;
      }
      LUA_Value17;
    }
    else
    {
      {
        size_t len = strlen(path);
        LUA_AuxBufferTypeDef b;
        LUA_StatusTypeDef LUA_Status19 = LUA_AUX_BuffInit(L, &b);
        if (LUA_Status19 != 0)
        {
          return LUA_Status19;
        }
        if (path < dftmark)
        {
          {
            LUA_StatusTypeDef LUA_Status20 = LUA_AUX_AddLString(&b, path, (size_t) (dftmark - path));
            if (LUA_Status20 != 0)
            {
              return LUA_Status20;
            }
            int LUA_Value23 = !(!((&b)->n < (&b)->size));
            if (!LUA_Value23)
            {
              char *LUA_Value21;
              LUA_StatusTypeDef LUA_Status22 = LUA_AUX_PrepBuffSize(&LUA_Value21, &b, 1);
              if (LUA_Status22 != 0)
              {
                return LUA_Status22;
              }
              LUA_Value23 = !(!LUA_Value21);
            }
            (void) LUA_Value23;
            (&b)->b[(&b)->n++] = *";";
          }
        }
        LUA_StatusTypeDef LUA_Status24 = LUA_AUX_AddString(&b, dft);
        if (LUA_Status24 != 0)
        {
          return LUA_Status24;
        }
        if (dftmark < ((path + len) - 2))
        {
          {
            int LUA_Value27 = !(!((&b)->n < (&b)->size));
            if (!LUA_Value27)
            {
              char *LUA_Value25;
              LUA_StatusTypeDef LUA_Status26 = LUA_AUX_PrepBuffSize(&LUA_Value25, &b, 1);
              if (LUA_Status26 != 0)
              {
                return LUA_Status26;
              }
              LUA_Value27 = !(!LUA_Value25);
            }
            (void) LUA_Value27;
            (&b)->b[(&b)->n++] = *";";
            LUA_StatusTypeDef LUA_Status28 = LUA_AUX_AddLString(&b, dftmark + 2, (size_t) (((path + len) - 2) - dftmark));
            if (LUA_Status28 != 0)
            {
              return LUA_Status28;
            }
          }
        }
        LUA_StatusTypeDef LUA_Status29 = LUA_AUX_PushResult(&b);
        if (LUA_Status29 != 0)
        {
          return LUA_Status29;
        }
      }
    }
  }
  (void) 0;
  LUA_StatusTypeDef LUA_Status30 = LUA_SetField(L, -3, fieldname);
  if (LUA_Status30 != 0)
  {
    return LUA_Status30;
  }
  LUA_StatusTypeDef LUA_Status31 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Checkclib(void **pResult, LUA_StateTypeDef *L, const char *path)
{
  void *plib;
  int LUA_Value32;
  LUA_StatusTypeDef LUA_Status33 = LUA_GetField(&LUA_Value32, L, -((2147483647 / 2) + 1000), CLIBS);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  LUA_Value32;
  int LUA_Value34;
  LUA_StatusTypeDef LUA_Status35 = LUA_GetField(&LUA_Value34, L, -1, path);
  if (LUA_Status35 != 0)
  {
    return LUA_Status35;
  }
  LUA_Value34;
  void *LUA_Value36;
  LUA_StatusTypeDef LUA_Status37 = LUA_ToUserdata(&LUA_Value36, L, -1);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  plib = LUA_Value36;
  LUA_StatusTypeDef LUA_Status38 = LUA_SetTop(L, (-2) - 1);
  if (LUA_Status38 != 0)
  {
    return LUA_Status38;
  }
  *pResult = plib;
  return 0;
  return 0;
}


static void *LUA_PRIVATE_OADLIB_Freelib(void *ud, void *ptr, size_t osize, size_t nsize)
{
  (void) ptr;
  (void) osize;
  (void) nsize;
  LUA_PRIVATE_OADLIB_Lsys_unloadlib(ud);
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Createlibstr(LUA_StateTypeDef *L, void *plib)
{
  static const char dummy[] = "01234567890";
  const char *LUA_Value39;
  LUA_StatusTypeDef LUA_Status40 = LUA_PushExternalString(&LUA_Value39, L, dummy, (sizeof(dummy)) - 1, LUA_PRIVATE_OADLIB_Freelib, plib);
  if (LUA_Status40 != 0)
  {
    return LUA_Status40;
  }
  LUA_Value39;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Addtoclib(LUA_StateTypeDef *L, const char *path, void *plib)
{
  int LUA_Value41;
  LUA_StatusTypeDef LUA_Status42 = LUA_GetField(&LUA_Value41, L, -((2147483647 / 2) + 1000), CLIBS);
  if (LUA_Status42 != 0)
  {
    return LUA_Status42;
  }
  LUA_Value41;
  LUA_StatusTypeDef LUA_Status43 = LUA_PushLightUserdata(L, plib);
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  LUA_StatusTypeDef LUA_Status44 = LUA_SetField(L, -2, path);
  if (LUA_Status44 != 0)
  {
    return LUA_Status44;
  }
  LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_OADLIB_Createlibstr(L, plib);
  if (LUA_Status45 != 0)
  {
    return LUA_Status45;
  }
  int LUA_Value46;
  LUA_StatusTypeDef LUA_Status47 = LUA_AUX_Ref(&LUA_Value46, L, -2);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  LUA_Value46;
  LUA_StatusTypeDef LUA_Status48 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status48 != 0)
  {
    return LUA_Status48;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Lookforfunc(int *pResult, LUA_StateTypeDef *L, const char *path, const char *sym)
{
  void *LUA_Value49;
  LUA_StatusTypeDef LUA_Status50 = LUA_PRIVATE_OADLIB_Checkclib(&LUA_Value49, L, path);
  if (LUA_Status50 != 0)
  {
    return LUA_Status50;
  }
  void *reg = LUA_Value49;
  if (reg == 0)
  {
    {
      void *LUA_Value51;
      LUA_StatusTypeDef LUA_Status52 = LUA_PRIVATE_OADLIB_Lsys_load(&LUA_Value51, L, path, (*sym) == '*');
      if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
      reg = LUA_Value51;
      if (reg == 0)
      {
        *pResult = 1;
        return 0;
      }
      LUA_StatusTypeDef LUA_Status53 = LUA_PRIVATE_OADLIB_Addtoclib(L, path, reg);
      if (LUA_Status53 != 0)
      {
        return LUA_Status53;
      }
    }
  }
  if ((*sym) == '*')
  {
    {
      LUA_StatusTypeDef LUA_Status54 = LUA_PushBoolean(L, 1);
      if (LUA_Status54 != 0)
      {
        return LUA_Status54;
      }
      *pResult = 0;
      return 0;
    }
  }
  else
  {
    {
      LUA_CFunctionTypeDef LUA_Value55;
      LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_OADLIB_Lsys_sym(&LUA_Value55, L, reg, sym);
      if (LUA_Status56 != 0)
      {
        return LUA_Status56;
      }
      LUA_CFunctionTypeDef f = LUA_Value55;
      if (f == 0)
      {
        *pResult = 2;
        return 0;
      }
      LUA_StatusTypeDef LUA_Status57 = LUA_PushCClosure(L, f, 0);
      if (LUA_Status57 != 0)
      {
        return LUA_Status57;
      }
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Ll_loadlib(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value58;
  LUA_StatusTypeDef LUA_Status59 = LUA_AUX_CheckLString(&LUA_Value58, L, 1, 0);
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  const char *path = LUA_Value58;
  const char *LUA_Value60;
  LUA_StatusTypeDef LUA_Status61 = LUA_AUX_CheckLString(&LUA_Value60, L, 2, 0);
  if (LUA_Status61 != 0)
  {
    return LUA_Status61;
  }
  const char *init = LUA_Value60;
  int LUA_Value62;
  LUA_StatusTypeDef LUA_Status63 = LUA_PRIVATE_OADLIB_Lookforfunc(&LUA_Value62, L, path, init);
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  int stat = LUA_Value62;
  if (__builtin_expect((stat == 0) != 0, 1))
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status64 = LUA_PushNil(L);
      if (LUA_Status64 != 0)
      {
        return LUA_Status64;
      }
      LUA_StatusTypeDef LUA_Status65 = LUA_Rotate(L, -2, 1);
      if (LUA_Status65 != 0)
      {
        return LUA_Status65;
      }
      const char *LUA_Value66;
      LUA_StatusTypeDef LUA_Status67 = LUA_PushString(&LUA_Value66, L, (stat == 1) ? ("absent") : ("init"));
      if (LUA_Status67 != 0)
      {
        return LUA_Status67;
      }
      LUA_Value66;
      *pResult = 3;
      return 0;
    }
  }
  return 0;
}


static int LUA_PRIVATE_OADLIB_Readable(const char *filename)
{
  FILE *f = fopen(filename, "r");
  if (f == 0)
  {
    return 0;
  }
  fclose(f);
  return 1;
}


static const char *LUA_PRIVATE_OADLIB_Getnextfilename(char **path, char *end)
{
  char *sep;
  char *name = *path;
  if (name == end)
  {
    return 0;
  }
  else
  {
    if ((*name) == '\0')
    {
      {
        *name = *";";
        name++;
      }
    }
  }
  sep = strchr(name, *";");
  if (sep == 0)
  {
    sep = end;
  }
  *sep = '\0';
  *path = sep;
  return name;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Pusherrornotfound(LUA_StateTypeDef *L, const char *path)
{
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status68 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  LUA_StatusTypeDef LUA_Status69 = LUA_AUX_AddString(&b, "no file '");
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  LUA_StatusTypeDef LUA_Status70 = LUA_AUX_AddGsub(&b, path, ";", "'\n\tno file '");
  if (LUA_Status70 != 0)
  {
    return LUA_Status70;
  }
  LUA_StatusTypeDef LUA_Status71 = LUA_AUX_AddString(&b, "'");
  if (LUA_Status71 != 0)
  {
    return LUA_Status71;
  }
  LUA_StatusTypeDef LUA_Status72 = LUA_AUX_PushResult(&b);
  if (LUA_Status72 != 0)
  {
    return LUA_Status72;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Searchpath(const char **pResult, LUA_StateTypeDef *L, const char *name, const char *path, const char *sep, const char *dirsep)
{
  LUA_AuxBufferTypeDef buff;
  char *pathname;
  char *endpathname;
  const char *filename;
  if (((*sep) != '\0') && (strchr(name, *sep) != 0))
  {
    const char *LUA_Value73;
    LUA_StatusTypeDef LUA_Status74 = LUA_AUX_Gsub(&LUA_Value73, L, name, sep, dirsep);
    if (LUA_Status74 != 0)
    {
      return LUA_Status74;
    }
    name = LUA_Value73;
  }
  LUA_StatusTypeDef LUA_Status75 = LUA_AUX_BuffInit(L, &buff);
  if (LUA_Status75 != 0)
  {
    return LUA_Status75;
  }
  LUA_StatusTypeDef LUA_Status76 = LUA_AUX_AddGsub(&buff, path, "?", name);
  if (LUA_Status76 != 0)
  {
    return LUA_Status76;
  }
  int LUA_Value79 = !(!((&buff)->n < (&buff)->size));
  if (!LUA_Value79)
  {
    char *LUA_Value77;
    LUA_StatusTypeDef LUA_Status78 = LUA_AUX_PrepBuffSize(&LUA_Value77, &buff, 1);
    if (LUA_Status78 != 0)
    {
      return LUA_Status78;
    }
    LUA_Value79 = !(!LUA_Value77);
  }
  (void) LUA_Value79;
  (&buff)->b[(&buff)->n++] = '\0';
  pathname = (&buff)->b;
  endpathname = (pathname + (&buff)->n) - 1;
  {
    while (1)
    {
      if (!((filename = LUA_PRIVATE_OADLIB_Getnextfilename(&pathname, endpathname)) != 0))
        break;
      {
        if (LUA_PRIVATE_OADLIB_Readable(filename))
        {
          const char *LUA_Value81;
          LUA_StatusTypeDef LUA_Status82 = LUA_PushString(&LUA_Value81, L, filename);
          if (LUA_Status82 != 0)
          {
            return LUA_Status82;
          }
          *pResult = LUA_Value81;
          return 0;
        }
      }
      LUA_Continue80:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status83 = LUA_AUX_PushResult(&buff);
  if (LUA_Status83 != 0)
  {
    return LUA_Status83;
  }
  const char *LUA_Value84;
  LUA_StatusTypeDef LUA_Status85 = LUA_ToLString(&LUA_Value84, L, -1, 0);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_OADLIB_Pusherrornotfound(L, LUA_Value84);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Ll_searchpath(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value87;
  LUA_StatusTypeDef LUA_Status88 = LUA_AUX_CheckLString(&LUA_Value87, L, 1, 0);
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  const char *LUA_Value89;
  LUA_StatusTypeDef LUA_Status90 = LUA_AUX_CheckLString(&LUA_Value89, L, 2, 0);
  if (LUA_Status90 != 0)
  {
    return LUA_Status90;
  }
  const char *LUA_Value91;
  LUA_StatusTypeDef LUA_Status92 = LUA_AUX_OptLString(&LUA_Value91, L, 3, ".", 0);
  if (LUA_Status92 != 0)
  {
    return LUA_Status92;
  }
  const char *LUA_Value93;
  LUA_StatusTypeDef LUA_Status94 = LUA_AUX_OptLString(&LUA_Value93, L, 4, "/", 0);
  if (LUA_Status94 != 0)
  {
    return LUA_Status94;
  }
  const char *LUA_Value95;
  LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_OADLIB_Searchpath(&LUA_Value95, L, LUA_Value87, LUA_Value89, LUA_Value91, LUA_Value93);
  if (LUA_Status96 != 0)
  {
    return LUA_Status96;
  }
  const char *f = LUA_Value95;
  if (f != 0)
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status97 = LUA_PushNil(L);
      if (LUA_Status97 != 0)
      {
        return LUA_Status97;
      }
      LUA_StatusTypeDef LUA_Status98 = LUA_Rotate(L, -2, 1);
      if (LUA_Status98 != 0)
      {
        return LUA_Status98;
      }
      *pResult = 2;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Findfile(const char **pResult, LUA_StateTypeDef *L, const char *name, const char *pname, const char *dirsep)
{
  const char *path;
  int LUA_Value99;
  LUA_StatusTypeDef LUA_Status100 = LUA_GetField(&LUA_Value99, L, (-((2147483647 / 2) + 1000)) - 1, pname);
  if (LUA_Status100 != 0)
  {
    return LUA_Status100;
  }
  LUA_Value99;
  const char *LUA_Value101;
  LUA_StatusTypeDef LUA_Status102 = LUA_ToLString(&LUA_Value101, L, -1, 0);
  if (LUA_Status102 != 0)
  {
    return LUA_Status102;
  }
  path = LUA_Value101;
  if (__builtin_expect((path == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status103 = LUA_AUX_Error(L, "'package.%s' must be a string", pname);
    if (LUA_Status103 != 0)
    {
      return LUA_Status103;
    }
  }
  const char *LUA_Value104;
  LUA_StatusTypeDef LUA_Status105 = LUA_PRIVATE_OADLIB_Searchpath(&LUA_Value104, L, name, path, ".", dirsep);
  if (LUA_Status105 != 0)
  {
    return LUA_Status105;
  }
  *pResult = LUA_Value104;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Checkload(int *pResult, LUA_StateTypeDef *L, int stat, const char *filename)
{
  if (__builtin_expect(stat != 0, 1))
  {
    {
      const char *LUA_Value106;
      LUA_StatusTypeDef LUA_Status107 = LUA_PushString(&LUA_Value106, L, filename);
      if (LUA_Status107 != 0)
      {
        return LUA_Status107;
      }
      LUA_Value106;
      *pResult = 2;
      return 0;
    }
  }
  else
  {
    const char *LUA_Value108;
    LUA_StatusTypeDef LUA_Status109 = LUA_ToLString(&LUA_Value108, L, 1, 0);
    if (LUA_Status109 != 0)
    {
      return LUA_Status109;
    }
    const char *LUA_Value110;
    LUA_StatusTypeDef LUA_Status111 = LUA_ToLString(&LUA_Value110, L, -1, 0);
    if (LUA_Status111 != 0)
    {
      return LUA_Status111;
    }
    LUA_StatusTypeDef LUA_Status112 = LUA_AUX_Error(L, "error loading module '%s' from file '%s':\n\t%s", LUA_Value108, filename, LUA_Value110);
    if (LUA_Status112 != 0)
    {
      return LUA_Status112;
    }
    *pResult = 0;
    return 0;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Searcher_Lua(int *pResult, LUA_StateTypeDef *L)
{
  const char *filename;
  const char *LUA_Value113;
  LUA_StatusTypeDef LUA_Status114 = LUA_AUX_CheckLString(&LUA_Value113, L, 1, 0);
  if (LUA_Status114 != 0)
  {
    return LUA_Status114;
  }
  const char *name = LUA_Value113;
  const char *LUA_Value115;
  LUA_StatusTypeDef LUA_Status116 = LUA_PRIVATE_OADLIB_Findfile(&LUA_Value115, L, name, "path", "/");
  if (LUA_Status116 != 0)
  {
    return LUA_Status116;
  }
  filename = LUA_Value115;
  if (filename == 0)
  {
    *pResult = 1;
    return 0;
  }
  int LUA_Value117;
  LUA_StatusTypeDef LUA_Status118 = LUA_AUX_LoadFileX(&LUA_Value117, L, filename, "bt");
  if (LUA_Status118 != 0)
  {
    return LUA_Status118;
  }
  int LUA_Value119;
  LUA_StatusTypeDef LUA_Status120 = LUA_PRIVATE_OADLIB_Checkload(&LUA_Value119, L, LUA_Value117 == 0, filename);
  if (LUA_Status120 != 0)
  {
    return LUA_Status120;
  }
  *pResult = LUA_Value119;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Loadfunc(int *pResult, LUA_StateTypeDef *L, const char *filename, const char *modname)
{
  const char *openfunc;
  const char *mark;
  const char *LUA_Value121;
  LUA_StatusTypeDef LUA_Status122 = LUA_AUX_Gsub(&LUA_Value121, L, modname, ".", "_");
  if (LUA_Status122 != 0)
  {
    return LUA_Status122;
  }
  modname = LUA_Value121;
  mark = strchr(modname, *"-");
  if (mark)
  {
    {
      int stat;
      const char *LUA_Value123;
      LUA_StatusTypeDef LUA_Status124 = LUA_PushLString(&LUA_Value123, L, modname, (size_t) (mark - modname));
      if (LUA_Status124 != 0)
      {
        return LUA_Status124;
      }
      openfunc = LUA_Value123;
      const char *LUA_Value125;
      LUA_StatusTypeDef LUA_Status126 = LUA_PushFstring(&LUA_Value125, L, "luaopen_%s", openfunc);
      if (LUA_Status126 != 0)
      {
        return LUA_Status126;
      }
      openfunc = LUA_Value125;
      int LUA_Value127;
      LUA_StatusTypeDef LUA_Status128 = LUA_PRIVATE_OADLIB_Lookforfunc(&LUA_Value127, L, filename, openfunc);
      if (LUA_Status128 != 0)
      {
        return LUA_Status128;
      }
      stat = LUA_Value127;
      if (stat != 2)
      {
        *pResult = stat;
        return 0;
      }
      modname = mark + 1;
    }
  }
  const char *LUA_Value129;
  LUA_StatusTypeDef LUA_Status130 = LUA_PushFstring(&LUA_Value129, L, "luaopen_%s", modname);
  if (LUA_Status130 != 0)
  {
    return LUA_Status130;
  }
  openfunc = LUA_Value129;
  int LUA_Value131;
  LUA_StatusTypeDef LUA_Status132 = LUA_PRIVATE_OADLIB_Lookforfunc(&LUA_Value131, L, filename, openfunc);
  if (LUA_Status132 != 0)
  {
    return LUA_Status132;
  }
  *pResult = LUA_Value131;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Searcher_C(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value133;
  LUA_StatusTypeDef LUA_Status134 = LUA_AUX_CheckLString(&LUA_Value133, L, 1, 0);
  if (LUA_Status134 != 0)
  {
    return LUA_Status134;
  }
  const char *name = LUA_Value133;
  const char *LUA_Value135;
  LUA_StatusTypeDef LUA_Status136 = LUA_PRIVATE_OADLIB_Findfile(&LUA_Value135, L, name, "cpath", "/");
  if (LUA_Status136 != 0)
  {
    return LUA_Status136;
  }
  const char *filename = LUA_Value135;
  if (filename == 0)
  {
    *pResult = 1;
    return 0;
  }
  int LUA_Value137;
  LUA_StatusTypeDef LUA_Status138 = LUA_PRIVATE_OADLIB_Loadfunc(&LUA_Value137, L, filename, name);
  if (LUA_Status138 != 0)
  {
    return LUA_Status138;
  }
  int LUA_Value139;
  LUA_StatusTypeDef LUA_Status140 = LUA_PRIVATE_OADLIB_Checkload(&LUA_Value139, L, LUA_Value137 == 0, filename);
  if (LUA_Status140 != 0)
  {
    return LUA_Status140;
  }
  *pResult = LUA_Value139;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Searcher_Croot(int *pResult, LUA_StateTypeDef *L)
{
  const char *filename;
  const char *LUA_Value141;
  LUA_StatusTypeDef LUA_Status142 = LUA_AUX_CheckLString(&LUA_Value141, L, 1, 0);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  const char *name = LUA_Value141;
  const char *p = strchr(name, '.');
  int stat;
  if (p == 0)
  {
    *pResult = 0;
    return 0;
  }
  const char *LUA_Value143;
  LUA_StatusTypeDef LUA_Status144 = LUA_PushLString(&LUA_Value143, L, name, (size_t) (p - name));
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  LUA_Value143;
  const char *LUA_Value145;
  LUA_StatusTypeDef LUA_Status146 = LUA_ToLString(&LUA_Value145, L, -1, 0);
  if (LUA_Status146 != 0)
  {
    return LUA_Status146;
  }
  const char *LUA_Value147;
  LUA_StatusTypeDef LUA_Status148 = LUA_PRIVATE_OADLIB_Findfile(&LUA_Value147, L, LUA_Value145, "cpath", "/");
  if (LUA_Status148 != 0)
  {
    return LUA_Status148;
  }
  filename = LUA_Value147;
  if (filename == 0)
  {
    *pResult = 1;
    return 0;
  }
  int LUA_Value149;
  LUA_StatusTypeDef LUA_Status150 = LUA_PRIVATE_OADLIB_Loadfunc(&LUA_Value149, L, filename, name);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  if ((stat = LUA_Value149) != 0)
  {
    {
      if (stat != 2)
      {
        int LUA_Value151;
        LUA_StatusTypeDef LUA_Status152 = LUA_PRIVATE_OADLIB_Checkload(&LUA_Value151, L, 0, filename);
        if (LUA_Status152 != 0)
        {
          return LUA_Status152;
        }
        *pResult = LUA_Value151;
        return 0;
      }
      else
      {
        {
          const char *LUA_Value153;
          LUA_StatusTypeDef LUA_Status154 = LUA_PushFstring(&LUA_Value153, L, "no module '%s' in file '%s'", name, filename);
          if (LUA_Status154 != 0)
          {
            return LUA_Status154;
          }
          LUA_Value153;
          *pResult = 1;
          return 0;
        }
      }
    }
  }
  const char *LUA_Value155;
  LUA_StatusTypeDef LUA_Status156 = LUA_PushString(&LUA_Value155, L, filename);
  if (LUA_Status156 != 0)
  {
    return LUA_Status156;
  }
  LUA_Value155;
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Searcher_preload(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value157;
  LUA_StatusTypeDef LUA_Status158 = LUA_AUX_CheckLString(&LUA_Value157, L, 1, 0);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  const char *name = LUA_Value157;
  int LUA_Value159;
  LUA_StatusTypeDef LUA_Status160 = LUA_GetField(&LUA_Value159, L, -((2147483647 / 2) + 1000), "_PRELOAD");
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  LUA_Value159;
  int LUA_Value161;
  LUA_StatusTypeDef LUA_Status162 = LUA_GetField(&LUA_Value161, L, -1, name);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  if (LUA_Value161 == 0)
  {
    {
      const char *LUA_Value163;
      LUA_StatusTypeDef LUA_Status164 = LUA_PushFstring(&LUA_Value163, L, "no field package.preload['%s']", name);
      if (LUA_Status164 != 0)
      {
        return LUA_Status164;
      }
      LUA_Value163;
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      const char *LUA_Value165;
      LUA_StatusTypeDef LUA_Status166 = LUA_PushString(&LUA_Value165, L, ":preload:");
      if (LUA_Status166 != 0)
      {
        return LUA_Status166;
      }
      LUA_Value165;
      *pResult = 2;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Findloader(LUA_StateTypeDef *L, const char *name)
{
  int i;
  LUA_AuxBufferTypeDef msg;
  int LUA_Value167;
  LUA_StatusTypeDef LUA_Status168 = LUA_GetField(&LUA_Value167, L, (-((2147483647 / 2) + 1000)) - 1, "searchers");
  if (LUA_Status168 != 0)
  {
    return LUA_Status168;
  }
  if (__builtin_expect((LUA_Value167 != 5) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status169 = LUA_AUX_Error(L, "'package.searchers' must be a table");
    if (LUA_Status169 != 0)
    {
      return LUA_Status169;
    }
  }
  LUA_StatusTypeDef LUA_Status170 = LUA_AUX_BuffInit(L, &msg);
  if (LUA_Status170 != 0)
  {
    return LUA_Status170;
  }
  LUA_StatusTypeDef LUA_Status171 = LUA_AUX_AddString(&msg, "\n\t");
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  {
    i = 1;
    while (1)
    {
      if (!1)
        break;
      {
        int LUA_Value173;
        LUA_StatusTypeDef LUA_Status174 = LUA_RawGetI(&LUA_Value173, L, 3, i);
        if (LUA_Status174 != 0)
        {
          return LUA_Status174;
        }
        if (__builtin_expect((LUA_Value173 == 0) != 0, 0))
        {
          {
            LUA_StatusTypeDef LUA_Status175 = LUA_SetTop(L, (-1) - 1);
            if (LUA_Status175 != 0)
            {
              return LUA_Status175;
            }
            (&msg)->n -= 2;
            LUA_StatusTypeDef LUA_Status176 = LUA_AUX_PushResult(&msg);
            if (LUA_Status176 != 0)
            {
              return LUA_Status176;
            }
            const char *LUA_Value177;
            LUA_StatusTypeDef LUA_Status178 = LUA_ToLString(&LUA_Value177, L, -1, 0);
            if (LUA_Status178 != 0)
            {
              return LUA_Status178;
            }
            LUA_StatusTypeDef LUA_Status179 = LUA_AUX_Error(L, "module '%s' not found:%s", name, LUA_Value177);
            if (LUA_Status179 != 0)
            {
              return LUA_Status179;
            }
          }
        }
        const char *LUA_Value180;
        LUA_StatusTypeDef LUA_Status181 = LUA_PushString(&LUA_Value180, L, name);
        if (LUA_Status181 != 0)
        {
          return LUA_Status181;
        }
        LUA_Value180;
        LUA_StatusTypeDef LUA_Status182 = LUA_CallK(L, 1, 2, 0, 0);
        if (LUA_Status182 != 0)
        {
          return LUA_Status182;
        }
        int LUA_Value183;
        LUA_StatusTypeDef LUA_Status184 = LUA_Type(&LUA_Value183, L, -2);
        if (LUA_Status184 != 0)
        {
          return LUA_Status184;
        }
        if (LUA_Value183 == 6)
        {
          return 0;
        }
        else
        {
          int LUA_Value185;
          LUA_StatusTypeDef LUA_Status186 = LUA_IsString(&LUA_Value185, L, -2);
          if (LUA_Status186 != 0)
          {
            return LUA_Status186;
          }
          if (LUA_Value185)
          {
            {
              LUA_StatusTypeDef LUA_Status187 = LUA_SetTop(L, (-1) - 1);
              if (LUA_Status187 != 0)
              {
                return LUA_Status187;
              }
              LUA_StatusTypeDef LUA_Status188 = LUA_AUX_AddValue(&msg);
              if (LUA_Status188 != 0)
              {
                return LUA_Status188;
              }
              LUA_StatusTypeDef LUA_Status189 = LUA_AUX_AddString(&msg, "\n\t");
              if (LUA_Status189 != 0)
              {
                return LUA_Status189;
              }
            }
          }
          else
          {
            LUA_StatusTypeDef LUA_Status190 = LUA_SetTop(L, (-2) - 1);
            if (LUA_Status190 != 0)
            {
              return LUA_Status190;
            }
          }
        }
      }
      LUA_Continue172:
      {
        i++;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Ll_require(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value191;
  LUA_StatusTypeDef LUA_Status192 = LUA_AUX_CheckLString(&LUA_Value191, L, 1, 0);
  if (LUA_Status192 != 0)
  {
    return LUA_Status192;
  }
  const char *name = LUA_Value191;
  LUA_StatusTypeDef LUA_Status193 = LUA_SetTop(L, 1);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  int LUA_Value194;
  LUA_StatusTypeDef LUA_Status195 = LUA_GetField(&LUA_Value194, L, -((2147483647 / 2) + 1000), "_LOADED");
  if (LUA_Status195 != 0)
  {
    return LUA_Status195;
  }
  LUA_Value194;
  int LUA_Value196;
  LUA_StatusTypeDef LUA_Status197 = LUA_GetField(&LUA_Value196, L, 2, name);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  LUA_Value196;
  int LUA_Value198;
  LUA_StatusTypeDef LUA_Status199 = LUA_ToBoolean(&LUA_Value198, L, -1);
  if (LUA_Status199 != 0)
  {
    return LUA_Status199;
  }
  if (LUA_Value198)
  {
    *pResult = 1;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status200 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status200 != 0)
  {
    return LUA_Status200;
  }
  LUA_StatusTypeDef LUA_Status201 = LUA_PRIVATE_OADLIB_Findloader(L, name);
  if (LUA_Status201 != 0)
  {
    return LUA_Status201;
  }
  LUA_StatusTypeDef LUA_Status202 = LUA_Rotate(L, -2, 1);
  if (LUA_Status202 != 0)
  {
    return LUA_Status202;
  }
  LUA_StatusTypeDef LUA_Status203 = LUA_PushValue(L, 1);
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  LUA_StatusTypeDef LUA_Status204 = LUA_PushValue(L, -3);
  if (LUA_Status204 != 0)
  {
    return LUA_Status204;
  }
  LUA_StatusTypeDef LUA_Status205 = LUA_CallK(L, 2, 1, 0, 0);
  if (LUA_Status205 != 0)
  {
    return LUA_Status205;
  }
  int LUA_Value206;
  LUA_StatusTypeDef LUA_Status207 = LUA_Type(&LUA_Value206, L, -1);
  if (LUA_Status207 != 0)
  {
    return LUA_Status207;
  }
  if (!(LUA_Value206 == 0))
  {
    LUA_StatusTypeDef LUA_Status208 = LUA_SetField(L, 2, name);
    if (LUA_Status208 != 0)
    {
      return LUA_Status208;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status209 = LUA_SetTop(L, (-1) - 1);
    if (LUA_Status209 != 0)
    {
      return LUA_Status209;
    }
  }
  int LUA_Value210;
  LUA_StatusTypeDef LUA_Status211 = LUA_GetField(&LUA_Value210, L, 2, name);
  if (LUA_Status211 != 0)
  {
    return LUA_Status211;
  }
  if (LUA_Value210 == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status212 = LUA_PushBoolean(L, 1);
      if (LUA_Status212 != 0)
      {
        return LUA_Status212;
      }
      LUA_StatusTypeDef LUA_Status213 = LUA_Copy(L, -1, -2);
      if (LUA_Status213 != 0)
      {
        return LUA_Status213;
      }
      LUA_StatusTypeDef LUA_Status214 = LUA_SetField(L, 2, name);
      if (LUA_Status214 != 0)
      {
        return LUA_Status214;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status215 = LUA_Rotate(L, -2, 1);
  if (LUA_Status215 != 0)
  {
    return LUA_Status215;
  }
  *pResult = 2;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef pk_funcs[] = {{"loadlib", LUA_PRIVATE_OADLIB_Ll_loadlib}, {"searchpath", LUA_PRIVATE_OADLIB_Ll_searchpath}, {"preload", 0}, {"cpath", 0}, {"path", 0}, {"searchers", 0}, {"loaded", 0}, {0, 0}};
static const LUA_AuxRegTypeDef ll_funcs[] = {{"require", LUA_PRIVATE_OADLIB_Ll_require}, {0, 0}};
static LUA_StatusTypeDef LUA_PRIVATE_OADLIB_Createsearcherstable(LUA_StateTypeDef *L)
{
  static const LUA_CFunctionTypeDef searchers[] = {LUA_PRIVATE_OADLIB_Searcher_preload, LUA_PRIVATE_OADLIB_Searcher_Lua, LUA_PRIVATE_OADLIB_Searcher_C, LUA_PRIVATE_OADLIB_Searcher_Croot, 0};
  int i;
  LUA_StatusTypeDef LUA_Status216 = LUA_CreateTable(L, ((sizeof(searchers)) / (sizeof(searchers[0]))) - 1, 0);
  if (LUA_Status216 != 0)
  {
    return LUA_Status216;
  }
  {
    i = 0;
    while (1)
    {
      if (!(searchers[i] != 0))
        break;
      {
        LUA_StatusTypeDef LUA_Status218 = LUA_PushValue(L, -2);
        if (LUA_Status218 != 0)
        {
          return LUA_Status218;
        }
        LUA_StatusTypeDef LUA_Status219 = LUA_PushCClosure(L, searchers[i], 1);
        if (LUA_Status219 != 0)
        {
          return LUA_Status219;
        }
        LUA_StatusTypeDef LUA_Status220 = LUA_RawSetI(L, -2, i + 1);
        if (LUA_Status220 != 0)
        {
          return LUA_Status220;
        }
      }
      LUA_Continue217:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status221 = LUA_SetField(L, -2, "searchers");
  if (LUA_Status221 != 0)
  {
    return LUA_Status221;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_LIB_OpenPackage(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value222;
  LUA_StatusTypeDef LUA_Status223 = LUA_AUX_GetSubTable(&LUA_Value222, L, -((2147483647 / 2) + 1000), CLIBS);
  if (LUA_Status223 != 0)
  {
    return LUA_Status223;
  }
  LUA_Value222;
  LUA_StatusTypeDef LUA_Status224 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status224 != 0)
  {
    return LUA_Status224;
  }
  LUA_StatusTypeDef LUA_Status225 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status225 != 0)
  {
    return LUA_Status225;
  }
  0;
  LUA_StatusTypeDef LUA_Status226 = LUA_CreateTable(L, 0, ((sizeof(pk_funcs)) / (sizeof(pk_funcs[0]))) - 1);
  if (LUA_Status226 != 0)
  {
    return LUA_Status226;
  }
  0;
  LUA_StatusTypeDef LUA_Status227 = LUA_AUX_SetFunctions(L, pk_funcs, 0);
  if (LUA_Status227 != 0)
  {
    return LUA_Status227;
  }
  LUA_StatusTypeDef LUA_Status228 = LUA_PRIVATE_OADLIB_Createsearcherstable(L);
  if (LUA_Status228 != 0)
  {
    return LUA_Status228;
  }
  LUA_StatusTypeDef LUA_Status229 = LUA_PRIVATE_OADLIB_Setpath(L, "path", "LUA_PATH", "/usr/local/share/lua/5.5/?.lua;/usr/local/share/lua/5.5/?/init.lua;/usr/local/lib/lua/5.5/?.lua;/usr/local/lib/lua/5.5/?/init.lua;./?.lua;./?/init.lua");
  if (LUA_Status229 != 0)
  {
    return LUA_Status229;
  }
  LUA_StatusTypeDef LUA_Status230 = LUA_PRIVATE_OADLIB_Setpath(L, "cpath", "LUA_CPATH", "/usr/local/lib/lua/5.5/?.so;/usr/local/lib/lua/5.5/loadall.so;./?.so");
  if (LUA_Status230 != 0)
  {
    return LUA_Status230;
  }
  const char *LUA_Value231;
  LUA_StatusTypeDef LUA_Status232 = LUA_PushString(&LUA_Value231, L, "/\n;\n?\n!\n-\n");
  if (LUA_Status232 != 0)
  {
    return LUA_Status232;
  }
  LUA_Value231;
  LUA_StatusTypeDef LUA_Status233 = LUA_SetField(L, -2, "config");
  if (LUA_Status233 != 0)
  {
    return LUA_Status233;
  }
  int LUA_Value234;
  LUA_StatusTypeDef LUA_Status235 = LUA_AUX_GetSubTable(&LUA_Value234, L, -((2147483647 / 2) + 1000), "_LOADED");
  if (LUA_Status235 != 0)
  {
    return LUA_Status235;
  }
  LUA_Value234;
  LUA_StatusTypeDef LUA_Status236 = LUA_SetField(L, -2, "loaded");
  if (LUA_Status236 != 0)
  {
    return LUA_Status236;
  }
  int LUA_Value237;
  LUA_StatusTypeDef LUA_Status238 = LUA_AUX_GetSubTable(&LUA_Value237, L, -((2147483647 / 2) + 1000), "_PRELOAD");
  if (LUA_Status238 != 0)
  {
    return LUA_Status238;
  }
  LUA_Value237;
  LUA_StatusTypeDef LUA_Status239 = LUA_SetField(L, -2, "preload");
  if (LUA_Status239 != 0)
  {
    return LUA_Status239;
  }
  int LUA_Value240;
  LUA_StatusTypeDef LUA_Status241 = LUA_RawGetI(&LUA_Value240, L, -((2147483647 / 2) + 1000), 2);
  if (LUA_Status241 != 0)
  {
    return LUA_Status241;
  }
  (void) LUA_Value240;
  LUA_StatusTypeDef LUA_Status242 = LUA_PushValue(L, -2);
  if (LUA_Status242 != 0)
  {
    return LUA_Status242;
  }
  LUA_StatusTypeDef LUA_Status243 = LUA_AUX_SetFunctions(L, ll_funcs, 1);
  if (LUA_Status243 != 0)
  {
    return LUA_Status243;
  }
  LUA_StatusTypeDef LUA_Status244 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status244 != 0)
  {
    return LUA_Status244;
  }
  *pResult = 1;
  return 0;
  return 0;
}

