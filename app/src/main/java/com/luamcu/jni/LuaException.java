package com.luamcu.jni;

/** Signals a Lua runtime/syntax error or a failure in the JNI bridge itself. */
public class LuaException extends RuntimeException {
    /** 构造只带消息的运行异常。
     * @param message 描述了 Lua 运行时/语法错误或 JNI 桥接失败原因的消息
     */
    public LuaException(String message) {
        super(message);
    }

    /** 构造带消息与原始异常的 Lua 异常，用于保留底层堆栈。
     * @param message 错误描述
     * @param cause 触发该异常的底层原因
     */
    public LuaException(String message, Throwable cause) {
        super(message, cause);
    }
}
