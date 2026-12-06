#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "ggml.h"

#define LOG_TAG "LlamaJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;          // 主通道：聊天
    llama_context * ctx_aux = nullptr;      // 辅助通道：记忆抽取 / 画像 / 总结（懒创建）
    const llama_vocab * vocab = nullptr;
    llama_context_params params{};

    /**
     * 每个 context 自己的 KV 里装了哪些 token（按位置顺序）。
     *
     * 有了这份记录才能算「新 prompt 和已有缓存的最长公共前缀」，
     * 从而只 decode 增量部分——否则每轮都要把整段上下文重新算一遍。
     */
    std::vector<llama_token> cached;
    std::vector<llama_token> cached_aux;

    /**
     * 拿到辅助 context，没有就建一个。
     *
     * 为什么非要分开：聊天 prompt 和「记忆抽取」prompt 完全是两个前缀，
     * 共用一个 context 时后台任务一跑就把聊天的 KV 冲掉，
     * 实测下一轮聊天的前缀复用率从 ~99% 掉到 0.4%，等于没做优化。
     */
    llama_context * ensure_aux() {
        if (ctx_aux) return ctx_aux;
        llama_context_params p = params;
        // 后台任务的 prompt 一般只有几百 token，没必要按主上下文的大小给
        p.n_ctx = std::min<uint32_t>(params.n_ctx, 2048);
        ctx_aux = llama_init_from_model(model, p);
        if (!ctx_aux) {
            LOGE("辅助 context 创建失败，回落到主 context");
            return nullptr;
        }
        LOGI("辅助 context 就绪: n_ctx=%u", llama_n_ctx(ctx_aux));
        return ctx_aux;
    }
};

/**
 * 一次生成的取消令牌。
 *
 * 早先用「每个 Session 一个 stop 位」，但聊天、记忆抽取、画像分析可能同时调本机模型，
 * 一次取消会误伤另一条正在跑的生成。所以改成每次调用自己带一个令牌。
 */
struct CancelToken {
    std::atomic<bool> stop{false};
};

/**
 * llama_context 不是线程安全的：两条线程同时 decode 会把 ggml 直接 abort 掉
 * （表现就是 SIGABRT + tombstone 里停在 llama_context::decode）。
 * 用一个全局锁把生成串起来——排队总比闪退强。
 */
std::mutex g_generate_mutex;

/**
 * 当前正在生成的那一次调用。
 *
 * 用它实现「聊天优先」：用户在后台任务（记忆抽取 / 画像分析）还在跑的时候发消息，
 * 不该傻等 10 秒。聊天请求一进来就把后台那次叫停——后台任务本来就是尽力而为，
 * 下一轮还会重跑，但用户等不起。
 */
CancelToken * g_active_token = nullptr;
int g_active_lane = 0;

/**
 * 作用域内标记「谁在跑」。所有提前 return 都会走到析构，不会留下悬空令牌。
 */
struct ActiveGuard {
    ActiveGuard(CancelToken * token, int lane) {
        g_active_token = token;
        g_active_lane = lane;
    }
    ~ActiveGuard() {
        g_active_token = nullptr;
        g_active_lane = -1;
    }
};

std::once_flag g_backend_once;

/**
 * 把 llama.cpp / ggml 的日志转进 logcat。
 *
 * 默认它写 stderr，在 Android 上等于扔进黑洞——真出问题（比如 ggml_abort）时
 * 连原因都看不到，只剩一个 SIGABRT 的 tombstone。
 */
void log_to_logcat(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    int prio = ANDROID_LOG_DEFAULT;
    switch (level) {
        case GGML_LOG_LEVEL_DEBUG: prio = ANDROID_LOG_DEBUG; break;
        case GGML_LOG_LEVEL_INFO:  prio = ANDROID_LOG_INFO;  break;
        case GGML_LOG_LEVEL_WARN:  prio = ANDROID_LOG_WARN;  break;
        case GGML_LOG_LEVEL_ERROR: prio = ANDROID_LOG_ERROR; break;
        default:                   prio = ANDROID_LOG_INFO;  break;
    }
    __android_log_write(prio, "llama", text);
}

void init_backend() {
    llama_backend_init();
    llama_log_set(log_to_logcat, nullptr);
}

/**
 * 返回 s 里「完整 UTF-8」前缀的长度。
 *
 * 一个汉字在 BPE 里常被切成两个 token，逐个 token 转字符串会得到半个字符。
 * 所以这里只吐出完整的那一截，剩下的字节留在缓冲区等下一个 token 补上。
 */
size_t utf8_complete_prefix(const std::string & s) {
    size_t i = 0;
    const size_t n = s.size();
    while (i < n) {
        const unsigned char c = (unsigned char) s[i];
        size_t need;
        if (c < 0x80) need = 1;
        else if ((c >> 5) == 0x06) need = 2;
        else if ((c >> 4) == 0x0E) need = 3;
        else if ((c >> 3) == 0x1E) need = 4;
        else return i;               // 非法首字节，直接截断
        if (i + need > n) return i;  // 不完整，等下一次
        i += need;
    }
    return n;
}

void free_session(Session * s) {
    if (!s) return;
    if (s->ctx) llama_free(s->ctx);
    if (s->ctx_aux) llama_free(s->ctx_aux);
    if (s->model) llama_model_free(s->model);
    delete s;
}

bool decode_tokens(llama_context * ctx, llama_batch_ext * batch, const std::vector<llama_token> & toks,
                   int n_batch, llama_pos & pos) {
    const int n = (int) toks.size();
    for (int i = 0; i < n; i += n_batch) {
        const int m = std::min(n_batch, n - i);
        llama_batch_ext_clear(batch);
        for (int j = 0; j < m; ++j) {
            const int idx = llama_batch_ext_add_token(batch, 0, toks[i + j]);
            if (idx < 0) return false;
            const llama_pos p = pos + j;
            llama_batch_ext_set_pos(batch, idx, &p);
            // 只有最后一个 token 需要 logits：前面都是给 KV cache 铺垫
            if (i + j == n - 1) llama_batch_ext_set_output_logits(batch, idx, true);
        }
        if (llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) return false;
        pos += m;
    }
    return true;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeSystemInfo(JNIEnv * env, jobject) {
    std::call_once(g_backend_once, init_backend);
    char buf[256];
    snprintf(buf, sizeof(buf), "llama.cpp android %s", llama_print_system_info());
    return env->NewStringUTF(buf);
}

/** 加载模型，返回句柄（0 表示失败）。同一时刻只该有一个句柄存在——模型动辄几百 MB。 */
JNIEXPORT jlong JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeLoadModel(
        JNIEnv * env, jobject, jstring jpath, jint n_ctx, jint n_threads, jint n_threads_batch) {
    std::call_once(g_backend_once, init_backend);

    const char * path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return 0;
    std::string model_path(path);
    env->ReleaseStringUTFChars(jpath, path);

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;  // 手机上没有可用的 GPU offload 后端

    llama_model * model = llama_model_load_from_file(model_path.c_str(), mparams);
    if (!model) {
        LOGE("加载模型失败: %s", model_path.c_str());
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t) (n_ctx > 0 ? n_ctx : 2048);
    // 两种负载的最优线程数不一样：
    //  - 逐 token 生成是延迟敏感的，线程多了反而抢 L2、调度开销变大 → 用大核数
    //  - 预填充是吞吐型的，大小核一起上更划算 → 用全部核心
    cparams.n_threads = n_threads > 0 ? n_threads : 4;
    cparams.n_threads_batch = n_threads_batch > 0 ? n_threads_batch : cparams.n_threads;
    cparams.n_batch = 512;
    // KV cache 精度按上下文大小二选一：
    //  - 2k 以内用 f16：ARM CPU 上少一层反量化，实测比 q8_0 快，多占的内存也就 ~110MB
    //  - 更大上下文（1.7B / 4k）才退回 q8_0，4k f16 要 450MB，中端机会被系统杀
    const bool kv_f16 = cparams.n_ctx <= 2048;
    cparams.type_k = kv_f16 ? GGML_TYPE_F16 : GGML_TYPE_Q8_0;
    cparams.type_v = kv_f16 ? GGML_TYPE_F16 : GGML_TYPE_Q8_0;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("创建 context 失败");
        llama_model_free(model);
        return 0;
    }

    auto * s = new Session();
    s->model = model;
    s->ctx = ctx;
    s->vocab = llama_model_get_vocab(model);
    s->params = cparams;

    LOGI("模型就绪: n_ctx=%u threads=%d batch_threads=%d n_batch=%d",
         llama_n_ctx(ctx), cparams.n_threads, cparams.n_threads_batch, cparams.n_batch);
    // 把 ggml 看到的 CPU 能力打出来：有没有 dotprod / i8mm / sve 直接决定量化矩阵乘的速度，
    // 排查「为什么这台机器特别慢」时这是第一条要看的信息。
    LOGI("CPU: %s", llama_print_system_info());
    return (jlong) (intptr_t) s;
}

JNIEXPORT void JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeFreeModel(JNIEnv *, jobject, jlong handle) {
    free_session(reinterpret_cast<Session *>((intptr_t) handle));
}

/** 新建一个取消令牌（0 表示失败）。用完必须 nativeFreeCancelToken。 */
JNIEXPORT jlong JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeNewCancelToken(JNIEnv *, jobject) {
    return (jlong) (intptr_t) new CancelToken();
}

/** 置取消位。只影响持有这个令牌的那一次生成，不会误伤别的线程。 */
JNIEXPORT void JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeCancelToken(JNIEnv *, jobject, jlong token) {
    auto * t = reinterpret_cast<CancelToken *>((intptr_t) token);
    if (t) t->stop.store(true);
}

JNIEXPORT void JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeFreeCancelToken(JNIEnv *, jobject, jlong token) {
    delete reinterpret_cast<CancelToken *>((intptr_t) token);
}

JNIEXPORT jint JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeContextSize(JNIEnv *, jobject, jlong handle) {
    auto * s = reinterpret_cast<Session *>((intptr_t) handle);
    return s && s->ctx ? (jint) llama_n_ctx(s->ctx) : 0;
}

/**
 * 生成。每吐出一段完整文本就回调 listener.onToken(String)。
 * 返回生成的 token 数；负数表示出错。
 */
JNIEXPORT jint JNICALL
Java_com_rabbitc_aicompanion_core_local_LlamaBridge_nativeGenerate(
        JNIEnv * env, jobject, jlong handle, jstring jprompt, jint max_tokens, jfloat temperature,
        jfloat top_p, jint top_k, jfloat repeat_penalty, jlong cancel_token, jint lane,
        jobject listener) {
    auto * s = reinterpret_cast<Session *>((intptr_t) handle);
    if (!s || !s->ctx) return -1;
    auto * token = reinterpret_cast<CancelToken *>((intptr_t) cancel_token);

    // 聊天请求优先：后台任务（lane 1）正在跑就直接叫停，别让用户干等
    if (lane == 0) {
        if (g_active_lane == 1 && g_active_token) {
            g_active_token->stop.store(true);
            LOGI("聊天请求到达，抢占正在跑的后台任务");
        }
    }

    // 串行化：llama_context 只允许一条线程碰，否则 ggml 会直接 abort
    std::lock_guard<std::mutex> guard(g_generate_mutex);
    ActiveGuard active(token, lane);

    // lane 0 = 聊天主通道，lane 1 = 后台任务（记忆 / 画像 / 总结）。
    // 分开的关键原因是「前缀复用」：两条流共用一个 context 时，
    // 后台任务一跑就把聊天辛苦攒下的 KV 前缀冲掉，复用率直接归零。
    llama_context * ctx = s->ctx;
    std::vector<llama_token> * cached = &s->cached;
    if (lane == 1) {
        if (llama_context * aux = s->ensure_aux()) {
            ctx = aux;
            cached = &s->cached_aux;
        }
    }

    jclass listener_cls = env->GetObjectClass(listener);
    jmethodID on_token = env->GetMethodID(listener_cls, "onToken", "(Ljava/lang/String;)V");
    if (!on_token) {
        LOGE("listener 缺少 onToken(String)");
        return -2;
    }

    const char * prompt_chars = env->GetStringUTFChars(jprompt, nullptr);
    if (!prompt_chars) return -3;
    std::string prompt(prompt_chars);
    env->ReleaseStringUTFChars(jprompt, prompt_chars);

    const int n_vocab = llama_vocab_n_tokens(s->vocab);
    std::vector<llama_token> toks(prompt.size() + 8);
    int n_tok = llama_tokenize(s->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(),
                               (int32_t) toks.size(), true, true);
    if (n_tok < 0) {
        toks.resize((size_t) (-n_tok));
        n_tok = llama_tokenize(s->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(),
                               (int32_t) toks.size(), true, true);
    }
    if (n_tok <= 0) {
        LOGE("prompt 分词失败: %d", n_tok);
        return -4;
    }
    toks.resize((size_t) n_tok);

    const int ctx_size = (int) llama_n_ctx(ctx);
    if (n_tok >= ctx_size) {
        LOGE("prompt 太长: %d tokens >= n_ctx %d", n_tok, ctx_size);
        return -5;
    }

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, 64, repeat_penalty, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(0));

    // ---------------------------------------------------------------- KV 前缀复用
    //
    // 单聊每轮都把整段上下文重发一遍（system + 完整历史）。如果每次都从零 prefill，
    // 1000+ tokens 就是 20 秒起步。实际上新 prompt 的前缀和上一轮几乎完全一样，
    // 所以这里算最长公共前缀，只把多出来的尾巴喂进去。
    llama_memory_t mem = llama_get_memory(ctx);
    size_t reuse = 0;
    const size_t reuse_limit = std::min(toks.size(), cached->size());
    while (reuse < reuse_limit && toks[reuse] == (*cached)[reuse]) ++reuse;

    // 至少要重算最后一个 token：采样需要它的 logits
    if (reuse >= toks.size()) reuse = toks.size() - 1;

    if (reuse > 0) {
        // 砍掉公共前缀之后的 KV，位置从 reuse 开始到末尾
        if (!llama_memory_seq_rm(mem, 0, (llama_pos) reuse, -1)) {
            llama_memory_clear(mem, true);
            reuse = 0;
        }
    } else {
        llama_memory_clear(mem, true);
    }
    LOGI("lane=%d prefix reuse=%zu / prompt=%zu tok", lane, reuse, toks.size());

    std::vector<llama_token> suffix(toks.begin() + (long) reuse, toks.end());

    llama_batch_ext * batch = llama_batch_ext_init(ctx);
    llama_pos pos = (llama_pos) reuse;
    int generated = 0;
    std::string pending;  // 攒不完整的 UTF-8 尾巴

    // 分段计时：预填充（整段 prompt 过一遍）和逐 token 生成是两种完全不同的开销，
    // 混在一个总耗时里根本看不出该优化哪边。
    const int64_t t_prefill_start = ggml_time_us();
    const bool ok = decode_tokens(ctx, batch, suffix, 512, pos);
    const int64_t t_prefill_us = ggml_time_us() - t_prefill_start;
    int64_t t_decode_us = 0;
    if (!ok) {
        LOGE("prompt 解码失败");
        llama_batch_ext_free(batch);
        llama_sampler_free(smpl);
        return -6;
    }

    cached->assign(toks.begin(), toks.end());

    const int64_t t_decode_start = ggml_time_us();
    while (generated < max_tokens) {
        if (token && token->stop.load()) break;

        const llama_token id = llama_sampler_sample(smpl, ctx, -1);
        if (id == LLAMA_TOKEN_NULL || llama_vocab_is_eog(s->vocab, id)) break;

        char piece[256];
        const int len = llama_token_to_piece(s->vocab, id, piece, sizeof(piece), 0, false);
        if (len > 0) {
            pending.append(piece, (size_t) len);
            const size_t cut = utf8_complete_prefix(pending);
            if (cut > 0) {
                jstring chunk = env->NewStringUTF(pending.substr(0, cut).c_str());
                pending.erase(0, cut);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    break;
                }
                env->CallVoidMethod(listener, on_token, chunk);
                env->DeleteLocalRef(chunk);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    break;
                }
            }
        }

        // 把刚生成的 token 接回上下文，下一步才有 logits
        llama_batch_ext_clear(batch);
        const int idx = llama_batch_ext_add_token(batch, 0, id);
        if (idx < 0) break;
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);
        if (llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) break;
        cached->push_back(id);
        ++pos;
        ++generated;

        if (pos >= ctx_size - 1) break;
    }

    t_decode_us = ggml_time_us() - t_decode_start;

    // 收尾：还剩下的完整部分也吐出去
    if (!pending.empty()) {
        const size_t cut = utf8_complete_prefix(pending);
        jstring chunk = env->NewStringUTF(pending.substr(0, cut).c_str());
        env->CallVoidMethod(listener, on_token, chunk);
        env->DeleteLocalRef(chunk);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }

    LOGI("lane=%d prompt=%d tok (增量 %zu) | prefill=%.2fs (%.1f tok/s) | gen=%d tok | decode=%.2fs (%.1f tok/s)",
         lane,
         n_tok,
         suffix.size(),
         t_prefill_us / 1e6,
         t_prefill_us > 0 ? (double) suffix.size() * 1e6 / (double) t_prefill_us : -1.0,
         generated,
         t_decode_us / 1e6,
         t_decode_us > 0 ? generated * 1e6 / (double) t_decode_us : -1.0);

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    return generated;
}

}  // extern "C"
