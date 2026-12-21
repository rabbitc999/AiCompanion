package com.rabbitc.aicompanion.core.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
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
import java.util.concurrent.TimeUnit

/**
 * 检查 GitHub 上的发行版，有新版本时提示去下载。
 *
 * 这个应用不上架商店，「装完就定格」是最实际的问题：作者修了 bug、加了角色功能，
 * 拿到 APK 的人不会知道。这里用 GitHub 的 releases 接口补上这一环。
 *
 * 边界（与「本地优先、不统计用户」一致）：
 * - 只发一个 GET，读 `tag_name` 与 `.apk` 资产地址，不上传任何内容；
 * - 没有自建服务器，请求直达 api.github.com；
 * - 只在开关打开时检查，启动时一天最多一次，同一版本只提示一次。
 */
object UpdateChecker {

    const val REPO = "rabbitc999/AiCompanion"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 发行版没有挂 `.apk` 资产时退回到页面。 */
    const val PAGE = "https://github.com/$REPO/releases/latest"

    private const val PREFS = "update_check"
    private const val KEY_LAST_AT = "last_check_at"
    private const val KEY_PROMPTED = "prompted_version"
    const val KEY_ENABLED = "enabled"

    /** 启动时静默检查的间隔：一天最多一次。 */
    private const val LAUNCH_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    sealed class Result {
        /** 有更新；[apkUrl] 为空表示发行版只挂了页面，没有直链安装包。 */
        data class Newer(val version: String, val pageUrl: String, val apkUrl: String?) : Result()

        data class Latest(val version: String) : Result()

        /** 仓库还没有发布过 release。 */
        data object NoRelease : Result()

        data class Failed(val reason: String) : Result()
    }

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
            Result.Newer(tag, page, pickApk(root))
        } else {
            Result.Latest(local)
        }
    }

    /** 取资产里的第一个 `.apk` 直链；没有就返回 null，让调用方退回页面地址。 */
    internal fun pickApk(root: JsonObject): String? {
        val assets = runCatching { root["assets"]?.jsonArray }.getOrNull() ?: return null
        assets.forEach { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
            val name = obj.string("name").orEmpty().lowercase()
            if (!name.endsWith(".apk")) return@forEach
            val url = obj.string("browser_download_url")
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    /**
     * string。
     * @param key 键名
     */
    private fun JsonObject.string(key: String): String? =
        runCatching { (this[key] as? JsonPrimitive)?.contentOrNull }.getOrNull()

    // ==================== 开关与限频 ====================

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
     * 是否已经提示过。
     * @param context 上下文
     * @param version 输入参数 version
     */
    private fun alreadyPrompted(context: Context, version: String): Boolean =
        prefs(context).getString(KEY_PROMPTED, null) == version

    /**
     * 标记为已提示。
     * @param context 上下文
     * @param version 输入参数 version
     */
    private fun markPrompted(context: Context, version: String) =
        prefs(context).edit { putString(KEY_PROMPTED, version) }

    /**
     * 是否应在启动时检查。
     * @param context 上下文
     */
    private fun shouldCheckOnLaunch(context: Context): Boolean {
        if (!isEnabled(context)) return false
        return System.currentTimeMillis() - lastCheckedAt(context) >= LAUNCH_INTERVAL_MS
    }

    // ==================== 启动时静默检查 ====================

    /**
     * 只在「开关开着 + 距上次检查超过一天 + 有更新 + 该版本没提示过」时才弹窗，
     * 所以正常启动不会有任何打扰，也不会每次启动都请求一次。
     *
     * 必须在主线程调用（内部自己开协程，不阻塞启动）。
     */
    fun checkOnLaunch(context: Context) {
        if (!shouldCheckOnLaunch(context)) return
        markChecked(context)
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val result = check(app)
            if (result !is Result.Newer) return@launch
            if (alreadyPrompted(app, result.version)) return@launch
            markPrompted(app, result.version)
            withContext(Dispatchers.Main) { showDialog(context, result) }
        }
    }

    // ==================== 提示 ====================

    /**
     * 显示弹窗。
     * @param context 上下文
     * @param info 输入参数 info
     */
    fun showDialog(context: Context, info: Result.Newer) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return
        runCatching {
            MaterialAlertDialogBuilder(context, R.style.Theme_Companion_Dialog)
                .setTitle("有新版本 ${info.version}")
                .setMessage(
                    "现在装的是 ${localVersion(context)}。\n\n" +
                        "下载走浏览器，装的时候系统会问一次「允许安装未知来源的应用」。",
                )
                .setPositiveButton("去下载") { _, _ -> open(context, info.apkUrl ?: info.pageUrl) }
                .setNegativeButton("以后再说", null)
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
