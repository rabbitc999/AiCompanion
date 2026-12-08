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
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Findfield(int *pResult, LUA_StateTypeDef *L, int objidx, int level)
{
  int LUA_Value3 = !(!(level == 0));
  if (!LUA_Value3)
  {
    int LUA_Value1;
    LUA_StatusTypeDef LUA_Status2 = LUA_Type(&LUA_Value1, L, -1);
    if (LUA_Status2 != 0)
    {
      return LUA_Status2;
    }
    LUA_Value3 = !(!(!(LUA_Value1 == 5)));
  }
  if (LUA_Value3)
  {
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status4 = LUA_PushNil(L);
  if (LUA_Status4 != 0)
  {
    return LUA_Status4;
  }
  {
    while (1)
    {
      int LUA_Value19;
      LUA_StatusTypeDef LUA_Status20 = LUA_Next(&LUA_Value19, L, -2);
      if (LUA_Status20 != 0)
      {
        return LUA_Status20;
      }
      if (!LUA_Value19)
        break;
      {
        int LUA_Value6;
        LUA_StatusTypeDef LUA_Status7 = LUA_Type(&LUA_Value6, L, -2);
        if (LUA_Status7 != 0)
        {
          return LUA_Status7;
        }
        if (LUA_Value6 == 4)
        {
          {
            int LUA_Value8;
            LUA_StatusTypeDef LUA_Status9 = LUA_RawEqual(&LUA_Value8, L, objidx, -1);
            if (LUA_Status9 != 0)
            {
              return LUA_Status9;
            }
            if (LUA_Value8)
            {
              {
                LUA_StatusTypeDef LUA_Status10 = LUA_SetTop(L, (-1) - 1);
                if (LUA_Status10 != 0)
                {
                  return LUA_Status10;
                }
                *pResult = 1;
                return 0;
              }
            }
            else
            {
              int LUA_Value11;
              LUA_StatusTypeDef LUA_Status12 = LUA_PRIVATE_AUXLIB_Findfield(&LUA_Value11, L, objidx, level - 1);
              if (LUA_Status12 != 0)
              {
                return LUA_Status12;
              }
              if (LUA_Value11)
              {
                {
                  const char *LUA_Value13;
                  LUA_StatusTypeDef LUA_Status14 = LUA_PushString(&LUA_Value13, L, ".");
                  if (LUA_Status14 != 0)
                  {
                    return LUA_Status14;
                  }
                  LUA_Value13;
                  LUA_StatusTypeDef LUA_Status15 = LUA_Copy(L, -1, -3);
                  if (LUA_Status15 != 0)
                  {
                    return LUA_Status15;
                  }
                  0;
                  LUA_StatusTypeDef LUA_Status16 = LUA_SetTop(L, (-1) - 1);
                  if (LUA_Status16 != 0)
                  {
                    return LUA_Status16;
                  }
                  LUA_StatusTypeDef LUA_Status17 = LUA_Concat(L, 3);
                  if (LUA_Status17 != 0)
                  {
                    return LUA_Status17;
                  }
                  *pResult = 1;
                  return 0;
                }
              }
            }
          }
        }
        LUA_StatusTypeDef LUA_Status18 = LUA_SetTop(L, (-1) - 1);
        if (LUA_Status18 != 0)
        {
          return LUA_Status18;
        }
      }
      LUA_Continue5:
      {
        ;
      }

    }

  }
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Pushglobalfuncname(int *pResult, LUA_StateTypeDef *L, LUA_DebugTypeDef *ar)
{
  int LUA_Value21;
  LUA_StatusTypeDef LUA_Status22 = LUA_GetTop(&LUA_Value21, L);
  if (LUA_Status22 != 0)
  {
    return LUA_Status22;
  }
  int top = LUA_Value21;
  int LUA_Value23;
  LUA_StatusTypeDef LUA_Status24 = LUA_GetInfo(&LUA_Value23, L, "f", ar);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_Value23;
  int LUA_Value25;
  LUA_StatusTypeDef LUA_Status26 = LUA_GetField(&LUA_Value25, L, -((2147483647 / 2) + 1000), "_LOADED");
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  LUA_Value25;
  LUA_StatusTypeDef LUA_Status27 = LUA_AUX_CheckStack(L, 6, "not enough stack");
  if (LUA_Status27 != 0)
  {
    return LUA_Status27;
  }
  int LUA_Value28;
  LUA_StatusTypeDef LUA_Status29 = LUA_PRIVATE_AUXLIB_Findfield(&LUA_Value28, L, top + 1, 2);
  if (LUA_Status29 != 0)
  {
    return LUA_Status29;
  }
  if (LUA_Value28)
  {
    {
      const char *LUA_Value30;
      LUA_StatusTypeDef LUA_Status31 = LUA_ToLString(&LUA_Value30, L, -1, 0);
      if (LUA_Status31 != 0)
      {
        return LUA_Status31;
      }
      const char *name = LUA_Value30;
      if (strncmp(name, "_G.", 3) == 0)
      {
        {
          const char *LUA_Value32;
          LUA_StatusTypeDef LUA_Status33 = LUA_PushString(&LUA_Value32, L, name + 3);
          if (LUA_Status33 != 0)
          {
            return LUA_Status33;
          }
          LUA_Value32;
          LUA_StatusTypeDef LUA_Status34 = LUA_Rotate(L, -2, -1);
          if (LUA_Status34 != 0)
          {
            return LUA_Status34;
          }
          0;
          LUA_StatusTypeDef LUA_Status35 = LUA_SetTop(L, (-1) - 1);
          if (LUA_Status35 != 0)
          {
            return LUA_Status35;
          }
        }
      }
      LUA_StatusTypeDef LUA_Status36 = LUA_Copy(L, -1, top + 1);
      if (LUA_Status36 != 0)
      {
        return LUA_Status36;
      }
      LUA_StatusTypeDef LUA_Status37 = LUA_SetTop(L, top + 1);
      if (LUA_Status37 != 0)
      {
        return LUA_Status37;
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status38 = LUA_SetTop(L, top);
      if (LUA_Status38 != 0)
      {
        return LUA_Status38;
      }
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Pushfuncname(LUA_StateTypeDef *L, LUA_DebugTypeDef *ar)
{
  if ((*ar->namewhat) != '\0')
  {
    const char *LUA_Value39;
    LUA_StatusTypeDef LUA_Status40 = LUA_PushFstring(&LUA_Value39, L, "%s '%s'", ar->namewhat, ar->name);
    if (LUA_Status40 != 0)
    {
      return LUA_Status40;
    }
    LUA_Value39;
  }
  else
  {
    if ((*ar->what) == 'm')
    {
      const char *LUA_Value41;
      LUA_StatusTypeDef LUA_Status42 = LUA_PushString(&LUA_Value41, L, "main chunk");
      if (LUA_Status42 != 0)
      {
        return LUA_Status42;
      }
      LUA_Value41;
    }
    else
    {
      int LUA_Value43;
      LUA_StatusTypeDef LUA_Status44 = LUA_PRIVATE_AUXLIB_Pushglobalfuncname(&LUA_Value43, L, ar);
      if (LUA_Status44 != 0)
      {
        return LUA_Status44;
      }
      if (LUA_Value43)
      {
        {
          const char *LUA_Value45;
          LUA_StatusTypeDef LUA_Status46 = LUA_ToLString(&LUA_Value45, L, -1, 0);
          if (LUA_Status46 != 0)
          {
            return LUA_Status46;
          }
          const char *LUA_Value47;
          LUA_StatusTypeDef LUA_Status48 = LUA_PushFstring(&LUA_Value47, L, "function '%s'", LUA_Value45);
          if (LUA_Status48 != 0)
          {
            return LUA_Status48;
          }
          LUA_Value47;
          LUA_StatusTypeDef LUA_Status49 = LUA_Rotate(L, -2, -1);
          if (LUA_Status49 != 0)
          {
            return LUA_Status49;
          }
          0;
          LUA_StatusTypeDef LUA_Status50 = LUA_SetTop(L, (-1) - 1);
          if (LUA_Status50 != 0)
          {
            return LUA_Status50;
          }
        }
      }
      else
      {
        if ((*ar->what) != 'C')
        {
          const char *LUA_Value51;
          LUA_StatusTypeDef LUA_Status52 = LUA_PushFstring(&LUA_Value51, L, "function <%s:%d>", ar->short_src, ar->linedefined);
          if (LUA_Status52 != 0)
          {
            return LUA_Status52;
          }
          LUA_Value51;
        }
        else
        {
          const char *LUA_Value53;
          LUA_StatusTypeDef LUA_Status54 = LUA_PushString(&LUA_Value53, L, "?");
          if (LUA_Status54 != 0)
          {
            return LUA_Status54;
          }
          LUA_Value53;
        }
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Lastlevel(int *pResult, LUA_StateTypeDef *L)
{
  LUA_DebugTypeDef ar;
  int li = 1;
  int le = 1;
  {
    while (1)
    {
      int LUA_Value56;
      LUA_StatusTypeDef LUA_Status57 = LUA_GetStack(&LUA_Value56, L, le, &ar);
      if (LUA_Status57 != 0)
      {
        return LUA_Status57;
      }
      if (!LUA_Value56)
        break;
      {
        li = le;
        le *= 2;
      }
      LUA_Continue55:
      {
        ;
      }

    }

  }
  {
    while (1)
    {
      if (!(li < le))
        break;
      {
        int m = (li + le) / 2;
        int LUA_Value59;
        LUA_StatusTypeDef LUA_Status60 = LUA_GetStack(&LUA_Value59, L, m, &ar);
        if (LUA_Status60 != 0)
        {
          return LUA_Status60;
        }
        if (LUA_Value59)
        {
          li = m + 1;
        }
        else
        {
          le = m;
        }
      }
      LUA_Continue58:
      {
        ;
      }

    }

  }
  *pResult = le - 1;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Traceback(LUA_StateTypeDef *L, LUA_StateTypeDef *L1, const char *msg, int level)
{
  LUA_AuxBufferTypeDef b;
  LUA_DebugTypeDef ar;
  int LUA_Value61;
  LUA_StatusTypeDef LUA_Status62 = LUA_PRIVATE_AUXLIB_Lastlevel(&LUA_Value61, L1);
  if (LUA_Status62 != 0)
  {
    return LUA_Status62;
  }
  int last = LUA_Value61;
  int limit2show = ((last - level) > (10 + 11)) ? (10) : (-1);
  LUA_StatusTypeDef LUA_Status63 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status63 != 0)
  {
    return LUA_Status63;
  }
  if (msg)
  {
    {
      LUA_StatusTypeDef LUA_Status64 = LUA_AUX_AddString(&b, msg);
      if (LUA_Status64 != 0)
      {
        return LUA_Status64;
      }
      int LUA_Value67 = !(!((&b)->n < (&b)->size));
      if (!LUA_Value67)
      {
        char *LUA_Value65;
        LUA_StatusTypeDef LUA_Status66 = LUA_AUX_PrepBuffSize(&LUA_Value65, &b, 1);
        if (LUA_Status66 != 0)
        {
          return LUA_Status66;
        }
        LUA_Value67 = !(!LUA_Value65);
      }
      (void) LUA_Value67;
      (&b)->b[(&b)->n++] = '\n';
    }
  }
  LUA_StatusTypeDef LUA_Status68 = LUA_AUX_AddString(&b, "stack traceback:");
  if (LUA_Status68 != 0)
  {
    return LUA_Status68;
  }
  {
    while (1)
    {
      int LUA_Value83;
      LUA_StatusTypeDef LUA_Status84 = LUA_GetStack(&LUA_Value83, L1, level++, &ar);
      if (LUA_Status84 != 0)
      {
        return LUA_Status84;
      }
      if (!LUA_Value83)
        break;
      {
        if ((limit2show--) == 0)
        {
          {
            int n = ((last - level) - 11) + 1;
            const char *LUA_Value70;
            LUA_StatusTypeDef LUA_Status71 = LUA_PushFstring(&LUA_Value70, L, "\n\t...\t(skipping %d levels)", n);
            if (LUA_Status71 != 0)
            {
              return LUA_Status71;
            }
            LUA_Value70;
            LUA_StatusTypeDef LUA_Status72 = LUA_AUX_AddValue(&b);
            if (LUA_Status72 != 0)
            {
              return LUA_Status72;
            }
            level += n;
          }
        }
        else
        {
          {
            int LUA_Value73;
            LUA_StatusTypeDef LUA_Status74 = LUA_GetInfo(&LUA_Value73, L1, "Slnt", &ar);
            if (LUA_Status74 != 0)
            {
              return LUA_Status74;
            }
            LUA_Value73;
            if (ar.currentline <= 0)
            {
              const char *LUA_Value75;
              LUA_StatusTypeDef LUA_Status76 = LUA_PushFstring(&LUA_Value75, L, "\n\t%s: in ", ar.short_src);
              if (LUA_Status76 != 0)
              {
                return LUA_Status76;
              }
              LUA_Value75;
            }
            else
            {
              const char *LUA_Value77;
              LUA_StatusTypeDef LUA_Status78 = LUA_PushFstring(&LUA_Value77, L, "\n\t%s:%d: in ", ar.short_src, ar.currentline);
              if (LUA_Status78 != 0)
              {
                return LUA_Status78;
              }
              LUA_Value77;
            }
            LUA_StatusTypeDef LUA_Status79 = LUA_AUX_AddValue(&b);
            if (LUA_Status79 != 0)
            {
              return LUA_Status79;
            }
            LUA_StatusTypeDef LUA_Status80 = LUA_PRIVATE_AUXLIB_Pushfuncname(L, &ar);
            if (LUA_Status80 != 0)
            {
              return LUA_Status80;
            }
            LUA_StatusTypeDef LUA_Status81 = LUA_AUX_AddValue(&b);
            if (LUA_Status81 != 0)
            {
              return LUA_Status81;
            }
            if (ar.istailcall)
            {
              LUA_StatusTypeDef LUA_Status82 = LUA_AUX_AddString(&b, "\n\t(...tail calls...)");
              if (LUA_Status82 != 0)
              {
                return LUA_Status82;
              }
            }
          }
        }
      }
      LUA_Continue69:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status85 = LUA_AUX_PushResult(&b);
  if (LUA_Status85 != 0)
  {
    return LUA_Status85;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_ArgError(LUA_StateTypeDef *L, int arg, const char *extramsg)
{
  LUA_DebugTypeDef ar;
  const char *argword;
  int LUA_Value86;
  LUA_StatusTypeDef LUA_Status87 = LUA_GetStack(&LUA_Value86, L, 0, &ar);
  if (LUA_Status87 != 0)
  {
    return LUA_Status87;
  }
  if (!LUA_Value86)
  {
    LUA_StatusTypeDef LUA_Status88 = LUA_AUX_Error(L, "bad argument #%d (%s)", arg, extramsg);
    if (LUA_Status88 != 0)
    {
      return LUA_Status88;
    }
    0;
    return 0;
  }
  int LUA_Value89;
  LUA_StatusTypeDef LUA_Status90 = LUA_GetInfo(&LUA_Value89, L, "nt", &ar);
  if (LUA_Status90 != 0)
  {
    return LUA_Status90;
  }
  LUA_Value89;
  if (arg <= ar.extraargs)
  {
    argword = "extra argument";
  }
  else
  {
    {
      arg -= ar.extraargs;
      if (strcmp(ar.namewhat, "method") == 0)
      {
        {
          arg--;
          if (arg == 0)
          {
            LUA_StatusTypeDef LUA_Status91 = LUA_AUX_Error(L, "calling '%s' on bad self (%s)", ar.name, extramsg);
            if (LUA_Status91 != 0)
            {
              return LUA_Status91;
            }
            0;
            return 0;
          }
        }
      }
      argword = "argument";
    }
  }
  if (ar.name == 0)
  {
    int LUA_Value92;
    LUA_StatusTypeDef LUA_Status93 = LUA_PRIVATE_AUXLIB_Pushglobalfuncname(&LUA_Value92, L, &ar);
    if (LUA_Status93 != 0)
    {
      return LUA_Status93;
    }
    const char *LUA_Value96;
    if (LUA_Value92)
    {
      const char *LUA_Value94;
      LUA_StatusTypeDef LUA_Status95 = LUA_ToLString(&LUA_Value94, L, -1, 0);
      if (LUA_Status95 != 0)
      {
        return LUA_Status95;
      }
      LUA_Value96 = LUA_Value94;
    }
    else
    {
      LUA_Value96 = "?";
    }
    ar.name = LUA_Value96;
  }
  LUA_StatusTypeDef LUA_Status97 = LUA_AUX_Error(L, "bad %s #%d to '%s' (%s)", argword, arg, ar.name, extramsg);
  if (LUA_Status97 != 0)
  {
    return LUA_Status97;
  }
  0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_TypeError(LUA_StateTypeDef *L, int arg, const char *tname)
{
  const char *msg;
  const char *typearg;
  int LUA_Value98;
  LUA_StatusTypeDef LUA_Status99 = LUA_AUX_GetMetaField(&LUA_Value98, L, arg, "__name");
  if (LUA_Status99 != 0)
  {
    return LUA_Status99;
  }
  if (LUA_Value98 == 4)
  {
    const char *LUA_Value100;
    LUA_StatusTypeDef LUA_Status101 = LUA_ToLString(&LUA_Value100, L, -1, 0);
    if (LUA_Status101 != 0)
    {
      return LUA_Status101;
    }
    typearg = LUA_Value100;
  }
  else
  {
    int LUA_Value102;
    LUA_StatusTypeDef LUA_Status103 = LUA_Type(&LUA_Value102, L, arg);
    if (LUA_Status103 != 0)
    {
      return LUA_Status103;
    }
    if (LUA_Value102 == 2)
    {
      typearg = "light userdata";
    }
    else
    {
      int LUA_Value104;
      LUA_StatusTypeDef LUA_Status105 = LUA_Type(&LUA_Value104, L, arg);
      if (LUA_Status105 != 0)
      {
        return LUA_Status105;
      }
      const char *LUA_Value106;
      LUA_StatusTypeDef LUA_Status107 = LUA_TypeName(&LUA_Value106, L, LUA_Value104);
      if (LUA_Status107 != 0)
      {
        return LUA_Status107;
      }
      typearg = LUA_Value106;
    }
  }
  const char *LUA_Value108;
  LUA_StatusTypeDef LUA_Status109 = LUA_PushFstring(&LUA_Value108, L, "%s expected, got %s", tname, typearg);
  if (LUA_Status109 != 0)
  {
    return LUA_Status109;
  }
  msg = LUA_Value108;
  LUA_StatusTypeDef LUA_Status110 = LUA_AUX_ArgError(L, arg, msg);
  if (LUA_Status110 != 0)
  {
    return LUA_Status110;
  }
  0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Tag_error(LUA_StateTypeDef *L, int arg, int tag)
{
  const char *LUA_Value111;
  LUA_StatusTypeDef LUA_Status112 = LUA_TypeName(&LUA_Value111, L, tag);
  if (LUA_Status112 != 0)
  {
    return LUA_Status112;
  }
  LUA_StatusTypeDef LUA_Status113 = LUA_AUX_TypeError(L, arg, LUA_Value111);
  if (LUA_Status113 != 0)
  {
    return LUA_Status113;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Where(LUA_StateTypeDef *L, int level)
{
  LUA_DebugTypeDef ar;
  int LUA_Value114;
  LUA_StatusTypeDef LUA_Status115 = LUA_GetStack(&LUA_Value114, L, level, &ar);
  if (LUA_Status115 != 0)
  {
    return LUA_Status115;
  }
  if (LUA_Value114)
  {
    {
      int LUA_Value116;
      LUA_StatusTypeDef LUA_Status117 = LUA_GetInfo(&LUA_Value116, L, "Sl", &ar);
      if (LUA_Status117 != 0)
      {
        return LUA_Status117;
      }
      LUA_Value116;
      if (ar.currentline > 0)
      {
        {
          const char *LUA_Value118;
          LUA_StatusTypeDef LUA_Status119 = LUA_PushFstring(&LUA_Value118, L, "%s:%d: ", ar.short_src, ar.currentline);
          if (LUA_Status119 != 0)
          {
            return LUA_Status119;
          }
          LUA_Value118;
          return 0;
        }
      }
    }
  }
  const char *LUA_Value120;
  LUA_StatusTypeDef LUA_Status121 = LUA_PushFstring(&LUA_Value120, L, "");
  if (LUA_Status121 != 0)
  {
    return LUA_Status121;
  }
  LUA_Value120;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Error(LUA_StateTypeDef *L, const char *fmt, ...)
{
  int LUA_VaActive = 0;
  va_list argp;
  LUA_VaStart(argp, fmt);
  LUA_VaActive = 1;
  LUA_StatusTypeDef LUA_Status122 = LUA_AUX_Where(L, 1);
  if (LUA_Status122 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status122;
  }
  const char *LUA_Value123;
  LUA_StatusTypeDef LUA_Status124 = LUA_PushVfstring(&LUA_Value123, L, fmt, argp);
  if (LUA_Status124 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status124;
  }
  LUA_Value123;
  LUA_VaEnd(argp);
  LUA_VaActive = 0;
  LUA_StatusTypeDef LUA_Status125 = LUA_Concat(L, 2);
  if (LUA_Status125 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status125;
  }
  LUA_StatusTypeDef LUA_Status126 = LUA_Error(L);
  if (LUA_Status126 != 0)
  {
    if (LUA_VaActive)
      va_end(argp);
    return LUA_Status126;
  }
  0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_FileResult(int *pResult, LUA_StateTypeDef *L, int stat, const char *fname)
{
  int en = errno;
  if (stat)
  {
    {
      LUA_StatusTypeDef LUA_Status127 = LUA_PushBoolean(L, 1);
      if (LUA_Status127 != 0)
      {
        return LUA_Status127;
      }
      *pResult = 1;
      return 0;
    }
  }
  else
  {
    {
      const char *msg;
      LUA_StatusTypeDef LUA_Status128 = LUA_PushNil(L);
      if (LUA_Status128 != 0)
      {
        return LUA_Status128;
      }
      msg = (en != 0) ? (strerror(en)) : ("(no extra info)");
      if (fname)
      {
        const char *LUA_Value129;
        LUA_StatusTypeDef LUA_Status130 = LUA_PushFstring(&LUA_Value129, L, "%s: %s", fname, msg);
        if (LUA_Status130 != 0)
        {
          return LUA_Status130;
        }
        LUA_Value129;
      }
      else
      {
        const char *LUA_Value131;
        LUA_StatusTypeDef LUA_Status132 = LUA_PushString(&LUA_Value131, L, msg);
        if (LUA_Status132 != 0)
        {
          return LUA_Status132;
        }
        LUA_Value131;
      }
      LUA_StatusTypeDef LUA_Status133 = LUA_PushInteger(L, en);
      if (LUA_Status133 != 0)
      {
        return LUA_Status133;
      }
      *pResult = 3;
      return 0;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_ExecResult(int *pResult, LUA_StateTypeDef *L, int stat)
{
  if ((stat != 0) && (errno != 0))
  {
    int LUA_Value134;
    LUA_StatusTypeDef LUA_Status135 = LUA_AUX_FileResult(&LUA_Value134, L, 0, 0);
    if (LUA_Status135 != 0)
    {
      return LUA_Status135;
    }
    *pResult = LUA_Value134;
    return 0;
  }
  else
  {
    {
      const char *what = "exit";
      ;
      if (((*what) == 'e') && (stat == 0))
      {
        LUA_StatusTypeDef LUA_Status136 = LUA_PushBoolean(L, 1);
        if (LUA_Status136 != 0)
        {
          return LUA_Status136;
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status137 = LUA_PushNil(L);
        if (LUA_Status137 != 0)
        {
          return LUA_Status137;
        }
      }
      const char *LUA_Value138;
      LUA_StatusTypeDef LUA_Status139 = LUA_PushString(&LUA_Value138, L, what);
      if (LUA_Status139 != 0)
      {
        return LUA_Status139;
      }
      LUA_Value138;
      LUA_StatusTypeDef LUA_Status140 = LUA_PushInteger(L, stat);
      if (LUA_Status140 != 0)
      {
        return LUA_Status140;
      }
      *pResult = 3;
      return 0;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_NewMetatable(int *pResult, LUA_StateTypeDef *L, const char *tname)
{
  int LUA_Value141;
  LUA_StatusTypeDef LUA_Status142 = LUA_GetField(&LUA_Value141, L, -((2147483647 / 2) + 1000), tname);
  if (LUA_Status142 != 0)
  {
    return LUA_Status142;
  }
  if (LUA_Value141 != 0)
  {
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status143 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status143 != 0)
  {
    return LUA_Status143;
  }
  LUA_StatusTypeDef LUA_Status144 = LUA_CreateTable(L, 0, 2);
  if (LUA_Status144 != 0)
  {
    return LUA_Status144;
  }
  const char *LUA_Value145;
  LUA_StatusTypeDef LUA_Status146 = LUA_PushString(&LUA_Value145, L, tname);
  if (LUA_Status146 != 0)
  {
    return LUA_Status146;
  }
  LUA_Value145;
  LUA_StatusTypeDef LUA_Status147 = LUA_SetField(L, -2, "__name");
  if (LUA_Status147 != 0)
  {
    return LUA_Status147;
  }
  LUA_StatusTypeDef LUA_Status148 = LUA_PushValue(L, -1);
  if (LUA_Status148 != 0)
  {
    return LUA_Status148;
  }
  LUA_StatusTypeDef LUA_Status149 = LUA_SetField(L, -((2147483647 / 2) + 1000), tname);
  if (LUA_Status149 != 0)
  {
    return LUA_Status149;
  }
  *pResult = 1;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_SetMetatable(LUA_StateTypeDef *L, const char *tname)
{
  int LUA_Value150;
  LUA_StatusTypeDef LUA_Status151 = LUA_GetField(&LUA_Value150, L, -((2147483647 / 2) + 1000), tname);
  if (LUA_Status151 != 0)
  {
    return LUA_Status151;
  }
  LUA_Value150;
  int LUA_Value152;
  LUA_StatusTypeDef LUA_Status153 = LUA_SetMetatable(&LUA_Value152, L, -2);
  if (LUA_Status153 != 0)
  {
    return LUA_Status153;
  }
  LUA_Value152;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_TestUdata(void **pResult, LUA_StateTypeDef *L, int ud, const char *tname)
{
  void *LUA_Value154;
  LUA_StatusTypeDef LUA_Status155 = LUA_ToUserdata(&LUA_Value154, L, ud);
  if (LUA_Status155 != 0)
  {
    return LUA_Status155;
  }
  void *p = LUA_Value154;
  if (p != 0)
  {
    {
      int LUA_Value156;
      LUA_StatusTypeDef LUA_Status157 = LUA_GetMetatable(&LUA_Value156, L, ud);
      if (LUA_Status157 != 0)
      {
        return LUA_Status157;
      }
      if (LUA_Value156)
      {
        {
          int LUA_Value158;
          LUA_StatusTypeDef LUA_Status159 = LUA_GetField(&LUA_Value158, L, -((2147483647 / 2) + 1000), tname);
          if (LUA_Status159 != 0)
          {
            return LUA_Status159;
          }
          LUA_Value158;
          int LUA_Value160;
          LUA_StatusTypeDef LUA_Status161 = LUA_RawEqual(&LUA_Value160, L, -1, -2);
          if (LUA_Status161 != 0)
          {
            return LUA_Status161;
          }
          if (!LUA_Value160)
          {
            p = 0;
          }
          LUA_StatusTypeDef LUA_Status162 = LUA_SetTop(L, (-2) - 1);
          if (LUA_Status162 != 0)
          {
            return LUA_Status162;
          }
          *pResult = p;
          return 0;
        }
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckUdata(void **pResult, LUA_StateTypeDef *L, int ud, const char *tname)
{
  void *LUA_Value163;
  LUA_StatusTypeDef LUA_Status164 = LUA_AUX_TestUdata(&LUA_Value163, L, ud, tname);
  if (LUA_Status164 != 0)
  {
    return LUA_Status164;
  }
  void *p = LUA_Value163;
  int LUA_Value166 = !(!__builtin_expect((p != 0) != 0, 1));
  if (!LUA_Value166)
  {
    LUA_StatusTypeDef LUA_Status165 = LUA_AUX_TypeError(L, ud, tname);
    if (LUA_Status165 != 0)
    {
      return LUA_Status165;
    }
    LUA_Value166 = !(!0);
  }
  (void) LUA_Value166;
  *pResult = p;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckOption(int *pResult, LUA_StateTypeDef *L, int arg, const char *def, const char * const lst[])
{
  const char *LUA_Value171;
  if (def)
  {
    const char *LUA_Value167;
    LUA_StatusTypeDef LUA_Status168 = LUA_AUX_OptLString(&LUA_Value167, L, arg, def, 0);
    if (LUA_Status168 != 0)
    {
      return LUA_Status168;
    }
    LUA_Value171 = LUA_Value167;
  }
  else
  {
    const char *LUA_Value169;
    LUA_StatusTypeDef LUA_Status170 = LUA_AUX_CheckLString(&LUA_Value169, L, arg, 0);
    if (LUA_Status170 != 0)
    {
      return LUA_Status170;
    }
    LUA_Value171 = LUA_Value169;
  }
  const char *name = LUA_Value171;
  int i;
  {
    i = 0;
    while (1)
    {
      if (!lst[i])
        break;
      if (strcmp(lst[i], name) == 0)
      {
        *pResult = i;
        return 0;
      }
      LUA_Continue172:
      {
        i++;
      }

    }

  }
  const char *LUA_Value173;
  LUA_StatusTypeDef LUA_Status174 = LUA_PushFstring(&LUA_Value173, L, "invalid option '%s'", name);
  if (LUA_Status174 != 0)
  {
    return LUA_Status174;
  }
  LUA_StatusTypeDef LUA_Status175 = LUA_AUX_ArgError(L, arg, LUA_Value173);
  if (LUA_Status175 != 0)
  {
    return LUA_Status175;
  }
  *pResult = 0;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckStack(LUA_StateTypeDef *L, int space, const char *msg)
{
  int LUA_Value176;
  LUA_StatusTypeDef LUA_Status177 = LUA_CheckStack(&LUA_Value176, L, space);
  if (LUA_Status177 != 0)
  {
    return LUA_Status177;
  }
  if (__builtin_expect((!LUA_Value176) != 0, 0))
  {
    {
      if (msg)
      {
        LUA_StatusTypeDef LUA_Status178 = LUA_AUX_Error(L, "stack overflow (%s)", msg);
        if (LUA_Status178 != 0)
        {
          return LUA_Status178;
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status179 = LUA_AUX_Error(L, "stack overflow");
        if (LUA_Status179 != 0)
        {
          return LUA_Status179;
        }
      }
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckType(LUA_StateTypeDef *L, int arg, int t)
{
  int LUA_Value180;
  LUA_StatusTypeDef LUA_Status181 = LUA_Type(&LUA_Value180, L, arg);
  if (LUA_Status181 != 0)
  {
    return LUA_Status181;
  }
  if (__builtin_expect((LUA_Value180 != t) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status182 = LUA_PRIVATE_AUXLIB_Tag_error(L, arg, t);
    if (LUA_Status182 != 0)
    {
      return LUA_Status182;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckAny(LUA_StateTypeDef *L, int arg)
{
  int LUA_Value183;
  LUA_StatusTypeDef LUA_Status184 = LUA_Type(&LUA_Value183, L, arg);
  if (LUA_Status184 != 0)
  {
    return LUA_Status184;
  }
  if (__builtin_expect((LUA_Value183 == (-1)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status185 = LUA_AUX_ArgError(L, arg, "value expected");
    if (LUA_Status185 != 0)
    {
      return LUA_Status185;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckLString(const char **pResult, LUA_StateTypeDef *L, int arg, size_t *len)
{
  const char *LUA_Value186;
  LUA_StatusTypeDef LUA_Status187 = LUA_ToLString(&LUA_Value186, L, arg, len);
  if (LUA_Status187 != 0)
  {
    return LUA_Status187;
  }
  const char *s = LUA_Value186;
  if (__builtin_expect((!s) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status188 = LUA_PRIVATE_AUXLIB_Tag_error(L, arg, 4);
    if (LUA_Status188 != 0)
    {
      return LUA_Status188;
    }
  }
  *pResult = s;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_OptLString(const char **pResult, LUA_StateTypeDef *L, int arg, const char *def, size_t *len)
{
  int LUA_Value189;
  LUA_StatusTypeDef LUA_Status190 = LUA_Type(&LUA_Value189, L, arg);
  if (LUA_Status190 != 0)
  {
    return LUA_Status190;
  }
  if (LUA_Value189 <= 0)
  {
    {
      if (len)
      {
        *len = (def) ? (strlen(def)) : (0);
      }
      *pResult = def;
      return 0;
    }
  }
  else
  {
    const char *LUA_Value191;
    LUA_StatusTypeDef LUA_Status192 = LUA_AUX_CheckLString(&LUA_Value191, L, arg, len);
    if (LUA_Status192 != 0)
    {
      return LUA_Status192;
    }
    *pResult = LUA_Value191;
    return 0;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckNumber(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int arg)
{
  int isnum;
  LUA_NumberTypeDef LUA_Value193;
  LUA_StatusTypeDef LUA_Status194 = LUA_ToNumberX(&LUA_Value193, L, arg, &isnum);
  if (LUA_Status194 != 0)
  {
    return LUA_Status194;
  }
  LUA_NumberTypeDef d = LUA_Value193;
  if (__builtin_expect((!isnum) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status195 = LUA_PRIVATE_AUXLIB_Tag_error(L, arg, 3);
    if (LUA_Status195 != 0)
    {
      return LUA_Status195;
    }
  }
  *pResult = d;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_OptNumber(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int arg, LUA_NumberTypeDef def)
{
  int LUA_Value196;
  LUA_StatusTypeDef LUA_Status197 = LUA_Type(&LUA_Value196, L, arg);
  if (LUA_Status197 != 0)
  {
    return LUA_Status197;
  }
  LUA_NumberTypeDef LUA_Value200;
  if (LUA_Value196 <= 0)
  {
    LUA_Value200 = def;
  }
  else
  {
    LUA_NumberTypeDef LUA_Value198;
    LUA_StatusTypeDef LUA_Status199 = LUA_AUX_CheckNumber(&LUA_Value198, L, arg);
    if (LUA_Status199 != 0)
    {
      return LUA_Status199;
    }
    LUA_Value200 = LUA_Value198;
  }
  *pResult = LUA_Value200;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Interror(LUA_StateTypeDef *L, int arg)
{
  int LUA_Value201;
  LUA_StatusTypeDef LUA_Status202 = LUA_IsNumber(&LUA_Value201, L, arg);
  if (LUA_Status202 != 0)
  {
    return LUA_Status202;
  }
  if (LUA_Value201)
  {
    LUA_StatusTypeDef LUA_Status203 = LUA_AUX_ArgError(L, arg, "number has no integer representation");
    if (LUA_Status203 != 0)
    {
      return LUA_Status203;
    }
  }
  else
  {
    LUA_StatusTypeDef LUA_Status204 = LUA_PRIVATE_AUXLIB_Tag_error(L, arg, 3);
    if (LUA_Status204 != 0)
    {
      return LUA_Status204;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckInteger(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int arg)
{
  int isnum;
  LUA_IntegerTypeDef LUA_Value205;
  LUA_StatusTypeDef LUA_Status206 = LUA_ToIntegerX(&LUA_Value205, L, arg, &isnum);
  if (LUA_Status206 != 0)
  {
    return LUA_Status206;
  }
  LUA_IntegerTypeDef d = LUA_Value205;
  if (__builtin_expect((!isnum) != 0, 0))
  {
    {
      LUA_StatusTypeDef LUA_Status207 = LUA_PRIVATE_AUXLIB_Interror(L, arg);
      if (LUA_Status207 != 0)
      {
        return LUA_Status207;
      }
    }
  }
  *pResult = d;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_OptInteger(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int arg, LUA_IntegerTypeDef def)
{
  int LUA_Value208;
  LUA_StatusTypeDef LUA_Status209 = LUA_Type(&LUA_Value208, L, arg);
  if (LUA_Status209 != 0)
  {
    return LUA_Status209;
  }
  LUA_IntegerTypeDef LUA_Value212;
  if (LUA_Value208 <= 0)
  {
    LUA_Value212 = def;
  }
  else
  {
    LUA_IntegerTypeDef LUA_Value210;
    LUA_StatusTypeDef LUA_Status211 = LUA_AUX_CheckInteger(&LUA_Value210, L, arg);
    if (LUA_Status211 != 0)
    {
      return LUA_Status211;
    }
    LUA_Value212 = LUA_Value210;
  }
  *pResult = LUA_Value212;
  return 0;
  return 0;
}


typedef struct LUA_UBoxTypeDef
{
  void *box;
  size_t bsize;
} LUA_UBoxTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Resizebox(void **pResult, LUA_StateTypeDef *L, int idx, size_t newsize)
{
  void *LUA_Value213;
  LUA_StatusTypeDef LUA_Status214 = LUA_ToUserdata(&LUA_Value213, L, idx);
  if (LUA_Status214 != 0)
  {
    return LUA_Status214;
  }
  LUA_UBoxTypeDef *box = (LUA_UBoxTypeDef *) LUA_Value213;
  if (box->bsize == newsize)
  {
    *pResult = box->box;
    return 0;
  }
  else
  {
    {
      void *ud;
      LUA_AllocTypeDef LUA_Value215;
      LUA_StatusTypeDef LUA_Status216 = LUA_GetAllocF(&LUA_Value215, L, &ud);
      if (LUA_Status216 != 0)
      {
        return LUA_Status216;
      }
      LUA_AllocTypeDef allocf = LUA_Value215;
      void *temp = allocf(ud, box->box, box->bsize, newsize);
      if (__builtin_expect(((temp == 0) && (newsize > 0)) != 0, 0))
      {
        {
          const char *LUA_Value217;
          LUA_StatusTypeDef LUA_Status218 = LUA_PushString(&LUA_Value217, L, "not enough memory");
          if (LUA_Status218 != 0)
          {
            return LUA_Status218;
          }
          LUA_Value217;
          LUA_StatusTypeDef LUA_Status219 = LUA_Error(L);
          if (LUA_Status219 != 0)
          {
            return LUA_Status219;
          }
        }
      }
      box->box = temp;
      box->bsize = newsize;
      *pResult = temp;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Boxgc(int *pResult, LUA_StateTypeDef *L)
{
  void *LUA_Value220;
  LUA_StatusTypeDef LUA_Status221 = LUA_PRIVATE_AUXLIB_Resizebox(&LUA_Value220, L, 1, 0);
  if (LUA_Status221 != 0)
  {
    return LUA_Status221;
  }
  LUA_Value220;
  *pResult = 0;
  return 0;
  return 0;
}


static const LUA_AuxRegTypeDef boxmt[] = {{"__gc", LUA_PRIVATE_AUXLIB_Boxgc}, {"__close", LUA_PRIVATE_AUXLIB_Boxgc}, {0, 0}};
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_GetBoxMT(LUA_StateTypeDef *L)
{
  const char *BOXMT = "_UBOX*";
  int LUA_Value222;
  LUA_StatusTypeDef LUA_Status223 = LUA_GetField(&LUA_Value222, L, -((2147483647 / 2) + 1000), BOXMT);
  if (LUA_Status223 != 0)
  {
    return LUA_Status223;
  }
  if (LUA_Value222 == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status224 = LUA_CreateTable(L, 0, ((sizeof(boxmt)) / (sizeof(boxmt[0]))) - 1);
      if (LUA_Status224 != 0)
      {
        return LUA_Status224;
      }
      LUA_StatusTypeDef LUA_Status225 = LUA_AUX_SetFunctions(L, boxmt, 0);
      if (LUA_Status225 != 0)
      {
        return LUA_Status225;
      }
      LUA_StatusTypeDef LUA_Status226 = LUA_Copy(L, -1, -2);
      if (LUA_Status226 != 0)
      {
        return LUA_Status226;
      }
      LUA_StatusTypeDef LUA_Status227 = LUA_SetField(L, -((2147483647 / 2) + 1000), BOXMT);
      if (LUA_Status227 != 0)
      {
        return LUA_Status227;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Newbox(LUA_StateTypeDef *L)
{
  void *LUA_Value228;
  LUA_StatusTypeDef LUA_Status229 = LUA_NewUserdataUV(&LUA_Value228, L, sizeof(LUA_UBoxTypeDef), 0);
  if (LUA_Status229 != 0)
  {
    return LUA_Status229;
  }
  LUA_UBoxTypeDef *box = (LUA_UBoxTypeDef *) LUA_Value228;
  box->box = 0;
  box->bsize = 0;
  LUA_StatusTypeDef LUA_Status230 = LUA_PRIVATE_AUXLIB_GetBoxMT(L);
  if (LUA_Status230 != 0)
  {
    return LUA_Status230;
  }
  int LUA_Value231;
  LUA_StatusTypeDef LUA_Status232 = LUA_SetMetatable(&LUA_Value231, L, -2);
  if (LUA_Status232 != 0)
  {
    return LUA_Status232;
  }
  LUA_Value231;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Newbuffsize(size_t *pResult, LUA_AuxBufferTypeDef *B, size_t sz)
{
  size_t newsize = B->size;
  if (__builtin_expect((sz >= ((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) - B->n)) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status233 = LUA_AUX_Error(B->L, "resulting string too large");
    if (LUA_Status233 != 0)
    {
      return LUA_Status233;
    }
    *pResult = (size_t) 0;
    return 0;
  }
  if (newsize <= (((((sizeof(size_t)) < (sizeof(LUA_IntegerTypeDef))) ? ((size_t) (~((size_t) 0))) : ((size_t) 9223372036854775807LL)) / 3) * 2))
  {
    newsize += newsize >> 1;
  }
  if (newsize < ((B->n + sz) + 1))
  {
    newsize = (B->n + sz) + 1;
  }
  *pResult = newsize;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Prepbuffsize(char **pResult, LUA_AuxBufferTypeDef *B, size_t sz, int boxidx)
{
  (void) 0;
  if ((B->size - B->n) >= sz)
  {
    *pResult = B->b + B->n;
    return 0;
  }
  else
  {
    {
      LUA_StateTypeDef *L = B->L;
      char *newbuff;
      size_t LUA_Value234;
      LUA_StatusTypeDef LUA_Status235 = LUA_PRIVATE_AUXLIB_Newbuffsize(&LUA_Value234, B, sz);
      if (LUA_Status235 != 0)
      {
        return LUA_Status235;
      }
      size_t newsize = LUA_Value234;
      if (B->b != B->init.b)
      {
        void *LUA_Value236;
        LUA_StatusTypeDef LUA_Status237 = LUA_PRIVATE_AUXLIB_Resizebox(&LUA_Value236, L, boxidx, newsize);
        if (LUA_Status237 != 0)
        {
          return LUA_Status237;
        }
        newbuff = (char *) LUA_Value236;
      }
      else
      {
        {
          LUA_StatusTypeDef LUA_Status238 = LUA_Rotate(L, boxidx, -1);
          if (LUA_Status238 != 0)
          {
            return LUA_Status238;
          }
          0;
          LUA_StatusTypeDef LUA_Status239 = LUA_SetTop(L, (-1) - 1);
          if (LUA_Status239 != 0)
          {
            return LUA_Status239;
          }
          LUA_StatusTypeDef LUA_Status240 = LUA_PRIVATE_AUXLIB_Newbox(L);
          if (LUA_Status240 != 0)
          {
            return LUA_Status240;
          }
          LUA_StatusTypeDef LUA_Status241 = LUA_Rotate(L, boxidx, 1);
          if (LUA_Status241 != 0)
          {
            return LUA_Status241;
          }
          LUA_StatusTypeDef LUA_Status242 = LUA_ToClose(L, boxidx);
          if (LUA_Status242 != 0)
          {
            return LUA_Status242;
          }
          void *LUA_Value243;
          LUA_StatusTypeDef LUA_Status244 = LUA_PRIVATE_AUXLIB_Resizebox(&LUA_Value243, L, boxidx, newsize);
          if (LUA_Status244 != 0)
          {
            return LUA_Status244;
          }
          newbuff = (char *) LUA_Value243;
          memcpy(newbuff, B->b, B->n * (sizeof(char)));
        }
      }
      B->b = newbuff;
      B->size = newsize;
      *pResult = newbuff + B->n;
      return 0;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_PrepBuffSize(char **pResult, LUA_AuxBufferTypeDef *B, size_t sz)
{
  char *LUA_Value245;
  LUA_StatusTypeDef LUA_Status246 = LUA_PRIVATE_AUXLIB_Prepbuffsize(&LUA_Value245, B, sz, -1);
  if (LUA_Status246 != 0)
  {
    return LUA_Status246;
  }
  *pResult = LUA_Value245;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_AddLString(LUA_AuxBufferTypeDef *B, const char *s, size_t l)
{
  if (l > 0)
  {
    {
      char *LUA_Value247;
      LUA_StatusTypeDef LUA_Status248 = LUA_PRIVATE_AUXLIB_Prepbuffsize(&LUA_Value247, B, l, -1);
      if (LUA_Status248 != 0)
      {
        return LUA_Status248;
      }
      char *b = LUA_Value247;
      memcpy(b, s, l * (sizeof(char)));
      B->n += l;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_AddString(LUA_AuxBufferTypeDef *B, const char *s)
{
  LUA_StatusTypeDef LUA_Status249 = LUA_AUX_AddLString(B, s, strlen(s));
  if (LUA_Status249 != 0)
  {
    return LUA_Status249;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_PushResult(LUA_AuxBufferTypeDef *B)
{
  LUA_StateTypeDef *L = B->L;
  (void) 0;
  if (!(B->b != B->init.b))
  {
    const char *LUA_Value250;
    LUA_StatusTypeDef LUA_Status251 = LUA_PushLString(&LUA_Value250, L, B->b, B->n);
    if (LUA_Status251 != 0)
    {
      return LUA_Status251;
    }
    LUA_Value250;
  }
  else
  {
    {
      void *LUA_Value252;
      LUA_StatusTypeDef LUA_Status253 = LUA_ToUserdata(&LUA_Value252, L, -1);
      if (LUA_Status253 != 0)
      {
        return LUA_Status253;
      }
      LUA_UBoxTypeDef *box = (LUA_UBoxTypeDef *) LUA_Value252;
      void *ud;
      LUA_AllocTypeDef LUA_Value254;
      LUA_StatusTypeDef LUA_Status255 = LUA_GetAllocF(&LUA_Value254, L, &ud);
      if (LUA_Status255 != 0)
      {
        return LUA_Status255;
      }
      LUA_AllocTypeDef allocf = LUA_Value254;
      size_t len = B->n;
      char *s;
      void *LUA_Value256;
      LUA_StatusTypeDef LUA_Status257 = LUA_PRIVATE_AUXLIB_Resizebox(&LUA_Value256, L, -1, len + 1);
      if (LUA_Status257 != 0)
      {
        return LUA_Status257;
      }
      LUA_Value256;
      s = (char *) box->box;
      s[len] = '\0';
      box->bsize = 0;
      box->box = 0;
      const char *LUA_Value258;
      LUA_StatusTypeDef LUA_Status259 = LUA_PushExternalString(&LUA_Value258, L, s, len, allocf, ud);
      if (LUA_Status259 != 0)
      {
        return LUA_Status259;
      }
      LUA_Value258;
      LUA_StatusTypeDef LUA_Status260 = LUA_CloseSlot(L, -2);
      if (LUA_Status260 != 0)
      {
        return LUA_Status260;
      }
      int LUA_Value261;
      LUA_StatusTypeDef LUA_Status262 = LUA_GC(&LUA_Value261, L, 5, len);
      if (LUA_Status262 != 0)
      {
        return LUA_Status262;
      }
      LUA_Value261;
    }
  }
  LUA_StatusTypeDef LUA_Status263 = LUA_Rotate(L, -2, -1);
  if (LUA_Status263 != 0)
  {
    return LUA_Status263;
  }
  0;
  LUA_StatusTypeDef LUA_Status264 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status264 != 0)
  {
    return LUA_Status264;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_PushResultSize(LUA_AuxBufferTypeDef *B, size_t sz)
{
  B->n += sz;
  LUA_StatusTypeDef LUA_Status265 = LUA_AUX_PushResult(B);
  if (LUA_Status265 != 0)
  {
    return LUA_Status265;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_AddValue(LUA_AuxBufferTypeDef *B)
{
  LUA_StateTypeDef *L = B->L;
  size_t len;
  const char *LUA_Value266;
  LUA_StatusTypeDef LUA_Status267 = LUA_ToLString(&LUA_Value266, L, -1, &len);
  if (LUA_Status267 != 0)
  {
    return LUA_Status267;
  }
  const char *s = LUA_Value266;
  char *LUA_Value268;
  LUA_StatusTypeDef LUA_Status269 = LUA_PRIVATE_AUXLIB_Prepbuffsize(&LUA_Value268, B, len, -2);
  if (LUA_Status269 != 0)
  {
    return LUA_Status269;
  }
  char *b = LUA_Value268;
  memcpy(b, s, len * (sizeof(char)));
  B->n += len;
  LUA_StatusTypeDef LUA_Status270 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status270 != 0)
  {
    return LUA_Status270;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_BuffInit(LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *B)
{
  B->L = L;
  B->b = B->init.b;
  B->n = 0;
  B->size = (int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef)));
  LUA_StatusTypeDef LUA_Status271 = LUA_PushLightUserdata(L, (void *) B);
  if (LUA_Status271 != 0)
  {
    return LUA_Status271;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_BuffInitSize(char **pResult, LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *B, size_t sz)
{
  LUA_StatusTypeDef LUA_Status272 = LUA_AUX_BuffInit(L, B);
  if (LUA_Status272 != 0)
  {
    return LUA_Status272;
  }
  char *LUA_Value273;
  LUA_StatusTypeDef LUA_Status274 = LUA_PRIVATE_AUXLIB_Prepbuffsize(&LUA_Value273, B, sz, -1);
  if (LUA_Status274 != 0)
  {
    return LUA_Status274;
  }
  *pResult = LUA_Value273;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Ref(int *pResult, LUA_StateTypeDef *L, int t)
{
  int ref;
  int LUA_Value275;
  LUA_StatusTypeDef LUA_Status276 = LUA_Type(&LUA_Value275, L, -1);
  if (LUA_Status276 != 0)
  {
    return LUA_Status276;
  }
  if (LUA_Value275 == 0)
  {
    {
      LUA_StatusTypeDef LUA_Status277 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status277 != 0)
      {
        return LUA_Status277;
      }
      *pResult = -1;
      return 0;
    }
  }
  int LUA_Value278;
  LUA_StatusTypeDef LUA_Status279 = LUA_AbsIndex(&LUA_Value278, L, t);
  if (LUA_Status279 != 0)
  {
    return LUA_Status279;
  }
  t = LUA_Value278;
  int LUA_Value280;
  LUA_StatusTypeDef LUA_Status281 = LUA_RawGetI(&LUA_Value280, L, t, 1);
  if (LUA_Status281 != 0)
  {
    return LUA_Status281;
  }
  if (LUA_Value280 == 3)
  {
    LUA_IntegerTypeDef LUA_Value282;
    LUA_StatusTypeDef LUA_Status283 = LUA_ToIntegerX(&LUA_Value282, L, -1, 0);
    if (LUA_Status283 != 0)
    {
      return LUA_Status283;
    }
    ref = (int) LUA_Value282;
  }
  else
  {
    {
      (void) 0;
      ref = 0;
      LUA_StatusTypeDef LUA_Status284 = LUA_PushInteger(L, 0);
      if (LUA_Status284 != 0)
      {
        return LUA_Status284;
      }
      LUA_StatusTypeDef LUA_Status285 = LUA_RawSetI(L, t, 1);
      if (LUA_Status285 != 0)
      {
        return LUA_Status285;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status286 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status286 != 0)
  {
    return LUA_Status286;
  }
  if (ref != 0)
  {
    {
      int LUA_Value287;
      LUA_StatusTypeDef LUA_Status288 = LUA_RawGetI(&LUA_Value287, L, t, ref);
      if (LUA_Status288 != 0)
      {
        return LUA_Status288;
      }
      LUA_Value287;
      LUA_StatusTypeDef LUA_Status289 = LUA_RawSetI(L, t, 1);
      if (LUA_Status289 != 0)
      {
        return LUA_Status289;
      }
    }
  }
  else
  {
    LUA_UnsignedTypeDef LUA_Value290;
    LUA_StatusTypeDef LUA_Status291 = LUA_Rawlen(&LUA_Value290, L, t);
    if (LUA_Status291 != 0)
    {
      return LUA_Status291;
    }
    ref = ((int) LUA_Value290) + 1;
  }
  LUA_StatusTypeDef LUA_Status292 = LUA_RawSetI(L, t, ref);
  if (LUA_Status292 != 0)
  {
    return LUA_Status292;
  }
  *pResult = ref;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Unref(LUA_StateTypeDef *L, int t, int ref)
{
  if (ref >= 0)
  {
    {
      int LUA_Value293;
      LUA_StatusTypeDef LUA_Status294 = LUA_AbsIndex(&LUA_Value293, L, t);
      if (LUA_Status294 != 0)
      {
        return LUA_Status294;
      }
      t = LUA_Value293;
      int LUA_Value295;
      LUA_StatusTypeDef LUA_Status296 = LUA_RawGetI(&LUA_Value295, L, t, 1);
      if (LUA_Status296 != 0)
      {
        return LUA_Status296;
      }
      LUA_Value295;
      (void) 0;
      LUA_StatusTypeDef LUA_Status297 = LUA_RawSetI(L, t, ref);
      if (LUA_Status297 != 0)
      {
        return LUA_Status297;
      }
      LUA_StatusTypeDef LUA_Status298 = LUA_PushInteger(L, ref);
      if (LUA_Status298 != 0)
      {
        return LUA_Status298;
      }
      LUA_StatusTypeDef LUA_Status299 = LUA_RawSetI(L, t, 1);
      if (LUA_Status299 != 0)
      {
        return LUA_Status299;
      }
    }
  }
  return 0;
}


typedef struct LUA_LoadFTypeDef
{
  unsigned n;
  FILE *f;
  char buff[1024];
} LUA_LoadFTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_GetF(const char **pResult, LUA_StateTypeDef *L, void *ud, size_t *size)
{
  LUA_LoadFTypeDef *lf = (LUA_LoadFTypeDef *) ud;
  (void) L;
  if (lf->n > 0)
  {
    {
      *size = lf->n;
      lf->n = 0;
    }
  }
  else
  {
    {
      if (feof(lf->f))
      {
        *pResult = 0;
        return 0;
      }
      *size = fread(lf->buff, 1, sizeof(lf->buff), lf->f);
    }
  }
  *pResult = lf->buff;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Errfile(int *pResult, LUA_StateTypeDef *L, const char *what, int fnameindex)
{
  int err = errno;
  const char *LUA_Value300;
  LUA_StatusTypeDef LUA_Status301 = LUA_ToLString(&LUA_Value300, L, fnameindex, 0);
  if (LUA_Status301 != 0)
  {
    return LUA_Status301;
  }
  const char *filename = LUA_Value300 + 1;
  if (err != 0)
  {
    const char *LUA_Value302;
    LUA_StatusTypeDef LUA_Status303 = LUA_PushFstring(&LUA_Value302, L, "cannot %s %s: %s", what, filename, strerror(err));
    if (LUA_Status303 != 0)
    {
      return LUA_Status303;
    }
    LUA_Value302;
  }
  else
  {
    const char *LUA_Value304;
    LUA_StatusTypeDef LUA_Status305 = LUA_PushFstring(&LUA_Value304, L, "cannot %s %s", what, filename);
    if (LUA_Status305 != 0)
    {
      return LUA_Status305;
    }
    LUA_Value304;
  }
  LUA_StatusTypeDef LUA_Status306 = LUA_Rotate(L, fnameindex, -1);
  if (LUA_Status306 != 0)
  {
    return LUA_Status306;
  }
  0;
  LUA_StatusTypeDef LUA_Status307 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status307 != 0)
  {
    return LUA_Status307;
  }
  *pResult = 5 + 1;
  return 0;
  return 0;
}


static int LUA_PRIVATE_AUXLIB_SkipBOM(FILE *f)
{
  int c = getc(f);
  if (((c == 0xEF) && (getc(f) == 0xBB)) && (getc(f) == 0xBF))
  {
    return getc(f);
  }
  else
  {
    return c;
  }
}


static int LUA_PRIVATE_AUXLIB_Skipcomment(FILE *f, int *cp)
{
  int c = *cp = LUA_PRIVATE_AUXLIB_SkipBOM(f);
  if (c == '#')
  {
    {
      while (1)
      {
        {
          c = getc(f);
        }
        LUA_Continue308:
        {
          if (!((c != EOF) && (c != '\n')))
            break;
        }

      }

      *cp = getc(f);
      return 1;
    }
  }
  else
  {
    return 0;
  }
}


extern LUA_StatusTypeDef LUA_AUX_LoadFileX(int *pResult, LUA_StateTypeDef *L, const char *filename, const char *mode)
{
  LUA_LoadFTypeDef lf;
  int status;
  int readstatus;
  int c;
  int LUA_Value309;
  LUA_StatusTypeDef LUA_Status310 = LUA_GetTop(&LUA_Value309, L);
  if (LUA_Status310 != 0)
  {
    return LUA_Status310;
  }
  int fnameindex = LUA_Value309 + 1;
  if (filename == 0)
  {
    {
      const char *LUA_Value311;
      LUA_StatusTypeDef LUA_Status312 = LUA_PushString(&LUA_Value311, L, "=stdin");
      if (LUA_Status312 != 0)
      {
        return LUA_Status312;
      }
      LUA_Value311;
      lf.f = stdin;
    }
  }
  else
  {
    {
      const char *LUA_Value313;
      LUA_StatusTypeDef LUA_Status314 = LUA_PushFstring(&LUA_Value313, L, "@%s", filename);
      if (LUA_Status314 != 0)
      {
        return LUA_Status314;
      }
      LUA_Value313;
      errno = 0;
      lf.f = fopen(filename, "r");
      if (lf.f == 0)
      {
        int LUA_Value315;
        LUA_StatusTypeDef LUA_Status316 = LUA_PRIVATE_AUXLIB_Errfile(&LUA_Value315, L, "open", fnameindex);
        if (LUA_Status316 != 0)
        {
          return LUA_Status316;
        }
        *pResult = LUA_Value315;
        return 0;
      }
    }
  }
  lf.n = 0;
  if (LUA_PRIVATE_AUXLIB_Skipcomment(lf.f, &c))
  {
    lf.buff[lf.n++] = '\n';
  }
  if (c == "\x1bLua"[0])
  {
    {
      lf.n = 0;
      if (filename)
      {
        {
          errno = 0;
          lf.f = freopen(filename, "rb", lf.f);
          if (lf.f == 0)
          {
            int LUA_Value317;
            LUA_StatusTypeDef LUA_Status318 = LUA_PRIVATE_AUXLIB_Errfile(&LUA_Value317, L, "reopen", fnameindex);
            if (LUA_Status318 != 0)
            {
              return LUA_Status318;
            }
            *pResult = LUA_Value317;
            return 0;
          }
          LUA_PRIVATE_AUXLIB_Skipcomment(lf.f, &c);
        }
      }
    }
  }
  if (c != EOF)
  {
    lf.buff[lf.n++] = (char) c;
  }
  const char *LUA_Value319;
  LUA_StatusTypeDef LUA_Status320 = LUA_ToLString(&LUA_Value319, L, -1, 0);
  if (LUA_Status320 != 0)
  {
    return LUA_Status320;
  }
  int LUA_Value321;
  LUA_StatusTypeDef LUA_Status322 = LUA_Load(&LUA_Value321, L, LUA_PRIVATE_AUXLIB_GetF, &lf, LUA_Value319, mode);
  if (LUA_Status322 != 0)
  {
    return LUA_Status322;
  }
  status = LUA_Value321;
  readstatus = ferror(lf.f);
  errno = 0;
  if (filename)
  {
    fclose(lf.f);
  }
  if (readstatus)
  {
    {
      LUA_StatusTypeDef LUA_Status323 = LUA_SetTop(L, fnameindex);
      if (LUA_Status323 != 0)
      {
        return LUA_Status323;
      }
      int LUA_Value324;
      LUA_StatusTypeDef LUA_Status325 = LUA_PRIVATE_AUXLIB_Errfile(&LUA_Value324, L, "read", fnameindex);
      if (LUA_Status325 != 0)
      {
        return LUA_Status325;
      }
      *pResult = LUA_Value324;
      return 0;
    }
  }
  LUA_StatusTypeDef LUA_Status326 = LUA_Rotate(L, fnameindex, -1);
  if (LUA_Status326 != 0)
  {
    return LUA_Status326;
  }
  0;
  LUA_StatusTypeDef LUA_Status327 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status327 != 0)
  {
    return LUA_Status327;
  }
  *pResult = status;
  return 0;
  return 0;
}


typedef struct LUA_LoadSTypeDef
{
  const char *s;
  size_t size;
} LUA_LoadSTypeDef;
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_GetS(const char **pResult, LUA_StateTypeDef *L, void *ud, size_t *size)
{
  LUA_LoadSTypeDef *ls = (LUA_LoadSTypeDef *) ud;
  (void) L;
  if (ls->size == 0)
  {
    *pResult = 0;
    return 0;
  }
  *size = ls->size;
  ls->size = 0;
  *pResult = ls->s;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_LoadBufferX(int *pResult, LUA_StateTypeDef *L, const char *buff, size_t size, const char *name, const char *mode)
{
  LUA_LoadSTypeDef ls;
  ls.s = buff;
  ls.size = size;
  int LUA_Value328;
  LUA_StatusTypeDef LUA_Status329 = LUA_Load(&LUA_Value328, L, LUA_PRIVATE_AUXLIB_GetS, &ls, name, mode);
  if (LUA_Status329 != 0)
  {
    return LUA_Status329;
  }
  *pResult = LUA_Value328;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_LoadString(int *pResult, LUA_StateTypeDef *L, const char *s)
{
  int LUA_Value330;
  LUA_StatusTypeDef LUA_Status331 = LUA_AUX_LoadBufferX(&LUA_Value330, L, s, strlen(s), s, "t");
  if (LUA_Status331 != 0)
  {
    return LUA_Status331;
  }
  *pResult = LUA_Value330;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_GetMetaField(int *pResult, LUA_StateTypeDef *L, int obj, const char *event)
{
  int LUA_Value332;
  LUA_StatusTypeDef LUA_Status333 = LUA_GetMetatable(&LUA_Value332, L, obj);
  if (LUA_Status333 != 0)
  {
    return LUA_Status333;
  }
  if (!LUA_Value332)
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      int tt;
      const char *LUA_Value334;
      LUA_StatusTypeDef LUA_Status335 = LUA_PushString(&LUA_Value334, L, event);
      if (LUA_Status335 != 0)
      {
        return LUA_Status335;
      }
      LUA_Value334;
      int LUA_Value336;
      LUA_StatusTypeDef LUA_Status337 = LUA_RawGet(&LUA_Value336, L, -2);
      if (LUA_Status337 != 0)
      {
        return LUA_Status337;
      }
      tt = LUA_Value336;
      if (tt == 0)
      {
        LUA_StatusTypeDef LUA_Status338 = LUA_SetTop(L, (-2) - 1);
        if (LUA_Status338 != 0)
        {
          return LUA_Status338;
        }
      }
      else
      {
        LUA_StatusTypeDef LUA_Status339 = LUA_Rotate(L, -2, -1);
        if (LUA_Status339 != 0)
        {
          return LUA_Status339;
        }
        0;
        LUA_StatusTypeDef LUA_Status340 = LUA_SetTop(L, (-1) - 1);
        if (LUA_Status340 != 0)
        {
          return LUA_Status340;
        }
      }
      *pResult = tt;
      return 0;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CallMeta(int *pResult, LUA_StateTypeDef *L, int obj, const char *event)
{
  int LUA_Value341;
  LUA_StatusTypeDef LUA_Status342 = LUA_AbsIndex(&LUA_Value341, L, obj);
  if (LUA_Status342 != 0)
  {
    return LUA_Status342;
  }
  obj = LUA_Value341;
  int LUA_Value343;
  LUA_StatusTypeDef LUA_Status344 = LUA_AUX_GetMetaField(&LUA_Value343, L, obj, event);
  if (LUA_Status344 != 0)
  {
    return LUA_Status344;
  }
  if (LUA_Value343 == 0)
  {
    *pResult = 0;
    return 0;
  }
  LUA_StatusTypeDef LUA_Status345 = LUA_PushValue(L, obj);
  if (LUA_Status345 != 0)
  {
    return LUA_Status345;
  }
  LUA_StatusTypeDef LUA_Status346 = LUA_CallK(L, 1, 1, 0, 0);
  if (LUA_Status346 != 0)
  {
    return LUA_Status346;
  }
  *pResult = 1;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Len(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int idx)
{
  LUA_IntegerTypeDef l;
  int isnum;
  LUA_StatusTypeDef LUA_Status347 = LUA_Len(L, idx);
  if (LUA_Status347 != 0)
  {
    return LUA_Status347;
  }
  LUA_IntegerTypeDef LUA_Value348;
  LUA_StatusTypeDef LUA_Status349 = LUA_ToIntegerX(&LUA_Value348, L, -1, &isnum);
  if (LUA_Status349 != 0)
  {
    return LUA_Status349;
  }
  l = LUA_Value348;
  if (__builtin_expect((!isnum) != 0, 0))
  {
    LUA_StatusTypeDef LUA_Status350 = LUA_AUX_Error(L, "object length is not an integer");
    if (LUA_Status350 != 0)
    {
      return LUA_Status350;
    }
  }
  LUA_StatusTypeDef LUA_Status351 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status351 != 0)
  {
    return LUA_Status351;
  }
  *pResult = l;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_ToLString(const char **pResult, LUA_StateTypeDef *L, int idx, size_t *len)
{
  int LUA_Value352;
  LUA_StatusTypeDef LUA_Status353 = LUA_AbsIndex(&LUA_Value352, L, idx);
  if (LUA_Status353 != 0)
  {
    return LUA_Status353;
  }
  idx = LUA_Value352;
  int LUA_Value354;
  LUA_StatusTypeDef LUA_Status355 = LUA_AUX_CallMeta(&LUA_Value354, L, idx, "__tostring");
  if (LUA_Status355 != 0)
  {
    return LUA_Status355;
  }
  if (LUA_Value354)
  {
    {
      int LUA_Value356;
      LUA_StatusTypeDef LUA_Status357 = LUA_IsString(&LUA_Value356, L, -1);
      if (LUA_Status357 != 0)
      {
        return LUA_Status357;
      }
      if (!LUA_Value356)
      {
        LUA_StatusTypeDef LUA_Status358 = LUA_AUX_Error(L, "'__tostring' must return a string");
        if (LUA_Status358 != 0)
        {
          return LUA_Status358;
        }
      }
    }
  }
  else
  {
    {
      int LUA_Value359;
      LUA_StatusTypeDef LUA_Status360 = LUA_Type(&LUA_Value359, L, idx);
      if (LUA_Status360 != 0)
      {
        return LUA_Status360;
      }
      switch (LUA_Value359)
      {
        {
          case 3:
            ;
          {
            char buff[64];
            unsigned LUA_Value361;
            LUA_StatusTypeDef LUA_Status362 = LUA_NumberToCstring(&LUA_Value361, L, idx, buff);
            if (LUA_Status362 != 0)
            {
              return LUA_Status362;
            }
            LUA_Value361;
            const char *LUA_Value363;
            LUA_StatusTypeDef LUA_Status364 = LUA_PushString(&LUA_Value363, L, buff);
            if (LUA_Status364 != 0)
            {
              return LUA_Status364;
            }
            LUA_Value363;
            break;
          }

          case 4:
            ;
            LUA_StatusTypeDef LUA_Status365 = LUA_PushValue(L, idx);
            if (LUA_Status365 != 0)
          {
            return LUA_Status365;
          }
            break;

          case 1:
            ;
            int LUA_Value366;
            LUA_StatusTypeDef LUA_Status367 = LUA_ToBoolean(&LUA_Value366, L, idx);
            if (LUA_Status367 != 0)
          {
            return LUA_Status367;
          }
            const char *LUA_Value368;
            LUA_StatusTypeDef LUA_Status369 = LUA_PushString(&LUA_Value368, L, (LUA_Value366) ? ("true") : ("false"));
            if (LUA_Status369 != 0)
          {
            return LUA_Status369;
          }
            LUA_Value368;
            break;

          case 0:
            ;
            const char *LUA_Value370;
            LUA_StatusTypeDef LUA_Status371 = LUA_PushString(&LUA_Value370, L, "nil");
            if (LUA_Status371 != 0)
          {
            return LUA_Status371;
          }
            LUA_Value370;
            break;

          default:
            ;
          {
            int LUA_Value372;
            LUA_StatusTypeDef LUA_Status373 = LUA_AUX_GetMetaField(&LUA_Value372, L, idx, "__name");
            if (LUA_Status373 != 0)
            {
              return LUA_Status373;
            }
            int tt = LUA_Value372;
            const char *LUA_Value380;
            if (tt == 4)
            {
              const char *LUA_Value374;
              LUA_StatusTypeDef LUA_Status375 = LUA_ToLString(&LUA_Value374, L, -1, 0);
              if (LUA_Status375 != 0)
              {
                return LUA_Status375;
              }
              LUA_Value380 = LUA_Value374;
            }
            else
            {
              int LUA_Value376;
              LUA_StatusTypeDef LUA_Status377 = LUA_Type(&LUA_Value376, L, idx);
              if (LUA_Status377 != 0)
              {
                return LUA_Status377;
              }
              const char *LUA_Value378;
              LUA_StatusTypeDef LUA_Status379 = LUA_TypeName(&LUA_Value378, L, LUA_Value376);
              if (LUA_Status379 != 0)
              {
                return LUA_Status379;
              }
              LUA_Value380 = LUA_Value378;
            }
            const char *kind = LUA_Value380;
            const void *LUA_Value381;
            LUA_StatusTypeDef LUA_Status382 = LUA_TopOinter(&LUA_Value381, L, idx);
            if (LUA_Status382 != 0)
            {
              return LUA_Status382;
            }
            const char *LUA_Value383;
            LUA_StatusTypeDef LUA_Status384 = LUA_PushFstring(&LUA_Value383, L, "%s: %p", kind, LUA_Value381);
            if (LUA_Status384 != 0)
            {
              return LUA_Status384;
            }
            LUA_Value383;
            if (tt != 0)
            {
              LUA_StatusTypeDef LUA_Status385 = LUA_Rotate(L, -2, -1);
              if (LUA_Status385 != 0)
              {
                return LUA_Status385;
              }
              0;
              LUA_StatusTypeDef LUA_Status386 = LUA_SetTop(L, (-1) - 1);
              if (LUA_Status386 != 0)
              {
                return LUA_Status386;
              }
            }
            break;
          }

        }
      }

    }
  }
  const char *LUA_Value387;
  LUA_StatusTypeDef LUA_Status388 = LUA_ToLString(&LUA_Value387, L, -1, len);
  if (LUA_Status388 != 0)
  {
    return LUA_Status388;
  }
  *pResult = LUA_Value387;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_SetFunctions(LUA_StateTypeDef *L, const LUA_AuxRegTypeDef *l, int nup)
{
  LUA_StatusTypeDef LUA_Status389 = LUA_AUX_CheckStack(L, nup, "too many upvalues");
  if (LUA_Status389 != 0)
  {
    return LUA_Status389;
  }
  {
    while (1)
    {
      if (!(l->name != 0))
        break;
      {
        if (l->func == 0)
        {
          LUA_StatusTypeDef LUA_Status391 = LUA_PushBoolean(L, 0);
          if (LUA_Status391 != 0)
          {
            return LUA_Status391;
          }
        }
        else
        {
          {
            int i;
            {
              i = 0;
              while (1)
              {
                if (!(i < nup))
                  break;
                LUA_StatusTypeDef LUA_Status393 = LUA_PushValue(L, -nup);
                if (LUA_Status393 != 0)
                {
                  return LUA_Status393;
                }
                LUA_Continue392:
                {
                  i++;
                }

              }

            }
            LUA_StatusTypeDef LUA_Status394 = LUA_PushCClosure(L, l->func, nup);
            if (LUA_Status394 != 0)
            {
              return LUA_Status394;
            }
          }
        }
        LUA_StatusTypeDef LUA_Status395 = LUA_SetField(L, -(nup + 2), l->name);
        if (LUA_Status395 != 0)
        {
          return LUA_Status395;
        }
      }
      LUA_Continue390:
      {
        l++;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status396 = LUA_SetTop(L, (-nup) - 1);
  if (LUA_Status396 != 0)
  {
    return LUA_Status396;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_GetSubTable(int *pResult, LUA_StateTypeDef *L, int idx, const char *fname)
{
  int LUA_Value397;
  LUA_StatusTypeDef LUA_Status398 = LUA_GetField(&LUA_Value397, L, idx, fname);
  if (LUA_Status398 != 0)
  {
    return LUA_Status398;
  }
  if (LUA_Value397 == 5)
  {
    *pResult = 1;
    return 0;
  }
  else
  {
    {
      LUA_StatusTypeDef LUA_Status399 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status399 != 0)
      {
        return LUA_Status399;
      }
      int LUA_Value400;
      LUA_StatusTypeDef LUA_Status401 = LUA_AbsIndex(&LUA_Value400, L, idx);
      if (LUA_Status401 != 0)
      {
        return LUA_Status401;
      }
      idx = LUA_Value400;
      LUA_StatusTypeDef LUA_Status402 = LUA_CreateTable(L, 0, 0);
      if (LUA_Status402 != 0)
      {
        return LUA_Status402;
      }
      LUA_StatusTypeDef LUA_Status403 = LUA_PushValue(L, -1);
      if (LUA_Status403 != 0)
      {
        return LUA_Status403;
      }
      LUA_StatusTypeDef LUA_Status404 = LUA_SetField(L, idx, fname);
      if (LUA_Status404 != 0)
      {
        return LUA_Status404;
      }
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_RequireF(LUA_StateTypeDef *L, const char *modname, LUA_CFunctionTypeDef openf, int glb)
{
  int LUA_Value405;
  LUA_StatusTypeDef LUA_Status406 = LUA_AUX_GetSubTable(&LUA_Value405, L, -((2147483647 / 2) + 1000), "_LOADED");
  if (LUA_Status406 != 0)
  {
    return LUA_Status406;
  }
  LUA_Value405;
  int LUA_Value407;
  LUA_StatusTypeDef LUA_Status408 = LUA_GetField(&LUA_Value407, L, -1, modname);
  if (LUA_Status408 != 0)
  {
    return LUA_Status408;
  }
  LUA_Value407;
  int LUA_Value409;
  LUA_StatusTypeDef LUA_Status410 = LUA_ToBoolean(&LUA_Value409, L, -1);
  if (LUA_Status410 != 0)
  {
    return LUA_Status410;
  }
  if (!LUA_Value409)
  {
    {
      LUA_StatusTypeDef LUA_Status411 = LUA_SetTop(L, (-1) - 1);
      if (LUA_Status411 != 0)
      {
        return LUA_Status411;
      }
      LUA_StatusTypeDef LUA_Status412 = LUA_PushCClosure(L, openf, 0);
      if (LUA_Status412 != 0)
      {
        return LUA_Status412;
      }
      const char *LUA_Value413;
      LUA_StatusTypeDef LUA_Status414 = LUA_PushString(&LUA_Value413, L, modname);
      if (LUA_Status414 != 0)
      {
        return LUA_Status414;
      }
      LUA_Value413;
      LUA_StatusTypeDef LUA_Status415 = LUA_CallK(L, 1, 1, 0, 0);
      if (LUA_Status415 != 0)
      {
        return LUA_Status415;
      }
      LUA_StatusTypeDef LUA_Status416 = LUA_PushValue(L, -1);
      if (LUA_Status416 != 0)
      {
        return LUA_Status416;
      }
      LUA_StatusTypeDef LUA_Status417 = LUA_SetField(L, -3, modname);
      if (LUA_Status417 != 0)
      {
        return LUA_Status417;
      }
    }
  }
  LUA_StatusTypeDef LUA_Status418 = LUA_Rotate(L, -2, -1);
  if (LUA_Status418 != 0)
  {
    return LUA_Status418;
  }
  0;
  LUA_StatusTypeDef LUA_Status419 = LUA_SetTop(L, (-1) - 1);
  if (LUA_Status419 != 0)
  {
    return LUA_Status419;
  }
  if (glb)
  {
    {
      LUA_StatusTypeDef LUA_Status420 = LUA_PushValue(L, -1);
      if (LUA_Status420 != 0)
      {
        return LUA_Status420;
      }
      LUA_StatusTypeDef LUA_Status421 = LUA_SetGlobal(L, modname);
      if (LUA_Status421 != 0)
      {
        return LUA_Status421;
      }
    }
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_AddGsub(LUA_AuxBufferTypeDef *b, const char *s, const char *p, const char *r)
{
  const char *wild;
  size_t l = strlen(p);
  {
    while (1)
    {
      if (!((wild = strstr(s, p)) != 0))
        break;
      {
        LUA_StatusTypeDef LUA_Status423 = LUA_AUX_AddLString(b, s, (size_t) (wild - s));
        if (LUA_Status423 != 0)
        {
          return LUA_Status423;
        }
        LUA_StatusTypeDef LUA_Status424 = LUA_AUX_AddString(b, r);
        if (LUA_Status424 != 0)
        {
          return LUA_Status424;
        }
        s = wild + l;
      }
      LUA_Continue422:
      {
        ;
      }

    }

  }
  LUA_StatusTypeDef LUA_Status425 = LUA_AUX_AddString(b, s);
  if (LUA_Status425 != 0)
  {
    return LUA_Status425;
  }
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_Gsub(const char **pResult, LUA_StateTypeDef *L, const char *s, const char *p, const char *r)
{
  LUA_AuxBufferTypeDef b;
  LUA_StatusTypeDef LUA_Status426 = LUA_AUX_BuffInit(L, &b);
  if (LUA_Status426 != 0)
  {
    return LUA_Status426;
  }
  LUA_StatusTypeDef LUA_Status427 = LUA_AUX_AddGsub(&b, s, p, r);
  if (LUA_Status427 != 0)
  {
    return LUA_Status427;
  }
  LUA_StatusTypeDef LUA_Status428 = LUA_AUX_PushResult(&b);
  if (LUA_Status428 != 0)
  {
    return LUA_Status428;
  }
  const char *LUA_Value429;
  LUA_StatusTypeDef LUA_Status430 = LUA_ToLString(&LUA_Value429, L, -1, 0);
  if (LUA_Status430 != 0)
  {
    return LUA_Status430;
  }
  *pResult = LUA_Value429;
  return 0;
  return 0;
}


void *LUA_AUX_Alloc(void *ud, void *ptr, size_t osize, size_t nsize)
{
  (void) ud;
  (void) osize;
  if (nsize == 0)
  {
    {
      free(ptr);
      return 0;
    }
  }
  else
  {
    return realloc(ptr, nsize);
  }
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Panic(int *pResult, LUA_StateTypeDef *L)
{
  int LUA_Value431;
  LUA_StatusTypeDef LUA_Status432 = LUA_Type(&LUA_Value431, L, -1);
  if (LUA_Status432 != 0)
  {
    return LUA_Status432;
  }
  const char *LUA_Value435;
  if (LUA_Value431 == 4)
  {
    const char *LUA_Value433;
    LUA_StatusTypeDef LUA_Status434 = LUA_ToLString(&LUA_Value433, L, -1, 0);
    if (LUA_Status434 != 0)
    {
      return LUA_Status434;
    }
    LUA_Value435 = LUA_Value433;
  }
  else
  {
    LUA_Value435 = "error object is not a string";
  }
  const char *msg = LUA_Value435;
  fprintf(stderr, "PANIC: unprotected error in call to Lua API (%s)\n", msg);
  fflush(stderr);
  *pResult = 0;
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfoff(void *ud, const char *message, int tocont);
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfon(void *ud, const char *message, int tocont);
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfcont(void *ud, const char *message, int tocont);
static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Checkcontrol(int *pResult, LUA_StateTypeDef *L, const char *message, int tocont)
{
  if (tocont || ((*(message++)) != '@'))
  {
    *pResult = 0;
    return 0;
  }
  else
  {
    {
      if (strcmp(message, "off") == 0)
      {
        LUA_StatusTypeDef LUA_Status436 = LUA_SetWarnF(L, LUA_PRIVATE_AUXLIB_Warnfoff, L);
        if (LUA_Status436 != 0)
        {
          return LUA_Status436;
        }
      }
      else
      {
        if (strcmp(message, "on") == 0)
        {
          LUA_StatusTypeDef LUA_Status437 = LUA_SetWarnF(L, LUA_PRIVATE_AUXLIB_Warnfon, L);
          if (LUA_Status437 != 0)
          {
            return LUA_Status437;
          }
        }
      }
      *pResult = 1;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfoff(void *ud, const char *message, int tocont)
{
  int LUA_Value438;
  LUA_StatusTypeDef LUA_Status439 = LUA_PRIVATE_AUXLIB_Checkcontrol(&LUA_Value438, (LUA_StateTypeDef *) ud, message, tocont);
  if (LUA_Status439 != 0)
  {
    return LUA_Status439;
  }
  LUA_Value438;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfcont(void *ud, const char *message, int tocont)
{
  LUA_StateTypeDef *L = (LUA_StateTypeDef *) ud;
  fprintf(stderr, "%s", message);
  fflush(stderr);
  if (tocont)
  {
    LUA_StatusTypeDef LUA_Status440 = LUA_SetWarnF(L, LUA_PRIVATE_AUXLIB_Warnfcont, L);
    if (LUA_Status440 != 0)
    {
      return LUA_Status440;
    }
  }
  else
  {
    {
      fprintf(stderr, "%s", "\n");
      fflush(stderr);
      LUA_StatusTypeDef LUA_Status441 = LUA_SetWarnF(L, LUA_PRIVATE_AUXLIB_Warnfon, L);
      if (LUA_Status441 != 0)
      {
        return LUA_Status441;
      }
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_AUXLIB_Warnfon(void *ud, const char *message, int tocont)
{
  int LUA_Value442;
  LUA_StatusTypeDef LUA_Status443 = LUA_PRIVATE_AUXLIB_Checkcontrol(&LUA_Value442, (LUA_StateTypeDef *) ud, message, tocont);
  if (LUA_Status443 != 0)
  {
    return LUA_Status443;
  }
  if (LUA_Value442)
  {
    return 0;
  }
  fprintf(stderr, "%s", "Lua warning: ");
  fflush(stderr);
  LUA_StatusTypeDef LUA_Status444 = LUA_PRIVATE_AUXLIB_Warnfcont(ud, message, tocont);
  if (LUA_Status444 != 0)
  {
    return LUA_Status444;
  }
  return 0;
}


static unsigned int LUA_PRIVATE_AUXLIB_Luai_makeseed(void)
{
  unsigned int buff[((((sizeof(void *)) + (sizeof(time_t))) + (sizeof(int))) - 1) / (sizeof(int))];
  unsigned int res;
  unsigned int i;
  time_t t = time(0);
  char *b = (char *) buff;
  memcpy(&b[0], &b, sizeof(b));
  b += sizeof(b);
  memcpy(&b[0], &t, sizeof(t));
  b += sizeof(t);
  memset(b, 0, (sizeof(buff)) - ((sizeof(void *)) + (sizeof(time_t))));
  res = buff[0];
  {
    i = 1;
    while (1)
    {
      if (!(i < (((((sizeof(void *)) + (sizeof(time_t))) + (sizeof(int))) - 1) / (sizeof(int)))))
        break;
      res ^= ((res >> 3) + (res << 7)) + buff[i];
      LUA_Continue445:
      {
        i++;
      }

    }

  }
  return res;
}


extern LUA_StatusTypeDef LUA_AUX_MakeSeed(unsigned int *pResult, LUA_StateTypeDef *L)
{
  (void) L;
  *pResult = LUA_PRIVATE_AUXLIB_Luai_makeseed();
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_NewState(LUA_StateTypeDef **pResult)
{
  *pResult = 0;
  unsigned int LUA_Value446;
  LUA_StatusTypeDef LUA_Status447 = LUA_AUX_MakeSeed(&LUA_Value446, 0);
  if (LUA_Status447 != 0)
  {
    return LUA_Status447;
  }
  LUA_StateTypeDef *LUA_Value448;
  LUA_StatusTypeDef LUA_Status449 = LUA_NewState(&LUA_Value448, LUA_AUX_Alloc, 0, LUA_Value446);
  if (LUA_Status449 != 0)
  {
    return LUA_Status449;
  }
  LUA_StateTypeDef *L = LUA_Value448;
  if (__builtin_expect(L != 0, 1))
  {
    {
      LUA_CFunctionTypeDef LUA_Value450;
      LUA_StatusTypeDef LUA_Status451 = LUA_AtPanic(&LUA_Value450, L, &LUA_PRIVATE_AUXLIB_Panic);
      if (LUA_Status451 != 0)
      {
        return LUA_Status451;
      }
      LUA_Value450;
      LUA_StatusTypeDef LUA_Status452 = LUA_SetWarnF(L, LUA_PRIVATE_AUXLIB_Warnfon, L);
      if (LUA_Status452 != 0)
      {
        return LUA_Status452;
      }
    }
  }
  *pResult = L;
  if ((*pResult) == 0)
    return LUA_STATUS_MEMORY;
  return 0;
  return 0;
}


extern LUA_StatusTypeDef LUA_AUX_CheckVersion(LUA_StateTypeDef *L, LUA_NumberTypeDef ver, size_t sz)
{
  LUA_NumberTypeDef LUA_Value453;
  LUA_StatusTypeDef LUA_Status454 = LUA_Version(&LUA_Value453, L);
  if (LUA_Status454 != 0)
  {
    return LUA_Status454;
  }
  LUA_NumberTypeDef v = LUA_Value453;
  if (sz != (((sizeof(LUA_IntegerTypeDef)) * 16) + (sizeof(LUA_NumberTypeDef))))
  {
    LUA_StatusTypeDef LUA_Status455 = LUA_AUX_Error(L, "core and library have incompatible numeric types");
    if (LUA_Status455 != 0)
    {
      return LUA_Status455;
    }
  }
  else
  {
    if (v != ver)
    {
      LUA_StatusTypeDef LUA_Status456 = LUA_AUX_Error(L, "version mismatch: app. needs %f, Lua core provides %f", (double) ver, (double) v);
      if (LUA_Status456 != 0)
      {
        return LUA_Status456;
      }
    }
  }
  return 0;
}

