package com.livestream.dual

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

enum class AppTheme(val displayName: String) {
    EMBER("Ember"),
    MINT("Mint Grove"),
    FOREST("Forest"),
    OCEAN("Ocean"),
    BLUSH("Blush")
}

data class ThemeColors(
    val bg: Color,
    val cardBg: Color,
    val fieldBg: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentText: Color,
    val accentDark: Color,
    val segBg: Color,
    val segSel: Color,
    val segSelText: Color
)

private val EmberColors = ThemeColors(
    bg = Color(0xFF1C1917),
    cardBg = Color(0xFF292524),
    fieldBg = Color(0xFF44403C),
    border = Color(0x1CFAFAF9),
    textPrimary = Color(0xFFFAFAF9),
    textSecondary = Color(0xFFA8A29E),
    accent = Color(0xFFF59E0B),
    accentText = Color(0xFFFBBF24),
    accentDark = Color(0xFFB45309),
    segBg = Color(0xFF292524),
    segSel = Color(0xFFF59E0B),
    segSelText = Color(0xFF1C1917)
)

private val MintColors = ThemeColors(
    bg = Color(0xFFF1F7ED),
    cardBg = Color(0xFFFFFFFF),
    fieldBg = Color(0xFFE0EEC6),
    border = Color(0x22243E36),
    textPrimary = Color(0xFF243E36),
    textSecondary = Color(0xFF5F7268),
    accent = Color(0xFF243E36),
    accentText = Color(0xFF7CA982),
    accentDark = Color(0xFF1A2E26),
    segBg = Color(0xFFE0EEC6),
    segSel = Color(0xFFFFFFFF),
    segSelText = Color(0xFF243E36)
)

private val ForestColors = ThemeColors(
    bg = Color(0xFF34252F),
    cardBg = Color(0xFF3B5249),
    fieldBg = Color(0xFF46584E),
    border = Color(0x29BEC5AD),
    textPrimary = Color(0xFFBEC5AD),
    textSecondary = Color(0xFFA4B494),
    accent = Color(0xFF519872),
    accentText = Color(0xFFA4B494),
    accentDark = Color(0xFF2F4A3A),
    segBg = Color(0xFF2B1E26),
    segSel = Color(0xFF519872),
    segSelText = Color(0xFFFFFFFF)
)

private val OceanColors = ThemeColors(
    bg = Color(0xFF0F172A),
    cardBg = Color(0xFF1E293B),
    fieldBg = Color(0xFF334155),
    border = Color(0x1CF1F5F9),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    accent = Color(0xFF0EA5E9),
    accentText = Color(0xFF38BDF8),
    accentDark = Color(0xFF0369A1),
    segBg = Color(0xFF1E293B),
    segSel = Color(0xFF0EA5E9),
    segSelText = Color(0xFFFFFFFF)
)

private val BlushColors = ThemeColors(
    bg = Color(0xFFFFF1F2),
    cardBg = Color(0xFFFFFFFF),
    fieldBg = Color(0xFFFFE4E6),
    border = Color(0x22292524),
    textPrimary = Color(0xFF292524),
    textSecondary = Color(0xFF78716C),
    accent = Color(0xFFE11D48),
    accentText = Color(0xFFE11D48),
    accentDark = Color(0xFF9F1239),
    segBg = Color(0xFFFFE4E6),
    segSel = Color(0xFFFFFFFF),
    segSelText = Color(0xFF292524)
)

val AppThemeColors: Map<AppTheme, ThemeColors> = mapOf(
    AppTheme.EMBER to EmberColors,
    AppTheme.MINT to MintColors,
    AppTheme.FOREST to ForestColors,
    AppTheme.OCEAN to OceanColors,
    AppTheme.BLUSH to BlushColors
)

object GGTheme {
    private var currentState = mutableStateOf(AppTheme.EMBER)

    var current: AppTheme
        get() = currentState.value
        set(value) {
            currentState.value = value
        }

    val colors: ThemeColors
        get() = AppThemeColors[currentState.value] ?: EmberColors

    fun load(context: Context) {
        val stored = SecurePrefs.prefs(context).getString("app_theme", null)
        currentState.value = stored?.let { name ->
            runCatching { AppTheme.valueOf(name) }.getOrNull()
        } ?: AppTheme.EMBER
    }

    fun cycle(context: Context): AppTheme {
        val order = AppTheme.values()
        val next = order[(current.ordinal + 1) % order.size]
        current = next
        SecurePrefs.prefs(context).edit().putString("app_theme", next.name).apply()
        return next
    }
}

val Bg: Color
    get() = GGTheme.colors.bg
val CardBg: Color
    get() = GGTheme.colors.cardBg
val FieldBg: Color
    get() = GGTheme.colors.fieldBg
val Border: Color
    get() = GGTheme.colors.border
val TextPrimary: Color
    get() = GGTheme.colors.textPrimary
val TextSecondary: Color
    get() = GGTheme.colors.textSecondary
val AccentRed: Color
    get() = GGTheme.colors.accent
val AccentText: Color
    get() = GGTheme.colors.accentText
val AccentRedDark: Color
    get() = GGTheme.colors.accentDark
val SegBg: Color
    get() = GGTheme.colors.segBg
val SegSel: Color
    get() = GGTheme.colors.segSel
val SegSelText: Color
    get() = GGTheme.colors.segSelText

val LiveRed = Color(0xFFFF3B30)
val LiveRedDark = Color(0xFFD92D20)

val AppColors: ColorScheme
    get() = darkColorScheme(
        background = GGTheme.colors.bg,
        surface = GGTheme.colors.cardBg,
        onBackground = GGTheme.colors.textPrimary,
        onSurface = GGTheme.colors.textPrimary,
        primary = GGTheme.colors.accent,
        onPrimary = Color.White
    )
