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
static int LUA_PRIVATE_IOLIB_L_checkmode(const char *mode)
{
  int LUA_Value2 = !(!(((*mode) != '\0') && (strchr("rwa", *(mode++)) != 0)));
  if (LUA_Value2)
  {
    int LUA_Value1 = !(!((*mode) != '+'));
    if (!LUA_Value1)
    {
      (void) (++mode);
      LUA_Value1 = !(!1);
    }
    LUA_Value2 = !(!LUA_Value1);
  }
  return LUA_Value2 && (strspn(mode, "b") == strlen(mode));
}


typedef LUA_AuxStreamTypeDef LUA_LStreamTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_type(int *pResult, LUA_StateTypeDef *L)
{
  LUA_LStreamTypeDef *p;
  LUA_StatusTypeDef LUA_Status3 = LUA_AUX_CheckAny(L, 1);
  if (LUA_Status3 != 0)
  {
    return LUA_Status3;
  }
  void *LUA_Value4;
  LUA_StatusTypeDef LUA_Status5 = LUA_AUX_TestUdata(&LUA_Value4, L, 1, "FILE*");
  if (LUA_Status5 != 0)
  {
    return LUA_Status5;
  }
  p = (LUA_LStreamTypeDef *) LUA_Value4;
  if (p == 0)
  {
    LUA_StatusTypeDef LUA_Status6 = LUA_PushNil(L);
    if (LUA_Status6 != 0)
    {
      return LUA_Status6;
    }
  }
  else
  {
    if (p->closef == 0)
    {
      const char *LUA_Value7;
      LUA_StatusTypeDef LUA_Status8 = LUA_PushString(&LUA_Value7, L, "closed file");
      if (LUA_Status8 != 0)
      {
        return LUA_Status8;
      }
      LUA_Value7;
    }
    else
    {
      const char *LUA_Value9;
      LUA_StatusTypeDef LUA_Status10 = LUA_PushString(&LUA_Value9, L, "file");
      if (LUA_Status10 != 0)
      {
        return LUA_Status10;
      }
      LUA_Value9;
    }
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_tostring(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value11;
  LUA_StatusTypeDef LUA_Status12 = LUA_AUX_CheckUdata(&LUA_Value11, L, 1, "FILE*");
  if (LUA_Status12 != 0)
  {
    return LUA_Status12;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value11;
  if (p->closef == 0)
  {
    const char *LUA_Value13;
    LUA_StatusTypeDef LUA_Status14 = LUA_PushString(&LUA_Value13, L, "file (closed)");
    if (LUA_Status14 != 0)
    {
      return LUA_Status14;
    }
    LUA_Value13;
  }
  else
  {
    const char *LUA_Value15;
    LUA_StatusTypeDef LUA_Status16 = LUA_PushFstring(&LUA_Value15, L, "file (%p)", p->f);
    if (LUA_Status16 != 0)
    {
      return LUA_Status16;
    }
    LUA_Value15;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Tofile(FILE **pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value17;
  LUA_StatusTypeDef LUA_Status18 = LUA_AUX_CheckUdata(&LUA_Value17, L, 1, "FILE*");
  if (LUA_Status18 != 0)
  {
    return LUA_Status18;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value17;
  if (__builtin_expect((p->closef == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status19 = LUA_AUX_Error(L, "attempt to use a closed file");
    if (LUA_Status19 != 0)
    {
      return LUA_Status19;
    }
  }
  (void) 0;
  *pResult = p->f;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Newprefile(LUA_LStreamTypeDef **pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value20;
  LUA_StatusTypeDef LUA_Status21 = LUA_NewUserdataUV(&LUA_Value20, L, sizeof(LUA_LStreamTypeDef), 0);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value20;
  p->closef = 0;
  LUA_StatusTypeDef LUA_Status22 = LUA_AUX_SetMetatable(L, "FILE*");
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  *pResult = p;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Aux_close(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_AUX_CheckUdata(&LUA_Value23, L, 1, "FILE*");
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value23;
  volatile LUA_CFunctionTypeDef cf = p->closef;
  p->closef = 0;
  unsigned int LUA_Dispatch25 = L->VMDispatchEnabled;
  L->VMDispatchEnabled = 0;
  int LUA_Value26;
  LUA_StatusTypeDef LUA_Status27 = (*cf)(&LUA_Value26, L);
  L->VMDispatchEnabled = LUA_Dispatch25;
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  *pResult = LUA_Value26;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_close(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value28;
  LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value28, L);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  LUA_Value28;
  int LUA_Value30;
  LUA_StatusTypeDef LUA_Status31 = LUA_PRIVATE_IOLIB_Aux_close(&LUA_Value30, L);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  *pResult = LUA_Value30;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_close(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value32;
  LUA_StatusTypeDef LUA_Status33 = LUA_Type(&LUA_Value32, L, 1);
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  if (LUA_Value32 == (-1))
  {
    int LUA_Value34;
    LUA_StatusTypeDef LUA_Status35 = LUA_GetField(&LUA_Value34, L, -((2147483647 / 2) + 1000), "_IO_output");
    if (LUA_Status35 != 0)
    {
      return LUA_Status35;
    }
    LUA_Value34;
  }
  int LUA_Value36;
  LUA_StatusTypeDef LUA_Status37 = LUA_PRIVATE_IOLIB_F_close(&LUA_Value36, L);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  *pResult = LUA_Value36;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_gc(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_AUX_CheckUdata(&LUA_Value38, L, 1, "FILE*");
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value38;
  if ((!(p->closef == 0)) && (p->f != 0))
  {
    int LUA_Value40;
    LUA_StatusTypeDef LUA_Status41 = LUA_PRIVATE_IOLIB_Aux_close(&LUA_Value40, L);
    if (LUA_Status41 != 0)
    {
      return LUA_Status41;
    }
    LUA_Value40;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_fclose(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value42;
  LUA_StatusTypeDef LUA_Status43 = LUA_AUX_CheckUdata(&LUA_Value42, L, 1, "FILE*");
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value42;
  errno = 0;
  int LUA_Value44;
  LUA_StatusTypeDef LUA_Status45 = LUA_AUX_FileResult(&LUA_Value44, L, fclose(p->f) == 0, 0);
  if (LUA_Status45 != 0)
  {
    return LUA_Status45;
  }
  *pResult = LUA_Value44;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Newfile(LUA_LStreamTypeDef **pResult, LUA_StateTypeDef *L)
{
  LUA_LStreamTypeDef *LUA_Value46;
  LUA_StatusTypeDef LUA_Status47 = LUA_PRIVATE_IOLIB_Newprefile(&LUA_Value46, L);
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  LUA_LStreamTypeDef *p = LUA_Value46;
  p->f = 0;
  p->closef = &LUA_PRIVATE_IOLIB_Io_fclose;
  *pResult = p;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Opencheck(LUA_StateTypeDef *L, const char *fname, const char *mode)
{
  LUA_LStreamTypeDef *LUA_Value48;
  LUA_StatusTypeDef LUA_Status49 = LUA_PRIVATE_IOLIB_Newfile(&LUA_Value48, L);
  if (LUA_Status49 != 0)
  {
    return LUA_Status49;
  }
  LUA_LStreamTypeDef *p = LUA_Value48;
  p->f = fopen(fname, mode);
  if (__builtin_expect((p->f == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status50 = LUA_AUX_Error(L, "cannot open file '%s' (%s)", fname, strerror(errno));
    if (LUA_Status50 != 0)
    {
      return LUA_Status50;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_open(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value51;
  LUA_StatusTypeDef LUA_Status52 = LUA_AUX_CheckLString(&LUA_Value51, L, 1, 0);
  if (LUA_Status52 != 0)
  {
    return LUA_Status52;
  }
  const char *filename = LUA_Value51;
  const char *LUA_Value53;
  LUA_StatusTypeDef LUA_Status54 = LUA_AUX_OptLString(&LUA_Value53, L, 2, "r", 0);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  const char *mode = LUA_Value53;
  LUA_LStreamTypeDef *LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_PRIVATE_IOLIB_Newfile(&LUA_Value55, L);
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  LUA_LStreamTypeDef *p = LUA_Value55;
  const char *md = mode;
  int LUA_Value58 = !(!__builtin_expect(LUA_PRIVATE_IOLIB_L_checkmode(md) != 0, 1));
  if (!LUA_Value58)
  {
    LUA_StatusTypeDef LUA_Status57 = LUA_AUX_ArgError(L, 2, "invalid mode");
    if (LUA_Status57 != 0)
    {
      return LUA_Status57;
    }
    LUA_Value58 = !(!0);
  }
  (void) LUA_Value58;
  errno = 0;
  p->f = fopen(filename, mode);
  int LUA_Value61;
  if (p->f == 0)
  {
    int LUA_Value59;
    LUA_StatusTypeDef LUA_Status60 = LUA_AUX_FileResult(&LUA_Value59, L, 0, filename);
    if (LUA_Status60 != 0)
    {
      return LUA_Status60;
    }
    LUA_Value61 = LUA_Value59;
  }
  else
  {
    LUA_Value61 = 1;
  }
  *pResult = LUA_Value61;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_pclose(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value62;
  LUA_StatusTypeDef LUA_Status63 = LUA_AUX_CheckUdata(&LUA_Value62, L, 1, "FILE*");
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value62;
  errno = 0;
  (void) L;
  (void) p->f;
  int LUA_Value64;
  LUA_StatusTypeDef LUA_Status65 = LUA_AUX_ExecResult(&LUA_Value64, L, -1);
  if (LUA_Status65 != 0)
  {
    return LUA_Status65;
  }
  *pResult = LUA_Value64;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_popen(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value66;
  LUA_StatusTypeDef LUA_Status67 = LUA_AUX_CheckLString(&LUA_Value66, L, 1, 0);
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  const char *filename = LUA_Value66;
  const char *LUA_Value68;
  LUA_StatusTypeDef LUA_Status69 = LUA_AUX_OptLString(&LUA_Value68, L, 2, "r", 0);
  if (LUA_Status69 != 0)
  {
    return LUA_Status69;
  }
  const char *mode = LUA_Value68;
  LUA_LStreamTypeDef *LUA_Value70;
  LUA_StatusTypeDef LUA_Status71 = LUA_PRIVATE_IOLIB_Newprefile(&LUA_Value70, L);
  if (LUA_Status71 != 0)
  {
    return LUA_Status71;
  }
  LUA_LStreamTypeDef *p = LUA_Value70;
  int LUA_Value73 = !(!__builtin_expect((((mode[0] == 'r') || (mode[0] == 'w')) && (mode[1] == '\0')) != 0, 1));
  if (!LUA_Value73)
  {
    LUA_StatusTypeDef LUA_Status72 = LUA_AUX_ArgError(L, 2, "invalid mode");
    if (LUA_Status72 != 0)
    {
      return LUA_Status72;
    }
    LUA_Value73 = !(!0);
  }
  (void) LUA_Value73;
  errno = 0;
  (void) filename;
  (void) mode;
  LUA_StatusTypeDef LUA_Status74 = LUA_AUX_Error(L, "'popen' not supported");
  if (LUA_Status74 != 0)
  {
    return LUA_Status74;
  }
  0;
  p->f = (FILE *) 0;
  p->closef = &LUA_PRIVATE_IOLIB_Io_pclose;
  int LUA_Value77;
  if (p->f == 0)
  {
    int LUA_Value75;
    LUA_StatusTypeDef LUA_Status76 = LUA_AUX_FileResult(&LUA_Value75, L, 0, filename);
    if (LUA_Status76 != 0)
    {
      return LUA_Status76;
    }
    LUA_Value77 = LUA_Value75;
  }
  else
  {
    LUA_Value77 = 1;
  }
  *pResult = LUA_Value77;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_tmpfile(int *pResult, LUA_StateTypeDef *L)
{
  LUA_LStreamTypeDef *LUA_Value78;
  LUA_StatusTypeDef LUA_Status79 = LUA_PRIVATE_IOLIB_Newfile(&LUA_Value78, L);
  if (LUA_Status79 != 0)
  {
    return LUA_Status79;
  }
  LUA_LStreamTypeDef *p = LUA_Value78;
  errno = 0;
  p->f = tmpfile();
  int LUA_Value82;
  if (p->f == 0)
  {
    int LUA_Value80;
    LUA_StatusTypeDef LUA_Status81 = LUA_AUX_FileResult(&LUA_Value80, L, 0, 0);
    if (LUA_Status81 != 0)
    {
      return LUA_Status81;
    }
    LUA_Value82 = LUA_Value80;
  }
  else
  {
    LUA_Value82 = 1;
  }
  *pResult = LUA_Value82;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Getiofile(FILE **pResult, LUA_StateTypeDef *L, const char *findex)
{
  LUA_LStreamTypeDef *p;
  int LUA_Value83;
  LUA_StatusTypeDef LUA_Status84 = LUA_GetField(&LUA_Value83, L, -((2147483647 / 2) + 1000), findex);
  if (LUA_Status84 != 0)
  {
    return LUA_Status84;
  }
  LUA_Value83;
  void *LUA_Value85;
  LUA_StatusTypeDef LUA_Status86 = LUA_ToUserdata(&LUA_Value85, L, -1);
  if (LUA_Status86 != 0)
  {
    return LUA_Status86;
  }
  p = (LUA_LStreamTypeDef *) LUA_Value85;
  if (__builtin_expect((p->closef == 0) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status87 = LUA_AUX_Error(L, "default %s file is closed", findex + (((sizeof("_IO_")) / (sizeof(char))) - 1));
    if (LUA_Status87 != 0)
    {
      return LUA_Status87;
    }
  }
  *pResult = p->f;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_G_iofile(int *pResult, LUA_StateTypeDef *L, const char *f, const char *mode)
{
  int LUA_Value88;
  LUA_StatusTypeDef LUA_Status89 = LUA_Type(&LUA_Value88, L, 1);
  if (LUA_Status89 != 0)
  {
    return LUA_Status89;
  }
  if (!(LUA_Value88 <= 0))
  {
    {
      const char *LUA_Value90;
      LUA_StatusTypeDef LUA_Status91 = LUA_ToLString(&LUA_Value90, L, 1, 0);
      if (LUA_Status91 != 0)
      {
        return LUA_Status91;
      }
      const char *filename = LUA_Value90;
      if (filename)
      {
        LUA_StatusTypeDef LUA_Status92 = LUA_PRIVATE_IOLIB_Opencheck(L, filename, mode);
        if (LUA_Status92 != 0)
        {
          return LUA_Status92;
        }
      }
      else
      {
        {
          FILE *LUA_Value93;
          LUA_StatusTypeDef LUA_Status94 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value93, L);
          if (LUA_Status94 != 0)
          {
            return LUA_Status94;
          }
          LUA_Value93;
          LUA_StatusTypeDef LUA_Status95 = LUA_PushValue(L, 1);
          if (LUA_Status95 != 0)
          {
            return LUA_Status95;
          }
        }
      }
      LUA_StatusTypeDef LUA_Status96 = LUA_SetField(L, -((2147483647 / 2) + 1000), f);
      if (LUA_Status96 != 0)
      {
        return LUA_Status96;
      }
    }
  }
  int LUA_Value97;
  LUA_StatusTypeDef LUA_Status98 = LUA_GetField(&LUA_Value97, L, -((2147483647 / 2) + 1000), f);
  if (LUA_Status98 != 0)
  {
    return LUA_Status98;
  }
  LUA_Value97;
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_input(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value99;
  LUA_StatusTypeDef LUA_Status100 = LUA_PRIVATE_IOLIB_G_iofile(&LUA_Value99, L, "_IO_input", "r");
  if (LUA_Status100 != 0)
  {
    return LUA_Status100;
  }
  *pResult = LUA_Value99;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_output(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value101;
  LUA_StatusTypeDef LUA_Status102 = LUA_PRIVATE_IOLIB_G_iofile(&LUA_Value101, L, "_IO_output", "w");
  if (LUA_Status102 != 0)
  {
    return LUA_Status102;
  }
  *pResult = LUA_Value101;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_readline(int *pResult, LUA_StateTypeDef *L);
static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Aux_lines(LUA_StateTypeDef *L, int toclose)
{
  int LUA_Value103;
  LUA_StatusTypeDef LUA_Status104 = LUA_GetTop(&LUA_Value103, L);
  if (LUA_Status104 != 0)
  {
    return LUA_Status104;
  }
  int n = LUA_Value103 - 1;
  int LUA_Value106 = !(!__builtin_expect((n <= 250) != 0, 1));
  if (!LUA_Value106)
  {
    LUA_StatusTypeDef LUA_Status105 = LUA_AUX_ArgError(L, 250 + 2, "too many arguments");
    if (LUA_Status105 != 0)
    {
      return LUA_Status105;
    }
    LUA_Value106 = !(!0);
  }
  (void) LUA_Value106;
  LUA_StatusTypeDef LUA_Status107 = LUA_PushValue(L, 1);
  if (LUA_Status107 != 0)
  {
    return LUA_Status107;
  }
  LUA_StatusTypeDef LUA_Status108 = LUA_PushInteger(L, n);
  if (LUA_Status108 != 0)
  {
    return LUA_Status108;
  }
  LUA_StatusTypeDef LUA_Status109 = LUA_PushBoolean(L, toclose);
  if (LUA_Status109 != 0)
  {
    return LUA_Status109;
  }
  LUA_StatusTypeDef LUA_Status110 = LUA_Rotate(L, 2, 3);
  if (LUA_Status110 != 0)
  {
    return LUA_Status110;
  }
  LUA_StatusTypeDef LUA_Status111 = LUA_PushCClosure(L, LUA_PRIVATE_IOLIB_Io_readline, 3 + n);
  if (LUA_Status111 != 0)
  {
    return LUA_Status111;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_lines(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value112;
  LUA_StatusTypeDef LUA_Status113 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value112, L);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  LUA_Value112;
  LUA_StatusTypeDef LUA_Status114 = LUA_PRIVATE_IOLIB_Aux_lines(L, 0);
  if (LUA_Status114 != 0)
  {
    return LUA_Status114;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_lines(int *pResult, LUA_StateTypeDef *L)
{
  int toclose;
  int LUA_Value115;
  LUA_StatusTypeDef LUA_Status116 = LUA_Type(&LUA_Value115, L, 1);
  if (LUA_Status116 != 0)
  {
    return LUA_Status116;
  }
  if (LUA_Value115 == (-1))
  {
    LUA_StatusTypeDef LUA_Status117 = LUA_PushNil(L);
    if (LUA_Status117 != 0)
    {
      return LUA_Status117;
    }
  }
  int LUA_Value118;
  LUA_StatusTypeDef LUA_Status119 = LUA_Type(&LUA_Value118, L, 1);
  if (LUA_Status119 != 0)
  {
    return LUA_Status119;
  }
  if (LUA_Value118 == 0)
  {
    {
      int LUA_Value120;
      LUA_StatusTypeDef LUA_Status121 = LUA_GetField(&LUA_Value120, L, -((2147483647 / 2) + 1000), "_IO_input");
      if (LUA_Status121 != 0)
      {
        return LUA_Status121;
      }
      LUA_Value120;
      LUA_StatusTypeDef LUA_Status122 = LUA_Copy(L, -1, 1);
      if (LUA_Status122 != 0)
      {
        return LUA_Status122;
      }
      0;
      LUA_StatusTypeDef LUA_Status123 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status123 != 0)
      {
        return LUA_Status123;
      }
      FILE *LUA_Value124;
      LUA_StatusTypeDef LUA_Status125 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value124, L);
      if (LUA_Status125 != 0)
      {
        return LUA_Status125;
      }
      LUA_Value124;
      toclose = 0;
    }
  }
  else
  {
    {
      const char *LUA_Value126;
      LUA_StatusTypeDef LUA_Status127 = LUA_AUX_CheckLString(&LUA_Value126, L, 1, 0);
      if (LUA_Status127 != 0)
      {
        return LUA_Status127;
      }
      const char *filename = LUA_Value126;
      LUA_StatusTypeDef LUA_Status128 = LUA_PRIVATE_IOLIB_Opencheck(L, filename, "r");
      if (LUA_Status128 != 0)
      {
        return LUA_Status128;
      }
      LUA_StatusTypeDef LUA_Status129 = LUA_Copy(L, -1, 1);
      if (LUA_Status129 != 0)
      {
        return LUA_Status129;
      }
      0;
      LUA_StatusTypeDef LUA_Status130 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status130 != 0)
      {
        return LUA_Status130;
      }
      toclose = 1;
    }
  }
  LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_IOLIB_Aux_lines(L, toclose);
  if (LUA_Status131 != 0)
  {
    return LUA_Status131;
  }
  if (toclose)
  {
    {
      LUA_StatusTypeDef LUA_Status132 = LUA_PushNil(L);
      if (LUA_Status132 != 0)
      {
        return LUA_Status132;
      }
      LUA_StatusTypeDef LUA_Status133 = LUA_PushNil(L);
      if (LUA_Status133 != 0)
      {
        return LUA_Status133;
      }
      LUA_StatusTypeDef LUA_Status134 = LUA_PushValue(L, 1);
      if (LUA_Status134 != 0)
      {
        return LUA_Status134;
      }
      *pResult = 4;
      return 0;
    }
  }
  else
  {
    *pResult = 1;
    return 0;
  }
  return 0;
}


typedef struct 
{
  FILE *f;
  int c;
  int n;
  char buff[200 + 1];
} LUA_RNTypeDef;
static int LUA_PRIVATE_IOLIB_Nextc(LUA_RNTypeDef *rn)
{
  if (__builtin_expect((rn->n >= 200) != 0, 0))
  {
    {
      rn->buff[0] = '\0';
      return 0;
    }
  }
  else
  {
    {
      rn->buff[rn->n++] = (char) rn->c;
      rn->c = getc(rn->f);
      return 1;
    }
  }
}


static int LUA_PRIVATE_IOLIB_Test2(LUA_RNTypeDef *rn, const char *set)
{
  if ((rn->c == set[0]) || (rn->c == set[1]))
  {
    return LUA_PRIVATE_IOLIB_Nextc(rn);
  }
  else
  {
    return 0;
  }
}


static int LUA_PRIVATE_IOLIB_Readdigits(LUA_RNTypeDef *rn, int hex)
{
  int count = 0;
  {
    while (1)
    {
      if (!(((hex) ? (isxdigit(rn->c)) : (isdigit(rn->c))) && LUA_PRIVATE_IOLIB_Nextc(rn)))
        break;
      count++;
      LUA_Continue135:
      {
        ;
      }

    }

  }
  return count;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Read_number(int *pResult, LUA_StateTypeDef *L, FILE *f)
{
  LUA_RNTypeDef rn;
  int count = 0;
  int hex = 0;
  char decp[2];
  rn.f = f;
  rn.n = 0;
  decp[0] = localeconv()->decimal_point[0];
  decp[1] = '.';
  (void) 0;
  while (1)
  {
    {
      rn.c = getc(rn.f);
    }
    LUA_Continue136:
    {
      if (!isspace(rn.c))
        break;
    }

  }

  LUA_PRIVATE_IOLIB_Test2(&rn, "-+");
  if (LUA_PRIVATE_IOLIB_Test2(&rn, "00"))
  {
    {
      if (LUA_PRIVATE_IOLIB_Test2(&rn, "xX"))
      {
        hex = 1;
      }
      else
      {
        count = 1;
      }
    }
  }
  count += LUA_PRIVATE_IOLIB_Readdigits(&rn, hex);
  if (LUA_PRIVATE_IOLIB_Test2(&rn, decp))
  {
    count += LUA_PRIVATE_IOLIB_Readdigits(&rn, hex);
  }
  if ((count > 0) && LUA_PRIVATE_IOLIB_Test2(&rn, (hex) ? ("pP") : ("eE")))
  {
    {
      LUA_PRIVATE_IOLIB_Test2(&rn, "-+");
      LUA_PRIVATE_IOLIB_Readdigits(&rn, 0);
    }
  }
  ungetc(rn.c, rn.f);
  (void) 0;
  rn.buff[rn.n] = '\0';
  size_t LUA_Value137;
  LUA_StatusTypeDef LUA_Status138 = LUA_StringToNumber(&LUA_Value137, L, rn.buff);
  if (LUA_Status138 != 0)
  {
    return LUA_Status138;
  }
  if (__builtin_expect(LUA_Value137 != 0, 1))
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status139 = LUA_PushNil(L);
      if (LUA_Status139 != 0)
      {
        return LUA_Status139;
      }
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Test_eof(int *pResult, LUA_StateTypeDef *L, FILE *f)
{
  int c = getc(f);
  ungetc(c, f);
  const char *LUA_Value140;
  LUA_StatusTypeDef LUA_Status141 = LUA_PushString(&LUA_Value140, L, "");
  if (LUA_Status141 != 0)
  {
    return LUA_Status141;
  }
  LUA_Value140;
  *pResult = c != EOF;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Read_line(int *pResult, LUA_StateTypeDef *L, FILE *f, int chop)
{
  LUA_AuxBufferTypeDef b;
  int c;
  LUA_StatusTypeDef LUA_Status142 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  while (1)
  {
    {
      char *LUA_Value144;
      LUA_StatusTypeDef LUA_Status145 = LUA_AUX_PrepBuffSize(&LUA_Value144, &b, (int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))));
      if (LUA_Status145 != 0)
      {
        return LUA_Status145;
      }
      char *buff = LUA_Value144;
      unsigned i = 0;
      (void) 0;
      {
        while (1)
        {
          if (!(((i < ((int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))))) && ((c = getc(f)) != EOF)) && (c != '\n')))
            break;
          buff[i++] = (char) c;
          LUA_Continue146:
          {
            ;
          }

        }

      }
      (void) 0;
      (&b)->n += i;
    }
    LUA_Continue143:
    {
      if (!((c != EOF) && (c != '\n')))
        break;
    }

  }

  if ((!chop) && (c == '\n'))
  {
    int LUA_Value149 = !(!((&b)->n < (&b)->size));
    if (!LUA_Value149)
    {
      char *LUA_Value147;
      LUA_StatusTypeDef LUA_Status148 = LUA_AUX_PrepBuffSize(&LUA_Value147, &b, 1);
      if (LUA_Status148 != 0)
      {
        return LUA_Status148;
      }
      LUA_Value149 = !(!LUA_Value147);
    }
    (void) LUA_Value149;
    (&b)->b[(&b)->n++] = '\n';
  }
  LUA_StatusTypeDef LUA_Status150 = LUA_AUX_PushResult(&b);
  if (LUA_Status150 != 0)
  {
    return LUA_Status150;
  }
  int LUA_Value153 = !(!(c == '\n'));
  if (!LUA_Value153)
  {
    LUA_UnsignedTypeDef LUA_Value151;
    LUA_StatusTypeDef LUA_Status152 = LUA_Rawlen(&LUA_Value151, L, -1);
    if (LUA_Status152 != 0)
    {
      return LUA_Status152;
    }
    LUA_Value153 = !(!(LUA_Value151 > 0));
  }
  *pResult = LUA_Value153;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Read_all(LUA_StateTypeDef *L, FILE *f)
{
  size_t nr;
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status154 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status154 != 0)
  {
    return LUA_Status154;
  }
  while (1)
  {
    {
      char *LUA_Value156;
      LUA_StatusTypeDef LUA_Status157 = LUA_AUX_PrepBuffSize(&LUA_Value156, &b, (int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))));
      if (LUA_Status157 != 0)
      {
        return LUA_Status157;
      }
      char *p = LUA_Value156;
      nr = fread(p, sizeof(char), (int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))), f);
      (&b)->n += nr;
    }
    LUA_Continue155:
    {
      if (!(nr == ((int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))))))
        break;
    }

  }

  LUA_StatusTypeDef LUA_Status158 = LUA_AUX_PushResult(&b);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Read_chars(int *pResult, LUA_StateTypeDef *L, FILE *f, size_t n)
{
  size_t nr;
  char *p;
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status159 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status159 != 0)
  {
    return LUA_Status159;
  }
  char *LUA_Value160;
  LUA_StatusTypeDef LUA_Status161 = LUA_AUX_PrepBuffSize(&LUA_Value160, &b, n);
  if (LUA_Status161 != 0)
  {
    return LUA_Status161;
  }
  p = LUA_Value160;
  nr = fread(p, sizeof(char), n, f);
  (&b)->n += nr;
  LUA_StatusTypeDef LUA_Status162 = LUA_AUX_PushResult(&b);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  *pResult = nr > 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_G_read(int *pResult, LUA_StateTypeDef *L, FILE *f, int first)
{
  int LUA_Value163;
  LUA_StatusTypeDef LUA_Status164 = LUA_GetTop(&LUA_Value163, L);
  if (LUA_Status164 != 0)
  {
    return LUA_Status164;
  }
  int nargs = LUA_Value163 - 1;
  int n;
  int success;
  clearerr(f);
  errno = 0;
  if (nargs == 0)
  {
    {
      int LUA_Value165;
      LUA_StatusTypeDef LUA_Status166 = LUA_PRIVATE_IOLIB_Read_line(&LUA_Value165, L, f, 1);
      if (LUA_Status166 != 0)
      {
        return LUA_Status166;
      }
      success = LUA_Value165;
      n = first + 1;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status167 = LUA_AUX_CheckStack(L, nargs + 20, "too many arguments");
      if (LUA_Status167 != 0)
      {
        return LUA_Status167;
      }
      success = 1;
      {
        n = first;
        while (1)
        {
          if (!((nargs--) && success))
            break;
          {
            int LUA_Value169;
            LUA_StatusTypeDef LUA_Status170 = LUA_Type(&LUA_Value169, L, n);
            if (LUA_Status170 != 0)
            {
              return LUA_Status170;
            }
            if (LUA_Value169 == 3)
            {
              {
                LUA_IntegerTypeDef LUA_Value171;
                LUA_StatusTypeDef LUA_Status172 = LUA_AUX_CheckInteger(&LUA_Value171, L, n);
                if (LUA_Status172 != 0)
                {
                  return LUA_Status172;
                }
                size_t l = (size_t) LUA_Value171;
                int LUA_Value177;
                if (l == 0)
                {
                  int LUA_Value173;
                  LUA_StatusTypeDef LUA_Status174 = LUA_PRIVATE_IOLIB_Test_eof(&LUA_Value173, L, f);
                  if (LUA_Status174 != 0)
                  {
                    return LUA_Status174;
                  }
                  LUA_Value177 = LUA_Value173;
                }
                else
                {
                  int LUA_Value175;
                  LUA_StatusTypeDef LUA_Status176 = LUA_PRIVATE_IOLIB_Read_chars(&LUA_Value175, L, f, l);
                  if (LUA_Status176 != 0)
                  {
                    return LUA_Status176;
                  }
                  LUA_Value177 = LUA_Value175;
                }
                success = LUA_Value177;
              }
            }
            else
            {
              {
                const char *LUA_Value178;
                LUA_StatusTypeDef LUA_Status179 = LUA_AUX_CheckLString(&LUA_Value178, L, n, 0);
                if (LUA_Status179 != 0)
                {
                  return LUA_Status179;
                }
                const char *p = LUA_Value178;
                if ((*p) == '*')
                {
                  p++;
                }
                switch (*p)
                {
                  {
                    case 'n':
                      ;
                      int LUA_Value180;
                      LUA_StatusTypeDef LUA_Status181 = LUA_PRIVATE_IOLIB_Read_number(&LUA_Value180, L, f);
                      if (LUA_Status181 != 0)
                    {
                      return LUA_Status181;
                    }
                      success = LUA_Value180;
                      break;

                    case 'l':
                      ;
                      int LUA_Value182;
                      LUA_StatusTypeDef LUA_Status183 = LUA_PRIVATE_IOLIB_Read_line(&LUA_Value182, L, f, 1);
                      if (LUA_Status183 != 0)
                    {
                      return LUA_Status183;
                    }
                      success = LUA_Value182;
                      break;

                    case 'L':
                      ;
                      int LUA_Value184;
                      LUA_StatusTypeDef LUA_Status185 = LUA_PRIVATE_IOLIB_Read_line(&LUA_Value184, L, f, 0);
                      if (LUA_Status185 != 0)
                    {
                      return LUA_Status185;
                    }
                      success = LUA_Value184;
                      break;

                    case 'a':
                      ;
                      LUA_StatusTypeDef LUA_Status186 = LUA_PRIVATE_IOLIB_Read_all(L, f);
                      if (LUA_Status186 != 0)
                    {
                      return LUA_Status186;
                    }
                      success = 1;
                      break;

                    default:
                      ;
                      LUA_StatusTypeDef LUA_Status187 = LUA_AUX_ArgError(L, n, "invalid format");
                      if (LUA_Status187 != 0)
                    {
                      return LUA_Status187;
                    }
                      *pResult = 0;
                      return 0;

                  }
                }

              }
            }
          }
          LUA_Continue168:
          {
            n++;
          }

        }

      }
    }
  }
  if (ferror(f))
  {
    int LUA_Value188;
    LUA_StatusTypeDef LUA_Status189 = LUA_AUX_FileResult(&LUA_Value188, L, 0, 0);
    if (LUA_Status189 != 0)
    {
      return LUA_Status189;
    }
    *pResult = LUA_Value188;
    return 0;
  }
  if (!success)
  {
    {
      LUA_StatusTypeDef LUA_Status190 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status190 != 0)
      {
        return LUA_Status190;
      }
      LUA_StatusTypeDef LUA_Status191 = LUA_PushNil(L);
      if (LUA_Status191 != 0)
      {
        return LUA_Status191;
      }
    }
  }
  *pResult = n - first;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_read(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value192;
  LUA_StatusTypeDef LUA_Status193 = LUA_PRIVATE_IOLIB_Getiofile(&LUA_Value192, L, "_IO_input");
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  int LUA_Value194;
  LUA_StatusTypeDef LUA_Status195 = LUA_PRIVATE_IOLIB_G_read(&LUA_Value194, L, LUA_Value192, 1);
  if (LUA_Status195 != 0)
  {
    return LUA_Status195;
  }
  *pResult = LUA_Value194;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_read(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value196;
  LUA_StatusTypeDef LUA_Status197 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value196, L);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  int LUA_Value198;
  LUA_StatusTypeDef LUA_Status199 = LUA_PRIVATE_IOLIB_G_read(&LUA_Value198, L, LUA_Value196, 2);
  if (LUA_Status199 != 0)
  {
    return LUA_Status199;
  }
  *pResult = LUA_Value198;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_readline(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value200;
  LUA_StatusTypeDef LUA_Status201 = LUA_ToUserdata(&LUA_Value200, L, (-((2147483647 / 2) + 1000)) - 1);
  if (LUA_Status201 != 0)
  {
    return LUA_Status201;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value200;
  int i;
  LUA_IntegerTypeDef LUA_Value202;
  LUA_StatusTypeDef LUA_Status203 = LUA_ToIntegerX(&LUA_Value202, L, (-((2147483647 / 2) + 1000)) - 2, 0);
  if (LUA_Status203 != 0)
  {
    return LUA_Status203;
  }
  int n = (int) LUA_Value202;
  if (p->closef == 0)
  {
    LUA_StatusTypeDef LUA_Status204 = LUA_AUX_Error(L, "file is already closed");
    if (LUA_Status204 != 0)
    {
      return LUA_Status204;
    }
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status205 = LUA_SetTop(L, 1);
  if (LUA_Status205 != 0)
  {
    return LUA_Status205;
  }
  LUA_StatusTypeDef LUA_Status206 = LUA_AUX_CheckStack(L, n, "too many arguments");
  if (LUA_Status206 != 0)
  {
    return LUA_Status206;
  }
  {
    i = 1;
    while (1)
    {
      if (!(i <= n))
        break;
      LUA_StatusTypeDef LUA_Status208 = LUA_PushValue(L, (-((2147483647 / 2) + 1000)) - (3 + i));
      if (LUA_Status208 != 0)
      {
        return LUA_Status208;
      }
      LUA_Continue207:
      {
        i++;
      }

    }

  }
  int LUA_Value209;
  LUA_StatusTypeDef LUA_Status210 = LUA_PRIVATE_IOLIB_G_read(&LUA_Value209, L, p->f, 2);
  if (LUA_Status210 != 0)
  {
    return LUA_Status210;
  }
  n = LUA_Value209;
  (void) 0;
  int LUA_Value211;
  LUA_StatusTypeDef LUA_Status212 = LUA_ToBoolean(&LUA_Value211, L, -n);
  if (LUA_Status212 != 0)
  {
    return LUA_Status212;
  }
  if (LUA_Value211)
  {
    *pResult = n;
    return 0;
  }
  else
  {
    {
      if (n > 1)
      {
        {
          const char *LUA_Value213;
          LUA_StatusTypeDef LUA_Status214 = LUA_ToLString(&LUA_Value213, L, (-n) + 1, 0);
          if (LUA_Status214 != 0)
          {
            return LUA_Status214;
          }
          LUA_StatusTypeDef LUA_Status215 = LUA_AUX_Error(L, "%s", LUA_Value213);
          if (LUA_Status215 != 0)
          {
            return LUA_Status215;
          }
          *pResult = 0;
          return 0;
        }
      }
      int LUA_Value216;
      LUA_StatusTypeDef LUA_Status217 = LUA_ToBoolean(&LUA_Value216, L, (-((2147483647 / 2) + 1000)) - 3);
      if (LUA_Status217 != 0)
      {
        return LUA_Status217;
      }
      if (LUA_Value216)
      {
        {
          LUA_StatusTypeDef LUA_Status218 = LUA_SetTop(L, 0);
          if (LUA_Status218 != 0)
          {
            return LUA_Status218;
          }
          LUA_StatusTypeDef LUA_Status219 = LUA_PushValue(L, (-((2147483647 / 2) + 1000)) - 1);
          if (LUA_Status219 != 0)
          {
            return LUA_Status219;
          }
          int LUA_Value220;
          LUA_StatusTypeDef LUA_Status221 = LUA_PRIVATE_IOLIB_Aux_close(&LUA_Value220, L);
          if (LUA_Status221 != 0)
          {
            return LUA_Status221;
          }
          LUA_Value220;
        }
      }
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_G_write(int *pResult, LUA_StateTypeDef *L, FILE *f, int arg)
{
  int LUA_Value222;
  LUA_StatusTypeDef LUA_Status223 = LUA_GetTop(&LUA_Value222, L);
  if (LUA_Status223 != 0)
  {
    return LUA_Status223;
  }
  int nargs = LUA_Value222 - arg;
  size_t totalbytes = 0;
  errno = 0;
  {
    while (1)
    {
      if (!(nargs--))
        break;
      {
        char buff[64];
        const char *s;
        size_t numbytes;
        unsigned LUA_Value225;
        LUA_StatusTypeDef LUA_Status226 = LUA_NumberToCstring(&LUA_Value225, L, arg, buff);
        if (LUA_Status226 != 0)
        {
          return LUA_Status226;
        }
        size_t len = LUA_Value225;
        if (len > 0)
        {
          {
            s = buff;
            len--;
          }
        }
        else
        {
          const char *LUA_Value227;
          LUA_StatusTypeDef LUA_Status228 = LUA_AUX_CheckLString(&LUA_Value227, L, arg, &len);
          if (LUA_Status228 != 0)
          {
            return LUA_Status228;
          }
          s = LUA_Value227;
        }
        numbytes = fwrite(s, sizeof(char), len, f);
        totalbytes += numbytes;
        if (numbytes < len)
        {
          {
            int LUA_Value229;
            LUA_StatusTypeDef LUA_Status230 = LUA_AUX_FileResult(&LUA_Value229, L, 0, 0);
            if (LUA_Status230 != 0)
            {
              return LUA_Status230;
            }
            int n = LUA_Value229;
            LUA_StatusTypeDef LUA_Status231 = LUA_PushInteger(L, (LUA_IntegerTypeDef) totalbytes);
            if (LUA_Status231 != 0)
            {
              return LUA_Status231;
            }
            *pResult = n + 1;
            return 0;
          }
        }
      }
      LUA_Continue224:
      {
        arg++;
      }

    }

  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_write(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value232;
  LUA_StatusTypeDef LUA_Status233 = LUA_PRIVATE_IOLIB_Getiofile(&LUA_Value232, L, "_IO_output");
  if (LUA_Status233 != 0)
  {
    return LUA_Status233;
  }
  int LUA_Value234;
  LUA_StatusTypeDef LUA_Status235 = LUA_PRIVATE_IOLIB_G_write(&LUA_Value234, L, LUA_Value232, 1);
  if (LUA_Status235 != 0)
  {
    return LUA_Status235;
  }
  *pResult = LUA_Value234;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_write(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value236;
  LUA_StatusTypeDef LUA_Status237 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value236, L);
  if (LUA_Status237 != 0)
  {
    return LUA_Status237;
  }
  FILE *f = LUA_Value236;
  LUA_StatusTypeDef LUA_Status238 = LUA_PushValue(L, 1);
  if (LUA_Status238 != 0)
  {
    return LUA_Status238;
  }
  int LUA_Value239;
  LUA_StatusTypeDef LUA_Status240 = LUA_PRIVATE_IOLIB_G_write(&LUA_Value239, L, f, 2);
  if (LUA_Status240 != 0)
  {
    return LUA_Status240;
  }
  *pResult = LUA_Value239;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_seek(int *pResult, LUA_StateTypeDef *L)
{
  static const int mode[] = {0, 1, 2};
  static const char * const modenames[] = {"set", "cur", "end", 0};
  FILE *LUA_Value241;
  LUA_StatusTypeDef LUA_Status242 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value241, L);
  if (LUA_Status242 != 0)
  {
    return LUA_Status242;
  }
  FILE *f = LUA_Value241;
  int LUA_Value243;
  LUA_StatusTypeDef LUA_Status244 = LUA_AUX_CheckOption(&LUA_Value243, L, 2, "cur", modenames);
  if (LUA_Status244 != 0)
  {
    return LUA_Status244;
  }
  int op = LUA_Value243;
  LUA_IntegerTypeDef LUA_Value245;
  LUA_StatusTypeDef LUA_Status246 = LUA_AUX_OptInteger(&LUA_Value245, L, 3, 0);
  if (LUA_Status246 != 0)
  {
    return LUA_Status246;
  }
  LUA_IntegerTypeDef p3 = LUA_Value245;
  long offset = (long) p3;
  int LUA_Value248 = !(!__builtin_expect((((LUA_IntegerTypeDef) offset) == p3) != 0, 1));
  if (!LUA_Value248)
  {
    LUA_StatusTypeDef LUA_Status247 = LUA_AUX_ArgError(L, 3, "not an integer in proper range");
    if (LUA_Status247 != 0)
    {
      return LUA_Status247;
    }
    LUA_Value248 = !(!0);
  }
  (void) LUA_Value248;
  errno = 0;
  op = fseek(f, offset, mode[op]);
  if (__builtin_expect(op != 0, 0))
  {
    int LUA_Value249;
    LUA_StatusTypeDef LUA_Status250 = LUA_AUX_FileResult(&LUA_Value249, L, 0, 0);
    if (LUA_Status250 != 0)
    {
      return LUA_Status250;
    }
    *pResult = LUA_Value249;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status251 = LUA_PushInteger(L, (LUA_IntegerTypeDef) ftell(f));
      if (LUA_Status251 != 0)
      {
        return LUA_Status251;
      }
      *pResult = 1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_setvbuf(int *pResult, LUA_StateTypeDef *L)
{
  static const int mode[] = {_IONBF, _IOFBF, _IOLBF};
  static const char * const modenames[] = {"no", "full", "line", 0};
  FILE *LUA_Value252;
  LUA_StatusTypeDef LUA_Status253 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value252, L);
  if (LUA_Status253 != 0)
  {
    return LUA_Status253;
  }
  FILE *f = LUA_Value252;
  int LUA_Value254;
  LUA_StatusTypeDef LUA_Status255 = LUA_AUX_CheckOption(&LUA_Value254, L, 2, 0, modenames);
  if (LUA_Status255 != 0)
  {
    return LUA_Status255;
  }
  int op = LUA_Value254;
  LUA_IntegerTypeDef LUA_Value256;
  LUA_StatusTypeDef LUA_Status257 = LUA_AUX_OptInteger(&LUA_Value256, L, 3, (int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef))));
  if (LUA_Status257 != 0)
  {
    return LUA_Status257;
  }
  LUA_IntegerTypeDef sz = LUA_Value256;
  int res;
  errno = 0;
  res = setvbuf(f, 0, mode[op], (size_t) sz);
  int LUA_Value258;
  LUA_StatusTypeDef LUA_Status259 = LUA_AUX_FileResult(&LUA_Value258, L, res == 0, 0);
  if (LUA_Status259 != 0)
  {
    return LUA_Status259;
  }
  *pResult = LUA_Value258;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Aux_flush(int *pResult, LUA_StateTypeDef *L, FILE *f)
{
  errno = 0;
  int LUA_Value260;
  LUA_StatusTypeDef LUA_Status261 = LUA_AUX_FileResult(&LUA_Value260, L, fflush(f) == 0, 0);
  if (LUA_Status261 != 0)
  {
    return LUA_Status261;
  }
  *pResult = LUA_Value260;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_F_flush(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value262;
  LUA_StatusTypeDef LUA_Status263 = LUA_PRIVATE_IOLIB_Tofile(&LUA_Value262, L);
  if (LUA_Status263 != 0)
  {
    return LUA_Status263;
  }
  int LUA_Value264;
  LUA_StatusTypeDef LUA_Status265 = LUA_PRIVATE_IOLIB_Aux_flush(&LUA_Value264, L, LUA_Value262);
  if (LUA_Status265 != 0)
  {
    return LUA_Status265;
  }
  *pResult = LUA_Value264;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_flush(int *pResult, LUA_StateTypeDef *L)
{
  FILE *LUA_Value266;
  LUA_StatusTypeDef LUA_Status267 = LUA_PRIVATE_IOLIB_Getiofile(&LUA_Value266, L, "_IO_output");
  if (LUA_Status267 != 0)
  {
    return LUA_Status267;
  }
  int LUA_Value268;
  LUA_StatusTypeDef LUA_Status269 = LUA_PRIVATE_IOLIB_Aux_flush(&LUA_Value268, L, LUA_Value266);
  if (LUA_Status269 != 0)
  {
    return LUA_Status269;
  }
  *pResult = LUA_Value268;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef iolib[] = {{"close", LUA_PRIVATE_IOLIB_Io_close}, {"flush", LUA_PRIVATE_IOLIB_Io_flush}, {"input", LUA_PRIVATE_IOLIB_Io_input}, {"lines", LUA_PRIVATE_IOLIB_Io_lines}, {"open", LUA_PRIVATE_IOLIB_Io_open}, {"output", LUA_PRIVATE_IOLIB_Io_output}, {"popen", LUA_PRIVATE_IOLIB_Io_popen}, {"read", LUA_PRIVATE_IOLIB_Io_read}, {"tmpfile", LUA_PRIVATE_IOLIB_Io_tmpfile}, {"type", LUA_PRIVATE_IOLIB_Io_type}, {"write", LUA_PRIVATE_IOLIB_Io_write}, {0, 0}};
static const LUA_AuxRegTypeDef meth[] = {{"read", LUA_PRIVATE_IOLIB_F_read}, {"write", LUA_PRIVATE_IOLIB_F_write}, {"lines", LUA_PRIVATE_IOLIB_F_lines}, {"flush", LUA_PRIVATE_IOLIB_F_flush}, {"seek", LUA_PRIVATE_IOLIB_F_seek}, {"close", LUA_PRIVATE_IOLIB_F_close}, {"setvbuf", LUA_PRIVATE_IOLIB_F_setvbuf}, {0, 0}};
static const LUA_AuxRegTypeDef metameth[] = {{"__index", 0}, {"__gc", LUA_PRIVATE_IOLIB_F_gc}, {"__close", LUA_PRIVATE_IOLIB_F_gc}, {"__tostring", LUA_PRIVATE_IOLIB_F_tostring}, {0, 0}};
static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Createmeta(LUA_StateTypeDef *L)
{
  int LUA_Value270;
  LUA_StatusTypeDef LUA_Status271 = LUA_AUX_NewMetatable(&LUA_Value270, L, "FILE*");
  if (LUA_Status271 != 0)
  {
    return LUA_Status271;
  }
  LUA_Value270;
  LUA_StatusTypeDef LUA_Status272 = LUA_AUX_SetFunctions(L, metameth, 0);
  if (LUA_Status272 != 0)
  {
    return LUA_Status272;
  }
  LUA_StatusTypeDef LUA_Status273 = LUA_CreateTable(L, 0, ((sizeof(meth)) / (sizeof(meth[0]))) - 1);
  if (LUA_Status273 != 0)
  {
    return LUA_Status273;
  }
  LUA_StatusTypeDef LUA_Status274 = LUA_AUX_SetFunctions(L, meth, 0);
  if (LUA_Status274 != 0)
  {
    return LUA_Status274;
  }
  LUA_StatusTypeDef LUA_Status275 = LUA_SetField(L, -2, "__index");
  if (LUA_Status275 != 0)
  {
    return LUA_Status275;
  }
  LUA_StatusTypeDef LUA_Status276 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status276 != 0)
  {
    return LUA_Status276;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Io_noclose(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value277;
  LUA_StatusTypeDef LUA_Status278 = LUA_AUX_CheckUdata(&LUA_Value277, L, 1, "FILE*");
  if (LUA_Status278 != 0)
  {
    return LUA_Status278;
  }
  LUA_LStreamTypeDef *p = (LUA_LStreamTypeDef *) LUA_Value277;
  p->closef = &LUA_PRIVATE_IOLIB_Io_noclose;
  LUA_StatusTypeDef LUA_Status279 = LUA_PushNil(L);
  if (LUA_Status279 != 0)
  {
    return LUA_Status279;
  }
  const char *LUA_Value280;
  LUA_StatusTypeDef LUA_Status281 = LUA_PushString(&LUA_Value280, L, "cannot close standard file");
  if (LUA_Status281 != 0)
  {
    return LUA_Status281;
  }
  LUA_Value280;
  *pResult = 2;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_IOLIB_Createstdfile(LUA_StateTypeDef *L, FILE *f, const char *k, const char *fname)
{
  LUA_LStreamTypeDef *LUA_Value282;
  LUA_StatusTypeDef LUA_Status283 = LUA_PRIVATE_IOLIB_Newprefile(&LUA_Value282, L);
  if (LUA_Status283 != 0)
  {
    return LUA_Status283;
  }
  LUA_LStreamTypeDef *p = LUA_Value282;
  p->f = f;
  p->closef = &LUA_PRIVATE_IOLIB_Io_noclose;
  if (k != 0)
  {
    {
      LUA_StatusTypeDef LUA_Status284 = LUA_PushValue(L, -1);
      if (LUA_Status284 != 0)
      {
        return LUA_Status284;
      }
      LUA_StatusTypeDef LUA_Status285 = LUA_SetField(L, -((2147483647 / 2) + 1000), k);
      if (LUA_Status285 != 0)
      {
        return LUA_Status285;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status286 = LUA_SetField(L, -2, fname);
  if (LUA_Status286 != 0)
  {
    return LUA_Status286;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_LIB_OpenIo(int *pResult, LUA_StateTypeDef *L)
{
  LUA_StatusTypeDef LUA_Status287 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status287 != 0)
  {
    return LUA_Status287;
  }
  0;
  LUA_StatusTypeDef LUA_Status288 = LUA_CreateTable(L, 0, ((sizeof(iolib)) / (sizeof(iolib[0]))) - 1);
  if (LUA_Status288 != 0)
  {
    return LUA_Status288;
  }
  0;
  LUA_StatusTypeDef LUA_Status289 = LUA_AUX_SetFunctions(L, iolib, 0);
  if (LUA_Status289 != 0)
  {
    return LUA_Status289;
  }
  LUA_StatusTypeDef LUA_Status290 = LUA_PRIVATE_IOLIB_Createmeta(L);
  if (LUA_Status290 != 0)
  {
    return LUA_Status290;
  }
  LUA_StatusTypeDef LUA_Status291 = LUA_PRIVATE_IOLIB_Createstdfile(L, stdin, "_IO_input", "stdin");
  if (LUA_Status291 != 0)
  {
    return LUA_Status291;
  }
  LUA_StatusTypeDef LUA_Status292 = LUA_PRIVATE_IOLIB_Createstdfile(L, stdout, "_IO_output", "stdout");
  if (LUA_Status292 != 0)
  {
    return LUA_Status292;
  }
  LUA_StatusTypeDef LUA_Status293 = LUA_PRIVATE_IOLIB_Createstdfile(L, stderr, 0, "stderr");
  if (LUA_Status293 != 0)
  {
    return LUA_Status293;
  }
  *pResult = 1;
  return 0;
  return 0;
}

