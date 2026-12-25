package com.mecres.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalMecresColors = staticCompositionLocalOf { MecresColors.Dark }
val LocalMecresDensity = staticCompositionLocalOf { MecresDensity.Comfortable }

/** Mecres theme. Dynamic colour is off on purpose (brand consistency with Battery Doctor and Family Den). */
@Composable
fun MecresTheme(
    dark: Boolean = isSystemInDarkTheme(),
    compact: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = if (dark) MecresColors.Dark else MecresColors.Light
    val scheme = if (dark) {
        darkColorScheme(primary = c.primary, onPrimary = c.onPrimary, background = c.background, onBackground = c.ink,
            surface = c.surface, onSurface = c.ink, surfaceVariant = c.surface2, onSurfaceVariant = c.ink2, outline = c.line, error = c.danger)
    } else {
        lightColorScheme(primary = c.primary, onPrimary = c.onPrimary, background = c.background, onBackground = c.ink,
            surface = c.surface, onSurface = c.ink, surfaceVariant = c.surface2, onSurfaceVariant = c.ink2, outline = c.line, error = c.danger)
    }
    CompositionLocalProvider(
        LocalMecresColors provides c,
        LocalMecresDensity provides if (compact) MecresDensity.Compact else MecresDensity.Comfortable,
    ) {
        // Every slot Material falls back to (tonal buttons, dialogs, menus, bars), so nothing shows its stock colours.
        MaterialTheme(
            colorScheme = scheme.copy(
                primaryContainer = c.navPill, onPrimaryContainer = c.ink, inversePrimary = c.bar,
                secondary = c.primary, onSecondary = c.onPrimary, secondaryContainer = c.chipSelected, onSecondaryContainer = c.chipSelectedInk,
                tertiary = c.primary, onTertiary = c.onPrimary, tertiaryContainer = c.navPill, onTertiaryContainer = c.ink,
                surfaceTint = c.primary, outlineVariant = c.track, errorContainer = c.dangerBg, onErrorContainer = c.dangerInk,
                surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.nav,
                surfaceContainerHigh = c.menu, surfaceContainerHighest = c.surface2,
            ),
            shapes = MecresShapes,
            typography = MecresTypography,
            content = content,
        )
    }
}

/** Mockup corners: pill chips, 14dp fields, 18dp cards and extended button, 26dp dialogs and sheets. */
private val MecresShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(percent = 50), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(26.dp),
)

/** Mockup headings are medium weight and slightly tight. */
private val MecresTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}
