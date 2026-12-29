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

package com.movtery.zalithlauncher.game.plugin.natives

import android.content.Context
import android.content.pm.ApplicationInfo
import com.movtery.zalithlauncher.game.plugin.ApkPlugin
import com.movtery.zalithlauncher.game.plugin.ApkPluginManager
import com.movtery.zalithlauncher.game.plugin.cacheAppIcon
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.utils.logging.Logger
import java.nio.file.Path
import java.nio.file.Paths

private const val TAG = "NativePluginManager"

object NativePluginManager: ApkPluginManager() {
    private val nativePlugins = mutableListOf<NativePlugin>()

    private val disabledPlugins: List<String>
        get() = AllSettings.disableNativeLibPlugins.getValue()

    /**
     * 获取全部已加载的原生库插件
     */
    fun getPlugins(): List<NativePlugin> = nativePlugins.toList()

    /**
     * 获取所有未禁用的原生库插件
     */
    fun getCheckedPlugins(): List<NativePlugin> =
        nativePlugins.filter { it.packageName !in disabledPlugins }

    /**
     * 获取所有未禁用的原生库插件的 native lib dir
     */
    fun getPaths(): List<String> {
        return buildList {
            nativePlugins.forEach { plugin ->
                if (plugin.packageName in disabledPlugins) return@forEach
                add(plugin.path)
            }
        }
    }

    /**
     * 获取所有未禁用的原生库插件的 JVM 环境参数
     */
    fun getJVMEnv(): List<String> {
        return buildList {
            nativePlugins.forEach { plugin ->
                if (plugin.packageName in disabledPlugins) return@forEach
                addAll(plugin.envList)
            }
        }
    }

    fun clearPlugin() {
        nativePlugins.clear()
    }

    override fun parseApkPlugin(
        context: Context,
        info: ApplicationInfo,
        loaded: (ApkPlugin) -> Unit
    ) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            val metaData = info.metaData ?: return
            if (
                metaData.getBoolean("FCLNativePlugin", false)
            ) {
                val nativeLibraryDir = info.nativeLibraryDir
                val packageManager = context.packageManager
                val packageName = info.packageName
                val appName = info.loadLabel(packageManager).toString()
                val appVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

                val environment = metaData.getString("environment") ?: return
                val des = metaData.getString("des") ?: ""

                val envList = if (environment.isNotEmpty()) {
                    val entries = environment.split(" ")
                    buildList {
                        entries.forEach { entry ->
                            // Entries rejected by parseEntry (malformed or
                            // unsafe, see below) are dropped, not passed on.
                            parseEntry(entry, nativeLibraryDir)?.let { add(it) }
                        }
                    }
                } else {
                    emptyList()
                }

                val plugin = NativePlugin(
                    packageName = packageName,
                    appName = appName,
                    appVersion = appVersion,
                    displayName = des,
                    minMCVer = metaData.getVersionString("minMCVer"),
                    maxMCVer = metaData.getVersionString("maxMCVer"),
                    path = nativeLibraryDir,
                    envList = envList
                )
                nativePlugins.add(plugin)

                runCatching {
                    cacheAppIcon(context, info)
                    loaded(plugin)
                }
            }
        }
    }

    private const val NATIVE_LIB_DIR_PLACEHOLDER = "{nativeLibraryDir}"

    /**
     * Environment keys that can make the dynamic loader or the JVM load or
     * execute code, or change where code is loaded from. A plugin is another
     * app's code, so it may only set these to paths confined to its own
     * native library directory, expressed with [NATIVE_LIB_DIR_PLACEHOLDER].
     * Any other value (e.g. `LD_PRELOAD=/some/other/evil.so`) is dropped
     * instead of being injected into the JVM process environment.
     */
    private val DANGEROUS_ENV_KEYS = setOf(
        "LD_PRELOAD",
        "LD_LIBRARY_PATH",
        "LD_AUDIT",
        "JAVA_TOOL_OPTIONS",
        "_JAVA_OPTIONS",
        "JDK_JAVA_OPTIONS",
        "CLASSPATH",
        "PATH"
    )

    private val DANGEROUS_ENV_KEY_PREFIXES = listOf("DYLD_")

    /**
     * Suffixes marking keys whose value is a filesystem path (or a
     * colon-separated list of paths). Absolute paths outside the plugin's
     * own native library directory are refused for these keys as well.
     */
    private val PATH_ENV_KEY_SUFFIXES = listOf(
        "_PATH",
        "_DIR",
        "_DIRECTORY",
        "_FILE",
        "_FILES",
        "_FILENAME",
        "_FILENAMES",
        "_HOME"
    )

    private val PATH_ENV_KEYS = setOf("HOME", "TMPDIR")

    private val ENV_KEY_PATTERN = Regex("[A-Za-z_][A-Za-z0-9_]*")

    /**
     * Parse one `KEY=value` environment entry declared by a plugin.
     * @return the entry to pass to the JVM process, or null if the entry is
     * malformed or unsafe and must be dropped.
     */
    private fun parseEntry(
        entry: String,
        nativeLibraryDir: String
    ): String? {
        val separatorIndex = entry.indexOf('=')
        if (separatorIndex <= 0) {
            if (entry.isNotBlank()) {
                Logger.warning(TAG, "Dropping malformed native plugin environment entry")
            }
            return null
        }
        val key = entry.substring(0, separatorIndex)
        val rawValue = entry.substring(separatorIndex + 1)

        if (!ENV_KEY_PATTERN.matches(key)) {
            Logger.warning(TAG, "Dropping native plugin environment entry with invalid key")
            return null
        }

        val upperKey = key.uppercase()
        val isDangerous = upperKey in DANGEROUS_ENV_KEYS ||
            DANGEROUS_ENV_KEY_PREFIXES.any { upperKey.startsWith(it) }
        val isPathLike = isDangerous ||
            upperKey in PATH_ENV_KEYS ||
            PATH_ENV_KEY_SUFFIXES.any { upperKey.endsWith(it) }

        // Values may be colon-separated lists (e.g. LD_LIBRARY_PATH).
        // Every segment is validated on its own: one unsafe segment
        // rejects the whole entry.
        val resolvedSegments = mutableListOf<String>()
        for (segment in rawValue.split(':')) {
            when {
                segment.startsWith(NATIVE_LIB_DIR_PLACEHOLDER) -> {
                    val resolved = resolvePlaceholder(segment, nativeLibraryDir)
                        ?: return dropEntry(key, "placeholder path escapes the native library directory")
                    resolvedSegments.add(resolved)
                }
                isDangerous -> {
                    // Only placeholder-confined paths are allowed here.
                    // This also rejects empty segments, which loaders and
                    // PATH lookup would interpret as the current directory.
                    return dropEntry(key, "value is not confined to the native library directory")
                }
                isPathLike -> {
                    when {
                        segment.isEmpty() ->
                            return dropEntry(key, "empty path segment")
                        segment.startsWith('/') -> {
                            if (!isWithinDir(segment, nativeLibraryDir)) {
                                return dropEntry(key, "absolute path outside the native library directory")
                            }
                            resolvedSegments.add(segment)
                        }
                        segment.split('/').any { it == ".." } ->
                            return dropEntry(key, "relative path with parent directory segment")
                        else -> resolvedSegments.add(segment)
                    }
                }
                else -> resolvedSegments.add(segment)
            }
        }

        return "$key=${resolvedSegments.joinToString(":")}"
    }

    private fun dropEntry(key: String, reason: String): String? {
        // Only the (already validated) key is logged, never the value.
        Logger.warning(TAG, "Dropping native plugin environment entry $key: $reason")
        return null
    }

    /**
     * Resolve a value segment starting with [NATIVE_LIB_DIR_PLACEHOLDER]
     * to an absolute path inside [nativeLibraryDir], or null if the
     * segment tries to escape that directory.
     */
    private fun resolvePlaceholder(segment: String, nativeLibraryDir: String): String? {
        val suffix = segment.removePrefix(NATIVE_LIB_DIR_PLACEHOLDER)
        if (suffix.isEmpty()) return nativeLibraryDir
        // Accept both "{nativeLibraryDir}/libfoo.so" and
        // "{nativeLibraryDir}libfoo.so": strip at most one leading slash
        // so the remainder is resolved relative to the directory instead
        // of being treated as an absolute path by Path.resolve().
        val relative = suffix.removePrefix("/")
        if (relative.isEmpty()) return nativeLibraryDir
        return safePath(
            baseDir = nativeLibraryDir,
            input = relative
        )?.toAbsolutePath()?.toString()
    }

    private fun isWithinDir(path: String, dir: String): Boolean {
        return try {
            val basePath = Paths.get(dir).normalize().toAbsolutePath()
            val resolvedPath = Paths.get(path).normalize().toAbsolutePath()
            resolvedPath.startsWith(basePath)
        } catch (_: Exception) {
            false
        }
    }

    private fun safePath(baseDir: String, input: String): Path? {
        return try {
            val basePath = Paths.get(baseDir).normalize().toAbsolutePath()
            val resolvedPath = basePath.resolve(input).normalize().toAbsolutePath()

            if (resolvedPath.startsWith(basePath)) {
                resolvedPath
            } else {
                null //阻止路径穿越
            }
        } catch (_: Exception) {
            null //无效的路径
        }
    }
}