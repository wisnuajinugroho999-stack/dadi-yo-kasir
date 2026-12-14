package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val KasirLightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = OnBrandWhite,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF1E40AF),
    onSecondary = OnBrandWhite,
    secondaryContainer = Color(0xFFF1F5F9),
    onSecondaryContainer = Color(0xFF0F172A),
    tertiary = Color(0xFF16A34A),
    onTertiary = OnBrandWhite,
    tertiaryContainer = Color(0xFFDCFCE7),
    onTertiaryContainer = Color(0xFF14532D),
    error = Color(0xFFDC2626),
    onError = OnBrandWhite,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFE2E8F0),
    outlineVariant = Color(0xFFE2E8F0)
)

private val KasirDarkColorScheme = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = OnBrandWhite,
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF2563EB),
    onSecondary = OnBrandWhite,
    secondaryContainer = Color(0xFF273549),
    onSecondaryContainer = Color(0xFFF8FAFC),
    tertiary = Color(0xFF22C55E),
    onTertiary = OnBrandWhite,
    tertiaryContainer = Color(0xFF052E16),
    onTertiaryContainer = Color(0xFFBBF7D0),
    error = Color(0xFFEF4444),
    onError = OnBrandWhite,
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA),
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF273549),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF334155)
)

val KasirShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun KasirKuTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    applyKasirColorPalette(darkTheme)
    MaterialTheme(
        colorScheme = if (darkTheme) KasirDarkColorScheme else KasirLightColorScheme,
        typography = KasirTypography,
        shapes = KasirShapes,
        content = content
    )
}
