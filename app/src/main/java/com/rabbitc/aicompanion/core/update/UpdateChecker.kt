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
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 检查 GitHub 上的发行版，有新版本时提示用户去 GitHub 页面下载安装。
 *
 * 这个应用不上架商店，「装完就定格」是最实际的问题：作者修了 bug、加了角色功能，
 * 拿到 APK 的人不会知道。这里用 GitHub 的 releases 接口补上这一环。
 *
 * 边界（与「本地优先、不统计用户」一致）：
 * - 只发一个 GET，读 `tag_name` 与 `html_url`，不上传任何内容；
 * - 不在应用内下载或安装 APK：由用户自己在 GitHub 发行页下载，避免申请安装未知来源权限；
 * - 自动检查开关打开时，**每个应用进程只检查一次**：三个根页切换会重建 MainActivity，
 *   不能每次进信息页都弹窗；只有系统把进程杀掉后重新打开应用，才会再查一次并提醒。
 *   弹窗可「去 GitHub 下载」「跳过此版本」「关闭」：跳过只屏蔽这一个版本（出更高版本会再提醒），
 *   关闭只关掉本次弹窗；关掉开关则启动时不检查，关于页不另设手动检查入口。
 */
object UpdateChecker {

    const val REPO = "rabbitc999/AiCompanion"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 发行版没有 `html_url` 时退回到页面。 */
    const val PAGE = "https://github.com/$REPO/releases/latest"

    private const val PREFS = "update_check"
    private const val KEY_LAST_AT = "last_check_at"
    /** 用户主动跳过的版本串；仅屏蔽这一版，出现更高版本仍会提醒。 */
    private const val KEY_SKIPPED_VERSION = "skipped_version"
    const val KEY_ENABLED = "enabled"

    /**
     * 本进程是否已经做过启动检查。
     *
     * 底部导航切根页是「启动新 Activity + finish 旧的」，MainActivity 会被反复创建；
     * 这个标记随进程存活，系统杀掉进程后自然复位，正好对应「杀了程序再打开才重新查」。
     * 不落盘，避免把「只查一次」误做成「装过一次永久不再查」。
     */
    private val checkedInProcess = AtomicBoolean(false)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }

    sealed class Result {
        /** 有更新；[pageUrl] 是 GitHub 发行页地址，由用户自行下载安装。 */
        data class Newer(
            val version: String,
            val pageUrl: String,
        ) : Result()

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

    /** 阻塞调用，务必在工作线程执行（[checkOnLaunch] 已切到 IO）。 */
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
     * 解析 GitHub latest release 的 JSON。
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
        return if (isNewer(tag, local)) Result.Newer(tag, page) else Result.Latest(local)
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
     * 本次进程创建时是否该发起更新检查；纯函数便于单测钉死「一进程只查一次」。
     *
     * @param alreadyCheckedInProcess 本进程之前是否已经查过
     * @param enabled 自动检查开关是否打开
     */
    internal fun shouldCheckOnProcessStart(
        alreadyCheckedInProcess: Boolean,
        enabled: Boolean,
    ): Boolean = enabled && !alreadyCheckedInProcess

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
     * 自动检查开关打开时，每个进程只查一次；发现新版本且不是用户跳过的那一版就弹窗。
     *
     * 标记在发请求前就占住：底部导航切回信息页会重建 MainActivity，二次调用直接早退，
     * 不会反复请求、更不会反复弹窗；系统杀掉进程后标记复位，再打开才会重新检查。
     * 弹窗三个选择：去 GitHub 下载、跳过此版本（记住版本号）、关闭（只关本次弹窗）。
     * 必须在主线程调用（内部自己开协程，不阻塞启动）。
     */
    fun checkOnLaunch(context: Context) {
        if (!shouldCheckOnProcessStart(checkedInProcess.get(), isEnabled(context))) return
        if (!checkedInProcess.compareAndSet(false, true)) return
        markChecked(context)
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val result = check(app)
            if (result !is Result.Newer) return@launch
            if (!shouldPromptOnLaunch(isEnabled(app), skippedVersion(app), result.version)) return@launch
            withContext(Dispatchers.Main) { showDialog(context, result) }
        }
    }

    // ==================== 提示 ====================

    /**
     * 显示新版本弹窗：去 GitHub 下载 / 跳过此版本 / 关闭。
     *
     * 「跳过此版本」只记住这一版，下次发布更高版本仍会提醒；「关闭」不改任何偏好，
     * 进程被系统杀掉后重新打开仍会提醒。点「去 GitHub 下载」用浏览器打开发行页，
     * 由用户自行下载安装，应用内不再下载 APK。
     *
     * @param context 上下文
     * @param info 新版本信息
     */
    fun showDialog(context: Context, info: Result.Newer) {
        if (context is Activity && (context.isFinishing || context.isDestroyed)) return
        runCatching {
            MaterialAlertDialogBuilder(context, R.style.Theme_Companion_Dialog)
                .setTitle("有新版本 ${info.version}")
                .setMessage(
                    "现在装的是 ${localVersion(context)}。\n\n" +
                        "前往 GitHub 发行页下载 APK 安装；装的时候系统会问一次「允许安装未知来源的应用」。",
                )
                .setPositiveButton("去 GitHub 下载") { _, _ -> open(context, info.pageUrl) }
                .setNeutralButton("跳过此版本") { _, _ -> skipVersion(context, info.version) }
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
