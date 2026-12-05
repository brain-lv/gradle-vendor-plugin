/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Duration
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * How the distributor tasks reach the network themselves (`identifyVendorJars`, `verifyVendorAgainstMaven`,
 * `publishVendorMavenRepository`): an HTTP proxy and extra root certificates, for example of a company proxy that
 * inspects TLS.
 *
 * Without [proxy] the JVM's proxy settings are used, so `systemProp.https.proxyHost` and `systemProp.https.proxyPort`
 * in `gradle.properties` work as for the rest of Gradle.
 */
abstract class VendorHttpSettings {
    /** `host:port` or `http://host:port` of the HTTP proxy, from `vendor.http.proxy`; not set: the JVM's proxy settings. */
    @get:Input
    @get:Optional
    abstract val proxy: Property<String>

    /** The proxy user, from `vendor.http.proxyUser`, else `systemProp.https.proxyUser`. */
    @get:Input
    @get:Optional
    abstract val proxyUser: Property<String>

    /** The proxy password, from `-Pvendor.http.proxyPassword`, `VENDOR_HTTP_PROXY_PASSWORD` or `systemProp.https.proxyPassword`. */
    @get:Internal
    abstract val proxyPassword: Property<String>

    /**
     * Root certificates trusted in addition to the JDK's (`vendor.http.trustCerts`): PEM or DER certificate files (a PEM
     * file may hold several), or `.jks`, `.p12` and `.pfx` trust stores.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val trustCertificates: ConfigurableFileCollection

    /** The password of the trust stores in [trustCertificates], from `-Pvendor.http.trustStorePassword` or `VENDOR_HTTP_TRUST_STORE_PASSWORD`. */
    @get:Internal
    abstract val trustStorePassword: Property<String>

    /** A client that uses these settings. */
    fun client(connectTimeout: Duration): HttpClient =
        VendorHttp.client(connectTimeout, proxy.orNull, proxyUser.orNull, proxyPassword.orNull, trustCertificates.files.toList(), trustStorePassword.orNull)
}

internal object VendorHttp {
    private val RETRY_STATUS = setOf(429, 502, 503, 504)
    private const val ATTEMPTS = 4
    private val MAX_PAUSE: Duration = Duration.ofSeconds(15)

    /**
     * Sends [request] and retries a rate limit (HTTP 429) or a temporary server error (502, 503, 504) up to
     * [ATTEMPTS] times, waiting as `Retry-After` says (at most [MAX_PAUSE]) or 1, 2, 4 seconds.
     */
    fun <T> send(client: HttpClient, request: HttpRequest, handler: HttpResponse.BodyHandler<T>): HttpResponse<T> {
        var attempt = 1
        while (true) {
            val response = client.send(request, handler)
            if (response.statusCode() !in RETRY_STATUS || attempt == ATTEMPTS) return response
            Thread.sleep(retryPause(attempt, response.headers().firstValue("Retry-After").orElse(null)).toMillis())
            attempt++
        }
    }

    /** The pause before try [attempt] + 1: `Retry-After` in seconds when given, else 1, 2, 4 seconds; at most [MAX_PAUSE]. */
    fun retryPause(attempt: Int, retryAfter: String?): Duration {
        val asked = retryAfter?.trim()?.toLongOrNull()?.takeIf { it >= 0 }?.let(Duration::ofSeconds)
        return minOf(asked ?: Duration.ofSeconds(1L shl (attempt - 1)), MAX_PAUSE)
    }

    fun client(
        connectTimeout: Duration,
        proxy: String?,
        proxyUser: String?,
        proxyPassword: String?,
        trustCertificates: List<File>,
        trustStorePassword: String?
    ): HttpClient {
        val builder = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NORMAL)
        proxy?.takeIf { it.isNotBlank() }?.let { builder.proxy(ProxySelector.of(proxyAddress(it))) }
        val user = proxyUser?.takeIf { it.isNotEmpty() } ?: System.getProperty("https.proxyUser")?.takeIf { it.isNotEmpty() }
        val password = proxyPassword ?: System.getProperty("https.proxyPassword")
        if (user != null && password != null) {
            builder.authenticator(object : Authenticator() {
                override fun getPasswordAuthentication(): PasswordAuthentication? =
                    if (requestorType == RequestorType.PROXY) PasswordAuthentication(user, password.toCharArray()) else null
            })
        }
        if (trustCertificates.isNotEmpty()) builder.sslContext(sslContext(trustCertificates, trustStorePassword))
        return builder.build()
    }

    /** `host:port`, `http://host:port` or `https://host:port`; the port defaults to 8080 (80 and 443 for a URL scheme). */
    fun proxyAddress(raw: String): InetSocketAddress {
        val value = raw.trim()
        val invalid = "Invalid vendor.http.proxy '$raw'. Use host:port, e.g. proxy.acme.com:3128."
        val uri = runCatching { URI(if ("://" in value) value else "http://$value") }.getOrElse { throw IllegalArgumentException(invalid, it) }
        val host = uri.host ?: throw IllegalArgumentException(invalid)
        val port = when {
            uri.port > 0 -> uri.port
            "://" !in value -> 8080
            uri.scheme.equals("https", ignoreCase = true) -> 443
            else -> 80
        }
        return InetSocketAddress.createUnresolved(host, port)
    }

    /** The JDK's trusted roots plus the certificates of [files]. */
    fun sslContext(files: List<File>, storePassword: String?): SSLContext {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        defaultTrustManager().acceptedIssuers.forEachIndexed { i, cert -> store.setCertificateEntry("jdk-$i", cert) }
        var added = 0
        for (file in files) {
            require(file.isFile) { "vendor.http.trustCerts: $file does not exist." }
            certificates(file, storePassword).forEach { store.setCertificateEntry("vendor-${added++}", it) }
        }
        require(added > 0) { "vendor.http.trustCerts: no certificate found in ${files.joinToString()}." }
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        return SSLContext.getInstance("TLS").apply { init(null, factory.trustManagers, null) }
    }

    fun certificates(file: File, storePassword: String?): List<X509Certificate> {
        val name = file.name.lowercase()
        if (name.endsWith(".jks") || name.endsWith(".p12") || name.endsWith(".pfx")) {
            val type = if (name.endsWith(".jks")) "JKS" else "PKCS12"
            val store = KeyStore.getInstance(type)
            file.inputStream().use { store.load(it, storePassword?.toCharArray()) }
            return store.aliases().toList().mapNotNull { store.getCertificate(it) as? X509Certificate }
        }
        return file.inputStream().buffered().use { input ->
            CertificateFactory.getInstance("X.509").generateCertificates(input).filterIsInstance<X509Certificate>()
        }
    }

    private fun defaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
