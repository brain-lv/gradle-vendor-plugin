/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.support.TestDefaults
import groovy.json.JsonSlurper
import lv.brain.gradle.support.SyntheticJars
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

// Offline: the "Artifactory" is a folder whose files answer the search URLs (see SearchHttp).
//   platform-7.0.0.jar   manifest says Implementation-Title: acme-platform-nightly-build; the repository knows its SHA-1
//   helper-2.0.jar        the repository knows a file of that name
//   secret-1.0.jar        vendor-private by a rule: never looked up
class IdentifyVendorJarsTaskTest {

    @TempDir
    lateinit var tmp: File

    private val sdk get() = File(tmp, "sdk")

    private fun jarWithManifest(target: File, cls: String, title: String) {
        target.parentFile.mkdirs()
        val manifest = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes[Attributes.Name.IMPLEMENTATION_TITLE] = title
            mainAttributes[Attributes.Name.IMPLEMENTATION_VERSION] = "7.0.0"
            mainAttributes[Attributes.Name.IMPLEMENTATION_VENDOR_ID] = "com.acme"
        }
        JarOutputStream(target.outputStream(), manifest).use { jos ->
            jos.putNextEntry(java.util.jar.JarEntry("$cls.class")); jos.write(SyntheticJars.clazz(cls)); jos.closeEntry()
        }
    }

    private fun gradle(vararg args: String): String =
        GradleRunner.create().withProjectDir(TestDefaults.ensure(sdk)).withPluginClasspath().withArguments(*args, "--stacktrace").build().output

    private fun setUp(settingsRepository: Boolean) {
        val platform = File(sdk, "vendor/lib/platform-7.0.0.jar")
        jarWithManifest(platform, "com/acme/platform/Core", "acme-platform-nightly-build")
        SyntheticJars.write(File(sdk, "vendor/lib/helper-2.0.jar"), mapOf("org/help/Helper.class" to SyntheticJars.clazz("org/help/Helper")))
        SyntheticJars.write(File(sdk, "vendor/lib/secret-1.0.jar"), mapOf("com/acme/secret/S.class" to SyntheticJars.clazz("com/acme/secret/S")))
        val tool = File(sdk, "vendor/lib/tool-3.0.jar")
        SyntheticJars.write(tool, mapOf("org/tool/T.class" to SyntheticJars.clazz("org/tool/T")))

        val search = File(tmp, "repo/artifactory/api/search").apply { mkdirs() }
        File(search, "checksum@sha1=${JarIdentities.sha1(platform)}").writeText(
            """{"results":[{"uri":"https://x/artifactory/api/storage/libs-release/com/acme/platform/acme-platform/7.0.0/acme-platform-7.0.0.jar"}]}"""
        )
        File(search, "checksum@sha1=${JarIdentities.sha1(tool)}").writeText(
            """{"results":[{"uri":"https://x/artifactory/api/storage/libs-release/org/tool/tool/3.0/tool-3.0.jar"}]}"""
        )
        File(search, "artifact@name=helper-2.0.jar").writeText(
            """{"results":[{"uri":"https://x/artifactory/api/storage/maven-remote-cache/org/help/helper/2.0/helper-2.0.jar"}]}"""
        )
        val repoUrl = File(tmp, "repo/artifactory/libs-release").toURI().toString()
        File(sdk, "vendor.properties").writeText(
            listOfNotNull(
                "vendor.version=1.0.0",
                if (settingsRepository) "vendor.identify=settings" else "vendor.identify=$repoUrl",
                "vendor.rule.1=^(secret)-(\\d.*)\\.jar$ -> com.acme.secret vendor-private"
            ).joinToString("\n")
        )
        File(sdk, "build.gradle.kts").writeText("")
        val repositories = if (settingsRepository) {
            "dependencyResolutionManagement { repositories { maven { url = uri(\"$repoUrl\") } } }\n"
        } else ""
        File(sdk, "settings.gradle.kts").writeText("plugins { id(\"lv.brain.vendor-distributor\") }\n${repositories}rootProject.name = \"sdk\"\n")
    }

    @Suppress("UNCHECKED_CAST")
    private fun identities(): Map<String, Pair<String, String>> {
        val graph = JsonSlurper().parse(File(sdk, "build/vendor/module-dependencies.json")) as Map<String, Any?>
        return (graph["modules"] as List<Map<String, Any?>>).associate {
            (it["jar"] as String) to ("${it["groupId"]}:${it["artifactId"]}:${it["version"]}" to (it["identity"] as String))
        }
    }

    @Test
    fun `jars get their coordinates from the repository by sha1 and by name, vendor-private jars are not asked for`() {
        setUp(settingsRepository = false)

        val output = gradle("resolveVendorModules", "--configuration-cache")

        assertTrue("2 by SHA-1, 1 by file name" in output, output)
        val found = identities()
        assertEquals("com.acme.platform:acme-platform:7.0.0" to VendorJarScanner.IDENTITY_REPOSITORY_SHA1, found["lib/platform-7.0.0.jar"])
        assertEquals("org.help:helper:2.0" to VendorJarScanner.IDENTITY_REPOSITORY_NAME, found["lib/helper-2.0.jar"])
        assertEquals(VendorJarScanner.IDENTITY_RULE, found["lib/secret-1.0.jar"]?.second)
        val cache = File(sdk, "build/vendor/jar-identities.properties").readText()
        assertTrue("secret" !in cache, cache)

        val again = gradle("identifyVendorJars", "--rerun-tasks")
        assertTrue("0 asked now" in again, again)
        val log = File(sdk, "build/vendor/logs/identify.log").readText()
        assertTrue("lib/secret-1.0.jar not looked up, vendor.rule" in log && "lib/platform-7.0.0.jar -> com.acme.platform" in log, log)
        assertTrue("Vendor details of identifyVendorJars:" in again, again)
    }

    @Test
    fun `jars outside every category are neither read nor looked up`() {
        setUp(settingsRepository = false)
        File(sdk, "vendor.properties").appendText("\nvendor.category.lib=lib\n")
        File(sdk, "vendor/samples/broken-1.0.jar").apply { parentFile.mkdirs() }.writeText("not a jar")

        val output = gradle("resolveVendorModules", "--configuration-cache")

        assertTrue("2 by SHA-1, 1 by file name" in output, output)
        assertTrue("samples/broken-1.0.jar" in output && "left out of the distribution" in output, output)
        assertTrue("lib/platform-7.0.0.jar" in identities() && "samples/broken-1.0.jar" !in identities(), "${identities()}")
        assertTrue("broken" !in File(sdk, "build/vendor/jar-identities.properties").readText())
    }

    @Test
    fun `a jar found once is known on this machine after a clean, and a suggested rule replaces the search`() {
        setUp(settingsRepository = false)
        val first = gradle("resolveVendorModules")
        val suggestion = first.lines().firstOrNull { it.trim().startsWith("vendor.rule.2=") }?.trim()
        assertEquals("vendor.rule.2=^(tool)-(\\d[^/]*)\\.jar$ -> org.tool", suggestion, first)
        assertTrue("To recognise them without a search" in first, first)

        File(sdk, "build").deleteRecursively()
        val afterClean = gradle("resolveVendorModules")
        assertTrue("0 asked now" in afterClean && "3 from the cache of this machine" in afterClean, afterClean)
        assertEquals(VendorJarScanner.IDENTITY_REPOSITORY_SHA1, identities()["lib/tool-3.0.jar"]?.second)

        File(sdk, "vendor.properties").appendText("\n$suggestion open-source\n")
        val withRule = gradle("resolveVendorModules")
        assertEquals("org.tool:tool:3.0" to VendorJarScanner.IDENTITY_RULE, identities()["lib/tool-3.0.jar"])
        assertTrue("org.tool:tool" !in File(sdk, "build/vendor/jar-identities.properties").readText(), "a jar a rule matches is not looked up")
        assertTrue("To recognise them without a search" !in withRule, withRule)
    }

    @Test
    fun `with url settings the artifactory repository of the settings is searched`() {
        setUp(settingsRepository = true)

        gradle("resolveVendorModules")

        assertEquals(VendorJarScanner.IDENTITY_REPOSITORY_SHA1, identities()["lib/platform-7.0.0.jar"]?.second)
    }
}
