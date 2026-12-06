/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.RecordComponentVisitor
import org.objectweb.asm.TypePath
import org.objectweb.asm.Type
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper
import org.objectweb.asm.signature.SignatureReader
import org.objectweb.asm.signature.SignatureVisitor
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.TreeMap
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.jar.JarFile
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * What one pass over a jar found.
 *
 * @property body classes of other jars used anywhere in a class (signatures and method bodies).
 * @property api classes of other jars used by the public API (public and protected members of public classes).
 * @property signatures every class (other jars and the jar's own classes, but not `java/`) used in a signature of a
 *   class, each entry prefixed with the widest [ApiVisibility] level it is used at: `0com/x/Y` is used by a public
 *   member of a public class, `3com/x/Y` only by private members.
 */
internal class RawReferences(
    val body: Map<String, List<String>>,
    val api: Map<String, List<String>>,
    val annotations: Map<String, List<String>> = emptyMap(),
    val classVersion: Int = 0,
    val sha256: String = "",
    val signatures: Map<String, List<String>> = emptyMap(),
    val classVersions: Map<Int, Int> = if (classVersion >= 45) mapOf(classVersion to 1) else emptyMap(),
    /** The class file version of every class, by internal name. */
    val classMajors: Map<String, Int> = emptyMap()
) {
    /** These references with the classes [ignored] takes left out of [classVersion] and [classVersions]. */
    fun withoutClassVersions(ignored: (String) -> Boolean): RawReferences {
        val kept = classMajors.filterKeys { !ignored(it) }
        if (kept.size == classMajors.size) return this
        val versions = kept.values.filter { it >= 45 }.groupingBy { it }.eachCount().toSortedMap()
        return RawReferences(body, api, annotations, versions.keys.maxOrNull() ?: 0, sha256, signatures, versions, kept)
    }

    /** The Java version the newest class needs. */
    val javaVersion: Int? get() = if (classVersion >= 45) maxOf(1, classVersion - 44) else null

    /** How many classes need each Java version (`8` to `1200`, `22` to `30`), sorted by version. */
    val javaVersions: Map<Int, Int>
        get() = classVersions.filterKeys { it >= 45 }.entries
            .groupBy({ maxOf(1, it.key - 44) }, { it.value }).mapValues { it.value.sum() }.toSortedMap()

    /** The classes [fromClass] uses in signatures that are at most as hidden as [maxLevel]. */
    fun signatureTargets(fromClass: String, maxLevel: Int): Sequence<String> =
        signatures[fromClass].orEmpty().asSequence().filter { it[0] - '0' <= maxLevel }.map { it.substring(1) }
}

/**
 * How hidden a member may be and still count as part of the API that consumers compile against
 * (`vendor.compileVisibility`). The visibility of a member is the more hidden one of the member and its class.
 */
internal object ApiVisibility {
    const val PUBLIC = 0
    const val PROTECTED = 1
    const val PACKAGE = 2
    const val PRIVATE = 3

    /** The accepted names, by level. */
    val NAMES = listOf("public", "protected", "package", "private")

    fun parse(raw: String?, key: String = "vendor.compileVisibility"): Int {
        val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return PROTECTED
        val normalized = when (value) {
            "package-private", "package-protected", "default" -> "package"
            else -> value
        }
        val level = NAMES.indexOf(normalized)
        require(level >= 0) { "Invalid $key '$raw'. Use public, protected, package or private." }
        return level
    }

    fun name(level: Int): String = NAMES[level]

    fun of(access: Int): Int = when {
        access and Opcodes.ACC_PUBLIC != 0 -> PUBLIC
        access and Opcodes.ACC_PROTECTED != 0 -> PROTECTED
        access and Opcodes.ACC_PRIVATE != 0 -> PRIVATE
        else -> PACKAGE
    }
}

internal object RawReferenceScanner {
    fun scan(file: File, ownClasses: Set<String>): RawReferences {
        val collector = ClassReferenceCollector(ownClasses)
        JarFile(file).use { jar ->
            jar.entries().asSequence().filter(::isScannedClass).forEach { entry ->
                jar.getInputStream(entry).use { stream -> collector.read(entry.name.removeSuffix(".class"), stream) }
            }
        }
        return collector.result(sha256(file))
    }

    internal fun isScannedClass(entry: java.util.zip.ZipEntry): Boolean =
        !entry.isDirectory && entry.name.endsWith(".class") && !entry.name.startsWith("META-INF/") && entry.name != "module-info.class"

    fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(64 * 1024).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal class ClassReferenceCollector(private val ownClasses: Set<String>) {
    private val body = TreeMap<String, TreeSet<String>>()
    private val api = TreeMap<String, TreeSet<String>>()
    private val annotations = TreeMap<String, TreeSet<String>>()
    private val signatures = TreeMap<String, Map<String, Int>>()
    private var classVersion = 0
    private val classVersions = TreeMap<Int, Int>()
    private val classMajors = TreeMap<String, Int>()
    private var currentSignatures = HashMap<String, Int>()
    private var classLevel = ApiVisibility.PUBLIC
    private var memberLevel = ApiVisibility.PUBLIC
    private var currentBody = TreeSet<String>()
    private var currentApi = TreeSet<String>()
    private var currentAnnotations = TreeSet<String>()
    private var apiClass = false
    private val visitor = ClassRemapper(ApiSink(), ForeignRemapper())

    fun read(className: String, stream: java.io.InputStream) {
        currentBody = TreeSet()
        currentApi = TreeSet()
        currentAnnotations = TreeSet()
        currentSignatures = HashMap()
        ClassReader(stream).accept(visitor, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        currentSignatures.remove(className)
        if (currentSignatures.isNotEmpty()) signatures[className] = currentSignatures
        if (currentBody.isNotEmpty()) body.getOrPut(className) { TreeSet() }.addAll(currentBody)
        if (currentApi.isNotEmpty()) api.getOrPut(className) { TreeSet() }.addAll(currentApi)
        currentAnnotations.retainAll { it in currentBody }
        if (currentAnnotations.isNotEmpty()) annotations.getOrPut(className) { TreeSet() }.addAll(currentAnnotations)
    }

    fun result(sha256: String): RawReferences = RawReferences(
        body.mapValues { it.value.toList() }, api.mapValues { it.value.toList() }, annotations.mapValues { it.value.toList() },
        classVersion, sha256, encodeSignatures(signatures), classVersions.toMap(), classMajors.toMap()
    )

    private fun foreign(name: String?): Boolean = name != null && name !in ownClasses && !name.startsWith("java/")

    private fun noteAnnotation(descriptor: String?) {
        val type = descriptor?.let { runCatching { Type.getType(it) }.getOrNull() } ?: return
        if (type.sort == Type.OBJECT) currentAnnotations.add(type.internalName)
    }

    private fun noteApi(name: String?) {
        if (name == null || name.startsWith("java/")) return
        val level = maxOf(classLevel, memberLevel)
        val previous = currentSignatures[name]
        if (previous == null || level < previous) currentSignatures[name] = level
        if (apiClass && level <= ApiVisibility.PROTECTED && foreign(name)) currentApi.add(name)
    }

    private fun noteType(type: Type) {
        val element = if (type.sort == Type.ARRAY) type.elementType else type
        if (element.sort == Type.OBJECT) noteApi(element.internalName)
    }

    private fun noteDescriptor(descriptor: String) {
        val type = Type.getType(descriptor)
        if (type.sort == Type.METHOD) {
            type.argumentTypes.forEach(::noteType)
            noteType(type.returnType)
        } else {
            noteType(type)
        }
    }

    private val signatureCollector = object : SignatureVisitor(Opcodes.ASM9) {
        override fun visitClassType(name: String) = noteApi(name)
    }

    private fun noteSignature(signature: String?) {
        if (signature != null) SignatureReader(signature).accept(signatureCollector)
    }

    private fun encodeSignatures(source: Map<String, Map<String, Int>>): Map<String, List<String>> =
        source.mapValues { (_, targets) -> targets.entries.sortedBy { it.key }.map { "${it.value}${it.key}" } }

    private inner class ForeignRemapper : Remapper(Opcodes.ASM9) {
        override fun map(internalName: String): String {
            if (foreign(internalName)) currentBody.add(internalName)
            return internalName
        }
    }

    private inner class FieldAnnotations : FieldVisitor(Opcodes.ASM9) {
        override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? = null.also { noteAnnotation(descriptor) }
        override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }
    }

    private inner class MethodAnnotations : MethodVisitor(Opcodes.ASM9) {
        override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? = null.also { noteAnnotation(descriptor) }
        override fun visitParameterAnnotation(parameter: Int, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }
        override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }
        override fun visitInsnAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }
        override fun visitTryCatchAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }
        override fun visitLocalVariableAnnotation(
            typeRef: Int, typePath: TypePath?, start: Array<out org.objectweb.asm.Label>?, end: Array<out org.objectweb.asm.Label>?,
            index: IntArray?, descriptor: String?, visible: Boolean
        ): AnnotationVisitor? = null.also { noteAnnotation(descriptor) }
    }

    private inner class ApiSink : ClassVisitor(Opcodes.ASM9) {
        private val fieldSink = FieldAnnotations()
        private val methodSink = MethodAnnotations()

        private var currentClass: String? = null

        override fun visit(version: Int, access: Int, name: String, signature: String?, superName: String?, interfaces: Array<out String>?) {
            currentClass = name
            val major = version and 0xFFFF
            classVersion = maxOf(classVersion, major)
            if (major >= 45) classVersions.merge(major, 1, Int::plus)
            classMajors[name] = major
            apiClass = access and Opcodes.ACC_PUBLIC != 0 && !name.endsWith("/package-info") && name != "package-info"
            classLevel = ApiVisibility.of(access)
            memberLevel = ApiVisibility.PUBLIC
            noteApi(superName)
            interfaces?.forEach { noteApi(it) }
            noteSignature(signature)
        }

        override fun visitInnerClass(name: String?, outerName: String?, innerName: String?, access: Int) {
            if (name != null && name == currentClass) classLevel = maxOf(classLevel, ApiVisibility.of(access))
        }

        override fun visitField(access: Int, name: String, descriptor: String, signature: String?, value: Any?): FieldVisitor {
            if (access and Opcodes.ACC_SYNTHETIC == 0) {
                memberLevel = ApiVisibility.of(access)
                noteDescriptor(descriptor)
                noteSignature(signature)
                memberLevel = ApiVisibility.PUBLIC
            }
            return fieldSink
        }

        override fun visitAnnotation(descriptor: String?, visible: Boolean): AnnotationVisitor? = null.also { noteAnnotation(descriptor) }

        override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, descriptor: String?, visible: Boolean): AnnotationVisitor? =
            null.also { noteAnnotation(descriptor) }

        override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): MethodVisitor {
            if (access and Opcodes.ACC_SYNTHETIC == 0 && name != "<clinit>") {
                memberLevel = ApiVisibility.of(access)
                noteDescriptor(descriptor)
                noteSignature(signature)
                exceptions?.forEach { noteApi(it) }
                memberLevel = ApiVisibility.PUBLIC
            }
            return methodSink
        }

        override fun visitRecordComponent(name: String?, descriptor: String?, signature: String?): RecordComponentVisitor =
            object : RecordComponentVisitor(Opcodes.ASM9) {}
    }
}

internal class JarScanCache(private val dir: File?) {
    private val used: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val memory = ConcurrentHashMap<String, RawReferences>()
    val scanned = AtomicInteger()
    val reused = AtomicInteger()

    fun references(file: File, contentKey: String, definedClasses: Set<String>): RawReferences {
        val key = contentKey.ifEmpty { "path-" + file.absolutePath.hashCode().toUInt().toString(16) }
        used += key
        memory[key]?.let { return it }
        return memory.putIfAbsent(key, load(file, definedClasses, key)) ?: memory.getValue(key)
    }

    private fun load(file: File, definedClasses: Set<String>, key: String): RawReferences {
        val stored = dir?.let { File(it, "$key$SUFFIX") }
        if (stored != null && stored.isFile) {
            runCatching { read(stored) }.getOrNull()?.let {
                reused.incrementAndGet()
                return it
            }
        }
        val raw = RawReferenceScanner.scan(file, definedClasses)
        scanned.incrementAndGet()
        if (stored != null) runCatching { write(stored, raw) }
        return raw
    }

    fun prune() {
        dir?.listFiles()?.filter { it.isFile && it.name.removeSuffix(SUFFIX) !in used }?.forEach { java.nio.file.Files.deleteIfExists(it.toPath()) }
    }

    private fun write(target: File, raw: RawReferences) {
        target.parentFile.mkdirs()
        val temp = java.nio.file.Files.createTempFile(target.parentFile.toPath(), target.name, ".tmp").toFile()
        DataOutputStream(GZIPOutputStream(temp.outputStream().buffered())).use { out ->
            out.writeInt(FORMAT)
            out.writeInt(raw.classVersion)
            out.writeUTF(raw.sha256)
            out.writeInt(raw.classVersions.size)
            for ((major, count) in raw.classVersions) {
                out.writeInt(major)
                out.writeInt(count)
            }
            out.writeInt(raw.classMajors.size)
            for ((name, major) in raw.classMajors) {
                out.writeUTF(name)
                out.writeInt(major)
            }
            for (section in listOf(raw.body, raw.api, raw.annotations, raw.signatures)) {
                out.writeInt(section.size)
                for ((from, targets) in section) {
                    out.writeUTF(from)
                    out.writeInt(targets.size)
                    targets.forEach(out::writeUTF)
                }
            }
        }
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun read(file: File): RawReferences =
        DataInputStream(GZIPInputStream(file.inputStream().buffered())).use { input ->
            check(input.readInt() == FORMAT)
            val classVersion = input.readInt()
            val sha256 = input.readUTF()
            val classVersions = TreeMap<Int, Int>()
            repeat(input.readInt()) { classVersions[input.readInt()] = input.readInt() }
            val classMajors = TreeMap<String, Int>()
            repeat(input.readInt()) { classMajors[input.readUTF()] = input.readInt() }
            fun section(): Map<String, List<String>> {
                val result = LinkedHashMap<String, List<String>>()
                repeat(input.readInt()) {
                    val from = input.readUTF()
                    result[from] = List(input.readInt()) { input.readUTF() }
                }
                return result
            }
            val body = section()
            val api = section()
            val annotations = section()
            RawReferences(body, api, annotations, classVersion, sha256, section(), classVersions, classMajors)
        }

    companion object {
        private const val FORMAT = 5
        private const val SUFFIX = ".refs"
    }
}

/**
 * Which Java version a module declares (`org.gradle.jvm.version`) when its classes need different ones, for example a
 * library built for Java 8 that carries a few classes for Java 22 which are only loaded on a Java 22 runtime
 * (`vendor.jvmVersion`, per module `vendor.jvmVersion.<module>`).
 *
 * * `main` (default): the version most classes need; on a tie the newer one.
 * * `lowest`: the version of the oldest classes.
 * * `highest`: the version the newest class needs.
 * * `off`: no Java version is declared, Gradle accepts the jar on any Java.
 * * a number (`8`, `17`): exactly that version.
 */
internal object JvmVersionPolicy {
    const val MAIN = "main"
    const val LOWEST = "lowest"
    const val HIGHEST = "highest"
    const val OFF = "off"
    private val MODES = setOf(MAIN, LOWEST, HIGHEST, OFF)

    fun normalize(raw: String?, key: String): String {
        val value = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return MAIN
        val normalized = if (value == "dominant" || value == "majority") MAIN else value
        require(normalized in MODES || normalized.toIntOrNull()?.let { it in 1..99 } == true) {
            "Invalid $key '$raw'. Use main (the version most classes need), lowest, highest, off or a Java version such as 8."
        }
        return normalized
    }

    /** The Java version to declare for a jar whose classes need [versions] (Java version to class count). */
    fun select(versions: Map<Int, Int>, mode: String): Int? {
        mode.toIntOrNull()?.let { return it }
        if (versions.isEmpty() || mode == OFF) return null
        return when (mode) {
            LOWEST -> versions.keys.min()
            HIGHEST -> versions.keys.max()
            else -> versions.entries.maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })?.key
        }
    }
}
