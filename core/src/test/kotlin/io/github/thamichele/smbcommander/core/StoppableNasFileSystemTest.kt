package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.FilterInputStream
import java.util.concurrent.CancellationException

class StoppableNasFileSystemTest {

    private val nas = FakeNasFileSystem()
    private var stopped = false
    private val fs = StoppableNasFileSystem(nas) { stopped }

    @Test
    fun readsNormallyWhileRunning() {
        nas.put("home", "a.jpg", "photo")
        assertEquals("photo", fs.openRead("home", "a.jpg").use { it.readBytes() }.decodeToString())
    }

    @Test
    fun stopDuringTheUploadLeavesNothingBehind() {
        val photo = StoppableInputStream("photo".byteInputStream()) { stopped }
        stopped = true
        assertThrows(CancellationException::class.java) { EditSync.safeUpload(fs, "home", "Foto/a.jpg", 5, { photo }) }
        assertEquals(emptySet<String>(), nas.files.keys)
    }

    @Test
    fun stopDuringTheReadBackDeletesTheTemporaryFile() {
        // the bytes are all sent, then the run is stopped before the check of what arrived
        val photo = object : FilterInputStream("photo".byteInputStream()) {
            override fun close() {
                super.close()
                stopped = true
            }
        }
        assertThrows(CancellationException::class.java) {
            EditSync.safeUpload(fs, "home", "Foto/a.jpg", 5, { photo })
        }
        assertEquals(emptySet<String>(), nas.files.keys)
    }
}
