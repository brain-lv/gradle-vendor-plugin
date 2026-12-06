/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

/**
 * The module graph as text (`dependency-map.log`): every module with its coordinates, where they came from, its
 * dependencies with the reason for each, and the modules that use it.
 */
internal object DependencyMapText {
    private const val MAX_EVIDENCE = 3

    /**
     * @param modules the `modules` of `module-dependencies.json`, in dependency order.
     * @param brokenCycles how many circular dependencies were broken.
     * @param redundant how many dependencies were left out because another path covers them.
     */
    @Suppress("UNCHECKED_CAST")
    fun render(modules: List<Map<String, Any?>>, brokenCycles: Int, redundant: Int): String = buildString {
        fun deps(module: Map<String, Any?>) = (module["dependsOn"] as? List<Map<String, Any?>>).orEmpty()
        val usedBy = HashMap<String, MutableList<String>>()
        modules.forEach { module -> deps(module).forEach { usedBy.getOrPut(it["moduleId"].toString()) { ArrayList() } += module["moduleId"].toString() } }

        appendLine(
            "${modules.size} module(s), ${modules.sumOf { deps(it).size }} dependency(ies); $brokenCycles circular dependency(ies) broken " +
                "and $redundant redundant one(s) left out (dependencies.log says which). Modules come after the ones they use."
        )
        for (module in modules) {
            val id = module["moduleId"].toString()
            appendLine()
            appendLine("$id  ${module["groupId"]}:${module["artifactId"]}:${module["version"]}  [${module["category"]}]  ${module["jar"]}")
            val compile = when {
                module["compile"] != true -> "runtime only"
                module["compileReason"] != null -> "compile (${module["compileReason"]})"
                else -> "compile"
            }
            val java = module["javaVersion"]?.let { "Java $it" } ?: "no Java version"
            appendLine("  identity ${module["identity"]}, origin ${module["origin"]}, $compile, $java, dependencies from ${module["resolutionSource"]}")
            val dependencies = deps(module)
            if (dependencies.isEmpty()) appendLine("  uses no other module")
            dependencies.forEach { dep ->
                val evidence = (dep["evidence"] as? List<*>).orEmpty().map { it.toString() }
                val why = when {
                    evidence.isEmpty() -> ""
                    evidence.size > MAX_EVIDENCE -> "  (${evidence.take(MAX_EVIDENCE).joinToString("; ")}; ...)"
                    else -> "  (${evidence.joinToString("; ")})"
                }
                appendLine("  -> ${dep["moduleId"]}$why")
            }
            usedBy[id]?.let { appendLine("  used by ${it.sorted().joinToString(", ")}") }
        }
    }
}
