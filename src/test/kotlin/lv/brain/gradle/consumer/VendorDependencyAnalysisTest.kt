/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.consumer

import lv.brain.gradle.distributor.ApiVisibility
import lv.brain.gradle.distributor.JarScanCache
import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// app classes:  com.app.Main uses com.vendor.api.Client (in a method body)
// vendor-api:   com.vendor.api.Client  public API returns org.model.Model, its body uses org.impl.Worker
// model:        org.model.Model        extends org.base.Base
// base:         org.base.Base
// impl:         org.impl.Worker        not needed to compile
// other:        com.vendor.other.Unused not used at all
class VendorDependencyAnalysisTest {

    @TempDir
    lateinit var tmp: File

    private fun jar(name: String, vararg classes: Pair<String, ByteArray>): ClasspathJar {
        val file = File(tmp, "vendor/$name-1.0.jar")
        SyntheticJars.write(file, classes.associate { (cls, bytes) -> "$cls.class" to bytes })
        return ClasspathJar(file, "com.vendor:$name:1.0", vendor = true)
    }

    @Test
    fun `the jars of used classes and of what their API exposes are needed, nothing else`() {
        val api = jar("vendor-api", "com/vendor/api/Client" to SyntheticJars.clazz("com/vendor/api/Client", publicReturns = "org/model/Model", bodyUses = "org/impl/Worker"))
        val model = jar("model", "org/model/Model" to SyntheticJars.clazz("org/model/Model", superName = "org/base/Base"))
        val base = jar("base", "org/base/Base" to SyntheticJars.clazz("org/base/Base"))
        val impl = jar("impl", "org/impl/Worker" to SyntheticJars.clazz("org/impl/Worker"))
        val other = jar("other", "com/vendor/other/Unused" to SyntheticJars.clazz("com/vendor/other/Unused"))
        val classes = File(tmp, "classes").apply { File(this, "com/app").mkdirs() }
        File(classes, "com/app/Main.class").writeBytes(SyntheticJars.clazz("com/app/Main", bodyUses = "com/vendor/api/Client"))

        val runtime = listOf(api, model, base, impl, other)
        val compile = listOf(api, model, impl, other)
        val result = VendorDependencyAnalysis.analyze(listOf(classes), runtime, compile, ApiVisibility.PROTECTED, JarScanCache(File(tmp, "cache")))

        assertEquals(listOf("com.vendor:vendor-api:1.0", "com.vendor:base:1.0", "com.vendor:model:1.0"), result.needed.map { it.jar.coordinates })
        assertEquals(listOf(true, false, false), result.needed.map { it.direct })
        assertEquals(listOf("com.vendor:base:1.0"), result.missing.map { it.jar.coordinates })
        assertEquals(listOf("com.vendor:impl:1.0", "com.vendor:other:1.0"), result.unused(compile).map { it.coordinates })
        assertEquals(listOf("com.vendor.api"), result.suggestedCompilePackages)

        val text = VendorDependencyAnalysis.text("project ':app'", ApiVisibility.PROTECTED, result, compile)
        assertTrue("vendor.compilePackages=com.vendor.api" in text, text)
        assertTrue("! com.vendor:base:1.0" in text, text)
    }

    @Test
    fun `nested packages are covered by their parent`() {
        val result = VendorDependencyResult(emptyList(), setOf("com.v.a", "com.v.a.b", "com.v.c"), emptySet(), 0)
        assertEquals(listOf("com.v.a", "com.v.c"), result.suggestedCompilePackages)
    }
}
