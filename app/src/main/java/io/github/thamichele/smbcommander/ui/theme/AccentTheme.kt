/*
 * AccentTheme.kt - the main colours the user can choose for app, widget and icon
 *
 * Only the main colour changes: greys, layout and status colours stay the same.
 *
 * Version: 1.29.0
 */
package io.github.thamichele.smbcommander.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The six brands of the Arancio UI rules (direttive-ui.md, 1.1): greys, layout and status colours stay the same,
 * only the main colour changes.
 *
 * [main] is the 500 of the brand (switches, progress, selection, icons), [button] fills primary buttons with
 * [onButton] text on it ("brand-solid" and "on-solid": white, dark only on yellow and green, where white does not
 * read), [hover] is the pressed shade of the button, [text] is coloured text on the dark ground ("brand-ink" dark),
 * [soft] the text of tags on the dark ground, [border] and [deep] the tinted outlines and grounds of the dark
 * theme, [light] coloured text on the light ground ("brand-ink" light), [gradientEnd] the 700 where the floating
 * button's gradient ends, [icon] icons on the dark ground (the 300 for violet, whose 500 does not read there).
 */
enum class AccentTheme(
    val label: String,
    val main: Color,
    val hover: Color,
    val text: Color,
    val soft: Color,
    val border: Color,
    val deep: Color,
    val light: Color,
    val button: Color,
    val gradientEnd: Color,
    val onButton: Color = Color.White,
    val icon: Color = main,
) {
    Arancio(
        "Arancio", Color(0xFFFE4C10), Color(0xFFB02D05), Color(0xFFFF7A4D), Color(0xFFFFC0A6), Color(0xFF73260B), Color(0xFF3A1C10),
        Color(0xFFD63A05), button = Color(0xFFD63A05), gradientEnd = Color(0xFFB02D05),
    ),
    Viola(
        "Viola", Color(0xFF6F00FF), Color(0xFF5B00D1), Color(0xFFA35CFF), Color(0xFFC08FFF), Color(0xFF3A1F6E), Color(0xFF1E1238),
        Color(0xFF6F00FF), button = Color(0xFF6F00FF), gradientEnd = Color(0xFF4800A6), icon = Color(0xFFA35CFF),
    ),
    Rosso(
        "Rosso", Color(0xFFF80000), Color(0xFF9F0000), Color(0xFFFF5555), Color(0xFFFF8888), Color(0xFF6E1414), Color(0xFF3A1010),
        Color(0xFFCA0000), button = Color(0xFFCA0000), gradientEnd = Color(0xFF9F0000),
    ),
    Giallo(
        "Giallo", Color(0xFFF5B800), Color(0xFFC79600), Color(0xFFFFD452), Color(0xFFFFE185), Color(0xFF6E5508), Color(0xFF33290A),
        Color(0xFF8A6700), button = Color(0xFFF5B800), gradientEnd = Color(0xFFC79600), onButton = Color(0xFF1A1512),
    ),
    Blu(
        "Blu", Color(0xFF3D8BFF), Color(0xFF004DBF), Color(0xFF99C2FF), Color(0xFFCCE0FF), Color(0xFF1F3F70), Color(0xFF14223A),
        Color(0xFF005BE3), button = Color(0xFF005BE3), gradientEnd = Color(0xFF005BE3),
    ),
    Verde(
        "Verde", Color(0xFF1FC46E), Color(0xFF199C58), Color(0xFF5AE59C), Color(0xFF86ECB7), Color(0xFF175C38), Color(0xFF12291D),
        Color(0xFF137743), button = Color(0xFF1FC46E), gradientEnd = Color(0xFF199C58), onButton = Color(0xFF1A1512),
    ),
}

/** The chosen main colour, remembered on the phone and shared by every screen of the app. */
object AccentStore {

    private const val PREFS = "appearance"
    private const val KEY = "accent"

    private val current = MutableStateFlow(AccentTheme.Arancio)
    @Volatile private var loaded = false

    /**
     * state() - the main colour chosen, as a flow the screens follow
     * @param context any context of the app
     *
     * Return: the flow.
     */
    fun state(context: Context): StateFlow<AccentTheme> {
        load(context)
        return current.asStateFlow()
    }

    /**
     * get() - the main colour chosen
     * @param context any context of the app
     *
     * Return: the colour.
     */
    fun get(context: Context): AccentTheme {
        load(context)
        return current.value
    }

    /**
     * set() - chooses the main colour of app, widget and icon
     * @param context any context of the app
     * @param theme the colour
     *
     * Return: nothing.
     */
    fun set(context: Context, theme: AccentTheme) {
        load(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.name).apply()
        current.value = theme
    }

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        val name = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        current.value = AccentTheme.entries.firstOrNull { it.name == name } ?: AccentTheme.Arancio
        loaded = true
    }
}

/**
 * The ground of the app, remembered on the phone: light unless the dark one is chosen in
 * Impostazioni > Aspetto. The system setting is not followed.
 */
object ThemeStore {

    private const val PREFS = "appearance"
    private const val KEY = "dark"

    private val current = MutableStateFlow(false)
    @Volatile private var loaded = false

    /**
     * state() - the chosen ground, to observe
     * @param context any context of the app
     *
     * Return: a flow that is true while the dark ground is chosen.
     */
    fun state(context: Context): StateFlow<Boolean> {
        load(context)
        return current.asStateFlow()
    }

    /**
     * set() - choose the ground
     * @param context any context of the app
     * @param dark true for the dark ground, false for the light one
     *
     * Return: nothing.
     */
    fun set(context: Context, dark: Boolean) {
        load(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, dark).apply()
        current.value = dark
    }

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        current.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        loaded = true
    }
}

/**
 * Shows the launcher icon of the chosen colour: one activity-alias per colour, only one of them enabled.
 * Called when the app goes to the background, because some launchers close an app whose entry changes
 * while it is open.
 */
object LauncherIcon {

    /**
     * sync() - shows the launcher icon in the main colour chosen
     * @param context any context of the app
     *
     * The new entry is turned on first, so there is never a moment without any launcher icon.
     *
     * Return: nothing.
     */
    fun sync(context: Context) {
        val wanted = AccentStore.get(context)
        val pm = context.packageManager
        // the new entry first, so there is never a moment without any launcher icon
        set(pm, context, wanted, true)
        AccentTheme.entries.filter { it != wanted }.forEach { set(pm, context, it, false) }
    }

    private fun set(pm: PackageManager, context: Context, theme: AccentTheme, enabled: Boolean) {
        val component = ComponentName(context.packageName, "io.github.thamichele.smbcommander.Launcher${theme.name}")
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (pm.getComponentEnabledSetting(component) == state) return
        pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }
}
