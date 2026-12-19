/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.ZipInputStream

object ZipExtractor {
    private const val READY_MARKER = ".vendor-ready"

    fun isUnpacked(extractDir: File): Boolean = File(extractDir, READY_MARKER).isFile

    fun isCurrent(zipFile: File, extractDir: File, expectedSha256: String? = null, publicKey: String? = null): Boolean {
        val marker = File(extractDir, READY_MARKER)
        return marker.isFile && (expectedSha256 == null || sha256(zipFile) == expectedSha256) &&
            marker.readText() == fingerprint(zipFile, expectedSha256, publicKey)
    }

    fun unpackedFingerprint(extractDir: File): String =
        File(extractDir, READY_MARKER).takeIf { it.isFile }?.readText()?.lineSequence()?.firstOrNull { it.startsWith("content=") }.orEmpty()

    fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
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

    fun extractIfChanged(
        zipFile: File,
        extractDir: File,
        expectedSha256: String? = null,
        signatureFile: File? = null,
        publicKey: String? = null
    ) {
        val logger = org.gradle.api.logging.Logging.getLogger(ZipExtractor::class.java)
        val start = System.nanoTime()
        if (publicKey != null) VendorSignature.requireValid(zipFile, signatureFile, publicKey)
        if (expectedSha256 != null) requireSha256(zipFile, expectedSha256)

        val verified = System.nanoTime()
        logger.info("Vendor verification ns={}", verified - start)
        // The verified digest already identifies the complete file. Never trust a marker instead of checking the pin.
        val expected = fingerprint(zipFile, expectedSha256, publicKey)
        val marker = File(extractDir, READY_MARKER)
        fun current() = marker.isFile && marker.readText() == expected
        if (current()) return
        extractDir.parentFile.mkdirs()
        val lockFile = File(extractDir.parentFile, "${extractDir.name}.lock")
        RandomAccessFile(lockFile, "rw").channel.use { channel ->
            channel.lock().use {
                if (!current()) {
                    replaceWithStaging(zipFile, extractDir, expected)
                    logger.info("Vendor unpack ns={}", System.nanoTime() - verified)
                }
            }
        }
    }

    private fun requireSha256(zipFile: File, expected: String) {
        val actual = sha256(zipFile)
        if (actual != expected) {
            throw org.gradle.api.GradleException(
                "The vendor distribution ${zipFile.name} has the SHA-256 $actual, but vendor.sha256 expects $expected. " +
                    "The file is damaged or not the expected release; it was not unpacked. Check vendor.version and " +
                    "vendor.url. Run ./gradlew vendorConfig in the distributor and get the correct ZIP and pin through a trusted channel. " +
                    "Set vendor.sha256=<trusted 64 hex digits> only after review. https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/troubleshooting.md#wrong-checksum"
            )
        }
    }

    private fun replaceWithStaging(zipFile: File, extractDir: File, fingerprint: String) {
        val stagingDir = Files.createTempDirectory(extractDir.parentFile.toPath(), ".vendor-staging-")
        try {
            unzip(zipFile, stagingDir.toFile())
            Files.writeString(stagingDir.resolve(READY_MARKER), fingerprint, StandardOpenOption.CREATE_NEW)
            deleteTree(extractDir.toPath())
            Files.move(stagingDir, extractDir.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            deleteTree(stagingDir)
        }
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        // Files.walk does not follow symbolic links, including links in an old cache.
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
    }

    private fun checkedEntry(root: Path, name: String): Path {
        fun unsafe(): Nothing = error(
            "Illegal ZIP entry outside target directory: $name. This could overwrite unrelated files. " +
                "Reject the ZIP and request a clean ./gradlew packageVendorDistribution. https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/troubleshooting.md#unsafe-entry"
        )
        // Apply the same rules on Unix and Windows, including UNC, drives and alternate streams.
        if (name.isEmpty() || name.startsWith('/') || '\\' in name || ':' in name || '\u0000' in name ||
            name.split('/').any { it == ".." }
        ) unsafe()
        val candidate = root.resolve(name).normalize()
        if (candidate == root || candidate == root.resolve(READY_MARKER)) unsafe()
        if (candidate.startsWith(root)) {
            var part = root
            for (segment in root.relativize(candidate)) {
                part = part.resolve(segment)
                if (Files.isSymbolicLink(part)) unsafe()
            }
            val canonical = candidate.toFile().canonicalFile.toPath()
            if (canonical == root) unsafe()
            if (canonical.startsWith(root)) return canonical
        }
        unsafe()
    }

    internal fun unzip(zipFile: File, targetDir: File) {
        check(!Files.isSymbolicLink(targetDir.toPath())) { "Refusing a symbolic link as the extraction directory" }
        val root = targetDir.toPath().toRealPath()
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(zipFile.inputStream().buffered(128 * 1024)).use { zis ->
            generateSequence { zis.nextEntry }.forEach { entry ->
                val outputPath = checkedEntry(root, entry.name)
                if (entry.isDirectory) {
                    Files.createDirectories(outputPath)
                } else {
                    Files.createDirectories(outputPath.parent)
                    // Never restore Unix link metadata. A link payload is inert data in a new regular file.
                    Files.newOutputStream(outputPath, StandardOpenOption.CREATE_NEW, LinkOption.NOFOLLOW_LINKS).use { output ->
                        while (true) {
                            val count = zis.readNBytes(buffer, 0, buffer.size)
                            if (count == 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun contentDigest(zipFile: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        java.util.zip.ZipFile(zipFile).use { zip ->
            for (entry in zip.entries()) digest.update("${entry.name}\u0000${entry.crc}:${entry.size}\n".toByteArray(Charsets.UTF_8))
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fingerprint(zipFile: File, expectedSha256: String?, publicKey: String?): String =
        "source=${zipFile.canonicalPath}\nsize=${zipFile.length()}\ncontent=${expectedSha256 ?: contentDigest(zipFile)}\n" +
            (expectedSha256?.let { "sha256=$it\n" } ?: "") +
            (publicKey?.let { "signedBy=${VendorSignature.keyId(it)}\n" } ?: "")
}
