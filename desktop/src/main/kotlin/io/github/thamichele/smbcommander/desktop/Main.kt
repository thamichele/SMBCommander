// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * Main.kt - start of SMBCommander for Linux: the window, its shortcuts and the file choosers
 *
 * Only wiring: the state and the actions are in AppModel, the screens in ui.
 */
package io.github.thamichele.smbcommander.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.thamichele.smbcommander.desktop.data.Keyring
import io.github.thamichele.smbcommander.desktop.data.PrivateFiles
import io.github.thamichele.smbcommander.desktop.data.SettingsStore
import io.github.thamichele.smbcommander.desktop.data.VideoFrameReader
import io.github.thamichele.smbcommander.desktop.media.MediaCenter
import io.github.thamichele.smbcommander.desktop.media.MpvPlayer
import io.github.thamichele.smbcommander.desktop.media.VideoFrames
import io.github.thamichele.smbcommander.desktop.ui.AppDialog
import io.github.thamichele.smbcommander.desktop.ui.AppTheme
import io.github.thamichele.smbcommander.desktop.ui.ArchiveScreen
import io.github.thamichele.smbcommander.desktop.ui.BrowserScreen
import io.github.thamichele.smbcommander.desktop.ui.ConfirmDialog
import io.github.thamichele.smbcommander.desktop.ui.Fullscreen
import io.github.thamichele.smbcommander.desktop.ui.MusicScreen
import io.github.thamichele.smbcommander.desktop.ui.SEEK_STEP_MS
import io.github.thamichele.smbcommander.desktop.ui.SetupScreen
import io.github.thamichele.smbcommander.desktop.ui.ViewerScreen
import kotlinx.coroutines.launch
import java.awt.Component
import java.awt.Dimension
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.UIManager

private const val ICON_FILE = "/smbcommander.png"
private const val VOLUME_STEP = 0.05f

/* In a smaller window the music player and the sign-in would not fit. */
private const val MIN_WIDTH = 900
private const val MIN_HEIGHT = 600

/**
 * main() - starts the app
 * @param args "--version" prints the version and ends, without a window
 *
 * Return: nothing.
 */
fun main(args: Array<String>) {
    if ("--version" in args) return println("${Config.APP_NAME} ${Config.version}")
    // the file choosers of Swing look like those of the desktop
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val lock = lockInstance()
    if (lock == null) {
        JOptionPane.showMessageDialog(null, "${Config.APP_NAME} è già aperta.")
        return
    }
    lock.use { application { MainWindow() } }
}

/*
 * Two copies of the app would send the same changed files back twice. Null when another one is open; the lock ends
 * with the program, however it ends.
 */
private fun lockInstance(): FileLock? =
    RandomAccessFile(File(PrivateFiles.makeDir(Config.stateDir()), "lock"), "rw").channel.tryLock()

@Composable
private fun ApplicationScope.MainWindow() {
    val scope = rememberCoroutineScope()
    val model = remember {
        AppModel(
            scope, SettingsStore(Config.settingsDir()), Keyring(), Config.stateDir(),
            videoFrames = VideoFrameReader(VideoFrames::read),
        )
    }
    val searchFocus = remember { FocusRequester() }
    var isAsking by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }
    val quit = {
        isClosing = true
        scope.launch {
            // whatever goes wrong while closing, the window must go
            try {
                model.close()
            } finally {
                exitApplication()
            }
        }
        Unit
    }
    LaunchedEffect(Unit) { model.start() }
    val windowState = rememberWindowState(size = DpSize(1100.dp, 720.dp))
    val fullscreen = remember { Fullscreen(windowState, scope) }
    LaunchedEffect(model.media.viewed == null) { if (model.media.viewed == null) fullscreen.leave() }
    val icon = remember { Config::class.java.getResource(ICON_FILE)?.let { BitmapPainter(ImageIO.read(it).toComposeImageBitmap()) } }
    Window(
        onCloseRequest = { if (isClosing) Unit else if (model.jobs.isRunning) isAsking = true else quit() },
        state = windowState,
        title = if (isClosing) "${Config.APP_NAME}: chiusura…" else Config.APP_NAME,
        icon = icon,
        // before the field or button that has the keyboard: an arrow turns the page also after a click on a button
        onPreviewKeyEvent = { onCoverShortcut(it, model, fullscreen) },
        onKeyEvent = { onShortcut(it, model, searchFocus) },
    ) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(MIN_WIDTH, MIN_HEIGHT) }
        val upload = { model.upload(chooseFiles(window)) }
        val download = { chooseFolder(window)?.let(model::download) ?: Unit }
        AppTheme(model.settings.isDark) {
            Surface(Modifier.fillMaxSize()) {
                Box {
                    if (model.isConnected) BrowserScreen(model, searchFocus, upload, download) else SetupScreen(model)
                    if (model.archive.entry != null) ArchiveScreen(model)
                    if (model.media.isMusicOpen) MusicScreen(model.media)
                    ViewerScreen(model, fullscreen, download)
                    Notices(model, Modifier.align(Alignment.BottomCenter))
                    AppDialog(model)
                    if (isAsking) {
                        ConfirmDialog(
                            "Chiudere con i trasferimenti in corso?", "I trasferimenti non finiti si fermano.", "Chiudi",
                            { isAsking = false }, quit,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Notices(model: AppModel, modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    val notice = model.notice
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val answer = host.showSnackbar(notice.text, notice.undo?.let { "Annulla" }, duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) notice.undo?.invoke()
        if (model.notice === notice) model.notice = null
    }
    SnackbarHost(host, modifier)
}

/* Keys not already used by a text field. */
private fun onShortcut(event: KeyEvent, model: AppModel, searchFocus: FocusRequester): Boolean {
    if (event.type != KeyEventType.KeyDown || !model.isConnected || model.dialog != null || model.isCovered) return false
    val single = model.selection.singleOrNull()
    val action: (() -> Unit)? = when {
        event.isCtrlPressed -> when (event.key) {
            Key.A -> model::selectAll
            Key.C -> ({ model.copySelection(isMove = false) })
            Key.X -> ({ model.copySelection(isMove = true) })
            Key.V -> model::paste
            Key.F -> ({ searchFocus.requestFocus() })
            else -> null
        }
        event.isAltPressed -> when (event.key) {
            Key.DirectionLeft -> model::back
            Key.DirectionUp -> model::up
            else -> null
        }
        else -> when (event.key) {
            Key.Backspace -> model::up
            Key.F5 -> model::reload
            Key.Delete -> model::discardSelection
            Key.Escape -> model::clearSelection
            Key.F2 -> single?.let { { model.dialog = Dialog.Rename(it) } }
            Key.Enter -> single?.let { { model.open(it) } }
            else -> null
        }
    }
    action?.invoke()
    return action != null
}

/* Keys of what covers the list: the viewer, the music player, an archive. */
private fun onCoverShortcut(event: KeyEvent, model: AppModel, fullscreen: Fullscreen): Boolean {
    if (event.type != KeyEventType.KeyDown || model.dialog != null || event.isCtrlPressed || event.isAltPressed) return false
    val media = model.media
    val action: (() -> Unit)? = when {
        media.viewed != null -> viewerAction(event.key, media, fullscreen)
        media.isMusicOpen -> media.music?.let { playerAction(event.key, it) }
            ?: ({ media.isMusicOpen = false }).takeIf { event.key == Key.Escape }
        model.archive.entry != null -> model.archive::up.takeIf { event.key == Key.Escape || event.key == Key.Backspace }
        else -> null
    }
    action?.invoke()
    return action != null
}

private fun viewerAction(key: Key, media: MediaCenter, fullscreen: Fullscreen): (() -> Unit)? {
    val player = media.video?.takeIf { it.entry != null }
    return when (key) {
        Key.Escape -> if (fullscreen.isOn) fullscreen::leave else media::closeViewer
        Key.F, Key.F11 -> fullscreen::toggle
        Key.PageDown -> ({ media.turn(1) })
        Key.PageUp -> ({ media.turn(-1) })
        else -> if (player != null) playerAction(key, player) else when (key) {
            Key.DirectionRight -> ({ media.turn(1) })
            Key.DirectionLeft -> ({ media.turn(-1) })
            else -> null
        }
    }
}

private fun playerAction(key: Key, player: MpvPlayer): (() -> Unit)? = when (key) {
    Key.Spacebar -> player::toggle
    Key.DirectionRight -> ({ player.seekBy(SEEK_STEP_MS) })
    Key.DirectionLeft -> ({ player.seekBy(-SEEK_STEP_MS) })
    Key.DirectionUp -> ({ player.changeVolume(player.volume + VOLUME_STEP) })
    Key.DirectionDown -> ({ player.changeVolume(player.volume - VOLUME_STEP) })
    else -> null
}

private fun chooseFiles(parent: Component): List<File> {
    val chooser = JFileChooser().apply {
        dialogTitle = "Carica sul NAS"
        fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES
        isMultiSelectionEnabled = true
    }
    return if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFiles.toList() else emptyList()
}

private fun chooseFolder(parent: Component): File? {
    val chooser = JFileChooser().apply {
        dialogTitle = "Scarica in"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    }
    return if (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}
