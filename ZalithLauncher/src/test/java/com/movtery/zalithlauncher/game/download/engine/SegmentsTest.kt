package com.movtery.zalithlauncher.game.download.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class SegmentsTest {

    @Test
    fun `unknown size downloads are bounded by the cap`() {
        val chain = SegmentChain(initialSize = -1L, maxBytes = 1_000L)
        assertEquals(1_000L, chain.tailEnd())
    }

    @Test
    fun `declared totals above the cap are rejected`() {
        val chain = SegmentChain(initialSize = -1L, maxBytes = 1_000L)
        try {
            chain.adoptTotal(1_001L)
            fail("Expected IllegalArgumentException above the cap")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        chain.adoptTotal(1_000L)
        assertEquals(1_000L, chain.tailEnd())
    }

    @Test
    fun `download requests reject non http schemes and bad caps`() {
        val target = File("target.jar")
        for (bad in listOf("file:///etc/passwd", "ftp://example.com/x")) {
            try {
                DownloadRequest(listOf(bad), target)
                fail("Expected IllegalArgumentException for url: $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
        try {
            DownloadRequest(listOf("https://example.com/x"), target, maxBytes = 0)
            fail("Expected IllegalArgumentException for maxBytes = 0")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
