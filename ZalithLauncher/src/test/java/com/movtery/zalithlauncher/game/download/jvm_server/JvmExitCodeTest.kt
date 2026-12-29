package com.movtery.zalithlauncher.game.download.jvm_server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JvmExitCodeTest {

    @Test
    fun `authenticated exit codes round trip`() {
        val token = JvmExitCode.newToken()
        assertEquals("0", JvmExitCode.decode(JvmExitCode.encode(token, 0), token))
        assertEquals("-1", JvmExitCode.decode(JvmExitCode.encode(token, -1), token))
    }

    @Test
    fun `spoofed or malformed datagrams are rejected`() {
        val token = JvmExitCode.newToken()
        // Bare exit code, as any local app could send before this fix.
        assertNull(JvmExitCode.decode("0", token))
        assertNull(JvmExitCode.decode("deadbeef:0", token))
        assertNull(JvmExitCode.decode("$token:not-a-code", token))
        assertNull(JvmExitCode.decode("", token))
    }

    @Test
    fun `tokens are random per run`() {
        assertNotEquals(JvmExitCode.newToken(), JvmExitCode.newToken())
        assertEquals(64, JvmExitCode.newToken().length)
    }
}
