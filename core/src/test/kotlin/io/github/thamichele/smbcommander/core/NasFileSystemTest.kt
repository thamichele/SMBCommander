package io.github.thamichele.smbcommander.core

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class NasFileSystemTest {

    private val fake = FakeNasFileSystem()

    /* Folders exist here on their own, and [beforeCreate] plays another job working at the same time. */
    private inner class Folders(val beforeCreate: (String) -> Unit = {}) : NasFileSystem by fake {
        val made = mutableSetOf<String>()

        override fun stat(share: String, path: String): RemoteEntry? =
            if (path in made) RemoteEntry(share, path, true, 0, 0) else fake.stat(share, path)

        override fun createDirectory(share: String, path: String) {
            beforeCreate(path)
            if (!made.add(path)) throw NasException("collision")
        }
    }

    @Test
    fun makeDirsAcceptsAFolderMadeByAnotherJobMeanwhile() {
        lateinit var fs: Folders
        fs = Folders(beforeCreate = { if (it == "a") fs.made += it })
        fs.makeDirs("S", "a/b")
        assertEquals(setOf("a", "a/b"), fs.made)
    }

    @Test
    fun makeDirsStillReportsARealFailure() {
        val fs = Folders(beforeCreate = { throw NasException("denied") })
        try {
            fs.makeDirs("S", "a")
            fail("the folder was not created")
        } catch (e: NasException) {
            assertEquals("denied", e.message)
        }
    }

    @Test
    fun removeIfEmptyKeepsAFileThatArrivesAfterTheCheck() {
        val fs = object : NasFileSystem by fake {
            override fun stat(share: String, path: String) = RemoteEntry(share, path, true, 0, 0)
        }
        fake.beforeDelete = { fake.put("S", "dir/new.jpg", "photo") }
        fs.removeIfEmpty("S", "dir")
        assertEquals("photo", fake.read("S", "dir/new.jpg"))
    }
}
