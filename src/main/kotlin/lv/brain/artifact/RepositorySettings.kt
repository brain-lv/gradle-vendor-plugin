/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.artifact

import lv.brain.gradle.distributor.ArtifactorySearch
import lv.brain.gradle.distributor.MavenCentralSearch
import lv.brain.gradle.distributor.RecognitionEngine
import lv.brain.gradle.distributor.RepositoryLookup
import lv.brain.gradle.distributor.SearchTransport
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.Properties

internal object RepositorySettings {
    fun create(settings: Properties): ConfiguredRecognizer {
        fun value(key: String) = settings.getProperty("vendor.$key")?.trim()?.takeIf { it.isNotEmpty() }
        val group = value("jarGroup")
        val version = value("version")
        val rules = settings.stringPropertyNames().filter { it.matches(Regex("""vendor\.rule\.\d+""")) }
            .sortedBy { it.substringAfterLast('.').toInt() }.map { settings.getProperty(it) }
        val exclusions = RecognitionEngine.MavenExclusions(value("maven.exclude").orEmpty(), value("maven.excludeLicenses").orEmpty())
        val mode = value("identify") ?: "off"
        if (mode == "off" || mode == "false") return ConfiguredRecognizer(group, version, rules, exclusions, null)

        val central = mode == "central" || mode == "true"
        val configuredUrl = value("identify.url")
        val url = when {
            central -> configuredUrl ?: RepositoryLookup.CENTRAL
            mode == "artifactory" -> requireNotNull(configuredUrl) { "Set vendor.identify.url to the Artifactory base URL." }
            mode.startsWith("https://") || mode.startsWith("http://") -> {
                require(configuredUrl == null) { "Set the Artifactory URL only once." }
                mode
            }
            else -> throw IllegalArgumentException("Use vendor.identify=off, central, artifactory or an Artifactory URL.")
        }
        val endpoint = runCatching { URI(url) }.getOrNull()
        require(endpoint != null && endpoint.host != null && endpoint.userInfo == null &&
            endpoint.query == null && endpoint.fragment == null &&
            (endpoint.scheme == "https" || (endpoint.scheme == "http" && endpoint.host == "127.0.0.1"))) {
            "Use an HTTPS search URL without embedded credentials, query or fragment. HTTP is allowed only on 127.0.0.1."
        }
        val byName = (value("identify.byName") ?: "true").toBooleanStrictOrNull()
        require(byName != null) { "Set vendor.identify.byName to true or false." }
        val seconds = (value("identify.timeoutSeconds") ?: "20").toLongOrNull()
        require(seconds != null && seconds in 1..300) { "Set vendor.identify.timeoutSeconds between 1 and 300." }
        val user = value("identify.username")
        val secret = value("identify.password") ?: value("identify.passwordEnv")?.let { variable ->
            requireNotNull(System.getenv(variable)?.takeIf { it.isNotBlank() }) {
                "Set the environment variable named by vendor.identify.passwordEnv."
            }
        }
        require(user == null || secret != null) { "Set vendor.identify.passwordEnv for the configured username." }
        require(secret == null || endpoint.host.lowercase() != "search.maven.org") {
            "Remove credentials for public Maven Central Search."
        }
        val auth = when {
            secret == null -> null
            user == null -> "Bearer $secret"
            else -> "Basic " + Base64.getEncoder().encodeToString("$user:$secret".toByteArray())
        }
        val http = RepositoryHttp(Duration.ofSeconds(seconds), auth)
        val repository = value("identify.repository")
        require(!central || repository == null) { "vendor.identify.repository applies only to Artifactory." }
        val search = if (central) MavenCentralSearch(http, url) else ArtifactorySearch(url, http, repository)
        return ConfiguredRecognizer(group, version, rules, exclusions) { jar ->
            RepositoryLookup.lookup(search, RepositoryLookup.sha1(jar), jar.name, byName)
        }
    }
}

private class RepositoryHttp(private val timeout: Duration, private val authorization: String?) : SearchTransport {
    private val client by lazy {
        HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build()
    }

    override fun get(uri: String, accept: String): String? {
        val request = HttpRequest.newBuilder(URI(uri)).timeout(timeout).header("Accept", accept)
        authorization?.let { request.header("Authorization", it) }
        val response = try {
            client.send(request.build(), HttpResponse.BodyHandlers.ofString())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Repository search interrupted.", e)
        }
        return when (val status = response.statusCode()) {
            200 -> response.body()
            404 -> null
            401, 403 -> throw IOException("HTTP $status. Check vendor.identify.username, vendor.identify.passwordEnv and search permissions.")
            else -> throw IOException("Repository search returned HTTP $status. Check the search endpoint and retry.")
        }
    }
}
