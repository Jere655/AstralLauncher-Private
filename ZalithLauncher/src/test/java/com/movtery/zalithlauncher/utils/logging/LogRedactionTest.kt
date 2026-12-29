package com.movtery.zalithlauncher.utils.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogRedactionTest {

    @Test
    fun `bearer tokens are redacted`() {
        assertEquals(
            "Authorization: Bearer <redacted>",
            redactSecrets("Authorization: Bearer abc.def-123_456")
        )
    }

    @Test
    fun `key value and json secrets are redacted`() {
        val out = redactSecrets(
            """access_token=secret123 refresh_token: "secret456" {"password":"hunter2","user":"steve"}"""
        )
        assertFalse(out.contains("secret123"))
        assertFalse(out.contains("secret456"))
        assertFalse(out.contains("hunter2"))
        assertEquals(true, out.contains("steve"))
    }

    @Test
    fun `account toString shaped text is redacted`() {
        val out = redactSecrets(
            "Account(username=Steve, accessToken=tok123, otherPassword=pw123)"
        )
        assertFalse(out.contains("tok123"))
        assertFalse(out.contains("pw123"))
    }

    @Test
    fun `jwt and signed url queries are redacted`() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signaturepart"
        val out = redactSecrets("token $jwt at https://example.com/f.jar?sig=abc&exp=1 done")
        assertFalse(out.contains(jwt))
        assertFalse(out.contains("sig=abc"))
        assertEquals(true, out.contains("https://example.com/f.jar"))
    }

    @Test
    fun `ordinary text is unchanged`() {
        assertEquals(
            "Downloaded version 1.21.4 in 3s",
            redactSecrets("Downloaded version 1.21.4 in 3s")
        )
    }
}
