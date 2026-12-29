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

package com.movtery.zalithlauncher.utils.network

import java.io.IOException
import java.net.InetAddress
import java.net.URI

/**
 * URL hygiene for network traffic that carries credentials, tokens or code
 * that will be executed: HTTPS only, no secrets in logs, and no answers
 * pointing back into the local network from public DNS.
 */

/**
 * Returns [url] unchanged when it is an absolute HTTPS URL with a host.
 *
 * @throws IOException for cleartext HTTP, other schemes, or malformed URLs.
 * Callers that historically accepted `http://` manifest URLs should upgrade
 * them explicitly before calling this, so the decision stays visible.
 */
fun requireHttpsUrl(url: String): String {
    val uri = runCatching { URI(url.trim()) }.getOrNull()
        ?: throw IOException("Malformed URL")
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
        throw IOException("Refusing non-HTTPS URL: ${redactUrlForLog(url)}")
    }
    return url
}

/**
 * Upgrades a cleartext `http://` URL to HTTPS and returns HTTPS URLs
 * unchanged. Used for manifest/download URLs where the host is known to
 * serve TLS; credential-bearing requests must use [requireHttpsUrl]
 * instead so a user-typed cleartext auth server fails loudly.
 *
 * @throws IOException for other schemes or malformed URLs.
 */
fun upgradeToHttpsUrl(url: String): String {
    val trimmed = url.trim()
    return when {
        trimmed.startsWith("https://", ignoreCase = true) -> requireHttpsUrl(trimmed)
        trimmed.startsWith("http://", ignoreCase = true) ->
            requireHttpsUrl("https://" + trimmed.substring("http://".length))
        else -> throw IOException("Refusing non-HTTP(S) URL: ${redactUrlForLog(url)}")
    }
}

/** True when [url] is an absolute HTTPS URL with a host. */
fun isHttpsUrl(url: String): Boolean = runCatching { requireHttpsUrl(url) }.isSuccess

/**
 * Renders [url] safe for logs: scheme, host, port and path only. Query
 * strings and fragments (which may carry signed-download tokens) and any
 * user-info are dropped.
 */
fun redactUrlForLog(url: String): String {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return "<invalid-url>"
    val scheme = uri.scheme ?: return "<invalid-url>"
    val host = uri.host ?: return "$scheme://<unknown-host>"
    val port = if (uri.port >= 0) ":${uri.port}" else ""
    val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
    return "$scheme://$host$port$path"
}

/** True when [value] is a literal IPv4 or IPv6 address (no DNS lookup needed). */
fun isIpLiteral(value: String): Boolean {
    val v = value.trim()
    if (v.contains(':')) {
        // IPv6 literal: hex groups, colons and an optional embedded IPv4 tail.
        return v.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' } &&
            v.count { it == ':' } >= 2
    }
    val parts = v.split('.')
    return parts.size == 4 && parts.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
            (part.toIntOrNull() ?: -1) in 0..255
    }
}

/**
 * True for loopback, link-local, site-local (RFC 1918 / ULA), multicast and
 * unspecified addresses. Public DNS answers in these ranges are a DNS
 * rebinding signal and must not be used for remote downloads.
 */
fun isPrivateOrReservedAddress(address: InetAddress): Boolean =
    address.isLoopbackAddress ||
        address.isLinkLocalAddress ||
        address.isSiteLocalAddress ||
        address.isMulticastAddress ||
        address.isAnyLocalAddress
