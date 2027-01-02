// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * ViewerScreen.kt - photos and videos over the whole window, one at a time
 *
 * Shows the page MediaCenter is on. The bars are around the picture; in full screen they are over
 * it, and go away when the mouse rests.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import io.github.thamichele.smbcommander.core.RemoteEntry
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Listing
import io.github.thamichele.smbcommander.desktop.data.readable
import io.github.thamichele.smbcommander.desktop.media.MediaCenter
import io.github.thamichele.smbcommander.desktop.media.MpvPlayer
import io.github.thamichele.smbcommander.desktop.media.PhotoFile
import io.github.thamichele.smbcommander.desktop.media.isVideo
import io.github.thamichele.smbcommander.ui.AppIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import kotlin.math.pow

private const val BARS_TIMEOUT_MS = 3_000L

/* Time the desktop needs to take a window out of full screen. */
private const val LEAVE_MS = 300L
private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 8f
private const val DOUBLE_CLICK_ZOOM = 2.5f
private const val WHEEL_ZOOM = 1.2f
private val SMOOTH = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

/* The pointer over a video in full screen, once the bars are gone. */
private val NO_POINTER = PointerIcon(
    Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(), "nessuno")
)

/** The full screen of the window; leaving it gives back the window as it was. */
class Fullscreen(private val window: WindowState, private val scope: CoroutineScope) {
    private var before = WindowPlacement.Floating
    private var size = window.size
    private var position = window.position
    private var leaving: Job? = null
    val isOn: Boolean get() = window.placement == WindowPlacement.Fullscreen

    /**
     * toggle() - enters or leaves full screen
     *
     * Return: nothing.
     */
    fun toggle() {
        if (isOn) return leave()
        // still on the way out: the window is not yet as it was, what was noted the time before holds
        if (leaving?.isActive != true) {
            before = window.placement
            size = window.size
            position = window.position
        }
        leaving?.cancel()
        window.placement = WindowPlacement.Fullscreen
    }

    /**
     * leave() - gives back the window, if it is in full screen
     *
     * Return: nothing.
     */
    fun leave() {
        if (!isOn) return
        // a full screen turned straight into a maximized window stays full screen on Linux: first an ordinary window
        window.placement = WindowPlacement.Floating
        leaving = scope.launch {
            delay(LEAVE_MS)
            if (before == WindowPlacement.Floating) {
                window.size = size
                window.position = position
            } else {
                window.placement = before
            }
        }
    }
}

/**
 * ViewerScreen() - the photo or video open, if any, over everything else
 * @param model the app
 * @param fullscreen the full screen of the window
 * @param onDownload asks where to save the selected elements
 *
 * Return: nothing.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ViewerScreen(model: AppModel, fullscreen: Fullscreen, onDownload: () -> Unit) {
    val media = model.media
    val entry = media.viewed ?: return
    val player = media.video?.takeIf { entry.isVideo }
    var mouse by remember { mutableStateOf(Offset.Zero) }
    var isResting by remember { mutableStateOf(false) }
    var barHeights by remember { mutableStateOf(0 to 0) }
    val mayHide = fullscreen.isOn && player?.isPlaying != false
    LaunchedEffect(mayHide, mouse, entry) {
        isResting = false
        if (!mayHide) return@LaunchedEffect
        delay(BARS_TIMEOUT_MS)
        isResting = true
    }
    val room = with(LocalDensity.current) {
        if (fullscreen.isOn) PaddingValues() else PaddingValues(top = barHeights.first.toDp(), bottom = barHeights.second.toDp())
    }
    // the viewer is dark whatever the theme
    AppTheme(isDark = true) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerHoverIcon(if (isResting) NO_POINTER else PointerIcon.Default)
                // an event comes also when the picture changes under a mouse that stays still: only its place counts
                .onPointerEvent(PointerEventType.Move) { mouse = it.changes.first().position }
                // clicks stay here, they never reach the files underneath
                .pointerInput(Unit) { detectTapGestures {} },
        ) {
            Box(Modifier.fillMaxSize().padding(room).clipToBounds(), Alignment.Center) {
                if (player != null) VideoStage(player, fullscreen) else PhotoStage(model, entry)
            }
            if (!isResting) {
                Box(Modifier.onSizeChanged { barHeights = it.height to barHeights.second }) {
                    TopBar(model, entry, fullscreen.isOn, onDownload)
                }
                Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { barHeights = barHeights.first to it.height }) {
                    BottomBar(media, player, fullscreen)
                }
            }
        }
    }
}

@Composable
private fun TopBar(model: AppModel, entry: RemoteEntry, isFullscreen: Boolean, onDownload: () -> Unit) {
    val p = LocalPalette.current
    val media = model.media
    Row(Modifier.fillMaxWidth().background(p.raised).padding(6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        IconButton(media::closeViewer) { Icon(AppIcons.Back, "Torna ai file", tint = p.text) }
        Column(Modifier.weight(1f)) {
            Text(entry.name, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${media.page + 1} di ${media.pages.size} · ${Listing.size(entry.size)}",
                style = MaterialTheme.typography.bodySmall, color = p.textSecondary,
            )
        }
        // first of the icons: a click meant for the X must never land on it
        IconButton(model::discardViewed) { Icon(AppIcons.Delete, "Sposta nel cestino", tint = p.danger) }
        IconButton({ model.openOutside(entry) }) { Icon(AppIcons.OpenWith, "Apri con app di sistema", tint = p.text) }
        IconButton({
            model.click(entry, isCtrl = false, isShift = false)
            onDownload()
        }) { Icon(AppIcons.Download, "Scarica", tint = p.text) }
        // in a window this is the place of the X of the window itself
        if (isFullscreen) IconButton(media::closeViewer) { Icon(AppIcons.Close, "Chiudi", tint = p.text) }
    }
}

@Composable
private fun BottomBar(media: MediaCenter, player: MpvPlayer?, fullscreen: Fullscreen) {
    val p = LocalPalette.current
    val previous = { media.turn(-1) }.takeIf { media.page > 0 }
    val next = { media.turn(1) }.takeIf { media.page < media.pages.lastIndex }
    Column(Modifier.fillMaxWidth().background(p.raised).padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (player != null) SeekLine(player)
        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            if (player != null) {
                Transport(player, previous, next)
                Spacer(Modifier.weight(1f))
                TextButton({ player.changeFit(player.fit.next) }) { Text("Formato: ${player.fit.label}") }
                Volume(player)
            } else {
                IconButton({ previous?.invoke() }, enabled = previous != null) { Icon(AppIcons.Previous, "Precedente") }
                IconButton({ next?.invoke() }, enabled = next != null) { Icon(AppIcons.Next, "Successivo") }
            }
            IconButton(fullscreen::toggle) {
                Icon(if (fullscreen.isOn) AppIcons.FullscreenExit else AppIcons.Fullscreen, "Schermo intero", tint = p.text)
            }
        }
    }
}

/* A click pauses, a double click goes full screen. */
@Composable
private fun VideoStage(player: MpvPlayer, fullscreen: Fullscreen) {
    Canvas(
        Modifier.fillMaxSize().onSizeChanged { player.resize(it.width, it.height) }.pointerInput(player) {
            detectTapGestures(onDoubleTap = { fullscreen.toggle() }, onTap = { player.toggle() })
        },
    ) {
        player.frame?.let { drawFitted(it) }
    }
    val error = player.error
    if (error != null) Problem(error) else if (player.frame == null || player.isBuffering) CircularProgressIndicator()
}

/* The wheel zooms, a double click zooms in and out, dragging moves a photo zoomed in. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PhotoStage(model: AppModel, entry: RemoteEntry) {
    val loaded = rememberPhoto(model, entry)
    var zoom by remember(entry) { mutableStateOf(MIN_ZOOM) }
    var offset by remember(entry) { mutableStateOf(Offset.Zero) }
    fun zoomTo(wanted: Float) {
        zoom = wanted.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (zoom == MIN_ZOOM) offset = Offset.Zero
    }
    Canvas(
        Modifier.fillMaxSize()
            .onPointerEvent(PointerEventType.Scroll) { zoomTo(zoom * WHEEL_ZOOM.pow(-it.changes.first().scrollDelta.y)) }
            .pointerInput(entry) {
                detectTapGestures(onDoubleTap = { zoomTo(if (zoom > MIN_ZOOM) MIN_ZOOM else DOUBLE_CLICK_ZOOM) })
            }
            .pointerInput(entry) {
                detectDragGestures { _, drag ->
                    val image = loaded.image ?: return@detectDragGestures
                    val stage = Size(size.width.toFloat(), size.height.toFloat())
                    // limited before and after: a zoom out meanwhile may have brought the edges closer
                    offset = keepInside(keepInside(offset, image, stage, zoom) + drag, image, stage, zoom)
                }
            },
    ) {
        loaded.image?.let { drawFitted(it, zoom, offset) }
    }
    val error = loaded.error
    if (error != null) Problem(error) else if (loaded.image == null) CircularProgressIndicator()
}

private class LoadedPhoto(val image: Image? = null, val error: String? = null)

/* Reads the photo when it comes on the screen, and frees it when it leaves. */
@Composable
private fun rememberPhoto(model: AppModel, entry: RemoteEntry): LoadedPhoto {
    var loaded by remember(entry) { mutableStateOf(LoadedPhoto()) }
    LaunchedEffect(entry) {
        loaded = try {
            LoadedPhoto(runInterruptible(Dispatchers.IO) { model.readPhoto(entry) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadedPhoto(error = "Questa foto non si può mostrare qui. ${e.readable()}")
        }
    }
    DisposableEffect(loaded) {
        val image = loaded.image
        onDispose { image?.close() }
    }
    return loaded
}

@Composable
private fun Problem(text: String) {
    Text(text, Modifier.padding(32.dp), color = LocalPalette.current.text, textAlign = TextAlign.Center)
}

/* [offset] no further than where an edge of the picture meets the edge of the stage; zero along a side that fits. */
private fun keepInside(offset: Offset, image: Image, stage: Size, zoom: Float): Offset {
    val scale = minOf(stage.width / image.width, stage.height / image.height) * zoom
    val x = ((image.width * scale - stage.width) / 2).coerceAtLeast(0f)
    val y = ((image.height * scale - stage.height) / 2).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
}

/* Draws the whole picture as large as fits, then enlarged and moved as the user wants. */
private fun DrawScope.drawFitted(image: Image, zoom: Float = MIN_ZOOM, offset: Offset = Offset.Zero) {
    val scale = minOf(size.width / image.width, size.height / image.height) * zoom
    val shown = Size(image.width * scale, image.height * scale)
    val moved = keepInside(offset, image, size, zoom)
    val left = (size.width - shown.width) / 2 + moved.x
    val top = (size.height - shown.height) / 2 + moved.y
    val source = Rect.makeWH(image.width.toFloat(), image.height.toFloat())
    drawIntoCanvas {
        it.nativeCanvas.drawImageRect(image, source, Rect.makeXYWH(left, top, shown.width, shown.height), SMOOTH, null, true)
    }
}
