// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * FolderPreviewsTest.kt - tests of the pictures chosen for a folder in the block view
 *
 * Version: 1.33.0
 */
package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderPreviewsTest {
    private var time = 0L
    private val previews = FolderPreviews(
        rankOf = {
            when (it.extension) {
                "jpg" -> FolderPreviews.RANK_PHOTO
                "mp4" -> FolderPreviews.RANK_VIDEO
                "mp3" -> FolderPreviews.RANK_OTHER
                else -> null
            }
        },
        now = { time },
    )
    private val listed = mutableListOf<String>()
    private val memory = FakeNasFileSystem()
    private val nas = object : NasFileSystem by memory {
        override fun list(share: String, path: String): List<RemoteEntry> {
            listed += path
            if (path.endsWith("vietata")) throw NasException("no")
            return memory.list(share, path)
        }
    }

    private fun folder(path: String, modified: Long = 0) = RemoteEntry("s", path, isDirectory = true, size = 0, modified = modified)

    private fun found(path: String) = previews.find(nas, folder(path)).map { it.name }

    @Test
    fun photosComeBeforeVideosInNaturalOrder() {
        for (name in listOf("a.mp4", "10.jpg", "9.jpg", "note.txt")) memory.put("s", "f/$name", "x")
        assertEquals(listOf("9.jpg", "10.jpg"), found("f"))
    }

    @Test
    fun songsGiveOneCoverAndOnlyWithoutPhotosOrVideos() {
        memory.put("s", "album/1.mp3", "x")
        memory.put("s", "album/2.mp3", "x")
        memory.put("s", "misto/1.mp3", "x")
        memory.put("s", "misto/cover.jpg", "x")
        assertEquals(listOf("1.mp3"), found("album"))
        assertEquals(listOf("cover.jpg"), found("misto"))
    }

    @Test
    fun hiddenFilesAreNeverShown() {
        memory.put("s", "f/.nascosta.jpg", "x")
        memory.put("s", "f/@eaDir/a.jpg", "x")
        assertEquals(emptyList<String>(), found("f"))
    }

    @Test
    fun folderOfFoldersShowsWhatIsInsideThemWithinALimit() {
        memory.put("s", "anno/01 vietata/a.jpg", "x")
        memory.put("s", "anno/02/b.jpg", "x")
        assertEquals(listOf("b.jpg"), found("anno"))
        listed.clear()
        for (i in 1..20) memory.put("s", "tanti/$i/testo.txt", "x")
        assertEquals(emptyList<String>(), found("tanti"))
        assertEquals(FolderPreviews.MAX_READS, listed.size)
    }

    @Test
    fun answerIsRememberedUntilTheFolderChangesOrTimePasses() {
        memory.put("s", "f/a.jpg", "x")
        assertNull(previews.known(folder("f")))
        found("f")
        assertEquals(listOf("a.jpg"), previews.known(folder("f"))?.map { it.name })
        assertNull(previews.known(folder("f", modified = 5)))
        time = 10 * 60_000L
        assertNull(previews.known(folder("f")))
    }

    @Test
    fun stoppedSearchIsNotRemembered() {
        memory.put("s", "f/a.jpg", "x")
        previews.find(nas, folder("f"), stopped = { true })
        assertNull(previews.known(folder("f")))
    }
}
