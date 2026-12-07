package com.rabbitc.aicompanion.core.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * 只在前台取一次位置：先用 10 分钟内的缓存，没有再请求单次更新，最多等 8 秒。
 * 不启动后台定位、不申请后台位置权限。
 */
class LocationProvider(context: Context) {

    private val appContext = context.applicationContext

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun current(): Location? {
        if (!hasPermission()) return null
        val manager = appContext.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        ).filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return null

        val last = providers.mapNotNull { p ->
            runCatching { manager.getLastKnownLocation(p) }.getOrNull()
        }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < FRESH_MS) return last

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                var finished = false
                lateinit var listener: LocationListener
                fun finish(location: Location?) {
                    if (finished) return
                    finished = true
                    runCatching { manager.removeUpdates(listener) }
                    handler.removeCallbacksAndMessages(null)
                    if (cont.isActive) cont.resume(location)
                }
                listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) = finish(location)
                    override fun onProviderDisabled(provider: String) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                runCatching {
                    manager.requestLocationUpdates(
                        providers.first(),
                        0L,
                        0f,
                        listener,
                        Looper.getMainLooper(),
                    )
                }.onFailure { finish(null) }
                handler.postDelayed({ finish(null) }, TIMEOUT_MS)
                cont.invokeOnCancellation {
                    if (!finished) {
                        finished = true
                        runCatching { manager.removeUpdates(listener) }
                        handler.removeCallbacksAndMessages(null)
                    }
                }
            }
        }
    }

    private companion object {
        const val FRESH_MS = 10 * 60 * 1000L
        const val TIMEOUT_MS = 8_000L
    }
}
