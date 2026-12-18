/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import java.io.File
import lv.brain.gradle.core.GroupRule
import org.gradle.api.logging.Logger
import org.w3c.dom.Element

internal const val ORIGIN_UNKNOWN = "unknown"

internal data class JarMetadata(
    val moduleId: String,
    val groupId: String,
    val artifactId: String,
    val version: String,
    val file: File,
    val mavenCoord: String?,
    val hasEmbeddedPom: Boolean,
    val definedClasses: Set<String>,
    val categories: List<String> = emptyList(),
    val pom: Element? = null,
    val pluginIds: List<String> = emptyList(),
    val identity: String = VendorJarScanner.IDENTITY_FILE_NAME,
    val contentKey: String = "",
    val licenses: List<String> = emptyList(),
    val moduleName: String? = null,
    val moduleKind: String = "none",
    val mavenExcluded: Boolean = false,
    val origin: String = ORIGIN_UNKNOWN,
    val duplicateNotes: List<String> = emptyList()
) {
    val isOpenSource: Boolean
        get() = origin == GroupRule.OPEN_SOURCE ||
            (origin == ORIGIN_UNKNOWN && identity in VendorJarScanner.PUBLISHED_IDENTITIES)
}

internal object VendorInventory {
    fun build(
        selection: JarSelection,
        defaultGroup: String,
        defaultVersion: String,
        groupRules: List<GroupRule>,
        logger: Logger,
        identities: Map<String, FoundIdentity> = emptyMap(),
        exclusions: RecognitionEngine.MavenExclusions = RecognitionEngine.MavenExclusions(""), strictDuplicates: Boolean = false
    ): List<JarMetadata> {
        class Candidate(val jar: SelectedJar, val facts: JarFacts, val coords: JarCoordinates, val identity: String, val rule: GroupRule?)

        val identified = selection.jars.parallelStream().map { jar ->
            val facts = VendorJarScanner.readFacts(jar.file)
            val rule = VendorJarScanner.matchingRule(jar.file, groupRules, facts.definedClasses)?.first
            val locallyNamed = rule != null || facts.pomProperties != null || facts.pomXmls.size == 1
            val found = if (identities.isEmpty() || locallyNamed || exclusions.blocksSearch(jar.file, facts)) null
                else identities[JarIdentities.sha1(jar.file)]
            val (coords, identity) = VendorJarScanner.identify(jar.file, facts, jar.category, defaultGroup, defaultVersion, groupRules, found)
            Candidate(jar, facts, coords, identity, rule)
        }.toList()
        val byModule = identified.groupBy { "${it.coords.group}:${it.coords.name}:${it.coords.version}" }

        val notes = mutableMapOf<String, MutableList<String>>()
        for ((gav, duplicates) in byModule) {
            if (duplicates.size < 2) continue
            val first = duplicates.first()
            for (other in duplicates.drop(1)) {
                if (VendorJarScanner.sameContent(first.jar.file, other.jar.file)) continue
                if (MavenArtifactComparison.equivalent(first.jar.file, other.jar.file)) {
                    notes.getOrPut(gav) { mutableListOf() }.add("Equivalent repackaging: ${other.jar.relativePath}")
                    logger.info("Vendor: equivalent repackaging of {} in {}", gav, other.jar.relativePath)
                    continue
                }
                fun describe(item: Candidate) = item.jar.relativePath + " (" + item.jar.category + ", SHA-256 " +
                    lv.brain.gradle.core.ZipExtractor.sha256(item.jar.file) + ")"
                val conflict = "Vendor: $gav is found as different files. Using " + describe(first) +
                    " for all categories, ignoring " + describe(other) +
                    ". This may substitute different code. Correct the delivery or assign distinct identities with vendor.rule.<n>."
                if (strictDuplicates) throw org.gradle.api.GradleException(conflict)
                notes.getOrPut(gav) { mutableListOf() }.add(conflict)
                logger.warn(conflict)
            }
        }

        val usedModuleIds = mutableSetOf<String>()
        return byModule.map { (gav, duplicates) ->
            val first = duplicates.first()
            var candidateId = first.coords.name
            var suffix = 2
            while (!usedModuleIds.add(candidateId)) {
                candidateId = "${first.coords.name}-$suffix"
                suffix++
            }
            val pom = first.facts.pomProperties
            JarMetadata(
                moduleId = candidateId,
                groupId = first.coords.group,
                artifactId = first.coords.name,
                version = first.coords.version,
                file = first.jar.file,
                mavenCoord = pom?.let { "${it.first}:${it.second}" },
                hasEmbeddedPom = first.facts.singlePom != null,
                definedClasses = first.facts.definedClasses,
                categories = duplicates.map { it.jar.category }.distinct(),
                pom = first.facts.singlePom,
                pluginIds = first.facts.pluginIds,
                identity = first.identity,
                duplicateNotes = notes[gav].orEmpty(),
                contentKey = first.facts.contentKey,
                licenses = first.facts.licenses.ifEmpty { listOfNotNull(first.rule?.license) },
                moduleName = first.facts.explicitModuleName ?: first.facts.automaticModuleName,
                moduleKind = when {
                    first.facts.explicitModuleName != null -> "explicit"
                    first.facts.automaticModuleName != null -> "automatic"
                    else -> "none"
                },
                mavenExcluded = duplicates.any {
                    exclusions.matches(it.jar.file, it.coords) || exclusions.excludesLicense(it.facts, it.rule)
                },
                origin = when {
                    duplicates.any { it.rule?.origin == GroupRule.VENDOR_PRIVATE } -> GroupRule.VENDOR_PRIVATE
                    first.identity == VendorJarScanner.IDENTITY_RULE -> first.rule?.origin ?: ORIGIN_UNKNOWN
                    else -> ORIGIN_UNKNOWN
                }
            )
        }
    }
}
