package com.example.data.repository

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import com.example.data.model.TelemetryData
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.Locale
import java.util.concurrent.TimeUnit

class TelemetryRepository(private val context: Context) {

    fun pollTelemetry(): Flow<TelemetryData> = flow {
        while (true) {
            emit(captureTelemetry())
            delay(1500)
        }
    }

    fun captureTelemetry(): TelemetryData {
        // Battery (never fabricate 100% or 28.0°C when extras are absent)
        val batteryIntent = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else null

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val batteryTemp = if (rawTemp != Int.MIN_VALUE && rawTemp > -500 && rawTemp < 1500) {
            rawTemp / 10.0f
        } else {
            null
        }

        // RAM Memory
        val (usedMb, totalMb, memUsagePct) = try {
            val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (actManager != null) {
                val memInfo = ActivityManager.MemoryInfo()
                actManager.getMemoryInfo(memInfo)
                val total = memInfo.totalMem / (1024L * 1024L)
                val avail = memInfo.availMem / (1024L * 1024L)
                if (total > 0L) {
                    val used = (total - avail).coerceAtLeast(0L)
                    val pct = ((used * 100L) / total).toInt().coerceIn(0, 100)
                    Triple(used, total, pct)
                } else {
                    Triple(null, null, null)
                }
            } else {
                Triple(null, null, null)
            }
        } catch (_: Exception) {
            Triple(null, null, null)
        }

        // Storage
        val (freeGb, totalGb, storagePct) = try {
            val dataDir = Environment.getDataDirectory()
            val statFs = StatFs(dataDir.path)
            val blockSize = statFs.blockSizeLong
            val totalBlocks = statFs.blockCountLong
            val availBlocks = statFs.availableBlocksLong
            val totalBytes = totalBlocks.toDouble() * blockSize.toDouble()
            val freeBytes = availBlocks.toDouble() * blockSize.toDouble()
            val divisor = 1024.0 * 1024.0 * 1024.0
            if (totalBytes > 0.0) {
                val tGb = (totalBytes / divisor).toFloat()
                val fGb = (freeBytes / divisor).toFloat().coerceAtLeast(0f)
                val pct = (((totalBytes - freeBytes) / totalBytes) * 100.0).toInt().coerceIn(0, 100)
                Triple(fGb, tGb, pct)
            } else {
                Triple(null, null, null)
            }
        } catch (_: Exception) {
            Triple(null, null, null)
        }

        // Network (truthful transport labels only)
        val (netStatus, isValidated) = try {
            val connMgr = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNet = connMgr?.activeNetwork
            val caps = if (activeNet != null) connMgr.getNetworkCapabilities(activeNet) else null
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val label = when {
                connMgr == null -> "UNKNOWN"
                caps == null -> "OFFLINE"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "BLUETOOTH"
                else -> "CONNECTED"
            }
            label to validated
        } catch (_: SecurityException) {
            "UNKNOWN" to false
        } catch (_: Exception) {
            "UNKNOWN" to false
        }

        // Uptime
        val uptimeMillis = SystemClock.elapsedRealtime()
        val hours = TimeUnit.MILLISECONDS.toHours(uptimeMillis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(uptimeMillis) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(uptimeMillis) % 60
        val uptimeStr = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)

        return TelemetryData(
            batteryPct = batteryPct,
            isCharging = isCharging,
            batteryTemp = batteryTemp,
            memoryUsedMb = usedMb,
            memoryTotalMb = totalMb,
            memoryUsagePct = memUsagePct,
            storageFreeGb = freeGb,
            storageTotalGb = totalGb,
            storageUsagePct = storagePct,
            networkStatus = netStatus,
            isNetworkValidated = isValidated,
            uptimeFormatted = uptimeStr,
            cpuGovernor = "NOT AVAILABLE"
        )
    }
}
