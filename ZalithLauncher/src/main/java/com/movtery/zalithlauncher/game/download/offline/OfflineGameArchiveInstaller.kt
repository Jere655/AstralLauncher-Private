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
import com.movtery.zalithlauncher.game.version.download.artifactToPath
import com.movtery.zalithlauncher.game.version.download.filterLibrary
import com.movtery.zalithlauncher.game.versioninfo.models.AssetIndexJson
import com.movtery.zalithlauncher.game.versioninfo.models.GameManifest
import com.movtery.zalithlauncher.utils.GSON
import com.movtery.zalithlauncher.utils.file.checkZip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

data class OfflineGameImportResult(
    val versions: List<String>,
    val importedFiles: Int,
    val importedBytes: Long,
    val missingDependencies: List<String>
)

/**
 * Installs a complete or partial .minecraft archive without using a network
 * client. Supported roots are .minecraft/, minecraft/, or their direct
 * versions/, libraries/, assets/, mods/, and config/ contents.
 */
class OfflineGameArchiveInstaller(
    private val gameHome: File,
    private val cacheIndex: OfflineFileIndex,
    private val workDirectory: File,
    private val maxUnpackedBytes: Long = DEFAULT_MAX_UNPACKED_BYTES
) {
    suspend fun install(archive: File): OfflineGameImportResult = withContext(Dispatchers.IO) {
        require(archive.isFile) { "Selected offline archive does not exist: ${archive.absolutePath}" }
        require(maxUnpackedBytes > 0) { "Maximum archive size must be positive." }
        if (!workDirectory.exists() && !workDirectory.mkdirs()) {
            throw IOException("Unable to create offline import staging directory: ${workDirectory.absolutePath}")
        }

        val staging = File(workDirectory, "offline-import-${UUID.randomUUID()}")
        if (!staging.mkdirs()) {
            throw IOException("Unable to create offline import workspace: ${staging.absolutePath}")
        }

        try {
            val coroutineContext = currentCoroutineContext()
            val extracted = LinkedHashMap<String, ExtractedFile>()
            var totalBytes = 0L
            var entryCount = 0

            ZipFile(archive).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    coroutineContext.ensureActive()
                    val entry = entries.nextElement()
                    entryCount++
                    if (entryCount > MAX_ARCHIVE_ENTRIES) {
                        throw IOException("Archive contains too many entries (limit: $MAX_ARCHIVE_ENTRIES).")
                    }
                    val relativePath = normalizeArchivePath(entry.name) ?: continue
                    if (entry.isDirectory) continue
                    if (entry.size > maxUnpackedBytes) {
                        throw IOException("Archive entry is too large: $relativePath")
                    }
                    if (extracted.containsKey(relativePath)) {
                        throw IOException("Archive contains a duplicate path: $relativePath")
                    }

                    val output = resolveInside(staging, relativePath)
                    val parent = output.parentFile ?: throw IOException("Invalid archive path: $relativePath")
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("Unable to create staging directory: ${parent.absolutePath}")
                    }
                    val sha1 = MessageDigest.getInstance("SHA-1")
                    var written = 0L
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(output).use { fileOutput ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                coroutineContext.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                written += count
                                totalBytes += count
                                if (totalBytes > maxUnpackedBytes) {
                                    throw IOException("Archive exceeds the unpacked size limit of $maxUnpackedBytes bytes.")
                                }
                                sha1.update(buffer, 0, count)
                                fileOutput.write(buffer, 0, count)
                            }
                            fileOutput.fd.sync()
                        }
                    }
                    if (entry.size >= 0 && written != entry.size) {
                        throw IOException("Archive entry size mismatch: $relativePath")
                    }
                    extracted[relativePath] = ExtractedFile(
                        file = output,
                        sha1 = sha1.digest().toHex()
                    )
                }
            }

            val versionFiles = extracted.filterKeys {
                it.startsWith("versions/") && it.endsWith(".json")
            }
            if (versionFiles.isEmpty()) {
                throw IOException("No Minecraft version metadata was found in the selected archive.")
            }

            val manifests = versionFiles.map { (relativePath, file) ->
                val manifest = try {
                    GSON.fromJson(file.file.readText(), GameManifest::class.java)
                } catch (e: Exception) {
                    throw IOException("Invalid Minecraft version metadata: $relativePath", e)
                } ?: throw IOException("Empty Minecraft version metadata: $relativePath")
                val id = manifest.id?.takeIf { VERSION_ID.matches(it) }
                    ?: throw IOException("Invalid or missing Minecraft version ID in $relativePath.")
                val expectedMetadataPath = "versions/$id/$id.json"
                if (relativePath != expectedMetadataPath) {
                    throw IOException("Version metadata must be stored as $expectedMetadataPath (found $relativePath).")
                }
                manifest
            }

            val missing = collectMissingDependencies(staging, manifests)
            coroutineContext.ensureActive()

            val homeCanonical = gameHome.canonicalFile
            val pending = ArrayList<Pair<File, ExtractedFile>>(extracted.size)
            for ((relativePath, source) in extracted) {
                val destination = resolveInside(homeCanonical, relativePath)
                if (destination.exists()) {
                    if (!destination.isFile || OfflineFileIndex.sha1(destination) != source.sha1) {
                        throw IOException(
                            "Import stopped to preserve an existing file with different contents: $relativePath"
                        )
                    }
                } else {
                    pending += destination to source
                }
            }

            pending.forEach { (destination, source) ->
                currentCoroutineContext().ensureActive()
                val parent = destination.parentFile ?: throw IOException("Invalid destination: $destination")
                if (!parent.exists() && !parent.mkdirs()) {
                    throw IOException("Unable to create game directory: ${parent.absolutePath}")
                }
                val temporary = File(parent, ".${destination.name}.offline-${UUID.randomUUID()}.part")
                try {
                    if (!source.file.renameTo(temporary)) {
                        FileInputStream(source.file).use { input ->
                            FileOutputStream(temporary).use { output ->
                                input.copyTo(output)
                                output.fd.sync()
                            }
                        }
                    }
                    if (OfflineFileIndex.sha1(temporary) != source.sha1) {
                        throw IOException("Integrity check failed while installing ${destination.name}.")
                    }
                    try {
                        Files.move(temporary.toPath(), destination.toPath())
                    } catch (e: FileAlreadyExistsException) {
                        if (!destination.isFile || OfflineFileIndex.sha1(destination) != source.sha1) {
                            throw IOException(
                                "Import stopped to preserve an existing file with different contents: ${destination.absolutePath}",
                                e
                            )
                        }
                    }
                } finally {
                    if (temporary.exists()) temporary.delete()
                }
            }

            val indexedFiles = extracted.map { (relativePath, source) ->
                resolveInside(homeCanonical, relativePath) to source.sha1
            }
            cacheIndex.recordVerifiedFiles(indexedFiles)

            OfflineGameImportResult(
                versions = manifests.mapNotNull { it.id }.distinct(),
                importedFiles = extracted.size,
                importedBytes = totalBytes,
                missingDependencies = missing
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun collectMissingDependencies(
        staging: File,
        manifests: List<GameManifest>
    ): List<String> {
        val missing = sortedSetOf<String>()
        val manifestsById = manifests.associateBy { it.id }
        val pendingManifests = ArrayDeque(manifests)
        val visitedManifestIds = mutableSetOf<String>()

        fun hasFile(relativePath: String, expectedSha1: String? = null): Boolean {
            if (!isSafeRelativePath(relativePath)) return false
            val staged = resolveInside(staging, relativePath)
            val installed = resolveInside(gameHome, relativePath)
            val candidate = staged.takeIf { it.isFile } ?: installed.takeIf { it.isFile } ?: return false
            return if (!expectedSha1.isNullOrBlank()) {
                OfflineFileIndex.sha1(candidate).equals(expectedSha1, ignoreCase = true)
            } else {
                candidate.extension.lowercase() !in ARCHIVE_EXTENSIONS || checkZip(candidate)
            }
        }

        while (pendingManifests.isNotEmpty()) {
            val manifest = pendingManifests.removeFirst()
            val id = manifest.id ?: continue
            if (!visitedManifestIds.add(id)) continue
            manifest.downloads?.client?.let { client ->
                val path = "versions/$id/$id.jar"
                if (!hasFile(path, client.sha1)) missing += path
            }
            manifest.inheritsFrom?.takeIf { it.isNotBlank() }?.let { parent ->
                if (!VERSION_ID.matches(parent)) {
                    missing += "versions/$parent/$parent.json (invalid parent ID)"
                } else {
                    val parentJson = "versions/$parent/$parent.json"
                    if (!hasFile(parentJson)) {
                        missing += parentJson
                    } else {
                        val parentManifest = manifestsById[parent] ?: run {
                            val parentFile = resolveInside(staging, parentJson)
                                .takeIf { it.isFile }
                                ?: resolveInside(gameHome, parentJson)
                            try {
                                GSON.fromJson(parentFile.readText(), GameManifest::class.java)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (parentManifest?.id == parent) {
                            pendingManifests.addLast(parentManifest)
                        } else {
                            missing += "$parentJson (invalid metadata)"
                        }
                    }
                }
            }

            manifest.libraries.orEmpty().forEach { library ->
                if (library.filterLibrary()) return@forEach
                val libraryName = library.name
                if (libraryName.isNullOrBlank()) {
                    missing += "libraries (unnamed dependency in $id)"
                    return@forEach
                }
                val artifactPath = artifactToPath(library)
                if (artifactPath == null) {
                    missing += "$libraryName (unresolved artifact path)"
                    return@forEach
                }
                val path = "libraries/$artifactPath"
                val hash = library.downloads?.artifact?.sha1 ?: library.sha1
                if (!hasFile(path, hash)) missing += path
            }

            val assetIndex = manifest.assetIndex
            if (assetIndex != null) {
                val indexPath = "assets/indexes/${assetIndex.id}.json"
                if (!hasFile(indexPath, assetIndex.sha1)) {
                    missing += indexPath
                } else {
                    val indexFile = resolveInside(staging, indexPath)
                        .takeIf { it.isFile }
                        ?: resolveInside(gameHome, indexPath)
                    val assetIndexJson = try {
                        GSON.fromJson(indexFile.readText(), AssetIndexJson::class.java)
                    } catch (_: Exception) {
                        null
                    }
                    if (assetIndexJson?.objects == null) {
                        missing += "$indexPath (invalid metadata)"
                    } else {
                        assetIndexJson.objects.forEach objectLoop@{ (logicalPath, info) ->
                            val hash = info?.hash
                            if (hash == null || hash.length < 2) {
                                missing += "assets object $logicalPath (invalid hash)"
                                return@objectLoop
                            }
                            val target = when {
                                assetIndexJson.isMapToResources -> "resources/$logicalPath"
                                assetIndexJson.isVirtual -> "assets/$logicalPath"
                                else -> "assets/objects/${hash.take(2)}/$hash"
                            }
                            if (!hasFile(target, hash)) missing += target
                        }
                    }
                }
            }
        }
        return missing.toList()
    }

    private fun normalizeArchivePath(name: String): String? {
        if (name.isBlank() || name.contains('\u0000')) {
            throw IOException("Archive contains an invalid entry path.")
        }
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith('/') || DRIVE_PREFIX.containsMatchIn(normalized)) {
            throw IOException("Archive contains an absolute entry path: $name")
        }
        val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.any { it == ".." }) {
            throw IOException("Archive contains a path traversal entry: $name")
        }

        val marker = segments.indexOfFirst { it.equals(".minecraft", true) || it.equals("minecraft", true) }
        val contentSegments = if (marker >= 0) {
            segments.drop(marker + 1)
        } else if (segments.firstOrNull()?.lowercase() in GAME_ROOTS) {
            segments
        } else {
            return null
        }
        val root = contentSegments.firstOrNull()?.lowercase() ?: return null
        if (root !in GAME_ROOTS || contentSegments.size < 2) return null
        return contentSegments.joinToString("/")
    }

    private fun resolveInside(root: File, relativePath: String): File {
        if (!isSafeRelativePath(relativePath)) throw IOException("Unsafe relative path: $relativePath")
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, relativePath).canonicalFile
        if (target != canonicalRoot && !target.path.startsWith(canonicalRoot.path + File.separator)) {
            throw IOException("Path escapes its destination: $relativePath")
        }
        return target
    }

    private fun isSafeRelativePath(path: String): Boolean =
        path.isNotBlank() && !path.startsWith('/') &&
                !DRIVE_PREFIX.containsMatchIn(path) &&
                path.split('/', '\\').none { it == ".." || it.isBlank() }

    private data class ExtractedFile(val file: File, val sha1: String)

    companion object {
        private const val MAX_ARCHIVE_ENTRIES = 150_000
        const val DEFAULT_MAX_UNPACKED_BYTES = 8L * 1024L * 1024L * 1024L
        private val DRIVE_PREFIX = Regex("^[A-Za-z]:")
        private val VERSION_ID = Regex("^[A-Za-z0-9._+-]{1,128}$")
        private val ARCHIVE_EXTENSIONS = setOf("jar", "zip")
        private val GAME_ROOTS = setOf(
            "versions", "libraries", "assets", "mods", "config",
            "resourcepacks", "shaderpacks", "saves"
        )

        private fun ByteArray.toHex(): String =
            joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
