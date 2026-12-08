package com.luamcu.jni;

import java.util.Arrays;
import java.util.Objects;

/** End-to-end checks for the LUA-HAL JNI bridge. */
public final class JniBridgeTest {
    private static void check(String label, boolean condition) {
        if (!condition) {
            throw new AssertionError(label);
        }
    }

    private static void checkEquals(String label, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }

    private static void checkArray(String label, Object[] expected, Object[] actual) {
        if (!Objects.deepEquals(expected, actual)) {
            throw new AssertionError(label + ": expected " + Arrays.toString(expected)
                    + ", got " + Arrays.toString(actual));
        }
    }

    private static void expectLuaException(String label, Runnable action, String fragment) {
        try {
            action.run();
            throw new AssertionError(label + ": expected LuaException");
        }
        catch (LuaException e) {
            if (fragment != null && (e.getMessage() == null ||
                    !e.getMessage().contains(fragment))) {
                throw new AssertionError(label + ": unexpected message " + e.getMessage());
            }
        }
    }

    public static void main(String[] args) {
        try {
            run();
            System.out.println("JNI bridge OK");
        }
        catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void run() {
        LuaState lua = new LuaState();
        try {
            check("new state is open", !lua.isClosed());
            lua.openLibs();

            checkArray("integer expression", new Object[]{42L}, lua.eval("return 20 + 22"));
            checkArray("mixed results", new Object[]{"你好", 1.5, Boolean.TRUE},
                    lua.eval("return '你好', 1.5, true"));

            lua.setGlobal("answer", 42L);
            checkEquals("integer global", 42L, lua.getGlobal("answer"));
            lua.setGlobal("name", "Lua 你好");
            checkEquals("string global", "Lua 你好", lua.getGlobal("name"));
            lua.setGlobal("flag", Boolean.FALSE);
            checkEquals("boolean global", Boolean.FALSE, lua.getGlobal("flag"));
            lua.setGlobal("nil_value", null);
            checkEquals("nil global", null, lua.getGlobal("nil_value"));

            lua.setGlobal("array", new Object[]{1L, "two"});
            checkArray("array global", new Object[]{1L, "two"},
                    (Object[]) lua.getGlobal("array"));

            Object marker = new Object();
            lua.setGlobal("java_object", marker);
            check("opaque Java object roundtrip", lua.getGlobal("java_object") == marker);

            checkArray("Lua table to Java array",
                    new Object[]{new Object[]{10L, 20L, 30L}},
                    lua.eval("return {10, 20, 30}"));

            lua.register("java_add", values -> new Object[]{
                    ((Number) values[0]).longValue() + ((Number) values[1]).longValue()});
            checkArray("Java callback", new Object[]{42L}, lua.call("java_add", 20L, 22L));

            lua.register("greet", values -> new Object[]{"你好, " + values[0]});
            checkArray("Java callback from Lua", new Object[]{"你好, Lua"},
                    lua.eval("return greet('Lua')"));

            lua.register("echo", values -> new Object[]{values[0]});
            check("opaque object through callback", lua.call("echo", marker)[0] == marker);

            lua.register("make_fn", values -> new Object[]{(LuaFunction)
                    ignored -> new Object[]{99L}});
            checkArray("LuaFunction returned from Java", new Object[]{99L},
                    lua.eval("return make_fn()()"));

            lua.eval("function multi() return 1, 'two', true end");
            checkArray("multiple Lua results", new Object[]{1L, "two", true},
                    lua.call("multi"));
            checkEquals("first Lua result", 1L, lua.callOne("multi"));

            lua.register("boom", values -> {
                throw new IllegalStateException("boom from Java");
            });
            expectLuaException("Java exception becomes Lua error",
                    () -> lua.eval("boom()"), "boom from Java");

            expectLuaException("Lua runtime error", () -> lua.eval("error('lua failure')"),
                    "lua failure");
            expectLuaException("Lua syntax error", () -> lua.eval("this is not lua"), null);
            expectLuaException("missing function", () -> lua.call("no_such_function"), null);

            lua.close();
            check("state is closed", lua.isClosed());
            expectLuaException("closed state rejects calls", () -> lua.call("multi"), null);

            // --- 沙箱安全库与执行预算（插件系统依赖） ---
            LuaState sandbox = new LuaState();
            try {
                sandbox.openSafeLibs();
                checkArray("safe math works", new Object[]{4L},
                        sandbox.eval("return math.floor(4.7)"));
                checkArray("safe string works", new Object[]{"ABC"},
                        sandbox.eval("return string.upper('abc')"));
                expectLuaException("os is not loaded", () -> sandbox.eval("return os.time()"), null);
                expectLuaException("io is not loaded", () -> sandbox.eval("return io.open('x')"), null);
                expectLuaException("package is not loaded", () -> sandbox.eval("return require('x')"), null);
                check("dofile removed", Boolean.TRUE.equals(sandbox.eval("return dofile == nil")[0]));
                check("loadfile removed", Boolean.TRUE.equals(sandbox.eval("return loadfile == nil")[0]));

                sandbox.setBudgetMillis(200);
                expectLuaException("infinite loop interrupted",
                        () -> sandbox.eval("while true do end"), "budget exceeded");
                // 预算是一次性的：中断后普通脚本还能正常跑。
                checkArray("state usable after timeout", new Object[]{7L},
                        sandbox.eval("return 3 + 4"));
            }
            finally {
                sandbox.close();
            }
        }
        finally {
            lua.close();
        }
    }
}
