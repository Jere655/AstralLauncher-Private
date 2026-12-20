/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.movtery.zalithlauncher.game.download.plugins

import com.movtery.zalithlauncher.utils.network.httpGetJson
import io.ktor.http.Parameters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val HANGAR_API = "https://hangar.papermc.io/api/v1"

@Serializable
data class HangarProject(
    val id: Long,
    val name: String,
    val namespace: HangarNamespace,
    val description: String = "",
    @SerialName("avatarUrl") val avatarUrl: String? = null,
    val stats: HangarStats = HangarStats(),
    @SerialName("supportedPlatforms") val supportedPlatforms: Map<String, List<String>> = emptyMap(),
    val settings: HangarSettings? = null
)

@Serializable
data class HangarNamespace(
    val owner: String,
    val slug: String
)

@Serializable
data class HangarStats(
    val downloads: Long = 0
)

@Serializable
data class HangarSettings(
    val license: HangarLicense? = null
)

@Serializable
data class HangarLicense(
    val name: String? = null,
    val type: String? = null
)

@Serializable
data class HangarSearchResponse(
    val pagination: HangarPagination,
    val result: List<HangarProject>
)

@Serializable
data class HangarPagination(
    val count: Int,
    val limit: Int,
    val offset: Int
)

@Serializable
data class HangarVersionResponse(
    val pagination: HangarPagination,
    val result: List<HangarVersion>
)

@Serializable
data class HangarVersion(
    val name: String,
    val description: String = "",
    val channel: HangarChannel? = null,
    val downloads: Map<String, HangarDownload> = emptyMap(),
    @SerialName("platformDependencies") val platformDependencies: Map<String, List<String>> = emptyMap()
) {
    fun paperOrVelocityDownload(): HangarDownload? =
        downloads["PAPER"] ?: downloads["VELOCITY"]
}

@Serializable
data class HangarChannel(
    val name: String = ""
)

@Serializable
data class HangarDownload(
    val fileInfo: HangarFileInfo,
    val downloadUrl: String? = null
)

@Serializable
data class HangarFileInfo(
    val name: String,
    val sizeBytes: Long = 0,
    val sha256Hash: String? = null
)

object HangarPluginRepository {
    suspend fun search(query: String, offset: Int = 0, limit: Int = 20): HangarSearchResponse =
        httpGetJson(
            url = "$HANGAR_API/projects",
            parameters = Parameters.build {
                append("limit", limit.toString())
                append("offset", offset.toString())
                append("sort", "-downloads")
                if (query.isNotBlank()) append("q", query.trim())
            }
        )

    suspend fun versions(project: HangarProject, offset: Int = 0, limit: Int = 20): HangarVersionResponse =
        httpGetJson(
            url = "$HANGAR_API/projects/${project.namespace.owner}/${project.namespace.slug}/versions",
            parameters = Parameters.build {
                append("limit", limit.toString())
                append("offset", offset.toString())
            }
        )
}
