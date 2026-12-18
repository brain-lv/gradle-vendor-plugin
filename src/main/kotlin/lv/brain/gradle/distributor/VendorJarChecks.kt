/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import java.io.File
import java.util.TreeMap
import java.util.TreeSet
import lv.brain.gradle.core.ClassExcludes
import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.core.LicensePolicy
import lv.brain.gradle.core.VendorProblems
import org.gradle.api.logging.Logger

internal const val POM_CHECK_OFF = "off"
internal const val POM_CHECK_WARN = "warn"
internal const val POM_CHECK_ADD = "add"
internal const val POM_CHECK_FAIL = "fail"
internal const val MISSING_WARN = "warn"
internal const val MISSING_FAIL = "fail"
internal const val MISSING_OFF = "off"
internal const val SCOPE_VENDOR = "vendor"
internal const val SCOPE_ALL = "all"

private const val MAX_LISTED = 20

internal class VendorJarChecks(
    private val inventory: List<JarMetadata>,
    private val ignoredJars: Set<String>,
    private val logger: Logger,
    private val problems: VendorProblems = VendorProblems.NONE
) {
    /**
     * Says for every jar where its group came from (`--info`, one line per jar), sums it up in one line, names the groups
     * that were guessed, and warns about the jars that got the default group: those whose manifest gave a name and a
     * version but no group (partly recovered), and those nothing in the jar named (not recovered).
     *
     * @param repository the repository `vendor.identify` searched (`Maven Central` or a URL), or `null` when it is off.
     */
    fun reportIdentities(rootDir: File, defaultGroup: String, groupRules: List<GroupRule>, repository: String?, log: Logger = logger) {
        if (inventory.isEmpty()) return
        fun path(meta: JarMetadata) = meta.file.relativeTo(rootDir).invariantSeparatorsPath
        val unrecovered = inventory.filter { it.identity == VendorJarScanner.IDENTITY_FILE_NAME }.toSet()
        val partial = inventory.filter { it.identity == VendorJarScanner.IDENTITY_MANIFEST && it.groupId == defaultGroup }.toSet()
        val guessed = inventory.filter { it.identity == VendorJarScanner.IDENTITY_MANIFEST_GUESSED }

        inventory.sortedBy { path(it) }.forEach { meta ->
            val how = when (meta) {
                in unrecovered -> "not recovered, default group"
                in partial -> "name and version from MANIFEST.MF, no group: default group"
                else -> howFound(meta, groupRules, repository)
            }
            log.info("Vendor group: {} -> {}:{}:{} ({})", path(meta), meta.groupId, meta.artifactId, meta.version, how)
        }

        val counts = inventory.filter { it !in unrecovered && it !in partial }.groupingBy { sourceName(it.identity) }.eachCount()
        val found = counts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.value} ${it.key}" }
        val missing = listOfNotNull(
            partial.size.takeIf { it > 0 }?.let { "$it partly recovered (name and version from the manifest, no group)" },
            unrecovered.size.takeIf { it > 0 }?.let { "$it not recovered" }
        ).joinToString(", ")
        log.lifecycle(
            "Vendor groups of {} jar(s): {}{} (--info names each jar and where its group came from)",
            inventory.size, found.ifEmpty { "none recovered" }, if (missing.isEmpty()) "" else "; $missing"
        )
        if (guessed.isNotEmpty()) {
            val groups = guessed.groupBy { it.groupId }.toSortedMap()
                .map { (group, jars) -> "$group (${jars.size})" }
            log.lifecycle(
                "Vendor: the group of {} jar(s) is guessed from their module name or packages, their manifest names none: {}. " +
                    "Check them; a vendor.rule.<n> sets the real group.",
                guessed.size, groups.take(MAX_LISTED).joinToString(", ") + if (groups.size > MAX_LISTED) ", ..." else ""
            )
        }
        if (unrecovered.isEmpty() && partial.isEmpty()) return

        val hint = if (repository == null) {
            "Look them up by SHA-1 and file name with vendor.identify=central (or settings, or an Artifactory URL), or give"
        } else {
            "The Maven search ($repository) did not know them either. Give"
        }
        fun lines(jars: Set<JarMetadata>) = jars.sortedBy { path(it) }.let { listed ->
            listed.take(MAX_LISTED).joinToString("\n") { "    ${path(it)} -> ${it.groupId}:${it.artifactId}:${it.version}" } +
                if (listed.size > MAX_LISTED) "\n    ... and ${listed.size - MAX_LISTED} more (--info lists all)" else ""
        }
        val sections = listOfNotNull(
            partial.takeIf { it.isNotEmpty() }?.let {
                "  name and version from the manifest, but no group in it and no package to guess one from:\n${lines(it)}"
            },
            unrecovered.takeIf { it.isNotEmpty() }?.let {
                "  nothing in the jar names it (no pom.properties, pom.xml or usable manifest), and no vendor.rule.<n>:\n${lines(it)}"
            }
        )
        log.warn(
            "Vendor: the group of {} jar(s) could not be recovered, so they got a default group under {}:\n{}\n" +
                "{} them their real group with a rule such as vendor.rule.1=^(name-prefix.*?)-(\\d.*)\\.jar$ -> <group> " +
                "open-source, vendor-public or vendor-private.",
            partial.size + unrecovered.size, defaultGroup, sections.joinToString("\n"), hint
        )
    }

    private fun howFound(meta: JarMetadata, groupRules: List<GroupRule>, repository: String?): String = when (meta.identity) {
        VendorJarScanner.IDENTITY_POM_PROPERTIES -> "pom.properties in the jar"
        VendorJarScanner.IDENTITY_POM_XML -> "pom.xml in the jar"
        VendorJarScanner.IDENTITY_REPOSITORY_SHA1 -> "Maven search by SHA-1 in ${repository ?: "the repository"}"
        VendorJarScanner.IDENTITY_REPOSITORY_NAME -> "Maven search by file name in ${repository ?: "the repository"}"
        VendorJarScanner.IDENTITY_RULE -> VendorJarScanner.matchingRule(meta.file, groupRules, meta.definedClasses)
            ?.let { (rule, _) -> "vendor.rule ${rule.pattern} -> ${rule.group}" } ?: "a vendor.rule.<n>"
        VendorJarScanner.IDENTITY_MANIFEST -> "MANIFEST.MF of the jar"
        VendorJarScanner.IDENTITY_MANIFEST_GUESSED -> "name and version from MANIFEST.MF, group guessed from the module name or packages"
        else -> meta.identity
    }

    private fun sourceName(identity: String): String = when (identity) {
        VendorJarScanner.IDENTITY_POM_PROPERTIES -> "from pom.properties"
        VendorJarScanner.IDENTITY_POM_XML -> "from pom.xml"
        VendorJarScanner.IDENTITY_REPOSITORY_SHA1 -> "by Maven search (SHA-1)"
        VendorJarScanner.IDENTITY_REPOSITORY_NAME -> "by Maven search (file name)"
        VendorJarScanner.IDENTITY_RULE -> "from vendor.rule"
        VendorJarScanner.IDENTITY_MANIFEST -> "from the manifest"
        VendorJarScanner.IDENTITY_MANIFEST_GUESSED -> "guessed from packages (name and version from the manifest)"
        else -> "from $identity"
    }

    fun checkModulePath(mode: String): Map<String, Any> {
        val jars = inventory.filter { it.moduleId !in ignoredJars }
        val duplicateNames = jars.filter { it.moduleName != null }
            .groupBy({ it.moduleName!! }, { it.moduleId })
            .filterValues { it.size > 1 }
            .toSortedMap()
        val named = jars.filter { it.moduleName != null }.mapTo(HashSet()) { it.moduleId }
        val split = packageOwners(jars).filterValues { it.size > 1 }
        val namedSplit = split.filterValues { owners -> owners.count { it in named } > 1 }

        modulePathProblems(duplicateNames, namedSplit)?.let { message ->
            problems.warnOrFail(
                mode == MISSING_FAIL, logger, "module-path", "Jars that cannot share the module path", message,
                "Leave out one of the jars, or add jpms to vendor.checks.off if the application uses the classpath."
            )
        }
        return linkedMapOf(
            "namedModules" to jars.filter { it.moduleName != null }.associate { it.moduleId to it.moduleName },
            "duplicateModuleNames" to duplicateNames.map { (name, ids) -> mapOf("moduleName" to name, "jars" to ids) },
            "splitPackages" to split.map { (pkg, ids) -> mapOf("package" to pkg, "jars" to ids.toList(), "betweenNamedModules" to (pkg in namedSplit)) }
        )
    }

    private fun packageOwners(jars: List<JarMetadata>): Map<String, Set<String>> {
        val byPackage = TreeMap<String, TreeSet<String>>()
        for (meta in jars) {
            meta.definedClasses.map { it.substringBeforeLast('/', "") }.filter { it.isNotEmpty() }.forEach { pkg ->
                byPackage.getOrPut(pkg.replace('/', '.')) { TreeSet() } += meta.moduleId
            }
        }
        return byPackage
    }

    internal fun modulePathProblems(duplicateNames: Map<String, List<String>>, namedSplit: Map<String, Set<String>>): String? {
        val parts = listOfNotNull(
            duplicateNames.takeIf { it.isNotEmpty() }?.let {
                "${it.size} module name(s) are used by more than one jar (" + firstThree(it) { name, ids -> "$name: ${ids.joinToString()}" } + ")"
            },
            namedSplit.takeIf { it.isNotEmpty() }?.let {
                "${it.size} package(s) are split between named modules (" + firstThree(it) { pkg, ids -> "$pkg in ${ids.joinToString()}" } + ")"
            }
        )
        if (parts.isEmpty()) return null
        return "Vendor module path check: ${parts.joinToString(" and ")}. Such jars work on the class path, but " +
            "on the Java module path the application fails to start. Keep only one of the jars, or run on the class path " +
            "and add jpms to vendor.checks.off. module-dependencies.json lists them under jpms."
    }

    private fun <V> firstThree(map: Map<String, V>, render: (String, V) -> String): String =
        map.entries.take(3).joinToString("; ") { (key, value) -> render(key, value) } + if (map.size > 3) "; ..." else ""

    fun findMissingClasses(
        classExcludes: ClassExcludes,
        referencesOf: (JarMetadata) -> RawReferences,
        mode: String,
        scope: String
    ): List<Map<String, Any>> {
        val byPackage = collectMissing(classExcludes, referencesOf)
        if (byPackage.isEmpty()) return emptyList()

        val byId = inventory.associateBy { it.moduleId }
        fun openSourceOnly(m: MissingPackage) = m.usedBy.all { id -> byId[id]?.isOpenSource == true }
        val reported = byPackage.filter { (_, m) -> scope == SCOPE_ALL || !openSourceOnly(m) }
        val optional = byPackage.filterKeys { it !in reported }

        byPackage.forEach { (pkg, m) ->
            logger.info("  missing {}: {} (used by {})", pkg.replace('/', '.'), m.classes.take(10).joinToString { it.replace('/', '.') }, m.usedBy.joinToString())
        }
        if (reported.isNotEmpty()) {
            problems.warnOrFail(
                mode == MISSING_FAIL, logger, "missing-classes", "Classes the vendor jars use are missing", missingMessage(reported),
                "Add the jars that hold them to the vendor folder, or name the packages in vendor.dependencies.ignore."
            )
        }
        if (optional.isNotEmpty()) {
            logger.lifecycle(
                "Vendor: {} class(es) in {} package(s) that only open-source jars use are not in the distribution, usually optional " +
                    "dependencies of those libraries (--info lists them; vendor.missingClasses.scope=all reports them as missing).",
                optional.values.sumOf { it.classes.size }, optional.size
            )
        }
        return byPackage.map { (pkg, m) ->
            mapOf(
                "package" to pkg.replace('/', '.'),
                "classCount" to m.classes.size,
                "classes" to m.classes.take(EdgeEvidence.MAX_EXAMPLES).map { it.replace('/', '.') },
                "usedBy" to m.usedBy.toList(),
                "classesByModule" to m.classesByModule.mapValues { (_, names) -> names.map { it.replace('/', '.') } },
                "openSourceOnly" to openSourceOnly(m)
            )
        }
    }

    internal class MissingPackage(val classes: TreeSet<String> = TreeSet(), val usedBy: TreeSet<String> = TreeSet()) {
        val classesByModule = sortedMapOf<String, TreeSet<String>>()
    }

    private fun collectMissing(classExcludes: ClassExcludes, referencesOf: (JarMetadata) -> RawReferences): TreeMap<String, MissingPackage> {
        val defined = inventory.flatMapTo(HashSet()) { it.definedClasses }
        val jdkPackages = HashSet<String>()
        ModuleLayer.boot().modules().forEach { module -> module.packages.forEach { jdkPackages += it.replace('.', '/') } }
        val byPackage = TreeMap<String, MissingPackage>()
        inventory.filter { it.moduleId !in ignoredJars }.forEach { meta ->
            missingTargets(referencesOf(meta), classExcludes, defined).forEach { target ->
                val pkg = target.substringBeforeLast('/', "")
                if (pkg !in jdkPackages && !classExcludes.excludes(target)) {
                    val entry = byPackage.getOrPut(pkg) { MissingPackage() }
                    entry.classes += target
                    entry.usedBy += meta.moduleId
                    entry.classesByModule.getOrPut(meta.moduleId) { TreeSet() }.add(target)
                }
            }
        }
        return byPackage
    }

    private fun missingTargets(raw: RawReferences, classExcludes: ClassExcludes, defined: Set<String>): Sequence<String> =
        raw.body.asSequence()
            .filter { (fromClass, _) -> !classExcludes.excludes(fromClass) }
            .flatMap { (fromClass, targets) ->
                val annotationsOnly = raw.annotations[fromClass].orEmpty().toSet()
                targets.asSequence().filter { !it.startsWith("[") && it !in defined && it !in annotationsOnly }
            }

    internal fun missingMessage(reported: Map<String, MissingPackage>): String {
        val summary = reported.entries.take(5).joinToString("; ") { (pkg, m) ->
            val users = m.usedBy.take(3).joinToString() + if (m.usedBy.size > 3) ", ..." else ""
            "${pkg.replace('/', '.').ifEmpty { "(default package)" }} (${m.classes.size} class(es), used by $users)"
        } + if (reported.size > 5) "; ..." else ""
        return "Vendor: ${reported.values.sumOf { it.classes.size }} class(es) in ${reported.size} package(s) are used by vendor jars " +
            "but are in no vendor jar and not in the JDK (Java ${Runtime.version().feature()}): $summary. Add the missing jars " +
            "to the vendor folder, leave them out with vendor.dependencies.ignore if they are optional, or " +
            "add missingClasses to vendor.checks.off. --info lists the classes; module-dependencies.json has them under missingClasses."
    }

    fun checkLicenses(policy: LicensePolicy): Map<String, Any>? {
        if (!policy.active) return null
        val checked = inventory.filter { it.origin != GroupRule.VENDOR_PRIVATE }
        val violations = checked.filter { it.licenses.isNotEmpty() && !policy.accepts(it.licenses) }
        val unknown = checked.filter { it.licenses.isEmpty() }
        if (unknown.isNotEmpty() && policy.unknown != MISSING_OFF) {
            val message = "Vendor licence policy: ${unknown.size} jar(s) declare no licence in their pom or manifest: " +
                unknown.take(10).joinToString { it.moduleId } + (if (unknown.size > 10) ", ..." else "") +
                ". verifyVendorAgainstMaven reads the licences of the published pom.xml; mark the vendor's own jars vendor-private, " +
                "or add licenses to vendor.checks.off."
            problems.warnOrFail(
                policy.unknown == MISSING_FAIL, logger, "license-unknown", "Jars without a declared licence", message,
                "Run verifyVendorAgainstMaven, or mark the vendor's own jars vendor-private."
            )
        }
        if (violations.isNotEmpty()) {
            problems.fail(
                "license-rejected", "Jars with a licence the policy does not accept",
                "Vendor licence policy: ${violations.size} jar(s) have a licence that vendor.licenses.allow / vendor.licenses.deny " +
                    "do not accept:\n" + violations.joinToString("\n") { meta ->
                        "  ${meta.file.name} (${meta.groupId}:${meta.artifactId}:${meta.version}): " +
                            meta.licenses.joinToString { "$it [${LicensePolicy.normalize(it)}]" }
                    } + "\nShipping these jars would violate the configured policy. Replace them with approved versions " +
                    "and run ./gradlew resolveVendorModules. https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/troubleshooting.md#licence-denied"
            )
        }
        return linkedMapOf(
            "allow" to policy.allow,
            "deny" to policy.deny,
            "unknown" to unknown.map { it.moduleId }
        )
    }
}
