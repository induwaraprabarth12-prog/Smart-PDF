package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = RoyalIndigoLight,
    onPrimary = OnRoyalIndigoLight,
    primaryContainer = IndigoContainerLight,
    onPrimaryContainer = OnIndigoContainerLight,
    secondary = SaffronAmberLight,
    onSecondary = OnSaffronAmberLight,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = OnAmberContainerLight,
    tertiary = ScholarTealLight,
    onTertiary = OnScholarTealLight,
    tertiaryContainer = TealContainerLight,
    onTertiaryContainer = OnTealContainerLight,
    background = PaperBackgroundLight,
    onBackground = InkPrimaryLight,
    surface = PaperBackgroundLight,
    onSurface = InkPrimaryLight,
    surfaceVariant = SoftSurfaceVariantLight,
    onSurfaceVariant = InkSecondaryLight,
    surfaceContainerLowest = CardSurfaceLight,
    surfaceContainerLow = ColorTokens.SurfaceLowLight,
    surfaceContainer = CardSurfaceLight,
    surfaceContainerHigh = SoftSurfaceVariantLight,
    surfaceContainerHighest = ColorTokens.SurfaceHighestLight,
    outline = HairlineOutlineLight,
    outlineVariant = SubtleOutlineLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = LuminousIndigoDark,
    onPrimary = OnLuminousIndigoDark,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = OnIndigoContainerDark,
    secondary = WarmAmberDark,
    onSecondary = OnWarmAmberDark,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = OnAmberContainerDark,
    tertiary = MistTealDark,
    onTertiary = OnMistTealDark,
    tertiaryContainer = TealContainerDark,
    onTertiaryContainer = OnTealContainerDark,
    background = SlateBackgroundDark,
    onBackground = InkPrimaryDark,
    surface = SlateBackgroundDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = SoftSurfaceVariantDark,
    onSurfaceVariant = InkSecondaryDark,
    surfaceContainerLowest = CardSurfaceDark,
    surfaceContainerLow = CardSurfaceDark,
    surfaceContainer = ElevatedSurfaceDark,
    surfaceContainerHigh = SoftSurfaceVariantDark,
    surfaceContainerHighest = ColorTokens.SurfaceHighestDark,
    outline = HairlineOutlineDark,
    outlineVariant = SubtleOutlineDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

private object ColorTokens {
    val SurfaceLowLight = androidx.compose.ui.graphics.Color(0xFFF3F1EC)
    val SurfaceHighestLight = androidx.compose.ui.graphics.Color(0xFFE7E4DC)
    val SurfaceHighestDark = androidx.compose.ui.graphics.Color(0xFF313746)
}

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

@Composable
fun SmartPdfTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
