// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Theme.kt - colours and shapes of the window: the Arancio UI tokens of the Android app, light and dark
 *
 * Only the orange brand. Every screen reads its colours from here, never from literal values.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.DefaultContextMenuRepresentation
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The colours Material has no slot for, and those it is built from. */
@Immutable
data class Palette(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val border: Color,
    val text: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentText: Color,
    val danger: Color,
    val image: Color,
    val media: Color,
    val document: Color,
) {
    /** Ground of selected rows. */
    val selection: Color get() = accent.copy(alpha = 0.20f)
}

private val Light = Palette(
    background = Color(0xFFFDFBFA), surface = Color(0xFFFFFFFF), raised = Color(0xFFF7F2EF), border = Color(0xFFE8DED8),
    text = Color(0xFF1A1512), textSecondary = Color(0xFF5C5049), accent = Color(0xFFFE4C10),
    accentText = Color(0xFFD63A05), danger = Color(0xFFC02A1B), image = Color(0xFF2F7F73), media = Color(0xFF6F58A8),
    document = Color(0xFF3D6BA8),
)

private val Dark = Palette(
    background = Color(0xFF12100F), surface = Color(0xFF1A1614), raised = Color(0xFF221C19), border = Color(0xFF332B27),
    text = Color(0xFFF6F1EE), textSecondary = Color(0xFFB9ACA4), accent = Color(0xFFFE4C10),
    accentText = Color(0xFFFF7A4D), danger = Color(0xFFFF6B57), image = Color(0xFF5DB3A6), media = Color(0xFFB8A3E0),
    document = Color(0xFF8FB3E3),
)

val LocalPalette = staticCompositionLocalOf { Light }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * AppTheme() - the theme around the whole window
 * @param isDark the dark ground
 * @param content the window
 *
 * Return: nothing.
 */
@Composable
fun AppTheme(isDark: Boolean, content: @Composable () -> Unit) {
    val p = if (isDark) Dark else Light
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        // also the colour of text buttons: on the dark ground it must be the light shade to be read
        primary = p.accentText, onPrimary = if (isDark) p.background else Color.White, primaryContainer = p.selection, onPrimaryContainer = p.text,
        secondary = p.accentText, background = p.background, onBackground = p.text, surface = p.background,
        onSurface = p.text, surfaceVariant = p.raised, onSurfaceVariant = p.textSecondary, outline = p.border,
        outlineVariant = p.border, error = p.danger, surfaceContainerLowest = p.surface, surfaceContainerLow = p.surface,
        surfaceContainer = p.raised, surfaceContainerHigh = p.raised, surfaceContainerHighest = p.raised,
        inverseSurface = p.text, inverseOnSurface = p.background, inversePrimary = p.accent,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, shapes = AppShapes) {
            val menu = DefaultContextMenuRepresentation(
                backgroundColor = p.raised, textColor = p.text, itemHoverColor = p.selection,
                disabledTextColor = p.textSecondary,
            )
            CompositionLocalProvider(
                LocalContentColor provides p.text, LocalContextMenuRepresentation provides menu, content = content,
            )
        }
    }
}
