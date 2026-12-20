/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Unpacking a distribution: only when its content changed, never outside the target, verified first when asked. */
class ZipExtractorTest {

    @TempDir
    lateinit var tmp: File

    private val target get() = File(tmp, "unpacked/2026.1.0")

    private fun zip(name: String, vararg entries: Pair<String, String>): File = File(tmp, name).apply {
        ZipOutputStream(outputStream()).use { out ->
            entries.forEach { (path, text) ->
                out.putNextEntry(ZipEntry(path))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
    }

    @Test
    fun `a zip is unpacked once and again only when its content changes`() {
        val zip = zip("sdk.zip", "ivy/layout.txt" to "v2", "lib/a.txt" to "a")

        ZipExtractor.extractIfChanged(zip, target)
        assertEquals("a", File(target, "lib/a.txt").readText())
        assertTrue(ZipExtractor.isCurrent(zip, target))
        assertTrue(ZipExtractor.unpackedFingerprint(target).startsWith("content="))

        File(target, "lib/a.txt").writeText("touched")
        ZipExtractor.extractIfChanged(zip, target)
        assertEquals("touched", File(target, "lib/a.txt").readText(), "an unchanged zip is not unpacked again")

        zip("sdk.zip", "ivy/layout.txt" to "v2", "lib/b.txt" to "b")
        assertFalse(ZipExtractor.isCurrent(zip, target))
        ZipExtractor.extractIfChanged(zip, target)
        assertEquals("b", File(target, "lib/b.txt").readText())
        assertFalse(File(target, "lib/a.txt").exists(), "files of the previous content are gone")
    }

    @Test
    fun `an entry that points outside the target folder is refused and nothing is unpacked`() {
        val zip = zip("evil.zip", "ok.txt" to "fine", "../escaped.txt" to "bad")

        val failure = assertThrows<IllegalStateException> { ZipExtractor.extractIfChanged(zip, target) }

        assertTrue("Illegal ZIP entry outside target directory: ../escaped.txt" in failure.message!!, failure.message)
        assertFalse(File(target.parentFile, "escaped.txt").exists())
        assertFalse(target.exists())
    }

    @Test
    fun `unsafe paths never replace the previous delivery or escape staging`() {
        ZipExtractor.extractIfChanged(zip("good.zip", "old" to "preserved"), target)
        val outside = File(tmp, "evil")
        for (path in listOf("../../evil", "folder/../../../evil", "../2026.1.0/evil", "..\\..\\evil",
            outside.absolutePath, "/absolute", "C:/evil", "C:evil", "\\\\host\\share\\evil", ".vendor-ready")) {
            val archive = zip("bad.zip", "safe/first" to "ok", path to "bad")
            assertThrows<IllegalStateException> { ZipExtractor.extractIfChanged(archive, target, ZipExtractor.sha256(archive)) }
            assertFalse(outside.exists())
            assertEquals("preserved", File(target, "old").readText())
            assertFalse(File(target, "safe").exists())
            assertFalse(target.parentFile.listFiles().orEmpty().any { it.name.startsWith(".vendor-staging-") })
        }
    }

    @Test
    fun `Unix symlink metadata cannot redirect a later write`() {
        val archive = zip("links.zip", "link" to "../../outside", "link/evil" to "bad")
        // Mark the first central directory entry as a Unix symlink (0120777).
        val bytes = archive.readBytes()
        val header = (0..bytes.size - 4).first { i ->
            bytes[i] == 80.toByte() && bytes[i + 1] == 75.toByte() && bytes[i + 2] == 1.toByte() && bytes[i + 3] == 2.toByte()
        }
        bytes[header + 5] = 3
        bytes[header + 40] = 0xff.toByte()
        bytes[header + 41] = 0xa1.toByte()
        archive.writeBytes(bytes)
        File(tmp, "outside").mkdir()
        assertThrows<java.io.IOException> { ZipExtractor.extractIfChanged(archive, target) }
        assertFalse(File(tmp, "outside/evil").exists())
        assertFalse(target.exists())
    }

    @Test
    fun `existing links in the destination cannot redirect extraction`() {
        target.mkdirs()
        val link = File(target, "link").toPath()
        try {
            java.nio.file.Files.createSymbolicLink(link, tmp.toPath())
        } catch (e: java.nio.file.FileSystemException) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Symlink creation unavailable: ${e.reason}")
        }
        assertThrows<IllegalStateException> { ZipExtractor.unzip(zip("bad.zip", "link/evil" to "bad"), target) }
        assertFalse(File(tmp, "evil").exists())
    }

    @Test
    fun `the expected SHA-256 is checked before unpacking`() {
        val zip = zip("sdk.zip", "a.txt" to "a")

        val failure = assertThrows<GradleException> { ZipExtractor.extractIfChanged(zip, target, expectedSha256 = "0".repeat(64)) }
        assertTrue("vendor.sha256 expects ${"0".repeat(64)}" in failure.message!!, failure.message)
        assertTrue("vendor.sha256=<trusted 64 hex digits>" in failure.message!! && "#wrong-checksum" in failure.message!!)
        assertFalse(target.exists())

        ZipExtractor.extractIfChanged(zip, target, expectedSha256 = ZipExtractor.sha256(zip))
        assertTrue(File(target, "a.txt").isFile)
        assertFalse(ZipExtractor.isCurrent(zip, target, expectedSha256 = "1".repeat(64)), "another expected hash verifies again")
    }

    @Test
    fun `a cached pin is verified again without extracting an unchanged delivery`() {
        val archive = zip("sdk.zip", "a.txt" to "a")
        val pin = ZipExtractor.sha256(archive)
        ZipExtractor.extractIfChanged(archive, target, pin)
        val sentinel = File(target, "sentinel").apply { writeText("keep") }
        ZipExtractor.extractIfChanged(archive, target, pin)
        assertTrue(sentinel.exists())
        zip("sdk.zip", "a.txt" to "b")
        assertFalse(ZipExtractor.isCurrent(archive, target, pin))
        assertThrows<GradleException> { ZipExtractor.extractIfChanged(archive, target, pin) }
        assertEquals("a", File(target, "a.txt").readText())
        ZipExtractor.extractIfChanged(archive, target, ZipExtractor.sha256(archive))
        assertEquals("b", File(target, "a.txt").readText())
        assertFalse(sentinel.exists())
    }
}
