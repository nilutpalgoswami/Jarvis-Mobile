package com.example.data.model

data class TelemetryData(
    val batteryPct: Int = 100,
    val isCharging: Boolean = false,
    val batteryTemp: Float = 28.0f,
    val memoryUsedMb: Long = 2048,
    val memoryTotalMb: Long = 6144,
    val memoryUsagePct: Int = 33,
    val storageFreeGb: Float = 64.0f,
    val storageTotalGb: Float = 128.0f,
    val storageUsagePct: Int = 50,
    val networkStatus: String = "SECURE (WIFI)",
    val uptimeFormatted: String = "00:00:00",
    val cpuGovernor: String = "QUANTUM-CORE"
)
