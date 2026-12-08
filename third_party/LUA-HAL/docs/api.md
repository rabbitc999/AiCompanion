# C API


可能失败或与解释器状态有关的函数返回 `LUA_StatusTypeDef`；原函数的返回值改为第一个输出参数。纯工具函数与内存分配回调保留适合其用途的普通返回值，以头文件声明为准。

```c
LUA_StateTypeDef *L = NULL;
LUA_StatusTypeDef status = LUA_AUX_NewState(&L);

LUA_IntegerTypeDef value;
status = LUA_ToInteger(&value, L, -1);
```

| 状态 | 值 | 含义 |
| --- | --- | --- |
| `LUA_STATUS_OK` | 0 | 当前 C 调用完成 |
| `LUA_STATUS_YIELD` | 1 | 协程挂起，立即返回给执行边界 |
| `LUA_STATUS_ERROR` | 2 | 运行错误 |
| `LUA_STATUS_SYNTAX` | 3 | 语法或字节码错误 |
| `LUA_STATUS_MEMORY` | 4 | 内存不足 |
| `LUA_STATUS_HANDLER` | 5 | 错误处理函数再次出错 |

任何非零状态都必须立即处理或继续返回。C 回调可使用 `LUA_TRY(...)` 来实现这一点：

```c
static LUA_StatusTypeDef NativeAdd(int *pResult, LUA_StateTypeDef *L)
{
    LUA_IntegerTypeDef a, b;
    LUA_TRY(LUA_AUX_CheckInteger(&a, L, 1));
    LUA_TRY(LUA_AUX_CheckInteger(&b, L, 2));
    LUA_TRY(LUA_PushInteger(L, (LUA_IntegerTypeDef)
            ((LUA_UnsignedTypeDef)a + (LUA_UnsignedTypeDef)b)));
    *pResult = 1;  /* 返回给 Lua 的值个数 */
    return LUA_STATUS_OK;
}
```

`LUA_TRY` 不负责释放宿主自己的资源。回调持有文件、锁或自建内存时，应先清理再返回错误；需要跨挂起存活的资源应放入 Lua 用户数据或续体上下文。输出参数必须有效，只有成功时才能读取普通输出结果。错误回调应通过 `LUA_AUX_Error` 或 `LUA_Error` 设置错误对象；只返回运行错误码而不放置错误对象不满足 Lua 错误栈约定。

`LUA_PCall`、`LUA_Resume`、`LUA_Load`、`LUA_AUX_LoadString` 等原本返回 Lua 状态码的函数具有两层结果：函数返回值表示这次 C 调用是否正常到达边界，`*pResult` 保留被保护操作的 Lua 状态。例如：

```c
int luaResult;
LUA_StatusTypeDef status = LUA_PCall(&luaResult, L, 0, 0, 0);
if (status != LUA_STATUS_OK) {
    /* C 调用需要继续传播，例如关闭自身导致退出外层边界。 */
}
else if (luaResult != LUA_OK) {
    /* 受保护的 Lua 执行失败；错误对象位于栈顶。 */
}
```

直接 `LUA_Call` 出错会把状态返回给调用方，不会自动恢复为某个保护调用前的栈。宿主执行入口应采用示例中的 `LUA_PCall` 保护方式，以完成 Lua 的栈恢复和关闭变量处理。

C 函数、续体、读取器、写入器、调试钩子和警告回调的签名都已更新。原来的 C 扩展必须按新头文件重新适配与编译，不能直接加载旧 ABI 的二进制模块。分配器仍遵守原 Lua 的 `realloc` 约定；新建状态失败返回内存错误并把状态指针置空。


完整示例见 [embed.c](../Examples/embed.c)，符号映射见 [api-map.json](api-map.json)。
