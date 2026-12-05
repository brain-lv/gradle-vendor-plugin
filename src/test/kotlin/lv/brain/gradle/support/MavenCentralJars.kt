/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.support

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assumptions
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Real jars from Maven Central for the tests that need them, so that the network never makes a build fail.
 *
 * - Every file is downloaded once into `build/test-maven-cache/maven2` (Maven layout) and reused by later runs and
 *   other test classes; that folder also serves as a local Maven repository ([mirror]).
 * - A rate limit (HTTP 429), a server error or a broken connection is retried with a growing pause (`Retry-After` is
 *   honoured up to [MAX_PAUSE]).
 * - When Central still cannot deliver, the test is **skipped** (a JUnit assumption), not failed, and every later
 *   download of the run is skipped at once instead of waiting again.
 */
object MavenCentralJars {
    private const val CENTRAL = "https://repo.maven.apache.org/maven2"
    private const val ATTEMPTS = 4
    private const val MIRROR = "maven2"
    private val MAX_PAUSE = Duration.ofSeconds(20)

    private val cache = File(System.getProperty("user.dir"), "build/test-maven-cache")
    private val client: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
    }

    @Volatile
    private var unavailable: String? = null

    /**
     * Arguments for a TestKit build that resolves from Maven Central: Gradle retries a refused or broken request more
     * often and waits longer between the tries than its defaults (3 tries, 1 s apart).
     */
    val GRADLE_RETRY_ARGUMENTS = arrayOf(
        "-Dorg.gradle.internal.repository.max.retries=6",
        "-Dorg.gradle.internal.repository.initial.backoff=2000"
    )

    private val NETWORK_FAILURES = listOf(
        "Received status code 429", "Too Many Requests", "Received status code 50", "Could not GET 'https://repo",
        "Could not HEAD 'https://repo", "Connect to repo", "UnknownHostException", "Read timed out"
    )

    /**
     * Skips the calling test when [result] failed because Maven Central refused or dropped a request; fails it, with the
     * output, when the build failed for any other reason.
     */
    fun skipIfUnavailable(result: BuildResult) {
        val failed = result.tasks.any { it.outcome == TaskOutcome.FAILED } || "BUILD FAILED" in result.output
        if (!failed) return
        val cause = NETWORK_FAILURES.firstOrNull { it in result.output }
        if (cause != null) {
            unavailable = cause
            Assumptions.abort<Unit>("Maven Central is not available to the test build ($cause)")
        }
        throw AssertionError("The build failed:\n${result.output}")
    }

    /** The jar `group:artifact:version`, from the cache or Maven Central; skips the calling test when it cannot be had. */
    fun jar(coordinate: String): File {
        val (group, artifact, version) = coordinate.split(':')
        return jar(group, artifact, version)
    }

    fun jar(group: String, artifact: String, version: String): File =
        file(path(group, artifact, version, "jar")) ?: run {
            Assumptions.abort<Unit>("${group}:${artifact}:${version} is not on Maven Central")
            error("unreachable")
        }

    /**
     * A local copy of Maven Central with only the `.pom` and `.jar.sha1` files of [coordinates] (`group:artifact:version`),
     * for `vendor.mavenCheck.url`: the Maven check then runs without network and always sees the same answers. Files
     * Central does not have are left out, as Central would answer.
     */
    fun mirror(coordinates: Collection<String>): File {
        coordinates.forEach { coordinate ->
            val (group, artifact, version) = coordinate.split(':')
            file(path(group, artifact, version, "pom"))
            file(path(group, artifact, version, "jar.sha1"))
        }
        return File(cache, MIRROR)
    }

    private fun path(group: String, artifact: String, version: String, extension: String) =
        "${group.replace('.', '/')}/$artifact/$version/$artifact-$version.$extension"

    /** A file of Maven Central by its repository path, or `null` when Central does not have it (HTTP 404). */
    private fun file(path: String): File? {
        val target = File(cache, "$MIRROR/$path")
        val missing = File(cache, "$MIRROR/$path.missing")
        if (target.isFile && target.length() > 0) return target
        if (missing.isFile) return null
        unavailable?.let { Assumptions.abort<Unit>("Maven Central is not available in this run ($it)") }

        val url = "$CENTRAL/$path"
        var problem = ""
        for (attempt in 1..ATTEMPTS) {
            val response = runCatching {
                client.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMinutes(2)).build(), HttpResponse.BodyHandlers.ofByteArray())
            }
            val status = response.getOrNull()?.statusCode()
            if (status == 200) {
                target.parentFile.mkdirs()
                val part = File(target.parentFile, "${target.name}.${ProcessHandle.current().pid()}.part")
                part.writeBytes(response.getOrThrow().body())
                if (!part.renameTo(target)) part.delete()
                return target
            }
            if (status == 404) {
                missing.parentFile.mkdirs()
                missing.writeText("")
                return null
            }
            problem = if (status != null) "HTTP $status for $url" else "${response.exceptionOrNull()?.javaClass?.simpleName} for $url"
            val retryable = status == null || status == 429 || status >= 500
            if (!retryable || attempt == ATTEMPTS) break
            Thread.sleep(pause(attempt, response.getOrNull()).toMillis())
        }
        unavailable = problem
        Assumptions.abort<Unit>("Maven Central is not available: $problem")
        error("unreachable")
    }

    private fun pause(attempt: Int, response: HttpResponse<*>?): Duration {
        val retryAfter = response?.headers()?.firstValue("Retry-After")?.orElse(null)?.trim()?.toLongOrNull()?.let(Duration::ofSeconds)
        val backoff = Duration.ofSeconds(2L shl (attempt - 1))
        return minOf(retryAfter ?: backoff, MAX_PAUSE)
    }
}
