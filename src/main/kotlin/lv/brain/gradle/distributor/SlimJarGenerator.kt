/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.ReproducibleEntries.withFixedTime
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream

/**
 * Makes the `-slim.jar` of a vendor jar: the same public signatures for compiling, without private members, static
 * initializers and `META-INF/services/`. Every method that has a body gets one that only throws
 * `UnsupportedOperationException` with [STUB_MESSAGE], so a slim jar that ends up on a runtime classpath fails with a
 * clear message instead of `ClassFormatError: Absent Code attribute` or a silently wrong result.
 */
object SlimJarGenerator {
    /** The message of the exception every method of a slim jar throws. */
    const val STUB_MESSAGE =
        "Compile-only stub from a vendor slim jar (vendor.slimJars): put the original vendor jar on the runtime classpath"

    fun generateSlimJar(sourceJar: File, targetSlimJar: File) {
        targetSlimJar.parentFile.mkdirs()
        JarFile(sourceJar).use { inputJar ->
            JarOutputStream(targetSlimJar.outputStream().buffered(64 * 1024)).use { outJar ->
                val seenEntries = HashSet<String>()
                inputJar.entries().asSequence()
                    .filter { !it.isDirectory && seenEntries.add(it.name) }
                    .forEach { entry -> copySlim(inputJar, entry, outJar) }
            }
        }
    }

    private fun copySlim(inputJar: JarFile, entry: JarEntry, outJar: JarOutputStream) {
        when {
            entry.name.endsWith(CLASS_SUFFIX) && entry.name != MODULE_INFO -> {
                val slimBytes = stripClassBytecode(inputJar.getInputStream(entry).use { it.readBytes() }) ?: return
                outJar.putNextEntry(JarEntry(entry.name).withFixedTime())
                outJar.write(slimBytes)
                outJar.closeEntry()
            }
            isKeptResource(entry.name) -> {
                outJar.putNextEntry(JarEntry(entry.name).withFixedTime())
                inputJar.getInputStream(entry).use { it.copyTo(outJar) }
                outJar.closeEntry()
            }
        }
    }

    /**
     * The resources a compiler reads. `META-INF/services/` is left out: a slim jar is only compiled against, and a
     * compiler that finds an annotation processor, compiler plugin or Groovy AST transformation listed there would load
     * a class without method bodies and fail with "Absent Code attribute in method that is not native or abstract"
     * (log4j-core lists its annotation processors there).
     */
    private fun isKeptResource(name: String): Boolean =
        name == MODULE_INFO || name == "META-INF/MANIFEST.MF" || name.endsWith(".kotlin_module")

    private const val CLASS_SUFFIX = ".class"
    private const val MODULE_INFO = "module-info.class"

    private fun stripClassBytecode(classBytes: ByteArray): ByteArray? {
        val reader = ClassReader(classBytes)
        if ((reader.access and Opcodes.ACC_PRIVATE) != 0) {
            return null
        }

        val writer = ClassWriter(0)
        val visitor = object : ClassVisitor(Opcodes.ASM9, writer) {
            override fun visitInnerClass(name: String, outerName: String?, innerName: String?, access: Int) {
                if ((access and Opcodes.ACC_PRIVATE) == 0) {
                    super.visitInnerClass(name, outerName, innerName, access)
                }
            }

            override fun visitField(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                value: Any?
            ): FieldVisitor? {
                if ((access and Opcodes.ACC_PRIVATE) != 0) return null
                return super.visitField(access, name, descriptor, signature, value)
            }

            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor? {
                if ((access and Opcodes.ACC_PRIVATE) != 0 || name == "<clinit>") return null
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                if (access and (Opcodes.ACC_ABSTRACT or Opcodes.ACC_NATIVE) != 0) return mv
                return ThrowingBody(mv, access, descriptor)
            }
        }

        reader.accept(
            visitor,
            ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES
        )
        return writer.toByteArray()
    }

    /**
     * Writes `throw new UnsupportedOperationException(STUB_MESSAGE)` as the body. The class reader skips the original
     * code, so the body is added at the end, after the annotations. Without branches the body needs no stack map frames;
     * a constructor may throw before it calls `super`.
     */
    private class ThrowingBody(mv: MethodVisitor, private val access: Int, private val descriptor: String) :
        MethodVisitor(Opcodes.ASM9, mv) {
        override fun visitEnd() {
            val exception = "java/lang/UnsupportedOperationException"
            visitCode()
            visitTypeInsn(Opcodes.NEW, exception)
            visitInsn(Opcodes.DUP)
            visitLdcInsn(STUB_MESSAGE)
            visitMethodInsn(Opcodes.INVOKESPECIAL, exception, "<init>", "(Ljava/lang/String;)V", false)
            visitInsn(Opcodes.ATHROW)
            // the argument slots, plus `this` for an instance method
            val locals = (Type.getArgumentsAndReturnSizes(descriptor) shr 2) - if (access and Opcodes.ACC_STATIC != 0) 1 else 0
            visitMaxs(3, locals)
            super.visitEnd()
        }
    }
}
