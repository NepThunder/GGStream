package com.ggstream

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


// Every theme has a dark and a light variant sharing its accent
// identity. The Appearance setting picks the mode; tapping the
// GGStream pill still cycles the theme family.
private val EmberLightColors = ThemeColors(
    bg = Color(0xFFFAF7F2),
    cardBg = Color(0xFFFFFFFF),
    fieldBg = Color(0xFFF0E9DE),
    border = Color(0x221C1917),
    textPrimary = Color(0xFF292524),
    textSecondary = Color(0xFF78716C),
    accent = Color(0xFFD97706),
    accentText = Color(0xFFB45309),
    accentDark = Color(0xFF92400E),
    segBg = Color(0xFFF0E9DE),
    segSel = Color(0xFFF59E0B),
    segSelText = Color(0xFF1C1917)
)

private val MintDarkColors = ThemeColors(
    bg = Color(0xFF14201B),
    cardBg = Color(0xFF1E2E26),
    fieldBg = Color(0xFF2A3F34),
    border = Color(0x22E6F2E4),
    textPrimary = Color(0xFFE6F2E4),
    textSecondary = Color(0xFF9DB8A6),
    accent = Color(0xFF7CA982),
    accentText = Color(0xFFA7CDB0),
    accentDark = Color(0xFF4C7A57),
    segBg = Color(0xFF1E2E26),
    segSel = Color(0xFF7CA982),
    segSelText = Color(0xFF14201B)
)

private val ForestLightColors = ThemeColors(
    bg = Color(0xFFF2F0E6),
    cardBg = Color(0xFFFFFFFF),
    fieldBg = Color(0xFFE3E6D3),
    border = Color(0x2234252F),
    textPrimary = Color(0xFF34252F),
    textSecondary = Color(0xFF6B7A63),
    accent = Color(0xFF3E7C59),
    accentText = Color(0xFF3E7C59),
    accentDark = Color(0xFF2F4A3A),
    segBg = Color(0xFFE3E6D3),
    segSel = Color(0xFF519872),
    segSelText = Color(0xFFFFFFFF)
)

private val OceanLightColors = ThemeColors(
    bg = Color(0xFFF0F6FC),
    cardBg = Color(0xFFFFFFFF),
    fieldBg = Color(0xFFDCEBF7),
    border = Color(0x220F172A),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF5B7186),
    accent = Color(0xFF0284C7),
    accentText = Color(0xFF0284C7),
    accentDark = Color(0xFF0369A1),
    segBg = Color(0xFFDCEBF7),
    segSel = Color(0xFF0EA5E9),
    segSelText = Color(0xFFFFFFFF)
)

private val BlushDarkColors = ThemeColors(
    bg = Color(0xFF241418),
    cardBg = Color(0xFF33202A),
    fieldBg = Color(0xFF452C38),
    border = Color(0x22FFF1F2),
    textPrimary = Color(0xFFFFF1F2),
    textSecondary = Color(0xFFC4A3AE),
    accent = Color(0xFFF43F5E),
    accentText = Color(0xFFFB7185),
    accentDark = Color(0xFF9F1239),
    segBg = Color(0xFF33202A),
    segSel = Color(0xFFE11D48),
    segSelText = Color(0xFFFFFFFF)
)

val AppThemeDarkColors: Map<AppTheme, ThemeColors> = mapOf(
    AppTheme.EMBER to EmberColors,
    AppTheme.MINT to MintDarkColors,
    AppTheme.FOREST to ForestColors,
    AppTheme.OCEAN to OceanColors,
    AppTheme.BLUSH to BlushDarkColors
)

val AppThemeLightColors: Map<AppTheme, ThemeColors> = mapOf(
    AppTheme.EMBER to EmberLightColors,
    AppTheme.MINT to MintColors,
    AppTheme.FOREST to ForestLightColors,
    AppTheme.OCEAN to OceanLightColors,
    AppTheme.BLUSH to BlushColors
)

object GGTheme {
    private var currentState = mutableStateOf(AppTheme.EMBER)
    private var darkModeState = mutableStateOf(true)

    var darkMode: Boolean
        get() = darkModeState.value
        set(value) {
            darkModeState.value = value
        }

    fun setDarkMode(context: Context, value: Boolean) {
        darkMode = value
        SecurePrefs.prefs(context).edit()
            .putBoolean("app_dark_mode", value).apply()
    }

    var current: AppTheme
        get() = currentState.value
        set(value) {
            currentState.value = value
        }

    val colors: ThemeColors
        get() = if (darkModeState.value) {
            AppThemeDarkColors[currentState.value] ?: EmberColors
        } else {
            AppThemeLightColors[currentState.value] ?: EmberLightColors
        }

    fun load(context: Context) {
        val prefs = SecurePrefs.prefs(context)
        val stored = prefs.getString("app_theme", null)
        currentState.value = stored?.let { name ->
            runCatching { AppTheme.valueOf(name) }.getOrNull()
        } ?: AppTheme.EMBER
        // Before the mode setting existed, Mint and Blush were the
        // light themes, so default from the stored theme family.
        darkModeState.value = if (prefs.contains("app_dark_mode")) {
            prefs.getBoolean("app_dark_mode", true)
        } else {
            currentState.value != AppTheme.MINT &&
                currentState.value != AppTheme.BLUSH
        }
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
    get() {
        val c = GGTheme.colors
        return if (GGTheme.darkMode) {
            darkColorScheme(
                background = c.bg,
                surface = c.cardBg,
                onBackground = c.textPrimary,
                onSurface = c.textPrimary,
                primary = c.accent,
                onPrimary = Color.White
            )
        } else {
            androidx.compose.material3.lightColorScheme(
                background = c.bg,
                surface = c.cardBg,
                onBackground = c.textPrimary,
                onSurface = c.textPrimary,
                primary = c.accent,
                onPrimary = Color.White
            )
        }
    }
