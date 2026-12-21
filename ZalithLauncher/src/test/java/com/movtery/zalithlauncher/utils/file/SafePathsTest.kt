package com.movtery.zalithlauncher.utils.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

class SafePathsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun assertRejected(root: File, path: String) {
        try {
            resolveInside(root, path)
            fail("Expected SecurityException for path: $path")
        } catch (_: SecurityException) {
            // expected
        }
        assertNull(resolveInsideOrNull(root, path))
    }

    @Test
    fun `normal relative paths resolve inside the root`() {
        val root = temp.newFolder("root")
        val target = resolveInside(root, "mods/example.jar")
        assertEquals(File(root.canonicalFile, "mods/example.jar").path, target.path)
        assertTrue(isInside(root, target))
    }

    @Test
    fun `tar slip traversal is rejected`() {
        val root = temp.newFolder("root")
        assertRejected(root, "../evil.jar")
        assertRejected(root, "../../mods/evil.jar")
        assertRejected(root, "lib/../../evil.jar")
        assertRejected(root, "..\\..\\evil.jar")
        assertRejected(root, "a/b/../../../evil")
    }

    @Test
    fun `absolute and windows paths are rejected`() {
        val root = temp.newFolder("root")
        assertRejected(root, "/storage/emulated/0/evil.jar")
        assertRejected(root, "\\evil.jar")
        assertRejected(root, "C:\\evil.jar")
        assertRejected(root, "C:/evil.jar")
        assertRejected(root, "")
        assertRejected(root, ".")
    }

    @Test
    fun `writing through a symlinked parent escaping the root is rejected`() {
        val root = temp.newFolder("root")
        val outside = temp.newFolder("outside")
        val link = File(root, "lib")
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        } catch (_: Exception) {
            return // filesystem without symlink support: nothing to verify here
        }
        assertRejected(root, "lib/evil.jar")
        assertFalse(File(outside, "evil.jar").exists())
    }

    @Test
    fun `link targets must stay inside the root`() {
        val root = temp.newFolder("root")
        val bin = File(root, "bin").apply { mkdirs() }
        // Legitimate JRE-style relative link within the tree.
        val dest = resolveLinkInside(root, bin, "../lib/libjvm.so")
        assertTrue(isInside(root, dest))
        for (bad in listOf("/etc/passwd", "../../outside.so", "C:\\evil.so")) {
            try {
                resolveLinkInside(root, bin, bad)
                fail("Expected SecurityException for link target: $bad")
            } catch (_: SecurityException) {
                // expected
            }
        }
    }

    @Test
    fun `archive root entries are recognised for skipping`() {
        for (root in listOf("", ".", "./", "././", "\\")) {
            assertTrue("expected root entry: '$root'", isArchiveRootEntry(root))
        }
        for (real in listOf("lib", "./lib", "../evil", "a/b.jar")) {
            assertFalse("not a root entry: '$real'", isArchiveRootEntry(real))
        }
    }

    @Test
    fun `safe file names are single segments only`() {
        assertEquals("example.jar", requireSafeFileName("example.jar"))
        for (bad in listOf("../evil.jar", "a/b.jar", "a\\b.jar", "..", ".", "", "C:evil")) {
            try {
                requireSafeFileName(bad)
                fail("Expected SecurityException for name: $bad")
            } catch (_: SecurityException) {
                // expected
            }
        }
    }

    @Test
    fun `bounded copy stops at the limit`() {
        val data = ByteArray(10_000) { 1 }
        val out = ByteArrayOutputStream()
        try {
            ByteArrayInputStream(data).copyToWithLimit(out, maxBytes = 1_000)
            fail("Expected IOException when exceeding the limit")
        } catch (_: IOException) {
            // expected
        }
        assertTrue(out.size() <= 1_000)
    }

    @Test
    fun `bounded read returns content under the limit and rejects over it`() {
        val data = "hello".toByteArray()
        assertEquals("hello", String(ByteArrayInputStream(data).readBytesWithLimit(16)))
        try {
            ByteArrayInputStream(data).readBytesWithLimit(4)
            fail("Expected IOException when exceeding the limit")
        } catch (_: IOException) {
            // expected
        }
    }
}
