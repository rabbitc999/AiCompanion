import com.luamcu.jni.LuaException;
import com.luamcu.jni.LuaFunction;
import com.luamcu.jni.LuaState;

import java.nio.charset.StandardCharsets;

/**
 * Host-side end-to-end verification for the Rust/mlua JNI bridge.
 * Loads the Windows lua_hal_jni.dll built from android-lua/.
 */
public final class JniBridgeHarness {
    private static int passed = 0;
    private static int failed = 0;

    /**
     * 依次运行所有 JNI 桥接端到端测试，汇总通过/失败数；有失败则退出码 1。
     * @param args 命令行参数（未使用）
     */
    public static void main(String[] args) {
        System.out.println("=== JNI bridge harness ===");
        try {
            testLifecycle();
            testValueConversionLuaToJava();
            testValueConversionJavaToLua();
            testGlobals();
            testCall();
            testCallback();
            testBytecodeRoundTrip();
            testBudget();
            testSafeLibs();
            testCallbackErrorPropagation();
            testReentrancyGuard();
        } catch (Throwable t) {
            System.out.println("FATAL: " + t);
            t.printStackTrace();
            failed++;
        }
        System.out.println("=== result: " + passed + " passed, " + failed + " failed ===");
        if (failed > 0) {
            System.exit(1);
        }
    }

    /** 验证 LuaState 的创建、关闭与关闭后调用抛异常。 */
    private static void testLifecycle() {
        section("lifecycle");
        LuaState lua = new LuaState();
        check(!lua.isClosed(), "new state is open");
        lua.close();
        check(lua.isClosed(), "closed state reports closed");
        expect(LuaException.class, () -> lua.eval("return 1"), "eval after close throws");
    }

    /** 验证 Lua 返回值到 Java 类型的转换（nil/布尔/整数/浮点/字符串/表/多返回值）。 */
    private static void testValueConversionLuaToJava() {
        section("value conversion Lua -> Java");
        try (LuaState lua = new LuaState()) {
            checkEq(null, first(lua.eval("return nil")), "nil -> null");
            checkEq(Boolean.TRUE, first(lua.eval("return true")), "true -> Boolean");
            checkEq(Boolean.FALSE, first(lua.eval("return false")), "false -> Boolean");
            checkEq(42L, first(lua.eval("return 42")), "integer -> Long");
            checkEq(3.5d, first(lua.eval("return 3.5")), "float -> Double");
            checkEq("hello", first(lua.eval("return 'hello'")), "string -> String");
            checkEq("中文", first(lua.eval("return '中文'")), "UTF-8 string round-trip");
            Object[] table = (Object[]) first(lua.eval("return {10, 'x', true, 2.5}"));
            checkEq(4, table.length, "table length");
            checkEq(10L, table[0], "table[1] -> Long");
            checkEq("x", table[1], "table[2] -> String");
            checkEq(Boolean.TRUE, table[2], "table[3] -> Boolean");
            checkEq(2.5d, table[3], "table[4] -> Double");
            Object[] multi = lua.eval("return 1, 'two'");
            checkEq(2, multi.length, "multiple return count");
            checkEq(1L, multi[0], "multiple return [0]");
            checkEq("two", multi[1], "multiple return [1]");
        }
    }

    /** 验证 Java 类型写入全局变量后在 Lua 侧的转换与各类型辅助函数读取。 */
    private static void testValueConversionJavaToLua() {
        section("value conversion Java -> Lua");
        try (LuaState lua = new LuaState()) {
            lua.setGlobal("i", 7);
            lua.setGlobal("l", 99L);
            lua.setGlobal("d", 1.25d);
            lua.setGlobal("b", true);
            lua.setGlobal("s", "abc中文");
            lua.setGlobal("nilv", null);
            lua.setGlobal("arr", new Object[] {1, 2, 3});
            defineTypeHelpers(lua);
            checkEq(7L, lua.callOne("w_i"), "Integer -> Lua integer");
            checkEq(99L, lua.callOne("w_l"), "Long -> Lua integer");
            checkEq(1.25d, lua.callOne("w_d"), "Double -> Lua float");
            checkEq(Boolean.TRUE, lua.callOne("w_b"), "Boolean -> Lua boolean");
            checkEq("abc中文", lua.callOne("w_s"), "String -> Lua UTF-8");
            checkEq(null, lua.callOne("w_nilv"), "null -> Lua nil");
            checkEq(2L, lua.callOne("w_arr", 2), "Object[] -> 1-based table");
        }
    }

    /** 验证 getGlobal/setGlobal 的读写、覆盖与 UTF-8 字符串处理。 */
    private static void testGlobals() {
        section("globals");
        try (LuaState lua = new LuaState()) {
            lua.exec("answer = 42");
            checkEq(42L, lua.getGlobal("answer"), "getGlobal integer");
            checkEq(null, lua.getGlobal("missing"), "getGlobal missing -> null");
            lua.setGlobal("answer", 100);
            checkEq(100L, lua.getGlobal("answer"), "setGlobal overwrites");
            checkEq(100L, first(lua.eval("return answer")), "setGlobal visible in Lua");
            lua.setGlobal("gstr", "中文字符串");
            checkEq("中文字符串", lua.getGlobal("gstr"), "getGlobal UTF-8 string");
        }
    }

    /** 验证调用 Lua 全局函数、多返回值与错误参数抛异常。 */
    private static void testCall() {
        section("call");
        try (LuaState lua = new LuaState()) {
            lua.exec("function add(a, b) return a + b end");
            checkEq(7L, lua.callOne("add", 3, 4), "call global function");
            checkEq(5L, lua.call("add", 2, 3)[0], "call returns Object[]");
            lua.exec("function multi() return 1, 'a', true end");
            Object[] r = lua.call("multi");
            checkEq(3, r.length, "call multiple returns");
            checkEq("a", r[1], "call multiple returns [1]");
            expect(LuaException.class, () -> lua.call("missing"), "call missing global throws");
            expect(LuaException.class, () -> lua.call("add", "x", 1), "call with bad arg types throws");
        }
    }

    /** 验证 Java 注册回调供 Lua 调用（register），含多参数与返回值变换。 */
    private static void testCallback() {
        section("Java -> Lua callback (register)");
        try (LuaState lua = new LuaState()) {
            lua.register("j_echo", args -> args);
            checkEq("hi", lua.callOne("j_echo", "hi"), "callback echoes string");
            checkEq(5L, lua.callOne("j_echo", 5), "callback echoes integer");
            checkEq(3, lua.call("j_echo", 1, "x", true).length, "callback multi-arg / multi-return");

            lua.register("j_greet", args -> new Object[] {"Hello, " + args[0] + "!"});
            checkEq("Hello, Lua!", lua.callOne("j_greet", "Lua"), "callback transforms args");

            lua.exec("function use_cb(x) return j_greet(x) end");
            checkEq("Hello, chunk!", lua.callOne("use_cb", "chunk"), "callback inside Lua chunk");
        }
    }

    /** 验证字节码编译→执行往返，并拒绝把字节码当源码再编译。 */
    private static void testBytecodeRoundTrip() {
        section("bytecode compile -> exec round-trip");
        try (LuaState lua = new LuaState()) {
            String src = "local a, b = 10, 20\nreturn a + b, 'bytecode'";
            byte[] bc = lua.compile(src);
            check(bc.length > 0, "compile produced bytes");
            check(bc[0] == 0x1b, "bytecode has Lua signature");
            Object[] r = lua.evalBytes(bc, "=compiled");
            checkEq(2, r.length, "bytecode exec returns 2 values");
            checkEq(30L, r[0], "bytecode exec integer result");
            checkEq("bytecode", r[1], "bytecode exec string result");
            String pseudoSource = new String(bc, StandardCharsets.ISO_8859_1);
            expect(LuaException.class, () -> lua.compile(pseudoSource), "compile rejects bytecode input");
            expect(LuaException.class, () -> lua.compile("this is not lua {{{"), "compile syntax error throws");
            // source still works after bytecode exec
            checkEq(3L, first(lua.eval("return 1+2")), "source execution still works");
        }
    }

    /** 验证预算超时能中断死循环，且中断后状态仍可用。 */
    private static void testBudget() {
        section("budget / infinite loop interrupt");
        try (LuaState lua = new LuaState()) {
            lua.setBudgetMillis(80);
            long t0 = System.currentTimeMillis();
            expect(LuaException.class,
                    () -> lua.eval("local i = 0; while true do i = i + 1 end"),
                    "infinite loop interrupted");
            long elapsed = System.currentTimeMillis() - t0;
            check(elapsed < 3000, "budget interrupt prompt (" + elapsed + " ms)");
            lua.setBudgetMillis(0);
            checkEq(1L, first(lua.eval("return 1")), "state usable after budget error");
        }
    }

    /** 验证 openSafeLibs 后 math/string 可用，而 io/os/dofile/loadfile 被移除。 */
    private static void testSafeLibs() {
        section("safe libs");
        try (LuaState lua = new LuaState()) {
            lua.openSafeLibs();
            lua.exec(
                "function p_floor(x) return math.floor(x) end\n" +
                "function p_upper(s) return string.upper(s) end\n" +
                "function p_io() return type(io) end\n" +
                "function p_os() return type(os) end\n" +
                "function p_dofile() return type(dofile) end\n" +
                "function p_loadfile() return type(loadfile) end\n" +
                "function p_json() return type(host_json_encode) end\n"
            );
            checkEq(4L, lua.callOne("p_floor", 4.7), "math library available");
            checkEq("ABC", lua.callOne("p_upper", "abc"), "string library available");
            checkEq("nil", lua.callOne("p_io"), "io library absent");
            checkEq("nil", lua.callOne("p_os"), "os library absent");
            checkEq("nil", lua.callOne("p_dofile"), "dofile removed");
            checkEq("nil", lua.callOne("p_loadfile"), "loadfile removed");
        }
    }

    /** 验证 Java 回调抛出的异常能作为 Lua 错误传播为 LuaException。 */
    private static void testCallbackErrorPropagation() {
        section("callback exception propagation");
        try (LuaState lua = new LuaState()) {
            lua.register("j_throw", args -> { throw new IllegalStateException("boom-from-java"); });
            expect(LuaException.class, () -> lua.eval("return j_throw()"), "Java exception -> Lua error -> LuaException");
        }
    }

    /** 验证回调重入同一 LuaState 会快速失败而非死锁。 */
    private static void testReentrancyGuard() {
        section("reentrancy guard (fail fast instead of deadlock)");
        try (LuaState lua = new LuaState()) {
            LuaState[] ref = new LuaState[] { lua };
            lua.register("j_reenter", args -> {
                // Callback tries to call back into the same state on the same thread.
                // Must throw LuaException, not deadlock.
                return ref[0].eval("return 1");
            });
            expect(LuaException.class,
                    () -> lua.callOne("j_reenter"),
                    "callback reentering same state fails fast");
            // State still usable after the rejected reentry.
            checkEq(1L, first(lua.eval("return 1")), "state usable after reentry rejection");
        }
    }

    // ---------- helpers ----------

    /**
     * 在 Lua 侧定义一组辅助函数，返回各全局变量的实际类型（用于类型映射断言）。
     * @param lua 已打开的 Lua 状态
     */
    private static void defineTypeHelpers(LuaState lua) {
        lua.exec(
            "function w_i() return type(i) == 'number' and math.type(i) == 'integer' and i or -1 end\n" +
            "function w_l() return type(l) == 'number' and math.type(l) == 'integer' and l or -1 end\n" +
            "function w_d() return type(d) == 'number' and math.type(d) == 'float' and d or -1 end\n" +
            "function w_b() return type(b) == 'boolean' and b or 'not-bool' end\n" +
            "function w_s() return type(s) == 'string' and s or 'not-string' end\n" +
            "function w_nilv() return nilv end\n" +
            "function w_arr(idx) return arr[idx] end\n"
        );
    }

    /** 取多返回值数组的第一个元素；空数组或 null 返回 null。 */
    private static Object first(Object[] a) {
        return a != null && a.length > 0 ? a[0] : null;
    }

    /** 打印一个测试小节的标题。 */
    private static void section(String name) {
        System.out.println("\n-- " + name + " --");
    }

    /** 断言条件为真，按结果累计通过/失败数并打印。 */
    private static void check(boolean cond, String label) {
        if (cond) {
            passed++;
            System.out.println("  PASS " + label);
        } else {
            failed++;
            System.out.println("  FAIL " + label);
        }
    }

    /** 断言期望值与实际值相等（null 安全），按结果累计通过/失败数并打印。 */
    private static void checkEq(Object expected, Object actual, String label) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
            System.out.println("  PASS " + label);
        } else {
            failed++;
            System.out.println("  FAIL " + label + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    /** 断言执行 action 会抛出指定类型的异常，否则计为失败。 */
    private static void expect(Class<? extends Throwable> type, Runnable action, String label) {
        try {
            action.run();
            failed++;
            System.out.println("  FAIL " + label + " (no exception thrown)");
        } catch (Throwable t) {
            if (type.isInstance(t)) {
                passed++;
                System.out.println("  PASS " + label);
            } else {
                failed++;
                System.out.println("  FAIL " + label + " (wrong exception: " + t + ")");
            }
        }
    }
}
