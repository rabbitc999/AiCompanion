package com.luamcu.jni;

/**
 * A Java function exposed to Lua as a global Lua function.
 *
 * <p>Arguments are converted from Lua values; returned objects are converted
 * back to Lua values and become the function's return values. An exception
 * thrown here propagates to Lua as a runtime error.
 */
public interface LuaFunction {
    /**
     * 由 Lua 侧调用、在 Java 侧实现的全局函数。
     *
     * <p>参数由 Lua 值逐一转换而来；返回的数组会被逐个转回 Lua 值，作为该函数的多个返回值。
     * 这里抛出的异常会作为运行时错误传播回 Lua。
     *
     * @param args 从 Lua 传进来的参数（已转换为 Java 对象）
     * @return 要返回给 Lua 的多个结果；每个元素转回一个 Lua 值
     * @throws Exception 实现方抛出的任意异常，都会变成 Lua 运行时错误
     */
    Object[] invoke(Object... args) throws Exception;
}
