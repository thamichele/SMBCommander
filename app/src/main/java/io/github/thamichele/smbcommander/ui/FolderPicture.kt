// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FolderPicture.kt - the folder of the block view, with the pictures inside it peeking out, as on Windows
 *
 * Only the drawing, with nothing of Android in it: the Linux app takes this same file (desktop/build.gradle.kts).
 * Which pictures, and how they are loaded, is the caller's business.
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp

/* Where the parts are, as fractions of the side of the square. */
private const val LEFT = 0.07f
private const val RIGHT = 0.93f
private const val TAB_TOP = 0.13f
private const val TAB_RIGHT = 0.44f
private const val BACK_TOP = 0.21f
private const val FRONT_TOP = 0.64f
private const val BOTTOM = 0.88f
private const val CORNER = 0.05f

/* How much darker the back is, and how much lighter the top of the front. */
private const val BACK_SHADE = 0.28f
private const val FRONT_LIGHT = 0.22f

/* A sheet inside the folder: fractions of the side, and degrees. */
private class Sheet(val left: Float, val top: Float, val width: Float, val height: Float, val turn: Float)

private val ONE = listOf(Sheet(left = 0.17f, top = 0.17f, width = 0.66f, height = 0.54f, turn = 0f))
private val TWO = listOf(
    Sheet(left = 0.12f, top = 0.20f, width = 0.46f, height = 0.50f, turn = -4f),
    Sheet(left = 0.42f, top = 0.16f, width = 0.46f, height = 0.52f, turn = 4f),
)

/**
 * FolderPicture() - a folder with up to two pictures standing in it
 * @param color the colour of the folder
 * @param count how many pictures there are; more than two are not drawn
 * @param modifier the place of the folder, a square
 * @param picture draws the picture with the given number, in the place the modifier gives it
 *
 * Context: composable.
 * Return: nothing.
 */
@Composable
fun FolderPicture(color: Color, count: Int, modifier: Modifier = Modifier, picture: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(modifier) {
        val side = minOf(maxWidth, maxHeight)
        Canvas(Modifier.size(side)) { drawBack(lerp(color, Color.Black, BACK_SHADE)) }
        val sheets = when (count) {
            0 -> emptyList()
            1 -> ONE
            else -> TWO
        }
        sheets.forEachIndexed { i, sheet ->
            val place = Modifier.offset(side * sheet.left, side * sheet.top).size(side * sheet.width, side * sheet.height)
            picture(i, place.rotate(sheet.turn))
        }
        Canvas(Modifier.size(side)) { drawFront(color) }
    }
}

/* The back of the folder, with its tab. */
private fun DrawScope.drawBack(color: Color) {
    val corner = CornerRadius(size.width * CORNER)
    val tab = Size(size.width * (TAB_RIGHT - LEFT), size.height * (FRONT_TOP - TAB_TOP))
    drawRoundRect(color, Offset(size.width * LEFT, size.height * TAB_TOP), tab, corner)
    val back = Size(size.width * (RIGHT - LEFT), size.height * (BOTTOM - BACK_TOP))
    drawRoundRect(color, Offset(size.width * LEFT, size.height * BACK_TOP), back, corner)
}

/* The front, which hides the foot of the pictures. */
private fun DrawScope.drawFront(color: Color) {
    val top = size.height * FRONT_TOP
    val bottom = size.height * BOTTOM
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(color, Color.White, FRONT_LIGHT), color), startY = top, endY = bottom),
        Offset(size.width * LEFT, top), Size(size.width * (RIGHT - LEFT), bottom - top), CornerRadius(size.width * CORNER),
    )
}
