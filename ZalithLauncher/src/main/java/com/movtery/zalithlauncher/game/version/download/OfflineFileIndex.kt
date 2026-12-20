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

package com.movtery.zalithlauncher.game.version.download

import com.google.gson.reflect.TypeToken
import com.movtery.zalithlauncher.path.PathManager
import com.movtery.zalithlauncher.utils.GSON
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.FileAlreadyExistsException
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Persistent, non-duplicating index of verified files in installed game directories.
 * The indexed files remain at their normal Minecraft paths; this lets a later
 * install restore an identical dependency without retaining a second large copy.
 */
class OfflineFileIndex(private val indexFile: File) {
    private val lock = Any()
    private val entries = readEntries()

    fun recordFiles(files: Collection<File>) {
        val verifiedFiles = files.filter { it.isFile }.map { file ->
            file to sha1(file)
        }
        recordVerifiedFiles(verifiedFiles)
    }

    fun recordVerifiedFiles(files: Collection<Pair<File, String>>) {
        synchronized(lock) {
            files.forEach { (file, hash) ->
                if (!file.isFile || !hash.matches(SHA1_PATTERN)) return@forEach
                val path = file.canonicalPath
                entries.removeAll { it.path == path }
                entries.add(
                    Entry(
                        path = path,
                        sha1 = hash.lowercase(),
                        size = file.length(),
                        modified = file.lastModified()
                    )
                )
            }
            writeEntries()
        }
    }

    /**
     * Restores a missing target from a previously verified file with the same
     * Minecraft SHA-1. The target is written atomically to avoid partial jars.
     */
    fun restoreIfCached(target: File, expectedSha1: String): Boolean {
        if (!expectedSha1.matches(SHA1_PATTERN) || target.exists()) return false

        synchronized(lock) {
            val candidates = entries.filter { it.sha1.equals(expectedSha1, ignoreCase = true) }
            for (entry in candidates.asReversed()) {
                val source = File(entry.path)
                if (!source.isFile || source.length() != entry.size ||
                    !sha1(source).equals(expectedSha1, ignoreCase = true)
                ) {
                    entries.remove(entry)
                    continue
                }

                val parent = target.parentFile
                    ?: throw IOException("Target has no parent directory: ${target.absolutePath}")
                if (!parent.exists() && !parent.mkdirs()) {
                    throw IOException("Unable to create target directory: ${parent.absolutePath}")
                }
                if (target.exists()) return false

                val temporary = File(parent, ".${target.name}.offline-${System.nanoTime()}.part")
                try {
                    FileInputStream(source).use { input ->
                        FileOutputStream(temporary).use { output ->
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                    if (!sha1(temporary).equals(expectedSha1, ignoreCase = true)) {
                        throw IOException("Cached file failed integrity validation: ${source.absolutePath}")
                    }
                    try {
                        Files.move(temporary.toPath(), target.toPath())
                    } catch (e: FileAlreadyExistsException) {
                        if (!target.isFile || !sha1(target).equals(expectedSha1, ignoreCase = true)) {
                            throw IOException("Unable to restore cached file without replacing a different file: ${target.absolutePath}", e)
                        }
                    }
                    entries.removeAll { it.path == target.canonicalPath }
                    entries.add(entry.copy(path = target.canonicalPath, size = target.length(), modified = target.lastModified()))
                    writeEntries()
                    return true
                } finally {
                    if (temporary.exists()) temporary.delete()
                }
            }
            writeEntries()
        }
        return false
    }

    private fun readEntries(): MutableList<Entry> {
        if (!indexFile.exists()) return mutableListOf()
        val parsed = try {
            GSON.fromJson<List<Entry>>(indexFile.readText(), ENTRY_LIST_TYPE)
        } catch (e: Exception) {
            throw IOException("Unable to read offline file index ${indexFile.absolutePath}", e)
        } ?: return mutableListOf()
        return parsed.filter { it.path.isNotBlank() && it.sha1.matches(SHA1_PATTERN) && it.size >= 0 }
            .toMutableList()
    }

    private fun writeEntries() {
        val parent = indexFile.parentFile
            ?: throw IOException("Offline file index has no parent directory: ${indexFile.absolutePath}")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Unable to create offline cache directory: ${parent.absolutePath}")
        }
        val temporary = File(parent, "${indexFile.name}.part")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(GSON.toJson(entries).toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    indexFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    indexFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private data class Entry(
        val path: String,
        val sha1: String,
        val size: Long,
        val modified: Long
    )

    companion object {
        private val SHA1_PATTERN = Regex("^[0-9a-fA-F]{40}$")
        private val ENTRY_LIST_TYPE = object : TypeToken<List<Entry>>() {}.type

        @Volatile
        private var sharedInstance: OfflineFileIndex? = null

        fun shared(): OfflineFileIndex = sharedInstance ?: synchronized(this) {
            sharedInstance ?: OfflineFileIndex(
                File(PathManager.DIR_OFFLINE_CACHE, "index.json")
            ).also { sharedInstance = it }
        }

        internal fun sha1(file: File): String {
            val digest = MessageDigest.getInstance("SHA-1")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
