/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File
import java.net.Authenticator
import java.net.PasswordAuthentication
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
 * `publishVendorMavenRepository`): extra root certificates, for example of a company proxy that inspects TLS.
 *
 * The proxy is Gradle's own: the JVM proxy settings, which `systemProp.https.proxyHost`, `systemProp.https.proxyPort`,
 * `systemProp.https.proxyUser`, `systemProp.https.proxyPassword` and `systemProp.http.nonProxyHosts` in
 * `gradle.properties` set for the whole build (the `http.` ones for `http://` URLs).
 */
abstract class VendorHttpSettings {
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
        VendorHttp.client(connectTimeout, trustCertificates.files.toList(), trustStorePassword.orNull)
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

    /**
     * A client that goes through the JVM's proxy settings (the default proxy selector reads `https.proxyHost`,
     * `https.proxyPort`, `http.proxyHost`, `http.proxyPort` and `http.nonProxyHosts`), answers a proxy that asks for a
     * password with `https.proxyUser` / `https.proxyPassword` (`http.` for `http://` URLs), and trusts
     * [trustCertificates] in addition to the JDK's roots.
     */
    fun client(connectTimeout: Duration, trustCertificates: List<File>, trustStorePassword: String?, repositoryAuth: Boolean = false): HttpClient {
        val builder = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(if (repositoryAuth) HttpClient.Redirect.NEVER else HttpClient.Redirect.NORMAL)
        if (!repositoryAuth || System.getProperty("https.proxyUser") != null) builder.authenticator(ProxyCredentials)
        if (trustCertificates.isNotEmpty()) builder.sslContext(sslContext(trustCertificates, trustStorePassword))
        return builder.build()
    }

    /** The proxy user and password of the JVM proxy settings, read when the proxy asks for them. */
    private object ProxyCredentials : Authenticator() {
        override fun getPasswordAuthentication(): PasswordAuthentication? {
            if (requestorType != RequestorType.PROXY) return null
            val scheme = requestingURL?.protocol?.lowercase() ?: "https"
            val other = if (scheme == "http") "https" else "http"
            fun prop(name: String) = System.getProperty("$scheme.$name")?.takeIf { it.isNotEmpty() }
                ?: System.getProperty("$other.$name")?.takeIf { it.isNotEmpty() }
            val user = prop("proxyUser") ?: return null
            val password = prop("proxyPassword") ?: return null
            return PasswordAuthentication(user, password.toCharArray())
        }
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
