package com.rabbitc.aicompanion.core.local

import android.util.Log
import java.io.File

/**
 * 手机 CPU 的核数画像。
 *
 * 为什么要分大小核：逐 token 生成是延迟敏感的，线程开太多反而互相抢 L2、调度开销上升；
 * 预填充是吞吐型的，小核一起上能多榨出 30%~70%。所以两件事用不同线程数。
 *
 * 判断方式：读每个核的 `cpuinfo_max_freq`，和最高频比，达到 85% 以上算大核。
 * 为什么不用 `availableProcessors()/2`：那只是猜，遇到 4+4 的机器永远给 4，
 * 而 8 核的小米/红米实际有 6~8 个能用的核。
 */
object CpuProfile {

    private const val TAG = "CpuProfile"
    private const val MAX_CPU = 16
    private const val BIG_CORE_RATIO = 0.85
    private const val MAX_DECODE_THREADS = 6
    private const val MAX_BATCH_THREADS = 8

    data class Threads(val decode: Int, val batch: Int)

    fun threads(): Threads {
        val freqs = maxFreqs()
        val cores = freqs.size
        if (cores == 0) {
            // 读不到频率（有些机型把 cpufreq 藏了）：退回一半核心，至少别把大核小核全占满
            val half = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)
            return Threads(half, half)
        }
        val peak = freqs.max()
        val big = freqs.count { it >= peak * BIG_CORE_RATIO }
        val decode = big.coerceIn(2, minOf(MAX_DECODE_THREADS, cores))
        // 实测：把 8 个核（4 大 + 4 小）全给预填充反而从 45 tok/s 掉到 18 tok/s。
        // 原因是一批里所有线程要等最慢的那个，小核主频只有大核的 3/4，加上 L2 争抢，
        // 全核并行的收益被吃光。所以预填充也用大核数，不用小核。
        val batch = decode
        Log.i(TAG, "cores=$cores big=$big freqs=$freqs → decode=$decode batch=$batch")
        return Threads(decode, batch)
    }

    private fun maxFreqs(): List<Long> {
        val out = ArrayList<Long>(MAX_CPU)
        for (i in 0 until MAX_CPU) {
            val file = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            val khz = runCatching { file.readText().trim().toLong() }.getOrNull() ?: break
            out.add(khz)
        }
        return out
    }
}
