/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.dsl

import lv.brain.gradle.support.GradleEnv
import lv.brain.gradle.support.TestDefaults
import lv.brain.gradle.support.SyntheticJars
import lv.brain.gradle.support.zipEntries
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Typo warnings, the required settings, `property(...)` and `initVendorDistributor`. */
class SimplerConfigTest {

    @TempDir
    lateinit var tmp: File

    private val sdk get() = File(tmp, "sdk")

    private fun createSdk(vararg properties: String, settingsBlock: String = "") {
        SyntheticJars.write(File(sdk, "vendor/client/lib/api-1.0.jar"), mapOf("com/acme/Api.class" to SyntheticJars.clazz("com/acme/Api")))
        SyntheticJars.write(File(sdk, "vendor/tools/unmatched-1.0.jar"), mapOf("t/T.class" to SyntheticJars.clazz("t/T")))
        File(sdk, "vendor.properties").writeText((listOf("vendor.version=2026.1.0", "vendor.category.client=client") + properties).joinToString("\n") + "\n")
        File(sdk, "settings.gradle.kts").writeText(
            "plugins { id(\"lv.brain.vendor-distributor\") }\nrootProject.name = \"vendor-sdk\"\n$settingsBlock"
        )
        File(sdk, "build.gradle.kts").writeText("")
    }

    @Test
    fun diagnosticWorkflow() {
        createSdk("vendor.defaultsFile=company.properties", "vendor.slimJars=false", settingsBlock = """
            vendorDistributor {
                version.set("7.4.0")
                group.set("org.sample")
                jarGroup.set("org.sample.internal")
                bundle("tools") { include("tools/**") }
                libraries { match("api-*.jar") {
                    group = "org.customer"
                    license = "LicenseRef-Contract"
                    privateLibrary = true
                } }
                checks { strict = false; denyLicenses("AGPL-*") }
                dependencies { module("api") { dependsOn("unmatched") } }
            }
        """.trimIndent())
        File(sdk, "company.properties").writeText("vendor.slimJars=true\nvendor.verify.mode=off\nvendor.licenses.deny=GPL-*\n")
        val run = GradleEnv.build(sdk, "vendorDoctor", "vendorExplain", "--jar=api", "vendorConfig", "--configuration-cache", "--offline")
        for (expected in listOf("org.customer:api:1.0", "LicenseRef-Contract", "vendor-private", "Depends on", "shared defaults", "SDK 7.4.0")) {
            assertTrue(expected in run.output, run.output)
        }
        assertTrue(File(sdk, "build/vendor/vendor.properties.suggested").isFile)
        val html = File(sdk, "build/reports/vendor/index.html").readText()
        assertTrue("Explore dependencies" in html && "data-edge" in html)
        GradleEnv.build(sdk, "writeVendorLock", "--offline")
        val lock = File(sdk, "vendor.lock.json")
        val initial = lock.readText()
        assertTrue("\"slim\": false" in initial && "org.customer:api:1.0" in initial, initial)
        repeat(2) { GradleEnv.build(sdk, "checkVendorLock", "--configuration-cache", "--offline") }
        SyntheticJars.write(File(sdk, "vendor/client/lib/api-1.0.jar"), mapOf("com/acme/B.class" to SyntheticJars.clazz("com/acme/B")))
        val rejected = GradleEnv.buildAndFail(sdk, "packageVendorDistribution", "--offline")
        assertTrue("Vendor lock differs" in rejected.output, rejected.output)
        assertEquals(initial, lock.readText())
        GradleEnv.build(sdk, "writeVendorLock", "checkVendorLock", "--offline")
        assertFalse(initial == lock.readText())
    }

    @Test
    fun groovyOverrides() {
        createSdk("vendor.group=org.demo", "vendor.jarGroup=org.demo.sdk")
        File(sdk, "settings.gradle.kts").delete()
        File(sdk, "settings.gradle").writeText("""
            plugins { id 'lv.brain.vendor-distributor' }
            vendorDistributor {
                version.set('7.4.0')
                bundle('tools') { include('tools/**') }
                libraries { match('api-*.jar') { group = 'org.customer'; privateLibrary = true } }
                checks { strict = false; denyLicenses('AGPL-*') }
                dependencies { module('api') { dependsOn('unmatched') } }
            }
        """.trimIndent())
        val result = GradleEnv.build(sdk, "vendorExplain", "--jar=api-1.0.jar", "--offline")
        assertTrue("org.customer:api:1.0" in result.output && "Depends on" in result.output, result.output)
    }

    @Test
    fun `a typo is named and a jar of no category is reported`() {
        createSdk("vendor.compilePackage=com.acme", "vendor.zip=both")

        val result = GradleEnv.build(sdk, "packageVendorDistribution")

        assertTrue("Unknown key vendor.compilePackage in vendor.properties, did you mean vendor.compilePackages?" in result.output, result.output)
        assertEquals(TaskOutcome.SUCCESS, result.task(":packageVendorSlimDistribution")?.outcome, result.output)
        assertTrue(File(sdk, "build/distributions/vendor-sdk-2026.1.0.zip").isFile)
        assertTrue("1 jar(s) match no category and are left out of the distribution: tools/unmatched-1.0.jar" in result.output, result.output)
    }

    @Test
    fun `zip=slim builds only the slim zip and a catch-all category collects the rest`() {
        createSdk("vendor.zip=slim", "vendor.category.all=**")

        val result = GradleEnv.build(sdk, "packageVendorDistribution")

        assertEquals(TaskOutcome.SUCCESS, result.task(":packageVendorSlimDistribution")?.outcome, result.output)
        assertEquals(TaskOutcome.SKIPPED, result.task(":packageVendorDistribution")?.outcome, result.output)
        assertFalse(File(sdk, "build/distributions/vendor-sdk-2026.1.0.zip").exists())
        val slim = zipEntries(File(sdk, "build/distributions/vendor-sdk-2026.1.0-slim.zip")).keys
        assertTrue(slim.any { it.startsWith("ivy/lv.brain.vendor.bundle/client-") }, "$slim")
        assertTrue(slim.any { it.startsWith("ivy/lv.brain.vendor.bundle/all-") } && "tools/unmatched-1.0.jar" in slim, "$slim")
        assertFalse("match no category" in result.output, result.output)
    }

    @Test
    fun `any key can be set in the settings block, below the command line`() {
        createSdk(
            settingsBlock = """
                vendorDistributor {
                    property("vendor.zip", "both")
                    property("vendor.category.tools", listOf("tools"))
                    dependencies { ignore("t.T") }
                }
            """.trimIndent() + "\n"
        )

        val both = GradleEnv.build(sdk, "packageVendorDistribution")
        assertEquals(TaskOutcome.SUCCESS, both.task(":packageVendorSlimDistribution")?.outcome, both.output)
        assertEquals(TaskOutcome.SUCCESS, both.task(":packageVendorDistribution")?.outcome, both.output)
        assertFalse("match no category" in both.output, both.output)
        val graph = File(sdk, "build/vendor/module-dependencies.json").readText()
        assertTrue("\"t.T\"" in graph, graph)

        val full = GradleEnv.build(sdk, "packageVendorDistribution", "-Pvendor.zip=full")
        assertEquals(null, full.task(":packageVendorSlimDistribution"), full.output)
    }

    @Test
    fun `each jar says where its group came from, and the jars without one are a warning`() {
        createSdk("vendor.rule.1=^(ruled)-(\\d.*)\\.jar$ -> com.ruled open-source")
        SyntheticJars.write(File(sdk, "vendor/client/lib/lib-3.1.jar"), mapOf(
            "org/lib/L.class" to SyntheticJars.clazz("org/lib/L"),
            "META-INF/maven/org.lib/lib/pom.properties" to "groupId=org.lib\nartifactId=lib\nversion=3.1\n".toByteArray()
        ))
        SyntheticJars.write(File(sdk, "vendor/client/lib/ruled-2.0.jar"), mapOf("r/R.class" to SyntheticJars.clazz("r/R")))

        val output = GradleEnv.build(sdk, "resolveVendorModules", "--info").output

        assertTrue("Vendor groups of 3 jar(s): 1 from pom.properties, 1 from vendor.rule; 1 not recovered" in output, output)
        assertTrue("Vendor group: client/lib/lib-3.1.jar -> org.lib:lib:3.1 (pom.properties in the jar)" in output, output)
        assertTrue("Vendor group: client/lib/ruled-2.0.jar -> com.ruled:ruled:2.0 (vendor.rule ^(ruled)-(\\d.*)\\.jar$ -> com.ruled)" in output, output)
        assertTrue("Vendor group: client/lib/api-1.0.jar -> lv.brain.vendor.client:api:1.0 (not recovered, default group)" in output, output)
        assertTrue("the group of 1 jar(s) could not be recovered" in output && "  client/lib/api-1.0.jar -> lv.brain.vendor.client:api:1.0" in output, output)
        assertTrue("vendor.identify=central" in output, output)
    }

    @Test
    fun `a manifest without a group is guessed from packages or reported as partly recovered`() {
        createSdk()
        SyntheticJars.write(File(sdk, "vendor/client/lib/engine-3.0.jar"), mapOf(
            "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\r\nImplementation-Title: engine\r\nImplementation-Version: 3.0\r\n\r\n".toByteArray(),
            "com/acme/engine/E.class" to SyntheticJars.clazz("com/acme/engine/E")
        ))
        SyntheticJars.write(File(sdk, "vendor/client/lib/flat-1.0.jar"), mapOf(
            "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\r\nImplementation-Title: flat\r\nImplementation-Version: 1.0\r\n\r\n".toByteArray(),
            "Flat.class" to SyntheticJars.clazz("Flat")
        ))

        val output = GradleEnv.build(sdk, "resolveVendorModules", "--info").output

        assertTrue("Vendor group: client/lib/engine-3.0.jar -> com.acme.engine:engine:3.0 (name and version from MANIFEST.MF, group guessed" in output, output)
        assertTrue("the group of 1 jar(s) is guessed from their module name or packages, their manifest names none: com.acme.engine (1)" in output, output)
        assertTrue("1 partly recovered (name and version from the manifest, no group), 1 not recovered" in output, output)
        val warning = output.substringAfter("could not be recovered")
        assertTrue("no package to guess one from:\n    client/lib/flat-1.0.jar -> lv.brain.vendor:flat:1.0" in warning, output)
        assertTrue("no vendor.rule.<n>:\n    client/lib/api-1.0.jar -> lv.brain.vendor.client:api:1.0" in warning, output)
    }

    @Test
    fun `a package rule names the group of the jars with classes in that package`() {
        createSdk("vendor.rule.1=package:com.acme -> com.acme.sdk vendor-private")

        val output = GradleEnv.build(sdk, "resolveVendorModules", "--info").output

        assertTrue("Vendor group: client/lib/api-1.0.jar -> com.acme.sdk:api:1.0 (vendor.rule package:com.acme -> com.acme.sdk)" in output, output)
        val graph = File(sdk, "build/vendor/module-dependencies.json").readText()
        assertTrue("\"origin\": \"vendor-private\"" in graph || "\"origin\":\"vendor-private\"" in graph, graph)
    }

    @Test
    fun `each part is logged in its own file, with the details also without --info, and the build says where`() {
        createSdk("vendor.rule.1=package:com.acme -> com.acme.sdk")
        SyntheticJars.write(File(sdk, "vendor/client/lib/web-2.0.jar"), mapOf(
            "com/acme/web/Web.class" to SyntheticJars.clazz("com/acme/web/Web", bodyUses = "com/acme/Api")
        ))

        val output = GradleEnv.build(sdk, "resolveVendorModules").output

        val logs = File(sdk, "build/vendor/logs")
        // Gradle logs the canonical path: /private/var rather than /var on macOS, long names rather than RUNNER~1 on Windows.
        val announced = checkNotNull(output.lines().firstOrNull { it.startsWith("Vendor details of resolveVendorModules: ") }) { output }
        assertEquals(logs.canonicalFile, File(announced.removePrefix("Vendor details of resolveVendorModules: ").substringBefore(" (")).canonicalFile, output)
        assertFalse("Vendor group: client/lib/api-1.0.jar" in output, output)
        val identity = File(logs, "identity.log").readText()
        assertTrue("Vendor group: client/lib/api-1.0.jar -> com.acme.sdk:api:1.0 (vendor.rule package:com.acme -> com.acme.sdk)" in identity, identity)
        val jars = File(logs, "jars.log").readText()
        assertTrue("skipped: tools/unmatched-1.0.jar" in jars && "WARN" in jars, jars)
        val map = File(logs, "dependency-map.log").readText()
        assertTrue("web  com.acme.sdk:web:2.0  [client]  client/lib/web-2.0.jar" in map, map)
        assertTrue("  -> api  (com.acme.web.Web" in map || "  -> api" in map, map)
        assertTrue("  used by web" in map, map)
        listOf("identity.log", "jars.log", "dependency-map.log").forEach { assertTrue(it in output, output) }
    }

    @Test
    fun `missing classes are reported to the problems report as well`() {
        createSdk()
        SyntheticJars.write(File(sdk, "vendor/client/lib/web-2.0.jar"), mapOf(
            "com/acme/web/Web.class" to SyntheticJars.clazz("com/acme/web/Web", bodyUses = "com/elsewhere/Gone")
        ))

        val output = GradleEnv.build(sdk, "resolveVendorModules").output

        assertTrue("com.elsewhere" in output, output)
        val report = File(sdk, "build/reports/problems/problems-report.html")
        assertTrue(report.isFile, output)
        val html = report.readText()
        assertTrue("Classes the vendor jars use are missing" in html || "missing-classes" in html, html.takeLast(3000))
    }

    @Test
    fun `vendorConfig shows each value with the source that won`() {
        createSdk(
            "vendor.zip=slim", "vendor.slimJars=false", "vendor.dependencies.ignre=x",
            settingsBlock = "vendorDistributor {\n    compileVisibility.set(\"public\")\n    rules { packages(\"com.acme\", \"com.acme.sdk\", \"vendor-public\") }\n}\n"
        )
        File(sdk, "vendor.local.properties").writeText("vendor.slimJars=true\n")

        repeat(2) {
            val one = GradleEnv.build(sdk, "vendorConfig", "--key=compileVisibility", "-Pvendor.compileVisibility=private", "--configuration-cache").output
            assertTrue("vendor.compileVisibility = public" in one && "typed setting" in one, one)
        }
        val category = GradleEnv.build(sdk, "vendorConfig", "--key=category.client").output
        assertTrue("vendor.local.properties" in category && "-Pvendor.category.client" !in category, category)
        val output = GradleEnv.build(sdk, "vendorConfig", "-Pvendor.zip=both", "-Dvendor.strict=true").output

        fun line(key: String) = output.lines().firstOrNull { it.trim().startsWith("$key ") }.orEmpty()
        assertTrue("Vendor configuration of lv.brain.vendor-distributor" in output, output)
        assertTrue(line("vendor.compileVisibility").endsWith("= public   [settings block]"), output)
        assertTrue(line("vendor.zip").endsWith("= both   [Gradle property (-P or gradle.properties)]"), output)
        assertTrue(line("vendor.strict").endsWith("= true   [system property (-D)]"), output)
        assertTrue(line("vendor.slimJars").endsWith("= true   [vendor.local.properties]"), output)
        assertTrue(line("vendor.category.client").endsWith("= client   [vendor.properties]"), output)
        assertTrue("1 group rule(s) in the settings block" in output, output)
        val notSet = output.substringAfter("Not set, so their defaults apply:").substringBefore("\n\n")
        assertTrue("  vendor.pomCheck" in notSet, output)
        assertTrue("  vendor.dependencies.ignre" in output.substringAfter("Set, but not read"), output)
    }

    @Test
    fun `rules are given in the settings block in order, before the vendor rule keys`() {
        SyntheticJars.write(File(sdk, "vendor/tools/legacy-3.1.jar"), mapOf("org/legacy/L.class" to SyntheticJars.clazz("org/legacy/L")))
        createSdk(
            "vendor.rule.1=^(api)-(\\d.*)\\.jar$ -> com.from.file",
            settingsBlock = "vendorDistributor {\n" +
                "    rules {\n" +
                "        packages(\"com.acme\", \"com.acme.sdk\", \"vendor-private\")\n" +
                "        file(\"\"\"^(unmatched)-(\\d.*)\\.jar$\"\"\", \"org.tools\")\n" +
                "        packages(listOf(\"org.legacy\", \"org.old\"), \"org.legacy\", \"open-source\")\n" +
                "    }\n" +
                "    property(\"vendor.category.tools\", \"tools\")\n" +
                "}\n"
        )

        GradleEnv.build(sdk, "resolveVendorModules")

        val identity = File(sdk, "build/vendor/logs/identity.log").readText()
        assertTrue("client/lib/api-1.0.jar -> com.acme.sdk:api:1.0 (vendor.rule package:com.acme -> com.acme.sdk)" in identity, identity)
        assertTrue("tools/unmatched-1.0.jar -> org.tools:unmatched:1.0 (vendor.rule ^(unmatched)" in identity, identity)
        assertTrue("tools/legacy-3.1.jar -> org.legacy:legacy:3.1 (vendor.rule package:org.legacy,org.old -> org.legacy)" in identity, identity)
        val graph = File(sdk, "build/vendor/module-dependencies.json").readText()
        assertTrue("vendor-private" in graph && "open-source" in graph, graph)
    }

    @Test
    fun `a wrong rule in the settings block names the rule`() {
        createSdk(settingsBlock = "vendorDistributor { rules { packages(\"com.acme\", \"com.acme\", \"public\") } }\n")

        val output = GradleEnv.buildAndFail(sdk, "help").output

        assertTrue("rules { packages(com.acme, ...) }" in output, output)
    }

    @Test
    fun `vendor properties sets the bundle group and the jar group, the settings block overrides them`() {
        createSdk("vendor.group=com.acme.vendor", "vendor.jarGroup=com.acme.unknown")

        val output = GradleEnv.build(sdk, "packageVendorDistribution").output

        val entries = zipEntries(File(sdk, "build/distributions/vendor-sdk-2026.1.0.zip")).keys
        assertTrue(entries.any { it.startsWith("ivy/com.acme.vendor.bundle/client-") }, "$entries")
        assertTrue(entries.any { it.startsWith("ivy/com.acme.unknown.client/api-") }, "$entries")
        assertTrue("could not be recovered, so they got a default group under com.acme.unknown" in output, output)

        File(sdk, "settings.gradle.kts").appendText("vendorDistributor { jarGroup.set(\"org.unidentified\") }\n")
        GradleEnv.build(sdk, "resolveVendorModules")
        val identity = File(sdk, "build/vendor/logs/identity.log").readText()
        assertTrue("client/lib/api-1.0.jar -> org.unidentified.client:api:1.0" in identity, identity)
    }

    @Test
    fun `the groups and the categories can be set in the settings block alone`() {
        createSdk(
            TestDefaults.OPT_OUT,
            settingsBlock = """
                vendorDistributor {
                    group.set("com.acme.sdk")
                    jarGroup.set("com.acme.lib")
                    category("tools") { include("tools/**") }
                }
            """.trimIndent()
        )

        GradleEnv.build(sdk, "packageVendorDistribution")

        val entries = zipEntries(File(sdk, "build/distributions/vendor-sdk-2026.1.0.zip")).keys
        assertTrue(entries.any { it.startsWith("ivy/com.acme.sdk.bundle/client-") }, "$entries")
        assertTrue(entries.any { it.startsWith("ivy/com.acme.sdk.bundle/tools-") }, "$entries")
        assertTrue(entries.any { it.startsWith("ivy/com.acme.lib.client/api-") }, "$entries")
    }

    @Test
    fun `a missing group, jar group or category stops the build with an example`() {
        SyntheticJars.write(File(sdk, "vendor/api-1.0.jar"), mapOf("com/acme/Api.class" to SyntheticJars.clazz("com/acme/Api")))
        File(sdk, "vendor.properties").writeText("${TestDefaults.OPT_OUT}\nvendor.version=1.0.0\n")
        File(sdk, "settings.gradle.kts").writeText("plugins { id(\"lv.brain.vendor-distributor\") }\nrootProject.name = \"vendor-sdk\"\n")
        File(sdk, "build.gradle.kts").writeText("")

        val output = GradleEnv.buildAndFail(sdk, "packageVendorDistribution").output

        assertTrue("vendor.group, vendor.jarGroup, a category (vendor.category.<name>) must be set" in output, output)
        assertTrue("jarGroup.set(\"com.acme.unknown\")" in output && "vendor.category.core=**" in output, output)

        File(sdk, "vendor.properties").appendText("vendor.group=com.acme\nvendor.jarGroup=com.acme.lib\n")
        val noCategory = GradleEnv.buildAndFail(sdk, "packageVendorDistribution").output
        assertTrue("a category (vendor.category.<name>) must be set" in noCategory && "vendor.group," !in noCategory, noCategory)

        File(sdk, "vendor.properties").appendText("vendor.category.core=**\n")
        GradleEnv.build(sdk, "packageVendorDistribution")
    }

    @Test
    fun `the starter runs while vendor properties is still the sample`() {
        createSdk()
        File(sdk, "vendor.properties").delete()
        val first = GradleEnv.buildAndFail(sdk, "help")
        assertTrue("created a sample" in first.output, first.output)

        val result = GradleEnv.build(sdk, "initVendorDistributor")

        val suggested = File(sdk, "build/vendor/vendor.properties.suggested").readText()
        assertTrue("vendor.category.client=client" in suggested && "vendor.category.tools=tools" in suggested, suggested)
        assertTrue("vendor.rule.1=" in suggested, suggested)
        assertTrue("vendor.properties.suggested" in result.output, result.output)
    }
}
