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
static LUA_StateTypeDef *globalL = 0;
static const char *progname = "lua";
static LUA_StatusTypeDef LUA_PRIVATE_UA_Lstop(LUA_StateTypeDef *L, LUA_DebugTypeDef *ar)
{
  (void) ar;
  LUA_StatusTypeDef LUA_Status1 = LUA_SetHook(L, 0, 0, 0);
  if (LUA_Status1 != 0)
  {
    return LUA_Status1;
  }
  LUA_StatusTypeDef LUA_Status2 = LUA_AUX_Error(L, "interrupted!");
  if (LUA_Status2 != 0)
  {
    return LUA_Status2;
  }
  return 0;
}


static void LUA_PRIVATE_UA_Laction(int i)
{
  int flag = (((1 << 0) | (1 << 1)) | (1 << 2)) | (1 << 3);
  signal(i, SIG_DFL);
  LUA_SetHook(globalL, LUA_PRIVATE_UA_Lstop, flag, 1);
}


static void LUA_PRIVATE_UA_Print_usage(const char *badoption)
{
  fprintf(stderr, "%s: ", progname);
  fflush(stderr);
  if ((badoption[1] == 'e') || (badoption[1] == 'l'))
  {
    fprintf(stderr, "'%s' needs argument\n", badoption);
    fflush(stderr);
  }
  else
  {
    fprintf(stderr, "unrecognized option '%s'\n", badoption);
    fflush(stderr);
  }
  fprintf(stderr, "usage: %s [options] [script [args]]\nAvailable options are:\n  -e stat   execute string 'stat'\n  -i        enter interactive mode after executing 'script'\n  -l mod    require library 'mod' into global 'mod'\n  -l g=mod  require library 'mod' into global 'g'\n  -v        show version information\n  -E        ignore environment variables\n  -W        turn warnings on\n  --        stop handling options\n  -         stop handling options and execute stdin\n", progname);
  fflush(stderr);
}


static void LUA_PRIVATE_UA_L_message(const char *pname, const char *msg)
{
  if (pname)
  {
    fprintf(stderr, "%s: ", pname);
    fflush(stderr);
  }
  fprintf(stderr, "%s\n", msg);
  fflush(stderr);
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Report(int *pResult, LUA_StateTypeDef *L, int status)
{
  if (status != 0)
  {
    {
      const char *LUA_Value3;
      LUA_StatusTypeDef LUA_Status4 = LUA_ToLString(&LUA_Value3, L, -1, 0);
      if (LUA_Status4 != 0)
      {
        return LUA_Status4;
      }
      const char *msg = LUA_Value3;
      if (msg == 0)
      {
        msg = "(error message not a string)";
      }
      LUA_PRIVATE_UA_L_message(progname, msg);
      LUA_StatusTypeDef LUA_Status5 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status5 != 0)
      {
        return LUA_Status5;
      }
    }
  }
  *pResult = status;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Msghandler(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value6;
  LUA_StatusTypeDef LUA_Status7 = LUA_ToLString(&LUA_Value6, L, 1, 0);
  if (LUA_Status7 != 0)
  {
    return LUA_Status7;
  }
  const char *msg = LUA_Value6;
  if (msg == 0)
  {
    {
      int LUA_Value8;
      LUA_StatusTypeDef LUA_Status9 = LUA_AUX_CallMeta(&LUA_Value8, L, 1, "__tostring");
      if (LUA_Status9 != 0)
      {
        return LUA_Status9;
      }
      int LUA_Value12 = !(!LUA_Value8);
      if (LUA_Value12)
      {
        int LUA_Value10;
        LUA_StatusTypeDef LUA_Status11 = LUA_Type(&LUA_Value10, L, -1);
        if (LUA_Status11 != 0)
        {
          return LUA_Status11;
        }
        LUA_Value12 = !(!(LUA_Value10 == 4));
      }
      if (LUA_Value12)
      {
        *pResult = 1;
        return 0;
      }
      else
      {
        int LUA_Value13;
        LUA_StatusTypeDef LUA_Status14 = LUA_Type(&LUA_Value13, L, 1);
        if (LUA_Status14 != 0)
        {
          return LUA_Status14;
        }
        const char *LUA_Value15;
        LUA_StatusTypeDef LUA_Status16 = LUA_TypeName(&LUA_Value15, L, LUA_Value13);
        if (LUA_Status16 != 0)
        {
          return LUA_Status16;
        }
        const char *LUA_Value17;
        LUA_StatusTypeDef LUA_Status18 = LUA_PushFstring(&LUA_Value17, L, "(error object is a %s value)", LUA_Value15);
        if (LUA_Status18 != 0)
        {
          return LUA_Status18;
        }
        msg = LUA_Value17;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status19 = LUA_AUX_Traceback(L, L, msg, 1);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Docall(int *pResult, LUA_StateTypeDef *L, int narg, int nres)
{
  int status;
  int LUA_Value20;
  LUA_StatusTypeDef LUA_Status21 = LUA_GetTop(&LUA_Value20, L);
  if (LUA_Status21 != 0)
  {
    return LUA_Status21;
  }
  int base = LUA_Value20 - narg;
  LUA_StatusTypeDef LUA_Status22 = LUA_PushCClosure(L, LUA_PRIVATE_UA_Msghandler, 0);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  LUA_StatusTypeDef LUA_Status23 = LUA_Rotate(L, base, 1);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  globalL = L;
  signal(SIGINT, LUA_PRIVATE_UA_Laction);
  int LUA_Value24;
  LUA_StatusTypeDef LUA_Status25 = LUA_PCallK(&LUA_Value24, L, narg, nres, base, 0, 0);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  status = LUA_Value24;
  signal(SIGINT, SIG_DFL);
  LUA_StatusTypeDef LUA_Status26 = LUA_Rotate(L, base, -1);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  0;
  LUA_StatusTypeDef LUA_Status27 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  *pResult = status;
  return 0;
  return 0;
}


static void LUA_PRIVATE_UA_Print_version(void)
{
  fwrite("Lua 5.5.1  Copyright (C) 1994-2026 Lua.org, PUC-Rio", sizeof(char), strlen("Lua 5.5.1  Copyright (C) 1994-2026 Lua.org, PUC-Rio"), stdout);
  fwrite("\n", sizeof(char), 1, stdout);
  fflush(stdout);
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Createargtable(LUA_StateTypeDef *L, char **argv, int argc, int script)
{
  int i;
  int narg;
  narg = argc - (script + 1);
  LUA_StatusTypeDef LUA_Status28 = LUA_CreateTable(L, narg, script + 1);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < argc))
        break;
      {
        const char *LUA_Value30;
        LUA_StatusTypeDef LUA_Status31 = LUA_PushString(&LUA_Value30, L, argv[i]);
        if (LUA_Status31 != 0)
        {
          return LUA_Status31;
        }
        LUA_Value30;
        LUA_StatusTypeDef LUA_Status32 = LUA_RawSetI(L, -2, i - script);
        if (LUA_Status32 != 0)
        {
          return LUA_Status32;
        }
      }
      LUA_Continue29:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status33 = LUA_SetGlobal(L, "arg");
  if (LUA_Status33 != 0)
  {
    return LUA_Status33;
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Dochunk(int *pResult, LUA_StateTypeDef *L, int status)
{
  if (status == 0)
  {
    int LUA_Value34;
    LUA_StatusTypeDef LUA_Status35 = LUA_PRIVATE_UA_Docall(&LUA_Value34, L, 0, 0);
    if (LUA_Status35 != 0)
    {
      return LUA_Status35;
    }
    status = LUA_Value34;
  }
  int LUA_Value36;
  LUA_StatusTypeDef LUA_Status37 = LUA_PRIVATE_UA_Report(&LUA_Value36, L, status);
  if (LUA_Status37 != 0)
  {
    return LUA_Status37;
  }
  *pResult = LUA_Value36;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Dofile(int *pResult, LUA_StateTypeDef *L, const char *name)
{
  int LUA_Value38;
  LUA_StatusTypeDef LUA_Status39 = LUA_AUX_LoadFileX(&LUA_Value38, L, name, "bt");
  if (LUA_Status39 != 0)
  {
    return LUA_Status39;
  }
  int LUA_Value40;
  LUA_StatusTypeDef LUA_Status41 = LUA_PRIVATE_UA_Dochunk(&LUA_Value40, L, LUA_Value38);
  if (LUA_Status41 != 0)
  {
    return LUA_Status41;
  }
  *pResult = LUA_Value40;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Dostring(int *pResult, LUA_StateTypeDef *L, const char *s, const char *name)
{
  int LUA_Value42;
  LUA_StatusTypeDef LUA_Status43 = LUA_AUX_LoadBufferX(&LUA_Value42, L, s, strlen(s), name, "t");
  if (LUA_Status43 != 0)
  {
    return LUA_Status43;
  }
  int LUA_Value44;
  LUA_StatusTypeDef LUA_Status45 = LUA_PRIVATE_UA_Dochunk(&LUA_Value44, L, LUA_Value42);
  if (LUA_Status45 != 0)
  {
    return LUA_Status45;
  }
  *pResult = LUA_Value44;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Dolibrary(int *pResult, LUA_StateTypeDef *L, char *globname)
{
  int status;
  char *suffix = 0;
  char *modname = strchr(globname, '=');
  if (modname == 0)
  {
    {
      modname = globname;
      suffix = strchr(modname, *"-");
    }
  }
  else
  {
    {
      *modname = '\0';
      modname++;
    }
  }
  int LUA_Value46;
  LUA_StatusTypeDef LUA_Status47 = LUA_GetGlobal(&LUA_Value46, L, "require");
  if (LUA_Status47 != 0)
  {
    return LUA_Status47;
  }
  LUA_Value46;
  const char *LUA_Value48;
  LUA_StatusTypeDef LUA_Status49 = LUA_PushString(&LUA_Value48, L, modname);
  if (LUA_Status49 != 0)
  {
    return LUA_Status49;
  }
  LUA_Value48;
  int LUA_Value50;
  LUA_StatusTypeDef LUA_Status51 = LUA_PRIVATE_UA_Docall(&LUA_Value50, L, 1, 1);
  if (LUA_Status51 != 0)
  {
    return LUA_Status51;
  }
  status = LUA_Value50;
  if (status == 0)
  {
    {
      if (suffix != 0)
      {
        *suffix = '\0';
      }
      LUA_StatusTypeDef LUA_Status52 = LUA_SetGlobal(L, globname);
      if (LUA_Status52 != 0)
      {
        return LUA_Status52;
      }
    }
  }
  int LUA_Value53;
  LUA_StatusTypeDef LUA_Status54 = LUA_PRIVATE_UA_Report(&LUA_Value53, L, status);
  if (LUA_Status54 != 0)
  {
    return LUA_Status54;
  }
  *pResult = LUA_Value53;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Pushargs(int *pResult, LUA_StateTypeDef *L)
{
  int i;
  int n;
  int LUA_Value55;
  LUA_StatusTypeDef LUA_Status56 = LUA_GetGlobal(&LUA_Value55, L, "arg");
  if (LUA_Status56 != 0)
  {
    return LUA_Status56;
  }
  if (LUA_Value55 != 5)
  {
    LUA_StatusTypeDef LUA_Status57 = LUA_AUX_Error(L, "'arg' is not a table");
    if (LUA_Status57 != 0)
    {
      return LUA_Status57;
    }
  }
  LUA_IntegerTypeDef LUA_Value58;
  LUA_StatusTypeDef LUA_Status59 = LUA_AUX_Len(&LUA_Value58, L, -1);
  if (LUA_Status59 != 0)
  {
    return LUA_Status59;
  }
  n = (int) LUA_Value58;
  LUA_StatusTypeDef LUA_Status60 = LUA_AUX_CheckStack(L, n + 3, "too many arguments to script");
  if (LUA_Status60 != 0)
  {
    return LUA_Status60;
  }
  {
    i = 1;
    while (1)
    {
      if (!(i <= n))
        break;
      int LUA_Value62;
      LUA_StatusTypeDef LUA_Status63 = LUA_RawGetI(&LUA_Value62, L, -i, i);
      if (LUA_Status63 != 0)
      {
        return LUA_Status63;
      }
      LUA_Value62;
      LUA_Continue61:
      {
        i++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status64 = LUA_Rotate(L, -i, -1);
  if (LUA_Status64 != 0)
  {
    return LUA_Status64;
  }
  0;
  LUA_StatusTypeDef LUA_Status65 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status65 != 0)
  {
    return LUA_Status65;
  }
  *pResult = n;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Handle_script(int *pResult, LUA_StateTypeDef *L, char **argv)
{
  int status;
  const char *fname = argv[0];
  if ((strcmp(fname, "-") == 0) && (strcmp(argv[-1], "--") != 0))
  {
    fname = 0;
  }
  int LUA_Value66;
  LUA_StatusTypeDef LUA_Status67 = LUA_AUX_LoadFileX(&LUA_Value66, L, fname, "bt");
  if (LUA_Status67 != 0)
  {
    return LUA_Status67;
  }
  status = LUA_Value66;
  if (status == 0)
  {
    {
      int LUA_Value68;
      LUA_StatusTypeDef LUA_Status69 = LUA_PRIVATE_UA_Pushargs(&LUA_Value68, L);
      if (LUA_Status69 != 0)
      {
        return LUA_Status69;
      }
      int n = LUA_Value68;
      int LUA_Value70;
      LUA_StatusTypeDef LUA_Status71 = LUA_PRIVATE_UA_Docall(&LUA_Value70, L, n, -1);
      if (LUA_Status71 != 0)
      {
        return LUA_Status71;
      }
      status = LUA_Value70;
    }
  }
  int LUA_Value72;
  LUA_StatusTypeDef LUA_Status73 = LUA_PRIVATE_UA_Report(&LUA_Value72, L, status);
  if (LUA_Status73 != 0)
  {
    return LUA_Status73;
  }
  *pResult = LUA_Value72;
  return 0;
  return 0;
}


static int LUA_PRIVATE_UA_Collectargs(char **argv, int *first)
{
  int args = 0;
  int i;
  if (argv[0] != 0)
  {
    {
      if (argv[0][0])
      {
        progname = argv[0];
      }
    }
  }
  else
  {
    {
      *first = -1;
      return 0;
    }
  }
  {
    i = 1;
    while (1)
    {
      if (!(argv[i] != 0))
        break;
      {
        *first = i;
        if (argv[i][0] != '-')
        {
          return args;
        }
        switch (argv[i][1])
        {
          {
            case '-':
              ;
              if (argv[i][2] != '\0')
            {
              return 1;
            }
              *first = (argv[i + 1] != 0) ? (i + 1) : (0);
              return args;

            case '\0':
              ;
              return args;

            case 'E':
              ;
              if (argv[i][2] != '\0')
            {
              return 1;
            }
              args |= 16;
              break;

            case 'W':
              ;
              if (argv[i][2] != '\0')
            {
              return 1;
            }
              break;

            case 'i':
              ;
              args |= 2;

            case 'v':
              ;
              if (argv[i][2] != '\0')
            {
              return 1;
            }
              args |= 4;
              break;

            case 'e':
              ;
              args |= 8;

            case 'l':
              ;
              if (argv[i][2] == '\0')
            {
              {
                i++;
                if ((argv[i] == 0) || (argv[i][0] == '-'))
                {
                  return 1;
                }
              }
            }
              break;

            default:
              ;
              return 1;

          }
        }

      }
      LUA_Continue74:
      {
        i++;
      }

    }

  }
  *first = 0;
  return args;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Runargs(int *pResult, LUA_StateTypeDef *L, char **argv, int n)
{
  int i;
  LUA_StatusTypeDef LUA_Status75 = LUA_Warning(L, "@off", 0);
  if (LUA_Status75 != 0)
  {
    return LUA_Status75;
  }
  {
    i = 1;
    while (1)
    {
      if (!(i < n))
        break;
      {
        int option = argv[i][1];
        (void) 0;
        switch (option)
        {
          {
            case 'e':
              ;

            case 'l':
              ;
            {
              int status;
              char *extra = argv[i] + 2;
              if ((*extra) == '\0')
              {
                extra = argv[++i];
              }
              (void) 0;
              int LUA_Value81;
              if (option == 'e')
              {
                int LUA_Value77;
                LUA_StatusTypeDef LUA_Status78 = LUA_PRIVATE_UA_Dostring(&LUA_Value77, L, extra, "=(command line)");
                if (LUA_Status78 != 0)
                {
                  return LUA_Status78;
                }
                LUA_Value81 = LUA_Value77;
              }
              else
              {
                int LUA_Value79;
                LUA_StatusTypeDef LUA_Status80 = LUA_PRIVATE_UA_Dolibrary(&LUA_Value79, L, extra);
                if (LUA_Status80 != 0)
                {
                  return LUA_Status80;
                }
                LUA_Value81 = LUA_Value79;
              }
              status = LUA_Value81;
              if (status != 0)
              {
                *pResult = 0;
                return 0;
              }
              break;
            }

            case 'W':
              ;
              LUA_StatusTypeDef LUA_Status82 = LUA_Warning(L, "@on", 0);
              if (LUA_Status82 != 0)
            {
              return LUA_Status82;
            }
              break;

          }
        }

      }
      LUA_Continue76:
      {
        i++;
      }

    }

  }
  *pResult = 1;
  return 0;
  return 0;
}


static char *(*l_getenv)(const char *name);
static char *LUA_PRIVATE_UA_No_getenv(const char *name)
{
  (void) name;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Handle_luainit(int *pResult, LUA_StateTypeDef *L)
{
  const char *name = "=LUA_INIT_5_5";
  const char *init = l_getenv(name + 1);
  if (init == 0)
  {
    {
      name = "=LUA_INIT";
      init = l_getenv(name + 1);
    }
  }
  if (init == 0)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    if (init[0] == '@')
    {
      int LUA_Value83;
      LUA_StatusTypeDef LUA_Status84 = LUA_PRIVATE_UA_Dofile(&LUA_Value83, L, init + 1);
      if (LUA_Status84 != 0)
      {
        return LUA_Status84;
      }
      *pResult = LUA_Value83;
      return 0;
    }
    else
    {
      int LUA_Value85;
      LUA_StatusTypeDef LUA_Status86 = LUA_PRIVATE_UA_Dostring(&LUA_Value85, L, init, name);
      if (LUA_Status86 != 0)
      {
        return LUA_Status86;
      }
      *pResult = LUA_Value85;
      return 0;
    }
  }
  return 0;
}


typedef char *(*LUA_L_readlineTTypeDef)(const char *prompt);
static LUA_L_readlineTTypeDef l_readline = 0;
typedef void (*LUA_L_addhistTTypeDef)(const char *string);
static LUA_L_addhistTTypeDef l_addhist = 0;
static char *LUA_PRIVATE_UA_Lua_readline(char *buff, const char *prompt)
{
  if (l_readline != 0)
  {
    return (*l_readline)(prompt);
  }
  else
  {
    {
      fputs(prompt, stdout);
      fflush(stdout);
      return fgets(buff, 512, stdin);
    }
  }
}


static void LUA_PRIVATE_UA_Lua_saveline(const char *line)
{
  if (l_addhist != 0)
  {
    (*l_addhist)(line);
  }
}


static void LUA_PRIVATE_UA_Lua_freeline(char *line)
{
  if (l_readline != 0)
  {
    free(line);
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Get_prompt(const char **pResult, LUA_StateTypeDef *L, int firstline)
{
  int LUA_Value87;
  LUA_StatusTypeDef LUA_Status88 = LUA_GetGlobal(&LUA_Value87, L, (firstline) ? ("_PROMPT") : ("_PROMPT2"));
  if (LUA_Status88 != 0)
  {
    return LUA_Status88;
  }
  if (LUA_Value87 == 0)
  {
    *pResult = (firstline) ? ("> ") : (">> ");
    return 0;
  }
  else
  {
    {
      const char *LUA_Value89;
      LUA_StatusTypeDef LUA_Status90 = LUA_AUX_ToLString(&LUA_Value89, L, -1, 0);
      if (LUA_Status90 != 0)
      {
        return LUA_Status90;
      }
      const char *p = LUA_Value89;
      LUA_StatusTypeDef LUA_Status91 = LUA_Rotate(L, -2, -1);
      if (LUA_Status91 != 0)
      {
        return LUA_Status91;
      }
      0;
      LUA_StatusTypeDef LUA_Status92 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status92 != 0)
      {
        return LUA_Status92;
      }
      *pResult = p;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Incomplete(int *pResult, LUA_StateTypeDef *L, int status)
{
  if (status == 3)
  {
    {
      size_t lmsg;
      const char *LUA_Value93;
      LUA_StatusTypeDef LUA_Status94 = LUA_ToLString(&LUA_Value93, L, -1, &lmsg);
      if (LUA_Status94 != 0)
      {
        return LUA_Status94;
      }
      const char *msg = LUA_Value93;
      if ((lmsg >= (((sizeof("<eof>")) / (sizeof(char))) - 1)) && (strcmp((msg + lmsg) - (((sizeof("<eof>")) / (sizeof(char))) - 1), "<eof>") == 0))
      {
        *pResult = 1;
        return 0;
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Pushline(int *pResult, LUA_StateTypeDef *L, int firstline)
{
  char buffer[512];
  size_t l;
  const char *LUA_Value95;
  LUA_StatusTypeDef LUA_Status96 = LUA_PRIVATE_UA_Get_prompt(&LUA_Value95, L, firstline);
  if (LUA_Status96 != 0)
  {
    return LUA_Status96;
  }
  const char *prmt = LUA_Value95;
  char *b = LUA_PRIVATE_UA_Lua_readline(buffer, prmt);
  LUA_StatusTypeDef LUA_Status97 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status97 != 0)
  {
    return LUA_Status97;
  }
  if (b == 0)
  {
    *pResult = 0;
    return 0;
  }
  l = strlen(b);
  if ((l > 0) && (b[l - 1] == '\n'))
  {
    b[--l] = '\0';
  }
  const char *LUA_Value98;
  LUA_StatusTypeDef LUA_Status99 = LUA_PushLString(&LUA_Value98, L, b, l);
  if (LUA_Status99 != 0)
  {
    return LUA_Status99;
  }
  LUA_Value98;
  LUA_PRIVATE_UA_Lua_freeline(b);
  *pResult = 1;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Addreturn(int *pResult, LUA_StateTypeDef *L)
{
  const char *LUA_Value100;
  LUA_StatusTypeDef LUA_Status101 = LUA_ToLString(&LUA_Value100, L, -1, 0);
  if (LUA_Status101 != 0)
  {
    return LUA_Status101;
  }
  const char *line = LUA_Value100;
  const char *LUA_Value102;
  LUA_StatusTypeDef LUA_Status103 = LUA_PushFstring(&LUA_Value102, L, "return %s;", line);
  if (LUA_Status103 != 0)
  {
    return LUA_Status103;
  }
  const char *retline = LUA_Value102;
  int LUA_Value104;
  LUA_StatusTypeDef LUA_Status105 = LUA_AUX_LoadBufferX(&LUA_Value104, L, retline, strlen(retline), "=stdin", "t");
  if (LUA_Status105 != 0)
  {
    return LUA_Status105;
  }
  int status = LUA_Value104;
  if (status == 0)
  {
    LUA_StatusTypeDef LUA_Status106 = LUA_Rotate(L, -2, -1);
    if (LUA_Status106 != 0)
    {
      return LUA_Status106;
    }
    0;
    LUA_StatusTypeDef LUA_Status107 = LUA_SetTop(L, (-1) - 1);
    if (LUA_Status107 != 0)
    {
      return LUA_Status107;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status108 = LUA_SetTop(L, (-2) - 1);
    if (LUA_Status108 != 0)
    {
      return LUA_Status108;
    }
  }
  *pResult = status;
  return 0;
  return 0;
}


static void LUA_PRIVATE_UA_Checklocal(const char *line)
{
  static const size_t szloc = (sizeof("local")) - 1;
  static const char space[] = " \t";
  line += strspn(line, space);
  if ((strncmp(line, "local", szloc) == 0) && (strchr(space, *(line + szloc)) != 0))
  {
    {
      fprintf(stderr, "%s\n", "warning: locals do not survive across lines in interactive mode");
      fflush(stderr);
    }
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Multiline(int *pResult, LUA_StateTypeDef *L)
{
  size_t len;
  const char *LUA_Value109;
  LUA_StatusTypeDef LUA_Status110 = LUA_ToLString(&LUA_Value109, L, 1, &len);
  if (LUA_Status110 != 0)
  {
    return LUA_Status110;
  }
  const char *line = LUA_Value109;
  LUA_PRIVATE_UA_Checklocal(line);
  {
    while (1)
    {
      if (!1)
        break;
      {
        int LUA_Value112;
        LUA_StatusTypeDef LUA_Status113 = LUA_AUX_LoadBufferX(&LUA_Value112, L, line, len, "=stdin", "t");
        if (LUA_Status113 != 0)
        {
          return LUA_Status113;
        }
        int status = LUA_Value112;
        int LUA_Value114;
        LUA_StatusTypeDef LUA_Status115 = LUA_PRIVATE_UA_Incomplete(&LUA_Value114, L, status);
        if (LUA_Status115 != 0)
        {
          return LUA_Status115;
        }
        int LUA_Value118 = !(!(!LUA_Value114));
        if (!LUA_Value118)
        {
          int LUA_Value116;
          LUA_StatusTypeDef LUA_Status117 = LUA_PRIVATE_UA_Pushline(&LUA_Value116, L, 0);
          if (LUA_Status117 != 0)
          {
            return LUA_Status117;
          }
          LUA_Value118 = !(!(!LUA_Value116));
        }
        if (LUA_Value118)
        {
          *pResult = status;
          return 0;
        }
        LUA_StatusTypeDef LUA_Status119 = LUA_Rotate(L, -2, -1);
        if (LUA_Status119 != 0)
        {
          return LUA_Status119;
        }
        0;
        LUA_StatusTypeDef LUA_Status120 = LUA_SetTop(L, (-1) - 1);
        if (LUA_Status120 != 0)
        {
          return LUA_Status120;
        }
        const char *LUA_Value121;
        LUA_StatusTypeDef LUA_Status122 = LUA_PushString(&LUA_Value121, L, "\n");
        if (LUA_Status122 != 0)
        {
          return LUA_Status122;
        }
        LUA_Value121;
        LUA_StatusTypeDef LUA_Status123 = LUA_Rotate(L, -2, 1);
        if (LUA_Status123 != 0)
        {
          return LUA_Status123;
        }
        LUA_StatusTypeDef LUA_Status124 = LUA_Concat(L, 3);
        if (LUA_Status124 != 0)
        {
          return LUA_Status124;
        }
        const char *LUA_Value125;
        LUA_StatusTypeDef LUA_Status126 = LUA_ToLString(&LUA_Value125, L, 1, &len);
        if (LUA_Status126 != 0)
        {
          return LUA_Status126;
        }
        line = LUA_Value125;
      }
      LUA_Continue111:
      {
        ;
      }

    }

  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Loadline(int *pResult, LUA_StateTypeDef *L)
{
  const char *line;
  int status;
  LUA_StatusTypeDef LUA_Status127 = LUA_SetTop(L, 0);
  if (LUA_Status127 != 0)
  {
    return LUA_Status127;
  }
  int LUA_Value128;
  LUA_StatusTypeDef LUA_Status129 = LUA_PRIVATE_UA_Pushline(&LUA_Value128, L, 1);
  if (LUA_Status129 != 0)
  {
    return LUA_Status129;
  }
  if (!LUA_Value128)
  {
    *pResult = -1;
    return 0;
  }
  int LUA_Value130;
  LUA_StatusTypeDef LUA_Status131 = LUA_PRIVATE_UA_Addreturn(&LUA_Value130, L);
  if (LUA_Status131 != 0)
  {
    return LUA_Status131;
  }
  if ((status = LUA_Value130) != 0)
  {
    int LUA_Value132;
    LUA_StatusTypeDef LUA_Status133 = LUA_PRIVATE_UA_Multiline(&LUA_Value132, L);
    if (LUA_Status133 != 0)
    {
      return LUA_Status133;
    }
    status = LUA_Value132;
  }
  const char *LUA_Value134;
  LUA_StatusTypeDef LUA_Status135 = LUA_ToLString(&LUA_Value134, L, 1, 0);
  if (LUA_Status135 != 0)
  {
    return LUA_Status135;
  }
  line = LUA_Value134;
  if (line[0] != '\0')
  {
    LUA_PRIVATE_UA_Lua_saveline(line);
  }
  LUA_StatusTypeDef LUA_Status136 = LUA_Rotate(L, 1, -1);
  if (LUA_Status136 != 0)
  {
    return LUA_Status136;
  }
  0;
  LUA_StatusTypeDef LUA_Status137 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status137 != 0)
  {
    return LUA_Status137;
  }
  (void) 0;
  *pResult = status;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_L_print(LUA_StateTypeDef *L)
{
  int LUA_Value138;
  LUA_StatusTypeDef LUA_Status139 = LUA_GetTop(&LUA_Value138, L);
  if (LUA_Status139 != 0)
  {
    return LUA_Status139;
  }
  int n = LUA_Value138;
  if (n > 0)
  {
    {
      LUA_StatusTypeDef LUA_Status140 = LUA_AUX_CheckStack(L, 20, "too many results to print");
      if (LUA_Status140 != 0)
      {
        return LUA_Status140;
      }
      int LUA_Value141;
      LUA_StatusTypeDef LUA_Status142 = LUA_GetGlobal(&LUA_Value141, L, "print");
      if (LUA_Status142 != 0)
      {
        return LUA_Status142;
      }
      LUA_Value141;
      LUA_StatusTypeDef LUA_Status143 = LUA_Rotate(L, 1, 1);
      if (LUA_Status143 != 0)
      {
        return LUA_Status143;
      }
      int LUA_Value144;
      LUA_StatusTypeDef LUA_Status145 = LUA_PCallK(&LUA_Value144, L, n, 0, 0, 0, 0);
      if (LUA_Status145 != 0)
      {
        return LUA_Status145;
      }
      if (LUA_Value144 != 0)
      {
        const char *LUA_Value146;
        LUA_StatusTypeDef LUA_Status147 = LUA_ToLString(&LUA_Value146, L, -1, 0);
        if (LUA_Status147 != 0)
        {
          return LUA_Status147;
        }
        const char *LUA_Value148;
        LUA_StatusTypeDef LUA_Status149 = LUA_PushFstring(&LUA_Value148, L, "error calling 'print' (%s)", LUA_Value146);
        if (LUA_Status149 != 0)
        {
          return LUA_Status149;
        }
        LUA_PRIVATE_UA_L_message(progname, LUA_Value148);
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_DoREPL(LUA_StateTypeDef *L)
{
  int status;
  const char *oldprogname = progname;
  progname = 0;
  (void) L;
  {
    while (1)
    {
      int LUA_Value156;
      LUA_StatusTypeDef LUA_Status157 = LUA_PRIVATE_UA_Loadline(&LUA_Value156, L);
      if (LUA_Status157 != 0)
      {
        return LUA_Status157;
      }
      if (!((status = LUA_Value156) != (-1)))
        break;
      {
        if (status == 0)
        {
          int LUA_Value151;
          LUA_StatusTypeDef LUA_Status152 = LUA_PRIVATE_UA_Docall(&LUA_Value151, L, 0, -1);
          if (LUA_Status152 != 0)
          {
            return LUA_Status152;
          }
          status = LUA_Value151;
        }
        if (status == 0)
        {
          LUA_StatusTypeDef LUA_Status153 = LUA_PRIVATE_UA_L_print(L);
          if (LUA_Status153 != 0)
          {
            return LUA_Status153;
          }
        }
        else
        {
          int LUA_Value154;
          LUA_StatusTypeDef LUA_Status155 = LUA_PRIVATE_UA_Report(&LUA_Value154, L, status);
          if (LUA_Status155 != 0)
          {
            return LUA_Status155;
          }
          LUA_Value154;
        }
      }
      LUA_Continue150:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status158 = LUA_SetTop(L, 0);
  if (LUA_Status158 != 0)
  {
    return LUA_Status158;
  }
  fwrite("\n", sizeof(char), 1, stdout);
  fflush(stdout);
  progname = oldprogname;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UA_Pmain(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value159;
  LUA_StatusTypeDef LUA_Status160 = LUA_ToIntegerX(&LUA_Value159, L, 1, 0);
  if (LUA_Status160 != 0)
  {
    return LUA_Status160;
  }
  int argc = (int) LUA_Value159;
  void *LUA_Value161;
  LUA_StatusTypeDef LUA_Status162 = LUA_ToUserdata(&LUA_Value161, L, 2);
  if (LUA_Status162 != 0)
  {
    return LUA_Status162;
  }
  char **argv = (char **) LUA_Value161;
  int script;
  int args = LUA_PRIVATE_UA_Collectargs(argv, &script);
  int optlim = (script > 0) ? (script) : (argc);
  LUA_StatusTypeDef LUA_Status163 = LUA_AUX_CheckVersion(L, (5 * 100) + 5, ((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef)));
  if (LUA_Status163 != 0)
  {
    return LUA_Status163;
  }
  if (args == 1)
  {
    {
      LUA_PRIVATE_UA_Print_usage(argv[script]);
      *pResult = 0;
      return 0;
    }
  }
  if (args & 4)
  {
    LUA_PRIVATE_UA_Print_version();
  }
  if (args & 16)
  {
    {
      l_getenv = &LUA_PRIVATE_UA_No_getenv;
      LUA_StatusTypeDef LUA_Status164 = LUA_PushBoolean(L, 1);
      if (LUA_Status164 != 0)
      {
        return LUA_Status164;
      }
      LUA_StatusTypeDef LUA_Status165 = LUA_SetField(L, -((2147483647 / 2) + 1000), "LUA_NOENV");
      if (LUA_Status165 != 0)
      {
        return LUA_Status165;
      }
    }
  }
  else
  {
    l_getenv = &getenv;
  }
  LUA_StatusTypeDef LUA_Status166 = LUA_AUX_OpenSelectedLibs(L, ~0, 0);
  if (LUA_Status166 != 0)
  {
    return LUA_Status166;
  }
  LUA_StatusTypeDef LUA_Status167 = LUA_PRIVATE_UA_Createargtable(L, argv, argc, script);
  if (LUA_Status167 != 0)
  {
    return LUA_Status167;
  }
  int LUA_Value168;
  LUA_StatusTypeDef LUA_Status169 = LUA_GC(&LUA_Value168, L, 1);
  if (LUA_Status169 != 0)
  {
    return LUA_Status169;
  }
  LUA_Value168;
  int LUA_Value170;
  LUA_StatusTypeDef LUA_Status171 = LUA_GC(&LUA_Value170, L, 7);
  if (LUA_Status171 != 0)
  {
    return LUA_Status171;
  }
  LUA_Value170;
  int LUA_Value172;
  LUA_StatusTypeDef LUA_Status173 = LUA_PRIVATE_UA_Handle_luainit(&LUA_Value172, L);
  if (LUA_Status173 != 0)
  {
    return LUA_Status173;
  }
  if (LUA_Value172 != 0)
  {
    *pResult = 0;
    return 0;
  }
  int LUA_Value174;
  LUA_StatusTypeDef LUA_Status175 = LUA_PRIVATE_UA_Runargs(&LUA_Value174, L, argv, optlim);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  if (!LUA_Value174)
  {
    *pResult = 0;
    return 0;
  }
  if (script > 0)
  {
    {
      int LUA_Value176;
      LUA_StatusTypeDef LUA_Status177 = LUA_PRIVATE_UA_Handle_script(&LUA_Value176, L, argv + script);
      if (LUA_Status177 != 0)
      {
        return LUA_Status177;
      }
      if (LUA_Value176 != 0)
      {
        *pResult = 0;
        return 0;
      }
    }
  }
  if (args & 2)
  {
    LUA_StatusTypeDef LUA_Status178 = LUA_PRIVATE_UA_DoREPL(L);
    if (LUA_Status178 != 0)
    {
      return LUA_Status178;
    }
  }
  else
  {
    if ((script < 1) && (!(args & (8 | 4))))
    {
      {
        if (1)
        {
          {
            LUA_PRIVATE_UA_Print_version();
            LUA_StatusTypeDef LUA_Status179 = LUA_PRIVATE_UA_DoREPL(L);
            if (LUA_Status179 != 0)
            {
              return LUA_Status179;
            }
          }
        }
        else
        {
          int LUA_Value180;
          LUA_StatusTypeDef LUA_Status181 = LUA_PRIVATE_UA_Dofile(&LUA_Value180, L, 0);
          if (LUA_Status181 != 0)
          {
            return LUA_Status181;
          }
          LUA_Value180;
        }
      }
    }
  }
  LUA_StatusTypeDef LUA_Status182 = LUA_PushBoolean(L, 1);
  if (LUA_Status182 != 0)
  {
    return LUA_Status182;
  }
  *pResult = 1;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CLI_Run(int *pResult, int argc, char **argv)
{
  int status;
  int result;
  LUA_StateTypeDef *LUA_Value183;
  LUA_StatusTypeDef LUA_Status184 = LUA_AUX_NewState(&LUA_Value183);
  if (LUA_Status184 != 0)
  {
    return LUA_Status184;
  }
  LUA_StateTypeDef *L = LUA_Value183;
  if (L == 0)
  {
    {
      LUA_PRIVATE_UA_L_message(argv[0], "cannot create state: not enough memory");
      *pResult = 1;
      return 0;
    }
  }
  int LUA_Value185;
  LUA_StatusTypeDef LUA_Status186 = LUA_GC(&LUA_Value185, L, 0);
  if (LUA_Status186 != 0)
  {
    return LUA_Status186;
  }
  LUA_Value185;
  LUA_StatusTypeDef LUA_Status187 = LUA_PushCClosure(L, &LUA_PRIVATE_UA_Pmain, 0);
  if (LUA_Status187 != 0)
  {
    return LUA_Status187;
  }
  LUA_StatusTypeDef LUA_Status188 = LUA_PushInteger(L, argc);
  if (LUA_Status188 != 0)
  {
    return LUA_Status188;
  }
  LUA_StatusTypeDef LUA_Status189 = LUA_PushLightUserdata(L, argv);
  if (LUA_Status189 != 0)
  {
    return LUA_Status189;
  }
  int LUA_Value190;
  LUA_StatusTypeDef LUA_Status191 = LUA_PCallK(&LUA_Value190, L, 2, 1, 0, 0, 0);
  if (LUA_Status191 != 0)
  {
    return LUA_Status191;
  }
  status = LUA_Value190;
  int LUA_Value192;
  LUA_StatusTypeDef LUA_Status193 = LUA_ToBoolean(&LUA_Value192, L, -1);
  if (LUA_Status193 != 0)
  {
    return LUA_Status193;
  }
  result = LUA_Value192;
  int LUA_Value194;
  LUA_StatusTypeDef LUA_Status195 = LUA_PRIVATE_UA_Report(&LUA_Value194, L, status);
  if (LUA_Status195 != 0)
  {
    return LUA_Status195;
  }
  LUA_Value194;
  LUA_StatusTypeDef LUA_Status196 = LUA_Close(L);
  if (LUA_Status196 != 0)
  {
    return LUA_Status196;
  }
  *pResult = (result && (status == 0)) ? (0) : (1);
  return 0;
  return 0;
}


int main(int argc, char **argv) {
  int result = EXIT_FAILURE;
  LUA_StatusTypeDef status = LUA_CLI_Run(&result, argc, argv);
  if (status != LUA_STATUS_OK) {
    fprintf(stderr, "unhandled Lua status: %d\n", (int)status);
    return EXIT_FAILURE;
  }
  return result;
}
