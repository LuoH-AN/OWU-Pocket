package com.newoether.agora.owu

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OwuDirectoriesTest {
    @Test fun directoryRootsAndParentsNormalizePosixAndWindowsPaths() {
        val posix = OwuMachineDirectory.parse(jsonObject("cwd" to "/work/app".j(), "home" to "/home/u".j(), "root" to "/work".j()))
        assertTrue(posix.contains("/work/app"))
        assertFalse(posix.contains("/workspace"))
        assertEquals("/work", posix.parent("/work/app"))
        assertNull(posix.parent("/work"))
        assertEquals("/work/app", posix.initialPath(""))
        assertEquals("/work/app", posix.initialPath("/outside"))
        val windows = OwuMachineDirectory("C:\\Users\\u", "C:\\Users\\u", "C:\\")
        assertEquals("C:\\Users\\u", windows.initialPath("C:\\Users\\u"))
        assertEquals("C:/Users", windows.parent("C:\\Users\\u"))
    }

    @Test fun listingKeepsOnlyUniqueDirectoryEntries() {
        val raw = jsonObject(
            "entries" to JsonArray(listOf(
                jsonObject("name" to "src".j(), "type" to "directory".j()),
                jsonObject("name" to "README.md".j(), "type" to "file".j()),
                jsonObject("name" to "..".j(), "type" to "directory".j()),
                jsonObject("name" to "src".j(), "type" to "directory".j()),
            )),
            "writable" to JsonPrimitive(true),
        )
        val listing = OwuDirectoryListing.parse("/work", raw)
        assertEquals(listOf("src"), listing.directories)
        assertEquals(true, listing.writable)
        assertEquals("/work/src", listing.child("src"))
    }
}
