package com.rabbitc.aicompanion.core.group

import android.util.Base64
import com.rabbitc.aicompanion.BuildConfig
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.plugin.PluginManager
import java.io.File

/**
 * 群聊引擎的组装入口。
 *
 * - debug 包里允许把服务 baseUrl 填成 `mock://group` 做离线联调（不联网、不花额度），
 *   release 包里永远走真实的 [GroupReplyGenerator]；
 * - [background] = true 是后台离线推进用的窄版：预算压到每人 1 次（一次也就新出 1～3 句），
 *   不会因为 WorkManager 的一轮检查把话题刷爆。
 */
object GroupEngines {

    fun create(
        db: AppDatabase,
        background: Boolean = false,
        pluginManager: PluginManager? = null,
    ): GroupChatEngine {
        // 后台 Worker / debug 试跑 / 页面共用这一个 Application Context：
        // UserPrefs 在 Application.onCreate 里初始化过，JVM 单测里则是 null（此时不注入位置天气）。
        val context = com.rabbitc.aicompanion.core.user.UserPrefs.appContext()
        return GroupChatEngine(
            db = db,
            // 群成员发的公式 / 推导（md 文件）要落盘成附件卡片，用和单聊同一个 filesDir。
            filesDir = context?.filesDir,
            generatorFactory = ::generatorFor,
            limits = if (background) BACKGROUND_LIMITS else GroupLimits(),
            imageResolver = { attachmentIds -> resolveImages(db, attachmentIds) },
            // 「我的信息」里的昵称：群成员叫用户时用。Application 里初始化过，后台推进也读得到
            userNickname = com.rabbitc.aicompanion.core.user.UserPrefs.nickname(),
            // 位置 / 天气和单聊同一口径：直读缓存，不依赖插件的 on_prompt（实测那条路回空）。
            // 后台推进没有 Activity，用 UserPrefs 在 Application.onCreate 里存的 Application Context。
            userLocation = context?.let { com.rabbitc.aicompanion.core.location.LocationRepository.cachedDescription(it) }.orEmpty(),
            weatherContext = context?.let { com.rabbitc.aicompanion.core.weather.WeatherRepository.cachedPrompt(it) }.orEmpty(),
            pluginBridge = pluginManager?.let(::AndroidGroupToolBridge),
        )
    }

    /**
     * 把消息里的 `attachmentIds`（逗号分隔）还原成 data-url，给支持视觉的端点看图。
     *
     * 只带**最近一张**、且限制单张体积：群里一次贴三张 4K 图会直接把 token 打爆，
     * 而且成员要回应的通常就是「这张图」本身。
     */
    private fun resolveImages(db: AppDatabase, attachmentIds: String): List<String> {
        val ids = attachmentIds.split(",").mapNotNull { it.trim().toLongOrNull() }.takeLast(1)
        if (ids.isEmpty()) return emptyList()
        return ids.mapNotNull { id ->
            runCatching {
                val entity = kotlinx.coroutines.runBlocking { db.attachmentDao().getById(id) } ?: return@runCatching null
                val file = File(entity.localPath)
                if (!file.exists() || file.length() > MAX_IMAGE_BYTES) return@runCatching null
                val mime = entity.mimeType.ifBlank { "image/jpeg" }
                "data:$mime;base64," + Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            }.getOrNull()
        }
    }

    /** 单张图上限 2MB（base64 后约 2.7MB），超过就当「看不到」，避免请求被服务端拒绝。 */
    private const val MAX_IMAGE_BYTES = 2L * 1024 * 1024

    private val BACKGROUND_LIMITS = GroupLimits(
        callsPerMember = 1,
        wallClockMs = 45_000,
    )

    private fun generatorFor(endpoint: com.rabbitc.aicompanion.core.ai.AiEndpointConfig): GroupGenerator =
        if (BuildConfig.DEBUG && GroupMockGenerator.isMock(endpoint)) GroupMockGenerator() else GroupReplyGenerator()
}
