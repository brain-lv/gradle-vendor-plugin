/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.benchmark

import lv.brain.gradle.support.GradleEnv
import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * How long a large SDK takes: `./gradlew benchmark` (`-PbenchmarkJars=<n>` jars, `-PbenchmarkClasses=<n>` classes per
 * jar). Each jar uses a class of the jar before it, so the dependency graph is a long chain. The first build scans every
 * jar; the second runs the tasks again on the same jars and reads the scans from the cache. Not part of `check`: the
 * times depend on the machine, so it prints them instead of judging them.
 */
@Tag("benchmark")
class VendorScanBenchmark {
    @TempDir
    lateinit var sdk: File

    @Test
    fun `scan and resolve a large SDK, cold and with the scan cache`() {
        val jars = Integer.getInteger("vendor.benchmark.jars", 1000)
        val classesPerJar = Integer.getInteger("vendor.benchmark.classes", 20)
        for (j in 0 until jars) {
            val pkg = "com/acme/m$j"
            val entries = (0 until classesPerJar).associate { c ->
                val uses = if (j > 0 && c == 0) "com/acme/m${j - 1}/C0" else null
                "$pkg/C$c.class" to SyntheticJars.clazz("$pkg/C$c", publicReturns = uses)
            }
            SyntheticJars.write(File(sdk, "vendor/lib/m$j-1.0.jar"), entries)
        }
        File(sdk, "vendor.properties").writeText(
            "vendor.version=1.0.0\nvendor.group=com.acme.sdk\nvendor.jarGroup=com.acme.lib\nvendor.category.core=**\n" +
                "vendor.identify=off\n"
        )
        File(sdk, "settings.gradle.kts").writeText("plugins { id(\"lv.brain.vendor-distributor\") }\nrootProject.name = \"sdk\"\n")
        File(sdk, "build.gradle.kts").writeText("")

        val cold = time { GradleEnv.build(sdk, "generateVendorIvyRepo") }
        val warm = time { GradleEnv.build(sdk, "generateVendorIvyRepo", "--rerun-tasks") }

        val report = "Vendor benchmark: $jars jar(s) of $classesPerJar class(es), " +
            "${Runtime.getRuntime().availableProcessors()} processor(s)\n" +
            "  generateVendorIvyRepo, first build:            ${cold / 1000.0} s\n" +
            "  generateVendorIvyRepo, again with scan cache:  ${warm / 1000.0} s\n"
        println(report)
        File("build/reports/benchmark").apply { mkdirs() }.resolve("vendor-benchmark.txt").writeText(report)
        assertTrue(File(sdk, "vendor/ivy").isDirectory)
    }

    private fun time(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }
}
