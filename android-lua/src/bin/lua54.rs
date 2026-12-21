//! Lua 5.4 桌面解释器，供 `tools/*_test.py` 插件冒烟测试使用。
//!
//! 与 JNI 引擎、`luac54` 共用同一个 mlua + vendored Lua 5.4 crate，因此测试
//! 跑的 Lua 版本与 App 实际执行的完全一致。只实现标准 lua CLI 的最小子集：加载一个脚本文件，
//! 把剩余命令行参数作为脚本的 `...` 与 `arg` 表传入，执行失败打印错误并返回非零码。
//!
//! 用法：
//!     lua54 script.lua [arg1 arg2 ...]

use mlua::{ChunkMode, Lua, MultiValue, Value};
use std::{env, fs, process};

/// 打印带前缀的错误信息并以退出码 1 结束进程（不会返回）。
fn fail(msg: &str) -> ! {
    eprintln!("lua54: {msg}");
    process::exit(1);
}

/// 程序入口：读取脚本文件、注入 `arg` 表与变长参数后执行。
fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    if args.is_empty() {
        fail("missing script file (usage: lua54 script.lua [args...])");
    }
    let script = &args[0];
    if script == "-v" {
        println!("lua54 (mlua vendored Lua 5.4)");
        return;
    }
    let source = fs::read(script).unwrap_or_else(|e| fail(&format!("read {script}: {e}")));

    let lua = Lua::new();
    let func = lua
        .load(&source)
        .set_name(script)
        .set_mode(ChunkMode::Text)
        .into_function()
        .unwrap_or_else(|e| fail(&format!("compile {script}: {e}")));

    // 命令行剩余参数按原顺序作为脚本 vararg（对应标准 lua 的 `...`），
    // 同时暴露标准 `arg` 表（arg[0]=脚本名，arg[1..]=参数），基准脚本按 arg 取参。
    let arg_table = lua.create_table().unwrap_or_else(|e| fail(&format!("create arg table: {e}")));
    arg_table
        .set(0, script.as_str())
        .unwrap_or_else(|e| fail(&format!("set arg[0]: {e}")));
    let mut values = Vec::with_capacity(args.len() - 1);
    for (i, a) in args[1..].iter().enumerate() {
        let s = lua.create_string(a).unwrap_or_else(|e| fail(&format!("convert arg: {e}")));
        arg_table
            .set(i + 1, s.clone())
            .unwrap_or_else(|e| fail(&format!("set arg[{}]: {e}", i + 1)));
        values.push(Value::String(s));
    }
    lua.globals()
        .set("arg", arg_table)
        .unwrap_or_else(|e| fail(&format!("set global arg: {e}")));
    let params: MultiValue = values.into_iter().collect();
    if let Err(e) = func.call::<()>(params) {
        eprintln!("{e}");
        process::exit(1);
    }
}
