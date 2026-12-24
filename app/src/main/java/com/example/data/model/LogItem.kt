package com.example.data.model

data class LogItem(
    val id: Long = System.currentTimeMillis(),
    val timestamp: String,
    val tag: String,
    val message: String,
    val isSystem: Boolean = false,
    val isJarvis: Boolean = false,
    val isUser: Boolean = false,
    val isAlert: Boolean = false
)
