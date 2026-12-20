/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest

internal fun interface SearchTransport {
    fun get(uri: String, accept: String): String?
}

internal interface JarSearch {
    val description: String
    fun bySha1(sha1: String): List<JarCoordinates>
    fun byFileName(fileName: String): List<JarCoordinates>
}

internal class ArtifactorySearch(
    url: String,
    private val http: SearchTransport,
    private val repository: String? = null
) : JarSearch {
    private val base = RepositoryLookup.artifactoryBase(url)
    override val description = "Artifactory $base"

    override fun bySha1(sha1: String) = results("checksum?sha1=$sha1")
    override fun byFileName(fileName: String) = results("artifact?name=${RepositoryLookup.encode(fileName)}")

    private fun results(query: String): List<JarCoordinates> {
        val scope = repository?.let { "&repos=${RepositoryLookup.encode(it)}" }.orEmpty()
        val body = http.get("$base/api/search/$query$scope", "application/json") ?: return emptyList()
        return RepositoryLookup.rows(body, "results").mapNotNull { result ->
            val storage = result.text("uri")?.substringAfter("/api/storage/", "") ?: return@mapNotNull null
            RepositoryLookup.fromMavenPath(storage.substringAfter('/', ""))
        }.distinct()
    }
}

internal class MavenCentralSearch(private val http: SearchTransport, url: String = RepositoryLookup.CENTRAL) : JarSearch {
    private val base = url.trimEnd('/')
    override val description = "Maven Central search ($base)"

    override fun bySha1(sha1: String) = docs("1:\"$sha1\"")

    override fun byFileName(fileName: String): List<JarCoordinates> {
        val (artifact, version) = RecognitionEngine.parseFileName(File(fileName))
        if (version == null) return emptyList()
        return docs("a:\"$artifact\" AND v:\"$version\"").filter { it.name == artifact && it.version == version }
    }

    private fun docs(query: String): List<JarCoordinates> {
        val body = http.get("$base/solrsearch/select?q=${RepositoryLookup.encode(query)}&rows=20&wt=json", "application/json")
            ?: return emptyList()
        return RepositoryLookup.rows(body, "docs").mapNotNull { doc ->
            val group = doc.text("g") ?: return@mapNotNull null
            val artifact = doc.text("a") ?: return@mapNotNull null
            val version = doc.text("v") ?: doc.text("latestVersion") ?: return@mapNotNull null
            JarCoordinates(group, artifact, version)
        }.distinct()
    }
}

private fun JsonObject.text(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { it.isNotBlank() }

internal object RepositoryLookup {
    const val CENTRAL = "https://search.maven.org"

    fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    fun rows(body: String, key: String): List<JsonObject> {
        try {
            val root = JsonParser.parseString(body).asJsonObject
            val parent = if (key == "docs") root.getAsJsonObject("response") else root
            return parent.getAsJsonArray(key).map { it.asJsonObject }
        } catch (e: RuntimeException) {
            throw IOException("Invalid search response. Check the repository type and search API URL.", e)
        }
    }

    fun lookup(search: JarSearch, sha1: String, fileName: String, byName: Boolean = true): FoundIdentity? {
        choose(search.bySha1(sha1), fileName)?.let { return FoundIdentity(it, FoundIdentity.SHA1) }
        if (!byName) return null
        return choose(search.byFileName(fileName), fileName)?.let { FoundIdentity(it, FoundIdentity.NAME) }
    }

    fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().buffered(64 * 1024).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * `group:name:version` from a Maven repository path such as `org/acme/lib/9.1/lib-9.1.jar`, or `null` when the
     * path does not have the Maven layout.
     */
    fun fromMavenPath(path: String): JarCoordinates? {
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.size < 4) return null
        val fileName = segments[segments.size - 1]
        val version = segments[segments.size - 2]
        val artifact = segments[segments.size - 3]
        if (!fileName.startsWith("$artifact-$version") || !fileName.endsWith(".jar")) return null
        return JarCoordinates(segments.dropLast(3).joinToString("."), artifact, version)
    }

    fun artifactoryBase(url: String): String {
        val trimmed = url.trimEnd('/')
        // Match a path segment only. The host itself can start with "artifactory".
        val path = java.net.URI(trimmed).rawPath
        val marker = Regex("/artifactory(?=/|$)").find(path) ?: return "$trimmed/artifactory"
        return trimmed.removeSuffix(path) + path.take(marker.range.last + 1)
    }

    fun choose(hits: List<JarCoordinates>, fileName: String): JarCoordinates? {
        val distinct = hits.distinct()
        if (distinct.size <= 1) return distinct.firstOrNull()
        val named = distinct.filter { fileName.startsWith("${it.name}-${it.version}") }
        if (named.size == 1) return named.single()
        val groups = (named.ifEmpty { distinct }).map { it.group }.distinct()
        return if (groups.size == 1) (named.ifEmpty { distinct }).minByOrNull { it.toString() } else null
    }
}
