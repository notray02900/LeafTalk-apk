package com.leaftalk.app.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.leaftalk.app.data.models.AppThemeMode

private val LeafTalkLightScheme = lightColorScheme(
    primary = EmeraldDark,
    onPrimary = PureWhite,
    primaryContainer = SoftMintTint,
    onPrimaryContainer = DeepForestGreen,
    secondary = DeepForestGreen,
    onSecondary = PureWhite,
    secondaryContainer = MintMist,
    onSecondaryContainer = DeepForestGreen,
    tertiary = EmeraldGreen,
    onTertiary = PureWhite,
    background = SoftCanvasLight,
    onBackground = Charcoal,
    surface = PureWhite,
    onSurface = Charcoal,
    surfaceVariant = SubtleGreySurface,
    onSurfaceVariant = CharcoalMuted,
    outline = SubtleBorderLight,
    error = CallCrimson,
    onError = PureWhite,
    errorContainer = CallCrimsonLight,
    onErrorContainer = CallCrimson
)

private val ColorErrorDark = androidx.compose.ui.graphics.Color(0xFFF87171)
private val ColorErrorContainerDark = androidx.compose.ui.graphics.Color(0xFF450A0A)

private val LeafTalkDarkScheme = darkColorScheme(
    primary = EmeraldGreen,
    onPrimary = DeepForestGreen,
    primaryContainer = DeepForestElevated,
    onPrimaryContainer = SoftMint,
    secondary = SoftMint,
    onSecondary = DeepForestGreen,
    secondaryContainer = DarkCanopySurfaceHigh,
    onSecondaryContainer = SoftMint,
    tertiary = EmeraldGreen,
    onTertiary = DeepForestGreen,
    background = DarkCanopyBg,
    onBackground = DarkInkPrimary,
    surface = DarkCanopySurface,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkCanopySurfaceHigh,
    onSurfaceVariant = DarkInkMuted,
    outline = DarkOutline,
    error = ColorErrorDark,
    onError = PureWhite,
    errorContainer = ColorErrorContainerDark,
    onErrorContainer = CallCrimsonLight
)

val LeafTalkShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun LeafTalkTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (darkTheme) LeafTalkDarkScheme else LeafTalkLightScheme,
        typography = LeafTalkTypography,
        shapes = LeafTalkShapes,
        content = content
    )
}
