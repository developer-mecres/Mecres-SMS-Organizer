package com.mecres.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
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
                secondary = c.primary, onSecondary = c.onPrimary, secondaryContainer = c.chipSelected.takeIf { !dark } ?: c.navPill, onSecondaryContainer = c.ink,
                tertiary = c.primary, onTertiary = c.onPrimary, tertiaryContainer = c.navPill, onTertiaryContainer = c.ink,
                surfaceTint = c.primary, outlineVariant = c.track, errorContainer = c.dangerBg, onErrorContainer = c.dangerInk,
                surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.nav,
                surfaceContainerHigh = c.menu, surfaceContainerHighest = c.surface2,
            ),
            content = content,
        )
    }
}
