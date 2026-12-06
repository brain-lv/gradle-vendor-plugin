/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import com.sun.net.httpserver.HttpServer
import lv.brain.gradle.distributor.JarCoordinates
import lv.brain.gradle.distributor.MavenCentralSearch
import lv.brain.gradle.distributor.SearchHttp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Retries, the JVM proxy settings and the extra root certificates of the distributor's own requests. */
class VendorHttpTest {

    @TempDir
    lateinit var tmp: File

    @Test
    fun `a rate limit is retried, as long as Retry-After says, and gives up after a few tries`() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val n = calls.incrementAndGet()
            val path = exchange.requestURI.path
            val (status, body) = if (path == "/always" || n == 1) 429 to "slow down" else 200 to "ok"
            exchange.responseHeaders.add("Retry-After", "0")
            exchange.sendResponseHeaders(status, body.length.toLong())
            exchange.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        try {
            val client = java.net.http.HttpClient.newHttpClient()
            fun get(path: String) = VendorHttp.send(
                client,
                java.net.http.HttpRequest.newBuilder(java.net.URI("http://127.0.0.1:${server.address.port}$path")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString()
            )
            assertEquals("ok", get("/once").body())
            assertEquals(2, calls.get())

            calls.set(0)
            assertEquals(429, get("/always").statusCode())
            assertEquals(4, calls.get())
        } finally {
            server.stop(0)
        }
        assertEquals(Duration.ofSeconds(1), VendorHttp.retryPause(1, null))
        assertEquals(Duration.ofSeconds(4), VendorHttp.retryPause(3, "nonsense"))
        assertEquals(Duration.ofSeconds(15), VendorHttp.retryPause(1, "3600"))
    }

    @Test
    fun `the maven central search goes through the JVM proxy settings and answers the proxy's password request`() {
        val seen = ArrayList<String>()
        val credentials = ArrayList<String?>()
        val proxy = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        proxy.createContext("/") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Proxy-Authorization")
            credentials += auth
            if (auth == null) {
                exchange.responseHeaders.add("Proxy-Authenticate", "Basic realm=\"corp\"")
                exchange.sendResponseHeaders(407, -1)
                exchange.close()
                return@createContext
            }
            seen += exchange.requestURI.toString()
            val body = """{"response":{"docs":[{"g":"org.example","a":"example-time","v":"6.0"}]}}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        proxy.start()
        // what systemProp.http.proxyHost and friends in gradle.properties set for a build
        val settings = mapOf(
            "http.proxyHost" to "127.0.0.1", "http.proxyPort" to proxy.address.port.toString(),
            "http.proxyUser" to "builder", "http.proxyPassword" to "secret"
        )
        val before = settings.keys.associateWith { System.getProperty(it) }
        settings.forEach { (key, value) -> System.setProperty(key, value) }
        try {
            val client = { VendorHttp.client(Duration.ofSeconds(5), emptyList(), null) }
            // the host does not exist: only the proxy can answer
            val search = MavenCentralSearch(SearchHttp(null, null, client), "http://search.invalid")
            assertEquals(listOf(JarCoordinates("org.example", "example-time", "6.0")), search.bySha1("0123abcd"))
            assertTrue(seen.single().startsWith("http://search.invalid/solrsearch/select?q="), seen.toString())
            val basic = "Basic " + java.util.Base64.getEncoder().encodeToString("builder:secret".toByteArray())
            assertEquals(listOf(null, basic), credentials)
        } finally {
            before.forEach { (key, value) -> if (value == null) System.clearProperty(key) else System.setProperty(key, value) }
            proxy.stop(0)
        }
    }

    private fun keytool(vararg args: String) {
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val process = ProcessBuilder(keytool, *args).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, output)
    }

    @Test
    fun `extra root certificates are read from pem files and trust stores`() {
        val store = File(tmp, "ca.p12")
        keytool("-genkeypair", "-alias", "corp-ca", "-keyalg", "EC", "-dname", "CN=Corp Proxy CA", "-validity", "2",
            "-storetype", "PKCS12", "-keystore", store.path, "-storepass", "changeit")
        val pem = File(tmp, "corp-ca.pem")
        keytool("-exportcert", "-rfc", "-alias", "corp-ca", "-keystore", store.path, "-storepass", "changeit", "-file", pem.path)

        assertEquals("CN=Corp Proxy CA", VendorHttp.certificates(pem, null).single().subjectX500Principal.name)
        assertEquals("CN=Corp Proxy CA", VendorHttp.certificates(store, "changeit").single().subjectX500Principal.name)
        VendorHttp.sslContext(listOf(pem), null)
        VendorHttp.client(Duration.ofSeconds(5), listOf(pem), null)
        assertThrows(IllegalArgumentException::class.java) { VendorHttp.sslContext(listOf(File(tmp, "missing.pem")), null) }
    }
}
