package com.movtery.zalithlauncher.game.download.assets.platform

import com.movtery.zalithlauncher.game.download.assets.platform.modrinth.models.mapModrinthType
import com.movtery.zalithlauncher.game.download.assets.platform.curseforge.models.CurseForgeModCategory
import com.movtery.zalithlauncher.game.download.assets.platform.curseforge.models.CurseForgeModLoader
import com.movtery.zalithlauncher.game.download.assets.platform.curseforge.toCurseForgeRequest
import com.movtery.zalithlauncher.game.download.assets.platform.modrinth.models.ModrinthModCategory
import com.movtery.zalithlauncher.game.download.assets.platform.modrinth.models.ModrinthModLoaderCategory
import com.movtery.zalithlauncher.game.download.assets.platform.modrinth.toModrinthRequest
import com.movtery.zalithlauncher.ui.screens.content.download.assets.elements.AssetsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class CombinedPlatformSearchRegressionTest {
    private class SearchData(
        private val platform: Platform,
        private val id: String,
        private val title: String,
        private val slug: String?
    ) : PlatformSearchData {
        override fun platform(): Platform = platform
        override fun platformId(): String = id
        override fun platformSlug(): String? = slug
        override fun platformTitle(): String = title
        override fun platformDescription(): String = ""
        override fun platformAuthor(): String = ""
        override fun platformIconUrl(): String? = null
        override fun platformDownloadCount(): Long = 0
        override fun platformFollows(): Long? = null
        override fun platformModLoaders(): List<PlatformDisplayLabel>? = null
        override fun platformCategories(classes: PlatformClasses): List<PlatformFilterCode>? = null
    }

    @Test
    fun deduplicatesTheSameProjectBySlugAcrossPlatforms() {
        val data = listOf(
            SearchData(Platform.MODRINTH, "modrinth-id", "Sodium", "sodium") to null,
            SearchData(Platform.CURSEFORGE, "394468", "Sodium", "sodium") to null
        )

        val result = data.deduplicatePlatformSearchData()

        assertEquals(1, result.size)
        assertEquals(Platform.MODRINTH, result.single().first.platform())
    }

    @Test
    fun keepsDifferentProjectsWithTheSameTitle() {
        val data = listOf(
            SearchData(Platform.MODRINTH, "1", "Sodium", "sodium") to null,
            SearchData(Platform.CURSEFORGE, "2", "Sodium", "sodium-extra") to null
        )

        assertEquals(2, data.deduplicatePlatformSearchData().size)
    }

    @Test
    fun doesNotUseTitleAsCrossPlatformIdentityWhenSlugIsMissing() {
        val data = listOf(
            SearchData(Platform.MODRINTH, "1", "Apple & Tree", null) to null,
            SearchData(Platform.CURSEFORGE, "2", "Apple-Tree", null) to null
        )

        assertEquals(2, data.deduplicatePlatformSearchData().size)
    }

    @Test
    fun sameSlugWithDifferentTitlesIsNotDeduplicated() {
        val data = listOf(
            SearchData(Platform.MODRINTH, "1", "Sodium", "sodium") to null,
            SearchData(Platform.CURSEFORGE, "2", "Sodium Extra", "sodium") to null
        )

        assertEquals(2, data.deduplicatePlatformSearchData().size)
    }

    @Test
    fun deduplicatesRepeatedProjectIdsWithinTheSamePlatform() {
        val data = listOf(
            SearchData(Platform.MODRINTH, "same-id", "Sodium", "sodium") to null,
            SearchData(Platform.MODRINTH, "same-id", "Sodium Renamed", "sodium-renamed") to null
        )

        assertEquals(1, data.deduplicatePlatformSearchData().size)
    }

    @Test
    fun mergedPageUsesTheFarthestPaginationAndWaitsForEverySourceToFinish() {
        val merged = combineAssetsPages(
            listOf(
                AssetsPage(2, 20, 2, true, emptyList()),
                AssetsPage(2, 20, 5, false, emptyList())
            )
        )

        assertEquals(2, merged.pageNumber)
        assertEquals(20, merged.pageIndex)
        assertEquals(5, merged.totalPage)
        assertFalse(merged.isLastPage)
    }

    @Test
    fun mergedPageIsLastOnlyWhenEverySourceIsLast() {
        val merged = combineAssetsPages(
            listOf(
                AssetsPage(1, 0, 1, true, emptyList()),
                AssetsPage(1, 0, 1, true, emptyList())
            )
        )

        assertTrue(merged.isLastPage)
    }

    @Test
    fun aSuccessfulEmptyResponseIsNotAnError() {
        val result = requireSuccessfulPlatformResults(
            listOf(Result.success(emptyList<String>()), Result.failure(IOException("offline")))
        )

        assertEquals(1, result.size)
        assertTrue(result.single().isEmpty())
    }

    @Test
    fun allFailedPlatformResponsesRemainAnError() {
        val error = IOException("offline")
        val thrown = try {
            requireSuccessfulPlatformResults<List<String>>(
                listOf(Result.failure(error), Result.failure(IOException("unavailable")))
            )
            null
        } catch (e: IOException) {
            e
        }

        assertEquals(error, thrown)
    }

    @Test
    fun combinedModFiltersAreTranslatedToBothPlatformApis() {
        val filter = PlatformSearchFilter(
            categories = listOf(
                CurseForgeModCategory.TECHNOLOGY,
                ModrinthModCategory.TECHNOLOGY
            ),
            modloader = CurseForgeModLoader.FABRIC
        )

        val modrinthRequest = filter.toModrinthRequest("tech", PlatformClasses.MOD)
        assertEquals(
            listOf(ModrinthModCategory.TECHNOLOGY),
            modrinthRequest.facets.filterIsInstance<ModrinthModCategory>()
        )
        assertTrue(ModrinthModLoaderCategory.FABRIC in modrinthRequest.facets)

        val curseForgeRequest = filter
            .copy(modloader = ModrinthModLoaderCategory.FABRIC)
            .toCurseForgeRequest("tech", PlatformClasses.MOD)
        assertEquals(setOf(CurseForgeModCategory.TECHNOLOGY), curseForgeRequest.categories)
        assertEquals(CurseForgeModLoader.FABRIC, curseForgeRequest.modLoader)
    }

    @Test
    fun serverPluginTypesAreNotReportedAsClientMods() {
        assertNull("plugin".mapModrinthType())
        assertNull("datapack".mapModrinthType())
        assertNull("bukkit".mapModrinthType())
    }
}
