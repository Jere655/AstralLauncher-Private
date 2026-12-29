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

package com.movtery.zalithlauncher.game.download.engine

import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

/**
 * Local HTTPS fixture for the download-engine tests.
 *
 * Production request building upgrades every download URL to HTTPS
 * (`createRequestBuilder` / `upgradeToHttpsUrl`), so a plain-HTTP
 * MockWebServer can never answer these tests. Instead of weakening the
 * production HTTPS policy, the fixtures serve real HTTPS with a
 * self-signed certificate generated in memory at test runtime:
 *
 * - no certificate or private key is committed to the repository;
 * - only the test clients built here trust that one certificate;
 * - hostname verification stays on (the certificate carries SANs for
 *   `127.0.0.1` and `localhost`, matching the URLs the tests use);
 * - production clients and their trust manager are untouched.
 */
internal object TestTls {

    private val heldCertificate: HeldCertificate = HeldCertificate.Builder()
        .commonName("127.0.0.1")
        .addSubjectAlternativeName("127.0.0.1")
        .addSubjectAlternativeName("localhost")
        .build()

    private val serverCertificates: HandshakeCertificates =
        HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            .build()

    private val clientCertificates: HandshakeCertificates =
        HandshakeCertificates.Builder()
            .addTrustedCertificate(heldCertificate.certificate)
            .build()

    /** Serves this MockWebServer over HTTPS with the runtime test certificate. */
    fun MockWebServer.useTestHttps() {
        useHttps(serverCertificates.sslSocketFactory())
    }

    /** Trusts only the runtime test certificate; verification stays enabled. */
    fun OkHttpClient.Builder.trustTestTls(): OkHttpClient.Builder =
        sslSocketFactory(
            clientCertificates.sslSocketFactory(),
            clientCertificates.trustManager
        )

    /** Plain test client that trusts the runtime test certificate. */
    fun testClient(): OkHttpClient = OkHttpClient.Builder().trustTestTls().build()
}
