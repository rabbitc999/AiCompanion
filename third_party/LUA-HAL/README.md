# LUA-HAL

基于 Lua 5.5.1 的纯 C99 解释器与字节码编译器，采用显式状态返回，不使用 `setjmp`、`longjmp` 或 C++ 异常。接口命名参考 STM32 HAL。项目以 [MIT 协议](LICENSE) 发布，并保留 Lua.org、PUC-Rio 的上游版权声明。

保留 Lua 的解析器、虚拟机、GC、标准库和协程。Lua 元方法及泛型迭代器通过堆上调用帧和主循环调度，减少随 Lua 嵌套层数增长的 C 栈占用。整数、数组及 Lua 调用包含带完整回退路径的优化。

## 构建与测试

需要 C99 编译器、CMake 和 Ninja。当前验证环境为 Windows / MinGW GCC 11.2。普通构建不需要 Python 或代码生成器。

```sh
cmake --preset release-o2
cmake --build --preset release-o2
ctest --preset release-o2 --output-on-failure
```

预设明确使用 `-O2 -DNDEBUG`。产物位于 `build-o2/`：`lua`、`luac`、`liblua_mcu.a` 和 `lua_embed_example`；Windows 下可执行文件有 `.exe` 后缀。

```sh
./build-o2/lua -e "print(20 + 22)"
./build-o2/luac -o program.luac program.lua
./build-o2/lua program.luac
```

不使用预设时，可显式指定 O2：

```sh
cmake -S . -B build-o2 -G Ninja -DCMAKE_BUILD_TYPE=Release "-DCMAKE_C_FLAGS_RELEASE=-O2 -DNDEBUG"
cmake --build build-o2
```

## 目录

```text
Include/      公共 API、状态类型、配置和内部声明
Source/       当前维护的 C 源码、解释器和编译器入口
Examples/     宿主嵌入示例
jni/          Java API、JNI native 实现和端到端测试
Tests/        C/Lua 回归测试、性能负载、官方基础测试脚本
tools/        构建验证与官方测试运行脚本（仅 Python 标准库）
docs/         API 说明、符号映射、历史性能摘要
```

`Source/` 和 `Include/` 是维护入口，直接修改并测试即可。仓库不包含原版运行时、转换生成器、预编译工具或历史构建产物。

## C API

可能失败的 API 返回 `LUA_StatusTypeDef`，原返回结果通过第一个输出参数传递。C 回调应在非零状态时立即处理或继续返回：

```c
#include "lua_hal.h"

static LUA_StatusTypeDef NativeAdd(int *pResult, LUA_StateTypeDef *L)
{
    LUA_IntegerTypeDef a, b;
    LUA_TRY(LUA_AUX_CheckInteger(&a, L, 1));
    LUA_TRY(LUA_AUX_CheckInteger(&b, L, 2));
    LUA_TRY(LUA_PushInteger(L, (LUA_IntegerTypeDef)
        ((LUA_UnsignedTypeDef)a + (LUA_UnsignedTypeDef)b)));
    *pResult = 1;
    return LUA_STATUS_OK;
}
```

宿主执行入口应使用 `LUA_PCall` 保护栈恢复和关闭变量处理。保护 API 的执行状态与其输出的 Lua 状态码需分别检查；完整约定见 [C API 说明](docs/api.md)，可运行示例见 [embed.c](Examples/embed.c)。原版 C 扩展需要适配新 ABI。

## JNI 桥接层

`jni/` 提供 Java 与 Lua HAL 之间的桥接：Java 侧为 `com.luamcu.jni.LuaState`、`LuaFunction` 和 `LuaException`，native 侧为 `jni/native/lua_hal_jni.c`。默认不构建；需要 JDK，并由 CMake 查找 JNI 头文件。

```sh
cmake -S . -B build-jni -G Ninja -DCMAKE_BUILD_TYPE=Release "-DCMAKE_C_FLAGS_RELEASE=-O2 -DNDEBUG" -DLUA_BUILD_JNI=ON
cmake --build build-jni
ctest --test-dir build-jni --output-on-failure
```

Windows 产物为 `build-jni/jni/lua_hal_jni.dll`，类 Unix 平台为 `build-jni/jni/liblua_hal_jni.so`。Java 程序需将 `java.library.path` 指向该目录，或把动态库放入系统库路径。

```java
try (LuaState lua = new LuaState()) {
    lua.openLibs();
    lua.register("java_add", args ->
        new Object[] {
            ((Number) args[0]).longValue() + ((Number) args[1]).longValue()
        });
    Object[] results = lua.eval("return java_add(20, 22)");
    assert results[0].equals(42L);
}
```

支持的值转换：Java `null` ↔ Lua `nil`；`Boolean` ↔ `boolean`；`Byte`/`Short`/`Integer`/`Long` → Lua 整数，`Float`/`Double` → Lua 浮点数，Lua 整数返回 `Long`、浮点数返回 `Double`；`String` ↔ UTF-8 Lua 字符串；`byte[]` → Lua 字符串；`Object[]` 与 Lua 数组式 table 互转。其他 Java 对象作为不透明 light userdata 传入 Lua，只能原样传回 Java。Lua 函数、线程和完整 userdata 不能被读取为 Java 值；`getGlobal`/`eval`/`call` 遇到这类值会抛出 `LuaException`。

Java 回调实现 `LuaFunction.invoke(Object...)`，返回值成为 Lua 函数的多个返回值；Java 异常会变成 Lua 运行错误，再由 `eval`/`call` 以 `LuaException` 抛回 Java。每个 `LuaState` 的 Java 方法都是同步的，单个状态不支持跨线程并发调用；回调可在同一线程重入该状态。Java 对象和不透明引用在当前状态关闭时统一释放。

Android 工程可直接复用 `jni/java/` 下的 Java 源码和 `jni/native/lua_hal_jni.c`，用 NDK 连同 `lua_mcu` 静态库一起编译；Java 侧无需修改。上述 CMake 流程面向桌面 JDK 验证。

## 配置与 MCU 集成

配置入口为 [lua_hal_conf.h](Include/lua_hal_conf.h)：

- `LUA_ENABLE_FAST_PATHS`：默认 `1`，设为 `0` 可进行完整解释器路径的对照验证。
- `LUA_MAX_C_CALL_DEPTH`：默认 `200`，可通过 CMake 参数覆盖，例如 `-DLUA_MAX_C_CALL_DEPTH=40`。预算也影响解析器和原生重入，不限制已经使用堆上调用帧的 Lua 层数。

只构建静态库：

```sh
cmake -S . -B build-lib -G Ninja -DLUA_BUILD_TOOLS=OFF -DBUILD_TESTING=OFF -DCMAKE_BUILD_TYPE=MinSizeRel
cmake --build build-lib
```

ARM 工具链通过 `CMAKE_TOOLCHAIN_FILE` 指定。当前数值配置为 8 位字节、32 位 `int`、64 位 Lua 整数和 `double`。修改数值 ABI 需要同步修改相关源码、声明和配置并重新验证。

完整标准库需要 C 标准库及数学库；文件、终端、时钟和系统调用应由目标平台实现。通用平台配置未启用原生动态库加载、POSIX 管道和 readline。STM32 板上的 ROM/RAM、栈占用和实时性尚需实测。

## 验证

本地 7 项测试覆盖 C API、内存失败、深层调用、快路径边界、GC 屏障、协程和普通/去调试字节码执行。额外验证可使用 Python 标准库与 GCC binutils：

```sh
python tools/verify.py build-o2 Release --optimization 2
```

该命令构建并测试项目、扫描运行时代码和静态库中的禁用跳转依赖，再运行 [官方基础测试脚本](Tests/upstream/README.md)。官方基础模式跳过内部 testC、部分平台相关及大内存测试；Windows 设备测试调整只作用于构建目录中的副本。

[GitHub Actions](.github/workflows/ci.yml) 在每次 push、pull request 和手动触发时，分别使用 Ubuntu 24.04 的 GCC 与 Windows Server 2022 的 MSYS2 UCRT64 原生 GCC 运行上述 O2 验证。验证还会检查所有编译命令确实使用 C99 和指定优化级别，且测试不能为空。两个平台独立报告结果，并保存 CTest 日志、官方测试日志及编译命令，便于定位平台差异。Windows 生成的是原生 Windows 程序。

历史 O2 测试中，内存失败注入覆盖 749 个位置；实际触发 746 次失败，销毁状态后无残留分配。速度和深度摘要见 [性能记录](docs/performance.md)。这些桌面结果不代表 MCU 性能，也不是对所有程序无错误的保证。

保留的性能负载可直接运行，无需基线版本：

```sh
./build-o2/lua Tests/benchmarks/speed.lua numeric 10000000
./build-o2/lua Tests/benchmarks/depth.lua index 2048
```

## 许可证

[MIT License](LICENSE)。Lua 上游的版权与许可声明随源码保留，官方测试的许可见 [Tests/upstream/LICENSE](Tests/upstream/LICENSE)。
