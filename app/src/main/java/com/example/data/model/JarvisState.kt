package com.example.data.model

enum class JarvisState(val label: String) {
    STANDBY("STANDBY"),
    LISTENING("LISTENING"),
    THINKING("PROCESSING"),
    SPEAKING("SPEAKING"),
    PROTOCOL("EXECUTING PROTOCOL")
}
