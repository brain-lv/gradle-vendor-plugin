/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import java.io.File

private typealias Row = Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun rows(value: Any?): List<Row> = (value as? List<Row>).orEmpty()

private fun coordinate(row: Row) = "${row["groupId"]}:${row["artifactId"]}:${row["version"]}"

/** A deterministic snapshot of decisions, independent of report formatting and machine paths. */
internal fun vendorLock(modules: List<Row>, version: String, group: String, slim: Boolean): String {
    val entries = modules.sortedBy { it["jar"].toString() }.map { m ->
        val entry = linkedMapOf<String, Any?>()
        for (field in listOf("jar", "sha256", "moduleId", "identity", "origin", "compile", "javaVersion", "mavenExcluded")) {
            entry[field] = m[field]
        }
        entry["coordinate"] = coordinate(m)
        for (field in listOf("categories", "licenseIds", "pluginIds")) {
            entry[field] = (m[field] as? List<*>)?.map { it.toString() }?.sorted().orEmpty()
        }
        for (field in listOf("dependsOn", "apiDependsOn")) {
            entry[field] = m[field]?.let { rows(it).map(::coordinate).sorted() }
        }
        entry
    }
    val snapshot = linkedMapOf("format" to 1, "version" to version, "group" to group, "slim" to slim, "modules" to entries)
    return JsonOutput.prettyPrint(JsonOutput.toJson(snapshot)) + "\n"
}

@DisableCachingByDefault(because = "Interactive diagnostics and explicit lock maintenance")
abstract class VendorReviewTask : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val graph: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) @get:Optional abstract val verification: RegularFileProperty
    @get:Internal abstract val lockFile: RegularFileProperty
    @get:Input abstract val sdkVersion: Property<String>
    @get:Input abstract val bundleGroup: Property<String>
    @get:Input abstract val slim: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "jar", description = "Module ID, artifact, coordinate, filename or relative path")
    abstract val query: Property<String>

    init {
        doNotTrackState("Always compare against the current lock and print diagnostics")
    }

    @TaskAction
    fun review() {
        val data = JsonSlurper().parse(graph.get().asFile) as Map<*, *>
        val modules = rows(data["modules"])
        if (name == "vendorExplain") {
            explain(modules)
            return
        }
        val file = lockFile.get().asFile
        val expected = vendorLock(modules, sdkVersion.get(), bundleGroup.get(), slim.get())
        if (name == "writeVendorLock") {
            file.writeText(expected)
            logger.lifecycle("Review and commit $file")
            return
        }
        if (file.isFile) {
            val actual = file.readText().replace("\r\n", "\n")
            if (actual != expected) {
                val difference = actual.lines().zip(expected.lines()).takeWhile { it.first == it.second }.size
                throw GradleException("Vendor lock differs near line ${difference + 1}. Review vendorReport and the SDK changes. " +
                    "Run ./gradlew writeVendorLock only after approval.")
            }
            logger.lifecycle("Vendor lock matches")
        } else if (name == "checkVendorLock") {
            throw GradleException("Missing vendor.lock.json. Review the delivery and run ./gradlew writeVendorLock.")
        } else logger.lifecycle("No vendor.lock.json. Run ./gradlew writeVendorLock to lock reviewed decisions.")
        if (name != "vendorDoctor") return
        val report = JsonSlurper().parse(verification.get().asFile) as Map<*, *>
        val statuses = rows(report["jars"]).groupingBy { it["status"].toString() }.eachCount().toSortedMap()
        logger.lifecycle("SDK ${sdkVersion.get()} — ${modules.size} modules, ${modules.count { it["compile"] == true }} on compile classpath")
        logger.lifecycle("Missing class packages: ${rows(data["missingClasses"]).size}, broken cycles: ${rows(data["brokenCycles"]).size}")
        logger.lifecycle("Maven mode ${report["mode"]}: $statuses, skipped: ${(report["skipped"] as? List<*>)?.size ?: 0}")
        val uncertain = modules.filter { it["identity"] == "file-name" || it["identity"] == "manifest-guessed" }
        val unknown = modules.count { (it["licenses"] as? List<*>).isNullOrEmpty() }
        logger.lifecycle("Unknown licences: $unknown. Review identities: ${uncertain.size}.")
        uncertain.take(5).forEach { logger.lifecycle("  ./gradlew vendorExplain --jar=${it["moduleId"]}") }
        logger.lifecycle("Review build/reports/vendor/index.html and build/vendor/vendor.properties.suggested")
    }

    private fun explain(modules: List<Row>) {
        val selector = query.orNull ?: throw GradleException("Choose a module with ./gradlew vendorExplain --jar=<name>")
        val matches = modules.filter { m ->
            selector in listOf(m["moduleId"], m["artifactId"], m["jar"], File(m["jar"].toString()).name, coordinate(m))
        }
        if (matches.isEmpty()) throw GradleException("No selected JAR matches '$selector'. Check vendor.category.*, vendor.exclude and vendorReport.")
        val resolved = VendorIvyDependencyMapper.decode(modules)
        val roots = BundleRoots(resolved)
        for (m in matches) {
            val id = m["moduleId"]
            logger.lifecycle("${coordinate(m)} — ${m["jar"]} ($id)")
            logger.lifecycle("Identity: ${m["identity"]} / ${m["confidence"]}. Origin: ${m["origin"]}. Licences: ${m["licenses"]}")
            logger.lifecycle("Bundles: ${m["categories"]}. Compile: ${m["compile"]} (${m["compileReason"] ?: "see vendor.compilePackages"})")
            val module = resolved.single { it.moduleId == id }
            for (category in module.categories) {
                val members = resolved.filter { category in it.categories && it.pluginIds.isEmpty() }
                if (module !in members) continue
                val runtime = if (module in roots.runtimeRoots(members)) "direct" else "transitive"
                val compile = if (!module.compile) "absent" else if (module in roots.apiRoots(members)) "direct" else "transitive"
                logger.lifecycle("$category — runtime $runtime, compile $compile")
            }
            logger.lifecycle("Dependency source: ${m["resolutionSource"]}")
            for (edge in rows(m["dependsOn"])) logger.lifecycle("  Depends on ${coordinate(edge)}: ${edge["evidence"]}")
            modules.filter { rows(it["dependsOn"]).any { edge -> edge["moduleId"] == id } }
                .forEach { logger.lifecycle("  Used by ${coordinate(it)}") }
            if (m["identity"] == "file-name") logger.lifecycle("Set vendor.rule.<n> or libraries.match to supply a group.")
        }
    }
}
