/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.consumer

import lv.brain.gradle.core.VendorModuleRef
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.ExternalModuleDependency

class AlignmentOverrides {
    internal val exclusions = mutableListOf<String>()
    internal var blockDowngrades = false

    fun exclude(vararg modules: String) {
        exclusions.addAll(modules)
    }

    fun preventDowngrades() {
        blockDowngrades = true
    }
}

internal object VendorAlignment {
    const val REASON = "Aligned with vendor bundle"

    internal fun compareNumeric(left: String, right: String): Int? {
        val numeric = Regex("[0-9]+([.][0-9]+)*")
        if (!numeric.matches(left) || !numeric.matches(right)) return null
        val a = left.split('.')
        val b = right.split('.')
        for (i in 0 until maxOf(a.size, b.size)) {
            val result = a.getOrElse(i) { "0" }.toBigInteger().compareTo(b.getOrElse(i) { "0" }.toBigInteger())
            if (result != 0) return result
        }
        return 0
    }

    fun register(project: Project, context: ResolvedVendorContext, overrides: AlignmentOverrides) {
        val policy = context.config
        if (policy.alignmentMode == "off") return
        val bundles = context.distributions.mapNotNull { it.index }.flatMap { index ->
            index.bundles.map { it.notation to (index to it) }
        }.toMap()
        if (bundles.isEmpty()) return
        project.configurations.configureEach {
            val strategy = resolutionStrategy
            incoming.beforeResolve {
                val selected = dependencies.filterIsInstance<ExternalModuleDependency>()
                    .map { "${it.group}:${it.name}:${it.version}" }.filter { it in bundles }.distinct().sorted()
                if (selected.isEmpty()) return@beforeResolve
                val excluded = (policy.alignmentExclude + overrides.exclusions).map { pattern ->
                    Regex(pattern.split("*").joinToString(".*") { Regex.escape(it) })
                }
                val fail = overrides.blockDowngrades || policy.downgrade == "fail"
                val versions = versions(selected, selected.associateWith { key ->
                    val (index, bundle) = bundles.getValue(key)
                    val entries = index.members(bundle)
                    if (excluded.isEmpty()) entries else entries.filterNot { module -> excluded.any { it.matches("${module.group}:${module.artifact}") } }
                }, policy.alignmentMode == "report")
                strategy.eachDependency {
                    val version = versions["${requested.group}:${requested.name}"]
                    if (version != null && requested.version != version) {
                        val message = "Vendor alignment: $requested -> $version from ${selected.joinToString()}"
                        if (policy.alignmentMode == "report") {
                            org.gradle.api.logging.Logging.getLogger(VendorAlignment::class.java).lifecycle(message)
                            return@eachDependency
                        }
                        val comparison = compareNumeric(requested.version.orEmpty(), version)
                        if (policy.alignmentMode == "prefer" && (comparison == null || comparison > 0)) return@eachDependency
                        if (comparison != null && comparison > 0) {
                            val warning = "$message would downgrade the requested library. Review security fixes or set " +
                                "vendor.alignment.exclude=${requested.group}:${requested.name}"
                            if (fail) throw GradleException(warning)
                            if (policy.downgrade == "warn") org.gradle.api.logging.Logging.getLogger(VendorAlignment::class.java).warn(warning)
                        }
                        useVersion(version)

                        because("$REASON ${selected.joinToString()}")
                    }
                }
            }
        }
    }

    private fun versions(selected: List<String>, bundles: Map<String, List<VendorModuleRef>>, report: Boolean): Map<String, String> {
        val versions = mutableMapOf<String, String>()
        val sources = mutableMapOf<String, String>()
        for (bundle in selected) {
            for (module in bundles.getValue(bundle)) {
                val key = "${module.group}:${module.artifact}"
                val previous = versions.putIfAbsent(key, module.version)
                if (previous != null && previous != module.version) {
                    if (report) {
                        org.gradle.api.logging.Logging.getLogger(VendorAlignment::class.java).warn("Vendor version conflict for $key in $selected")
                        continue
                    }
                    throw GradleException(

                        "Vendor version conflict for $key. ${sources[key]} requires $previous and $bundle requires ${module.version}. " +
                            "Separate the bundles onto different classpaths or set vendor.alignVersions=false to use Gradle resolution."
                    )
                }
                sources[key] = bundle
            }
        }
        return versions
    }
}
