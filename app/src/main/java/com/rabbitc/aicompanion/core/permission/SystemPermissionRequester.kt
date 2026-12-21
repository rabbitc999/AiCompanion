package com.rabbitc.aicompanion.core.permission

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * 插件执行需要 Android 危险权限时，从这里弹系统权限框并等待结果。
 *
 * 插件跑在 plugin-lua 线程，不能直接碰 Activity；聊天页在 onCreate 时把
 * `ActivityResultLauncher` 通过 [register] 注册进来，工具执行前 [request] 挂起协程，
 * 用户在系统框里选完，Activity 调 [onPermissionResult] 唤醒。
 * 没有 Activity 在前台（后台任务 / Worker）时不弹框，直接返回 false，
 * 由调用方按「无权限」处理，绝不在后台偷偷拉起授权界面。
 */
object SystemPermissionRequester {

    /** manifest 权限 → 需要申请的 Android 权限。当前只有定位是危险权限。 */
    private val PLUGIN_TO_ANDROID = mapOf(
        "location" to Manifest.permission.ACCESS_FINE_LOCATION,
    )

    @Volatile
    private var launcher: ((String) -> Unit)? = null

    /** 权限名 → 等待结果的 Deferred。同一权限并发请求复用一个，避免连弹两个框。 */
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    /** Activity 在 onCreate 注册自己的 launcher；onDestroy 用 [unregister] 注销。 */
    fun register(launch: (String) -> Unit) {
        launcher = launch
    }

    /** 注销监听。 */
    fun unregister() {
        launcher = null
        pending.values.forEach { it.complete(false) }
        pending.clear()
    }

    /** 某条 manifest 权限是否已授予；非 Android 权限（network/secret 等）视为已满足。 */
    fun isGranted(context: Context?, pluginPermission: String): Boolean {
        val androidPermission = PLUGIN_TO_ANDROID[pluginPermission] ?: return true
        if (context == null) return false
        return ContextCompat.checkSelfPermission(context, androidPermission) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * 需要时弹系统框并挂起等待结果；已授予直接 true，没有 Activity 注册则 false。
     */
    suspend fun request(context: Context, pluginPermission: String): Boolean {
        val androidPermission = PLUGIN_TO_ANDROID[pluginPermission] ?: return true
        if (isGranted(context, pluginPermission)) return true
        val l = launcher ?: return false

        val deferred = CompletableDeferred<Boolean>()
        val existing = pending.putIfAbsent(androidPermission, deferred)
        if (existing != null) return existing.await()
        l(androidPermission)
        return deferred.await()
    }

    /** Activity 在系统授权结果回调里调用，唤醒等待中的工具执行。 */
    fun onPermissionResult(androidPermission: String, granted: Boolean) {
        pending.remove(androidPermission)?.complete(granted)
    }

    /** 纯 JVM 可测：manifest 权限是否映射到 Android 危险权限。 */
    fun androidPermissionFor(pluginPermission: String): String? = PLUGIN_TO_ANDROID[pluginPermission]
}
