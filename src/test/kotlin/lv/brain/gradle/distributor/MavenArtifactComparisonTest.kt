/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDate

class MavenArtifactComparisonTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `manifest normalization preserves functional attributes and reports bounded entry changes`() {
        val reference = File(dir, "lib.jar")
        val vendor = File(dir, "vendor.jar")
        val repository = VendorMavenLookup(dir.toURI().toString())
        fun compare() = MavenArtifactComparison.compare(vendor, "lib.jar", VendorMavenLayout.digest(vendor, "SHA-256"), repository)
        fun manifest(builder: String, main: String) = "META-INF/MANIFEST.MF" to
            "Manifest-Version: 1.0\r\nCreated-By: $builder\r\nMain-Class: $main\r\n\r\n".toByteArray()
        val files = (1..12).associate { "fixtures/Type$it.class" to SyntheticJars.clazz("fixtures/Type$it") }
        SyntheticJars.write(reference, files + manifest("first", "fixtures.Type1"))
        SyntheticJars.write(vendor, files + manifest("second", "fixtures.Type1"))
        assertEquals("repackaged", compare().status)
        SyntheticJars.write(vendor, mapOf(manifest("second", "fixtures.Type2"), "extra" to byteArrayOf()))
        val diff = compare()
        assertEquals("differs", diff.status)
        assertTrue("removed classes (12)" in diff.summary && "and 2 more" in diff.summary)
        assertTrue("modified resources (1): META-INF/MANIFEST.MF" in diff.summary)
        assertTrue("added resources (1): extra" in diff.summary)
        File(dir, "lib.jar.sha256").writeText(VendorMavenLayout.digest(reference, "SHA-256"))
        reference.copyTo(vendor, overwrite = true)
        reference.delete()
        assertEquals("match", compare().status)
    }

    @Test
    fun `approval binds both coordinates and exact vendor bytes and expires at start of UTC date`() {
        val hash = "a".repeat(64)
        val rules = Modification.parse("g:a:1|$hash|reviewed backport|DEMO|2030-01-01")
        val original = ArtifactVerdict("differs", "expected", "modified")
        val today = LocalDate.parse("2029-12-31")
        assertEquals("allowlisted", original.approved("g:a:1", hash, rules, today).status)
        assertEquals(original, original.approved("g:a:2", hash, rules, today))
        assertEquals(original, original.approved("g:a:1", "b".repeat(64), rules, today))
        assertEquals(original, original.approved("g:a:1", hash, rules, today.plusDays(1)))
    }
}
