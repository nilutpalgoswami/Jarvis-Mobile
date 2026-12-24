package com.example.data.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.QuantumEmerald
import com.example.ui.theme.StarkAmber
import com.example.ui.theme.StealthCrimson
import com.example.ui.theme.VibraniumPurple

enum class HudTheme(val displayName: String, val color: Color, val hex: String) {
    ARC_CYAN("Arc Cyan", ArcCyan, "#00D4FF"),
    STARK_AMBER("Stark Gold", StarkAmber, "#FF9500"),
    QUANTUM_EMERALD("Emerald Matrix", QuantumEmerald, "#00FF88"),
    STEALTH_CRIMSON("Stealth Crimson", StealthCrimson, "#FF2A4A"),
    VIBRANIUM_PURPLE("Quantum Violet", VibraniumPurple, "#B042FF")
}
