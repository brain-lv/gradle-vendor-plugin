/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.TreeMap

/**
 * The answers of one search repository, kept on this machine (`~/.gradle/caches/vendor-identify/`) for every build and
 * every project: a jar that was found once is recognised by its SHA-1 from then on, also after `clean`, without asking
 * the repository again.
 *
 * A hit is kept for good (the same bytes always have the same coordinates). A jar the repository did not know is asked
 * again after [NEGATIVE_TTL], since it may have been published since. Errors are not kept.
 *
 * @param dir the cache folder, or `null` for no cache.
 * @param repository the repository the answers come from; each repository has its own file.
 */
internal class IdentifyCache(dir: File?, repository: String, private val now: Long = System.currentTimeMillis()) {
    private val file: File? = dir?.let { File(it, fileName(repository)) }
    private val entries: MutableMap<String, String> = TreeMap(read())
    private val changed = TreeMap<String, String>()

    /** The cached answer for [sha1] in the format of [JarIdentities.format] (`-` for unknown), or `null` when not cached. */
    fun get(sha1: String): String? {
        val value = entries[sha1] ?: return null
        if (!value.startsWith(UNKNOWN)) return value
        val time = value.substringAfter(' ', "").toLongOrNull() ?: return null
        return if (now - time < NEGATIVE_TTL.toMillis()) UNKNOWN else null
    }

    /** Remembers [value] ([JarIdentities.format]) for [sha1]. */
    fun put(sha1: String, value: String) {
        val stored = if (value == UNKNOWN) "$UNKNOWN $now" else value
        entries[sha1] = stored
        changed[sha1] = stored
    }

    /** Writes the new answers, merged with what other builds wrote meanwhile. */
    fun save() {
        val target = file ?: return
        if (changed.isEmpty()) return
        target.parentFile.mkdirs()
        val merged = TreeMap(read())
        merged.putAll(changed)
        val temp = File(target.parentFile, "${target.name}.${ProcessHandle.current().pid()}.tmp")
        temp.writeText(buildString {
            appendLine("# Answers of a jar search, by SHA-1, kept by the lv.brain.vendor-distributor plugin. Safe to delete.")
            merged.forEach { (sha1, value) -> appendLine("$sha1=$value") }
        })
        runCatching { Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
            .recoverCatching { Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            .onFailure { temp.delete() }
        changed.clear()
    }

    private fun read(): Map<String, String> {
        val source = file?.takeIf { it.isFile } ?: return emptyMap()
        return runCatching { JarIdentities.entries(source) }.getOrDefault(emptyMap())
    }

    companion object {
        private const val UNKNOWN = "-"

        /** How long "the repository does not know this jar" is believed. */
        val NEGATIVE_TTL: Duration = Duration.ofDays(7)

        /** `<host and path>-<hash>.properties`: readable, and different for every repository. */
        fun fileName(repository: String): String {
            val readable = repository.substringAfter("://").replace(Regex("[^A-Za-z0-9.-]+"), "_").trim('_').take(60)
            val hash = MessageDigest.getInstance("SHA-256").digest(repository.trimEnd('/').toByteArray())
                .take(6).joinToString("") { "%02x".format(it) }
            return "$readable-$hash.properties"
        }
    }
}
