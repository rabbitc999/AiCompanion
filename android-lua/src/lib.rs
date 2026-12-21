//! `com.luamcu.jni.LuaState` 的 mlua JNI 实现。
//!
//! native 方法签名与值转换契约固定，底层用 mlua + vendored Lua 5.4（Rust），
//! 使 Android 与 CLI 的 Lua 版本与字节码格式一致。`System.loadLibrary("lua_hal_jni")`
//! 加载本 crate 产物；库名沿用历史命名，与已删的 C 引擎无关。

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JObjectArray, JString, JValue, JValueOwned};
use jni::sys::{jboolean, jbyteArray, jlong, jobject, jobjectArray};
use jni::{JNIEnv, JavaVM};
use mlua::{LightUserData, Value};
use mlua::{Function, HookTriggers, Lua, MultiValue, StdLib, VmState};
use std::cell::RefCell;
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

/// 抛给 Java 侧的异常类全限定名（斜杠形式）。
const EXC: &str = "com/luamcu/jni/LuaException";
/// 预算 hook 的指令检查间隔：每 1000 条指令检查一次墙钟截止点。
const BUDGET_HOOK_COUNT: u32 = 1000;

/// 单个 Lua 状态。Java 侧串行到 plugin-lua 单线程；Mutex 防回调重入竞争。
struct State {
    lua: Lua,
    vm: Arc<JavaVM>,
    /// 单次执行预算（毫秒）；<=0 表示不限。
    budget_ms: i64,
    /// 本次调用的绝对截止点（单调毫秒），0 表示未启用。
    deadline_ms: Arc<AtomicI64>,
    /// 已触发过预算中断，避免 hook 在 unwind 期间反复压错误。
    budget_hit: Arc<AtomicBool>,
    /// LuaFunction Java 对象的全局引用，随 state 释放。
    callbacks: Vec<GlobalRef>,
    /// 其它 Java 对象保活：Lua 侧以 lightuserdata 持指针。
    refs: Vec<GlobalRef>,
}

static STATES: OnceLock<Mutex<HashMap<i64, Arc<Mutex<State>>>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);
static VM: OnceLock<Arc<JavaVM>> = OnceLock::new();

/// 获取全局 state 注册表（handle → 状态），首次调用时初始化。
fn states() -> &'static Mutex<HashMap<i64, Arc<Mutex<State>>>> {
    STATES.get_or_init(|| Mutex::new(HashMap::new()))
}

// 当前线程正在执行的状态句柄集合。
//
// Kotlin `HostApi` 的回调只入队事件、不回调 Lua（见 HostApi.kt 的注释），
// 所以正常路径不会重入。但旧 C 桥允许同线程回调重入同一个 state，
// 而 Rust 的 `Mutex` 不可重入——若将来有代码触发重入，与其永久卡死，
// 不如在入口处直接抛 LuaException 暴露问题。
thread_local! {
    static ACTIVE_STATES: RefCell<HashSet<i64>> = RefCell::new(HashSet::new());
}

/// RAII：进入执行区时登记 handle，退出时自动移除。
struct ActiveGuard(i64);

/// 执行区守卫的 Drop 实现：离开作用域时从当前线程集合中移除 handle。
impl Drop for ActiveGuard {
    /// 从当前线程的 ACTIVE_STATES 中移除本 handle。
    fn drop(&mut self) {
        ACTIVE_STATES.with(|set| {
            set.borrow_mut().remove(&self.0);
        });
    }
}

/// 同线程重复执行同一个 state 时返回 false（调用方应抛异常）。
fn enter_state(handle: i64) -> bool {
    ACTIVE_STATES.with(|set| set.borrow_mut().insert(handle))
}

/// 返回 UNIX 纪元以来的毫秒数（墙钟），异常时返回 0。
fn monotonic_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// 向 Java 侧抛出一个 LuaException（忽略抛出失败）。
fn throw(env: &mut JNIEnv<'_>, msg: &str) {
    let _ = env.throw_new(EXC, msg);
}

/// 把 JNI 异常转成 Lua error，消息取 Throwable.getMessage()。
fn java_exception_to_lua_error(env: &mut JNIEnv<'_>, msg: &str) -> mlua::Error {
    let mut message = msg.to_string();
    if env.exception_check().unwrap_or(false) {
        let thrown = env.exception_occurred().ok();
        let _ = env.exception_clear();
        if let Some(t) = thrown {
            if let Ok(m) = env.call_method(&t, "getMessage", "()Ljava/lang/String;", &[]) {
                if let JValueOwned::Object(o) = m {
                    if !o.is_null() {
                        let js = JString::from(o);
                        let got = env.get_string(&js).ok().map(|s| s.to_string_lossy().to_string());
                        if let Some(text) = got {
                            message = text;
                        }
                    }
                }
            }
        }
    }
    mlua::Error::RuntimeError(message)
}

/// Java 对象 → Lua 值。与旧 C 桥 push_java_value 逐项对齐。
fn push_java_value<'a>(
    env: &mut JNIEnv<'a>,
    lua: &Lua,
    state: &mut State,
    value: JObject<'a>,
) -> Result<Value, mlua::Error> {
    if value.is_null() {
        return Ok(Value::Nil);
    }
    if env.is_instance_of(&value, "java/lang/Boolean").unwrap_or(false) {
        let b = env
            .call_method(&value, "booleanValue", "()Z", &[])
            .and_then(|v| v.z())
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        return Ok(Value::Boolean(b));
    }
    if env.is_instance_of(&value, "java/lang/Number").unwrap_or(false) {
        if env.is_instance_of(&value, "java/lang/Double").unwrap_or(false) {
            let n = env
                .call_method(&value, "doubleValue", "()D", &[])
                .and_then(|v| v.d())
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            return Ok(Value::Number(n));
        }
        let n = env
            .call_method(&value, "longValue", "()J", &[])
            .and_then(|v| v.j())
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        return Ok(Value::Integer(n));
    }
    if env.is_instance_of(&value, "java/lang/String").unwrap_or(false) {
        let js = JString::from(value);
        let s = env
            .get_string(&js)
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        return Ok(Value::String(
            lua.create_string(s.to_bytes())
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
        ));
    }
    if env.is_instance_of(&value, "[B").unwrap_or(false) {
        let bytes = env
            .convert_byte_array(JByteArray::from(value))
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        return Ok(Value::String(
            lua.create_string(bytes)
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
        ));
    }
    if env.is_instance_of(&value, "[Ljava/lang/Object;").unwrap_or(false) {
        let arr = JObjectArray::from(value);
        let len = env
            .get_array_length(&arr)
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        let table = lua
            .create_table()
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
        for i in 0..len {
            let item = env.get_object_array_element(&arr, i).ok();
            if let Some(item) = item {
                let v = push_java_value(env, lua, state, item)?;
                table
                    .set(i + 1, v)
                    .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            }
        }
        return Ok(Value::Table(table));
    }
    if env
        .is_instance_of(&value, "com/luamcu/jni/LuaFunction")
        .unwrap_or(false)
    {
        return create_callback(env, lua, state, value);
    }

    // 其它 Java 对象：存 GlobalRef 保活，Lua 侧用 lightuserdata 持地址。
    let global = env
        .new_global_ref(&value)
        .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
    let raw = (*global.as_obj()).clone();
    state.refs.push(global);
    Ok(Value::LightUserData(LightUserData(raw as *mut std::ffi::c_void)))
}

/// Java LuaFunction → Lua 闭包；调用时回填参数、调用 invoke、回传结果。
fn create_callback<'a>(
    env: &mut JNIEnv<'a>,
    lua: &Lua,
    state: &mut State,
    function: JObject<'a>,
) -> Result<Value, mlua::Error> {
    let global = env
        .new_global_ref(function)
        .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
    let vm = state.vm.clone();
    state.callbacks.push(global.clone());

    let f = lua
        .create_function(move |lua, args: MultiValue| {
            let mut attached = vm
                .attach_current_thread()
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            let mut env = &mut *attached;
            let argv = env
                .new_object_array(args.len() as i32, "java/lang/Object", JObject::null())
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            // 回调用临时 State 承载 lightuserdata 反查；GlobalRef 由 keep 撑到 invoke 结束。
            let mut keep: Vec<GlobalRef> = Vec::new();
            for (i, v) in args.into_iter().enumerate() {
                let mut stub = empty_state(lua.clone(), vm.clone());
                let jv = lua_to_java_value(&mut env, lua, v, &mut stub)?;
                keep.append(&mut stub.refs);
                env.set_object_array_element(&argv, i as i32, jv)
                    .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            }
            let ret = env
                .call_method(
                    global.as_obj(),
                    "invoke",
                    "([Ljava/lang/Object;)[Ljava/lang/Object;",
                    &[JValue::Object(&JObject::from(argv))],
                )
                .map_err(|e| java_exception_to_lua_error(&mut env, &e.to_string()))?;
            if env.exception_check().unwrap_or(false) {
                return Err(java_exception_to_lua_error(&mut env, "Java callback failed"));
            }
            let mut out = Vec::new();
            if let JValueOwned::Object(o) = ret {
                if !o.is_null() {
                    let arr = JObjectArray::from(o);
                    let n = env
                        .get_array_length(&arr)
                        .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
                    for i in 0..n {
                        if let Ok(item) = env.get_object_array_element(&arr, i) {
                            let mut stub = empty_state(lua.clone(), vm.clone());
                            let v = push_java_value(&mut env, lua, &mut stub, item)?;
                            keep.append(&mut stub.refs);
                            out.push(v);
                        }
                    }
                }
            }
            Ok(MultiValue::from_vec(out))
        })
        .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
    Ok(Value::Function(f))
}

/// 构造一个未配置预算与回调的空 State（供回调临时承载值转换使用）。
fn empty_state(lua: Lua, vm: Arc<JavaVM>) -> State {
    State {
        lua,
        vm,
        budget_ms: 0,
        deadline_ms: Arc::new(AtomicI64::new(0)),
        budget_hit: Arc::new(AtomicBool::new(false)),
        callbacks: Vec::new(),
        refs: Vec::new(),
    }
}

/// Lua 值 → Java 对象。与旧 C 桥 lua_to_java_value 逐项对齐。
fn lua_to_java_value<'a>(
    env: &mut JNIEnv<'a>,
    lua: &Lua,
    value: Value,
    state: &mut State,
) -> Result<JObject<'a>, mlua::Error> {
    let obj = match value {
        Value::Nil => JObject::null(),
        Value::Boolean(b) => env
            .new_object("java/lang/Boolean", "(Z)V", &[JValue::Bool(b as jboolean)])
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
        Value::Integer(i) => env
            .new_object("java/lang/Long", "(J)V", &[JValue::Long(i)])
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
        Value::Number(n) => env
            .new_object("java/lang/Double", "(D)V", &[JValue::Double(n)])
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
        Value::String(s) => {
            let arr = env
                .byte_array_from_slice(&s.as_bytes()[..])
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            let charset = env
                .new_string("UTF-8")
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            env.new_object(
                "java/lang/String",
                "([BLjava/lang/String;)V",
                &[JValue::Object(&JObject::from(arr)), JValue::Object(&JObject::from(charset))],
            )
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?
        }
        Value::LightUserData(ud) => {
            // 按地址反查保活的 Java 对象（push_java_value 存的 GlobalRef）。
            let raw = ud.0 as jni::sys::jobject;
            let found = state.refs.iter().find(|g| (*g.as_obj()).clone() == raw);
            match found {
                Some(g) => env
                    .new_local_ref(g.as_obj())
                    .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?,
                None => JObject::null(),
            }
        }
        Value::Table(t) => {
            let len = t.raw_len();
            let arr = env
                .new_object_array(len as i32, "java/lang/Object", JObject::null())
                .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            for i in 1..=len {
                let v: Value = t
                    .raw_get(i)
                    .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
                let item = lua_to_java_value(env, lua, v, state)?;
                env.set_object_array_element(&arr, (i - 1) as i32, item)
                    .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            }
            JObject::from(arr)
        }
        other => {
            return Err(mlua::Error::RuntimeError(format!(
                "unsupported Lua type returned to Java: {other:?}"
            )));
        }
    };
    Ok(obj)
}

/// 把 Lua 多返回值数组转成 Java Object[]；每次转换 clone lua 句柄避免同时借用 state。
fn lua_values_to_java<'a>(
    env: &mut JNIEnv<'a>,
    state: &mut State,
    values: MultiValue,
) -> Result<JObjectArray<'a>, mlua::Error> {
    let arr = env
        .new_object_array(values.len() as i32, "java/lang/Object", JObject::null())
        .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
    let items: Vec<Value> = values.into_iter().collect();
    for (i, v) in items.into_iter().enumerate() {
        // 先把 lua 句柄 clone 出来，避免同时借用 state.lua 与 &mut state。
        let lua = state.lua.clone();
        let item = lua_to_java_value(env, &lua, v, state)?;
        env.set_object_array_element(&arr, i as i32, item)
            .map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
    }
    Ok(arr)
}

/// 挂预算 hook：每 N 条指令检查一次墙钟截止点。
fn begin_budget(state: &State) {
    if state.budget_ms <= 0 {
        return;
    }
    state.budget_hit.store(false, Ordering::Relaxed);
    state
        .deadline_ms
        .store(monotonic_ms() + state.budget_ms, Ordering::Relaxed);
    let deadline = state.deadline_ms.clone();
    let hit = state.budget_hit.clone();
    state.lua.set_hook(
        HookTriggers::new().every_nth_instruction(BUDGET_HOOK_COUNT),
        move |_, _| {
            let limit = deadline.load(Ordering::Relaxed);
            if limit != 0 && monotonic_ms() >= limit && !hit.swap(true, Ordering::Relaxed) {
                return Err(mlua::Error::RuntimeError(
                    "plugin execution budget exceeded".into(),
                ));
            }
            Ok(VmState::Continue)
        },
    );
}

/// 移除预算 hook 并清零截止点/触发标记，结束一次执行的预算约束。
fn end_budget(state: &State) {
    state.lua.remove_hook();
    state.deadline_ms.store(0, Ordering::Relaxed);
    state.budget_hit.store(false, Ordering::Relaxed);
}

/// JNI 库加载入口：保存 JavaVM 供回调附加线程使用，返回 JNI 1.6 版本。
#[no_mangle]
pub extern "system" fn JNI_OnLoad(vm: JavaVM, _reserved: *mut std::ffi::c_void) -> jni::sys::jint {
    let _ = VM.set(Arc::new(vm));
    jni::sys::JNI_VERSION_1_6
}

/// 安全库子集：math / string / table / utf8（base 由 mlua 自动加载）。
fn safe_libs() -> StdLib {
    StdLib::MATH | StdLib::STRING | StdLib::TABLE | StdLib::UTF8
}

/// 把 Java byte[] 转成 Rust Vec<u8>，失败返回错误字符串。
fn jbytes_to_vec(env: &mut JNIEnv<'_>, bytes: JByteArray<'_>) -> Result<Vec<u8>, String> {
    env.convert_byte_array(bytes).map_err(|e| e.to_string())
}

/// nativeCreate：新建一个 Lua 状态并登记到全局表，返回 state handle（0 表示失败）。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeCreate<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jlong {
    let vm = match VM.get() {
        Some(v) => v.clone(),
        None => {
            throw(&mut env, "JavaVM not initialized");
            return 0;
        }
    };
    let lua = match Lua::new_with(safe_libs(), mlua::LuaOptions::new()) {
        Ok(l) => l,
        Err(e) => {
            throw(&mut env, &format!("create Lua state failed: {e}"));
            return 0;
        }
    };
    let state = empty_state(lua, vm);
    let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
    if let Ok(mut m) = states().lock() {
        m.insert(id, Arc::new(Mutex::new(state)));
    }
    id
}

/// nativeClose：按 handle 移除并释放一个 Lua 状态；不存在时抛异常。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeClose<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    let removed = states().lock().ok().and_then(|mut m| m.remove(&handle));
    if removed.is_none() {
        throw(&mut env, "Lua state is closed");
    }
    // GlobalRef 由 Drop 自动释放，这里出作用域即回收。
}

/// nativeOpenLibs：加载全部安全标准库（StdLib::ALL_SAFE）。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeOpenLibs<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return;
    };
    if let Ok(state) = entry.lock() {
        if let Err(e) = state.lua.load_std_libs(StdLib::ALL_SAFE) {
            throw(&mut env, &format!("open libs failed: {e}"));
        }
    };
}

/// nativeOpenSafeLibs：仅加载 math/string/table/utf8，并移除 dofile/loadfile 防任意读文件。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeOpenSafeLibs<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
) {
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return;
    };
    if let Ok(state) = entry.lock() {
        if let Err(e) = state.lua.load_std_libs(safe_libs()) {
            throw(&mut env, &format!("open safe libs failed: {e}"));
        }
        // dofile / loadfile 必须禁用：插件不能读任意路径。
        let _ = state.lua.globals().set("dofile", Value::Nil);
        let _ = state.lua.globals().set("loadfile", Value::Nil);
    };
}

/// nativeSetBudget：设置单次执行预算（毫秒），负数归零表示不限。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeSetBudget<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    millis: jlong,
) {
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return;
    };
    if let Ok(mut state) = entry.lock() {
        state.budget_ms = if millis < 0 { 0 } else { millis };
    };
}

/// 执行源码或字节码（mode="bt"），返回所有结果。
/// `handle` 为状态句柄，`source` 为源码/字节码字节，`chunk_name` 为调试块名；
/// 返回 Java Object[]（失败时为 null 并抛 LuaException）。含重入与预算检测。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeExec<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    source: JByteArray<'local>,
    chunk_name: JByteArray<'local>,
) -> jobjectArray {
    let bytes = match jbytes_to_vec(&mut env, source) {
        Ok(v) => v,
        Err(e) => {
            throw(&mut env, &format!("cannot read Lua source: {e}"));
            return std::ptr::null_mut();
        }
    };
    let name_bytes = jbytes_to_vec(&mut env, chunk_name).unwrap_or_default();
    let name = String::from_utf8_lossy(&name_bytes).to_string();

    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return std::ptr::null_mut();
    };
    if !enter_state(handle) {
        throw(&mut env, "reentrant LuaState call is not supported by the mlua bridge");
        return std::ptr::null_mut();
    }
    let _active = ActiveGuard(handle);
    let mut state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return std::ptr::null_mut();
        }
    };

    let result: Result<MultiValue, mlua::Error> = {
        let chunk = state.lua.load(&bytes).set_name(name);
        begin_budget(&state);
        let out = chunk.eval::<MultiValue>();
        end_budget(&state);
        out
    };

    match result {
        Ok(values) => match lua_values_to_java(&mut env, &mut state, values) {
            Ok(arr) => arr.into_raw(),
            Err(e) => {
                throw(&mut env, &e.to_string());
                std::ptr::null_mut()
            }
        },
        Err(e) => {
            throw(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

/// 源码 → 字节码（strip），只接受文本源码。
/// `source` 为源码字节，以 `\x1bLua` 开头（疑似字节码）时抛异常；返回 byte[]。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeCompile<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    source: JByteArray<'local>,
    chunk_name: JByteArray<'local>,
) -> jbyteArray {
    let bytes = match jbytes_to_vec(&mut env, source) {
        Ok(v) => v,
        Err(e) => {
            throw(&mut env, &format!("cannot read Lua source: {e}"));
            return std::ptr::null_mut();
        }
    };
    if bytes.starts_with(b"\x1bLua") {
        throw(&mut env, "nativeCompile accepts source text only");
        return std::ptr::null_mut();
    }
    let name_bytes = jbytes_to_vec(&mut env, chunk_name).unwrap_or_default();
    let name = String::from_utf8_lossy(&name_bytes).to_string();

    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return std::ptr::null_mut();
    };
    let state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return std::ptr::null_mut();
        }
    };
    let func = match state
        .lua
        .load(&bytes)
        .set_name(name)
        .set_mode(mlua::ChunkMode::Text)
        .into_function()
    {
        Ok(f) => f,
        Err(e) => {
            throw(&mut env, &e.to_string());
            return std::ptr::null_mut();
        }
    };
    let dumped = func.dump(true);
    match env.byte_array_from_slice(&dumped) {
        Ok(arr) => arr.into_raw(),
        Err(e) => {
            throw(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

/// 读全局变量；nil 返回 Java null。
/// 读全局变量并转成 Java 对象；变量为 nil 时返回 Java null。
/// `name` 为 UTF-8 编码的变量名；失败时返回 null 并抛 LuaException。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeGetGlobal<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    name: JByteArray<'local>,
) -> jobject {
    let name_bytes = match jbytes_to_vec(&mut env, name) {
        Ok(v) => v,
        Err(e) => {
            throw(&mut env, &e.to_string());
            return std::ptr::null_mut();
        }
    };
    let name = String::from_utf8_lossy(&name_bytes).to_string();
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return std::ptr::null_mut();
    };
    let mut state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return std::ptr::null_mut();
        }
    };
    let value: Value = match state.lua.globals().get(name.as_str()) {
        Ok(v) => v,
        Err(e) => {
            throw(&mut env, &e.to_string());
            return std::ptr::null_mut();
        }
    };
    if matches!(value, Value::Nil) {
        return std::ptr::null_mut();
    }
    match lua_to_java_value(&mut env, &state.lua.clone(), value, &mut state) {
        Ok(o) => o.into_raw(),
        Err(e) => {
            throw(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

/// nativeSetGlobal：把 Java 对象转成 Lua 值并写入全局变量；nil 对象写入 Lua nil。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeSetGlobal<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    name: JByteArray<'local>,
    value: JObject<'local>,
) {
    let name_bytes = jbytes_to_vec(&mut env, name).unwrap_or_default();
    let name = String::from_utf8_lossy(&name_bytes).to_string();
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return;
    };
    let mut state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return;
        }
    };
    match push_java_value(&mut env, &state.lua.clone(), &mut state, value) {
        Ok(v) => {
            if let Err(e) = state.lua.globals().set(name.as_str(), v) {
                throw(&mut env, &e.to_string());
            }
        }
        Err(e) => throw(&mut env, &e.to_string()),
    }
}

/// 调用全局函数；非函数报错；返回值转 Java Object[]。
/// `name` 为 UTF-8 函数名，`args` 为 Java 参数数组；含重入与预算检测。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeCall<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    name: JByteArray<'local>,
    args: JObjectArray<'local>,
) -> jobjectArray {
    let name_bytes = match jbytes_to_vec(&mut env, name) {
        Ok(v) => v,
        Err(e) => {
            throw(&mut env, &e.to_string());
            return std::ptr::null_mut();
        }
    };
    let name = String::from_utf8_lossy(&name_bytes).to_string();
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return std::ptr::null_mut();
    };
    if !enter_state(handle) {
        throw(&mut env, "reentrant LuaState call is not supported by the mlua bridge");
        return std::ptr::null_mut();
    }
    let _active = ActiveGuard(handle);
    let mut state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return std::ptr::null_mut();
        }
    };
    let func: Function = match state.lua.globals().get(name.as_str()) {
        Ok(f) => f,
        Err(_) => {
            throw(&mut env, &format!("global '{name}' is not a Lua function"));
            return std::ptr::null_mut();
        }
    };
    let mut argv = Vec::new();
    if !args.is_null() {
        let n = env.get_array_length(&args).unwrap_or(0);
        for i in 0..n {
            if let Ok(item) = env.get_object_array_element(&args, i) {
                match push_java_value(&mut env, &state.lua.clone(), &mut state, item) {
                    Ok(v) => argv.push(v),
                    Err(e) => {
                        throw(&mut env, &e.to_string());
                        return std::ptr::null_mut();
                    }
                }
            }
        }
    }
    let result = {
        begin_budget(&state);
        let out = func.call::<MultiValue>(MultiValue::from_vec(argv));
        end_budget(&state);
        out
    };
    match result {
        Ok(values) => match lua_values_to_java(&mut env, &mut state, values) {
            Ok(arr) => arr.into_raw(),
            Err(e) => {
                throw(&mut env, &e.to_string());
                std::ptr::null_mut()
            }
        },
        Err(e) => {
            throw(&mut env, &e.to_string());
            std::ptr::null_mut()
        }
    }
}

/// 注册 Java 回调为全局 Lua 函数。
/// `name` 为 UTF-8 函数名，`function` 为 Java LuaFunction 对象；调用时回填参数并回传结果。
#[no_mangle]
pub extern "system" fn Java_com_luamcu_jni_LuaState_nativeRegister<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    handle: jlong,
    name: JByteArray<'local>,
    function: JObject<'local>,
) {
    let name_bytes = jbytes_to_vec(&mut env, name).unwrap_or_default();
    let name = String::from_utf8_lossy(&name_bytes).to_string();
    let guard = states().lock().ok();
    let entry = guard.as_ref().and_then(|m| m.get(&handle).cloned());
    // 显式释放全局表锁：回调同线程重入时若还持有它，会在到达重入检测前就死锁。
    drop(guard);
    let Some(entry) = entry else {
        throw(&mut env, "Lua state is closed");
        return;
    };
    let mut state = match entry.lock() {
        Ok(s) => s,
        Err(_) => {
            throw(&mut env, "Lua state lock poisoned");
            return;
        }
    };
    match create_callback(&mut env, &state.lua.clone(), &mut state, function) {
        Ok(v) => {
            if let Err(e) = state.lua.globals().set(name.as_str(), v) {
                throw(&mut env, &e.to_string());
            }
        }
        Err(e) => throw(&mut env, &e.to_string()),
    }
}
