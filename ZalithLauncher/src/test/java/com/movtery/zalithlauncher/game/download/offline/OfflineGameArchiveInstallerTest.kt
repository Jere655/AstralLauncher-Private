/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.game.download.offline

import com.movtery.zalithlauncher.game.version.download.OfflineFileIndex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfflineGameArchiveInstallerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun installsCompleteVersionArchiveWithoutMissingDependencies() = runBlocking {
        val root = temporaryFolder.root
        val gameHome = File(root, "game")
        val archive = File(root, "complete.zip")
        val clientJar = "local minecraft client".toByteArray()
        val assetIndex = """{"objects":{}}""".toByteArray()
        val versionJson = versionManifest(
            id = "offline-test",
            clientSha1 = sha1(clientJar),
            assetIndexSha1 = sha1(assetIndex)
        )
        createArchive(
            archive,
            "versions/offline-test/offline-test.json" to versionJson,
            "versions/offline-test/offline-test.jar" to clientJar,
            "assets/indexes/test-assets.json" to assetIndex
        )

        val result = installer(root, gameHome).install(archive)

        assertEquals(listOf("offline-test"), result.versions)
        assertEquals(3, result.importedFiles)
        assertTrue(result.missingDependencies.isEmpty())
        assertTrue(File(gameHome, "versions/offline-test/offline-test.jar").isFile)
    }

    @Test
    fun reportsMissingClientJarPrecisely() = runBlocking {
        val root = temporaryFolder.root
        val gameHome = File(root, "game")
        val archive = File(root, "partial.zip")
        val assetIndex = """{"objects":{}}""".toByteArray()
        val versionJson = versionManifest(
            id = "offline-test",
            clientSha1 = sha1("missing client".toByteArray()),
            assetIndexSha1 = sha1(assetIndex)
        )
        createArchive(
            archive,
            "versions/offline-test/offline-test.json" to versionJson,
            "assets/indexes/test-assets.json" to assetIndex
        )

        val result = installer(root, gameHome).install(archive)

        assertEquals(
            listOf("versions/offline-test/offline-test.jar"),
            result.missingDependencies
        )
    }

    @Test
    fun rejectsPathTraversalBeforeWritingIntoGameHome() = runBlocking {
        val root = temporaryFolder.root
        val archive = File(root, "traversal.zip")
        createArchive(archive, "../../outside.txt" to "unsafe".toByteArray())

        try {
            installer(root, File(root, "game")).install(archive)
            throw AssertionError("Expected path traversal to be rejected.")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("path traversal"))
        }
        assertFalse(File(root, "outside.txt").exists())
    }

    @Test
    fun persistentIndexRestoresVerifiedFile() {
        val root = temporaryFolder.root
        val index = OfflineFileIndex(File(root, "cache/index.json"))
        val sourceDirectory = File(root, "installed")
        assertTrue(sourceDirectory.mkdirs() || sourceDirectory.isDirectory)
        val source = File(sourceDirectory, "library.jar").apply { writeText("verified library") }
        val target = File(root, "new-game/libraries/library.jar")
        val hash = sha1(source.readBytes())

        index.recordFiles(listOf(source))
        val reopenedIndex = OfflineFileIndex(File(root, "cache/index.json"))
        assertTrue(reopenedIndex.restoreIfCached(target, hash))
        assertEquals(source.readBytes().toList(), target.readBytes().toList())
        assertTrue(File(root, "cache/index.json").isFile)
    }

    private fun installer(root: File, gameHome: File) = OfflineGameArchiveInstaller(
        gameHome = gameHome,
        cacheIndex = OfflineFileIndex(File(root, "cache/index.json")),
        workDirectory = File(root, "work")
    )

    private fun versionManifest(id: String, clientSha1: String, assetIndexSha1: String): ByteArray =
        """
        {
          "id": "$id",
          "downloads": {"client": {"sha1": "$clientSha1"}},
          "assets": "test-assets",
          "assetIndex": {"id": "test-assets", "sha1": "$assetIndexSha1", "url": "file:///unused"},
          "libraries": []
        }
        """.trimIndent().toByteArray()

    private fun createArchive(archive: File, vararg entries: Pair<String, ByteArray>) {
        ZipOutputStream(archive.outputStream()).use { zip ->
            entries.forEach { (name, contents) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(contents)
                zip.closeEntry()
            }
        }
    }

    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1")
            .digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
