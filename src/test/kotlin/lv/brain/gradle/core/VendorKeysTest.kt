/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import lv.brain.gradle.distributor.InitVendorDistributorTask
import lv.brain.gradle.distributor.VendorJarScanner
import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The key schema, the settings that replace several older keys, and the catch-all category. */
class VendorKeysTest {

    @TempDir
    lateinit var tmp: File

    @Test
    fun `a typo gets the closest key of its plugin`() {
        assertEquals("vendor.compilePackages", VendorKeys.suggestion("vendor.compilePackage", KeySide.DISTRIBUTOR))
        assertEquals("vendor.compilePackages", VendorKeys.suggestion("vendor.compilepackages", KeySide.DISTRIBUTOR))
        assertEquals("vendor.category.client", VendorKeys.suggestion("vendor.categroy.client", KeySide.DISTRIBUTOR))
        assertEquals("vendor.localZip", VendorKeys.suggestion("vendor.localzip", KeySide.CONSUMER))
        assertEquals("vendor.acme.version", VendorKeys.suggestion("vendor.acme.verison", KeySide.CONSUMER, listOf("acme")))
        assertNull(VendorKeys.suggestion("vendor.somethingElseEntirely", KeySide.DISTRIBUTOR))
    }

    @Test
    fun `unknown, deprecated and secret keys warn, keys of the other plugin fail`() {
        val warnings = VendorKeys.check(
            listOf("vendor.version", "vendor.rule.1", "vendor.category.client", "vendor.jvmVersion.jline", "vendor.compilePackage",
                "vendor.slimZip", "vendor.publish.password", "other.key"),
            KeySide.DISTRIBUTOR
        )
        assertEquals(3, warnings.size, warnings.joinToString("\n"))
        assertTrue(warnings.any { "vendor.compilePackage" in it && "did you mean vendor.compilePackages" in it }, warnings.joinToString())
        assertTrue(warnings.any { "vendor.slimZip is deprecated" in it && "vendor.zip=both" in it }, warnings.joinToString())
        assertTrue(warnings.any { "VENDOR_PUBLISH_PASSWORD" in it }, warnings.joinToString())

        val error = assertThrows<IllegalArgumentException> { VendorKeys.check(listOf("vendor.url", "vendor.sha256"), KeySide.DISTRIBUTOR) }
        assertTrue("vendor.sha256, vendor.url" in error.message.orEmpty(), error.message)
        assertThrows<IllegalArgumentException> { VendorKeys.check(listOf("vendor.dependencyExcludeClasses"), KeySide.CONSUMER) }

        assertEquals(emptyList<String>(), VendorKeys.check(listOf("vendor.acme.url", "vendor.strict", "vendor.checks.off"), KeySide.CONSUMER, listOf("acme")))
        assertEquals(1, VendorKeys.check(listOf("vendor.other.url"), KeySide.CONSUMER, listOf("acme")).size)
    }

    @Test
    fun `environment variable names`() {
        assertEquals("VENDOR_HTTP_PROXY_PASSWORD", VendorKeys.envName("vendor.http.proxyPassword"))
        assertEquals("VENDOR_PUBLISH_PASSWORD", VendorKeys.envName("vendor.publish.password"))
    }

    @Test
    fun `strict, checks off and the old keys decide the level of a check`() {
        assertEquals("warn", VendorKeys.checkLevel("jpms", false, emptyList(), null, "warn"))
        assertEquals("fail", VendorKeys.checkLevel("jpms", true, emptyList(), null, "warn"))
        assertEquals("off", VendorKeys.checkLevel("jpms", true, listOf("JPMS"), null, "warn"))
        assertEquals("warn", VendorKeys.checkLevel("jpms", true, emptyList(), "warn", "warn"), "an old key still wins")
        assertEquals(listOf("missingClasses", "pom"), VendorKeys.parseChecksOff("missingclasses, pom"))
        assertThrows<IllegalArgumentException> { VendorKeys.parseChecksOff("jpm") }

        assertEquals("fail", DistributorVendorConfig.pomLevel("warn", true, emptyList()))
        assertEquals("add", DistributorVendorConfig.pomLevel("add", true, emptyList()))
        assertEquals("off", DistributorVendorConfig.pomLevel("warn", true, listOf("pom")))
        assertEquals(DistributorVendorConfig.STRICT_MAVEN_FAIL_ON, DistributorVendorConfig.mavenFailOn(null, true, emptyList()))
        assertEquals(emptyList<String>(), DistributorVendorConfig.mavenFailOn(null, true, listOf("maven")))
        assertEquals(listOf("notfound"), DistributorVendorConfig.mavenFailOn("notfound", false, emptyList()))
    }

    @Test
    fun `one identify key, one ignore list and one zip key`() {
        assertEquals(false to null, DistributorVendorConfig.identifyMode(null, "k"))
        assertEquals(false to null, DistributorVendorConfig.identifyMode("off", "k"))
        assertEquals(true to null, DistributorVendorConfig.identifyMode("central", "k"))
        assertEquals(true to null, DistributorVendorConfig.identifyMode("true", "k"))
        assertEquals(true to "settings", DistributorVendorConfig.identifyMode("Settings", "k"))
        assertEquals(true to "https://acme.jfrog.io/artifactory", DistributorVendorConfig.identifyMode("https://acme.jfrog.io/artifactory", "k"))
        assertThrows<IllegalArgumentException> { DistributorVendorConfig.identifyMode("artifactory", "k") }

        val (classes, jars) = DistributorVendorConfig.splitIgnore(listOf("com.vendor.shaded", "com.*.internal.**", "client/lib/legacy-", "old.jar"))
        assertEquals(listOf("com.vendor.shaded", "com.*.internal.**"), classes)
        assertEquals(listOf("client/lib/legacy-", "old.jar"), jars)

        assertEquals("full", DistributorVendorConfig.zipMode(null, "k"))
        assertEquals("both", DistributorVendorConfig.zipMode("Both", "k"))
        assertThrows<IllegalArgumentException> { DistributorVendorConfig.zipMode("thin", "k") }
    }

    @Test
    fun `a catch-all category takes only what the other categories leave, whatever its name`() {
        val vendor = File(tmp, "vendor")
        SyntheticJars.write(File(vendor, "client/a-1.0.jar"), mapOf("a/A.class" to SyntheticJars.clazz("a/A")))
        SyntheticJars.write(File(vendor, "tools/b-1.0.jar"), mapOf("b/B.class" to SyntheticJars.clazz("b/B")))
        val rules = listOf(CategoryRule("all", listOf("**")), CategoryRule("client", listOf("client")))
        val selection = VendorJarScanner.selectJars(vendor, rules, null, null)
        assertEquals(mapOf("client/a-1.0.jar" to "client", "tools/b-1.0.jar" to "all"), selection.jars.associate { it.relativePath to it.category })

        val config = DistributorVendorConfig("1", "g", "misc", vendor, false, emptyList(), emptyList(), defaultCategoryExplicit = true)
        assertEquals(listOf(CategoryRule("misc", listOf("**"))), config.effectiveCategoryRules())
    }

    @Test
    fun `the starter suggests categories, group rules and compile packages`() {
        val vendor = File(tmp, "vendor")
        SyntheticJars.write(File(vendor, "client/acme-api-2.1.jar"), mapOf(
            "com/acme/client/api/A.class" to SyntheticJars.clazz("com/acme/client/api/A"),
            "com/acme/client/api/B.class" to SyntheticJars.clazz("com/acme/client/api/B")
        ))
        SyntheticJars.write(File(vendor, "server/acme-server.jar"), mapOf("com/acme/server/S.class" to SyntheticJars.clazz("com/acme/server/S")))
        val jars = VendorJarScanner.selectJars(vendor, emptyList(), null, "core").jars.map {
            val facts = VendorJarScanner.readFacts(it.file)
            val (coordinates, source) = VendorJarScanner.identify(it.file, facts, it.category, "lv.brain.vendor", "1.0", emptyList())
            InitVendorDistributorTask.SuggestedJar(it.relativePath, it.file, facts.definedClasses, coordinates, source)
        }
        val text = InitVendorDistributorTask.render(vendor, jars, emptyList(), "lv.brain.vendor", "")

        assertTrue("vendor.category.client=client\n" in text && "vendor.category.server=server\n" in text, text)
        assertTrue("vendor.compilePackages=com.acme\n" in text, text)
        val rules = text.lines().filter { it.startsWith("vendor.rule.") }
        assertEquals(2, rules.size, text)
        val parsed = rules.map { GroupRule.parse(it.substringBefore('='), it.substringAfter('=')) }
        val api = parsed.first { it.group == "com.acme.client" }
        assertEquals(listOf("acme-api", "2.1"), api.regex.matchEntire("acme-api-2.1.jar")!!.groupValues.drop(1))
        assertTrue(parsed.any { it.group == "com.acme.server" && it.regex.matches("acme-server.jar") }, text)
    }

    @Test
    fun `the reference lists every key`() {
        val reference = File("docs/reference.md").readText()
        val missing = VendorKeys.ALL.filter { it.name != "vendor.sample" && "`${it.docName}`" !in reference }.map { it.docName }
        assertEquals(emptyList<String>(), missing, "docs/reference.md does not list these keys")
    }
}
