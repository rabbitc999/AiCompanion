package com.rabbitc.aicompanion.core.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.rabbitc.aicompanion.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 检查 GitHub 上的发行版，有新版本时在应用内下载 APK 并拉起安装。
 *
 * 这个应用不上架商店，「装完就定格」是最实际的问题：作者修了 bug、加了角色功能，
 * 拿到 APK 的人不会知道。这里用 GitHub 的 releases 接口补上这一环。
 *
 * 边界（与「本地优先、不统计用户」一致）：
 * - 只发一个 GET，读 `tag_name` 与 `.apk` 资产地址，不上传任何内容；
 * - 没有自建服务器，检查直达 api.github.com；安装包下载走 GitHub 资产直链，
 *   落在应用私有 `filesDir/updates/`，通过 FileProvider 临时授权给系统安装器；
 * - 自动检查开关打开时，**每次启动**都会静默检查并在有新版本时提醒；
 *   弹窗可「下载并安装」「跳过此版本」「关闭」：跳过只屏蔽这一个版本（出更高版本会再提醒），
 *   关闭只关掉本次弹窗，下次启动仍会提醒；关掉开关则启动时不检查，关于页不另设手动检查入口。
 */
object UpdateChecker {

    const val REPO = "rabbitc999/AiCompanion"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 发行版没有挂 `.apk` 资产时退回到页面。 */
    const val PAGE = "https://github.com/$REPO/releases/latest"

    /** 下载包落在应用私有目录；FileProvider 在 `file_paths.xml` 里只开放这一条。 */
    private const val UPDATE_DIR = "updates"

    private const val PREFS = "update_check"
    private const val KEY_LAST_AT = "last_check_at"
    /** 用户主动跳过的版本串；仅屏蔽这一版，出现更高版本仍会提醒。 */
    private const val KEY_SKIPPED_VERSION = "skipped_version"
    const val KEY_ENABLED = "enabled"

    /** 防止连续点两次「下载并安装」重复拉包。 */
    private val downloading = AtomicBoolean(false)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    sealed class Result {
        /**
         * 有更新；[apkUrl] 为空表示发行版只挂了页面，没有直链安装包。
         * [sha256] 来自 GitHub 资产 `digest`，下载后据此校验完整性；为空则只验 APK 魔数。
         */
        data class Newer(
            val version: String,
            val pageUrl: String,
            val apkUrl: String?,
            val sha256: String? = null,
        ) : Result()

        data class Latest(val version: String) : Result()

        /** 仓库还没有发布过 release。 */
        data object NoRelease : Result()

        data class Failed(val reason: String) : Result()
    }

    /** 发行版 APK 资产的直链与可选校验和。 */
    internal data class ApkAsset(val url: String, val sha256: String?)

    // ==================== 版本比较 ====================

    /** "v1.0.0" / "1.0.0" → [1, 0, 0]：只取数字段，前缀 v 与别的后缀自然被忽略。 */
    private fun versionParts(raw: String?): List<Int> =
        Regex("""\d+""").findAll(raw.orEmpty())
            .map { it.value.toIntOrNull() ?: 0 }
            .toList()

    /** 远端版本是否比本机新；任一侧解析不出数字时一律当作「不新」，避免误报。 */
    fun isNewer(remote: String?, local: String?): Boolean {
        val r = versionParts(remote)
        val l = versionParts(local)
        if (r.isEmpty()) return false
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /**
     * 本地版本。
     * @param context 上下文
     */
    fun localVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.0" }

    // ==================== 请求 ====================

    /** 阻塞调用，务必在工作线程执行（[checkOnLaunch] 与设置页都已切到 IO）。 */
    suspend fun check(context: Context): Result = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AiCompanion-UpdateChecker")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> Result.NoRelease
                    !response.isSuccessful -> Result.Failed("HTTP ${response.code}")
                    else -> parse(response.body?.string().orEmpty(), context)
                }
            }
        } catch (error: Exception) {
            Result.Failed(error.javaClass.simpleName)
        }
    }

    /**
     * 解析。
     * @param body 输入参数 body
     * @param context 上下文
     */
    private fun parse(body: String, context: Context): Result {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return Result.Failed("返回不是 JSON")
        val tag = root.string("tag_name").orEmpty().trim()
        if (tag.isEmpty()) return Result.Failed("发行版没有版本号")
        val page = root.string("html_url")?.takeIf { it.isNotBlank() } ?: PAGE
        val local = localVersion(context)
        return if (isNewer(tag, local)) {
            val apk = pickApkAsset(root)
            Result.Newer(tag, page, apk?.url, apk?.sha256)
        } else {
            Result.Latest(local)
        }
    }

    /** 取资产里的第一个 `.apk` 直链；没有就返回 null，让调用方退回页面地址。 */
    internal fun pickApk(root: JsonObject): String? = pickApkAsset(root)?.url

    /**
     * 取第一个 `.apk` 资产的直链与 `digest` 里的 SHA-256。
     *
     * GitHub release 资产对象的 `digest` 形如 `sha256:<64 位十六进制>`；
     * 老发布或手工上传可能没有这个字段，此时 [ApkAsset.sha256] 为 null，退化为只验 APK 魔数。
     */
    internal fun pickApkAsset(root: JsonObject): ApkAsset? {
        val assets = runCatching { root["assets"]?.jsonArray }.getOrNull() ?: return null
        assets.forEach { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
            val name = obj.string("name").orEmpty().lowercase()
            if (!name.endsWith(".apk")) return@forEach
            val url = obj.string("browser_download_url")
            if (url.isNullOrBlank()) return@forEach
            val digest = obj.string("digest")?.trim().orEmpty()
            val sha256 = digest.takeIf { it.startsWith("sha256:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()?.takeIf { it.length == 64 }
            return ApkAsset(url, sha256)
        }
        return null
    }

    /**
     * string。
     * @param key 键名
     */
    private fun JsonObject.string(key: String): String? =
        runCatching { (this[key] as? JsonPrimitive)?.contentOrNull }.getOrNull()

    // ==================== 开关与跳过版本 ====================

    /**
     * 读取偏好设置。
     * @param context 上下文
     */
    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 是否启用。
     * @param context 上下文
     */
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    /**
     * 设置启用状态。
     * @param context 上下文
     * @param enabled 是否启用
     */
    fun setEnabled(context: Context, enabled: Boolean) = prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }

    /**
     * 读取上次检查时间。
     * @param context 上下文
     */
    fun lastCheckedAt(context: Context): Long = prefs(context).getLong(KEY_LAST_AT, 0L)

    /**
     * 标记已检查。
     * @param context 上下文
     */
    fun markChecked(context: Context) = prefs(context).edit { putLong(KEY_LAST_AT, System.currentTimeMillis()) }

    /**
     * 启动时是否该对远端版本弹提醒；纯函数便于单测钉死「跳过只屏蔽同版本」。
     *
     * @param enabled 自动检查开关是否打开
     * @param skippedVersion 用户已跳过的版本串（可为 null）
     * @param remoteVersion GitHub 最新发行版标签
     */
    internal fun shouldPromptOnLaunch(
        enabled: Boolean,
        skippedVersion: String?,
        remoteVersion: String,
    ): Boolean = enabled && skippedVersion?.trim() != remoteVersion.trim()

    /** 读取用户跳过的版本串。 */
    private fun skippedVersion(context: Context): String? =
        prefs(context).getString(KEY_SKIPPED_VERSION, null)

    /** 记住用户选择跳过的版本；下次发布更高版本时 [shouldPromptOnLaunch] 会重新放行。 */
    private fun skipVersion(context: Context, version: String) =
        prefs(context).edit { putString(KEY_SKIPPED_VERSION, version) }

    // ==================== 启动时静默检查 ====================

    /**
     * 自动检查开关打开时每次启动都查一次，发现新版本且不是用户跳过的那一版就弹窗。
     *
     * 弹窗三个选择：下载并安装、跳过此版本（记住版本号）、关闭（只关本次，下次启动照常提醒）。
     * 必须在主线程调用（内部自己开协程，不阻塞启动）。
     */
    fun checkOnLaunch(context: Context) {
        if (!isEnabled(context)) return
        markChecked(context)
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val result = check(app)
            if (result !is Result.Newer) return@launch
            if (!shouldPromptOnLaunch(isEnabled(app), skippedVersion(app), result.version)) return@launch
            withContext(Dispatchers.Main) { showDialog(context, result) }
        }
    }

    // ==================== 应用内下载与安装 ====================

    /** 当前是否正在下载 APK；设置页据此避免重复触发。 */
    fun isDownloading(): Boolean = downloading.get()

    /**
     * 下载新版本 APK 并拉起系统安装。
     *
     * 已下过的同版本包直接复用（用户可能刚去开了「允许安装未知来源」又回来），
     * 所以点第二次不会重新下载。下载失败只弹 Toast，不打断当前会话。
     *
     * @param context 上下文（Activity 或应用上下文）
     * @param info 新版本信息
     * @param onProgress 状态文案回调，用于设置页显示进度
     */
    fun downloadAndInstall(
        context: Context,
        info: Result.Newer,
        onProgress: (String) -> Unit = {},
    ) {
        val url = info.apkUrl
        if (url.isNullOrBlank()) {
            open(context, info.pageUrl)
            return
        }
        if (!downloading.compareAndSet(false, true)) return
        val app = context.applicationContext
        val target = File(app.filesDir, "$UPDATE_DIR/AiCompanion-${info.version}.apk")
        if (cachedApkValid(target, info.sha256)) {
            downloading.set(false)
            onProgress("已下载，正在安装…")
            installApk(context, target)
            return
        }
        val mainHandler = Handler(Looper.getMainLooper())
        CoroutineScope(Dispatchers.IO).launch {
            val outcome = ApkDownloader.download(url, target, info.sha256) { percent ->
                // 下载器回调在 IO 线程；设置页要改 TextView，切回主线程再回调
                mainHandler.post { onProgress("正在下载新版本… $percent%") }
            }
            downloading.set(false)
            withContext(Dispatchers.Main) {
                when (outcome) {
                    is ApkDownloader.Outcome.Ok -> {
                        onProgress("下载完成，正在安装…")
                        installApk(context, outcome.file)
                    }
                    is ApkDownloader.Outcome.Failed -> {
                        onProgress("下载失败：${outcome.reason}")
                        Toast.makeText(context, "下载失败：${outcome.reason}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    /** 复用本地包前同样要验魔数与 SHA-256，避免装到半截或损坏的旧文件。 */
    private fun cachedApkValid(file: File, expectedSha256: String?): Boolean {
        if (!file.exists() || !ApkDownloader.isApk(file)) return false
        if (expectedSha256.isNullOrBlank()) return true
        return ApkDownloader.sha256(file).equals(expectedSha256.trim(), ignoreCase = true)
    }

    /**
     * 通过 FileProvider 把私有 APK 交给系统安装器。
     *
     * Android 8+ 需要 `REQUEST_INSTALL_PACKAGES` 且用户允许「安装未知来源」；
     * 没开时直接引导到系统设置页，不把失败包装成「下载失败」。
     *
     * @param context 上下文
     * @param apk 已校验过的本地 APK
     */
    private fun installApk(context: Context, apk: File) {
        if (!apk.exists() || !ApkDownloader.isApk(apk)) {
            Toast.makeText(context, "安装包无效，请重新下载", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (context is Activity && !context.packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(context, R.style.Theme_Companion_Dialog)
                .setTitle("需要允许安装应用")
                .setMessage("系统要求先允许本应用安装 APK。开启后再点「下载并安装」，已下载的包会直接用来安装。")
                .setPositiveButton("去设置") { _, _ ->
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }.onFailure {
                        Toast.makeText(context, "打不开安装权限设置", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("以后再说", null)
                .show()
            return
        }
        try {
            context.startActivity(intent)
        } catch (error: Exception) {
            Toast.makeText(context, "无法打开安装器", Toast.LENGTH_SHORT).show()
        }
    }

    // ==================== 提示 ====================

    /**
     * 显示新版本弹窗：下载并安装 / 跳过此版本 / 关闭。
     *
     * 「跳过此版本」只记住这一版，下次发布更高版本仍会提醒；「关闭」不改任何偏好，
     * 自动检查开着时下次启动照样提醒。有 APK 直链时应用内下载并安装，否则退回浏览器。
     *
     * @param context 上下文
     * @param info 新版本信息
     * @param onProgress 下载状态文案回调（设置页可显示进度）
     */
    fun showDialog(
        context: Context,
        info: Result.Newer,
        onProgress: (String) -> Unit = {},
    ) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return
        runCatching {
            MaterialAlertDialogBuilder(context, R.style.Theme_Companion_Dialog)
                .setTitle("有新版本 ${info.version}")
                .setMessage(
                    "现在装的是 ${localVersion(context)}。\n\n" +
                        "将直接在应用内下载 APK" +
                        (if (info.sha256.isNullOrBlank()) "" else "并校验 SHA256") +
                        "后安装；装的时候系统会问一次「允许安装未知来源的应用」。",
                )
                .setPositiveButton(if (info.apkUrl.isNullOrBlank()) "去浏览器下载" else "下载并安装") { _, _ ->
                    if (info.apkUrl.isNullOrBlank()) open(context, info.pageUrl)
                    else downloadAndInstall(context, info, onProgress)
                }
                .setNeutralButton("跳过此版本") { _, _ ->
                    skipVersion(context, info.version)
                }
                .setNegativeButton("关闭", null)
                .show()
        }
    }

    /**
     * 打开链接。
     * @param context 上下文
     * @param url 请求地址
     */
    fun open(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: Exception) {
            Toast.makeText(context, "没有能打开链接的应用", Toast.LENGTH_SHORT).show()
        }
    }
}
