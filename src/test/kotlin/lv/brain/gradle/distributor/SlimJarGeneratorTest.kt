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
import java.util.jar.JarFile

class SlimJarGeneratorTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a slim jar lists no services, so no compiler loads an annotation processor without method bodies`() {
        val full = File(dir, "log4j-core-2.24.3.jar")
        SyntheticJars.write(full, mapOf(
            "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\r\n\r\n".toByteArray(),
            "META-INF/services/javax.annotation.processing.Processor" to
                "org.apache.logging.log4j.core.config.plugins.processor.GraalVmProcessor\n".toByteArray(),
            "META-INF/services/org.apache.logging.log4j.spi.Provider" to "org.apache.logging.log4j.core.impl.Log4jProvider\n".toByteArray(),
            "org/apache/logging/log4j/core/config/plugins/processor/GraalVmProcessor.class" to
                SyntheticJars.clazz("org/apache/logging/log4j/core/config/plugins/processor/GraalVmProcessor", bodyUses = "java/lang/Object")
        ))
        val slim = File(dir, "log4j-core-2.24.3-slim.jar")

        SlimJarGenerator.generateSlimJar(full, slim)

        val entries = JarFile(slim).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        assertTrue(entries.none { it.startsWith("META-INF/services/") }, "$entries")
        assertEquals(
            listOf("META-INF/MANIFEST.MF", "org/apache/logging/log4j/core/config/plugins/processor/GraalVmProcessor.class"),
            entries.sorted()
        )
    }
}
