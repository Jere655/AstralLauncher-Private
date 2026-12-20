package com.movtery.zalithlauncher.game.download.plugins

import java.io.File
import java.util.zip.ZipFile

object ServerPluginJarVerifier {
    private val descriptorNames = setOf(
        "plugin.yml",
        "paper-plugin.yml",
        "velocity-plugin.json"
    )

    fun isValid(jar: File): Boolean {
        if (!jar.isFile) return false
        return try {
            ZipFile(jar).use { archive ->
                val names = archive.entries().asSequence().map { it.name.lowercase() }.toSet()
                names.any { descriptorNames.contains(it) }
            }
        } catch (_: Exception) {
            false
        }
    }
}
