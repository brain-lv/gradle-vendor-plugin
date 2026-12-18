/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.consumer

import lv.brain.gradle.core.VendorModuleRef
import lv.brain.gradle.core.VendorRepositoryLayout
import java.io.File

internal object VendorCatalog {
    private val separator = Regex("[^a-zA-Z0-9]+")
    private val reserved = setOf(
        "versions", "plugins", "bundles", "class", "extensions", "convention", "as", "in", "is", "object",
        "when", "interface", "package", "fun", "val", "var", "true", "false", "null", "this", "super", "return", "break",
        "continue", "do", "if", "else", "for", "while", "try", "throw", "typeof", "void", "new", "default", "import"
    )

    private fun alias(text: String): String {
        val words = text.split(separator).filter(String::isNotEmpty)
        val key = words.joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }.replaceFirstChar(Char::lowercaseChar)
        return if (key.length < 2 || key.first().isDigit() || key in reserved) "lib" + key.replaceFirstChar(Char::uppercaseChar) else key
    }

    fun bundles(root: File, version: String): Map<VendorModuleRef, List<VendorModuleRef>> {
        val group = VendorRepositoryLayout.bundleGroup(root) ?: return emptyMap()
        val graph = linkedMapOf<VendorModuleRef, List<VendorModuleRef>>()
        VendorRepositoryLayout.modules(root) { module, deps -> graph[module] = deps }
        val bundles = graph.keys.filter { it.group == group && it.version == version }
        return bundles.associateWith { bundle ->
            val pending = ArrayDeque(graph.getValue(bundle))
            val seen = linkedSetOf<VendorModuleRef>()
            while (pending.isNotEmpty()) {
                val module = pending.removeFirst()
                if (module in graph && seen.add(module)) pending.addAll(graph.getValue(module))
            }
            seen.filter { it.group != group }
        }
    }

    fun entries(distribution: VendorDistributionContext): Map<String, VendorModuleRef> {
        val bundles = distribution.bundles
        require(bundles.isNotEmpty()) {
            "No bundles found for ${distribution.config.version}. Check vendor.version and the selected SDK or remove vendor.catalog."
        }
        val entries = sortedMapOf<String, VendorModuleRef>()
        for ((prefix, bundle) in aliases(bundles.keys.toList())) {
            aliases(bundles.getValue(bundle)).forEach { (name, module) ->
                entries["$prefix-$name"] = module
            }
        }
        return entries
    }

    fun aliases(modules: List<VendorModuleRef>): Map<String, VendorModuleRef> {
        val sorted = modules.distinct().sortedBy { it.notation }
        val names = sorted.groupingBy { alias(it.artifact) }.eachCount()
        val versions = sorted.groupingBy { it.group to it.artifact }.eachCount()
        val entries = sortedMapOf<String, VendorModuleRef>()
        for (module in sorted) {
            val name = alias(module.artifact)
            val group = if (names.getValue(name) > 1) module.group + "-" else ""
            val version = if (versions.getValue(module.group to module.artifact) > 1) "-v" + module.version else ""
            val base = alias(group + module.artifact + version)
            var key = base
            var suffix = 2
            while (key in entries) key = base + suffix++
            entries[key] = module
        }
        return entries
    }
}
