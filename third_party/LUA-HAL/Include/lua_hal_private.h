/* SPDX-License-Identifier: MIT
 * Lua MCU, derived from Lua 5.5.1. Copyright (C) 1994-2026 Lua.org, PUC-Rio.
 * Modifications Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#ifndef LUA_HAL_PRIVATE_H
#define LUA_HAL_PRIVATE_H
#include "lua_hal.h"
enum {
  LUA_CONTROL_DISPATCH = 0x80,
  LUA_CONTROL_RETURN_TO_BASE = 0x100
};
typedef ptrdiff_t LUA_MemSizeTypeDef;
typedef size_t LUA_UnsignedMemSizeTypeDef;
typedef unsigned char LUA_ByteTypeDef;
typedef signed char LUA_SignedByteTypeDef;
typedef LUA_ByteTypeDef LUA_ThreadStatusTypeDef;
typedef double LUA_VarArgNumberTypeDef;
typedef long long LUA_VarArgIntegerTypeDef;
typedef void (*LUA_VoidfTypeDef)(void);
typedef unsigned int LUA_UInt32TypeDef;
typedef struct LUA_CallInfoTypeDef LUA_CallInfoTypeDef;
typedef union LUA_ValueTypeDef
{
  struct LUA_GCObjectTypeDef *gc;
  void *p;
  LUA_CFunctionTypeDef f;
  LUA_IntegerTypeDef i;
  LUA_NumberTypeDef n;
  LUA_ByteTypeDef ub;
} LUA_ValueTypeDef;
typedef struct LUA_TValueTypeDef
{
  LUA_ValueTypeDef value_;
  LUA_ByteTypeDef tt_;
} LUA_TValueTypeDef;
typedef union LUA_StackValueTypeDef
{
  LUA_TValueTypeDef val;
  struct 
  {
    LUA_ValueTypeDef value_;
    LUA_ByteTypeDef tt_;
    unsigned short delta;
  } tbclist;
} LUA_StackValueTypeDef;
typedef LUA_StackValueTypeDef *LUA_StkIdTypeDef;
typedef union 
{
  LUA_StkIdTypeDef p;
  ptrdiff_t offset;
} LUA_StkIdRelTypeDef;
typedef struct LUA_GCObjectTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
} LUA_GCObjectTypeDef;
typedef struct LUA_TStringTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef extra;
  LUA_SignedByteTypeDef shrlen;
  unsigned int hash;
  union 
  {
    size_t lnglen;
    struct LUA_TStringTypeDef *hnext;
  } u;
  char *contents;
  LUA_AllocTypeDef falloc;
  void *ud;
} LUA_TStringTypeDef;
typedef union LUA_UValueTypeDef
{
  LUA_TValueTypeDef uv;
  long double u;
  void *s;
  long long l;
} LUA_UValueTypeDef;
typedef struct LUA_UdataTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  unsigned short nuvalue;
  size_t len;
  struct LUA_TableTypeDef *metatable;
  LUA_GCObjectTypeDef *gclist;
  LUA_UValueTypeDef uv[1];
} LUA_UdataTypeDef;
typedef struct LUA_Udata0TypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  unsigned short nuvalue;
  size_t len;
  struct LUA_TableTypeDef *metatable;
  union 
  {
    long double u;
    void *s;
    long long l;
  } bindata;
} LUA_Udata0TypeDef;
typedef LUA_UInt32TypeDef LUA_InstructionTypeDef;
typedef struct LUA_UpvaldescTypeDef
{
  LUA_TStringTypeDef *name;
  LUA_ByteTypeDef instack;
  LUA_ByteTypeDef idx;
  LUA_ByteTypeDef kind;
} LUA_UpvaldescTypeDef;
typedef struct LUA_LocVarTypeDef
{
  LUA_TStringTypeDef *varname;
  int startpc;
  int endpc;
} LUA_LocVarTypeDef;
typedef struct LUA_AbsLineInfoTypeDef
{
  int pc;
  int line;
} LUA_AbsLineInfoTypeDef;
typedef struct LUA_ProtoTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef numparams;
  LUA_ByteTypeDef flag;
  LUA_ByteTypeDef maxstacksize;
  int sizeupvalues;
  int sizek;
  int sizecode;
  int sizelineinfo;
  int sizep;
  int sizelocvars;
  int sizeabslineinfo;
  int linedefined;
  int lastlinedefined;
  LUA_TValueTypeDef *k;
  LUA_InstructionTypeDef *code;
  struct LUA_ProtoTypeDef **p;
  LUA_UpvaldescTypeDef *upvalues;
  LUA_SignedByteTypeDef *lineinfo;
  LUA_AbsLineInfoTypeDef *abslineinfo;
  LUA_LocVarTypeDef *locvars;
  LUA_TStringTypeDef *source;
  LUA_GCObjectTypeDef *gclist;
} LUA_ProtoTypeDef;
typedef struct LUA_UpValTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  union 
  {
    LUA_TValueTypeDef *p;
    ptrdiff_t offset;
  } v;
  union 
  {
    struct 
    {
      struct LUA_UpValTypeDef *next;
      struct LUA_UpValTypeDef **previous;
    } open;
    LUA_TValueTypeDef value;
  } u;
} LUA_UpValTypeDef;
typedef struct LUA_CClosureTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef nupvalues;
  LUA_GCObjectTypeDef *gclist;
  LUA_CFunctionTypeDef f;
  LUA_TValueTypeDef upvalue[1];
} LUA_CClosureTypeDef;
typedef struct LUA_LClosureTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef nupvalues;
  LUA_GCObjectTypeDef *gclist;
  struct LUA_ProtoTypeDef *p;
  LUA_UpValTypeDef *upvals[1];
} LUA_LClosureTypeDef;
typedef union LUA_ClosureTypeDef
{
  LUA_CClosureTypeDef c;
  LUA_LClosureTypeDef l;
} LUA_ClosureTypeDef;
typedef union LUA_NodeTypeDef
{
  struct NodeKey
  {
    LUA_ValueTypeDef value_;
    LUA_ByteTypeDef tt_;
    LUA_ByteTypeDef key_tt;
    int next;
    LUA_ValueTypeDef key_val;
  } u;
  LUA_TValueTypeDef i_val;
} LUA_NodeTypeDef;
typedef struct LUA_TableTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef flags;
  LUA_ByteTypeDef lsizenode;
  unsigned int asize;
  LUA_ValueTypeDef *array;
  LUA_NodeTypeDef *node;
  struct LUA_TableTypeDef *metatable;
  LUA_GCObjectTypeDef *gclist;
} LUA_TableTypeDef;
extern int LUA_OBJECT_Utf8esc(char *buff, LUA_UInt32TypeDef x);
extern LUA_ByteTypeDef LUA_OBJECT_Ceillog2(unsigned int x);
extern LUA_ByteTypeDef LUA_OBJECT_Codeparam(unsigned int p);
extern LUA_MemSizeTypeDef LUA_OBJECT_Applyparam(LUA_ByteTypeDef p, LUA_MemSizeTypeDef x);
extern LUA_StatusTypeDef LUA_OBJECT_RawArith(int *pResult, LUA_StateTypeDef *L, int op, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_TValueTypeDef *res);
extern LUA_StatusTypeDef LUA_OBJECT_Arith(LUA_StateTypeDef *L, int op, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res);
extern size_t LUA_OBJECT_Str2Num(const char *s, LUA_TValueTypeDef *o);
extern unsigned LUA_OBJECT_ToStringBuff(const LUA_TValueTypeDef *obj, char *buff);
extern LUA_ByteTypeDef LUA_OBJECT_HexaValue(int c);
extern LUA_StatusTypeDef LUA_OBJECT_ToString(LUA_StateTypeDef *L, LUA_TValueTypeDef *obj);
extern LUA_StatusTypeDef LUA_OBJECT_PushVfstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, va_list argp);
extern LUA_StatusTypeDef LUA_OBJECT_PushFstring(const char **pResult, LUA_StateTypeDef *L, const char *fmt, ...);
extern void LUA_OBJECT_ChunkId(char *out, const char *source, size_t srclen);
typedef enum 
{
  TM_INDEX,
  TM_NEWINDEX,
  TM_GC,
  TM_MODE,
  TM_LEN,
  TM_EQ,
  TM_ADD,
  TM_SUB,
  TM_MUL,
  TM_MOD,
  TM_POW,
  TM_DIV,
  TM_IDIV,
  TM_BAND,
  TM_BOR,
  TM_BXOR,
  TM_SHL,
  TM_SHR,
  TM_UNM,
  TM_BNOT,
  TM_LT,
  TM_LE,
  TM_CONCAT,
  TM_CALL,
  TM_CLOSE,
  TM_N
} LUA_TMSTypeDef;
extern const char * const luaT_typenames_[(9 + 1) + 2];
extern LUA_StatusTypeDef LUA_TM_ObjTypeName(const char **pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *o);
extern const LUA_TValueTypeDef *LUA_TM_GetTm(LUA_TableTypeDef *events, LUA_TMSTypeDef event, LUA_TStringTypeDef *ename);
extern const LUA_TValueTypeDef *LUA_TM_GetTmbyobj(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_Init(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_TM_CallTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *f, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, const LUA_TValueTypeDef *p3);
extern LUA_StatusTypeDef LUA_TM_CallTMres(LUA_ByteTypeDef *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *f, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef p3);
extern LUA_StatusTypeDef LUA_TM_TrybinTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_StkIdTypeDef res, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_TryConcatTM(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_TM_TrybinassocTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, int inv, LUA_StkIdTypeDef res, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_TrybiniTM(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, LUA_IntegerTypeDef i2, int inv, LUA_StkIdTypeDef res, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_CallOrderTM(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_CallOrderiTM(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, int v2, int inv, int isfloat, LUA_TMSTypeDef event);
extern LUA_StatusTypeDef LUA_TM_Adjustvarargs(LUA_StateTypeDef *L, struct LUA_CallInfoTypeDef *ci, const LUA_ProtoTypeDef *p);
extern void LUA_TM_GetVararg(LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef ra, LUA_TValueTypeDef *rc);
extern LUA_StatusTypeDef LUA_TM_GetVarargs(LUA_StateTypeDef *L, struct LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef where, int wanted, int vatab);
extern LUA_StatusTypeDef LUA_MEM_ToObig(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_MEM_ReAlloc(void **pResult, LUA_StateTypeDef *L, void *block, size_t oldsize, size_t size);
extern LUA_StatusTypeDef LUA_MEM_SafereAlloc(void **pResult, LUA_StateTypeDef *L, void *block, size_t oldsize, size_t size);
extern void LUA_MEM_Free(LUA_StateTypeDef *L, void *block, size_t osize);
extern LUA_StatusTypeDef LUA_MEM_Growaux(void **pResult, LUA_StateTypeDef *L, void *block, int nelems, int *size, unsigned size_elem, int limit, const char *what);
extern LUA_StatusTypeDef LUA_MEM_ShrinkvecToR(void **pResult, LUA_StateTypeDef *L, void *block, int *nelem, int final_n, unsigned size_elem);
extern LUA_StatusTypeDef LUA_MEM_MAlloc(void **pResult, LUA_StateTypeDef *L, size_t size, int tag);
typedef struct Zio LUA_ZIOTypeDef;
typedef struct LUA_MbufferTypeDef
{
  char *buffer;
  size_t n;
  size_t buffsize;
} LUA_MbufferTypeDef;
extern void LUA_ZIO_Init(LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, LUA_ReaderTypeDef reader, void *data);
extern LUA_StatusTypeDef LUA_ZIO_Read(size_t *pResult, LUA_ZIOTypeDef *z, void *b, size_t n);
extern LUA_StatusTypeDef LUA_ZIO_GetAddR(const void **pResult, LUA_ZIOTypeDef *z, size_t n);
struct Zio
{
  size_t n;
  const char *p;
  LUA_ReaderTypeDef reader;
  void *data;
  LUA_StateTypeDef *L;
};
extern LUA_StatusTypeDef LUA_ZIO_Fill(int *pResult, LUA_ZIOTypeDef *z);
typedef struct LUA_StringtableTypeDef
{
  LUA_TStringTypeDef **hash;
  int nuse;
  int size;
} LUA_StringtableTypeDef;
struct LUA_CallInfoTypeDef
{
  LUA_StkIdRelTypeDef func;
  LUA_StkIdRelTypeDef top;
  struct LUA_CallInfoTypeDef *previous;
  struct LUA_CallInfoTypeDef *next;
  union 
  {
    struct 
    {
      const LUA_InstructionTypeDef *savedpc;
      volatile sig_atomic_t trap;
      int nextraargs;
    } l;
    struct 
    {
      LUA_KFunctionTypeDef k;
      ptrdiff_t old_errfunc;
      LUA_KContextTypeDef ctx;
    } c;
  } u;
  union 
  {
    int funcidx;
    int nyield;
    int nres;
  } u2;
  LUA_UInt32TypeDef callstatus;
};
struct LUA_StateTypeDef
{
  struct LUA_GCObjectTypeDef *next;
  LUA_ByteTypeDef tt;
  LUA_ByteTypeDef marked;
  LUA_ByteTypeDef allowhook;
  LUA_ThreadStatusTypeDef status;
  LUA_StkIdRelTypeDef top;
  struct LUA_Global_StateTypeDef *l_G;
  LUA_CallInfoTypeDef *ci;
  LUA_StkIdRelTypeDef stack_last;
  LUA_StkIdRelTypeDef stack;
  LUA_UpValTypeDef *openupval;
  LUA_StkIdRelTypeDef tbclist;
  LUA_GCObjectTypeDef *gclist;
  struct LUA_StateTypeDef *twups;
  unsigned int ProtectedDepth;
  LUA_CallInfoTypeDef base_ci;
  volatile LUA_HookTypeDef hook;
  ptrdiff_t errfunc;
  LUA_UInt32TypeDef nCcalls;
  unsigned int VMDispatchEnabled;
  int oldpc;
  int nci;
  int basehookcount;
  int hookcount;
  volatile sig_atomic_t hookmask;
  struct 
  {
    int ftransfer;
    int ntransfer;
  } transferinfo;
};
typedef struct LUA_LXTypeDef
{
  LUA_ByteTypeDef extra_[sizeof(void *)];
  LUA_StateTypeDef l;
} LUA_LXTypeDef;
typedef struct LUA_Global_StateTypeDef
{
  LUA_AllocTypeDef frealloc;
  void *ud;
  LUA_MemSizeTypeDef GCtotalbytes;
  LUA_MemSizeTypeDef GCdebt;
  LUA_MemSizeTypeDef GCmarked;
  LUA_MemSizeTypeDef GCmajorminor;
  LUA_StringtableTypeDef strt;
  LUA_TValueTypeDef l_registry;
  LUA_TValueTypeDef nilvalue;
  unsigned int seed;
  LUA_ByteTypeDef gcparams[6];
  LUA_ByteTypeDef currentwhite;
  LUA_ByteTypeDef gcstate;
  LUA_ByteTypeDef gckind;
  LUA_ByteTypeDef gcstopem;
  LUA_ByteTypeDef gcstp;
  LUA_ByteTypeDef gcemergency;
  LUA_GCObjectTypeDef *allgc;
  LUA_GCObjectTypeDef **sweepgc;
  LUA_GCObjectTypeDef *finobj;
  LUA_GCObjectTypeDef *gray;
  LUA_GCObjectTypeDef *grayagain;
  LUA_GCObjectTypeDef *weak;
  LUA_GCObjectTypeDef *ephemeron;
  LUA_GCObjectTypeDef *allweak;
  LUA_GCObjectTypeDef *tobefnz;
  LUA_GCObjectTypeDef *fixedgc;
  LUA_GCObjectTypeDef *survival;
  LUA_GCObjectTypeDef *old1;
  LUA_GCObjectTypeDef *reallyold;
  LUA_GCObjectTypeDef *firstold1;
  LUA_GCObjectTypeDef *finobjsur;
  LUA_GCObjectTypeDef *finobjold1;
  LUA_GCObjectTypeDef *finobjrold;
  struct LUA_StateTypeDef *twups;
  LUA_CFunctionTypeDef panic;
  LUA_TStringTypeDef *memerrmsg;
  LUA_TStringTypeDef *tmname[TM_N];
  struct LUA_TableTypeDef *mt[9];
  LUA_TStringTypeDef *strcache[53][2];
  LUA_WarnFunctionTypeDef warnf;
  void *ud_warn;
  LUA_LXTypeDef mainth;
} LUA_Global_StateTypeDef;
union GCUnion
{
  LUA_GCObjectTypeDef gc;
  struct LUA_TStringTypeDef ts;
  struct LUA_UdataTypeDef u;
  union LUA_ClosureTypeDef cl;
  struct LUA_TableTypeDef h;
  struct LUA_ProtoTypeDef p;
  struct LUA_StateTypeDef th;
  struct LUA_UpValTypeDef upv;
};
extern void LUA_STATE_SetDebt(LUA_Global_StateTypeDef *g, LUA_MemSizeTypeDef debt);
extern LUA_StatusTypeDef LUA_STATE_FreeThread(LUA_StateTypeDef *L, LUA_StateTypeDef *L1);
extern LUA_StatusTypeDef LUA_STATE_ThreadSize(LUA_UnsignedMemSizeTypeDef *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_STATE_ExtendCI(LUA_CallInfoTypeDef **pResult, LUA_StateTypeDef *L, int err);
extern void LUA_STATE_ShrinkCI(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_STATE_CheckCStack(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_STATE_IncCStack(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_STATE_Warning(LUA_StateTypeDef *L, const char *msg, int tocont);
extern LUA_StatusTypeDef LUA_STATE_WarnError(LUA_StateTypeDef *L, const char *where);
extern LUA_StatusTypeDef LUA_STATE_ReSetThread(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef status);
extern int LUA_DEBUG_GetFuncLine(const LUA_ProtoTypeDef *f, int pc);
extern const char *LUA_DEBUG_FindLocal(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, int n, LUA_StkIdTypeDef *pos);
extern LUA_StatusTypeDef LUA_DEBUG_TypeError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, const char *opname);
extern LUA_StatusTypeDef LUA_DEBUG_CallError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o);
extern LUA_StatusTypeDef LUA_DEBUG_ForError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *o, const char *what);
extern LUA_StatusTypeDef LUA_DEBUG_ConcatError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2);
extern LUA_StatusTypeDef LUA_DEBUG_OpintError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2, const char *msg);
extern LUA_StatusTypeDef LUA_DEBUG_ToIntError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2);
extern LUA_StatusTypeDef LUA_DEBUG_OrderError(LUA_StateTypeDef *L, const LUA_TValueTypeDef *p1, const LUA_TValueTypeDef *p2);
extern LUA_StatusTypeDef LUA_DEBUG_ErrnNil(LUA_StateTypeDef *L, LUA_LClosureTypeDef *cl, int k);
extern LUA_StatusTypeDef LUA_DEBUG_RunError(LUA_StateTypeDef *L, const char *fmt, ...);
extern LUA_StatusTypeDef LUA_DEBUG_AddInfo(const char **pResult, LUA_StateTypeDef *L, const char *msg, LUA_TStringTypeDef *src, int line);
extern LUA_StatusTypeDef LUA_DEBUG_ErrorMsg(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_DEBUG_TraceExec(int *pResult, LUA_StateTypeDef *L, const LUA_InstructionTypeDef *pc);
extern LUA_StatusTypeDef LUA_DEBUG_TraceCall(int *pResult, LUA_StateTypeDef *L);
typedef LUA_StatusTypeDef (*LUA_PfuncTypeDef)(LUA_StateTypeDef *L, void *ud);
extern LUA_StatusTypeDef LUA_DO_Errerr(LUA_StateTypeDef *L);
extern void LUA_DO_SetErrorObj(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode, LUA_StkIdTypeDef oldtop);
extern LUA_StatusTypeDef LUA_DO_Protectedparser(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, const char *name, const char *mode);
extern LUA_StatusTypeDef LUA_DO_Hook(LUA_StateTypeDef *L, int event, int line, int fTransfer, int nTransfer);
extern LUA_StatusTypeDef LUA_DO_HookCall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci);
extern LUA_StatusTypeDef LUA_DO_PretailCall(int *pResult, LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_StkIdTypeDef func, int narg1, int delta);
extern LUA_StatusTypeDef LUA_DO_PreCall(LUA_CallInfoTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults);
extern LUA_StatusTypeDef LUA_DO_Call(LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults);
extern LUA_StatusTypeDef LUA_DO_CallNoYield(LUA_StateTypeDef *L, LUA_StkIdTypeDef func, int nResults);
extern LUA_StatusTypeDef LUA_DO_CloseProtected(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, ptrdiff_t level, LUA_ThreadStatusTypeDef status);
extern LUA_StatusTypeDef LUA_DO_PCall(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_PfuncTypeDef func, void *u, ptrdiff_t oldtop, ptrdiff_t ef);
extern LUA_StatusTypeDef LUA_DO_PosCall(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, int nres);
extern LUA_StatusTypeDef LUA_DO_ReAllocStack(int *pResult, LUA_StateTypeDef *L, int newsize, int raiseerror);
extern LUA_StatusTypeDef LUA_DO_GrowStack(int *pResult, LUA_StateTypeDef *L, int n, int raiseerror);
extern LUA_StatusTypeDef LUA_DO_ShrinkStack(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_DO_CheckMinStack(int *pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_DO_Anchorobj(LUA_StateTypeDef *L, LUA_TableTypeDef *anchor, LUA_GCObjectTypeDef *obj);
extern LUA_StatusTypeDef LUA_DO_RaiseStatus(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode);
extern LUA_StatusTypeDef LUA_DO_ReturnToBase(LUA_StateTypeDef *L, LUA_ThreadStatusTypeDef errcode);
extern LUA_StatusTypeDef LUA_DO_RunProtected(LUA_ThreadStatusTypeDef *pResult, LUA_StateTypeDef *L, LUA_PfuncTypeDef f, void *ud);
extern LUA_StatusTypeDef LUA_FUNC_NewProTo(LUA_ProtoTypeDef **pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_FUNC_NewCClosure(LUA_CClosureTypeDef **pResult, LUA_StateTypeDef *L, int nupvals);
extern LUA_StatusTypeDef LUA_FUNC_NewLClosure(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, int nupvals);
extern LUA_StatusTypeDef LUA_FUNC_InitUpvals(LUA_StateTypeDef *L, LUA_LClosureTypeDef *cl);
extern LUA_StatusTypeDef LUA_FUNC_Findupval(LUA_UpValTypeDef **pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef level);
extern LUA_StatusTypeDef LUA_FUNC_NewTbcupval(LUA_StateTypeDef *L, LUA_StkIdTypeDef level);
extern LUA_StatusTypeDef LUA_FUNC_CloseUpval(LUA_StateTypeDef *L, LUA_StkIdTypeDef level);
extern LUA_StatusTypeDef LUA_FUNC_Close(LUA_StkIdTypeDef *pResult, LUA_StateTypeDef *L, LUA_StkIdTypeDef level, LUA_ThreadStatusTypeDef status, int yy);
extern void LUA_FUNC_Unlinkupval(LUA_UpValTypeDef *uv);
extern LUA_UnsignedMemSizeTypeDef LUA_FUNC_ProToSize(LUA_ProtoTypeDef *p);
extern void LUA_FUNC_FreeproTo(LUA_StateTypeDef *L, LUA_ProtoTypeDef *f);
extern const char *LUA_FUNC_GetLocalName(const LUA_ProtoTypeDef *func, int local_number, int pc);
extern void LUA_GC_Fix(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o);
extern LUA_StatusTypeDef LUA_GC_Freeallobjects(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_GC_Step(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_GC_RuntilState(LUA_StateTypeDef *L, int state, int fast);
extern LUA_StatusTypeDef LUA_GC_Fullgc(LUA_StateTypeDef *L, int isemergency);
extern LUA_StatusTypeDef LUA_GC_NewObj(LUA_GCObjectTypeDef **pResult, LUA_StateTypeDef *L, LUA_ByteTypeDef tt, size_t sz);
extern LUA_StatusTypeDef LUA_GC_NewObjdt(LUA_GCObjectTypeDef **pResult, LUA_StateTypeDef *L, LUA_ByteTypeDef tt, size_t sz, size_t offset);
extern LUA_StatusTypeDef LUA_GC_Barrier(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o, LUA_GCObjectTypeDef *v);
extern void LUA_GC_Barrierback(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o);
extern LUA_StatusTypeDef LUA_GC_CheckFinalizer(LUA_StateTypeDef *L, LUA_GCObjectTypeDef *o, LUA_TableTypeDef *mt);
extern LUA_StatusTypeDef LUA_GC_Changemode(LUA_StateTypeDef *L, int newmode);
extern unsigned LUA_STRING_Hashlongstr(LUA_TStringTypeDef *ts);
extern int LUA_STRING_Eqstr(LUA_TStringTypeDef *a, LUA_TStringTypeDef *b);
extern LUA_StatusTypeDef LUA_STRING_ReSize(LUA_StateTypeDef *L, int newsize);
extern void LUA_STRING_Clearcache(LUA_Global_StateTypeDef *g);
extern LUA_StatusTypeDef LUA_STRING_Init(LUA_StateTypeDef *L);
extern void LUA_STRING_Remove(LUA_StateTypeDef *L, LUA_TStringTypeDef *ts);
extern LUA_StatusTypeDef LUA_STRING_NewUdata(LUA_UdataTypeDef **pResult, LUA_StateTypeDef *L, size_t s, unsigned short nuvalue);
extern LUA_StatusTypeDef LUA_STRING_NewLstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *str, size_t l);
extern LUA_StatusTypeDef LUA_STRING_New(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *str);
extern LUA_StatusTypeDef LUA_STRING_CreateLngstrobj(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, size_t l);
extern LUA_StatusTypeDef LUA_STRING_NewExtlstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, const char *s, size_t len, LUA_AllocTypeDef falloc, void *ud);
extern size_t LUA_STRING_SizeLngstr(size_t len, int kind);
extern LUA_StatusTypeDef LUA_STRING_Normstr(LUA_TStringTypeDef **pResult, LUA_StateTypeDef *L, LUA_TStringTypeDef *ts);
extern LUA_ByteTypeDef LUA_TABLE_Get(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *res);
extern LUA_ByteTypeDef LUA_TABLE_GetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *res);
extern LUA_ByteTypeDef LUA_TABLE_GetStr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *res);
extern LUA_ByteTypeDef LUA_TABLE_GetInt(LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *res);
extern const LUA_TValueTypeDef *LUA_TABLE_HGetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key);
extern int LUA_TABLE_PSetInt(LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *val);
extern int LUA_TABLE_PSetShortstr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *val);
extern int LUA_TABLE_PSetStr(LUA_TableTypeDef *t, LUA_TStringTypeDef *key, LUA_TValueTypeDef *val);
extern int LUA_TABLE_PSet(LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *val);
extern LUA_StatusTypeDef LUA_TABLE_SetInt(LUA_StateTypeDef *L, LUA_TableTypeDef *t, LUA_IntegerTypeDef key, LUA_TValueTypeDef *value);
extern LUA_StatusTypeDef LUA_TABLE_Set(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value);
extern LUA_StatusTypeDef LUA_TABLE_FinIsHSet(LUA_StateTypeDef *L, LUA_TableTypeDef *t, const LUA_TValueTypeDef *key, LUA_TValueTypeDef *value, int hres);
extern LUA_StatusTypeDef LUA_TABLE_New(LUA_TableTypeDef **pResult, LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_TABLE_ReSize(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned nasize, unsigned nhsize);
extern LUA_StatusTypeDef LUA_TABLE_ReSizeArray(LUA_StateTypeDef *L, LUA_TableTypeDef *t, unsigned nasize);
extern LUA_UnsignedMemSizeTypeDef LUA_TABLE_Size(LUA_TableTypeDef *t);
extern LUA_StatusTypeDef LUA_TABLE_Free(LUA_StateTypeDef *L, LUA_TableTypeDef *t);
extern LUA_StatusTypeDef LUA_TABLE_Next(int *pResult, LUA_StateTypeDef *L, LUA_TableTypeDef *t, LUA_StkIdTypeDef key);
extern LUA_UnsignedTypeDef LUA_TABLE_GetN(LUA_StateTypeDef *L, LUA_TableTypeDef *t);
extern LUA_StatusTypeDef LUA_CHUNK_UnDump(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *Z, LUA_TableTypeDef *anchor, const char *name, int fixed);
extern LUA_StatusTypeDef LUA_CHUNK_Dump(int *pResult, LUA_StateTypeDef *L, const LUA_ProtoTypeDef *f, LUA_WriterTypeDef w, void *data, int strip);
typedef enum 
{
  F2Ieq,
  F2Ifloor,
  F2Iceil
} LUA_F2ImodTypeDef;
extern LUA_StatusTypeDef LUA_VM_EqualObj(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *t1, const LUA_TValueTypeDef *t2);
extern LUA_StatusTypeDef LUA_VM_Lessthan(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r);
extern LUA_StatusTypeDef LUA_VM_LessEqual(int *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *l, const LUA_TValueTypeDef *r);
extern int LUA_VM_ToNumber(const LUA_TValueTypeDef *obj, LUA_NumberTypeDef *n);
extern int LUA_VM_ToInteger(const LUA_TValueTypeDef *obj, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode);
extern int LUA_VM_ToIntegerNs(const LUA_TValueTypeDef *obj, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode);
extern int LUA_VM_FltToInteger(LUA_NumberTypeDef n, LUA_IntegerTypeDef *p, LUA_F2ImodTypeDef mode);
extern LUA_StatusTypeDef LUA_VM_FinIsHGet(LUA_ByteTypeDef *pResult, LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, LUA_TValueTypeDef *key, LUA_StkIdTypeDef val, LUA_ByteTypeDef tag);
extern LUA_StatusTypeDef LUA_VM_FinIsHSet(LUA_StateTypeDef *L, const LUA_TValueTypeDef *t, LUA_TValueTypeDef *key, LUA_TValueTypeDef *val, int aux);
extern LUA_StatusTypeDef LUA_VM_FinIsHOp(LUA_StateTypeDef *L);
extern const LUA_InstructionTypeDef *LUA_VM_Runfast(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_LClosureTypeDef *cl, const LUA_TValueTypeDef *k, const LUA_InstructionTypeDef *pc);
extern LUA_StatusTypeDef LUA_VM_ExecUte(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci);
extern LUA_StatusTypeDef LUA_VM_Concat(LUA_StateTypeDef *L, int total);
extern LUA_StatusTypeDef LUA_VM_IdIv(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, LUA_IntegerTypeDef x, LUA_IntegerTypeDef y);
extern LUA_StatusTypeDef LUA_VM_Mod(LUA_IntegerTypeDef *pResult, LUA_StateTypeDef *L, LUA_IntegerTypeDef x, LUA_IntegerTypeDef y);
extern LUA_NumberTypeDef LUA_VM_Modf(LUA_StateTypeDef *L, LUA_NumberTypeDef x, LUA_NumberTypeDef y);
extern LUA_IntegerTypeDef LUA_VM_Shiftl(LUA_IntegerTypeDef x, LUA_IntegerTypeDef y);
extern LUA_StatusTypeDef LUA_VM_ObjLen(LUA_StateTypeDef *L, LUA_StkIdTypeDef ra, const LUA_TValueTypeDef *rb);
enum RESERVED
{
  TK_AND = 255 + 1,
  TK_BREAK,
  TK_DO,
  TK_ELSE,
  TK_ELSEIF,
  TK_END,
  TK_FALSE,
  TK_FOR,
  TK_FUNCTION,
  TK_GLOBAL,
  TK_GOTO,
  TK_IF,
  TK_IN,
  TK_LOCAL,
  TK_NIL,
  TK_NOT,
  TK_OR,
  TK_REPEAT,
  TK_RETURN,
  TK_THEN,
  TK_TRUE,
  TK_UNTIL,
  TK_WHILE,
  TK_IDIV,
  TK_CONCAT,
  TK_DOTS,
  TK_EQ,
  TK_GE,
  TK_LE,
  TK_NE,
  TK_SHL,
  TK_SHR,
  TK_DBCOLON,
  TK_EOS,
  TK_FLT,
  TK_INT,
  TK_NAME,
  TK_STRING
};
typedef union 
{
  LUA_NumberTypeDef r;
  LUA_IntegerTypeDef i;
  LUA_TStringTypeDef *ts;
} LUA_SemInfoTypeDef;
typedef struct LUA_TokenTypeDef
{
  int token;
  LUA_SemInfoTypeDef seminfo;
} LUA_TokenTypeDef;
typedef struct LUA_LexStateTypeDef
{
  int current;
  int linenumber;
  int lastline;
  LUA_TokenTypeDef t;
  LUA_TokenTypeDef lookahead;
  struct LUA_FuncStateTypeDef *fs;
  struct LUA_StateTypeDef *L;
  LUA_ZIOTypeDef *z;
  LUA_MbufferTypeDef *buff;
  LUA_TableTypeDef *h;
  struct LUA_DyndataTypeDef *dyd;
  LUA_TStringTypeDef *source;
  LUA_TStringTypeDef *envn;
  LUA_TStringTypeDef *brkn;
  LUA_TStringTypeDef *glbn;
} LUA_LexStateTypeDef;
extern LUA_StatusTypeDef LUA_LEX_Init(LUA_StateTypeDef *L);
extern LUA_StatusTypeDef LUA_LEX_SetInput(LUA_StateTypeDef *L, LUA_LexStateTypeDef *ls, LUA_ZIOTypeDef *z, LUA_TStringTypeDef *source, int firstchar);
extern LUA_StatusTypeDef LUA_LEX_NewString(LUA_TStringTypeDef **pResult, LUA_LexStateTypeDef *ls, const char *str, size_t l);
extern LUA_StatusTypeDef LUA_LEX_Next(LUA_LexStateTypeDef *ls);
extern LUA_StatusTypeDef LUA_LEX_Lookahead(int *pResult, LUA_LexStateTypeDef *ls);
extern LUA_StatusTypeDef LUA_LEX_SyntaxError(LUA_LexStateTypeDef *ls, const char *s);
extern LUA_StatusTypeDef LUA_LEX_ToKen2str(const char **pResult, LUA_LexStateTypeDef *ls, int token);
enum OpMode
{
  iABC,
  ivABC,
  iABx,
  iAsBx,
  iAx,
  isJ
};
typedef enum 
{
  OP_MOVE,
  OP_LOADI,
  OP_LOADF,
  OP_LOADK,
  OP_LOADKX,
  OP_LOADFALSE,
  OP_LFALSESKIP,
  OP_LOADTRUE,
  OP_LOADNIL,
  OP_GETUPVAL,
  OP_SETUPVAL,
  OP_GETTABUP,
  OP_GETTABLE,
  OP_GETI,
  OP_GETFIELD,
  OP_SETTABUP,
  OP_SETTABLE,
  OP_SETI,
  OP_SETFIELD,
  OP_NEWTABLE,
  OP_SELF,
  OP_ADDI,
  OP_ADDK,
  OP_SUBK,
  OP_MULK,
  OP_MODK,
  OP_POWK,
  OP_DIVK,
  OP_IDIVK,
  OP_BANDK,
  OP_BORK,
  OP_BXORK,
  OP_SHLI,
  OP_SHRI,
  OP_ADD,
  OP_SUB,
  OP_MUL,
  OP_MOD,
  OP_POW,
  OP_DIV,
  OP_IDIV,
  OP_BAND,
  OP_BOR,
  OP_BXOR,
  OP_SHL,
  OP_SHR,
  OP_MMBIN,
  OP_MMBINI,
  OP_MMBINK,
  OP_UNM,
  OP_BNOT,
  OP_NOT,
  OP_LEN,
  OP_CONCAT,
  OP_CLOSE,
  OP_TBC,
  OP_JMP,
  OP_EQ,
  OP_LT,
  OP_LE,
  OP_EQK,
  OP_EQI,
  OP_LTI,
  OP_LEI,
  OP_GTI,
  OP_GEI,
  OP_TEST,
  OP_TESTSET,
  OP_CALL,
  OP_TAILCALL,
  OP_RETURN,
  OP_RETURN0,
  OP_RETURN1,
  OP_FORLOOP,
  OP_FORPREP,
  OP_TFORPREP,
  OP_TFORCALL,
  OP_TFORLOOP,
  OP_SETLIST,
  OP_CLOSURE,
  OP_VARARG,
  OP_GETVARG,
  OP_ERRNNIL,
  OP_VARARGPREP,
  OP_EXTRAARG
} LUA_OpCodeTypeDef;
extern const LUA_ByteTypeDef luaP_opmodes[((int) OP_EXTRAARG) + 1];
extern int LUA_P_IsIT(LUA_InstructionTypeDef i);
typedef enum 
{
  VVOID,
  VNIL,
  VTRUE,
  VFALSE,
  VK,
  VKFLT,
  VKINT,
  VKSTR,
  VNONRELOC,
  VLOCAL,
  VVARGVAR,
  VGLOBAL,
  VUPVAL,
  VCONST,
  VINDEXED,
  VVARGIND,
  VINDEXUP,
  VINDEXI,
  VINDEXSTR,
  VJMP,
  VRELOC,
  VCALL,
  VVARARG
} LUA_ExpkindTypeDef;
typedef struct LUA_ExpdescTypeDef
{
  LUA_ExpkindTypeDef k;
  union 
  {
    LUA_IntegerTypeDef ival;
    LUA_NumberTypeDef nval;
    LUA_TStringTypeDef *strval;
    int info;
    struct 
    {
      short idx;
      LUA_ByteTypeDef t;
      LUA_ByteTypeDef ro;
      int keystr;
    } ind;
    struct 
    {
      LUA_ByteTypeDef ridx;
      short vidx;
    } var;
  } u;
  int t;
  int f;
} LUA_ExpdescTypeDef;
typedef union LUA_VardescTypeDef
{
  struct 
  {
    LUA_ValueTypeDef value_;
    LUA_ByteTypeDef tt_;
    LUA_ByteTypeDef kind;
    LUA_ByteTypeDef ridx;
    short pidx;
    LUA_TStringTypeDef *name;
  } vd;
  LUA_TValueTypeDef k;
} LUA_VardescTypeDef;
typedef struct LUA_LabeldescTypeDef
{
  LUA_TStringTypeDef *name;
  int pc;
  int line;
  short nactvar;
  LUA_ByteTypeDef close;
} LUA_LabeldescTypeDef;
typedef struct LUA_LabellistTypeDef
{
  LUA_LabeldescTypeDef *arr;
  int n;
  int size;
} LUA_LabellistTypeDef;
typedef struct LUA_DyndataTypeDef
{
  struct 
  {
    LUA_VardescTypeDef *arr;
    int n;
    int size;
  } actvar;
  LUA_LabellistTypeDef gt;
  LUA_LabellistTypeDef label;
} LUA_DyndataTypeDef;
struct LUA_BlockCntTypeDef;
typedef struct LUA_FuncStateTypeDef
{
  LUA_ProtoTypeDef *f;
  struct LUA_FuncStateTypeDef *prev;
  struct LUA_LexStateTypeDef *ls;
  struct LUA_BlockCntTypeDef *bl;
  LUA_TableTypeDef *kcache;
  int pc;
  int lasttarget;
  int previousline;
  int nk;
  int np;
  int nabslineinfo;
  int firstlocal;
  int firstlabel;
  short ndebugvars;
  short nactvar;
  LUA_ByteTypeDef nups;
  LUA_ByteTypeDef freereg;
  LUA_ByteTypeDef iwthabs;
  LUA_ByteTypeDef needclose;
} LUA_FuncStateTypeDef;
extern LUA_ByteTypeDef LUA_PARSE_NvarStack(LUA_FuncStateTypeDef *fs);
extern LUA_StatusTypeDef LUA_PARSE_CheckLimit(LUA_FuncStateTypeDef *fs, int v, int l, const char *what);
extern LUA_StatusTypeDef LUA_PARSE_Parser(LUA_LClosureTypeDef **pResult, LUA_StateTypeDef *L, LUA_ZIOTypeDef *z, LUA_TableTypeDef *anchor, LUA_MbufferTypeDef *buff, LUA_DyndataTypeDef *dyd, const char *name, int firstchar);
typedef enum LUA_BinOprTypeDef
{
  OPR_ADD,
  OPR_SUB,
  OPR_MUL,
  OPR_MOD,
  OPR_POW,
  OPR_DIV,
  OPR_IDIV,
  OPR_BAND,
  OPR_BOR,
  OPR_BXOR,
  OPR_SHL,
  OPR_SHR,
  OPR_CONCAT,
  OPR_EQ,
  OPR_LT,
  OPR_LE,
  OPR_NE,
  OPR_GT,
  OPR_GE,
  OPR_AND,
  OPR_OR,
  OPR_NOBINOPR
} LUA_BinOprTypeDef;
typedef enum LUA_UnOprTypeDef
{
  OPR_MINUS,
  OPR_BNOT,
  OPR_NOT,
  OPR_LEN,
  OPR_NOUNOPR
} LUA_UnOprTypeDef;
extern LUA_StatusTypeDef LUA_CODE_Code(int *pResult, LUA_FuncStateTypeDef *fs, LUA_InstructionTypeDef i);
extern LUA_StatusTypeDef LUA_CODE_CodeABx(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int Bx);
extern LUA_StatusTypeDef LUA_CODE_CodeABCk(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int B, int C, int k);
extern LUA_StatusTypeDef LUA_CODE_CodevABCk(int *pResult, LUA_FuncStateTypeDef *fs, LUA_OpCodeTypeDef o, int A, int B, int C, int k);
extern int LUA_CODE_Exp2const(LUA_FuncStateTypeDef *fs, const LUA_ExpdescTypeDef *e, LUA_TValueTypeDef *v);
extern LUA_StatusTypeDef LUA_CODE_Fixline(LUA_FuncStateTypeDef *fs, int line);
extern LUA_StatusTypeDef LUA_CODE_Nil(LUA_FuncStateTypeDef *fs, int from, int n);
extern LUA_StatusTypeDef LUA_CODE_CodeCheckGlobal(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var, int k, int line);
extern LUA_StatusTypeDef LUA_CODE_Reserveregs(LUA_FuncStateTypeDef *fs, int n);
extern LUA_StatusTypeDef LUA_CODE_CheckStack(LUA_FuncStateTypeDef *fs, int n);
extern LUA_StatusTypeDef LUA_CODE_Int(LUA_FuncStateTypeDef *fs, int reg, LUA_IntegerTypeDef n);
extern void LUA_CODE_Vapar2Local(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var);
extern LUA_StatusTypeDef LUA_CODE_DIsChargevars(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Exp2AnyReg(int *pResult, LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Exp2AnyRegup(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Exp2NextReg(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Exp2val(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Self(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, LUA_ExpdescTypeDef *key);
extern LUA_StatusTypeDef LUA_CODE_IndexEd(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *t, LUA_ExpdescTypeDef *k);
extern LUA_StatusTypeDef LUA_CODE_Goiftrue(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_SToRevar(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *var, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_SetReturns(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e, int nresults);
extern void LUA_CODE_SetOneret(LUA_FuncStateTypeDef *fs, LUA_ExpdescTypeDef *e);
extern LUA_StatusTypeDef LUA_CODE_Jump(int *pResult, LUA_FuncStateTypeDef *fs);
extern LUA_StatusTypeDef LUA_CODE_Ret(LUA_FuncStateTypeDef *fs, int first, int nret);
extern LUA_StatusTypeDef LUA_CODE_PAtChlIsT(LUA_FuncStateTypeDef *fs, int list, int target);
extern LUA_StatusTypeDef LUA_CODE_PAtChToHere(LUA_FuncStateTypeDef *fs, int list);
extern LUA_StatusTypeDef LUA_CODE_Concat(LUA_FuncStateTypeDef *fs, int *l1, int l2);
extern int LUA_CODE_GetLabel(LUA_FuncStateTypeDef *fs);
extern LUA_StatusTypeDef LUA_CODE_PRefIx(LUA_FuncStateTypeDef *fs, LUA_UnOprTypeDef op, LUA_ExpdescTypeDef *v, int line);
extern LUA_StatusTypeDef LUA_CODE_Infix(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef op, LUA_ExpdescTypeDef *v);
extern LUA_StatusTypeDef LUA_CODE_Posfix(LUA_FuncStateTypeDef *fs, LUA_BinOprTypeDef op, LUA_ExpdescTypeDef *v1, LUA_ExpdescTypeDef *v2, int line);
extern void LUA_CODE_SetTableSize(LUA_FuncStateTypeDef *fs, int pc, int ra, int asize, int hsize);
extern LUA_StatusTypeDef LUA_CODE_SetLIsT(LUA_FuncStateTypeDef *fs, int base, int nelems, int tostore);
extern LUA_StatusTypeDef LUA_CODE_FinIsH(LUA_FuncStateTypeDef *fs);
extern LUA_StatusTypeDef LUA_CODE_SemError(LUA_LexStateTypeDef *ls, const char *fmt, ...);
extern const LUA_ByteTypeDef luai_ctype_[255 + 2];
#endif
