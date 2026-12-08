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
inline static LUA_IntegerTypeDef LUA_PRIVATE_VMFAST_Fastmod(LUA_IntegerTypeDef x, LUA_IntegerTypeDef y)
{
  LUA_IntegerTypeDef result;
  if ((((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y)) <= 4294967295U)
  {
    return (LUA_IntegerTypeDef) (((unsigned int) x) % ((unsigned int) y));
  }
  if (y == (-1))
  {
    return 0;
  }
  result = x % y;
  if ((result != 0) && ((result ^ y) < 0))
  {
    result += y;
  }
  return result;
}


inline static LUA_IntegerTypeDef LUA_PRIVATE_VMFAST_Fastdiv(LUA_IntegerTypeDef x, LUA_IntegerTypeDef y)
{
  LUA_IntegerTypeDef result;
  if ((((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y)) <= 4294967295U)
  {
    return (LUA_IntegerTypeDef) (((unsigned int) x) / ((unsigned int) y));
  }
  if (y == (-1))
  {
    return (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) 0) - ((LUA_UnsignedTypeDef) x));
  }
  result = x / y;
  if (((x ^ y) < 0) && ((x % y) != 0))
  {
    result--;
  }
  return result;
}


const LUA_InstructionTypeDef *LUA_VM_Runfast(LUA_StateTypeDef *L, LUA_CallInfoTypeDef *ci, LUA_LClosureTypeDef *cl, const LUA_TValueTypeDef *k, const LUA_InstructionTypeDef *pc)
{
  LUA_StkIdTypeDef base = ci->func.p + 1;
  const LUA_TValueTypeDef *divisor_slot = 0;
  unsigned divisor = 0;
  LUA_UnsignedTypeDef inverse = 0;
  {
    while (1)
    {
      if (!1)
        break;
      {
        const LUA_InstructionTypeDef *before = pc;
        LUA_InstructionTypeDef i = *(pc++);
        LUA_TValueTypeDef *a = &(base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
        LUA_TValueTypeDef *b;
        const LUA_TValueTypeDef *c;
        LUA_IntegerTypeDef x;
        LUA_IntegerTypeDef y;
        LUA_IntegerTypeDef result;
        switch ((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0)))
        {
          {
            case OP_MOVE:
              ;
            {
              LUA_TValueTypeDef *io1 = a;
              (void) 0;
              const LUA_TValueTypeDef *io2 = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
              ;
              break;

            case OP_LOADI:
              ;
            {
              LUA_TValueTypeDef *io = a;
              (void) 0;
              io->value_.i = ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) - (((1 << ((8 + 8) + 1)) - 1) >> 1);
              io->tt_ = 3 | (0 << 4);
            }
              ;
              break;

            case OP_LOADF:
              ;
            {
              LUA_TValueTypeDef *io = a;
              (void) 0;
              io->value_.n = (LUA_NumberTypeDef) (((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0))) - (((1 << ((8 + 8) + 1)) - 1) >> 1));
              io->tt_ = 3 | (1 << 4);
            }
              ;
              break;

            case OP_LOADK:
              ;
            {
              LUA_TValueTypeDef *io1 = a;
              (void) 0;
              const LUA_TValueTypeDef *io2 = k + ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0)));
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
              ;
              break;

            case OP_LOADKX:
              ;
            {
              LUA_TValueTypeDef *io1 = a;
              (void) 0;
              const LUA_TValueTypeDef *io2 = k + ((int) (((*pc) >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << (((8 + 8) + 1) + 8))) << 0)));
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
              ;
              pc++;
              break;

            case OP_LOADFALSE:
              ;
              a->tt_ = 1 | (0 << 4);
              break;

            case OP_LOADTRUE:
              ;
              a->tt_ = 1 | (1 << 4);
              break;

            case OP_GETUPVAL:
              ;
            {
              LUA_TValueTypeDef *io1 = a;
              (void) 0;
              const LUA_TValueTypeDef *io2 = cl->upvals[(int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))]->v.p;
              io1->value_ = io2->value_;
              io1->tt_ = io2->tt_;
              (void) L;
              (void) 0;
              (void) 0;
            }
              ;
              break;

            case OP_ADDI:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if (!(b->tt_ == (3 | (0 << 4))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))) - (((1 << 8) - 1) >> 1);
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) + ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_ADD:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) + ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_SUB:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) - ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_MUL:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) * ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_MOD:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!(y != 0))
            {
              return before;
            }
              result = LUA_PRIVATE_VMFAST_Fastmod(x, y);
              goto integer_result;

            case OP_IDIV:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!(y != 0))
            {
              return before;
            }
              result = LUA_PRIVATE_VMFAST_Fastdiv(x, y);
              goto integer_result;

            case OP_BAND:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) & ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_BOR:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_BXOR:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) ^ ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_ADDK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) + ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_SUBK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) - ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_MULK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) * ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_MODK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (y == 0)
            {
              return before;
            }
              if ((((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y)) <= 4294967295U)
            {
              {
                if (divisor_slot == 0)
                {
                  {
                    divisor_slot = c;
                    divisor = (unsigned int) y;
                    inverse = (((LUA_UnsignedTypeDef) 1) << 32) / divisor;
                  }
                }
                if (c == divisor_slot)
                {
                  {
                    unsigned q = (unsigned int) ((((LUA_UnsignedTypeDef) x) * inverse) >> 32);
                    unsigned r = ((unsigned int) x) - (q * divisor);
                    if (r >= divisor)
                    {
                      {
                        r -= divisor;
                        q++;
                      }
                    }
                    result = (LUA_IntegerTypeDef) ((1) ? (r) : (q));
                    goto integer_result;
                  }
                }
              }
            }
              result = (1) ? (LUA_PRIVATE_VMFAST_Fastmod(x, y)) : (LUA_PRIVATE_VMFAST_Fastdiv(x, y));
              goto integer_result;

            case OP_IDIVK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (y == 0)
            {
              return before;
            }
              if ((((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y)) <= 4294967295U)
            {
              {
                if (divisor_slot == 0)
                {
                  {
                    divisor_slot = c;
                    divisor = (unsigned int) y;
                    inverse = (((LUA_UnsignedTypeDef) 1) << 32) / divisor;
                  }
                }
                if (c == divisor_slot)
                {
                  {
                    unsigned q = (unsigned int) ((((LUA_UnsignedTypeDef) x) * inverse) >> 32);
                    unsigned r = ((unsigned int) x) - (q * divisor);
                    if (r >= divisor)
                    {
                      {
                        r -= divisor;
                        q++;
                      }
                    }
                    result = (LUA_IntegerTypeDef) ((0) ? (r) : (q));
                    goto integer_result;
                  }
                }
              }
            }
              result = (0) ? (LUA_PRIVATE_VMFAST_Fastmod(x, y)) : (LUA_PRIVATE_VMFAST_Fastdiv(x, y));
              goto integer_result;

            case OP_BANDK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) & ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_BORK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) | ((LUA_UnsignedTypeDef) y));
              goto integer_result;

            case OP_BXORK:
              ;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              (void) 0;
              c = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              if ((!(b->tt_ == (3 | (0 << 4)))) || (!(c->tt_ == (3 | (0 << 4)))))
            {
              return before;
            }
              (void) 0;
              x = b->value_.i;
              (void) 0;
              y = c->value_.i;
              if (!1)
            {
              return before;
            }
              result = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) x) ^ ((LUA_UnsignedTypeDef) y));
              goto integer_result;
              integer_result:
            {
              {
                LUA_TValueTypeDef *io = a;
                io->value_.i = result;
                io->tt_ = 3 | (0 << 4);
              }
            }

              ;
              pc++;
              break;

            case OP_GETTABLE:
              ;

            case OP_GETI:
              ;
            {
              LUA_TableTypeDef *h;
              LUA_UnsignedTypeDef u;
              LUA_ByteTypeDef tag;
              (void) 0;
              b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              if (!(b->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                return before;
              }
              if (((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_GETI)
              {
                (void) 0;
                y = (int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              }
              else
              {
                {
                  (void) 0;
                  c = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                  if (!(c->tt_ == (3 | (0 << 4))))
                  {
                    return before;
                  }
                  (void) 0;
                  y = c->value_.i;
                }
              }
              (void) 0;
              (void) 0;
              h = (LUA_TableTypeDef *) b->value_.gc;
              u = ((LUA_UnsignedTypeDef) y) - 1u;
              if (u >= h->asize)
              {
                return before;
              }
              tag = *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u);
              if ((tag & 0x0F) == 0)
              {
                return before;
              }
              a->tt_ = tag;
              a->value_ = *((h->array - 1) - u);
              break;
            }

            case OP_SETTABLE:
              ;

            case OP_SETI:
              ;
            {
              LUA_TableTypeDef *h;
              LUA_UnsignedTypeDef u;
              if (!(a->tt_ == ((5 | (0 << 4)) | (1 << 6))))
              {
                return before;
              }
              if (((LUA_OpCodeTypeDef) ((i >> 0) & ((~((~((LUA_InstructionTypeDef) 0)) << 7)) << 0))) == OP_SETI)
              {
                (void) 0;
                y = (int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0));
              }
              else
              {
                {
                  (void) 0;
                  b = &(base + ((int) ((i >> (((0 + 7) + 8) + 1)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
                  if (!(b->tt_ == (3 | (0 << 4))))
                  {
                    return before;
                  }
                  (void) 0;
                  y = b->value_.i;
                }
              }
              const LUA_TValueTypeDef *LUA_Value2;
              if ((int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 1)) << 0)))
              {
                (void) 0;
                LUA_Value2 = k + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              }
              else
              {
                (void) 0;
                LUA_Value2 = &(base + ((int) ((i >> ((((0 + 7) + 8) + 1) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0))))->val;
              }
              c = LUA_Value2;
              if (c->tt_ & (1 << 6))
              {
                return before;
              }
              (void) 0;
              (void) 0;
              h = (LUA_TableTypeDef *) a->value_.gc;
              u = ((LUA_UnsignedTypeDef) y) - 1u;
              if (u >= h->asize)
              {
                return before;
              }
              if ((((*((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u)) & 0x0F) == 0) && (h->metatable != 0))
              {
                return before;
              }
              *((((LUA_ByteTypeDef *) h->array) + (sizeof(unsigned))) + u) = c->tt_;
              *((h->array - 1) - u) = c->value_;
              break;
            }

            case OP_FORLOOP:
              ;
            {
              LUA_StkIdTypeDef ra = base + ((int) ((i >> (0 + 7)) & ((~((~((LUA_InstructionTypeDef) 0)) << 8)) << 0)));
              LUA_UnsignedTypeDef count;
              LUA_IntegerTypeDef step;
              LUA_IntegerTypeDef index;
              if (!((&(ra + 1)->val)->tt_ == (3 | (0 << 4))))
              {
                return before;
              }
              (void) 0;
              count = (LUA_UnsignedTypeDef) (&ra->val)->value_.i;
              if (count > 0)
              {
                {
                  (void) 0;
                  step = (&(ra + 1)->val)->value_.i;
                  (void) 0;
                  index = (&(ra + 2)->val)->value_.i;
                  {
                    LUA_TValueTypeDef *io = &ra->val;
                    (void) 0;
                    io->value_.i = (LUA_IntegerTypeDef) (count - 1);
                  }
                  ;
                  {
                    LUA_TValueTypeDef *io = &(ra + 2)->val;
                    (void) 0;
                    io->value_.i = (LUA_IntegerTypeDef) (((LUA_UnsignedTypeDef) index) + ((LUA_UnsignedTypeDef) step));
                  }
                  ;
                  (void) 0;
                  pc -= (int) ((i >> ((0 + 7) + 8)) & ((~((~((LUA_InstructionTypeDef) 0)) << ((8 + 8) + 1))) << 0));
                }
              }
              if (__builtin_expect(L->hookmask != 0, 0) || __builtin_expect(ci->u.l.trap != 0, 0))
              {
                return pc;
              }
              break;
            }

            default:
              ;
              return before;

          }
        }

      }
      LUA_Continue1:
      {
        ;
      }

    }

  }
}

