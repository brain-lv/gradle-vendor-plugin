/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.dsl

import lv.brain.gradle.support.GradleEnv
import lv.brain.gradle.support.SyntheticJars
import lv.brain.gradle.support.zipEntries
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Typo and deprecation warnings, the settings that replaced several keys, `property(...)` and `initVendorDistributor`. */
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
    fun `a typo and an old key are named, the old key still works, and a jar of no category is reported`() {
        createSdk("vendor.compilePackage=com.acme", "vendor.slimZip=true")

        val result = GradleEnv.build(sdk, "packageVendorDistribution")

        assertTrue("Unknown key vendor.compilePackage in vendor.properties, did you mean vendor.compilePackages?" in result.output, result.output)
        assertTrue("vendor.slimZip is deprecated" in result.output && "vendor.zip=both" in result.output, result.output)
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
