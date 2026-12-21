//! Lua 5.4 字节码编译器，供 `tools/build_plugins.py release` 使用。
//!
//! 与 JNI 引擎共用同一个 mlua + vendored Lua 5.4 crate，产出的字节码版本字节
//! 必然是 0x54，能被 `LuaState.evalBytes()` 装载。
//!
//! 用法（与 luac 兼容的最小子集）：
//!     luac54 -o out.luac in.lua

use mlua::{ChunkMode, Lua};
use std::{env, fs, process};

/// 打印带前缀的错误信息并以退出码 1 结束进程（不会返回）。
fn fail(msg: &str) -> ! {
    eprintln!("luac54: {msg}");
    process::exit(1);
}

/// 程序入口：解析 -o/-s/-v 参数，把输入脚本编译为 Lua 5.4 字节码写出。
fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    let mut output: Option<String> = None;
    let mut input: Option<String> = None;
    let mut i = 0;
    while i < args.len() {
        match args[i].as_str() {
            "-o" => {
                i += 1;
                if i >= args.len() {
                    fail("-o requires a path");
                }
                output = Some(args[i].clone());
            }
            "-s" => {
                // dump(true) 总是 strip，保留参数仅为兼容 luac 调用习惯。
            }
            "-v" => {
                println!("luac54 (mlua vendored Lua 5.4)");
                return;
            }
            arg if arg.starts_with('-') => fail(&format!("unsupported option: {arg}")),
            arg => {
                if input.is_some() {
                    fail("only one input file is supported");
                }
                input = Some(arg.to_string());
            }
        }
        i += 1;
    }
    let input = input.unwrap_or_else(|| fail("missing input file"));
    let output = output.unwrap_or_else(|| fail("missing -o output path"));

    let source = fs::read(&input).unwrap_or_else(|e| fail(&format!("read {input}: {e}")));
    let lua = Lua::new();
    let func = lua
        .load(&source)
        .set_name(&input)
        .set_mode(ChunkMode::Text)
        .into_function()
        .unwrap_or_else(|e| fail(&format!("compile {input}: {e}")));
    let dumped = func.dump(true);
    if !dumped.starts_with(b"\x1bLuaT") {
        fail("compiler produced unexpected bytecode header (expected Lua 5.4)");
    }
    if let Err(e) = fs::write(&output, &dumped) {
        fail(&format!("write {output}: {e}"));
    }
}
