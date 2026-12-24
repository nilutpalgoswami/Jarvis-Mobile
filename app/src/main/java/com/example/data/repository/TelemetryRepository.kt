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
import java.util.concurrent.TimeUnit

class TelemetryRepository(private val context: Context) {

    fun pollTelemetry(): Flow<TelemetryData> = flow {
        while (true) {
            emit(captureTelemetry())
            delay(1500)
        }
    }

    fun captureTelemetry(): TelemetryData {
        // Battery
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batteryIntent = context.registerReceiver(null, batteryFilter)
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale) else 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
        val batteryTemp = rawTemp / 10.0f

        // RAM Memory
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)
        val totalMb = memInfo.totalMem / (1024 * 1024)
        val availMb = memInfo.availMem / (1024 * 1024)
        val usedMb = (totalMb - availMb).coerceAtLeast(0)
        val memUsagePct = if (totalMb > 0) ((usedMb * 100) / totalMb).toInt() else 0

        // Storage
        val dataDir = Environment.getDataDirectory()
        val statFs = StatFs(dataDir.path)
        val blockSize = statFs.blockSizeLong
        val totalBlocks = statFs.blockCountLong
        val availBlocks = statFs.availableBlocksLong
        val totalGb = (totalBlocks * blockSize).toFloat() / (1024f * 1024f * 1024f)
        val freeGb = (availBlocks * blockSize).toFloat() / (1024f * 1024f * 1024f)
        val storagePct = if (totalGb > 0) (((totalGb - freeGb) / totalGb) * 100).toInt() else 0

        // Network
        val connMgr = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = connMgr?.activeNetwork
        val caps = connMgr?.getNetworkCapabilities(activeNet)
        val netStatus = when {
            caps == null -> "OFFLINE / LOCAL LINK"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "SECURE (WIFI 6)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "SECURE (5G ULTRA)"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET LINK"
            else -> "CONNECTED"
        }

        // Uptime
        val uptimeMillis = SystemClock.elapsedRealtime()
        val hours = TimeUnit.MILLISECONDS.toHours(uptimeMillis)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(uptimeMillis) % 60
        val seconds = TimeUnit.MILLISECONDS.toSeconds(uptimeMillis) % 60
        val uptimeStr = String.format("%02d:%02d:%02d", hours, minutes, seconds)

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
            uptimeFormatted = uptimeStr,
            cpuGovernor = if (isCharging) "OVERCLOCKED" else "OPTIMAL"
        )
    }
}
