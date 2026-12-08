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
static const char * const opnames[] = {"MOVE", "LOADI", "LOADF", "LOADK", "LOADKX", "LOADFALSE", "LFALSESKIP", "LOADTRUE", "LOADNIL", "GETUPVAL", "SETUPVAL", "GETTABUP", "GETTABLE", "GETI", "GETFIELD", "SETTABUP", "SETTABLE", "SETI", "SETFIELD", "NEWTABLE", "SELF", "ADDI", "ADDK", "SUBK", "MULK", "MODK", "POWK", "DIVK", "IDIVK", "BANDK", "BORK", "BXORK", "SHLI", "SHRI", "ADD", "SUB", "MUL", "MOD", "POW", "DIV", "IDIV", "BAND", "BOR", "BXOR", "SHL", "SHR", "MMBIN", "MMBINI", "MMBINK", "UNM", "BNOT", "NOT", "LEN", "CONCAT", "CLOSE", "TBC", "JMP", "EQ", "LT", "LE", "EQK", "EQI", "LTI", "LEI", "GTI", "GEI", "TEST", "TESTSET", "CALL", "TAILCALL", "RETURN", "RETURN0", "RETURN1", "FORLOOP", "FORPREP", "TFORPREP", "TFORCALL", "TFORLOOP", "SETLIST", "CLOSURE", "VARARG", "GETVARG", "ERRNNIL", "VARARGPREP", "EXTRAARG", 0};
static void LUA_PRIVATE_UAC_PrintFunction(const LUA_ProtoTypeDef *f, int full);
static int listing = 0;
static int dumping = 1;
static int stripping = 0;
static char Output[] = {"luac.out"};
static const char *output = Output;
static const char *progname = "luac";
static LUA_TStringTypeDef **tmname;
static void LUA_PRIVATE_UAC_Fatal(const char *message)
{
  fprintf(stderr, "%s: %s\n", progname, message);
  exit(1);
}


static void LUA_PRIVATE_UAC_Cannot(const char *what)
{
  fprintf(stderr, "%s: cannot %s %s: %s\n", progname, what, output, strerror(errno));
  exit(1);
}


static void LUA_PRIVATE_UAC_Usage(const char *message)
{
  if ((*message) == '-')
  {
    fprintf(stderr, "%s: unrecognized option '%s'\n", progname, message);
  }
  else
  {
    fprintf(stderr, "%s: %s\n", progname, message);
  }
  fprintf(stderr, "usage: %s [options] [filenames]\nAvailable options are:\n  -l       list (use -l -l for full listing)\n  -o name  output to file 'name' (default is \"%s\")\n  -p       parse only\n  -s       strip debug information\n  -v       show version information\n  --       stop handling options\n  -        stop handling options and process stdin\n", progname, Output);
  exit(1);
}


static int LUA_PRIVATE_UAC_Doargs(int argc, char *argv[])
{
  int i;
  int version = 0;
  if ((argv[0] != 0) && ((*argv[0]) != 0))
  {
    progname = argv[0];
  }
  {
    i = 1;
    while (1)
    {
      if (!(i < argc))
        break;
      {
        if ((*argv[i]) != '-')
        {
          break;
        }
        else
        {
          if (strcmp(argv[i], "--") == 0)
          {
            {
              ++i;
              if (version)
              {
                ++version;
              }
              break;
            }
          }
          else
          {
            if (strcmp(argv[i], "-") == 0)
            {
              break;
            }
            else
            {
              if (strcmp(argv[i], "-l") == 0)
              {
                ++listing;
              }
              else
              {
                if (strcmp(argv[i], "-o") == 0)
                {
                  {
                    output = argv[++i];
                    if (((output == 0) || ((*output) == 0)) || (((*output) == '-') && (output[1] != 0)))
                    {
                      LUA_PRIVATE_UAC_Usage("'-o' needs argument");
                    }
                    if (strcmp(argv[i], "-") == 0)
                    {
                      output = 0;
                    }
                  }
                }
                else
                {
                  if (strcmp(argv[i], "-p") == 0)
                  {
                    dumping = 0;
                  }
                  else
                  {
                    if (strcmp(argv[i], "-s") == 0)
                    {
                      stripping = 1;
                    }
                    else
                    {
                      if (strcmp(argv[i], "-v") == 0)
                      {
                        ++version;
                      }
                      else
                      {
                        LUA_PRIVATE_UAC_Usage(argv[i]);
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
      LUA_Continue1:
      {
        i++;
      }

    }

  }
  if ((i == argc) && (listing || (!dumping)))
  {
    {
      dumping = 0;
      argv[--i] = Output;
    }
  }
  if (version)
  {
    {
      printf("%s\n", "Lua 5.5.1  Copyright (C) 1994-2026 Lua.org, PUC-Rio");
      if (version == (argc - 1))
      {
        exit(0);
      }
    }
  }
  return i;
}


static LUA_StatusTypeDef LUA_PRIVATE_UAC_Reader(const char **pResult, LUA_StateTypeDef *L, void *ud, size_t *size)
{
  (void) L;
  if ((*((int *) ud))--)
  {
    {
      *size = (sizeof("(function()end)();\n")) - 1;
      *pResult = "(function()end)();\n";
      return 0;
    }
  }
  else
  {
    {
      *size = 0;
      *pResult = 0;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UAC_Combine(const LUA_ProtoTypeDef **pResult, LUA_StateTypeDef *L, int n)
{
  if (n == 1)
  {
    (void) 0;
    (void) 0;
    *pResult = (&((LUA_ClosureTypeDef *) (&(L->top.p + (-1))->val)->value_.gc)->l)->p;
    return 0;
  }
  else
  {
    {
      LUA_ProtoTypeDef *f;
      int i = n;
      int LUA_Value2;
      LUA_StatusTypeDef LUA_Status3 = LUA_Load(&LUA_Value2, L, LUA_PRIVATE_UAC_Reader, &i, "=(luac)", 0);
      if (LUA_Status3 != 0)
      {
        return LUA_Status3;
      }
      if (LUA_Value2 != 0)
      {
        const char *LUA_Value4;
        LUA_StatusTypeDef LUA_Status5 = LUA_ToLString(&LUA_Value4, L, -1, 0);
        if (LUA_Status5 != 0)
        {
          return LUA_Status5;
        }
        LUA_PRIVATE_UAC_Fatal(LUA_Value4);
      }
      (void) 0;
      (void) 0;
      f = (&((LUA_ClosureTypeDef *) (&(L->top.p + (-1))->val)->value_.gc)->l)->p;
      {
        i = 0;
        while (1)
        {
          if (!(i < n))
            break;
          {
            (void) 0;
            (void) 0;
            f->p[i] = (&((LUA_ClosureTypeDef *) (&(L->top.p + ((i - n) - 1))->val)->value_.gc)->l)->p;
            if (f->p[i]->sizeupvalues > 0)
            {
              f->p[i]->upvalues[0].instack = 0;
            }
          }
          LUA_Continue6:
          {
            i++;
          }

        }

      }
      *pResult = f;
      return 0;
    }
  }
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UAC_Writer(int *pResult, LUA_StateTypeDef *L, const void *p, size_t size, void *u)
{
  (void) L;
  *pResult = (fwrite(p, size, 1, (FILE *) u) != 1) && (size != 0);
  return 0;
  return 0;
}


static LUA_StatusTypeDef LUA_PRIVATE_UAC_Pmain(int *pResult, LUA_StateTypeDef *L)
{
  LUA_IntegerTypeDef LUA_Value7;
  LUA_StatusTypeDef LUA_Status8 = LUA_ToIntegerX(&LUA_Value7, L, 1, 0);
  if (LUA_Status8 != 0)
  {
    return LUA_Status8;
  }
  int argc = (int) LUA_Value7;
  void *LUA_Value9;
  LUA_StatusTypeDef LUA_Status10 = LUA_ToUserdata(&LUA_Value9, L, 2);
  if (LUA_Status10 != 0)
  {
    return LUA_Status10;
  }
  char **argv = (char **) LUA_Value9;
  const LUA_ProtoTypeDef *f;
  int i;
  tmname = L->l_G->tmname;
  int LUA_Value11;
  LUA_StatusTypeDef LUA_Status12 = LUA_CheckStack(&LUA_Value11, L, argc);
  if (LUA_Status12 != 0)
  {
    return LUA_Status12;
  }
  if (!LUA_Value11)
  {
    LUA_PRIVATE_UAC_Fatal("too many input files");
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < argc))
        break;
      {
        const char *filename = (strcmp(argv[i], "-") == 0) ? (0) : (argv[i]);
        int LUA_Value14;
        LUA_StatusTypeDef LUA_Status15 = LUA_AUX_LoadFileX(&LUA_Value14, L, filename, 0);
        if (LUA_Status15 != 0)
        {
          return LUA_Status15;
        }
        if (LUA_Value14 != 0)
        {
          const char *LUA_Value16;
          LUA_StatusTypeDef LUA_Status17 = LUA_ToLString(&LUA_Value16, L, -1, 0);
          if (LUA_Status17 != 0)
          {
            return LUA_Status17;
          }
          LUA_PRIVATE_UAC_Fatal(LUA_Value16);
        }
      }
      LUA_Continue13:
      {
        i++;
      }

    }

  }
  const LUA_ProtoTypeDef *LUA_Value18;
  LUA_StatusTypeDef LUA_Status19 = LUA_PRIVATE_UAC_Combine(&LUA_Value18, L, argc);
  if (LUA_Status19 != 0)
  {
    return LUA_Status19;
  }
  f = LUA_Value18;
  if (listing)
  {
    LUA_PRIVATE_UAC_PrintFunction(f, listing > 1);
  }
  if (dumping)
  {
    {
      FILE *D = (output == 0) ? (stdout) : (fopen(output, "wb"));
      if (D == 0)
      {
        LUA_PRIVATE_UAC_Cannot("open");
      }
      (void) 0;
      int LUA_Value20;
      LUA_StatusTypeDef LUA_Status21 = LUA_CHUNK_Dump(&LUA_Value20, L, f, LUA_PRIVATE_UAC_Writer, D, stripping);
      if (LUA_Status21 != 0)
      {
        return LUA_Status21;
      }
      LUA_Value20;
      (void) 0;
      if (ferror(D))
      {
        LUA_PRIVATE_UAC_Cannot("write");
      }
      if (fclose(D))
      {
        LUA_PRIVATE_UAC_Cannot("close");
      }
    }
  }
  *pResult = 0;
  return 0;
  return 0;
}


LUA_StatusTypeDef LUA_CLI_Run(int *pResult, int argc, char *argv[])
{
  LUA_StateTypeDef *L;
  int i = LUA_PRIVATE_UAC_Doargs(argc, argv);
  argc -= i;
  argv += i;
  if (argc <= 0)
  {
    LUA_PRIVATE_UAC_Usage("no input files given");
  }
  LUA_StateTypeDef *LUA_Value22;
  LUA_StatusTypeDef LUA_Status23 = LUA_AUX_NewState(&LUA_Value22);
  if (LUA_Status23 != 0)
  {
    return LUA_Status23;
  }
  L = LUA_Value22;
  if (L == 0)
  {
    LUA_PRIVATE_UAC_Fatal("cannot create state: not enough memory");
  }
  LUA_StatusTypeDef LUA_Status24 = LUA_PushCClosure(L, &LUA_PRIVATE_UAC_Pmain, 0);
  if (LUA_Status24 != 0)
  {
    return LUA_Status24;
  }
  LUA_StatusTypeDef LUA_Status25 = LUA_PushInteger(L, argc);
  if (LUA_Status25 != 0)
  {
    return LUA_Status25;
  }
  LUA_StatusTypeDef LUA_Status26 = LUA_PushLightUserdata(L, argv);
  if (LUA_Status26 != 0)
  {
    return LUA_Status26;
  }
  int LUA_Value27;
  LUA_StatusTypeDef LUA_Status28 = LUA_PCallK(&LUA_Value27, L, 2, 0, 0, 0, 0);
  if (LUA_Status28 != 0)
  {
    return LUA_Status28;
  }
  if (LUA_Value27 != 0)
  {
    const char *LUA_Value29;
    LUA_StatusTypeDef LUA_Status30 = LUA_ToLString(&LUA_Value29, L, -1, 0);
    if (LUA_Status30 != 0)
    {
      return LUA_Status30;
    }
    LUA_PRIVATE_UAC_Fatal(LUA_Value29);
  }
  LUA_StatusTypeDef LUA_Status31 = LUA_Close(L);
  if (LUA_Status31 != 0)
  {
    return LUA_Status31;
  }
  *pResult = 0;
  return 0;
  return 0;
}


static void LUA_PRIVATE_UAC_PrintString(const LUA_TStringTypeDef *ts)
{
  const char *s = (ts->shrlen >= 0) ? ((char *) (&ts->contents)) : (ts->contents);
  size_t i;
  size_t n = (ts->shrlen >= 0) ? ((size_t) ts->shrlen) : (ts->u.lnglen);
  printf("\"");
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        int c = (int) ((unsigned char) s[i]);
        switch (c)
        {
          {
            case '"':
              ;
              printf("\\\"");
              break;

            case '\\':
              ;
              printf("\\\\");
              break;

            case '\a':
              ;
              printf("\\a");
              break;

            case '\b':
              ;
              printf("\\b");
              break;

            case '\f':
              ;
              printf("\\f");
              break;

            case '\n':
              ;
              printf("\\n");
              break;

            case '\r':
              ;
              printf("\\r");
              break;

            case '\t':
              ;
              printf("\\t");
              break;

            case '\v':
              ;
              printf("\\v");
              break;

            default:
              ;
              if (isprint(c))
            {
              printf("%c", c);
            }
            else
            {
              printf("\\%03d", c);
            }
              break;

          }
        }

      }
      LUA_Continue32:
      {
        i++;
      }

    }

  }
  printf("\"");
}


static void LUA_PRIVATE_UAC_PrintType(const LUA_ProtoTypeDef *f, int i)
{
  const LUA_TValueTypeDef *o = &f->k[i];
  switch (o->tt_ & 0x3F)
  {
    {
      case 0 | (0 << 4):
        ;
        printf("N");
        break;

      case 1 | (0 << 4):
        ;

      case 1 | (1 << 4):
        ;
        printf("B");
        break;

      case 3 | (1 << 4):
        ;
        printf("F");
        break;

      case 3 | (0 << 4):
        ;
        printf("I");
        break;

      case 4 | (0 << 4):
        ;

      case 4 | (1 << 4):
        ;
        printf("S");
        break;

      default:
        ;
        printf("?%d", o->tt_ & 0x3F);
        break;

    }
  }

  printf("\t");
}


static void LUA_PRIVATE_UAC_PrintConstant(const LUA_ProtoTypeDef *f, int i)
{
  const LUA_TValueTypeDef *o = &f->k[i];
  switch (o->tt_ & 0x3F)
  {
    {
      case 0 | (0 << 4):
        ;
        printf("nil");
        break;

      case 1 | (0 << 4):
        ;
        printf("false");
        break;

      case 1 | (1 << 4):
        ;
        printf("true");
        break;

      case 3 | (1 << 4):
        ;
      {
        char buff[100];
        (void) 0;
        sprintf(buff, "%.15g", o->value_.n);
        printf("%s", buff);
        if (buff[strspn(buff, "-0123456789")] == '\0')
        {
          printf(".0");
        }
        break;
      }

      case 3 | (0 << 4):
        ;
        (void) 0;
        printf("%lld", o->value_.i);
        break;

      case 4 | (0 << 4):
        ;

      case 4 | (1 << 4):
        ;
        (void) 0;
        (void) 0;
        LUA_PRIVATE_UAC_PrintString((LUA_TStringTypeDef *) o->value_.gc);
        break;

      default:
        ;
        printf("?%d", o->tt_ & 0x3F);
        break;

    }
  }

}


static void LUA_PRIVATE_UAC_PrintCode(const LUA_ProtoTypeDef *f)
{
  const LUA_InstructionTypeDef *code = f->code;
  int pc;
  int n = f->sizecode;
  {
    pc = 0;
    while (1)
    {
      if (!(pc < n))
        break;
      {
        LUA_InstructionTypeDef i = code[pc];
        LUA_OpCodeTypeDef o = (LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0));
        int a = (int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
        (void) 0;
        int b = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
        (void) 0;
        int c = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
        (void) 0;
        int ax = (int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0));
        (void) 0;
        int bx = (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
        (void) 0;
        int sb = ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
        (void) 0;
        int sc = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
        (void) 0;
        int vb = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 6)) << 0));
        (void) 0;
        int vc = (int) ((i >> ((((0 + 7) + 8) + 1) + 6)) & ((~((~((LUA_InstructionTypeDef) 0)) << 10)) << 0));
        (void) 0;
        int sbx = ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) - (((1 << ((8 + 8) + 1)) - 1) >> 1);
        int isk = (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0));
        int line = LUA_DEBUG_GetFuncLine(f, pc);
        printf("\t%d\t", pc + 1);
        if (line > 0)
        {
          printf("[%d]\t", line);
        }
        else
        {
          printf("[-]\t");
        }
        printf("%-9s\t", opnames[o]);
        switch (o)
        {
          {
            case OP_MOVE:
              ;
              printf("%d %d", a, b);
              break;

            case OP_LOADI:
              ;
              printf("%d %d", a, sbx);
              break;

            case OP_LOADF:
              ;
              printf("%d %d", a, sbx);
              break;

            case OP_LOADK:
              ;
              printf("%d %d", a, bx);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, bx);
              break;

            case OP_LOADKX:
              ;
              printf("%d", a);
              printf("\t; ");
              (void) 0;
              LUA_PRIVATE_UAC_PrintConstant(f, (int) ((code[pc + 1] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)));
              break;

            case OP_LOADFALSE:
              ;
              printf("%d", a);
              break;

            case OP_LFALSESKIP:
              ;
              printf("%d", a);
              break;

            case OP_LOADTRUE:
              ;
              printf("%d", a);
              break;

            case OP_LOADNIL:
              ;
              printf("%d %d", a, b);
              printf("\t; %d out", b + 1);
              break;

            case OP_GETUPVAL:
              ;
              printf("%d %d", a, b);
              printf("\t; %s", (f->upvalues[b].name) ? ((f->upvalues[b].name->shrlen >= 0) ? ((char *) (&f->upvalues[b].name->contents)) : (f->upvalues[b].name->contents)) : ("-"));
              break;

            case OP_SETUPVAL:
              ;
              printf("%d %d", a, b);
              printf("\t; %s", (f->upvalues[b].name) ? ((f->upvalues[b].name->shrlen >= 0) ? ((char *) (&f->upvalues[b].name->contents)) : (f->upvalues[b].name->contents)) : ("-"));
              break;

            case OP_GETTABUP:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; %s", (f->upvalues[b].name) ? ((f->upvalues[b].name->shrlen >= 0) ? ((char *) (&f->upvalues[b].name->contents)) : (f->upvalues[b].name->contents)) : ("-"));
              printf(" ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_GETTABLE:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_GETI:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_GETFIELD:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_SETTABUP:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              printf("\t; %s", (f->upvalues[a].name) ? ((f->upvalues[a].name->shrlen >= 0) ? ((char *) (&f->upvalues[a].name->contents)) : (f->upvalues[a].name->contents)) : ("-"));
              printf(" ");
              LUA_PRIVATE_UAC_PrintConstant(f, b);
              if (isk)
            {
              {
                printf(" ");
                LUA_PRIVATE_UAC_PrintConstant(f, c);
              }
            }
              break;

            case OP_SETTABLE:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              if (isk)
            {
              {
                printf("\t; ");
                LUA_PRIVATE_UAC_PrintConstant(f, c);
              }
            }
              break;

            case OP_SETI:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              if (isk)
            {
              {
                printf("\t; ");
                LUA_PRIVATE_UAC_PrintConstant(f, c);
              }
            }
              break;

            case OP_SETFIELD:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, b);
              if (isk)
            {
              {
                printf(" ");
                LUA_PRIVATE_UAC_PrintConstant(f, c);
              }
            }
              break;

            case OP_NEWTABLE:
              ;
              printf("%d %d %d%s", a, vb, vc, (isk) ? ("k") : (""));
              (void) 0;
              printf("\t; %d", vc + (((int) ((code[pc + 1] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) * (((1 << 8) - 1) + 1)));
              break;

            case OP_SELF:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              if (isk)
            {
              {
                printf("\t; ");
                LUA_PRIVATE_UAC_PrintConstant(f, c);
              }
            }
              break;

            case OP_ADDI:
              ;
              printf("%d %d %d", a, b, sc);
              break;

            case OP_ADDK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_SUBK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_MULK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_MODK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_POWK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_DIVK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_IDIVK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_BANDK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_BORK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_BXORK:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, c);
              break;

            case OP_SHLI:
              ;
              printf("%d %d %d", a, b, sc);
              break;

            case OP_SHRI:
              ;
              printf("%d %d %d", a, b, sc);
              break;

            case OP_ADD:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_SUB:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_MUL:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_MOD:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_POW:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_DIV:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_IDIV:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_BAND:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_BOR:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_BXOR:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_SHL:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_SHR:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_MMBIN:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; %s", (tmname[c]->shrlen >= 0) ? ((char *) (&tmname[c]->contents)) : (tmname[c]->contents));
              break;

            case OP_MMBINI:
              ;
              printf("%d %d %d %d", a, sb, c, isk);
              printf("\t; %s", (tmname[c]->shrlen >= 0) ? ((char *) (&tmname[c]->contents)) : (tmname[c]->contents));
              if (isk)
            {
              printf(" flip");
            }
              break;

            case OP_MMBINK:
              ;
              printf("%d %d %d %d", a, b, c, isk);
              printf("\t; %s ", (tmname[c]->shrlen >= 0) ? ((char *) (&tmname[c]->contents)) : (tmname[c]->contents));
              LUA_PRIVATE_UAC_PrintConstant(f, b);
              if (isk)
            {
              printf(" flip");
            }
              break;

            case OP_UNM:
              ;
              printf("%d %d", a, b);
              break;

            case OP_BNOT:
              ;
              printf("%d %d", a, b);
              break;

            case OP_NOT:
              ;
              printf("%d %d", a, b);
              break;

            case OP_LEN:
              ;
              printf("%d %d", a, b);
              break;

            case OP_CONCAT:
              ;
              printf("%d %d", a, b);
              break;

            case OP_CLOSE:
              ;
              printf("%d", a);
              break;

            case OP_TBC:
              ;
              printf("%d", a);
              break;

            case OP_JMP:
              ;
              (void) 0;
              printf("%d", ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1));
              (void) 0;
              printf("\t; to %d", ((((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) - (((1 << (((8 + 8) + 1) + 8)) - 1) >> 1)) + pc) + 2);
              break;

            case OP_EQ:
              ;
              printf("%d %d %d", a, b, isk);
              break;

            case OP_LT:
              ;
              printf("%d %d %d", a, b, isk);
              break;

            case OP_LE:
              ;
              printf("%d %d %d", a, b, isk);
              break;

            case OP_EQK:
              ;
              printf("%d %d %d", a, b, isk);
              printf("\t; ");
              LUA_PRIVATE_UAC_PrintConstant(f, b);
              break;

            case OP_EQI:
              ;
              printf("%d %d %d", a, sb, isk);
              break;

            case OP_LTI:
              ;
              printf("%d %d %d", a, sb, isk);
              break;

            case OP_LEI:
              ;
              printf("%d %d %d", a, sb, isk);
              break;

            case OP_GTI:
              ;
              printf("%d %d %d", a, sb, isk);
              break;

            case OP_GEI:
              ;
              printf("%d %d %d", a, sb, isk);
              break;

            case OP_TEST:
              ;
              printf("%d %d", a, isk);
              break;

            case OP_TESTSET:
              ;
              printf("%d %d %d", a, b, isk);
              break;

            case OP_CALL:
              ;
              printf("%d %d %d", a, b, c);
              printf("\t; ");
              if (b == 0)
            {
              printf("all in ");
            }
            else
            {
              printf("%d in ", b - 1);
            }
              if (c == 0)
            {
              printf("all out");
            }
            else
            {
              printf("%d out", c - 1);
            }
              break;

            case OP_TAILCALL:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              printf("\t; %d in", b - 1);
              break;

            case OP_RETURN:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              printf("\t; ");
              if (b == 0)
            {
              printf("all out");
            }
            else
            {
              printf("%d out", b - 1);
            }
              break;

            case OP_RETURN0:
              ;
              break;

            case OP_RETURN1:
              ;
              printf("%d", a);
              break;

            case OP_FORLOOP:
              ;
              printf("%d %d", a, bx);
              printf("\t; to %d", (pc - bx) + 2);
              break;

            case OP_FORPREP:
              ;
              printf("%d %d", a, bx);
              printf("\t; exit to %d", (pc + bx) + 3);
              break;

            case OP_TFORPREP:
              ;
              printf("%d %d", a, bx);
              printf("\t; to %d", (pc + bx) + 2);
              break;

            case OP_TFORCALL:
              ;
              printf("%d %d", a, c);
              break;

            case OP_TFORLOOP:
              ;
              printf("%d %d", a, bx);
              printf("\t; to %d", (pc - bx) + 2);
              break;

            case OP_SETLIST:
              ;
              printf("%d %d %d%s", a, vb, vc, (isk) ? ("k") : (""));
              if (isk)
            {
              (void) 0;
              printf("\t; %d", c + (((int) ((code[pc + 1] >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0))) * (((1 << 8) - 1) + 1)));
            }
              break;

            case OP_CLOSURE:
              ;
              printf("%d %d", a, bx);
              printf("\t; %p", (const void *) f->p[bx]);
              break;

            case OP_VARARG:
              ;
              printf("%d %d %d%s", a, b, c, (isk) ? ("k") : (""));
              printf("\t; ");
              if (c == 0)
            {
              printf("all out");
            }
            else
            {
              printf("%d out", c - 1);
            }
              break;

            case OP_GETVARG:
              ;
              printf("%d %d %d", a, b, c);
              break;

            case OP_ERRNNIL:
              ;
              printf("%d %d", a, bx);
              printf("\t; ");
              if (bx == 0)
            {
              printf("?");
            }
            else
            {
              LUA_PRIVATE_UAC_PrintConstant(f, bx - 1);
            }
              break;

            case OP_VARARGPREP:
              ;
              printf("%d", a);
              break;

            case OP_EXTRAARG:
              ;
              printf("%d", ax);
              break;

          }
        }

        printf("\n");
      }
      LUA_Continue33:
      {
        pc++;
      }

    }

  }
}


static void LUA_PRIVATE_UAC_PrintHeader(const LUA_ProtoTypeDef *f)
{
  const char *s = (f->source) ? ((f->source->shrlen >= 0) ? ((char *) (&f->source->contents)) : (f->source->contents)) : ("=?");
  if (((*s) == '@') || ((*s) == '='))
  {
    s++;
  }
  else
  {
    if ((*s) == "\x1bLua"[0])
    {
      s = "(bstring)";
    }
    else
    {
      s = "(string)";
    }
  }
  printf("\n%s <%s:%d,%d> (%d instruction%s at %p)\n", (f->linedefined == 0) ? ("main") : ("function"), s, f->linedefined, f->lastlinedefined, (int) f->sizecode, (f->sizecode == 1) ? ("") : ("s"), (const void *) f);
  printf("%d%s param%s, %d slot%s, %d upvalue%s, ", (int) f->numparams, (f->flag & (1 | 2)) ? ("+") : (""), (f->numparams == 1) ? ("") : ("s"), (int) f->maxstacksize, (f->maxstacksize == 1) ? ("") : ("s"), (int) f->sizeupvalues, (f->sizeupvalues == 1) ? ("") : ("s"));
  printf("%d local%s, %d constant%s, %d function%s\n", (int) f->sizelocvars, (f->sizelocvars == 1) ? ("") : ("s"), (int) f->sizek, (f->sizek == 1) ? ("") : ("s"), (int) f->sizep, (f->sizep == 1) ? ("") : ("s"));
}


static void LUA_PRIVATE_UAC_PrintDebug(const LUA_ProtoTypeDef *f)
{
  int i;
  int n;
  n = f->sizek;
  printf("constants (%d) for %p:\n", n, (const void *) f);
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        printf("\t%d\t", i);
        LUA_PRIVATE_UAC_PrintType(f, i);
        LUA_PRIVATE_UAC_PrintConstant(f, i);
        printf("\n");
      }
      LUA_Continue34:
      {
        i++;
      }

    }

  }
  n = f->sizelocvars;
  printf("locals (%d) for %p:\n", n, (const void *) f);
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        printf("\t%d\t%s\t%d\t%d\n", i, (f->locvars[i].varname->shrlen >= 0) ? ((char *) (&f->locvars[i].varname->contents)) : (f->locvars[i].varname->contents), f->locvars[i].startpc + 1, f->locvars[i].endpc + 1);
      }
      LUA_Continue35:
      {
        i++;
      }

    }

  }
  n = f->sizeupvalues;
  printf("upvalues (%d) for %p:\n", n, (const void *) f);
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      {
        printf("\t%d\t%s\t%d\t%d\n", i, (f->upvalues[i].name) ? ((f->upvalues[i].name->shrlen >= 0) ? ((char *) (&f->upvalues[i].name->contents)) : (f->upvalues[i].name->contents)) : ("-"), f->upvalues[i].instack, f->upvalues[i].idx);
      }
      LUA_Continue36:
      {
        i++;
      }

    }

  }
}


static void LUA_PRIVATE_UAC_PrintFunction(const LUA_ProtoTypeDef *f, int full)
{
  int i;
  int n = f->sizep;
  LUA_PRIVATE_UAC_PrintHeader(f);
  LUA_PRIVATE_UAC_PrintCode(f);
  if (full)
  {
    LUA_PRIVATE_UAC_PrintDebug(f);
  }
  {
    i = 0;
    while (1)
    {
      if (!(i < n))
        break;
      LUA_PRIVATE_UAC_PrintFunction(f->p[i], full);
      LUA_Continue37:
      {
        i++;
      }

    }

  }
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
