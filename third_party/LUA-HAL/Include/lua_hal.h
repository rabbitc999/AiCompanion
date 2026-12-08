/* SPDX-License-Identifier: MIT
 * Lua MCU, derived from Lua 5.5.1. Copyright (C) 1994-2026 Lua.org, PUC-Rio.
 * Modifications Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#ifndef LUA_HAL_H
#define LUA_HAL_H
#include <stddef.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include "lua_status.h"
#include "lua_hal_conf.h"
typedef struct LUA_StateTypeDef LUA_StateTypeDef;
typedef double LUA_NumberTypeDef;
typedef long long LUA_IntegerTypeDef;
typedef unsigned long long LUA_UnsignedTypeDef;
typedef ptrdiff_t LUA_KContextTypeDef;
typedef LUA_StatusTypeDef (*LUA_CFunctionTypeDef)(int *pResult, LUA_StateTypeDef *L);
typedef LUA_StatusTypeDef (*LUA_KFunctionTypeDef)(int *pResult, LUA_StateTypeDef *L, int status, LUA_KContextTypeDef ctx);
typedef LUA_StatusTypeDef (*LUA_ReaderTypeDef)(const char **pResult, LUA_StateTypeDef *L, void *ud, size_t *sz);
typedef LUA_StatusTypeDef (*LUA_WriterTypeDef)(int *pResult, LUA_StateTypeDef *L, const void *p, size_t sz, void *ud);
typedef void *(*LUA_AllocTypeDef)(void *ud, void *ptr, size_t osize, size_t nsize);
typedef LUA_StatusTypeDef (*LUA_WarnFunctionTypeDef)(void *ud, const char *msg, int tocont);
typedef struct LUA_DebugTypeDef LUA_DebugTypeDef;
typedef LUA_StatusTypeDef (*LUA_HookTypeDef)(LUA_StateTypeDef *L, LUA_DebugTypeDef *ar);
extern const char LUA_Ident[];
extern LUA_StatusTypeDef LUA_NewState(LUA_StateTypeDef **pResult, LUA_AllocTypeDef f, void *ud, unsigned seed);
extern LUA_StatusTypeDef LUA_Close(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_NewThread(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_CloseThread(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *from);
extern LUA_StatusTypeDef LUA_AtPanic(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, LUA_CFunctionTypeDef panicf);
extern LUA_StatusTypeDef LUA_Version(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_AbsIndex(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_GetTop(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_SetTop(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_PushValue(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_Rotate(LUA_StateTypeDef *L, int idx, int n);
extern LUA_StatusTypeDef LUA_Copy(LUA_StateTypeDef *L, int fromidx, int toidx);
extern LUA_StatusTypeDef LUA_CheckStack(int *pResult, LUA_StateTypeDef *L, int n);
extern LUA_StatusTypeDef LUA_XMove(LUA_StateTypeDef *from, LUA_StateTypeDef *to, int n);
extern LUA_StatusTypeDef LUA_IsNumber(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_IsString(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_IsCFunction(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_IsInteger(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_IsUserdata(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_Type(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_TypeName(const char **pResult, LUA_StateTypeDef *L, int tp);
extern LUA_StatusTypeDef LUA_ToNumberX(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int idx, int *isnum);
extern LUA_StatusTypeDef LUA_ToIntegerX(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int idx, int *isnum);
extern LUA_StatusTypeDef LUA_ToBoolean(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_ToLString(const char **pResult, LUA_StateTypeDef *L, int idx, size_t *len);
extern LUA_StatusTypeDef LUA_Rawlen(LUA_UnsignedTypeDef *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_ToCFunction(LUA_CFunctionTypeDef *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_ToUserdata(void **pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_ToThread(LUA_StateTypeDef **pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_TopOinter(const void **pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_Arith(LUA_StateTypeDef *L, int op);
extern LUA_StatusTypeDef LUA_RawEqual(int *pResult, LUA_StateTypeDef *L, int idx1, int idx2);
extern LUA_StatusTypeDef LUA_Compare(int *pResult, LUA_StateTypeDef *L, int idx1, int idx2, int op);
extern LUA_StatusTypeDef LUA_PushNil(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_PushNumber(LUA_StateTypeDef *L, LUA_NumberTypeDef n);
extern LUA_StatusTypeDef LUA_PushInteger(LUA_StateTypeDef *L, LUA_IntegerTypeDef n);
extern LUA_StatusTypeDef LUA_PushLString(const char **pResult, LUA_StateTypeDef *L, const char *s, size_t len);
extern LUA_StatusTypeDef LUA_PushExternalString(const char **pResult, LUA_StateTypeDef *L, const char *s, size_t len, LUA_AllocTypeDef falloc, void *ud);
extern LUA_StatusTypeDef LUA_PushString(const char **pResult, LUA_StateTypeDef *L, const char *s);
extern LUA_StatusTypeDef LUA_PushVfstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, va_list argp);
extern LUA_StatusTypeDef LUA_PushFstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, ...);
extern LUA_StatusTypeDef LUA_PushCClosure(LUA_StateTypeDef *L, LUA_CFunctionTypeDef fn, int n);
extern LUA_StatusTypeDef LUA_PushBoolean(LUA_StateTypeDef *L, int b);
extern LUA_StatusTypeDef LUA_PushLightUserdata(LUA_StateTypeDef *L, void *p);
extern LUA_StatusTypeDef LUA_PushThread(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_GetGlobal(int *pResult, LUA_StateTypeDef *L, const char *name);
extern LUA_StatusTypeDef LUA_GetTable(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_GetField(int *pResult, LUA_StateTypeDef *L, int idx, const char *k);
extern LUA_StatusTypeDef LUA_GetI(int *pResult, LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n);
extern LUA_StatusTypeDef LUA_RawGet(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_RawGetI(int *pResult, LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n);
extern LUA_StatusTypeDef LUA_RawGetP(int *pResult, LUA_StateTypeDef *L, int idx, const void *p);
extern LUA_StatusTypeDef LUA_CreateTable(LUA_StateTypeDef *L, int narr, int nrec);
extern LUA_StatusTypeDef LUA_NewUserdataUV(void **pResult, LUA_StateTypeDef *L, size_t sz, int nuvalue);
extern LUA_StatusTypeDef LUA_GetMetatable(int *pResult, LUA_StateTypeDef *L, int objindex);
extern LUA_StatusTypeDef LUA_GetIUserValue(int *pResult, LUA_StateTypeDef *L, int idx, int n);
extern LUA_StatusTypeDef LUA_SetGlobal(LUA_StateTypeDef *L, const char *name);
extern LUA_StatusTypeDef LUA_SetTable(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_SetField(LUA_StateTypeDef *L, int idx, const char *k);
extern LUA_StatusTypeDef LUA_SetI(LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n);
extern LUA_StatusTypeDef LUA_RawSet(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_RawSetI(LUA_StateTypeDef *L, int idx, LUA_IntegerTypeDef n);
extern LUA_StatusTypeDef LUA_RawSetP(LUA_StateTypeDef *L, int idx, const void *p);
extern LUA_StatusTypeDef LUA_SetMetatable(int *pResult, LUA_StateTypeDef *L, int objindex);
extern LUA_StatusTypeDef LUA_SetIUserValue(int *pResult, LUA_StateTypeDef *L, int idx, int n);
extern LUA_StatusTypeDef LUA_CallK(LUA_StateTypeDef *L, int nargs, int nresults, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k);
extern LUA_StatusTypeDef LUA_PCallK(int *pResult, LUA_StateTypeDef *L, int nargs, int nresults, int errfunc, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k);
extern LUA_StatusTypeDef LUA_Load(int *pResult, LUA_StateTypeDef *L, LUA_ReaderTypeDef reader, void *dt, const char *chunkname, const char *mode);
extern LUA_StatusTypeDef LUA_Dump(int *pResult, LUA_StateTypeDef *L, LUA_WriterTypeDef writer, void *data, int strip);
extern LUA_StatusTypeDef LUA_YieldK(int *pResult, LUA_StateTypeDef *L, int nresults, LUA_KContextTypeDef ctx, LUA_KFunctionTypeDef k);
extern LUA_StatusTypeDef LUA_Resume(int *pResult, LUA_StateTypeDef *L, LUA_StateTypeDef *from, int narg, int *nres);
extern LUA_StatusTypeDef LUA_Status(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_IsYieldable(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_SetWarnF(LUA_StateTypeDef *L, LUA_WarnFunctionTypeDef f, void *ud);
extern LUA_StatusTypeDef LUA_Warning(LUA_StateTypeDef *L, const char *msg, int tocont);
extern LUA_StatusTypeDef LUA_GC(int *pResult, LUA_StateTypeDef *L, int what, ...);
extern LUA_StatusTypeDef LUA_Error(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_Next(int *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_Concat(LUA_StateTypeDef *L, int n);
extern LUA_StatusTypeDef LUA_Len(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_NumberToCstring(unsigned *pResult, LUA_StateTypeDef *L, int idx, char *buff);
extern LUA_StatusTypeDef LUA_StringToNumber(size_t *pResult, LUA_StateTypeDef *L, const char *s);
extern LUA_StatusTypeDef LUA_GetAllocF(LUA_AllocTypeDef *pResult, LUA_StateTypeDef *L, void **ud);
extern LUA_StatusTypeDef LUA_SetAllocF(LUA_StateTypeDef *L, LUA_AllocTypeDef f, void *ud);
extern LUA_StatusTypeDef LUA_ToClose(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_CloseSlot(LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_GetStack(int *pResult, LUA_StateTypeDef *L, int level, LUA_DebugTypeDef *ar);
extern LUA_StatusTypeDef LUA_GetInfo(int *pResult, LUA_StateTypeDef *L, const char *what, LUA_DebugTypeDef *ar);
extern LUA_StatusTypeDef LUA_GetLocal(const char **pResult, LUA_StateTypeDef *L, const LUA_DebugTypeDef *ar, int n);
extern LUA_StatusTypeDef LUA_SetLocal(const char **pResult, LUA_StateTypeDef *L, const LUA_DebugTypeDef *ar, int n);
extern LUA_StatusTypeDef LUA_GetUpvalue(const char **pResult, LUA_StateTypeDef *L, int funcindex, int n);
extern LUA_StatusTypeDef LUA_SetUpvalue(const char **pResult, LUA_StateTypeDef *L, int funcindex, int n);
extern LUA_StatusTypeDef LUA_UpvalueId(void **pResult, LUA_StateTypeDef *L, int fidx, int n);
extern LUA_StatusTypeDef LUA_UpvalueJoin(LUA_StateTypeDef *L, int fidx1, int n1, int fidx2, int n2);
extern LUA_StatusTypeDef LUA_SetHook(LUA_StateTypeDef *L, LUA_HookTypeDef func, int mask, int count);
extern LUA_StatusTypeDef LUA_GetHook(LUA_HookTypeDef *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_GetHookMask(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_GetHookCount(int *pResult, LUA_StateTypeDef *L);
struct LUA_DebugTypeDef
{
  int event;
  const char *name;
  const char *namewhat;
  const char *what;
  const char *source;
  size_t srclen;
  int currentline;
  int linedefined;
  int lastlinedefined;
  unsigned char nups;
  unsigned char nparams;
  char isvararg;
  unsigned char extraargs;
  char istailcall;
  int ftransfer;
  int ntransfer;
  char short_src[60];
  struct LUA_CallInfoTypeDef *i_ci;
};
typedef struct LUA_AuxBufferTypeDef LUA_AuxBufferTypeDef;
typedef struct LUA_AuxRegTypeDef
{
  const char *name;
  LUA_CFunctionTypeDef func;
} LUA_AuxRegTypeDef;
extern LUA_StatusTypeDef LUA_AUX_CheckVersion(LUA_StateTypeDef *L, LUA_NumberTypeDef ver, size_t sz);
extern LUA_StatusTypeDef LUA_AUX_GetMetaField(int *pResult, LUA_StateTypeDef *L, int obj, const char *e);
extern LUA_StatusTypeDef LUA_AUX_CallMeta(int *pResult, LUA_StateTypeDef *L, int obj, const char *e);
extern LUA_StatusTypeDef LUA_AUX_ToLString(const char **pResult, LUA_StateTypeDef *L, int idx, size_t *len);
extern LUA_StatusTypeDef LUA_AUX_ArgError(LUA_StateTypeDef *L, int arg, const char *extramsg);
extern LUA_StatusTypeDef LUA_AUX_TypeError(LUA_StateTypeDef *L, int arg, const char *tname);
extern LUA_StatusTypeDef LUA_AUX_CheckLString(const char **pResult, LUA_StateTypeDef *L, int arg, size_t *l);
extern LUA_StatusTypeDef LUA_AUX_OptLString(const char **pResult, LUA_StateTypeDef *L, int arg, const char *def, size_t *l);
extern LUA_StatusTypeDef LUA_AUX_CheckNumber(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int arg);
extern LUA_StatusTypeDef LUA_AUX_OptNumber(LUA_NumberTypeDef *pResult, LUA_StateTypeDef *L, int arg, LUA_NumberTypeDef def);
extern LUA_StatusTypeDef LUA_AUX_CheckInteger(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int arg);
extern LUA_StatusTypeDef LUA_AUX_OptInteger(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int arg, LUA_IntegerTypeDef def);
extern LUA_StatusTypeDef LUA_AUX_CheckStack(LUA_StateTypeDef *L, int sz, const char *msg);
extern LUA_StatusTypeDef LUA_AUX_CheckType(LUA_StateTypeDef *L, int arg, int t);
extern LUA_StatusTypeDef LUA_AUX_CheckAny(LUA_StateTypeDef *L, int arg);
extern LUA_StatusTypeDef LUA_AUX_NewMetatable(int *pResult, LUA_StateTypeDef *L, const char *tname);
extern LUA_StatusTypeDef LUA_AUX_SetMetatable(LUA_StateTypeDef *L, const char *tname);
extern LUA_StatusTypeDef LUA_AUX_TestUdata(void **pResult, LUA_StateTypeDef *L, int ud, const char *tname);
extern LUA_StatusTypeDef LUA_AUX_CheckUdata(void **pResult, LUA_StateTypeDef *L, int ud, const char *tname);
extern LUA_StatusTypeDef LUA_AUX_Where(LUA_StateTypeDef *L, int lvl);
extern LUA_StatusTypeDef LUA_AUX_Error(LUA_StateTypeDef *L, const char *fmt, ...);
extern LUA_StatusTypeDef LUA_AUX_CheckOption(int *pResult, LUA_StateTypeDef *L, int arg, const char *def, const char * const lst[]);
extern LUA_StatusTypeDef LUA_AUX_FileResult(int *pResult, LUA_StateTypeDef *L, int stat, const char *fname);
extern LUA_StatusTypeDef LUA_AUX_ExecResult(int *pResult, LUA_StateTypeDef *L, int stat);
extern void *LUA_AUX_Alloc(void *ud, void *ptr, size_t osize, size_t nsize);
extern LUA_StatusTypeDef LUA_AUX_Ref(int *pResult, LUA_StateTypeDef *L, int t);
extern LUA_StatusTypeDef LUA_AUX_Unref(LUA_StateTypeDef *L, int t, int ref);
extern LUA_StatusTypeDef LUA_AUX_LoadFileX(int *pResult, LUA_StateTypeDef *L, const char *filename, const char *mode);
extern LUA_StatusTypeDef LUA_AUX_LoadBufferX(int *pResult, LUA_StateTypeDef *L, const char *buff, size_t sz, const char *name, const char *mode);
extern LUA_StatusTypeDef LUA_AUX_LoadString(int *pResult, LUA_StateTypeDef *L, const char *s);
extern LUA_StatusTypeDef LUA_AUX_NewState(LUA_StateTypeDef **pResult);
extern LUA_StatusTypeDef LUA_AUX_MakeSeed(unsigned int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_AUX_Len(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, int idx);
extern LUA_StatusTypeDef LUA_AUX_AddGsub(LUA_AuxBufferTypeDef *b, const char *s, const char *p, const char *r);
extern LUA_StatusTypeDef LUA_AUX_Gsub(const char **pResult, LUA_StateTypeDef *L, const char *s, const char *p, const char *r);
extern LUA_StatusTypeDef LUA_AUX_SetFunctions(LUA_StateTypeDef *L, const LUA_AuxRegTypeDef *l, int nup);
extern LUA_StatusTypeDef LUA_AUX_GetSubTable(int *pResult, LUA_StateTypeDef *L, int idx, const char *fname);
extern LUA_StatusTypeDef LUA_AUX_Traceback(LUA_StateTypeDef *L, LUA_StateTypeDef *L1, const char *msg, int level);
extern LUA_StatusTypeDef LUA_AUX_RequireF(LUA_StateTypeDef *L, const char *modname, LUA_CFunctionTypeDef openf, int glb);
struct LUA_AuxBufferTypeDef
{
  char *b;
  size_t size;
  size_t n;
  LUA_StateTypeDef *L;
  union 
  {
    long double u;
    void *s;
    long long l;
    char b[(int) ((16 * (sizeof(void *))) * (sizeof(LUA_NumberTypeDef)))];
  } init;
};
extern LUA_StatusTypeDef LUA_AUX_BuffInit(LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *B);
extern LUA_StatusTypeDef LUA_AUX_PrepBuffSize(char **pResult, LUA_AuxBufferTypeDef *B, size_t sz);
extern LUA_StatusTypeDef LUA_AUX_AddLString(LUA_AuxBufferTypeDef *B, const char *s, size_t l);
extern LUA_StatusTypeDef LUA_AUX_AddString(LUA_AuxBufferTypeDef *B, const char *s);
extern LUA_StatusTypeDef LUA_AUX_AddValue(LUA_AuxBufferTypeDef *B);
extern LUA_StatusTypeDef LUA_AUX_PushResult(LUA_AuxBufferTypeDef *B);
extern LUA_StatusTypeDef LUA_AUX_PushResultSize(LUA_AuxBufferTypeDef *B, size_t sz);
extern LUA_StatusTypeDef LUA_AUX_BuffInitSize(char **pResult, LUA_StateTypeDef *L, LUA_AuxBufferTypeDef *B, size_t sz);
typedef struct LUA_AuxStreamTypeDef
{
  FILE *f;
  LUA_CFunctionTypeDef closef;
} LUA_AuxStreamTypeDef;
extern LUA_StatusTypeDef LUA_LIB_OpenBase(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenPackage(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenCoroutine(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenDebug(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenIo(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenMath(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenOs(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenString(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenTable(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LIB_OpenUtf8(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_AUX_OpenSelectedLibs(LUA_StateTypeDef *L, int load, int preload);

#define LUA_ERRERR 5
#define LUA_ERRFILE (LUA_ERRERR+1)
#define LUA_LDIR LUA_ROOT "share/lua/" LUA_VDIR "/"
#define LUA_VERSION_MAJOR LUAI_TOSTR(LUA_VERSION_MAJOR_N)
#define LUA_OPBOR 8
#define LUA_OPMOD 3
#define LUA_IOLIBNAME "io"
#define LUA_RELEASE LUA_VERSION "." LUA_VERSION_RELEASE
#define LUA_EXEC_DIR "!"
#define LUA_GLIBK 1
#define LUA_TLIGHTUSERDATA 2
#define LUA_PATH_MARK "?"
#define LUA_OPMUL 2
#define LUA_EXTRASPACE (sizeof(void *))
#define LUA_NOREF (-2)
#define LUA_INT_LONG 2
#define LUA_TBOOLEAN 1
#define LUA_PATH_DEFAULT LUA_LDIR "?.lua;" LUA_LDIR "?/init.lua;" LUA_CDIR "?.lua;" LUA_CDIR "?/init.lua;" "./?.lua;" "./?/init.lua"
#define LUA_GCRESTART 1
#define LUA_FLOAT_FLOAT 1
#define LUA_GCCOUNTB 4
#define LUA_NUMBER_FRMLEN ""
#define LUA_HOOKCALL 0
#define LUA_ERRMEM 4
#define LUA_GCCOUNT 3
#define LUA_OPADD 0
#define LUA_VERSION_NUM (LUA_VERSION_MAJOR_N * 100 + LUA_VERSION_MINOR_N)
#define LUA_STRLIBK (LUA_OSLIBK << 1)
#define LUA_MINSTACK 20
#define LUA_C89_NUMBERS 0
#define LUA_ROOT "/usr/local/"
#define LUA_SIGNATURE "\x1bLua"
#define LUA_GCGEN 7
#define LUA_VERSION_RELEASE LUAI_TOSTR(LUA_VERSION_RELEASE_N)
#define LUA_OPUNM 12
#define LUA_GCPSTEPSIZE 5
#define LUA_FLOAT_DEFAULT LUA_FLOAT_DOUBLE
#define LUAI_UACINT LUA_INTEGER
#define LUA_HOOKTAILCALL 4
#define LUA_KCONTEXT ptrdiff_t
#define LUA_OK 0
#define LUA_COMPAT_GLOBAL 1
#define LUA_NUMBER_FMT "%.15g"
#define LUA_MAXUNSIGNED ULLONG_MAX
#define LUA_INT_LONGLONG 3
#define LUA_CPATH_DEFAULT LUA_CDIR "?.so;" LUA_CDIR "loadall.so;" "./?.so"
#define LUA_RIDX_MAINTHREAD 3
#define LUA_MULTRET (-1)
#define LUA_MATHLIBNAME "math"
#define LUA_COPYRIGHT LUA_RELEASE "  Copyright (C) 1994-2026 Lua.org, PUC-Rio"
#define LUA_VERSION_MINOR_N 5
#define LUA_MASKCALL (1 << LUA_HOOKCALL)
#define LUA_OPBAND 7
#define LUAI_MAXALIGN long double u; void *s; long long l
#define LUA_UNSIGNED unsigned LUAI_UACINT
#define LUA_TNUMBER 3
#define LUA_IGMARK "-"
#define LUA_GCPARAM 9
#define LUA_TUSERDATA 7
#define LUA_DIRSEP "/"
#define LUA_OPEQ 0
#define LUA_REFNIL (-1)
#define LUA_FLOAT_LONGDOUBLE 3
#define LUA_OPLE 2
#define LUA_OPLT 1
#define LUA_MININTEGER LLONG_MIN
#define LUA_TTABLE 5
#define LUA_GCCOLLECT 2
#define LUAI_IS32INT ((UINT_MAX >> 30) >= 3)
#define LUA_MASKRET (1 << LUA_HOOKRET)
#define LUA_VERSUFFIX "_" LUA_VERSION_MAJOR "_" LUA_VERSION_MINOR
#define LUA_RIDX_LAST 3
#define LUA_COLIBNAME "coroutine"
#define LUA_LOADLIBK (LUA_GLIBK << 1)
#define LUA_TNONE (-1)
#define LUA_IOLIBK (LUA_DBLIBK << 1)
#define LUA_INTEGER long long
#define LUA_GCPPAUSE 3
#define LUA_VERSION_RELEASE_NUM (LUA_VERSION_NUM * 100 + LUA_VERSION_RELEASE_N)
#define LUA_OPDIV 5
#define LUA_TABLIBNAME "table"
#define LUA_DBLIBNAME "debug"
#define LUA_AUTHORS "R. Ierusalimschy, L. H. de Figueiredo, W. Celes"
#define LUA_ERRRUN 2
#define LUA_RIDX_GLOBALS 2
#define LUA_INTEGER_FMT "%" LUA_INTEGER_FRMLEN "d"
#define LUA_HOOKLINE 2
#define LUA_LOADED_TABLE "_LOADED"
#define LUA_VDIR LUA_VERSION_MAJOR "." LUA_VERSION_MINOR
#define LUA_NUMBER_FMT_N "%.17g"
#define LUA_OPIDIV 6
#define LUA_FLOAT_TYPE LUA_FLOAT_DEFAULT
#define LUA_TSTRING 4
#define LUA_GCPMINORMUL 0
#define LUA_NUMTYPES 9
#define LUA_GCPSTEPMUL 4
#define LUA_HOOKCOUNT 3
#define LUA_MAXINTEGER LLONG_MAX
#define LUA_GNAME "_G"
#define LUAI_UACNUMBER double
#define LUA_TNIL 0
#define LUA_OPSHL 10
#define LUAL_BUFFERSIZE ((int)(16 * sizeof(void*) * sizeof(LUA_NumberTypeDef)))
#define LUA_INT_DEFAULT LUA_INT_LONGLONG
#define LUA_UTF8LIBK (LUA_TABLIBK << 1)
#define LUA_HOOKRET 1
#define LUA_GCPMINORMAJOR 2
#define LUA_GCPMAJORMINOR 1
#define LUA_OPSHR 11
#define LUA_TTHREAD 8
#define LUA_OSLIBNAME "os"
#define LUA_PRELOAD_TABLE "_PRELOAD"
#define LUA_FLOAT_DOUBLE 2
#define LUA_REGISTRYINDEX (-(INT_MAX/2 + 1000))
#define LUA_GCPN 6
#define LUAL_NUMSIZES (sizeof(LUA_IntegerTypeDef)*16 + sizeof(LUA_NumberTypeDef))
#define LUA_OPSUB 1
#define LUA_MASKLINE (1 << LUA_HOOKLINE)
#define LUA_YIELD 1
#define LUA_INTEGER_FRMLEN "ll"
#define LUA_VERSION "Lua " LUA_VERSION_MAJOR "." LUA_VERSION_MINOR
#define LUA_GCSTEP 5
#define LUA_GCSTOP 0
#define LUA_OPBXOR 9
#define LUA_ERRSYNTAX 3
#define LUA_OSLIBK (LUA_MATHLIBK << 1)
#define LUA_CDIR LUA_ROOT "lib/lua/" LUA_VDIR "/"
#define LUA_VERSION_MAJOR_N 5
#define LUA_N2SBUFFSZ 64
#define LUA_MASKCOUNT (1 << LUA_HOOKCOUNT)
#define LUA_OPPOW 4
#define LUA_OPBNOT 13
#define LUA_GCINC 8
#define LUA_LOADLIBNAME "package"
#define LUA_IDSIZE 60
#define LUA_GCISRUNNING 6
#define LUA_TFUNCTION 6
#define LUA_COLIBK (LUA_LOADLIBK << 1)
#define LUA_STRLIBNAME "string"
#define LUA_UTF8LIBNAME "utf8"
#define LUA_VERSION_RELEASE_N 1
#define LUA_INT_INT 1
#define LUA_PATH_SEP ";"
#define LUA_API extern
#define LUA_DBLIBK (LUA_COLIBK << 1)
#define LUA_VERSION_MINOR LUAI_TOSTR(LUA_VERSION_MINOR_N)
#define LUA_INT_TYPE LUA_INT_DEFAULT
#define LUA_MATHLIBK (LUA_IOLIBK << 1)
#define LUA_TABLIBK (LUA_STRLIBK << 1)
#define LUA_FILEHANDLE "FILE*"
#define LUA_NUMBER double

/* Use inside a status-returning C callback; errors and yields return immediately. */
#define LUA_TRY(Expression) do { \
  LUA_StatusTypeDef LUA_TryStatus = (Expression); \
  if (LUA_TryStatus != LUA_STATUS_OK) return LUA_TryStatus; \
} while (0)
#define LUA_Pop(L, Count) LUA_SetTop((L), -(Count) - 1)
#define LUA_NewTable(L) LUA_CreateTable((L), 0, 0)
#define LUA_AUX_OpenLibs(L) LUA_AUX_OpenSelectedLibs((L), ~0, 0)
#define LUA_PushCFunction(L, Fn) LUA_PushCClosure((L), (Fn), 0)
#define LUA_ToString(Result, L, Index) LUA_ToLString((Result), (L), (Index), NULL)
#define LUA_ToInteger(Result, L, Index) LUA_ToIntegerX((Result), (L), (Index), NULL)
#define LUA_ToNumber(Result, L, Index) LUA_ToNumberX((Result), (L), (Index), NULL)
#define LUA_Call(L, NArgs, NResults) LUA_CallK((L), (NArgs), (NResults), 0, NULL)
#define LUA_PCall(Result, L, NArgs, NResults, ErrFunc) \
  LUA_PCallK((Result), (L), (NArgs), (NResults), (ErrFunc), 0, NULL)
#define LUA_GetExtraSpace(L) ((void *)((char *)(L) - sizeof(void *)))
#define LUA_UpvalueIndex(Index) (LUA_REGISTRYINDEX - (Index))

#endif
