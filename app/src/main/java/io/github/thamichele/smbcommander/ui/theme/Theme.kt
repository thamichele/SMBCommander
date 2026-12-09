/*
 * Theme.kt - the Arancio UI tokens: colours, type, shapes, light and dark
 *
 * Every screen reads its colours and shapes from here, never from literal values.
 *
 * Version: 1.31.1
 */
package io.github.thamichele.smbcommander.ui.theme

import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Arancio UI" tokens (direttive-ui.md of the design canvas): warm greys, a main colour chosen in the settings
 * (orange by default), status colours of each ground and the font of the system (Roboto) for every text.
 */
@Immutable
data class ArancioColors(
    val background: Color,
    val surface: Color,
    /** "surface-2": menus, dialogs, floating cards; in the dark theme depth comes mostly from this lighter ground. */
    val surfaceRaised: Color,
    /** Ground of the bottom bar. */
    val nav: Color,
    val border: Color,
    /** Outline of raised things (menus, dialogs, secondary buttons). */
    val borderStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    /** The main colour: switches, progress, selection, focus. */
    val accent: Color,
    /** Fill of primary buttons and start of the floating button's gradient. */
    val accentButton: Color,
    /** End of the floating button's gradient. */
    val accentGradientEnd: Color,
    /** Text and icons on [accent] and [accentButton]. */
    val onAccent: Color,
    val accentHover: Color,
    /** Accent at 20%: pill of the active section, selected rows. */
    val accentSoft: Color,
    /** Accent at 10%: active menu entry. */
    val accentTint: Color,
    /** Links and accent text on the ground. */
    val accentText: Color,
    /** Text of accent tags. */
    val accentLabel: Color,
    val accentBorder: Color,
    val accentDeep: Color,
    /** Icons in the main colour: always the pure colour, on both grounds. */
    val accentIcon: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerBorder: Color,
    val success: Color,
    val successSoft: Color,
    val successBorder: Color,
    val warning: Color,
    val folder: Color,
    val image: Color,
    val media: Color,
    val document: Color,
    /** Shadow of level 1 (menus, toasts) and level 2 (dialogs). */
    val shadow: Color,
)

/**
 * arancioColors() - the colours of one ground with the chosen main colour
 * @param dark the dark ground
 * @param accent the main colour
 *
 * Greys and status colours never change.
 *
 * Return: the tokens every screen reads.
 */
fun arancioColors(dark: Boolean, accent: AccentTheme): ArancioColors = if (dark) {
    ArancioColors(
        background = Color(0xFF12100F),
        surface = Color(0xFF1A1614),
        surfaceRaised = Color(0xFF221C19),
        nav = Color(0xFF1A1614),
        border = Color(0xFF332B27),
        borderStrong = Color(0xFF453A34),
        text = Color(0xFFF6F1EE),
        textSecondary = Color(0xFFB9ACA4),
        textDisabled = Color(0xFF8A7D76),
        accent = accent.main,
        accentButton = accent.button,
        accentGradientEnd = accent.gradientEnd,
        onAccent = accent.onButton,
        accentHover = accent.hover,
        accentSoft = accent.main.copy(alpha = 0.20f),
        accentTint = accent.main.copy(alpha = 0.10f),
        accentText = accent.text,
        accentLabel = accent.soft,
        accentBorder = accent.border,
        accentDeep = accent.deep,
        accentIcon = accent.icon,
        danger = Color(0xFFFF6B57),
        dangerSoft = Color(0xFF3A2523),
        dangerBorder = Color(0xFF6B3631),
        success = Color(0xFF4EC98A),
        successSoft = Color(0xFF1F2A27),
        successBorder = Color(0xFF2F4A44),
        warning = Color(0xFFE0A63A),
        folder = accent.icon,
        image = Color(0xFF5DB3A6),
        media = Color(0xFFB8A3E0),
        document = Color(0xFF8FB3E3),
        shadow = Color.Black,
    )
} else {
    ArancioColors(
        background = Color(0xFFFDFBFA),
        surface = Color(0xFFFFFFFF),
        surfaceRaised = Color(0xFFF7F2EF),
        nav = Color(0xFFFFFFFF),
        border = Color(0xFFE8DED8),
        borderStrong = Color(0xFFD6C8C0),
        text = Color(0xFF1A1512),
        textSecondary = Color(0xFF5C5049),
        textDisabled = Color(0xFF8B7D75),
        accent = accent.main,
        accentButton = accent.button,
        accentGradientEnd = accent.gradientEnd,
        onAccent = accent.onButton,
        accentHover = accent.hover,
        accentSoft = accent.main.copy(alpha = 0.20f),
        accentTint = accent.main.copy(alpha = 0.10f),
        accentText = accent.light,
        accentLabel = accent.light,
        accentBorder = accent.main.copy(alpha = 0.30f),
        accentDeep = accent.main.copy(alpha = 0.12f),
        accentIcon = accent.main,
        danger = Color(0xFFC02A1B),
        dangerSoft = Color(0xFFF8E1DE),
        dangerBorder = Color(0xFFE8B8B2),
        success = Color(0xFF1F7A4D),
        successSoft = Color(0xFFDDF0EC),
        successBorder = Color(0xFFB5DDD5),
        warning = Color(0xFFA86A00),
        folder = accent.main,
        image = Color(0xFF2F7F73),
        media = Color(0xFF6F58A8),
        document = Color(0xFF3D6BA8),
        shadow = Color(0x33782808),
    )
}

val DarkArancio = arancioColors(dark = true, accent = AccentTheme.Arancio)

val LocalArancio = staticCompositionLocalOf { DarkArancio }

/** Monospace of the system: only addresses, paths and hashes, where every character must be told apart. */
val CodeFont: FontFamily = FontFamily.Monospace

/* Private: one text style in the font of the system; line is the line height in sp, tracking a share of the size. */
private fun style(size: Float, weight: FontWeight, line: Float, tracking: Double = 0.0, family: FontFamily = FontFamily.Default) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = (tracking * size).sp,
)

/** Weight 650 of the rules, between SemiBold and Bold: section and bar titles. */
private val Strong = FontWeight(650)

private val ArancioTypography = Typography(
    displaySmall = style(32f, FontWeight.Bold, 38f, -0.02),
    headlineMedium = style(26f, Strong, 32f, -0.02),
    headlineSmall = style(22f, Strong, 28f, -0.01),
    // the title of the bar: 17-20 at weight 650
    titleLarge = style(19f, Strong, 24f, -0.01),
    titleMedium = style(16f, Strong, 22f),
    titleSmall = style(15f, FontWeight.SemiBold, 20f),
    bodyLarge = style(16f, FontWeight.Normal, 24f),
    bodyMedium = style(14f, FontWeight.Normal, 21f),
    bodySmall = style(13f, FontWeight.Normal, 18f),
    labelLarge = style(15f, FontWeight.SemiBold, 18f),
    labelMedium = style(13f, FontWeight.Medium, 18f),
    labelSmall = style(12f, FontWeight.Medium, 16f),
)

/** Text styles of the rules that Material has no slot for. */
object ArancioType {
    /** Small uppercase heading over a group of settings or cards ("COLORI · TEMA SCURO"). */
    val section = style(12f, FontWeight.SemiBold, 16f, 0.06)
    /** Data in a secondary line: sizes, dates, counts, with figures of the same width. */
    val data = style(12.5f, FontWeight.Normal, 18f).copy(fontFeatureSettings = "tnum")
    /** Addresses, paths, hashes at reading size. */
    val code = style(13f, FontWeight.Normal, 20f, family = CodeFont)
    /** A big number in a card. */
    val figure = style(22f, Strong, 28f, -0.01).copy(fontFeatureSettings = "tnum")
    /** Label of a section in the bottom bar. */
    val nav = style(11f, FontWeight.SemiBold, 14f)
}

/**
 * Corners of the rules: small fields and menus 6, buttons and fields 10, panels and lists 14, cards 20, dialogs and
 * sheets 28, tags as pills; the floating button 20, icon-only buttons round.
 */
object ArancioShape {
    val menu = RoundedCornerShape(6.dp)
    val control = RoundedCornerShape(10.dp)
    val panel = RoundedCornerShape(14.dp)
    val card = RoundedCornerShape(20.dp)
    val dialog = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(999.dp)
    /** Icon-only buttons: round. */
    val round = CircleShape
    /** The main action of a page, the floating button. */
    val fab = RoundedCornerShape(20.dp)
}

private val ArancioShapes = Shapes(
    extraSmall = ArancioShape.control,
    small = ArancioShape.control,
    medium = ArancioShape.card,
    large = ArancioShape.card,
    extraLarge = ArancioShape.card,
)

/**
 * ArancioTheme() - the theme of the app around a screen
 * @param forceDark true for a screen that is always dark (photos and videos), null for the ground chosen in the settings
 * @param content the screen
 *
 * The light ground is the default one; the dark one only when chosen in Impostazioni > Aspetto,
 * whatever the system says. With the chosen ground the system bars and the window follow it.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioTheme(forceDark: Boolean? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val accent by remember(context) { AccentStore.state(context) }.collectAsState()
    val chosenDark by remember(context) { ThemeStore.state(context) }.collectAsState()
    val dark = forceDark ?: chosenDark
    val c = remember(dark, accent) { arancioColors(dark, accent) }
    if (forceDark == null) LaunchedEffect(dark) { (context as? ComponentActivity)?.showBars(dark, c.background) }
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.text,
            secondary = c.accentText, onSecondary = c.onAccent,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surfaceRaised, surfaceContainerHighest = c.surfaceRaised,
            outline = c.borderStrong, outlineVariant = c.border, error = c.danger, onError = c.background,
            inverseSurface = c.surfaceRaised, inverseOnSurface = c.text, inversePrimary = c.accentText,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.text,
            secondary = c.accentText, onSecondary = c.onAccent,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text, surfaceVariant = c.surface, onSurfaceVariant = c.textSecondary,
            surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surfaceRaised, surfaceContainerHighest = c.surfaceRaised,
            outline = c.borderStrong, outlineVariant = c.border, error = c.danger, onError = c.background,
            inverseSurface = c.surfaceRaised, inverseOnSurface = c.text, inversePrimary = c.accentText,
        )
    }
    val selection = remember(c) { TextSelectionColors(handleColor = c.accent, backgroundColor = c.accent.copy(alpha = 0.30f)) }
    CompositionLocalProvider(LocalArancio provides c, LocalTextSelectionColors provides selection) {
        MaterialTheme(colorScheme = scheme, typography = ArancioTypography, shapes = ArancioShapes) {
            // the colour of every text and icon that names none: the text of the theme, light on the dark one. Without
            // it what is drawn outside a Scaffold or a Surface (custom dialogs, the music player, the lock screen)
            // stays black, unreadable on the dark theme
            CompositionLocalProvider(LocalContentColor provides c.text, content = content)
        }
    }
}

/* Private: system bars with icons that read on the ground of the app, and the window in the same colour. */
private fun ComponentActivity.showBars(dark: Boolean, ground: Color) {
    val clear = android.graphics.Color.TRANSPARENT
    val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    window.setBackgroundDrawable(ColorDrawable(ground.toArgb()))
}

object Arancio {
    val colors: ArancioColors
        @Composable get() = LocalArancio.current
}
