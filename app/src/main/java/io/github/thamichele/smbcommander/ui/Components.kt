/*
 * Components.kt - the shared pieces of every screen: header, buttons, cards, dialogs, fields
 *
 * Built on the Arancio UI tokens of the theme, so every screen looks the same. Stateless where possible: the screens
 * hold the state.
 *
 * Version: 1.30.0
 */
package io.github.thamichele.smbcommander.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.data.ThumbnailCache
import io.github.thamichele.smbcommander.ui.theme.Arancio
import io.github.thamichele.smbcommander.ui.theme.ArancioColors
import io.github.thamichele.smbcommander.ui.theme.ArancioShape
import io.github.thamichele.smbcommander.ui.theme.ArancioType
import kotlin.math.roundToInt

/**
 * Room between a bar (the header, the bottom bar) and the content next to it: the content never touches a bar
 * (rule 4.1 of the Arancio UI rules). Put on the container that scrolls, never on its first child.
 */
val CONTENT_GAP = 16.dp

/** Thickness of the line under the header. */
private val HEADER_LINE = 1.dp

/** Left margin of every page: the line of the title starts there. */
private val HEADER_MARGIN = 16.dp

/** The buttons reach closer to the edge than the texts: their own padding does the rest. */
private val HEADER_ROW_MARGIN = 4.dp

/**
 * PageHeader() - the header of every page: one thin line of title, one row of buttons
 * @param context the grey words before the title on its line (a path, "Album"); empty for none
 * @param title the name of the page, at the end of the line
 * @param navigation the back or close button, first on the left of the row of the buttons, or null
 * @param collapse when not null, the line of the title slides away with the scroll and only the row of the buttons stays
 * @param tabs the buttons that choose what the page shows (Foto/Video/Album, the sorting), on the left of the row
 * @param actions the buttons of the page, on the right of the row
 *
 * The header is as low as it can be and the same on every page and at every
 * screen size: context and title share one line, the buttons one row under
 * it; see [ToolRow]. A line too long for the page (a deep path) shows its end,
 * where the title is, and scrolls sideways to the rest: nothing is cut.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun PageHeader(
    context: String,
    title: String,
    navigation: (@Composable () -> Unit)? = null,
    collapse: CollapsingHeaderState? = null,
    tabs: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
) {
    val c = Arancio.colors
    // the bar of the rules: white ground and a thin line under it, on which the underline of the chosen tab sits
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.surface)
            .drawBehind {
                val line = HEADER_LINE.toPx()
                drawRect(c.border, topLeft = Offset(0f, size.height - line), size = size.copy(height = line))
            }
            .padding(top = 8.dp),
    ) {
        if (collapse != null) {
            CollapsibleBox(collapse) { HeaderLine(context, title) }
        } else {
            HeaderLine(context, title)
        }
        Box(Modifier.padding(horizontal = HEADER_ROW_MARGIN)) {
            ToolRow(
                tabs = {
                    navigation?.invoke()
                    tabs()
                },
                actions = actions,
            )
        }
    }
}

/* Private: context in grey and title after it, on one line opened on its end and scrolling to the rest. */
@Composable
private fun HeaderLine(context: String, title: String) {
    // a new page starts again from the end of its line; the largest value is brought back to the real end at layout
    val scroll = key(context, title) { rememberScrollState(Int.MAX_VALUE) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = HEADER_MARGIN, vertical = 2.dp),
    ) {
        if (context.isNotEmpty()) {
            Text(
                "$context / ",
                style = MaterialTheme.typography.bodySmall,
                color = Arancio.colors.textSecondary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
    }
}

/** Room between the choices on the left and the actions on the right of a [ToolRow], when they have to shrink. */
private val TOOL_ROW_GAP = 8.dp

/**
 * ToolRow() - one row of icon buttons: choices on the left, actions on the right
 * @param tabs the buttons on the left; each direct child is one button
 * @param actions the buttons on the right; each direct child is one button
 *
 * The row never wraps and never cuts a button: when the buttons do not fit
 * at their size they all get the same narrower share of the width.
 *
 * Context: composable.
 * Return: nothing; a row with no button has no height.
 */
@Composable
fun ToolRow(tabs: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Layout(contents = listOf(tabs, actions), modifier = Modifier.fillMaxWidth()) { (tabMeasurables, actionMeasurables), constraints ->
        val count = tabMeasurables.size + actionMeasurables.size
        if (count == 0) return@Layout layout(constraints.maxWidth, 0) {}
        val gap = if (tabMeasurables.isEmpty() || actionMeasurables.isEmpty()) 0 else TOOL_ROW_GAP.roundToPx()
        val share = ((constraints.maxWidth - gap) / count).coerceAtLeast(0)
        val each = Constraints(maxWidth = share)
        val left = tabMeasurables.map { it.measure(each) }
        val right = actionMeasurables.map { it.measure(each) }
        val height = (left + right).maxOf { it.height }
        layout(constraints.maxWidth, height) {
            var x = 0
            for (button in left) {
                button.placeRelative(x, (height - button.height) / 2)
                x += button.width
            }
            x = constraints.maxWidth - right.sumOf { it.width }
            for (button in right) {
                button.placeRelative(x, (height - button.height) / 2)
                x += button.width
            }
        }
    }
}

/**
 * CollapsingHeaderState - how much a header is shrunk by the scroll
 *
 * Give [connection] to Modifier.nestedScroll() on a parent of both the header
 * and the list: scrolling down shrinks the header a pixel at a time down to
 * the row of its buttons, scrolling up brings it back at once, wherever the
 * list is. Each part that can shrink (the title of a [PageHeader], a
 * [CollapsibleBox]) tells the state how many pixels it can give.
 */
@Stable
class CollapsingHeaderState {
    /** 0 = whole header shown, -[range] = shrunk to the buttons. */
    private var offset by mutableFloatStateOf(0f)
    private val parts = mutableStateMapOf<Any, Int>()

    private val range: Int get() = parts.values.sum()

    /** 0 = whole header, 1 = only the buttons left. */
    val fraction: Float get() = if (range == 0) 0f else (-offset / range).coerceIn(0f, 1f)

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val before = offset
            offset = (offset + available.y).coerceIn(-range.toFloat(), 0f)
            return Offset(0f, offset - before)
        }
    }

    /**
     * show() - brings the whole header back
     *
     * Return: nothing.
     */
    fun show() {
        offset = 0f
    }

    /**
     * report() - tells the state how many pixels a part can give when it shrinks
     * @param part the part, as rememberCollapsingPart gave it
     * @param pixels its full height
     *
     * Return: nothing; an unchanged height does not recompose.
     */
    internal fun report(part: Any, pixels: Int) {
        if (parts[part] != pixels) parts[part] = pixels
    }

    /**
     * forget() - takes away a part that left the screen
     * @param part the part
     *
     * Return: nothing.
     */
    internal fun forget(part: Any) {
        parts.remove(part)
    }
}

/**
 * rememberCollapsingHeaderState() - a [CollapsingHeaderState] kept across recompositions
 *
 * Return: the state.
 */
@Composable
fun rememberCollapsingHeaderState(): CollapsingHeaderState = remember { CollapsingHeaderState() }

/* Private: registers one shrinking part with the state for as long as it is on screen. */
@Composable
private fun rememberCollapsingPart(state: CollapsingHeaderState?): Any {
    val part = remember { Any() }
    if (state != null) {
        DisposableEffect(state, part) { onDispose { state.forget(part) } }
    }
    return part
}

/**
 * CollapsibleBox() - something under a header that disappears with the scroll (the tabs)
 * @param state the state shared with the header and the list
 * @param content what disappears
 *
 * It is only made shorter, clipped and faded: never squeezed.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun CollapsibleBox(state: CollapsingHeaderState, content: @Composable () -> Unit) {
    val part = rememberCollapsingPart(state)
    Layout(
        content = { Box(Modifier.graphicsLayer { alpha = 1f - state.fraction }) { content() } },
        modifier = Modifier.fillMaxWidth().clipToBounds(),
    ) { measurables, constraints ->
        val placed = measurables.first().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        state.report(part, placed.height)
        val shown = (placed.height * (1f - state.fraction)).roundToInt()
        layout(placed.width, shown) { placed.placeRelative(0, shown - placed.height) }
    }
}

/** Largest size of a button with an icon only, the same as the bar of the video player: easy to hit at arm's length. */
val TOOL_BUTTON_SIZE = 56.dp

/** Smallest size of the same button, on a narrow or much zoomed screen: still comfortable to touch. */
private val TOOL_BUTTON_MIN_SIZE = 40.dp

/** The icon takes half of its button. */
private const val TOOL_ICON_SHARE = 0.5f

/** How many buttons of the largest size a screen must hold side by side before they stop shrinking. */
private const val TOOL_BUTTONS_PER_WIDTH = 7.2f

/** Room around the buttons of a [ButtonBar]. */
private val BUTTON_BAR_PADDING = 4.dp

/**
 * toolButtonSize() - the size of the icon buttons on this screen
 *
 * The buttons follow the room there is: a narrow screen, a large display zoom
 * (which makes the screen narrower in dp) or a large text size (which makes the
 * titles next to them wider) all make them smaller, between 40 and 56 dp.
 *
 * Context: composable.
 * Return: the side of a [ToolButton].
 */
@Composable
@ReadOnlyComposable
fun toolButtonSize(): Dp {
    val width = LocalConfiguration.current.screenWidthDp
    val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    return (width / TOOL_BUTTONS_PER_WIDTH / textScale).dp.coerceIn(TOOL_BUTTON_MIN_SIZE, TOOL_BUTTON_SIZE)
}

/**
 * buttonBarHeight() - the whole height of a [ButtonBar] on this screen
 *
 * Context: composable.
 * Return: the height, buttons and room around them.
 */
@Composable
@ReadOnlyComposable
fun buttonBarHeight(): Dp = toolButtonSize() + BUTTON_BAR_PADDING * 2

/** Inside a text field the button fits the field's own slot instead. */
private val FIELD_BUTTON_SIZE = 48.dp
private val FIELD_ICON_SIZE = 24.dp

/** A button that does nothing right now stays visible, faded, as the kit says. */
private const val TOOL_DISABLED_ALPHA = 0.5f

/** Pressed: a little smaller for a moment, as every button of the kit. */
private const val TOOL_PRESSED_SCALE = 0.97f
private const val TOOL_PRESS_MS = 80

/* The floating button: a shadow of the main colour (the "sh-brand" of the rules), a little smaller while pressed. */
private val FAB_GLOW = 12.dp
private const val FAB_PRESSED_SCALE = 0.92f
private const val FAB_PRESS_MS = 200
private val FAB_ICON = 24.dp

/* The line under the chosen tab of a header: 2 thick, 8 in from the sides, growing from the left in 320 ms. */
private val TAB_LINE = 2.dp
private val TAB_LINE_INSET = 8.dp
private const val TAB_LINE_MS = 320
private val TabEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/* Private: draws the line under a chosen tab; grown is how much of it is drawn, from the left. */
private fun DrawScope.drawTabLine(color: Color, grown: Float) {
    val thick = TAB_LINE.toPx()
    val inset = TAB_LINE_INSET.toPx()
    val full = (size.width - 2 * inset).coerceAtLeast(0f)
    drawRoundRect(
        color,
        topLeft = Offset(inset, size.height - thick),
        size = Size(full * grown, thick),
        cornerRadius = CornerRadius(thick),
    )
}

/**
 * ToolButton() - the icon button of the whole app, in the style of the video player's bar
 * @param icon what the button shows
 * @param label what the button does, read aloud by TalkBack
 * @param onClick the action
 * @param tint colour of the icon: the main colour chosen in the settings, red for deleting
 * @param enabled false fades the button and ignores touches
 * @param isPrimary dark tinted background with a border in the main colour: the one action that matters most (Play)
 * @param isSelected the chosen tab of a header (Foto, a sorting, a filter): icon in the darker main colour and a
 *        line of the main colour under it, growing from the left
 * @param caption a short word under the icon ("10 s"), or null
 *
 * [toolButtonSize] wide (56dp where there is room, down to 40dp on a narrow or
 * zoomed screen) with an icon of half that and corners of 4 everywhere: in the headers, in the
 * viewer of photos and videos, in the rows of the lists and in the mini player.
 * The background stays dark; only the icon takes the main colour.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = Arancio.colors.accentIcon,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    isSelected: Boolean = false,
    caption: String? = null,
) {
    val colors = Arancio.colors
    val underline by animateFloatAsState(if (isSelected) 1f else 0f, tween(TAB_LINE_MS, easing = TabEasing), label = "tab")
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) TOOL_PRESSED_SCALE else 1f, tween(TOOL_PRESS_MS), label = "press")
    // icon-only buttons are round in the kit
    val shape = ArancioShape.round
    // dark background always: the tinted one of the kit for the primary, the raised surface while pressed
    val background = when {
        isPrimary -> colors.accentDeep
        isPressed -> colors.surfaceRaised
        else -> Color.Transparent
    }
    val size = toolButtonSize()
    Column(
        Modifier
            // a caption may need more height than a shrunk button has: the button grows, never cuts it
            .width(size)
            .heightIn(min = size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            // the round ground is only painted, never used to cut: a caption wider than the circle stays whole
            .background(background, shape)
            .then(if (isPrimary) Modifier.border(1.dp, colors.accentBorder, shape) else Modifier)
            .drawBehind { if (underline > 0f) drawTabLine(colors.accent, underline) }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else TOOL_DISABLED_ALPHA),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (isSelected && tint == colors.accentIcon) colors.accentText else tint,
            modifier = Modifier.size(size * TOOL_ICON_SHARE),
        )
        if (caption != null) {
            Text(
                caption,
                style = ArancioType.data,
                color = colors.textSecondary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.wrapContentWidth(unbounded = true),
            )
        }
    }
}

/**
 * PasswordField() - the password field of a NAS, with the eye that shows or hides what is typed
 * @param value the text typed
 * @param onChange called with the new text
 * @param isSaved a password is already saved: an empty field keeps it, and the label says so
 *
 * Context: composable; whether the password shows survives a rotation.
 * Return: nothing.
 */
@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, isSaved: Boolean) {
    var isShown by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(if (isSaved) "Password (vuota = quella salvata)" else "Password") },
        singleLine = true,
        shape = ArancioShape.control,
        colors = arancioFieldColors(),
        visualTransformation = if (isShown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
        trailingIcon = {
            FieldButton(
                if (isShown) AppIcons.EyeOff else AppIcons.Eye,
                if (isShown) "Nascondi password" else "Mostra password",
                { isShown = !isShown },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * FieldButton() - the icon button inside a text field (clear, show password)
 * @param icon what the button shows
 * @param label what the button does, read aloud by TalkBack
 * @param onClick the action
 *
 * Same look as [ToolButton] but sized to the field's own slot, so the field
 * keeps the height of the others.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun FieldButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(FIELD_BUTTON_SIZE)
            .clip(ArancioShape.round)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Arancio.colors.accentIcon, modifier = Modifier.size(FIELD_ICON_SIZE))
    }
}

/**
 * ButtonBar() - a bar of [ToolButton]s on the colour of the bars, like the one under a video
 * @param modifier where the bar goes
 * @param content the buttons, spread evenly over the width
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ButtonBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Arancio.colors.nav)
            .padding(horizontal = 8.dp, vertical = BUTTON_BAR_PADDING),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * Pill() - filter chip of the kit: filled when selected, outlined panel otherwise
 * @param text the label
 * @param selected the chip is on
 * @param onClick called on a tap
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Arancio.colors
    val shape = ArancioShape.control
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) c.text else c.surface)
            .then(if (selected) Modifier else Modifier.border(1.dp, c.border, shape))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) c.background else c.text,
        )
    }
}

/**
 * SectionLabel() - uppercase heading over a group of cards or settings
 * @param text the heading
 * @param modifier placement
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = ArancioType.section,
        color = Arancio.colors.textSecondary,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * Panel() - card or panel at level 0: no shadow, thin border
 * @param modifier placement
 * @param raised on the raised ground instead of the panel ground
 * @param padding space inside
 * @param spacing space between the children
 * @param content the children, in a column
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    padding: PaddingValues = PaddingValues(16.dp),
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Arancio.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(if (raised) c.surfaceRaised else c.surface, ArancioShape.card)
            .border(1.dp, c.border, ArancioShape.card)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/**
 * dialogPanel() - the look of a dialog at level 2: raised ground, strong border, deeper shadow
 * @param colors the tokens of the theme
 *
 * Return: the modifier with background, border and shadow.
 */
fun Modifier.dialogPanel(colors: ArancioColors): Modifier = this
    .shadow(16.dp, ArancioShape.dialog, ambientColor = colors.shadow, spotColor = colors.shadow)
    .background(colors.surfaceRaised, ArancioShape.dialog)
    .border(1.dp, colors.borderStrong, ArancioShape.dialog)

/** Lists in a card: 16 from the sides of the page, corners of a panel, one thin line around and between the rows. */
private val GROUP_MARGIN = 16.dp
private val GROUP_LINE = 1.dp
private val GROUP_CORNER = 14.dp

/**
 * groupedRow() - one row of a list drawn inside a card with the other rows (the "list" of the rules)
 * @param colors the tokens of the theme
 * @param isFirst the row on top: it gets the upper corners and the upper line
 * @param isLast the row at the bottom: it gets the lower corners and the lower line
 *
 * Each row draws its own piece of the card, so the list stays lazy: the outline of a middle row reaches past its
 * top and bottom edges, where it is cut away, and a line under it parts it from the next one.
 *
 * Return: the modifier with margin, ground, corners and lines.
 */
fun Modifier.groupedRow(colors: ArancioColors, isFirst: Boolean, isLast: Boolean): Modifier {
    val top = if (isFirst) GROUP_CORNER else 0.dp
    val bottom = if (isLast) GROUP_CORNER else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    return this
        .padding(horizontal = GROUP_MARGIN)
        .clip(shape)
        .background(colors.surface)
        .drawWithContent {
            drawContent()
            val line = GROUP_LINE.toPx()
            val above = if (isFirst) 0f else line
            val below = if (isLast) 0f else line
            val outline = shape.createOutline(Size(size.width, size.height + above + below), layoutDirection, this)
            // the stroke is centred on the edge and the clip keeps its inner half: twice as thick, one line seen
            translate(top = -above) { drawOutline(outline, colors.border, style = Stroke(line * 2)) }
            if (!isLast) drawRect(colors.border, Offset(0f, size.height - line), Size(size.width, line))
        }
}

/**
 * floating() - the look of a floating card at level 1 (toasts, transfer progress)
 * @param colors the tokens of the theme
 *
 * Return: the modifier with raised ground, strong border and small shadow.
 */
fun Modifier.floating(colors: ArancioColors): Modifier = this
    .shadow(6.dp, ArancioShape.card, ambientColor = colors.shadow, spotColor = colors.shadow)
    .background(colors.surfaceRaised, ArancioShape.card)
    .border(1.dp, colors.borderStrong, ArancioShape.card)

enum class ButtonKind { Primary, Secondary, Ghost, Danger, Tinted }

/**
 * ArancioButton() - button of the kit, in one of its kinds
 * @param onClick called on a tap
 * @param modifier placement
 * @param kind Primary, Secondary, Ghost or Danger
 * @param enabled false draws it at half opacity and ignores taps
 * @param contentPadding space inside, or null for the kit's own
 * @param content icon and label, in a row
 *
 * Pressed at a slightly smaller scale; at least 48dp of touch target.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    contentPadding: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val c = Arancio.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(80), label = "press")
    val (container, content2, border) = when (kind) {
        ButtonKind.Primary -> Triple(if (pressed) c.accentHover else c.accentButton, c.onAccent, null)
        ButtonKind.Secondary -> Triple(c.surfaceRaised, c.text, c.borderStrong)
        ButtonKind.Ghost -> Triple(Color.Transparent, c.text, null)
        ButtonKind.Danger -> Triple(c.dangerSoft, c.danger, c.dangerBorder)
        ButtonKind.Tinted -> Triple(c.accentDeep, c.accentText, c.accentBorder)
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ArancioShape.control,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content2,
            disabledContainerColor = container,
            disabledContentColor = content2,
        ),
        border = border?.let { BorderStroke(1.dp, it) },
        contentPadding = contentPadding ?: PaddingValues(horizontal = if (kind == ButtonKind.Ghost) 12.dp else 16.dp),
        interactionSource = interaction,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .alpha(if (enabled) 1f else 0.5f),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = if (kind == ButtonKind.Primary) FontWeight.SemiBold else FontWeight.Medium)) {
            content()
        }
    }
}

/**
 * PrimaryButton() - the filled button of the main action
 * @param onClick called on a tap
 * @param modifier placement
 * @param enabled false ignores taps
 * @param content icon and label
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    ArancioButton(onClick, modifier, ButtonKind.Primary, enabled, content = content)

/**
 * SecondaryButton() - the raised grey button of a second action
 * @param onClick called on a tap
 * @param modifier placement
 * @param enabled false ignores taps
 * @param content icon and label
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun SecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    ArancioButton(onClick, modifier, ButtonKind.Secondary, enabled, content = content)

/**
 * GhostButton() - the button without ground, for minor actions
 * @param onClick called on a tap
 * @param modifier placement
 * @param enabled false ignores taps
 * @param content icon and label
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun GhostButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    ArancioButton(onClick, modifier, ButtonKind.Ghost, enabled, content = content)

/**
 * DangerButton() - the red button of an action that deletes
 * @param onClick called on a tap
 * @param modifier placement
 * @param enabled false ignores taps
 * @param content icon and label
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun DangerButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    ArancioButton(onClick, modifier, ButtonKind.Danger, enabled, content = content)

/**
 * AccentFab() - the main action of a page: 56 wide with corners of 20, a gradient of the main colour
 * @param icon what the button shows
 * @param label what the button does, read aloud by TalkBack
 * @param onClick the action
 * @param modifier where the button goes
 *
 * The gradient goes from the main colour to its darker shade, with the icon in the colour that reads on it, and
 * the button floats on a shadow of the main colour. Pressed, it shrinks a little.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun AccentFab(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arancio.colors
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) FAB_PRESSED_SCALE else 1f, tween(FAB_PRESS_MS), label = "fab")
    val gradient = remember(c) { Brush.linearGradient(listOf(c.accent, c.accentGradientEnd)) }
    FloatingActionButton(
        onClick = onClick,
        containerColor = Color.Transparent,
        contentColor = c.onAccent,
        shape = ArancioShape.fab,
        // the depth comes from the tinted shadow of the rules, not from the grey shadow of Material
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        interactionSource = interaction,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = FAB_GLOW.toPx()
                shape = ArancioShape.fab
                ambientShadowColor = c.accent
                spotShadowColor = c.accent
            }
            .background(gradient, ArancioShape.fab),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(FAB_ICON))
    }
}

/**
 * ArancioMenu() - dropdown menu at level 1: raised ground, strong border, small shadow
 * @param expanded the menu is open
 * @param onDismissRequest called when the user taps outside
 * @param content the entries
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Arancio.colors
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = ArancioShape.menu,
        containerColor = c.surfaceRaised,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, c.borderStrong),
        content = content,
    )
}

/**
 * ArancioMenuItem() - one entry of an [ArancioMenu]
 * @param icon the icon, or null
 * @param label the text
 * @param danger a destructive entry, in red
 * @param active the entry in use, on the main colour
 * @param onClick called on a tap
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioMenuItem(icon: ImageVector?, label: String, danger: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    val c = Arancio.colors
    val color = when {
        danger -> c.danger
        active -> c.accentText
        else -> c.text
    }
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyLarge, color = color) },
        leadingIcon = if (icon != null) {
            { Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp)) }
        } else null,
        trailingIcon = if (active) {
            { Icon(AppIcons.Check, contentDescription = "Attivo", tint = color, modifier = Modifier.size(18.dp)) }
        } else null,
        onClick = onClick,
        modifier = Modifier
            .padding(horizontal = 6.dp)
            .clip(ArancioShape.control)
            .background(if (active) c.accentTint else Color.Transparent)
            .heightIn(min = 44.dp),
    )
}

/**
 * ArancioSnackbarHost() - the toasts of the kit: a raised card from the bottom
 * @param state the host state the screens post messages to
 * @param modifier placement
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val c = Arancio.colors
    SnackbarHost(state, modifier) { data ->
        Snackbar(
            data,
            shape = ArancioShape.menu,
            containerColor = c.surfaceRaised,
            contentColor = c.text,
            actionColor = c.accentText,
            actionContentColor = c.accentText,
            dismissActionContentColor = c.textSecondary,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .border(1.dp, c.borderStrong, ArancioShape.menu),
        )
    }
}

/**
 * ArancioProgress() - progress bar of the kit: round ends, on the border grey
 * @param fraction how much is done, 0..1; null runs indeterminate
 * @param modifier placement
 * @param color the colour of the bar
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ArancioProgress(fraction: Float?, modifier: Modifier = Modifier, color: Color = Arancio.colors.accent) {
    val c = Arancio.colors
    val m = modifier.fillMaxWidth().height(6.dp)
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = m,
            color = color,
            trackColor = c.border,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(modifier = m, color = color, trackColor = c.border, strokeCap = StrokeCap.Round, gapSize = 0.dp)
    }
}

/**
 * arancioSwitchColors() - the colours of a switch of the kit
 *
 * Context: composable.
 * Return: the colours, the main one when on.
 */
@Composable
fun arancioSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = Arancio.colors.accent,
    checkedThumbColor = Arancio.colors.onAccent,
    checkedBorderColor = Arancio.colors.accent,
    uncheckedTrackColor = Arancio.colors.surfaceRaised,
    uncheckedThumbColor = Arancio.colors.textSecondary,
    uncheckedBorderColor = Arancio.colors.borderStrong,
)

/**
 * rememberShimmer() - the slow sheen of a loading placeholder, the only looping animation the kit allows
 *
 * Context: composable.
 * Return: the brush to paint the grey bars with.
 */
@Composable
fun rememberShimmer(): Brush {
    val c = Arancio.colors
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -400f,
        targetValue = 400f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
        label = "shimmer-x",
    )
    return Brush.linearGradient(
        colors = listOf(c.surfaceRaised, c.border, c.surfaceRaised),
        start = Offset(x, 0f),
        end = Offset(x + 800f, 0f),
    )
}

/** Room above and below each row of a [SkeletonList]. */
private val SKELETON_ROW_ROOM = 8.dp

/**
 * SkeletonList() - rows of a list that is still loading: tile, name and details as grey bars
 * @param modifier placement
 * @param rows how many rows
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun SkeletonList(modifier: Modifier = Modifier, rows: Int = 8) {
    val brush = rememberShimmer()
    // each row has 8 of room of its own: with these 8 the first tile stands CONTENT_GAP under the header
    Column(modifier.fillMaxSize().padding(top = CONTENT_GAP - SKELETON_ROW_ROOM)) {
        repeat(rows) { i ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = SKELETON_ROW_ROOM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp).background(brush, RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(if (i % 3 == 0) 0.62f else if (i % 3 == 1) 0.48f else 0.7f).height(14.dp).background(brush, ArancioShape.control))
                    Box(Modifier.fillMaxWidth(0.32f).height(10.dp).background(brush, ArancioShape.control))
                }
            }
        }
    }
}

/**
 * SkeletonGrid() - squares of a photo grid that is still loading
 * @param modifier placement
 * @param columns squares per row
 * @param rows how many rows
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun SkeletonGrid(modifier: Modifier = Modifier, columns: Int = 4, rows: Int = 6) {
    val brush = rememberShimmer()
    Column(modifier.fillMaxSize().padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(0.3f).height(14.dp).background(brush, ArancioShape.control))
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(columns) { Box(Modifier.weight(1f).aspectRatio(1f).background(brush)) }
            }
        }
    }
}

/**
 * EmptyState() - empty screen or list: icon on a bordered tile, a title, a line of help and maybe one action
 * @param icon the icon
 * @param title what is empty
 * @param text a line of help, or null
 * @param modifier placement
 * @param action a button, or null
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val c = Arancio.colors
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(64.dp).background(c.surface, ArancioShape.card).border(1.dp, c.border, ArancioShape.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

enum class NoticeKind { Info, Success, Warning, Error }

private class NoticeStyle(val icon: ImageVector, val tint: Color, val ground: Color, val edge: Color)

/**
 * Notice() - notice of the kit: icon, bold line and explanation on a tinted ground
 * @param kind info, success, warning or error
 * @param title the bold line
 * @param text the explanation, or null
 * @param modifier placement
 * @param action a button, or null
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun Notice(
    kind: NoticeKind,
    title: String,
    text: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val c = Arancio.colors
    val style = when (kind) {
        NoticeKind.Info -> NoticeStyle(AppIcons.Info, c.accentText, c.accentDeep, c.accentBorder)
        NoticeKind.Success -> NoticeStyle(AppIcons.Check, c.success, c.successSoft, c.successBorder)
        NoticeKind.Warning -> NoticeStyle(AppIcons.Alert, c.warning, c.surfaceRaised, c.borderStrong)
        NoticeKind.Error -> NoticeStyle(AppIcons.Alert, c.danger, c.dangerSoft, c.dangerBorder)
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(style.ground, shape)
            .border(1.dp, style.edge, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(style.icon, contentDescription = null, tint = style.tint, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.text)
                if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        action?.invoke()
    }
}

/** The tile of a kind: its colour at 16% under the icon, corners of 12 as the "list lead" of the rules. */
private const val KIND_TILE_ALPHA = 0.16f
private val KindTileShape = RoundedCornerShape(12.dp)

/**
 * KindTile() - square tile with the icon of an entry's kind, tinted by category
 * @param entry the file or folder
 * @param size side of the tile
 * @param iconSize side of the icon
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun KindTile(entry: RemoteEntry, size: Dp, iconSize: Dp = 22.dp) {
    val (icon, tint) = kindOf(entry)
    Box(
        Modifier.size(size).background(tint.copy(alpha = KIND_TILE_ALPHA), KindTileShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/**
 * kindOf() - the icon and the colour of an entry's kind
 * @param entry the file or folder
 *
 * Return: the icon and its tint.
 */
@Composable
fun kindOf(entry: RemoteEntry): Pair<ImageVector, Color> {
    val c = Arancio.colors
    return when {
        entry.isDirectory -> AppIcons.Folder to c.folder
        entry.extension in ThumbnailCache.IMAGE_EXTENSIONS -> AppIcons.Image to c.image
        entry.extension in VIDEO -> AppIcons.Video to c.media
        entry.extension in AUDIO -> AppIcons.Music to c.media
        entry.extension in ARCHIVE -> AppIcons.Archive to c.textSecondary
        entry.extension in DOCUMENT -> AppIcons.Document to c.document
        else -> AppIcons.File to c.textSecondary
    }
}

// the formats the viewer plays, plus a few the icon alone covers
private val VIDEO = ThumbnailCache.VIDEO_EXTENSIONS + setOf("avi", "wmv", "ts")
private val AUDIO = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma")
private val ARCHIVE = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso")
private val DOCUMENT = setOf(
    "pdf", "txt", "md", "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp",
    "json", "xml", "html", "log", "ini", "conf", "yml", "yaml",
)

/**
 * entryDetails() - the grey line under an entry's name
 * @param entry the file or folder
 *
 * Context: composable.
 * Return: size and date for a file, the date alone for a folder.
 */
@Composable
fun entryDetails(entry: RemoteEntry): String {
    val context = LocalContext.current
    val date = if (entry.modified > 0) {
        DateUtils.formatDateTime(
            context,
            entry.modified,
            if (DateUtils.isToday(entry.modified)) DateUtils.FORMAT_SHOW_TIME
            else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR,
        ).let { if (DateUtils.isToday(entry.modified)) "oggi $it" else it }
    } else ""
    val kind = if (entry.isDirectory) "Cartella" else Formatter.formatShortFileSize(context, entry.size)
    return listOf(kind, date).filter { it.isNotEmpty() }.joinToString(" · ")
}

/**
 * ErrorCard() - card for an error with a way out
 * @param text what went wrong
 * @param action the label of the button
 * @param onAction called on a tap of the button
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ErrorCard(text: String, action: String, onAction: () -> Unit) {
    Notice(NoticeKind.Error, text, modifier = Modifier.padding(16.dp)) {
        SecondaryButton(onClick = onAction) { Text(action) }
    }
}

/**
 * arancioFieldColors() - the colours of a text field of the kit: main colour when focused
 *
 * Context: composable.
 * Return: the colours.
 */
@Composable
fun arancioFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Arancio.colors.accent,
    unfocusedBorderColor = Arancio.colors.borderStrong,
    disabledBorderColor = Arancio.colors.border,
    errorBorderColor = Arancio.colors.danger,
    focusedLabelColor = Arancio.colors.accentText,
    unfocusedLabelColor = Arancio.colors.textSecondary,
    focusedLeadingIconColor = Arancio.colors.textSecondary,
    unfocusedLeadingIconColor = Arancio.colors.textSecondary,
    focusedTrailingIconColor = Arancio.colors.textSecondary,
    unfocusedTrailingIconColor = Arancio.colors.textSecondary,
    focusedPlaceholderColor = Arancio.colors.textSecondary,
    unfocusedPlaceholderColor = Arancio.colors.textSecondary,
    cursorColor = Arancio.colors.accent,
    focusedContainerColor = Arancio.colors.background,
    unfocusedContainerColor = Arancio.colors.background,
    selectionColors = TextSelectionColors(handleColor = Arancio.colors.accent, backgroundColor = Arancio.colors.accent.copy(alpha = 0.30f)),
)

/**
 * NameDialog() - dialog asking for a file or folder name
 * @param title the title
 * @param initial the name to start from
 * @param confirm the label of the button
 * @param onDismiss called when the user gives up
 * @param onConfirm called with the name typed
 *
 * The part before the extension is preselected.
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val stem = initial.lastIndexOf('.').takeIf { it > 0 } ?: initial.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, stem))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Arancio.colors.surfaceRaised,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                shape = ArancioShape.control,
                colors = arancioFieldColors(),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            PrimaryButton(
                onClick = { onConfirm(value.text) },
                enabled = value.text.isNotBlank(),
            ) { Text(confirm) }
        },
        dismissButton = { GhostButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/**
 * ConfirmDialog() - dialog asking to confirm an action
 * @param title the question
 * @param text what will happen
 * @param confirm the label of the button
 * @param danger the action deletes: the button is red
 * @param onDismiss called when the user gives up
 * @param onConfirm called when the user confirms
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    danger: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Arancio.colors.surfaceRaised,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            ArancioButton(onClick = onConfirm, kind = if (danger) ButtonKind.Danger else ButtonKind.Primary) { Text(confirm) }
        },
        dismissButton = { GhostButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/**
 * SelectedMark() - tick in the corner of a selected entry
 * @param modifier placement
 * @param size side of the mark
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun SelectedMark(modifier: Modifier, size: Dp = 22.dp) {
    val c = Arancio.colors
    Box(modifier.size(size).background(c.accent, CircleShape).border(1.5.dp, c.background, CircleShape), contentAlignment = Alignment.Center) {
        Icon(AppIcons.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(size * 0.64f))
    }
}

/**
 * VideoBadge() - small play mark on the thumbnail of a video
 * @param modifier placement
 * @param size side of the mark
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun VideoBadge(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Box(modifier.size(size).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(AppIcons.Play, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}
