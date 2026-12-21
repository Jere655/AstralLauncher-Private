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

package com.movtery.zalithlauncher.game.download.jvm_server

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Authentication for the JVM installer exit-code channel.
 *
 * The exit code travels over a loopback UDP socket on a fixed port, which
 * any other app on the device can also send to. Without authentication a
 * local app could spoof a successful installer exit (or force failures)
 * while an installation is running. Each run therefore generates a
 * random token, passed to the :jvm service through its explicit Intent
 * (the service is not exported), and only datagrams of the form
 * `<token>:<exitCode>` are accepted.
 */
object JvmExitCode {

    fun newToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun encode(token: String, code: Int): String = "$token:$code"

    /** Returns the exit code string if [message] carries [token], else null. */
    fun decode(message: String, token: String): String? {
        val separator = message.indexOf(':')
        if (separator <= 0) return null
        val presented = message.substring(0, separator)
        val code = message.substring(separator + 1)
        if (code.toIntOrNull() == null) return null
        val matches = MessageDigest.isEqual(
            presented.toByteArray(Charsets.UTF_8),
            token.toByteArray(Charsets.UTF_8)
        )
        return if (matches) code else null
    }
}
