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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.utils.file

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Confinement helpers for paths that come from untrusted sources: archive
 * entries, remote manifests (Minecraft / Modrinth / CurseForge), modpack
 * metadata and file names supplied by other apps.
 *
 * Every path built from such data must go through [resolveInside] (or
 * [requireSafeFileName] for a single segment) before anything is written,
 * deleted or executed. The checks are deliberately strict: absolute paths,
 * `..` segments, Windows drive/UNC prefixes and `:` in a segment are all
 * rejected, and the canonical target must stay under the canonical root.
 * Canonicalisation also resolves symlinks in existing parent directories,
 * so writing through a pre-existing symlink that points outside the root
 * is rejected as well.
 */

/** Upper bound for the number of entries accepted from a single archive. */
const val MAX_ARCHIVE_ENTRIES: Int = 200_000

/** Upper bound for the total decompressed size of a single archive (32 GiB). */
const val MAX_ARCHIVE_TOTAL_BYTES: Long = 32L * 1024 * 1024 * 1024

/** Upper bound for a single decompressed archive entry (16 GiB). */
const val MAX_ARCHIVE_ENTRY_BYTES: Long = 16L * 1024 * 1024 * 1024

private val WINDOWS_DRIVE_PREFIX = Regex("^[A-Za-z]:")

/**
 * Resolves [relativePath] under [root] and returns the canonical target.
 *
 * @throws SecurityException if the path is absolute, traverses outside
 * [root], or escapes through a symlinked parent directory.
 */
fun resolveInside(root: File, relativePath: String): File {
    val cleaned = relativePath.trim()
    if (cleaned.isEmpty()) {
        throw SecurityException("Empty relative path is not allowed")
    }
    if (cleaned.contains('\u0000')) {
        throw SecurityException("Path contains a NUL byte")
    }
    val normalized = cleaned.replace('\\', '/')
    if (normalized.startsWith("/") || WINDOWS_DRIVE_PREFIX.containsMatchIn(normalized)) {
        throw SecurityException("Absolute path is not allowed: $relativePath")
    }
    val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." }
    if (segments.isEmpty()) {
        throw SecurityException("Path does not name anything inside the root: $relativePath")
    }
    for (segment in segments) {
        if (segment == ".." || segment.contains(':')) {
            throw SecurityException("Illegal path segment '$segment' in: $relativePath")
        }
    }
    val rootCanonical = root.canonicalFile
    val target = File(rootCanonical, segments.joinToString(File.separator)).canonicalFile
    if (target.path != rootCanonical.path &&
        !target.path.startsWith(rootCanonical.path + File.separator)
    ) {
        throw SecurityException("Path escapes its root directory: $relativePath")
    }
    return target
}

/**
 * Validates a symlink/hardlink target found in an archive. Relative targets
 * may legitimately contain `..` (a JRE links `bin/java` to `../lib/...`),
 * so the canonical destination is what matters: it must stay inside [root].
 * Absolute targets are always rejected.
 *
 * @return the canonical destination the link would point at.
 * @throws SecurityException if the target is absolute or escapes [root].
 */
fun resolveLinkInside(root: File, linkParent: File, linkTarget: String): File {
    val cleaned = linkTarget.trim()
    if (cleaned.isEmpty() || cleaned.contains('\u0000') ||
        cleaned.startsWith("/") || cleaned.startsWith("\\") ||
        WINDOWS_DRIVE_PREFIX.containsMatchIn(cleaned)
    ) {
        throw SecurityException("Illegal link target: $linkTarget")
    }
    val destination = File(linkParent, cleaned.replace('\\', '/')).canonicalFile
    if (!isInside(root, destination)) {
        throw SecurityException("Link target escapes its root directory: $linkTarget")
    }
    return destination
}

/** Like [resolveInside] but returns null instead of throwing. */
fun resolveInsideOrNull(root: File, relativePath: String): File? =
    runCatching { resolveInside(root, relativePath) }.getOrNull()

/** True when [candidate] canonicalises to [root] itself or a path under it. */
fun isInside(root: File, candidate: File): Boolean {
    val rootPath = root.canonicalFile.path
    val candidatePath = candidate.canonicalFile.path
    return candidatePath == rootPath ||
        candidatePath.startsWith(rootPath + File.separator)
}

/**
 * Validates that [name] is a single, safe file-name segment (no directory
 * separators, no traversal, no drive prefix) and returns it unchanged.
 *
 * @throws SecurityException if the name is not a plain file name.
 */
fun requireSafeFileName(name: String): String {
    val cleaned = name.trim()
    if (cleaned.isEmpty() || cleaned == "." || cleaned == ".." ||
        cleaned.contains('/') || cleaned.contains('\\') ||
        cleaned.contains('\u0000') || cleaned.contains(':') ||
        cleaned.any { it.isISOControl() }
    ) {
        throw SecurityException("Illegal file name: $name")
    }
    return cleaned
}

/**
 * Copies this stream to [output], failing as soon as more than [maxBytes]
 * would be written. Protects extraction and download paths against zip
 * bombs and unbounded responses filling the storage.
 *
 * @return the number of bytes copied.
 * @throws IOException if the limit is exceeded.
 */
fun InputStream.copyToWithLimit(
    output: OutputStream,
    maxBytes: Long,
    bufferSize: Int = 64 * 1024
): Long {
    require(maxBytes >= 0) { "maxBytes must not be negative" }
    val buffer = ByteArray(bufferSize)
    var total = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) {
            throw IOException("Content exceeds the maximum allowed size of $maxBytes bytes")
        }
        output.write(buffer, 0, read)
    }
    return total
}

/**
 * Reads this stream fully, failing as soon as more than [maxBytes] arrive.
 * Use instead of unbounded `readBytes()` / `body.string()` on data that
 * comes from the network or from an archive entry.
 *
 * @throws IOException if the limit is exceeded.
 */
fun InputStream.readBytesWithLimit(maxBytes: Int): ByteArray {
    require(maxBytes >= 0) { "maxBytes must not be negative" }
    val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
    copyToWithLimit(output, maxBytes.toLong())
    return output.toByteArray()
}

/**
 * True for archive entries that name the extraction root itself
 * ("" , "." , "./"): legitimate in tar/zip files, they carry no content
 * and must be skipped rather than resolved (resolveInside rejects them).
 */
fun isArchiveRootEntry(entryName: String): Boolean {
    val segments = entryName.replace('\\', '/').split('/')
        .filter { it.isNotEmpty() && it != "." }
    return segments.isEmpty()
}
