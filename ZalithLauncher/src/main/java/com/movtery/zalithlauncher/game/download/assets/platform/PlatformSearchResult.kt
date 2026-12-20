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

package com.movtery.zalithlauncher.game.download.assets.platform

import com.movtery.zalithlauncher.game.download.assets.utils.getTranslations
import com.movtery.zalithlauncher.game.download.assets.utils.ModTranslations
import com.movtery.zalithlauncher.ui.screens.content.download.assets.elements.AssetsPage
import com.movtery.zalithlauncher.utils.string.LevCalculator
import com.movtery.zalithlauncher.utils.string.containsChinese
import kotlin.math.max

private const val CONTAIN_CHINESE_WEIGHT = 10
private val SEARCH_IDENTITY_SEPARATOR = Regex("[^\\p{L}\\p{N}]+")

/**
 * 平台的搜索结果实现
 */
interface PlatformSearchResult {
    /**
     * 将平台项目搜索结果与 mcmod 信息打包在一起，作为一页
     */
    fun getAssetsPage(classes: PlatformClasses): AssetsPage

    /**
     * 参考源代码：[HMCL Github](https://github.com/HMCL-dev/HMCL/blob/57018be/HMCL/src/main/java/org/jackhuang/hmcl/game/LocalizedRemoteModRepository.java#L65-L103)
     * 原项目版权归原作者所有，遵循GPL v3协议
     * @return 对于中文搜索结果的优先级排序
     */
    fun processChineseSearchResults(searchFilter: String, classes: PlatformClasses): PlatformSearchResult
}

/**
 * 对于中文搜索结果的优先级排序
 * 参考源代码：[HMCL Github](https://github.com/HMCL-dev/HMCL/blob/57018be/HMCL/src/main/java/org/jackhuang/hmcl/game/LocalizedRemoteModRepository.java#L65-L103)
 * 原项目版权归原作者所有，遵循GPL v3协议
 */
fun <T> List<T>.searchRankWithChineseBias(
    searchFilter: String,
    classes: PlatformClasses,
    getSlug: (T) -> String?
): List<T> {
    val (chineseResults, englishResults) = partition { mod ->
        classes.getTranslations()
            .getModBySlugId(getSlug(mod))
            ?.name
            ?.takeIf { it.isNotBlank() && it.containsChinese() } != null
    }

    val levCalculator = LevCalculator()
    val sortedChineseResults = chineseResults.map { mod ->
        val translation = classes.getTranslations()
            .getModBySlugId(getSlug(mod))!!
        val modName = translation.name

        val relevanceScore = when {
            searchFilter.isEmpty() || modName.isEmpty() ->
                max(searchFilter.length, modName.length)
            else -> {
                var levDistance = levCalculator.calc(searchFilter, modName)
                searchFilter.forEach { char ->
                    if (modName.contains(char)) levDistance -= CONTAIN_CHINESE_WEIGHT
                }
                levDistance
            }
        }
        mod to relevanceScore
    }.sortedBy { it.second }
        .map { it.first }

    return sortedChineseResults + englishResults
}

fun List<Pair<PlatformSearchData, ModTranslations.McMod?>>.deduplicatePlatformSearchData(): List<Pair<PlatformSearchData, ModTranslations.McMod?>> {
    val deduplicated = mutableListOf<Pair<PlatformSearchData, ModTranslations.McMod?>>()
    for (entry in this) {
        val item = entry.first
        val slug = item.platformSlug().normalizeSearchIdentity()
        val title = item.platformTitle().normalizeSearchIdentity()
        val isDuplicate = deduplicated.any { existing ->
            val existingItem = existing.first
            if (existingItem.platform() == item.platform()) {
                item.platformId().isNotBlank() && existingItem.platformId() == item.platformId()
            } else {
                val existingSlug = existingItem.platformSlug().normalizeSearchIdentity()
                val existingTitle = existingItem.platformTitle().normalizeSearchIdentity()
                slug.isNotBlank() &&
                        title.isNotBlank() &&
                        slug == existingSlug &&
                        title == existingTitle
            }
        }
        if (!isDuplicate) deduplicated += entry
    }
    return deduplicated
}

private fun String?.normalizeSearchIdentity(): String =
    this.orEmpty().trim().lowercase().replace(SEARCH_IDENTITY_SEPARATOR, "-").trim('-')

internal fun combineAssetsPages(pages: List<AssetsPage>): AssetsPage {
    require(pages.isNotEmpty()) { "At least one platform page is required." }
    val first = pages.first()
    return AssetsPage(
        pageNumber = first.pageNumber,
        pageIndex = first.pageIndex,
        totalPage = pages.maxOf { it.totalPage },
        isLastPage = pages.all { it.isLastPage },
        data = pages.flatMap { it.data }.deduplicatePlatformSearchData()
    )
}

internal fun <T> requireSuccessfulPlatformResults(results: List<Result<T>>): List<T> {
    val successful = results.mapNotNull { it.getOrNull() }
    if (successful.isNotEmpty()) return successful
    results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
    throw IllegalStateException("No platform search results were returned.")
}