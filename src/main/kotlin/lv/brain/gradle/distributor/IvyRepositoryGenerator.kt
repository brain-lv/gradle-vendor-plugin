/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.Templates

import lv.brain.gradle.core.VendorRepositoryLayout
import lv.brain.gradle.distributor.VendorIvyDependencyMapper.ResolvedDep
import lv.brain.gradle.distributor.VendorIvyDependencyMapper.ResolvedModule
import java.io.File

/**
 * The modules a bundle lists directly: every module of the category that no other module of the category already
 * brings in through its dependencies. Without this, a module would be both a direct and a transitive dependency of the
 * bundle (shown as `(*)` in the IDE), and the bundle would repeat the whole graph.
 */
internal class BundleRoots(modules: List<ResolvedModule>) {
    private val byId = modules.associateBy { it.moduleId }
    private val compileIds = modules.filter { it.compile }.mapTo(HashSet()) { it.moduleId }
    private val runtimeReach = HashMap<String, Set<String>>()
    private val apiReach = HashMap<String, Set<String>>()

    /** The dependencies a module's compile (api) variant declares. */
    fun apiDependencies(module: ResolvedModule): List<ResolvedDep> =
        module.apiDependsOn ?: if (module.compile) module.dependsOn.filter { it.moduleId in compileIds } else module.dependsOn

    /** The modules of [items] the runtime variant of the bundle lists. */
    fun runtimeRoots(items: List<ResolvedModule>): List<ResolvedModule> = roots(items, runtimeReach) { it.dependsOn }

    /** The compile modules of [items] the api variant of the bundle lists. */
    fun apiRoots(items: List<ResolvedModule>): List<ResolvedModule> =
        roots(items.filter { it.moduleId in compileIds }, apiReach, ::apiDependencies)

    private fun roots(
        items: List<ResolvedModule>,
        cache: MutableMap<String, Set<String>>,
        dependencies: (ResolvedModule) -> List<ResolvedDep>
    ): List<ResolvedModule> {
        val sorted = items.sortedBy { it.moduleId }
        val reach = sorted.associate { it.moduleId to reach(it.moduleId, cache, dependencies) }
        return sorted.filter { item ->
            sorted.none { other ->
                other.moduleId != item.moduleId && item.moduleId in reach.getValue(other.moduleId) &&
                    // two modules that reach each other (a cycle): keep the first one
                    !(other.moduleId in reach.getValue(item.moduleId) && item.moduleId < other.moduleId)
            }
        }
    }

    private fun reach(start: String, cache: MutableMap<String, Set<String>>, dependencies: (ResolvedModule) -> List<ResolvedDep>): Set<String> {
        cache[start]?.let { return it }
        val seen = LinkedHashSet<String>()
        val stack = ArrayDeque<String>()
        byId[start]?.let { module -> dependencies(module).forEach { stack.addLast(it.moduleId) } }
        while (stack.isNotEmpty()) {
            val next = stack.removeLast()
            if (!seen.add(next)) continue
            val known = cache[next]
            if (known != null) {
                seen.addAll(known)
                continue
            }
            byId[next]?.let { module -> dependencies(module).forEach { stack.addLast(it.moduleId) } }
        }
        cache[start] = seen
        return seen
    }
}

object IvyRepositoryGenerator {
    fun generate(
        modules: List<ResolvedModule>,
        vendorRoot: File,
        ivyOutputDir: File,
        version: String,
        bundleGroup: String,
        slimJars: Boolean
    ) {
        val bundleCategories = modules.flatMap { it.categories }.distinct().sorted()
        requireDistinctFolders(modules, bundleCategories, version, bundleGroup)
        modules.forEach { requireSafeJarPath(it, vendorRoot) }

        if (ivyOutputDir.exists()) ivyOutputDir.deleteRecursively()
        ivyOutputDir.mkdirs()

        val compileIds = modules.filter { it.compile }.mapTo(HashSet()) { it.moduleId }
        val roots = BundleRoots(modules)

        modules.parallelStream().forEach { module ->
            writeMetadataAndSlimArtifact(module, File(vendorRoot, module.jarRelativePath), ivyOutputDir, slimJars, compileIds)
        }

        modules
            .filter { it.pluginIds.isEmpty() }
            .flatMap { module -> module.categories.map { category -> category to module } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .forEach { (category, items) ->
                writeCategoryBundleMetadata(category, roots.runtimeRoots(items), roots.apiRoots(items), version, bundleGroup, ivyOutputDir)
            }

        val fileNameIdentity = modules.filter { it.identity == VendorJarScanner.IDENTITY_FILE_NAME }
            .map { "${it.groupId}:${it.artifactId}:${it.version}" }.sorted()
        writeLayoutMarker(ivyOutputDir, compileSplit = compileIds.size < modules.size, fileNameIdentity)
        writePluginIndex(ivyOutputDir, modules)
    }

    private fun writePluginIndex(ivyOutputDir: File, modules: List<ResolvedModule>) {
        val index = sortedMapOf<String, String>()
        for (module in modules) {
            for (id in module.pluginIds) {
                val coordinates = "${module.groupId}:${module.artifactId}:${module.version}"
                val previous = index.putIfAbsent(id, coordinates)
                require(previous == null || previous == coordinates) {
                    "The Gradle plugin id '$id' is defined by two vendor jars ($previous and $coordinates); keep only one of them."
                }
            }
        }
        File(ivyOutputDir, VendorRepositoryLayout.PLUGINS_FILE).writeText(
            groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(index)) + "\n"
        )
    }

    private fun writeLayoutMarker(ivyOutputDir: File, compileSplit: Boolean, fileNameIdentity: List<String>) {
        File(ivyOutputDir, VendorRepositoryLayout.LAYOUT_FILE).writeText(
            "# Written by the vendor distributor plugin. compileSplit=true: some jars are only on the runtime classpath.\n" +
                "layoutVersion=${VendorRepositoryLayout.LAYOUT_VERSION}\n" +
                "compileSplit=$compileSplit\n" +
                if (fileNameIdentity.isEmpty()) "" else "fileNameIdentity=${fileNameIdentity.joinToString(",")}\n"
        )
    }

    private fun moduleDir(ivyOutputDir: File, group: String, module: String, version: String): File =
        File(ivyOutputDir, "$group/$module-$version")

    private fun requireSafeCoordinate(kind: String, value: String, owner: String) {
        val bad = listOf("/", "\\", "..", ":").firstOrNull { it in value }
        require(value.isNotBlank() && bad == null) {
            "Vendor module '$owner' has the $kind '$value', which cannot be used in the repository " +
                "(it is empty or contains '${bad ?: ""}'). Give the jar another identity with a vendor.rule.<n>."
        }
    }

    private fun requireDistinctFolders(modules: List<ResolvedModule>, categories: List<String>, version: String, bundleGroup: String) {
        val owners = LinkedHashMap<String, MutableList<String>>()
        for (module in modules) {
            requireSafeCoordinate("group", module.groupId, module.moduleId)
            requireSafeCoordinate("name", module.artifactId, module.moduleId)
            requireSafeCoordinate("version", module.version, module.moduleId)
            owners.getOrPut("${module.groupId}/${module.artifactId}-${module.version}") { ArrayList() }
                .add("${module.groupId}:${module.artifactId}:${module.version}")
        }
        for (category in categories) {
            requireSafeCoordinate("category", category, category)
            owners.getOrPut("$bundleGroup/$category-$version") { ArrayList() }.add("bundle $bundleGroup:$category:$version")
        }
        val clashes = owners.filterValues { it.size > 1 }.mapValues { (_, ids) -> ids.toList() }
        require(clashes.isEmpty()) {
            "Vendor modules share a repository folder (ivy/<group>/<name>-<version>), which would mix their metadata: " +
                clashes.entries.joinToString("; ") { (dir, ids) -> "ivy/$dir: ${ids.joinToString()}" } +
                ". Give one of them another identity with a vendor.rule.<n>."
        }
    }

    private fun requireSafeJarPath(module: ResolvedModule, vendorRoot: File) {
        val path = module.jarRelativePath
        val segments = path.split('/')
        val problem = when {
            path.isEmpty() -> "it is empty"
            '\\' in path -> "it contains a backslash"
            path.startsWith("/") || File(path).isAbsolute -> "it is absolute"
            Regex("^[A-Za-z]:").containsMatchIn(path) || ':' in segments.first() -> "it starts with a drive letter"
            segments.any { it == ".." || it == "." || it.isEmpty() } -> "it contains '..', '.' or an empty segment"
            !File(vendorRoot, path).toPath().normalize().startsWith(vendorRoot.toPath().normalize()) -> "it points outside the vendor folder"
            else -> null
        }
        require(problem == null) { "The jar path '$path' of vendor module '${module.moduleId}' cannot be used: $problem." }
    }

    private fun writeMetadataAndSlimArtifact(
        module: ResolvedModule,
        sourceJar: File,
        ivyOutputDir: File,
        slimJarsEnabled: Boolean,
        compileIds: Set<String>
    ) {
        val moduleDir = moduleDir(ivyOutputDir, module.groupId, module.artifactId, module.version)
        moduleDir.mkdirs()

        val relativeRuntimeUrl = VendorRepositoryLayout.UP_TO_VENDOR_ROOT + module.jarRelativePath

        val runtimeLogicalName = sourceJar.name
        val compileLogicalName: String
        val compileRelativeUrl: String

        if (slimJarsEnabled && module.compile) {
            compileLogicalName = "${module.artifactId}-${module.version}-slim.jar"
            compileRelativeUrl = compileLogicalName
            SlimJarGenerator.generateSlimJar(sourceJar, File(moduleDir, compileLogicalName))
        } else {
            compileLogicalName = runtimeLogicalName
            compileRelativeUrl = relativeRuntimeUrl
        }

        val depsJson = renderDependenciesJson(module.dependsOn.map { Triple(it.groupId, it.artifactId, it.version) })
        val apiDeps = module.apiDependsOn
            ?: if (module.compile) module.dependsOn.filter { it.moduleId in compileIds } else module.dependsOn
        val apiDepsJson = renderDependenciesJson(apiDeps.map { Triple(it.groupId, it.artifactId, it.version) })
        val jvm = jvmAttribute(module.javaVersion)
        // With a slim compile jar, a second api variant carries the original jar. Gradle only picks it when the
        // consumer asks for it (IDE sync), so IntelliJ sees one jar per module instead of the slim and the full one.
        val fullApiVariant = if (compileLogicalName == runtimeLogicalName) "" else """
                {
                  "name": "${VendorRepositoryLayout.FULL_API_VARIANT}",
                  "attributes": {
                    "org.gradle.category": "library",
                    "org.gradle.libraryelements": "jar",
                    "org.gradle.usage": "java-api",
                    "${VendorRepositoryLayout.CLASSES_ATTRIBUTE}": "${VendorRepositoryLayout.CLASSES_FULL}"$jvm
                  },
                  "files": [
                    { "name": "${json(runtimeLogicalName)}", "url": "${json(relativeRuntimeUrl)}" }
                  ],
                  "dependencies": $apiDepsJson
                },"""

        File(moduleDir, "${module.artifactId}-${module.version}.module").writeText(
            """
            {
              "formatVersion": "1.1",
              "component": {
                "group": "${json(module.groupId)}",
                "module": "${json(module.artifactId)}",
                "version": "${json(module.version)}"
              },
              "variants": [
                {
                  "name": "apiElements",
                  "attributes": {
                    "org.gradle.category": "library",
                    "org.gradle.libraryelements": "jar",
                    "org.gradle.usage": "java-api"$jvm
                  },
                  "files": [
                    { "name": "${json(compileLogicalName)}", "url": "${json(compileRelativeUrl)}" }
                  ],
                  "dependencies": $apiDepsJson
                },$fullApiVariant
                {
                  "name": "runtimeElements",
                  "attributes": {
                    "org.gradle.category": "library",
                    "org.gradle.libraryelements": "jar",
                    "org.gradle.usage": "java-runtime"$jvm
                  },
                  "files": [
                    { "name": "${json(runtimeLogicalName)}", "url": "${json(relativeRuntimeUrl)}" }
                  ],
                  "dependencies": $depsJson
                }
              ]
            }
            """.trimIndent()
        )

        File(moduleDir, "ivy-${module.version}.xml").writeText(
            ivyXml(module.groupId, module.artifactId, module.version, module.dependsOn.map { Triple(it.groupId, it.artifactId, it.version) })
        )
    }

    private fun writeCategoryBundleMetadata(
        category: String,
        items: List<ResolvedModule>,
        apiItems: List<ResolvedModule>,
        version: String,
        bundleGroup: String,
        ivyOutputDir: File
    ) {
        val moduleDir = moduleDir(ivyOutputDir, bundleGroup, category, version)
        moduleDir.mkdirs()

        val depsJson = renderDependenciesJson(items.map { Triple(it.groupId, it.artifactId, it.version) })
        val apiDepsJson = renderDependenciesJson(apiItems.map { Triple(it.groupId, it.artifactId, it.version) })

        File(moduleDir, "$category-$version.module").writeText(
            """
            {
              "formatVersion": "1.1",
              "component": {
                "group": "${json(bundleGroup)}",
                "module": "${json(category)}",
                "version": "${json(version)}"
              },
              "variants": [
                {
                  "name": "apiElements",
                  "attributes": {
                    "org.gradle.category": "library",
                    "org.gradle.usage": "java-api"
                  },
                  "dependencies": $apiDepsJson
                },
                {
                  "name": "runtimeElements",
                  "attributes": {
                    "org.gradle.category": "library",
                    "org.gradle.usage": "java-runtime"
                  },
                  "dependencies": $depsJson
                }
              ]
            }
            """.trimIndent()
        )

        File(moduleDir, "ivy-$version.xml").writeText(
            ivyXml(bundleGroup, category, version, items.map { Triple(it.groupId, it.artifactId, it.version) })
        )
    }

    private fun ivyXml(organisation: String, module: String, revision: String, dependencies: List<Triple<String, String, String>>): String =
        Templates.render(
            "ivy.xml.vm",
            mapOf(
                "organisation" to organisation,
                "module" to module,
                "revision" to revision,
                "dependencies" to dependencies.map { (group, name, version) -> mapOf("group" to group, "module" to name, "version" to version) }
            )
        )

    private fun renderDependenciesJson(deps: List<Triple<String, String, String>>): String {
        if (deps.isEmpty()) return "[]"
        val entries = deps.joinToString(",\n") { (group, module, version) ->
            """                        { "group": "${json(group)}", "module": "${json(module)}", "version": { "requires": "${json(version)}" } }"""
        }
        return "[\n$entries\n                  ]"
    }

    internal fun jvmAttribute(javaVersion: Int?): String =
        if (javaVersion == null) "" else ",\n                    \"org.gradle.jvm.version\": $javaVersion"

    private fun json(value: String): String = buildString {
        for (c in value) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
    }
}
