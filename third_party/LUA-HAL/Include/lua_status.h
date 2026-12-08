/* SPDX-License-Identifier: MIT
 * Lua MCU, derived from Lua 5.5.1. Copyright (C) 1994-2026 Lua.org, PUC-Rio.
 * Modifications Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#ifndef LUA_STATUS_H
#define LUA_STATUS_H
typedef enum {
  LUA_STATUS_OK = 0,
  LUA_STATUS_YIELD = 1,
  LUA_STATUS_ERROR = 2,
  LUA_STATUS_SYNTAX = 3,
  LUA_STATUS_MEMORY = 4,
  LUA_STATUS_HANDLER = 5
} LUA_StatusTypeDef;
#endif
