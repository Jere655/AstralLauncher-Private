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

package com.movtery.zalithlauncher.utils.logging

/**
 * Central redaction applied to every log line before it reaches Logcat or
 * the persistent log file (which users can zip and share for support).
 * Callers must still avoid logging secrets, but a single careless
 * `Logger.info(TAG, "account=$account")` or an exception message carrying
 * a signed URL must not turn into a credential leak.
 */

private val BEARER = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")

private val KEY_VALUE = Regex(
    "(?i)\\b(access_token|refresh_token|client_token|client_secret|password|" +
        "otherPassword|accessToken|refreshToken|clientToken|x-api-key|api[_-]?key|device_code|code)" +
        "\\s*[:=]\\s*\"?[^\\s\"',}\\]]+\"?"
)

private val JSON_SECRET = Regex(
    "(?i)\"(access_token|refresh_token|client_token|client_secret|password|" +
        "otherPassword|token)\"\\s*:\\s*\"[^\"]*\""
)

/** JWT-shaped strings (three base64url segments, header starts with eyJ). */
private val JWT = Regex("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b")

/** Query string of any URL: signed-download tokens live there. */
private val URL_QUERY = Regex("(https?://[^\\s\"']+?)\\?[^\\s\"']*")

fun redactSecrets(text: String): String {
    var result = BEARER.replace(text, "Bearer <redacted>")
    result = JSON_SECRET.replace(result) { match ->
        "\"${match.groupValues[1]}\":\"<redacted>\""
    }
    result = KEY_VALUE.replace(result) { match ->
        "${match.groupValues[1]}=<redacted>"
    }
    result = JWT.replace(result, "<redacted-jwt>")
    result = URL_QUERY.replace(result) { match -> match.groupValues[1] }
    return result
}
