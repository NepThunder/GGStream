package com.livestream.dual

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0E0E0E)
val CardBg = Color(0xFF1A1A1A)
val FieldBg = Color(0xFF202020)
val Border = Color(0x1FFFFFFF)
val TextPrimary = Color(0xFFF5F5F5)
val TextSecondary = Color(0xFF9A9A9A)
val AccentRed = Color(0xFFFF3B30)
val AccentRedDark = Color(0xFFD92D20)

val AppColors = darkColorScheme(
    background = Bg,
    surface = CardBg,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    primary = AccentRed,
    onPrimary = Color.White
)
