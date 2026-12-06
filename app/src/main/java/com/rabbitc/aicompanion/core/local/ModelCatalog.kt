package com.rabbitc.aicompanion.core.local

/**
 * 一个可以下载到手机里的本机模型。
 *
 * [mirrors] 按顺序尝试：先国内（ModelScope，国内可达、速度稳定），失败再走海外（HuggingFace）。
 * 两个源的 **sha256 必须一致**，否则不能当镜像用——校验会直接把文件删掉。
 */
data class LocalModelSpec(
    val id: String,
    val displayName: String,
    /** 落到 `files/models/` 下的文件名，也是推理引擎要喂的路径。 */
    val fileName: String,
    /** 精确字节数。下载完整性和「是否已就位」都靠它判断，不要写近似值。 */
    val sizeBytes: Long,
    val sha256: String,
    val mirrors: List<String>,
    /** 建议的最低内存（GB）。低于这个值只提示，不禁止——用户可能就想试试。 */
    val minRamGb: Int,
    /**
     * 建议的上下文长度（tokens）。
     *
     * KV cache 的显存/内存开销是「每 token 固定一份」：0.6B 每 token 约 112KB（f16、28 层），
     * 4096 就要 450MB+，中低端机直接 OOM。所以小模型给 2048 就够，别照抄云端那套 4096。
     */
    val recommendedContext: Int,
    val note: String,
)

/**
 * 内置模型清单。
 *
 * 只放 Qwen3 的 Q4_K_M：Apache-2.0、可分发、量化后体积与质量平衡得最好。
 * 换模型时同步改 [sizeBytes] / [sha256] / [mirrors] 三处，缺一个下载器就会拒绝落地。
 */
object ModelCatalog {

    const val ID_QWEN3_06 = "qwen3-0.6b"
    const val ID_QWEN3_17 = "qwen3-1.7b"

    private const val MS = "https://modelscope.cn/models/unsloth"
    private const val HF = "https://huggingface.co/unsloth"

    val QWEN3_06 = LocalModelSpec(
        id = ID_QWEN3_06,
        displayName = "Qwen3 0.6B",
        fileName = "Qwen3-0.6B-Q4_K_M.gguf",
        sizeBytes = 396_705_472L,
        sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
        mirrors = listOf(
            "$MS/Qwen3-0.6B-GGUF/resolve/master/Qwen3-0.6B-Q4_K_M.gguf",
            "$HF/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
        ),
        minRamGb = 4,
        recommendedContext = 2048,
        note = "轻量档：几乎任何机型都能跑，适合离线兜底",
    )

    val QWEN3_17 = LocalModelSpec(
        id = ID_QWEN3_17,
        displayName = "Qwen3 1.7B",
        fileName = "Qwen3-1.7B-Q4_K_M.gguf",
        sizeBytes = 1_107_409_472L,
        sha256 = "b139949c5bd74937ad8ed8c8cf3d9ffb1e99c866c823204dc42c0d91fa181897",
        mirrors = listOf(
            "$MS/Qwen3-1.7B-GGUF/resolve/master/Qwen3-1.7B-Q4_K_M.gguf",
            "$HF/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_K_M.gguf",
        ),
        minRamGb = 8,
        recommendedContext = 4096,
        note = "质量档：人设更稳，但要 8GB 内存，发热明显",
    )

    val all = listOf(QWEN3_06, QWEN3_17)

    fun byId(id: String): LocalModelSpec? = all.firstOrNull { it.id == id }
}

/** 人类可读的字节数，给进度和占用提示用。 */
fun humanSize(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> "%.0f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000L -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
