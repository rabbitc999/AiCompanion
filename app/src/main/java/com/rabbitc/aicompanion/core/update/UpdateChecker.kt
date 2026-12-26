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

    /** GitHub 仓库路径；仓库改名时同步这里的 REPO 与 API / PAGE。 */
    const val REPO = "rabbitc999/AiCompanion"

    /** GitHub latest release 接口，只读元信息，不上传任何内容。 */
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 发行版没有 `html_url` 时退回到页面。 */
    const val PAGE = "https://github.com/$REPO/releases/latest"

    /** 偏好文件名；与「一进程只查一次」的进程标记分开，前者落盘、后者随进程消亡。 */
    private const val PREFS = "update_check"

    /** 上次检查时间戳的键，仅用于诊断。 */
    private const val KEY_LAST_AT = "last_check_at"

    /** 用户主动跳过的版本串；仅屏蔽这一版，出现更高版本仍会提醒。 */
    private const val KEY_SKIPPED_VERSION = "skipped_version"

    /** 关于页「自动更新」开关的键；默认打开。 */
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

    /** 检查结果的四种终态；所有异常都在内部收敛成 [Failed]，调用方不用 try。 */
    sealed class Result {
        /**
         * 有更新；[pageUrl] 是 GitHub 发行页地址，由用户自行下载安装。
         * @param version 远端发行版标签（`tag_name`）
         * @param pageUrl 发行页地址，缺失时回落 [PAGE]
         */
        data class Newer(
            val version: String,
            val pageUrl: String,
        ) : Result()

        /** 远端与本机版本相同或更旧；[version] 是本机版本串，用于弹窗显示当前版本。 */
        data class Latest(val version: String) : Result()

        /** 仓库还没有发布过 release（HTTP 404），不视为错误，也不提醒。 */
        data object NoRelease : Result()

        /** 网络异常、非 JSON 响应或字段缺失；[reason] 是简短诊断串，不直接展示给用户。 */
        data class Failed(val reason: String) : Result()
    }

    // ---- 版本比较：只认数字段，解析不出就当「不新」，避免改 tag 格式后误报 ----

    /**
     * 拆出版本串里的数字段：`"v1.0.0"` / `"1.0.0"` → `[1, 0, 0]`。
     *
     * 前缀 `v` 与 `-beta` 等后缀自然被忽略，这样 tag 写 `v1.9.6` 或 `1.9.6` 都能比；
     * 非数字段按 0 处理，避免个别段解析失败让整个比较抛异常。
     *
     * @param raw 原始版本串（可为 null）
     * @return 数字段列表；没有数字时为空列表
     */
    private fun versionParts(raw: String?): List<Int> =
        Regex("""\d+""").findAll(raw.orEmpty())
            .map { it.value.toIntOrNull() ?: 0 }
            .toList()

    /**
     * 远端版本是否比本机新；逐段按数值比较，段数不等时缺段补 0。
     *
     * 任一侧解析不出数字时一律当作「不新」：宁可少提醒一次，也不要因为 tag 命名变化
     * （如改成日期或代号）反复弹窗打扰用户。
     *
     * @param remote 远端 `tag_name`
     * @param local 本机 `versionName`
     * @return 远端确实更新时返回 true
     */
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
     * 读取本机版本名，供弹窗显示「现在装的是…」与版本比较。
     *
     * 取不到时兜底 `"1.0.0"`：调试包或异常安装源不该让检查流程直接失败。
     *
     * @param context 上下文
     * @return 本机 `versionName`，至少返回一个可比较的版本串
     */
    fun localVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "1.0.0" }

    // ---- 请求：只发一个 GET，读 tag_name 与 html_url，不上传任何数据 ----

    /**
     * 请求 GitHub latest release 并解析；内部已切到 IO 线程。
     *
     * 超时设 6 秒：更新检查在启动时静默跑，不能因为网络慢拖住首页；
     * 404 归为 [Result.NoRelease]，其它错误统一收敛成 [Result.Failed]，绝不抛给调用方。
     *
     * @param context 上下文（内部只取 applicationContext）
     * @return 检查结果，见 [Result]
     */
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
     *
     * 只取 `tag_name` 与 `html_url` 两个字段：不解析 `.apk` 资产，因为应用内不下载安装包。
     * `html_url` 缺失时回落 [PAGE]，保证弹窗始终有可去的发行页；字段类型异常一律当作
     * [Result.Failed]，不让接口变更把启动流程带崩。
     *
     * @param body GitHub releases 接口返回的原始 JSON 文本
     * @param context 上下文，用于取本机版本做比较
     * @return 版本比较或解析结果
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
     * 安全读取 JSON 对象的字符串字段；类型不符或键不存在时返回 null。
     *
     * 用 [runCatching] 包一层，是为了让单个字段异常止于该字段，而不是把整个响应判为失败。
     *
     * @param key 字段名
     * @return 字符串值，或 null
     */
    private fun JsonObject.string(key: String): String? =
        runCatching { (this[key] as? JsonPrimitive)?.contentOrNull }.getOrNull()

    // ---- 开关与跳过版本：偏好落盘，进程级一次性标记不落盘 ----

    /**
     * 读取更新检查的偏好文件，始终取 applicationContext 避免持有 Activity。
     * @param context 上下文
     * @return 私有 SharedPreferences
     */
    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 自动更新开关是否打开；默认打开，用户可在关于页关闭。
     * @param context 上下文
     * @return 打开时启动检查才生效
     */
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    /**
     * 保存自动更新开关，由关于页的 `updateAutoSwitch` 调用，改完下次启动生效。
     * @param context 上下文
     * @param enabled 是否启用
     */
    fun setEnabled(context: Context, enabled: Boolean) = prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }

    /**
     * 读取上次检查时间戳（仅诊断用）；「一进程只查一次」不依赖它，不受系统时间回拨影响。
     * @param context 上下文
     * @return 毫秒时间戳，从未检查过时为 0
     */
    fun lastCheckedAt(context: Context): Long = prefs(context).getLong(KEY_LAST_AT, 0L)

    /**
     * 记录一次检查发生的时间，便于排查「为什么没提醒」。
     * @param context 上下文
     */
    fun markChecked(context: Context) = prefs(context).edit { putLong(KEY_LAST_AT, System.currentTimeMillis()) }

    /**
     * 本次进程创建时是否该发起更新检查；纯函数便于单测钉死「一进程只查一次」。
     *
     * 开关关闭时不消费进程标记，用户在同进程主动打开开关后仍有机会检查一次。
     *
     * @param alreadyCheckedInProcess 本进程之前是否已经查过
     * @param enabled 自动检查开关是否打开
     * @return 开关打开且本进程尚未查过时返回 true
     */
    internal fun shouldCheckOnProcessStart(
        alreadyCheckedInProcess: Boolean,
        enabled: Boolean,
    ): Boolean = enabled && !alreadyCheckedInProcess

    /**
     * 启动时是否该对远端版本弹提醒；纯函数便于单测钉死「跳过只屏蔽同版本」。
     *
     * 比对时两端 `trim()`，忽略 tag 首尾空白；「关闭」弹窗不写这个键，所以只关本次。
     *
     * @param enabled 自动检查开关是否打开
     * @param skippedVersion 用户已跳过的版本串（可为 null）
     * @param remoteVersion GitHub 最新发行版标签
     * @return 开关打开且远端版本未被跳过时返回 true
     */
    internal fun shouldPromptOnLaunch(
        enabled: Boolean,
        skippedVersion: String?,
        remoteVersion: String,
    ): Boolean = enabled && skippedVersion?.trim() != remoteVersion.trim()

    /**
     * 读取用户跳过的版本串。
     * @param context 上下文
     * @return 已跳过的版本标签，未跳过时为 null
     */
    private fun skippedVersion(context: Context): String? =
        prefs(context).getString(KEY_SKIPPED_VERSION, null)

    /**
     * 记住用户选择跳过的版本；下次发布更高版本时 [shouldPromptOnLaunch] 会重新放行。
     * 只存版本串不存布尔值，避免「跳过一次」变成「永久不提醒」。
     *
     * @param context 上下文
     * @param version 要屏蔽的发行版标签
     */
    private fun skipVersion(context: Context, version: String) =
        prefs(context).edit { putString(KEY_SKIPPED_VERSION, version) }

    // ---- 启动时静默检查：一进程只查一次，切根页不重复弹窗 ----

    /**
     * 自动检查开关打开时，每个进程只查一次；发现新版本且不是用户跳过的那一版就弹窗。
     *
     * 标记在发请求前就用 CAS 占住：底部导航切回信息页会重建 MainActivity，二次调用直接早退，
     * 不会反复请求、更不会反复弹窗；系统杀掉进程后标记复位，再打开才会重新检查。
     * 弹窗三个选择：去 GitHub 下载、跳过此版本（记住版本号）、关闭（只关本次弹窗）。
     * 必须在主线程调用（内部自己开协程，不阻塞启动）。
     *
     * @param context 上下文；弹窗必须用 Activity，传 Application 会没有窗口 token
     */
    fun checkOnLaunch(context: Context) {
        // 先占住进程标记再发请求：慢网络下并发重建页面也不会重复请求
        if (!shouldCheckOnProcessStart(checkedInProcess.get(), isEnabled(context))) return
        if (!checkedInProcess.compareAndSet(false, true)) return
        markChecked(context)
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val result = check(app)
            if (result !is Result.Newer) return@launch
            // 弹窗前再复核一次开关与跳过版本，避免请求期间用户刚点过「跳过此版本」
            if (!shouldPromptOnLaunch(isEnabled(app), skippedVersion(app), result.version)) return@launch
            withContext(Dispatchers.Main) { showDialog(context, result) }
        }
    }

    // ---- 提示：去 GitHub 发行页下载，不在应用内拉包或申请安装权限 ----

    /**
     * 显示新版本弹窗：去 GitHub 下载 / 跳过此版本 / 关闭。
     *
     * 「跳过此版本」只记住这一版，下次发布更高版本仍会提醒；「关闭」不改任何偏好，
     * 进程被系统杀掉后重新打开仍会提醒。点「去 GitHub 下载」用浏览器打开发行页，
     * 由用户自行下载安装，应用内不再下载 APK。
     * 用 [runCatching] 兜住弹窗异常：后台异步弹窗失败不能影响首页正常使用。
     *
     * @param context 上下文；必须是未结束的 Activity，否则没有窗口 token
     * @param info 新版本信息（版本号与发行页地址）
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
     * 用系统浏览器打开发行页；没有能处理链接的应用时给 Toast 提示，避免点击无反应。
     *
     * @param context 上下文
     * @param url 要打开的 http(s) 链接
     */
    fun open(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: Exception) {
            Toast.makeText(context, "没有能打开链接的应用", Toast.LENGTH_SHORT).show()
        }
    }
}
