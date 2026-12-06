/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.GroupRule
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

/**
 * Suggests a `vendor.properties` for the jars of the vendor folder: one category per top folder, a `vendor.rule.<n>`
 * for the jars that would otherwise get the default group, and the packages of the vendor's own code as
 * `vendor.compilePackages`. It writes `build/vendor/vendor.properties.suggested` and changes nothing else.
 */
@DisableCachingByDefault(because = "Writes a suggestion from the current vendor folder; always runs")
abstract class InitVendorDistributorTask : DefaultTask() {
    /** The vendor folder. */
    @get:Internal
    abstract val vendorDir: DirectoryProperty

    /** `vendor.exclude`: folders and files that are not looked at. */
    @get:Input
    abstract val scanExcludes: ListProperty<String>

    /** The `vendor.rule.<n>` entries already configured. */
    @get:Input
    abstract val groupRules: ListProperty<GroupRule>

    /** `vendor.jarGroup`, or a placeholder while it is not set. */
    @get:Input
    abstract val defaultGroup: Property<String>

    /** `vendor.group`, or a placeholder while it is not set. */
    @get:Input
    abstract val bundleGroup: Property<String>

    /** `vendor.version`. */
    @get:Input
    abstract val versionString: Property<String>

    /** The suggested `vendor.properties`. */
    @get:OutputFile
    abstract val suggestionFile: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun suggest() {
        val root = vendorDir.get().asFile
        val selection = VendorJarScanner.selectJars(root, emptyList(), null, "core", scanExcludes.get())
        val jars = selection.jars.map { selected ->
            val facts = VendorJarScanner.readFacts(selected.file)
            val (coordinates, source) = VendorJarScanner.identify(
                selected.file, facts, selected.category, defaultGroup.get(), versionString.get(), groupRules.get()
            )
            SuggestedJar(selected.relativePath, selected.file, facts.definedClasses, coordinates, source)
        }
        val text = render(root, jars, groupRules.get(), defaultGroup.get(), versionString.get(), bundleGroup.get())
        val file = suggestionFile.get().asFile
        file.parentFile.mkdirs()
        file.writeText(text)
        logger.lifecycle("Vendor: looked at {} jar(s); the suggested vendor.properties is {}", jars.size, file)
    }

    internal data class SuggestedJar(
        val relativePath: String,
        val file: File,
        val classes: Set<String>,
        val coordinates: JarCoordinates,
        val source: String
    ) {
        /** Whether the jar names its own Maven coordinates. */
        val published: Boolean get() = source in VendorJarScanner.PUBLISHED_IDENTITIES
    }

    internal companion object {
        private val CATEGORY_CHARS = Regex("[^a-z0-9-]+")
        private const val ROOT_CATEGORY = "core"

        /** The category of a jar: its top folder, or `core` for a jar directly in the vendor folder. */
        fun category(relativePath: String): String {
            val top = relativePath.substringBefore('/', "")
            return top.lowercase().replace(CATEGORY_CHARS, "-").trim('-').ifEmpty { ROOT_CATEGORY }
        }

        /** The package most classes of [classes] are in: three segments when nearly all share them, else two. */
        fun mainPackage(classes: Collection<String>): String? = VendorJarScanner.mainPackage(classes)

        /** Written for `vendor.group` and `vendor.jarGroup` while they are not set. */
        const val PLACEHOLDER_GROUP = "com.example.vendor"

        fun render(
            root: File,
            jars: List<SuggestedJar>,
            existingRules: List<GroupRule>,
            defaultGroup: String,
            version: String,
            bundleGroup: String = PLACEHOLDER_GROUP
        ): String =
            buildString {
                appendLine("# Suggested by ./gradlew initVendorDistributor from the ${jars.size} jar(s) of ${root.name}/.")
                appendLine("# Review it, copy what fits into vendor.properties, and run ./gradlew vendorReport to see the result.")
                appendLine()
                appendLine("vendor.version=${version.ifEmpty { "1.0.0" }}")
                appendLine("vendor.dir=${root.name}")
                appendLine()
                appendLine("# Required: the group of the bundles (vendor.bundle(\"<category>\") is <vendor.group>.bundle:<category>), and the group")
                appendLine("# of the jars whose group is not found (<vendor.jarGroup>.<category>). Use your own reverse domain.")
                appendLine("vendor.group=$bundleGroup")
                appendLine("vendor.jarGroup=$defaultGroup")
                appendLine()

                val categories = jars.groupBy { category(it.relativePath) }.toSortedMap()
                appendLine("# Categories: one per top folder. Each becomes a bundle consumers add with vendor.bundle(\"<name>\").")
                if (categories.size <= 1) {
                    appendLine("# All jars are in one folder, so one bundle is enough; split it with vendor.category.<name>=<folder> lines.")
                    appendLine("vendor.category.core=**")
                } else {
                    categories.forEach { (name, members) ->
                        val top = members.first().relativePath.substringBefore('/', "")
                        val pattern = if (top.isEmpty()) "*.jar" else top
                        appendLine("vendor.category.$name=$pattern")
                    }
                }
                appendLine()

                val unnamed = jars.filter {
                    it.source == VendorJarScanner.IDENTITY_FILE_NAME || it.source == VendorJarScanner.IDENTITY_MANIFEST_GUESSED ||
                        (it.source == VendorJarScanner.IDENTITY_MANIFEST && it.coordinates.group.startsWith(defaultGroup))
                }
                appendLine("# Group rules for the jars that name no group of their own (they would get a guessed group or $defaultGroup.<category>).")
                appendLine("# The group is the main package of each jar's classes; set the origin to open-source, vendor-public or vendor-private.")
                if (unnamed.isEmpty()) {
                    appendLine("# Every jar names its group, no rule is needed.")
                } else {
                    var n = (existingRules.size + 1)
                    unnamed.groupBy { mainPackage(it.classes) ?: "$defaultGroup.${category(it.relativePath)}" }.toSortedMap().forEach { (group, members) ->
                        val names = members.map { VendorJarScanner.parseFileName(it.file).first }.distinct().sorted()
                        val alternatives = names.joinToString("|") { quote(it) }
                        appendLine("vendor.rule.${n++}=^($alternatives)(?:-(\\d[^/]*))?\\.jar$ -> $group")
                    }
                }
                appendLine()

                val own = jars.filter { !it.published }
                val packages = own.mapNotNull { jar -> mainPackage(jar.classes)?.let { it to jar.classes.size } }
                    .groupBy({ it.first.split('.').take(2).joinToString(".") }, { it.second })
                    .mapValues { it.value.sum() }
                val compile = packages.maxByOrNull { it.value }?.key
                appendLine("# The packages of the vendor's own API: only jars with these classes (and what their API needs) are")
                appendLine("# on the compile classpath of consumers. Guessed from the largest package of the jars without Maven metadata.")
                if (compile == null) appendLine("#vendor.compilePackages=com.example.vendor") else appendLine("vendor.compilePackages=$compile")
                appendLine()
                appendLine("# Optional: look up the jars without Maven metadata on Maven Central (or settings / an Artifactory URL).")
                appendLine("#vendor.identify=central")
            }

        /** Escapes the regex characters of a file name part. */
        private fun quote(name: String): String = name.replace(Regex("""[\\.^$|?*+()\[\]{}]""")) { "\\" + it.value }
    }
}
