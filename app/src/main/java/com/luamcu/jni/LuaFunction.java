package com.luamcu.jni;

/**
 * A Java function exposed to Lua as a global Lua function.
 *
 * <p>Arguments are converted from Lua values; returned objects are converted
 * back to Lua values and become the function's return values. An exception
 * thrown here propagates to Lua as a runtime error.
 */
public interface LuaFunction {
    Object[] invoke(Object... args) throws Exception;
}
