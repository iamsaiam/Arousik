package com.aroet.arousik.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

data class ArousikThemeTokens(
    val background: Color,
    val backgroundGradientStart: Color,
    val backgroundGradientEnd: Color,
    val surface1: Color,
    val surface2: Color,
    val surface3: Color,
    val outline: Color,
    val primary: Color,
    val primaryLight: Color,
    val primaryDeep: Color,
    val accentRose: Color,
    val accentMagenta: Color,
    val accentPeriwinkle: Color,
    val accentCyan: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val error: Color,
    val success: Color
) {
    val signatureGradient: List<Color>
        get() = listOf(accentRose, accentMagenta, accentPeriwinkle, accentCyan)
}

enum class AppTheme(
    val key: String,
    val displayName: String,
    val description: String,
    val tokens: ArousikThemeTokens
) {
    AMETHYST(
        key = "amethyst",
        displayName = "Amethyst Midnight",
        description = "Deep violet with signature headphone gradient accents",
        tokens = ArousikThemeTokens(
            background = Color(0xFF0D0820),
            backgroundGradientStart = Color(0xFF2B1566),
            backgroundGradientEnd = Color(0xFF0D0820),
            surface1 = Color(0xFF140B2E),
            surface2 = Color(0xFF1B1040),
            surface3 = Color(0xFF24164F),
            outline = Color(0xFF3A2A6E),
            primary = Color(0xFFA855F7),
            primaryLight = Color(0xFFCDB0FF),
            primaryDeep = Color(0xFF8B5CF6),
            accentRose = Color(0xFFFF3D9A),
            accentMagenta = Color(0xFFE347D8),
            accentPeriwinkle = Color(0xFF6F8CFF),
            accentCyan = Color(0xFF22D3EE),
            textPrimary = Color(0xFFF4EBFF),
            textSecondary = Color(0xFFB9A9E0),
            textMuted = Color(0xFF8A7CB8),
            error = Color(0xFFFF5C7A),
            success = Color(0xFF2DD4BF)
        )
    ),
    GRAPHITE(
        key = "graphite",
        displayName = "Titanium Ash Grey",
        description = "Titanium silver accents over calm ash-grey surfaces",
        tokens = ArousikThemeTokens(
            background = Color(0xFF121416),
            backgroundGradientStart = Color(0xFF34383D),
            backgroundGradientEnd = Color(0xFF121416),
            surface1 = Color(0xFF1A1C1F),
            surface2 = Color(0xFF282B2F),
            surface3 = Color(0xFF363A3F),
            outline = Color(0xFF50565D),
            primary = Color(0xFFC2C6CA),
            primaryLight = Color(0xFFE1E4E7),
            primaryDeep = Color(0xFF969DA5),
            accentRose = Color(0xFFDADDE0),
            accentMagenta = Color(0xFFC2C6CA),
            accentPeriwinkle = Color(0xFFA3A9B0),
            accentCyan = Color(0xFFD0D5DA),
            textPrimary = Color(0xFFF2F3F4),
            textSecondary = Color(0xFFB7BCC2),
            textMuted = Color(0xFF8D949C),
            error = Color(0xFFE7A6AB),
            success = Color(0xFFC8CFCA)
        )
    ),
    EMERALD(
        key = "emerald",
        displayName = "Matrix Emerald",
        description = "Cyberpunk dark emerald with glowing mint accents",
        tokens = ArousikThemeTokens(
            background = Color(0xFF060D0A),
            backgroundGradientStart = Color(0xFF0F2B20),
            backgroundGradientEnd = Color(0xFF060D0A),
            surface1 = Color(0xFF0D1914),
            surface2 = Color(0xFF14261F),
            surface3 = Color(0xFF1C362B),
            outline = Color(0xFF274C3D),
            primary = Color(0xFF10B981),
            primaryLight = Color(0xFFA7F3D0),
            primaryDeep = Color(0xFF059669),
            accentRose = Color(0xFF10B981),
            accentMagenta = Color(0xFF34D399),
            accentPeriwinkle = Color(0xFF059669),
            accentCyan = Color(0xFF6EE7B7),
            textPrimary = Color(0xFFECFDF5),
            textSecondary = Color(0xFFA7F3D0),
            textMuted = Color(0xFF6EE7B7),
            error = Color(0xFFFF5C7A),
            success = Color(0xFF10B981)
        )
    ),
    OCEAN_SAPPHIRE(
        key = "ocean_sapphire",
        displayName = "Ocean Sapphire",
        description = "Deep abyssal blue with vibrant ocean sapphire highlights",
        tokens = ArousikThemeTokens(
            background = Color(0xFF060B14),
            backgroundGradientStart = Color(0xFF13254A),
            backgroundGradientEnd = Color(0xFF060B14),
            surface1 = Color(0xFF0C1628),
            surface2 = Color(0xFF13223D),
            surface3 = Color(0xFF1B3054),
            outline = Color(0xFF274475),
            primary = Color(0xFF3B82F6),
            primaryLight = Color(0xFFBFDBFE),
            primaryDeep = Color(0xFF2563EB),
            accentRose = Color(0xFF38BDF8),
            accentMagenta = Color(0xFF818CF8),
            accentPeriwinkle = Color(0xFF3B82F6),
            accentCyan = Color(0xFF60A5FA),
            textPrimary = Color(0xFFEFF6FF),
            textSecondary = Color(0xFFBFDBFE),
            textMuted = Color(0xFF93C5FD),
            error = Color(0xFFFF5C7A),
            success = Color(0xFF2DD4BF)
        )
    );

    val primaryColor: Color get() = tokens.primary
    val primaryContainerColor: Color get() = tokens.surface3
    val secondaryColor: Color get() = tokens.primaryLight
    val tertiaryColor: Color get() = tokens.primaryDeep
    val backgroundColor: Color get() = tokens.background
    val surfaceColor: Color get() = tokens.surface1
    val surfaceVariantColor: Color get() = tokens.surface2
    val borderColor: Color get() = tokens.outline
    val gradientTop: Color get() = tokens.backgroundGradientStart
    val gradientMid: Color get() = tokens.backgroundGradientEnd

    companion object {
        fun fromKey(key: String): AppTheme = values().firstOrNull { it.key == key } ?: AMETHYST
    }
}

val LocalArousikTokens = staticCompositionLocalOf { AppTheme.AMETHYST.tokens }
val LocalAppTheme = staticCompositionLocalOf { AppTheme.AMETHYST }
val LocalArousikGradientTop = staticCompositionLocalOf { AppTheme.AMETHYST.tokens.backgroundGradientStart }
val LocalArousikGradientMid = staticCompositionLocalOf { AppTheme.AMETHYST.tokens.backgroundGradientEnd }

@Composable
fun ArousikTheme(
    appTheme: AppTheme = AppTheme.AMETHYST,
    content: @Composable () -> Unit
) {
    val tokens = appTheme.tokens

    val darkColorScheme = darkColorScheme(
        primary = tokens.primary,
        onPrimary = tokens.background,
        primaryContainer = tokens.surface3,
        onPrimaryContainer = tokens.primaryLight,
        inversePrimary = tokens.primaryDeep,
        secondary = tokens.primaryLight,
        onSecondary = tokens.background,
        secondaryContainer = tokens.surface2,
        onSecondaryContainer = tokens.textPrimary,
        tertiary = tokens.primaryDeep,
        onTertiary = tokens.background,
        tertiaryContainer = tokens.surface3,
        onTertiaryContainer = tokens.primaryLight,
        background = tokens.background,
        onBackground = tokens.textPrimary,
        surface = tokens.surface1,
        onSurface = tokens.textPrimary,
        surfaceVariant = tokens.surface2,
        onSurfaceVariant = tokens.textSecondary,
        outline = tokens.outline,
        outlineVariant = tokens.surface3,
        surfaceTint = tokens.primary,
        inverseSurface = tokens.textPrimary,
        inverseOnSurface = tokens.background,
        surfaceDim = tokens.background,
        surfaceBright = tokens.surface3,
        surfaceContainerLowest = tokens.background,
        surfaceContainerLow = tokens.surface1,
        surfaceContainer = tokens.surface1,
        surfaceContainerHigh = tokens.surface2,
        surfaceContainerHighest = tokens.surface3,
        scrim = Color.Black,
        error = tokens.error,
        onError = tokens.background,
        errorContainer = Color(0xFF482D31),
        onErrorContainer = Color(0xFFFFDADC)
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = false
            insetsController.isAppearanceLightNavigationBars = false
        }
    }

    CompositionLocalProvider(
        LocalAppTheme provides appTheme,
        LocalArousikTokens provides tokens,
        LocalArousikGradientTop provides tokens.backgroundGradientStart,
        LocalArousikGradientMid provides tokens.backgroundGradientEnd
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme,
            content = content
        )
    }
}
