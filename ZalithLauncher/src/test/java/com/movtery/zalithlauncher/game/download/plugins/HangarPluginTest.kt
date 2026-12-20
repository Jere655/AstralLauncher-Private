package com.movtery.zalithlauncher.game.download.plugins

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HangarPluginTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesServerPluginSearchResponse() {
        val response = json.decodeFromString<HangarSearchResponse>(
            """
            {
              "pagination":{"count":1,"limit":20,"offset":0},
              "result":[{
                "id":12,
                "name":"ViaBackwards",
                "namespace":{"owner":"ViaVersion","slug":"ViaBackwards"},
                "description":"Protocol compatibility plugin",
                "supportedPlatforms":{"PAPER":["1.21"],"VELOCITY":["3.4"]},
                "stats":{"downloads":100},
                "settings":{"license":{"name":"GPL","type":"GPL"}}
              }]
            }
            """.trimIndent()
        )

        assertEquals(1, response.result.size)
        assertTrue(response.result.single().supportedPlatforms.containsKey("PAPER"))
        assertEquals("ViaBackwards", response.result.single().namespace.slug)
        assertEquals("GPL", response.result.single().settings?.license?.name)
    }

    @Test
    fun selectsOnlyDirectPaperOrVelocityJarDownloads() {
        val paper = HangarVersion(
            name = "1.0.0",
            downloads = mapOf(
                "PAPER" to HangarDownload(
                    fileInfo = HangarFileInfo("plugin.jar", sha256Hash = "abc"),
                    downloadUrl = "https://example.invalid/plugin.jar"
                )
            )
        )
        val velocity = HangarVersion(
            name = "2.0.0",
            downloads = mapOf(
                "WATERFALL" to HangarDownload(
                    fileInfo = HangarFileInfo("waterfall.jar"),
                    downloadUrl = "https://example.invalid/waterfall.jar"
                )
            )
        )

        assertEquals("plugin.jar", paper.paperOrVelocityDownload()?.fileInfo?.name)
        assertFalse(paper.paperOrVelocityDownload()?.downloadUrl.isNullOrBlank())
        assertEquals(null, velocity.paperOrVelocityDownload())
    }

    @Test
    fun acceptsRecognizedServerPluginDescriptors() {
        assertTrue(ServerPluginJarVerifier.isValid(createJar("plugin.yml")))
        assertTrue(ServerPluginJarVerifier.isValid(createJar("paper-plugin.yml")))
        assertTrue(ServerPluginJarVerifier.isValid(createJar("velocity-plugin.json")))
    }

    @Test
    fun rejectsFilesThatAreNotServerPluginJars() {
        assertFalse(ServerPluginJarVerifier.isValid(createJar("README.txt")))
        assertFalse(ServerPluginJarVerifier.isValid(File.createTempFile("not-a-jar-", ".tmp").apply {
            writeText("not zip")
        }))
    }

    private fun createJar(entryName: String): File {
        val file = File.createTempFile("server-plugin-", ".jar")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(entryName))
            zip.write("test".toByteArray())
            zip.closeEntry()
        }
        file.deleteOnExit()
        return file
    }
}
