package com.luamcu.jni;

/** Signals a Lua runtime/syntax error or a failure in the JNI bridge itself. */
public class LuaException extends RuntimeException {
    public LuaException(String message) {
        super(message);
    }

    public LuaException(String message, Throwable cause) {
        super(message, cause);
    }
}
