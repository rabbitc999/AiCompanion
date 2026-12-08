/* SPDX-License-Identifier: MIT
 * Lua MCU, derived from Lua 5.5.1. Copyright (C) 1994-2026 Lua.org, PUC-Rio.
 * Modifications Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#ifndef LUA_HAL_CONF_H
#define LUA_HAL_CONF_H

#ifndef LUA_ENABLE_FAST_PATHS
#define LUA_ENABLE_FAST_PATHS 1
#endif

/* Native C re-entry and parser recursion share Lua's C-call budget.
 * Lua-to-Lua VM dispatch does not consume one C level per Lua frame.
 * Set this from the build system for the target's measured stack budget.
 */
#ifndef LUA_MAX_C_CALL_DEPTH
#define LUA_MAX_C_CALL_DEPTH 200
#endif

#if LUA_MAX_C_CALL_DEPTH < 20 || LUA_MAX_C_CALL_DEPTH > 60000
#error "LUA_MAX_C_CALL_DEPTH must be between 20 and 60000"
#endif

#endif
