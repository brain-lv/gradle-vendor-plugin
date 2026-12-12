/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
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

    @Test
    fun `every method of a slim class throws a clear exception, so a slim jar on a runtime classpath is easy to spot`() {
        val full = File(dir, "api-1.0.0.jar")
        SyntheticJars.write(full, mapOf("com/demo/Api.class" to apiClass(), "com/demo/Shape.class" to shapeInterface()))
        val slim = File(dir, "api-1.0.0-slim.jar")

        SlimJarGenerator.generateSlimJar(full, slim)

        // the JVM loads and verifies the slim classes; before, a method without a body failed with ClassFormatError
        URLClassLoader(arrayOf(slim.toURI().toURL()), null).use { loader ->
            val api = loader.loadClass("com.demo.Api")
            fun assertStub(call: () -> Any?) {
                val thrown = assertThrows(InvocationTargetException::class.java) { call() }.targetException
                assertTrue(thrown is UnsupportedOperationException, "$thrown")
                assertEquals(SlimJarGenerator.STUB_MESSAGE, thrown.message)
            }
            assertStub { api.getConstructor(Long::class.java).newInstance(1L) }
            assertStub { api.getMethod("twice", Int::class.java, Double::class.java).invoke(null, 1, 2.0) }
            // the static initializer is gone, so loading the class does not fail and constants stay usable
            assertEquals(42, api.getField("ANSWER").get(null))
            val shape = loader.loadClass("com.demo.Shape")
            assertTrue(java.lang.reflect.Modifier.isAbstract(shape.getMethod("area").modifiers), "abstract methods keep no body")
        }
    }

    /** `public class Api { public static final int ANSWER = 42; static {...} public Api(long) {...} public static String twice(int, double) {...} }` */
    private fun apiClass(): ByteArray {
        val cw = ClassWriter(ClassWriter.COMPUTE_FRAMES)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/demo/Api", null, "java/lang/Object", null)
        cw.visitField(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL, "ANSWER", "I", null, 42).visitEnd()
        cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null).apply {
            visitCode(); visitInsn(Opcodes.ACONST_NULL); visitInsn(Opcodes.ATHROW); visitMaxs(0, 0); visitEnd()
        }
        cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(J)V", null, null).apply {
            visitCode(); visitVarInsn(Opcodes.ALOAD, 0)
            visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
            visitInsn(Opcodes.RETURN); visitMaxs(0, 0); visitEnd()
        }
        cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "twice", "(ID)Ljava/lang/String;", null, null).apply {
            visitCode(); visitLdcInsn("real"); visitInsn(Opcodes.ARETURN); visitMaxs(0, 0); visitEnd()
        }
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun shapeInterface(): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT, "com/demo/Shape", null, "java/lang/Object", null)
        cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "area", "()D", null, null).visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }
}
