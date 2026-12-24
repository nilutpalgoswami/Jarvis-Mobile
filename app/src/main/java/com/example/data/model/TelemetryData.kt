package com.example.data.model

data class TelemetryData(
    val batteryPct: Int? = null,
    val isCharging: Boolean = false,
    val batteryTemp: Float? = null,
    val memoryUsedMb: Long? = null,
    val memoryTotalMb: Long? = null,
    val memoryUsagePct: Int? = null,
    val storageFreeGb: Float? = null,
    val storageTotalGb: Float? = null,
    val storageUsagePct: Int? = null,
    val networkStatus: String = "UNKNOWN",
    val isNetworkValidated: Boolean = false,
    val uptimeFormatted: String = "00:00:00",
    val cpuGovernor: String = "NOT AVAILABLE"
)
