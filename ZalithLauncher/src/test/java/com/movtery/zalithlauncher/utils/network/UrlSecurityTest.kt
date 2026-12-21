package com.movtery.zalithlauncher.utils.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class UrlSecurityTest {

    @Test
    fun `https urls are accepted and cleartext is refused`() {
        assertEquals(
            "https://example.com/file.jar",
            requireHttpsUrl("https://example.com/file.jar")
        )
        assertTrue(isHttpsUrl("https://example.com"))
        for (bad in listOf(
            "http://example.com/file.jar",
            "ftp://example.com/file.jar",
            "example.com/file.jar",
            "https:///no-host",
            "not a url"
        )) {
            assertFalse(isHttpsUrl(bad))
            try {
                requireHttpsUrl(bad)
                fail("Expected IOException for url: $bad")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun `cleartext download urls are upgraded and other schemes refused`() {
        assertEquals(
            "https://example.com/file.jar",
            upgradeToHttpsUrl("http://example.com/file.jar")
        )
        assertEquals(
            "https://example.com/file.jar",
            upgradeToHttpsUrl("https://example.com/file.jar")
        )
        try {
            upgradeToHttpsUrl("file:///etc/passwd")
            fail("Expected IOException for file url")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun `redaction drops query fragment and user info`() {
        assertEquals(
            "https://example.com:8443/path/file.jar",
            redactUrlForLog("https://user:secret@example.com:8443/path/file.jar?token=abc#frag")
        )
        assertEquals(
            "https://example.com/",
            redactUrlForLog("https://example.com?token=abc")
        )
    }

    @Test
    fun `ip literals are recognised without dns`() {
        assertTrue(isIpLiteral("203.0.113.7"))
        assertTrue(isIpLiteral("2001:db8::1"))
        assertFalse(isIpLiteral("example.com"))
        assertFalse(isIpLiteral("999.1.1.1"))
        assertFalse(isIpLiteral("1.2.3"))
    }

    @Test
    fun `private and reserved addresses are flagged`() {
        for (ip in listOf("127.0.0.1", "10.0.0.5", "172.16.0.5", "192.168.1.5", "169.254.1.1", "::1")) {
            assertTrue(ip, isPrivateOrReservedAddress(InetAddress.getByName(ip)))
        }
        assertFalse(isPrivateOrReservedAddress(InetAddress.getByName("203.0.113.7")))
    }
}
