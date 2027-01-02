// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * MediaKinds.kt - which files the app shows or plays by itself, told by their extension
 *
 * The same kinds as the Android app, plus the formats libmpv can read and a phone cannot.
 */
package io.github.thamichele.smbcommander.desktop.media

import io.github.thamichele.smbcommander.core.RemoteEntry

private val PHOTOS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "tif", "tiff")
private val VIDEOS = setOf("mp4", "m4v", "mov", "3gp", "mkv", "webm", "avi", "wmv", "mpg", "mpeg", "ts", "mts", "m2ts")
private val SONGS = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma")

/** A photo the viewer shows. */
val RemoteEntry.isPhoto: Boolean get() = extension.lowercase() in PHOTOS

/** A video the viewer plays. */
val RemoteEntry.isVideo: Boolean get() = extension.lowercase() in VIDEOS

/** A song the music player plays. */
val RemoteEntry.isSong: Boolean get() = extension.lowercase() in SONGS
