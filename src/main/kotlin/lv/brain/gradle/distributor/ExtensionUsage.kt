/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.io.File
import java.util.zip.ZipFile

internal object ExtensionUsage {
    private val descriptors = Regex("L([^;]+);")

    fun scan(file: File, removed: Set<String>): List<String> {
        val hits = sortedSetOf<String>()
        ZipFile(file).use { zip ->
            for (entry in zip.entries()) {
                if (!entry.name.endsWith(".class")) continue
                fun hit(symbol: String) {
                    if (symbol in removed) hits += "${file.name} / ${entry.name} → $symbol"
                }
                fun reference(type: String) = hit("class " + type.replace('/', '.'))
                fun types(desc: String) = descriptors.findAll(desc).forEach { reference(it.groupValues[1]) }
                val reader = zip.getInputStream(entry).use { ClassReader(it) }
                reader.accept(object : ClassVisitor(Opcodes.ASM9) {
                    override fun visit(v: Int, a: Int, n: String, sig: String?, parent: String?, interfaces: Array<out String>?) {
                        parent?.let(::reference)
                        interfaces?.forEach(::reference)
                    }

                    override fun visitField(a: Int, n: String, desc: String, sig: String?, value: Any?): FieldVisitor? {
                        types(desc)
                        return null
                    }

                    override fun visitMethod(a: Int, n: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor {
                        types(desc)
                        return object : MethodVisitor(Opcodes.ASM9) {
                            override fun visitTypeInsn(op: Int, type: String) = reference(type)
                            override fun visitMethodInsn(op: Int, owner: String, name: String, descriptor: String, itf: Boolean) {
                                reference(owner)
                                types(descriptor)
                                hit("method ${owner.replace('/', '.')}.$name$descriptor")
                            }

                            override fun visitFieldInsn(op: Int, owner: String, name: String, descriptor: String) {
                                reference(owner)
                                types(descriptor)
                                hit("field ${owner.replace('/', '.')}.$name $descriptor")
                            }
                        }
                    }
                }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            }
        }
        return hits.toList()
    }

    fun page(
        baseline: String, removed: List<String>, changes: List<Map<String, Any?>>, added: List<String>,
        extensions: List<File>, impacts: List<String>, patches: String?, plan: List<String>? = null
    ): String = buildString {
        fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        append("""<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
            <title>Vendor upgrade review</title><style>body{font:1rem/1.6 system-ui;max-width:65rem;margin:auto;padding:2rem;color:#153247}
            section{padding:1rem;border-left:5px solid #08786d;margin:1rem 0;background:#f3f8fa}section:first-of-type{border-color:#b83424}
            pre{white-space:pre-wrap;overflow-wrap:anywhere}h2{font-size:1.15rem}</style><h1>Vendor upgrade review</h1>""")
        append("<p>Compared with ${escape(baseline)}</p>")
        fun section(title: String, guidance: String, rows: List<String>) {
            append("<section><h2>$title (${rows.size})</h2><p>$guidance</p>")
            rows.forEach { append("<pre>${escape(it)}</pre>") }
            append("</section>")
        }
        if (plan != null) section("Bundle impact", "Predicted from the SDK graphs before application overrides or conflict resolution.", plan)
        section("Affected references", "Recompile and test affected extensions. Direct bytecode references only. " +
            "JARs scanned: " + escape(extensions.joinToString { it.name }.ifEmpty { "none" }), impacts)
        section("Potential breaking changes", "Review removed libraries and previous API signatures.",
            removed + changes.filter { "apiRemoved" in it }.map { "${it["module"]}: ${it["apiRemoved"]}" })
        section("Review before accepting", "Check bundle membership, licences, classpaths and binary changes with the vendor.",
            changes.map { it.entries.joinToString("\n") { field -> "${field.key}: ${field.value}" } })
        if (patches != null) section("Patch review", "Check which steps are still needed.", listOf(patches))
        section("Added libraries", "Review new dependencies.", added)
        append("</html>")
    }
}
