package com.luamcu.jni;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Java handle for one Lua HAL state.
 *
 * <p>All methods are synchronized: a state is not reentrant across Java
 * threads. A Java callback may call back into the same state on the same
 * thread. Java strings are encoded as UTF-8, and Lua strings are decoded as
 * UTF-8 when returned to Java.
 */
public final class LuaState implements AutoCloseable {
    static {
        System.loadLibrary("lua_hal_jni");
    }

    private static final byte[] EMPTY_NAME = "=java".getBytes(StandardCharsets.UTF_8);
    private static final Object[] NO_ARGS = new Object[0];

    private long handle;

    /** 新建一个 Lua 状态：调用 nativeCreate 拿到句柄，句柄为 0 说明创建失败。 */
    public LuaState() {
        handle = nativeCreate();
        if (handle == 0L) {
            throw new LuaException("failed to create Lua state");
        }
    }

    /** @return 该状态是否已关闭（底层句柄为 0）。 */
    public synchronized boolean isClosed() {
        return handle == 0L;
    }

    /** 关闭状态并释放 native 句柄；重复关闭是安全的空操作。 */
    @Override
    public synchronized void close() {
        if (handle != 0L) {
            nativeClose(handle);
            handle = 0L;
        }
    }

    /** Loads the standard Lua libraries into this state. */
    public synchronized void openLibs() {
        nativeOpenLibs(requireHandle());
    }

    /**
     * Loads only sandbox-safe libraries (base/math/string/table/utf8).
     * The base library's dofile/loadfile are removed because they can read
     * arbitrary paths; plugins must go through the host's asset API instead.
     */
    public synchronized void openSafeLibs() {
        nativeOpenSafeLibs(requireHandle());
    }

    /**
     * Sets the wall-clock budget in milliseconds for each eval/call.
     * A value <= 0 disables the budget. When exceeded, the running chunk is
     * interrupted and a LuaException is thrown.
     */
    public synchronized void setBudgetMillis(long millis) {
        nativeSetBudget(requireHandle(), millis);
    }

    /** Executes a UTF-8 Lua chunk and returns all of its results. */
    public synchronized Object[] eval(String source) {
        return eval(source, "=java");
    }

    /** Executes a UTF-8 Lua chunk with an explicit chunk name for error messages. */
    public synchronized Object[] eval(String source, String chunkName) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(chunkName, "chunkName");
        return evalBytes(source.getBytes(StandardCharsets.UTF_8), chunkName);
    }

    /** Executes a precompiled Lua bytecode chunk (or source); both are accepted. */
    public synchronized Object[] evalBytes(byte[] bytes, String chunkName) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(chunkName, "chunkName");
        return nativeExec(requireHandle(), bytes,
                chunkName.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Compiles a UTF-8 Lua source chunk into bytecode without running it.
     *
     * <p>The returned bytes are accepted by {@link #evalBytes(byte[], String)}. Caching
     * them lets repeated state initializations skip the parse/compile phase. Source
     * text only: feeding precompiled bytecode here is rejected by the native layer.
     */
    public synchronized byte[] compile(String source) {
        return compile(source, "=java");
    }

    /** Compiles a UTF-8 Lua chunk with an explicit chunk name, returning bytecode. */
    public synchronized byte[] compile(String source, String chunkName) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(chunkName, "chunkName");
        return nativeCompile(requireHandle(), source.getBytes(StandardCharsets.UTF_8),
                chunkName.getBytes(StandardCharsets.UTF_8));
    }

    /** Executes a Lua chunk, discarding any results. */
    public synchronized void exec(String source) {
        eval(source, "=java");
    }

    /** 读取一个全局变量的值。
     * @param name 全局变量名
     * @return 变量值；不存在时为 null
     */
    public synchronized Object getGlobal(String name) {
        return nativeGetGlobal(requireHandle(), utf8(name));
    }

    /** 给一个全局变量赋值。
     * @param name 全局变量名
     * @param value 要写入的值
     */
    public synchronized void setGlobal(String name, Object value) {
        nativeSetGlobal(requireHandle(), utf8(name), value);
    }

    /** Calls a global Lua function and returns all of its results. */
    public synchronized Object[] call(String name, Object... args) {
        return nativeCall(requireHandle(), utf8(name), args == null ? NO_ARGS : args);
    }

    /** Calls a global Lua function and returns its first result (or null). */
    public synchronized Object callOne(String name, Object... args) {
        Object[] results = call(name, args);
        return results.length == 0 ? null : results[0];
    }

    /** Exposes a Java function as a global Lua function. */
    public synchronized void register(String name, LuaFunction function) {
        Objects.requireNonNull(function, "function");
        nativeRegister(requireHandle(), utf8(name), function);
    }

    /** 取得底层句柄；状态已关闭时抛 LuaException，防止在失效状态上操作。 */
    private long requireHandle() {
        if (handle == 0L) {
            throw new LuaException("Lua state is closed");
        }
        return handle;
    }

    /** 把字符串按 UTF-8 编码成字节，供 JNI 传参；null 会抛异常。 */
    private static byte[] utf8(String value) {
        return Objects.requireNonNull(value, "name").getBytes(StandardCharsets.UTF_8);
    }

    /** 创建底层 Lua 状态，返回句柄；0 表示失败。 */
    private static native long nativeCreate();

    /** 释放指定句柄对应的底层状态。 */
    private static native void nativeClose(long handle);

    /** 向指定状态加载标准 Lua 库。 */
    private static native void nativeOpenLibs(long handle);

    /** 向指定状态加载沙箱安全子集。 */
    private static native void nativeOpenSafeLibs(long handle);

    /** 设置指定状态每次执行的墙钟预算。 */
    private static native void nativeSetBudget(long handle, long millis);

    /** 在指定状态执行源码/字节码，返回全部结果的 JNI 入口。 */
    private static native Object[] nativeExec(long handle, byte[] source, byte[] chunkName);

    /** 在指定状态把源码编译为字节码的 JNI 入口。 */
    private static native byte[] nativeCompile(long handle, byte[] source, byte[] chunkName);

    /** 读取指定状态中全局变量值的 JNI 入口。 */
    private static native Object nativeGetGlobal(long handle, byte[] name);

    /** 给指定状态中全局变量赋值的 JNI 入口。 */
    private static native void nativeSetGlobal(long handle, byte[] name, Object value);

    /** 调用指定状态中全局函数的 JNI 入口。 */
    private static native Object[] nativeCall(long handle, byte[] name, Object[] args);

    /** 向指定状态注册 Java 回调的 JNI 入口。 */
    private static native void nativeRegister(long handle, byte[] name, LuaFunction function);
}
