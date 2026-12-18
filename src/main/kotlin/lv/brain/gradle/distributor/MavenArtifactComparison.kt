/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.jar.Manifest
import java.util.zip.ZipFile

internal data class Modification(val gav: String, val hash: String, val reason: String, val ticket: String, val expires: LocalDate) {
    companion object {
        fun parse(raw: String): List<Modification> = raw.split(';').filter { it.isNotBlank() }.map { entry ->
            val fields = entry.split('|').map(String::trim)
            val date = fields.lastOrNull()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            require(fields.size == 5 && fields.none { it.isBlank() } && fields[0].matches(Regex("[^:]+:[^:]+:[^:]+")) &&
                fields[1].matches(Regex("[a-fA-F0-9]{64}")) && date != null
            ) {
                "Invalid modification approval. Set vendor.verify.allow=group:artifact:version|vendorSHA256|reason|ticket|YYYY-MM-DD " +
                    "with a real reason and expiry. $MAVEN_HELP"
            }
            Modification(fields[0], fields[1].lowercase(), fields[2], fields[3], date)
        }
    }
}

internal const val MAVEN_HELP = "https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/troubleshooting.md#maven-verification"

internal data class ArtifactVerdict(val status: String, val expected: String, val summary: String) {
    fun approved(gav: String, actual: String, rules: List<Modification>, today: LocalDate): ArtifactVerdict {
        if (status != "differs") return this
        val rule = rules.find { it.gav == gav && it.hash == actual && today < it.expires } ?: return this
        return copy(status = "allowlisted", summary = "$summary. ${rule.ticket} until ${rule.expires} UTC: ${rule.reason}")
    }
}

internal object MavenArtifactComparison {
    fun compare(jar: File, path: String, actual: String, repo: VendorMavenLookup): ArtifactVerdict {
        val sha256 = repo.text("$path.sha256")?.let { checksum(it, 64) }
        if (sha256 == actual) return ArtifactVerdict("match", "SHA-256 $actual", "Identical")
        val sha1 = if (sha256 == null) repo.text("$path.sha1")?.let { checksum(it, 40) } else null
        if (sha1 != null && sha1 == VendorMavenLayout.digest(jar, "SHA-1")) {
            return ArtifactVerdict("match", "SHA-1 $sha1", "Matches published SHA-1")
        }
        val expected = sha256?.let { "SHA-256 $it" } ?: sha1?.let { "SHA-1 $it" }
        val reference = File.createTempFile("vendor-reference-", ".jar")
        try {
            if (!repo.download(path, reference)) {
                return if (expected == null) ArtifactVerdict("not found", "unavailable", "No published JAR")
                else ArtifactVerdict("differs", expected, "Checksum differs, reference JAR unavailable for content comparison")
            }
            val hash = VendorMavenLayout.digest(reference, "SHA-256")
            check(sha256 == null || sha256 == hash)
            check(sha1 == null || VendorMavenLayout.digest(reference, "SHA-1") == sha1)
            if (hash == actual) return ArtifactVerdict("match", "SHA-256 $hash", "Identical")
            val diff = differences(entries(reference), entries(jar))
            return if (diff.isEmpty()) ArtifactVerdict("repackaged", "SHA-256 $hash", "Equivalent entries after normalization")
            else ArtifactVerdict("differs", "SHA-256 $hash", diff)
        } finally {
            reference.delete()
        }
    }

    private fun checksum(body: String, length: Int): String =
        body.trim().takeWhile { !it.isWhitespace() }.lowercase().also {
            check(it.length == length && it.all { c -> c in "0123456789abcdef" })
        }

    internal fun equivalent(a: File, b: File): Boolean = runCatching { entries(a) == entries(b) }.getOrDefault(false)

    private fun entries(file: File): Map<String, Any> = ZipFile(file).use { zip ->
        val result = mutableMapOf<String, Any>()
        val buffer = ByteArray(32768)
        for (entry in zip.entries()) {
            if (entry.isDirectory) continue
            check(entry.name !in result)
            result[entry.name] = zip.getInputStream(entry).use { input ->
                if (entry.name == "META-INF/MANIFEST.MF") {
                    Manifest(input).apply {
                        listOf("Built-By", "Build-Jdk", "Build-Jdk-Spec", "Created-By", "Build-Time", "Build-Timestamp").forEach {
                            mainAttributes.remove(java.util.jar.Attributes.Name(it))
                        }
                    }
                } else {
                    val digest = MessageDigest.getInstance("SHA-256")
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    java.util.HexFormat.of().formatHex(digest.digest())
                }
            }
        }
        result
    }

    private fun differences(before: Map<String, Any>, after: Map<String, Any>): String {
        val changes = (before.keys + after.keys).sorted().filter { before[it] != after[it] }
        return changes.groupBy { name ->
            val change = when (name) {
                !in before -> "added"
                !in after -> "removed"
                else -> "modified"
            }
            change + if (name.endsWith(".class")) " classes" else " resources"
        }.entries.joinToString("; ") { (kind, names) ->
            val more = if (names.size > 10) " and ${names.size - 10} more" else ""
            "$kind (${names.size}): " + names.take(10).joinToString() + more
        }
    }
}
