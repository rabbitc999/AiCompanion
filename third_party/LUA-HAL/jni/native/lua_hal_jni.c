/* SPDX-License-Identifier: MIT
 * JNI bridge for LUA-HAL. Copyright (c) 2026 Lua MCU contributors. See LICENSE.
 */
#include <jni.h>

#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "lua_hal.h"

#ifdef _WIN32
#include <windows.h>
static CRITICAL_SECTION g_lock;
static int g_lock_ready = 0;

static void bridge_lock(void)
{
  if (g_lock_ready)
    EnterCriticalSection(&g_lock);
}

static void bridge_unlock(void)
{
  if (g_lock_ready)
    LeaveCriticalSection(&g_lock);
}

static void bridge_lock_init(void)
{
  if (!g_lock_ready) {
    InitializeCriticalSection(&g_lock);
    g_lock_ready = 1;
  }
}

static void bridge_lock_destroy(void)
{
  if (g_lock_ready) {
    DeleteCriticalSection(&g_lock);
    g_lock_ready = 0;
  }
}
#else
#include <pthread.h>
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static void bridge_lock(void) { pthread_mutex_lock(&g_lock); }
static void bridge_unlock(void) { pthread_mutex_unlock(&g_lock); }
static void bridge_lock_init(void) { (void)0; }
static void bridge_lock_destroy(void) { (void)0; }
#endif

typedef struct JavaRef {
  struct JavaRef *next;
  void *token;
  jobject object;
} JavaRef;

typedef struct LuaCallback {
  struct LuaCallback *next;
  int id;
  jobject function;
  jmethodID invoke;
} LuaCallback;

typedef struct JniState {
  struct JniState *next;
  jlong id;
  LUA_StateTypeDef *L;
  JavaVM *vm;
  JavaRef *refs;
  LuaCallback *callbacks;
  int next_callback_id;
  /* 单次调用预算（毫秒）；0 表示不限制。由 Java 层设置，执行前转成绝对截止点。 */
  long long budget_ms;
  /* 本轮调用的绝对截止点（单调时钟毫秒），0 表示当前没有执行。 */
  long long budget_deadline;
  /* 已经触发过预算中断，避免 hook 在 unwind 期间反复压错误。 */
  int budget_hit;
} JniState;

/* 安全库子集：base / math / string / table / utf8，按 stdlibs 顺序的位掩码。
   刻意不开 package / coroutine / debug / io / os —— 插件不该有模块加载、
   文件、进程与调试能力；路径访问统一走宿主的 host.read_asset。 */
#define SAFE_LIB_MASK (LUA_GLIBK | LUA_MATHLIBK | LUA_STRLIBK | LUA_TABLIBK | LUA_UTF8LIBK)
/* 每 N 条指令检查一次预算，兼顾中断精度和开销。 */
#define BUDGET_HOOK_COUNT 1000

static JavaVM *g_vm = NULL;
static JniState *g_states = NULL;
static jlong g_next_state_id = 1;

/** 单调时钟毫秒，墙钟超时用；win 与 POSIX 各取一套单调源。 */
static long long monotonic_ms(void)
{
#ifdef _WIN32
  return (long long)GetTickCount64();
#else
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
#endif
}

static jclass g_cls_Object = NULL;
static jclass g_cls_ObjectArray = NULL;
static jclass g_cls_ByteArray = NULL;
static jclass g_cls_String = NULL;
static jclass g_cls_Number = NULL;
static jclass g_cls_Long = NULL;
static jclass g_cls_Double = NULL;
static jclass g_cls_Boolean = NULL;
static jclass g_cls_LuaFunction = NULL;
static jstring g_str_UTF8 = NULL;

static jmethodID g_mid_String_ctor_utf8 = NULL;
static jmethodID g_mid_String_getBytes = NULL;
static jmethodID g_mid_Number_longValue = NULL;
static jmethodID g_mid_Number_doubleValue = NULL;
static jmethodID g_mid_Boolean_booleanValue = NULL;
static jmethodID g_mid_Long_valueOf = NULL;
static jmethodID g_mid_Double_valueOf = NULL;
static jmethodID g_mid_Boolean_valueOf = NULL;

static JniState *find_state(jlong id)
{
  JniState *it;
  bridge_lock();
  for (it = g_states; it != NULL; it = it->next) {
    if (it->id == id)
      break;
  }
  bridge_unlock();
  return it;
}

static LuaCallback *find_callback(JniState *state, int id)
{
  LuaCallback *it;
  for (it = state->callbacks; it != NULL; it = it->next) {
    if (it->id == id)
      return it;
  }
  return NULL;
}

static JavaRef *find_ref(JniState *state, void *token)
{
  JavaRef *it;
  for (it = state->refs; it != NULL; it = it->next) {
    if (it->token == token)
      return it;
  }
  return NULL;
}

static JniState *find_state_by_lua(LUA_StateTypeDef *target)
{
  JniState *it;
  bridge_lock();
  for (it = g_states; it != NULL; it = it->next) {
    if (it->L == target)
      break;
  }
  bridge_unlock();
  return it;
}

/**
 * 指令计数 hook：每次 VM 触发计数事件时检查墙钟预算。
 * 超时压入错误信息并返回错误状态，LUA_DO_Hook 会把它向上传播到 LUA_PCall，
 * 由 nativeExec / nativeCall 的 throw_result 转成 Java LuaException。
 */
static LUA_StatusTypeDef budget_hook(LUA_StateTypeDef *L, LUA_DebugTypeDef *ar)
{
  JniState *state = find_state_by_lua(L);
  const char *message = NULL;
  (void)ar;
  if (state == NULL || state->budget_deadline == 0 || state->budget_hit)
    return LUA_STATUS_OK;
  if (monotonic_ms() < state->budget_deadline)
    return LUA_STATUS_OK;
  state->budget_hit = 1;
  if (LUA_PushLString(&message, L, "plugin execution budget exceeded", 32) == LUA_STATUS_OK)
    return LUA_STATUS_ERROR;
  return LUA_STATUS_OK;
}

static void throw_java(JNIEnv *env, const char *message)
{
  jclass cls = (*env)->FindClass(env, "com/luamcu/jni/LuaException");
  if (cls != NULL) {
    (*env)->ThrowNew(env, cls, message);
    (*env)->DeleteLocalRef(env, cls);
  }
}

static void throw_java_string(JNIEnv *env, jstring message)
{
  jclass cls = (*env)->FindClass(env, "com/luamcu/jni/LuaException");
  if (cls != NULL) {
    jmethodID constructor = (*env)->GetMethodID(env, cls, "<init>",
                                                 "(Ljava/lang/String;)V");
    if (constructor != NULL) {
      jobject exception = (*env)->NewObject(env, cls, constructor, message);
      if (exception != NULL) {
        (*env)->Throw(env, (jthrowable)exception);
        (*env)->DeleteLocalRef(env, exception);
      }
    }
    (*env)->DeleteLocalRef(env, cls);
  }
}

static jstring new_string_utf8(JNIEnv *env, const char *bytes, size_t length)
{
  jbyteArray array;
  jstring result;
  if (length > (size_t)INT_MAX)
    return NULL;
  array = (*env)->NewByteArray(env, (jsize)length);
  if (array == NULL)
    return NULL;
  if (length > 0)
    (*env)->SetByteArrayRegion(env, array, 0, (jsize)length, (const jbyte *)bytes);
  result = (jstring)(*env)->NewObject(env, g_cls_String, g_mid_String_ctor_utf8,
                                      array, g_str_UTF8);
  (*env)->DeleteLocalRef(env, array);
  return result;
}

static char *jbytes_to_c(JNIEnv *env, jbyteArray array, size_t *length)
{
  jsize size;
  char *buffer;
  if (array == NULL) {
    *length = 0;
    return NULL;
  }
  size = (*env)->GetArrayLength(env, array);
  buffer = (char *)malloc((size_t)size + 1);
  if (buffer == NULL)
    return NULL;
  if (size > 0)
    (*env)->GetByteArrayRegion(env, array, 0, size, (jbyte *)buffer);
  buffer[size] = '\0';
  *length = (size_t)size;
  return buffer;
}

static LUA_StatusTypeDef raise_lua_error(LUA_StateTypeDef *L, const char *message)
{
  const char *unused = NULL;
  LUA_StatusTypeDef status = LUA_PushLString(&unused, L, message, strlen(message));
  if (status != LUA_STATUS_OK)
    return status;
  return LUA_Error(L);
}

static LUA_StatusTypeDef java_exception_to_lua_error(JNIEnv *env,
                                                     LUA_StateTypeDef *L,
                                                     const char *fallback)
{
  jthrowable thrown = (*env)->ExceptionOccurred(env);
  char buffer[512];
  const char *message = fallback;
  jclass cls;
  jmethodID get_message;
  jstring java_message;

  if (thrown == NULL)
    return raise_lua_error(L, fallback);
  (*env)->ExceptionClear(env);
  cls = (*env)->GetObjectClass(env, thrown);
  if (cls != NULL) {
    get_message = (*env)->GetMethodID(env, cls, "getMessage", "()Ljava/lang/String;");
    if (get_message != NULL) {
      java_message = (jstring)(*env)->CallObjectMethod(env, thrown, get_message);
      if (java_message != NULL && !(*env)->ExceptionCheck(env)) {
        const char *chars = (*env)->GetStringUTFChars(env, java_message, NULL);
        if (chars != NULL) {
          snprintf(buffer, sizeof(buffer), "%s", chars);
          message = buffer;
          (*env)->ReleaseStringUTFChars(env, java_message, chars);
        }
        (*env)->DeleteLocalRef(env, java_message);
      }
      if ((*env)->ExceptionCheck(env))
        (*env)->ExceptionClear(env);
    }
    (*env)->DeleteLocalRef(env, cls);
  }
  (*env)->DeleteLocalRef(env, thrown);
  return raise_lua_error(L, message);
}

static void throw_result(JNIEnv *env, JniState *state, int base,
                         LUA_StatusTypeDef c_status, int lua_status)
{
  jstring message = NULL;
  int top = 0;

  (void)LUA_GetTop(&top, state->L);
  if (top > base) {
    int type = LUA_TNONE;
    (void)LUA_Type(&type, state->L, -1);
    if (type == LUA_TSTRING) {
      const char *text = NULL;
      size_t length = 0;
      if (LUA_ToLString(&text, state->L, -1, &length) == LUA_STATUS_OK)
        message = new_string_utf8(env, text, length);
    }
  }
  (void)LUA_SetTop(state->L, base);

  if (message != NULL)
    throw_java_string(env, message);
  else {
    char buffer[128];
    snprintf(buffer, sizeof(buffer),
             "Lua operation failed (bridge status %d, Lua status %d)",
             (int)c_status, lua_status);
    throw_java(env, buffer);
  }
  if (message != NULL)
    (*env)->DeleteLocalRef(env, message);
}

static LUA_StatusTypeDef java_callback(int *pResult, LUA_StateTypeDef *L);

static LUA_StatusTypeDef push_callback(JNIEnv *env, JniState *state,
                                       LUA_StateTypeDef *L, jobject function);

static LUA_StatusTypeDef push_java_value(JNIEnv *env, JniState *state,
                                         LUA_StateTypeDef *L, jobject value)
{
  const char *unused = NULL;

  if (value == NULL)
    return LUA_PushNil(L);

  if ((*env)->IsInstanceOf(env, value, g_cls_Boolean)) {
    jboolean result = (*env)->CallBooleanMethod(env, value, g_mid_Boolean_booleanValue);
    if ((*env)->ExceptionCheck(env))
      return java_exception_to_lua_error(env, L, "Boolean conversion failed");
    return LUA_PushBoolean(L, result ? 1 : 0);
  }

  if ((*env)->IsInstanceOf(env, value, g_cls_Number)) {
    if ((*env)->IsInstanceOf(env, value, g_cls_Double)) {
      jdouble result = (*env)->CallDoubleMethod(env, value, g_mid_Number_doubleValue);
      if ((*env)->ExceptionCheck(env))
        return java_exception_to_lua_error(env, L, "Double conversion failed");
      return LUA_PushNumber(L, (LUA_NumberTypeDef)result);
    }
    else {
      jlong result = (*env)->CallLongMethod(env, value, g_mid_Number_longValue);
      if ((*env)->ExceptionCheck(env))
        return java_exception_to_lua_error(env, L, "Integer conversion failed");
      return LUA_PushInteger(L, (LUA_IntegerTypeDef)result);
    }
  }

  if ((*env)->IsInstanceOf(env, value, g_cls_String) ||
      (*env)->IsInstanceOf(env, value, g_cls_ByteArray)) {
    jbyteArray array = (jbyteArray)value;
    jsize length = 0;
    jbyte *bytes;
    LUA_StatusTypeDef status;
    if ((*env)->IsInstanceOf(env, value, g_cls_String)) {
      array = (jbyteArray)(*env)->CallObjectMethod(env, value, g_mid_String_getBytes,
                                                   g_str_UTF8);
      if (array == NULL)
        return java_exception_to_lua_error(env, L, "UTF-8 encoding failed");
    }
    length = (*env)->GetArrayLength(env, array);
    bytes = (*env)->GetByteArrayElements(env, array, NULL);
    if (bytes == NULL) {
      if ((*env)->IsInstanceOf(env, value, g_cls_String))
        (*env)->DeleteLocalRef(env, array);
      return raise_lua_error(L, "cannot read Java byte array");
    }
    status = LUA_PushLString(&unused, L, (const char *)bytes, (size_t)length);
    (*env)->ReleaseByteArrayElements(env, array, bytes, JNI_ABORT);
    if ((*env)->IsInstanceOf(env, value, g_cls_String))
      (*env)->DeleteLocalRef(env, array);
    return status;
  }

  if ((*env)->IsInstanceOf(env, value, g_cls_ObjectArray)) {
    jsize count = (*env)->GetArrayLength(env, (jarray)value);
    int table_index = 0;
    jsize i;
    LUA_StatusTypeDef status;
    (void)LUA_CreateTable(L, (int)count, 0);
    (void)LUA_AbsIndex(&table_index, L, -1);
    for (i = 0; i < count; i++) {
      jobject item = (*env)->GetObjectArrayElement(env, (jobjectArray)value, i);
      status = push_java_value(env, state, L, item);
      if (item != NULL)
        (*env)->DeleteLocalRef(env, item);
      if (status != LUA_STATUS_OK)
        return status;
      (void)LUA_SetI(L, table_index, (LUA_IntegerTypeDef)(i + 1));
    }
    return LUA_STATUS_OK;
  }

  if (g_cls_LuaFunction != NULL &&
      (*env)->IsInstanceOf(env, value, g_cls_LuaFunction))
    return push_callback(env, state, L, value);

  {
    JavaRef *reference = (JavaRef *)calloc(1, sizeof(JavaRef));
    if (reference == NULL)
      return raise_lua_error(L, "out of memory retaining Java object");
    reference->token = reference;
    reference->object = (*env)->NewGlobalRef(env, value);
    if (reference->object == NULL) {
      free(reference);
      return java_exception_to_lua_error(env, L, "cannot retain Java object");
    }
    reference->next = state->refs;
    state->refs = reference;
    return LUA_PushLightUserdata(L, reference->token);
  }
}

static jobject lua_to_java_value(JNIEnv *env, JniState *state,
                                 LUA_StateTypeDef *L, int index,
                                 int *unsupported)
{
  int type = LUA_TNONE;
  int absolute = 0;
  (void)LUA_Type(&type, L, index);
  (void)LUA_AbsIndex(&absolute, L, index);

  switch (type) {
    case LUA_TNIL:
      return NULL;

    case LUA_TBOOLEAN: {
      int value = 0;
      (void)LUA_ToBoolean(&value, L, absolute);
      return (*env)->CallStaticObjectMethod(env, g_cls_Boolean, g_mid_Boolean_valueOf,
                                            value ? JNI_TRUE : JNI_FALSE);
    }

    case LUA_TNUMBER: {
      int is_integer = 0;
      (void)LUA_IsInteger(&is_integer, L, absolute);
      if (is_integer) {
        LUA_IntegerTypeDef value = 0;
        (void)LUA_ToInteger(&value, L, absolute);
        return (*env)->CallStaticObjectMethod(env, g_cls_Long, g_mid_Long_valueOf,
                                              (jlong)value);
      }
      else {
        LUA_NumberTypeDef value = 0;
        (void)LUA_ToNumber(&value, L, absolute);
        return (*env)->CallStaticObjectMethod(env, g_cls_Double, g_mid_Double_valueOf,
                                              (jdouble)value);
      }
    }

    case LUA_TSTRING: {
      const char *bytes = NULL;
      size_t length = 0;
      (void)LUA_ToLString(&bytes, L, absolute, &length);
      return new_string_utf8(env, bytes, length);
    }

    case LUA_TLIGHTUSERDATA: {
      void *token = NULL;
      JavaRef *reference;
      (void)LUA_ToUserdata(&token, L, absolute);
      reference = find_ref(state, token);
      return reference == NULL ? NULL : (*env)->NewLocalRef(env, reference->object);
    }

    case LUA_TTABLE: {
      LUA_UnsignedTypeDef length = 0;
      jobjectArray result;
      LUA_UnsignedTypeDef i;
      (void)LUA_Rawlen(&length, L, absolute);
      if (length > (LUA_UnsignedTypeDef)INT_MAX) {
        if (unsupported != NULL)
          *unsupported = 1;
        return NULL;
      }
      result = (*env)->NewObjectArray(env, (jsize)length, g_cls_Object, NULL);
      if (result == NULL)
        return NULL;
      for (i = 1; i <= length; i++) {
        int item_type = LUA_TNONE;
        jobject item;
        (void)LUA_RawGetI(&item_type, L, absolute, (LUA_IntegerTypeDef)i);
        item = lua_to_java_value(env, state, L, -1, unsupported);
        (*env)->SetObjectArrayElement(env, result, (jsize)(i - 1), item);
        if (item != NULL)
          (*env)->DeleteLocalRef(env, item);
        (void)LUA_Pop(L, 1);
      }
      return result;
    }

    default:
      if (unsupported != NULL)
        *unsupported = 1;
      return NULL;
  }
}

static jobjectArray lua_values_to_java(JNIEnv *env, JniState *state,
                                       int first, int top)
{
  jobjectArray result;
  int index;
  int count = top >= first ? top - first + 1 : 0;
  result = (*env)->NewObjectArray(env, (jsize)count, g_cls_Object, NULL);
  if (result == NULL)
    return NULL;
  for (index = first; index <= top; index++) {
    int unsupported = 0;
    jobject value = lua_to_java_value(env, state, state->L, index, &unsupported);
    if (unsupported && !(*env)->ExceptionCheck(env)) {
      int type = LUA_TNONE;
      char buffer[96];
      const char *name = "unknown";
      (void)LUA_Type(&type, state->L, index);
      (void)LUA_TypeName(&name, state->L, type);
      snprintf(buffer, sizeof(buffer), "unsupported Lua type returned to Java: %s", name);
      throw_java(env, buffer);
    }
    if (value != NULL) {
      (*env)->SetObjectArrayElement(env, result, (jsize)(index - first), value);
      (*env)->DeleteLocalRef(env, value);
    }
    if ((*env)->ExceptionCheck(env))
      return NULL;
  }
  return result;
}

static LUA_StatusTypeDef push_callback(JNIEnv *env, JniState *state,
                                       LUA_StateTypeDef *L, jobject function)
{
  LuaCallback *callback = (LuaCallback *)calloc(1, sizeof(LuaCallback));
  jclass cls;
  LUA_StatusTypeDef status;

  if (callback == NULL)
    return raise_lua_error(L, "out of memory registering Java callback");
  callback->function = (*env)->NewGlobalRef(env, function);
  if (callback->function == NULL) {
    free(callback);
    return java_exception_to_lua_error(env, L, "cannot retain LuaFunction");
  }
  cls = (*env)->GetObjectClass(env, function);
  callback->invoke = cls == NULL ? NULL :
      (*env)->GetMethodID(env, cls, "invoke", "([Ljava/lang/Object;)[Ljava/lang/Object;");
  if (cls != NULL)
    (*env)->DeleteLocalRef(env, cls);
  if (callback->invoke == NULL) {
    (*env)->DeleteGlobalRef(env, callback->function);
    free(callback);
    return raise_lua_error(L, "LuaFunction.invoke([Ljava/lang/Object;) not found");
  }
  callback->id = ++state->next_callback_id;
  callback->next = state->callbacks;
  state->callbacks = callback;

  status = LUA_PushLightUserdata(L, state);
  if (status != LUA_STATUS_OK)
    return status;
  status = LUA_PushInteger(L, (LUA_IntegerTypeDef)callback->id);
  if (status != LUA_STATUS_OK)
    return status;
  return LUA_PushCClosure(L, java_callback, 2);
}

static void release_state(JniState *state)
{
  JavaRef *reference = state->refs;
  LuaCallback *callback = state->callbacks;
  while (reference != NULL) {
    JavaRef *next = reference->next;
    if (reference->object != NULL && g_vm != NULL) {
      JNIEnv *env = NULL;
      if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK)
        (*env)->DeleteGlobalRef(env, reference->object);
    }
    free(reference);
    reference = next;
  }
  while (callback != NULL) {
    LuaCallback *next = callback->next;
    if (callback->function != NULL && g_vm != NULL) {
      JNIEnv *env = NULL;
      if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK)
        (*env)->DeleteGlobalRef(env, callback->function);
    }
    free(callback);
    callback = next;
  }
  state->refs = NULL;
  state->callbacks = NULL;
}

/* Replaces the placeholder in push_callback with the real callback pointer. */
static LUA_StatusTypeDef java_callback(int *pResult, LUA_StateTypeDef *L)
{
  void *state_pointer = NULL;
  LUA_IntegerTypeDef callback_id = 0;
  JniState *state;
  LuaCallback *callback;
  JNIEnv *env = NULL;
  int attached = 0;
  int argument_count = 0;
  jobjectArray arguments;
  jobject java_result = NULL;
  int result_count = 0;
  int i;

  {
    LUA_StatusTypeDef status = LUA_ToUserdata(&state_pointer, L, LUA_UpvalueIndex(1));
    if (status != LUA_STATUS_OK)
      return status;
    status = LUA_ToInteger(&callback_id, L, LUA_UpvalueIndex(2));
    if (status != LUA_STATUS_OK)
      return status;
  }
  state = (JniState *)state_pointer;
  if (state == NULL)
    return raise_lua_error(L, "JNI callback lost its Lua state");
  callback = find_callback(state, (int)callback_id);
  if (callback == NULL)
    return raise_lua_error(L, "JNI callback was released");

  if ((*state->vm)->GetEnv(state->vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
    if ((*state->vm)->AttachCurrentThread(state->vm, (void **)&env, NULL) != JNI_OK)
      return raise_lua_error(L, "cannot attach native thread to JVM");
    attached = 1;
  }

  (void)LUA_GetTop(&argument_count, L);
  arguments = (*env)->NewObjectArray(env, argument_count, g_cls_Object, NULL);
  if (arguments == NULL) {
    if (attached)
      (*state->vm)->DetachCurrentThread(state->vm);
    return raise_lua_error(L, "cannot allocate Java argument array");
  }
  for (i = 0; i < argument_count; i++) {
    int unsupported = 0;
    jobject value = lua_to_java_value(env, state, L, i + 1, &unsupported);
    if (value != NULL) {
      (*env)->SetObjectArrayElement(env, arguments, i, value);
      (*env)->DeleteLocalRef(env, value);
    }
    if ((*env)->ExceptionCheck(env))
      (*env)->ExceptionClear(env);
  }

  java_result = (*env)->CallObjectMethod(env, callback->function, callback->invoke,
                                         arguments);
  if ((*env)->ExceptionCheck(env)) {
    LUA_StatusTypeDef status = java_exception_to_lua_error(env, L,
                                                            "Java callback failed");
    if (java_result != NULL)
      (*env)->DeleteLocalRef(env, java_result);
    (*env)->DeleteLocalRef(env, arguments);
    if (attached)
      (*state->vm)->DetachCurrentThread(state->vm);
    return status;
  }

  if (java_result != NULL) {
    jsize count = (*env)->GetArrayLength(env, (jarray)java_result);
    for (i = 0; i < (int)count; i++) {
      jobject item = (*env)->GetObjectArrayElement(env, (jobjectArray)java_result, i);
      LUA_StatusTypeDef status = push_java_value(env, state, L, item);
      if (item != NULL)
        (*env)->DeleteLocalRef(env, item);
      if (status != LUA_STATUS_OK) {
        (*env)->DeleteLocalRef(env, java_result);
        (*env)->DeleteLocalRef(env, arguments);
        if (attached)
          (*state->vm)->DetachCurrentThread(state->vm);
        return status;
      }
      result_count++;
    }
  }

  *pResult = result_count;
  if (java_result != NULL)
    (*env)->DeleteLocalRef(env, java_result);
  (*env)->DeleteLocalRef(env, arguments);
  if (attached)
    (*state->vm)->DetachCurrentThread(state->vm);
  return LUA_STATUS_OK;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved)
{
  JNIEnv *env = NULL;
  jclass local;

  (void)reserved;
  g_vm = vm;
  bridge_lock_init();
  if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK)
    return JNI_ERR;

#define LOAD_CLASS(dst, name) do {                                      \
    local = (*env)->FindClass(env, (name));                              \
    if (local == NULL) return JNI_ERR;                                   \
    (dst) = (jclass)(*env)->NewGlobalRef(env, local);                    \
    (*env)->DeleteLocalRef(env, local);                                  \
    if ((dst) == NULL) return JNI_ERR;                                   \
  } while (0)
#define GET_METHOD(dst, cls, name, signature) do {                       \
    (dst) = (*env)->GetMethodID(env, (cls), (name), (signature));         \
    if ((dst) == NULL) return JNI_ERR;                                   \
  } while (0)
#define GET_STATIC(dst, cls, name, signature) do {                       \
    (dst) = (*env)->GetStaticMethodID(env, (cls), (name), (signature));   \
    if ((dst) == NULL) return JNI_ERR;                                   \
  } while (0)

  LOAD_CLASS(g_cls_Object, "java/lang/Object");
  LOAD_CLASS(g_cls_ObjectArray, "[Ljava/lang/Object;");
  LOAD_CLASS(g_cls_ByteArray, "[B");
  LOAD_CLASS(g_cls_String, "java/lang/String");
  LOAD_CLASS(g_cls_Number, "java/lang/Number");
  LOAD_CLASS(g_cls_Long, "java/lang/Long");
  LOAD_CLASS(g_cls_Double, "java/lang/Double");
  LOAD_CLASS(g_cls_Boolean, "java/lang/Boolean");

  local = (*env)->FindClass(env, "com/luamcu/jni/LuaFunction");
  if (local != NULL) {
    g_cls_LuaFunction = (jclass)(*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
  }
  else {
    (*env)->ExceptionClear(env);
  }

  {
    jstring utf8 = (*env)->NewStringUTF(env, "UTF-8");
    if (utf8 == NULL)
      return JNI_ERR;
    g_str_UTF8 = (jstring)(*env)->NewGlobalRef(env, utf8);
    (*env)->DeleteLocalRef(env, utf8);
    if (g_str_UTF8 == NULL)
      return JNI_ERR;
  }

  GET_METHOD(g_mid_String_ctor_utf8, g_cls_String, "<init>", "([BLjava/lang/String;)V");
  GET_METHOD(g_mid_String_getBytes, g_cls_String, "getBytes", "(Ljava/lang/String;)[B");
  GET_METHOD(g_mid_Number_longValue, g_cls_Number, "longValue", "()J");
  GET_METHOD(g_mid_Number_doubleValue, g_cls_Number, "doubleValue", "()D");
  GET_METHOD(g_mid_Boolean_booleanValue, g_cls_Boolean, "booleanValue", "()Z");
  GET_STATIC(g_mid_Long_valueOf, g_cls_Long, "valueOf", "(J)Ljava/lang/Long;");
  GET_STATIC(g_mid_Double_valueOf, g_cls_Double, "valueOf", "(D)Ljava/lang/Double;");
  GET_STATIC(g_mid_Boolean_valueOf, g_cls_Boolean, "valueOf", "(Z)Ljava/lang/Boolean;");

#undef LOAD_CLASS
#undef GET_METHOD
#undef GET_STATIC
  return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved)
{
  JNIEnv *env = NULL;
  (void)reserved;
  if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK)
    return;
#define FREE_GLOBAL(ref) do { if ((ref) != NULL) { (*env)->DeleteGlobalRef(env, (ref)); (ref) = NULL; } } while (0)
  FREE_GLOBAL(g_cls_Object);
  FREE_GLOBAL(g_cls_ObjectArray);
  FREE_GLOBAL(g_cls_ByteArray);
  FREE_GLOBAL(g_cls_String);
  FREE_GLOBAL(g_cls_Number);
  FREE_GLOBAL(g_cls_Long);
  FREE_GLOBAL(g_cls_Double);
  FREE_GLOBAL(g_cls_Boolean);
  FREE_GLOBAL(g_cls_LuaFunction);
  FREE_GLOBAL(g_str_UTF8);
#undef FREE_GLOBAL
  bridge_lock_destroy();
  g_vm = NULL;
}

JNIEXPORT jlong JNICALL Java_com_luamcu_jni_LuaState_nativeCreate(JNIEnv *env,
                                                                 jclass cls)
{
  LUA_StateTypeDef *L = NULL;
  JniState *state;
  (void)env;
  (void)cls;
  if (LUA_AUX_NewState(&L) != LUA_STATUS_OK || L == NULL)
    return 0;
  state = (JniState *)calloc(1, sizeof(JniState));
  if (state == NULL) {
    (void)LUA_Close(L);
    return 0;
  }
  state->L = L;
  state->vm = g_vm;
  bridge_lock();
  state->id = g_next_state_id++;
  state->next = g_states;
  g_states = state;
  bridge_unlock();
  return state->id;
}

JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeClose(JNIEnv *env,
                                                               jclass cls,
                                                               jlong handle)
{
  JniState **slot;
  JniState *state;
  (void)env;
  (void)cls;
  bridge_lock();
  slot = &g_states;
  while (*slot != NULL && (*slot)->id != handle)
    slot = &(*slot)->next;
  state = *slot;
  if (state != NULL)
    *slot = state->next;
  bridge_unlock();
  if (state == NULL)
    return;
  release_state(state);
  (void)LUA_Close(state->L);
  free(state);
}

JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeOpenLibs(JNIEnv *env,
                                                                  jclass cls,
                                                                  jlong handle)
{
  JniState *state = find_state(handle);
  int base = 0;
  LUA_StatusTypeDef status;
  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return;
  }
  (void)LUA_GetTop(&base, state->L);
  status = LUA_AUX_OpenSelectedLibs(state->L, ~0, 0);
  if (status != LUA_STATUS_OK)
    throw_result(env, state, base, status, -1);
  else
    (void)LUA_SetTop(state->L, base);
}

/**
 * 只加载安全库子集（base/math/string/table/utf8），并把 base 里的
 * dofile / loadfile 抹成 nil —— 它们能读任意路径，插件不该有这个能力。
 * package/coroutine/debug/io/os 全不开，require 也就无从加载外部模块。
 */
JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeOpenSafeLibs(
    JNIEnv *env, jclass cls, jlong handle)
{
  JniState *state = find_state(handle);
  int base = 0;
  LUA_StatusTypeDef status;
  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return;
  }
  (void)LUA_GetTop(&base, state->L);
  status = LUA_AUX_OpenSelectedLibs(state->L, SAFE_LIB_MASK, 0);
  if (status == LUA_STATUS_OK) {
    (void)LUA_PushNil(state->L);
    (void)LUA_SetGlobal(state->L, "dofile");
    (void)LUA_PushNil(state->L);
    (void)LUA_SetGlobal(state->L, "loadfile");
    (void)LUA_SetTop(state->L, base);
  }
  else
    throw_result(env, state, base, status, -1);
}

/** 设置单次调用的墙钟预算（毫秒）；0 关闭。hook 在 exec/call 期间临时挂载。 */
JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeSetBudget(
    JNIEnv *env, jclass cls, jlong handle, jlong budget_ms)
{
  JniState *state = find_state(handle);
  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return;
  }
  state->budget_ms = budget_ms < 0 ? 0 : budget_ms;
}

/** 执行前挂预算 hook；返回 1 表示本次调用受预算约束。 */
static int begin_budget(JniState *state)
{
  if (state->budget_ms <= 0)
    return 0;
  state->budget_hit = 0;
  state->budget_deadline = monotonic_ms() + state->budget_ms;
  return LUA_SetHook(state->L, budget_hook, LUA_MASKCOUNT, BUDGET_HOOK_COUNT) == LUA_STATUS_OK;
}

/** 执行后无论成败都摘掉 hook、清掉截止点，避免影响下一次调用。 */
static void end_budget(JniState *state)
{
  (void)LUA_SetHook(state->L, NULL, 0, 0);
  state->budget_deadline = 0;
  state->budget_hit = 0;
}

/* 编译字节码输出缓冲区：writer 回调把 LUA_Dump 的分段输出收进一块可增长内存。 */
typedef struct {
  unsigned char *data;
  size_t size;
  size_t cap;
  int failed;
} CompileBuf;

static LUA_StatusTypeDef compile_writer(int *pResult, LUA_StateTypeDef *L,
                                        const void *p, size_t sz, void *ud)
{
  CompileBuf *buf = (CompileBuf *)ud;
  (void)L;
  if (sz == 0) {
    *pResult = 0;
    return 0;
  }
  if (buf->size + sz > buf->cap) {
    size_t cap = buf->cap ? buf->cap * 2 : 1024;
    unsigned char *next;
    while (cap < buf->size + sz)
      cap *= 2;
    next = (unsigned char *)realloc(buf->data, cap);
    if (next == NULL) {
      buf->failed = 1;
      *pResult = 1;
      return 0;
    }
    buf->data = next;
    buf->cap = cap;
  }
  memcpy(buf->data + buf->size, p, sz);
  buf->size += sz;
  *pResult = 0;
  return 0;
}

JNIEXPORT jobjectArray JNICALL Java_com_luamcu_jni_LuaState_nativeExec(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray source, jbyteArray chunk_name)
{
  JniState *state = find_state(handle);
  size_t source_length = 0;
  size_t name_length = 0;
  char *source_bytes;
  char *name_bytes;
  int base = 0;
  int loaded = -1;
  int called = -1;
  jobjectArray results = NULL;
  LUA_StatusTypeDef status;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return NULL;
  }
  source_bytes = jbytes_to_c(env, source, &source_length);
  name_bytes = jbytes_to_c(env, chunk_name, &name_length);
  if (source_bytes == NULL || name_bytes == NULL) {
    free(source_bytes);
    free(name_bytes);
    throw_java(env, "out of memory reading Lua source");
    return NULL;
  }

  (void)LUA_GetTop(&base, state->L);
  status = LUA_AUX_LoadBufferX(&loaded, state->L, source_bytes, source_length,
                               name_bytes, "bt");
  if (status == LUA_STATUS_OK && loaded == LUA_OK) {
    /* 编译本身通常很快；预算挂在 PCall 上，专治运行期死循环。 */
    int budgeted = begin_budget(state);
    status = LUA_PCall(&called, state->L, 0, LUA_MULTRET, 0);
    if (budgeted)
      end_budget(state);
  }

  if (status == LUA_STATUS_OK && called == LUA_OK) {
    int top = 0;
    (void)LUA_GetTop(&top, state->L);
    results = lua_values_to_java(env, state, base + 1, top);
    (void)LUA_SetTop(state->L, base);
  }
  else {
    throw_result(env, state, base, status, called >= 0 ? called : loaded);
  }

  free(source_bytes);
  free(name_bytes);
  return results;
}

/**
 * 把源码即时编译成字节码（不执行）。
 * mode="t" 只接受源码文本：传入字节码会被拒绝，避免二次编译破坏语义。
 * 预算不挂在编译上——编译是纯解析，死循环只可能发生在运行期（nativeExec/call 已覆盖）。
 */
JNIEXPORT jbyteArray JNICALL Java_com_luamcu_jni_LuaState_nativeCompile(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray source, jbyteArray chunk_name)
{
  JniState *state = find_state(handle);
  size_t source_length = 0;
  size_t name_length = 0;
  char *source_bytes;
  char *name_bytes;
  int base = 0;
  int loaded = -1;
  int dumped = -1;
  jbyteArray result = NULL;
  LUA_StatusTypeDef status;
  CompileBuf out;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return NULL;
  }
  source_bytes = jbytes_to_c(env, source, &source_length);
  name_bytes = jbytes_to_c(env, chunk_name, &name_length);
  if (source_bytes == NULL || name_bytes == NULL) {
    free(source_bytes);
    free(name_bytes);
    throw_java(env, "out of memory reading Lua source");
    return NULL;
  }

  out.data = NULL;
  out.size = 0;
  out.cap = 0;
  out.failed = 0;

  (void)LUA_GetTop(&base, state->L);
  /* "t" = 只接受文本源码；"b" 字节码在此应报错，防止对已编译块重复 dump。 */
  status = LUA_AUX_LoadBufferX(&loaded, state->L, source_bytes, source_length,
                               name_bytes, "t");
  if (status == LUA_STATUS_OK && loaded == LUA_OK) {
    /* 编译产物留在栈顶，LUA_Dump 直接序列化栈顶函数；strip=1 去掉调试行名减小体积。 */
    status = LUA_Dump(&dumped, state->L, compile_writer, &out, 1);
  }

  if (status == LUA_STATUS_OK && loaded == LUA_OK && dumped == 0 &&
      !out.failed && out.data != NULL) {
    result = (*env)->NewByteArray(env, (jsize)out.size);
    if (result != NULL)
      (*env)->SetByteArrayRegion(env, result, 0, (jsize)out.size, (const jbyte *)out.data);
  } else if (status == LUA_STATUS_OK && loaded != LUA_OK) {
    /* 源码语法错误：栈顶是错误消息，复用 nativeExec 的转译逻辑。 */
    throw_result(env, state, base, status, loaded);
  } else {
    throw_java(env, "Lua compile failed");
  }

  free(out.data);
  free(source_bytes);
  free(name_bytes);
  (void)LUA_SetTop(state->L, base);
  return result;
}

JNIEXPORT jobject JNICALL Java_com_luamcu_jni_LuaState_nativeGetGlobal(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray name)
{
  JniState *state = find_state(handle);
  size_t name_length = 0;
  char *name_bytes;
  int base = 0;
  int type = LUA_TNONE;
  jobject result = NULL;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return NULL;
  }
  name_bytes = jbytes_to_c(env, name, &name_length);
  if (name_bytes == NULL) {
    throw_java(env, "out of memory reading global name");
    return NULL;
  }
  (void)LUA_GetTop(&base, state->L);
  if (LUA_GetGlobal(&type, state->L, name_bytes) == LUA_STATUS_OK &&
      type != LUA_TNIL) {
    int unsupported = 0;
    result = lua_to_java_value(env, state, state->L, -1, &unsupported);
    if (unsupported) {
      const char *name = "unknown";
      char buffer[96];
      (void)LUA_TypeName(&name, state->L, type);
      snprintf(buffer, sizeof(buffer), "unsupported Lua type: %s", name);
      throw_java(env, buffer);
    }
  }
  (void)LUA_SetTop(state->L, base);
  free(name_bytes);
  return result;
}

JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeSetGlobal(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray name, jobject value)
{
  JniState *state = find_state(handle);
  size_t name_length = 0;
  char *name_bytes;
  int base = 0;
  LUA_StatusTypeDef status = LUA_STATUS_OK;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return;
  }
  name_bytes = jbytes_to_c(env, name, &name_length);
  if (name_bytes == NULL) {
    throw_java(env, "out of memory reading global name");
    return;
  }
  (void)LUA_GetTop(&base, state->L);
  status = push_java_value(env, state, state->L, value);
  if (status == LUA_STATUS_OK)
    status = LUA_SetGlobal(state->L, name_bytes);
  if (status != LUA_STATUS_OK)
    throw_result(env, state, base, status, -1);
  else
    (void)LUA_SetTop(state->L, base);
  free(name_bytes);
}

JNIEXPORT jobjectArray JNICALL Java_com_luamcu_jni_LuaState_nativeCall(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray name, jobjectArray args)
{
  JniState *state = find_state(handle);
  size_t name_length = 0;
  char *name_bytes;
  int base = 0;
  int type = LUA_TNONE;
  int called = -1;
  jsize argc = 0;
  jsize i;
  jobjectArray results = NULL;
  LUA_StatusTypeDef status = LUA_STATUS_OK;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return NULL;
  }
  name_bytes = jbytes_to_c(env, name, &name_length);
  if (name_bytes == NULL) {
    throw_java(env, "out of memory reading function name");
    return NULL;
  }
  if (args != NULL)
    argc = (*env)->GetArrayLength(env, args);

  (void)LUA_GetTop(&base, state->L);
  status = LUA_GetGlobal(&type, state->L, name_bytes);
  if (status == LUA_STATUS_OK && type == LUA_TFUNCTION) {
    for (i = 0; i < argc && status == LUA_STATUS_OK; i++) {
      jobject item = (*env)->GetObjectArrayElement(env, args, i);
      status = push_java_value(env, state, state->L, item);
      if (item != NULL)
        (*env)->DeleteLocalRef(env, item);
    }
  }
  else if (status == LUA_STATUS_OK) {
    char buffer[192];
    snprintf(buffer, sizeof(buffer), "global '%s' is not a Lua function", name_bytes);
    throw_java(env, buffer);
    (void)LUA_SetTop(state->L, base);
    free(name_bytes);
    return NULL;
  }

  if (status == LUA_STATUS_OK) {
    int budgeted = begin_budget(state);
    status = LUA_PCall(&called, state->L, (int)argc, LUA_MULTRET, 0);
    if (budgeted)
      end_budget(state);
  }

  if (status == LUA_STATUS_OK && called == LUA_OK) {
    int top = 0;
    (void)LUA_GetTop(&top, state->L);
    results = lua_values_to_java(env, state, base + 1, top);
    (void)LUA_SetTop(state->L, base);
  }
  else {
    throw_result(env, state, base, status, called);
  }

  free(name_bytes);
  return results;
}

JNIEXPORT void JNICALL Java_com_luamcu_jni_LuaState_nativeRegister(
    JNIEnv *env, jclass cls, jlong handle, jbyteArray name, jobject function)
{
  JniState *state = find_state(handle);
  size_t name_length = 0;
  char *name_bytes;
  int base = 0;
  LUA_StatusTypeDef status = LUA_STATUS_OK;

  (void)cls;
  if (state == NULL) {
    throw_java(env, "Lua state is closed");
    return;
  }
  name_bytes = jbytes_to_c(env, name, &name_length);
  if (name_bytes == NULL) {
    throw_java(env, "out of memory reading function name");
    return;
  }
  (void)LUA_GetTop(&base, state->L);
  status = push_callback(env, state, state->L, function);
  if (status == LUA_STATUS_OK)
    status = LUA_SetGlobal(state->L, name_bytes);
  if (status != LUA_STATUS_OK)
    throw_result(env, state, base, status, -1);
  else
    (void)LUA_SetTop(state->L, base);
  free(name_bytes);
}
