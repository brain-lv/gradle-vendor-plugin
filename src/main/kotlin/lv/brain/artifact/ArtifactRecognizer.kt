/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.artifact

import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.distributor.FoundIdentity
import lv.brain.gradle.distributor.JarCoordinates
import lv.brain.gradle.distributor.RepositoryLookup
import lv.brain.gradle.distributor.RecognitionEngine
import java.io.File
import java.io.IOException
import java.util.Properties

/** Unknown group and version are null unless the caller supplied defaults. */
@JvmRecord
data class ArtifactCoordinates(val group: String?, val artifact: String, val version: String?)

/** A classifier is a filename hint and does not change the distributor's module identity. */
@JvmRecord
data class ArtifactDetails(val coordinates: ArtifactCoordinates, val classifier: String?, val source: String, val confidence: String)

/** Local recognition by default. Explicit settings enable repository searches. */
object ArtifactRecognizer {
    /** Rules use the distributor's vendor.rule syntax, in order, without the property key. */
    @JvmStatic
    @JvmOverloads
    @Throws(IOException::class)
    fun identify(
        jar: File,
        defaultGroup: String? = null,
        defaultVersion: String? = null,
        rules: List<String> = emptyList()
    ): ArtifactCoordinates {
        return ConfiguredRecognizer(defaultGroup, defaultVersion, rules, lookup = null).identify(jar)
    }

    /** Separate well-known classifiers while preserving ambiguous release qualifiers. */
    @JvmStatic
    @Throws(IOException::class)
    fun inspect(jar: File): ArtifactDetails = ConfiguredRecognizer(null, null, emptyList(), lookup = null).inspect(jar)

    /** Snapshot these properties once and reuse the recognizer across files. */
    @JvmStatic
    fun configured(settings: Properties): ConfiguredRecognizer = RepositorySettings.create(settings)

    @JvmStatic
    @Throws(IOException::class)
    fun configured(settings: File): ConfiguredRecognizer =
        configured(Properties().apply { settings.reader().use { load(it) } })

    /** Supply a private index or another repository protocol. */
    @JvmStatic
    fun withLookup(lookup: ArtifactLookup): ConfiguredRecognizer =
        ConfiguredRecognizer(null, null, emptyList()) { jar ->
            lookup.find(RepositoryLookup.sha1(jar), jar.name)?.let { result ->
                FoundIdentity(
                    JarCoordinates(requireNotNull(result.group), result.artifact, requireNotNull(result.version)),
                    FoundIdentity.SHA1
                )
            }
        }

    /** Prints group:artifact:version with empty fields for unknown values. */
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 1 || (args.size == 3 && args[0] == "--settings")) {
            "Usage: java -jar artifact-recognizer.jar [--settings recognizer.properties] <file.jar>"
        }
        val jar = File(args.last())
        val result = if (args.size == 1) identify(jar) else configured(File(args[1])).identify(jar)
        println("${result.group.orEmpty()}:${result.artifact}:${result.version.orEmpty()}")
    }
}

/** Return complete coordinates on a match, or null to continue with the local fallback. */
fun interface ArtifactLookup {
    @Throws(IOException::class)
    fun find(sha1: String, fileName: String): ArtifactCoordinates?
}

class ConfiguredRecognizer internal constructor(
    private val defaultGroup: String?,
    private val defaultVersion: String?,
    rules: List<String>,
    private val exclusions: RecognitionEngine.MavenExclusions = RecognitionEngine.MavenExclusions(""),
    private val lookup: ((File) -> FoundIdentity?)?
) {
    private val parsed = rules.mapIndexed { index, rule -> GroupRule.parse("rule.${index + 1}", rule) }

    @Throws(IOException::class)
    fun identify(jar: File): ArtifactCoordinates = inspect(jar).coordinates

    @Throws(IOException::class)
    fun inspect(jar: File): ArtifactDetails {
        val facts = RecognitionEngine.readFacts(jar)
        val (coordinates, source) = RecognitionEngine.identify(
            jar, facts, null, defaultGroup.orEmpty(), defaultVersion.orEmpty(), parsed,
            lookup = { if (exclusions.blocksSearch(jar, facts)) null else lookup?.invoke(jar) }
        )
        val classifier = listOf("sources", "javadoc", "tests").firstOrNull {
            jar.nameWithoutExtension == "${coordinates.name}-${coordinates.version}-$it" ||
                (source == "file-name" && coordinates.version.endsWith("-$it"))
        }
        val version = if (source == "file-name" && classifier != null) coordinates.version.removeSuffix("-$classifier") else coordinates.version
        val id = ArtifactCoordinates(coordinates.group.takeIf { it.isNotBlank() }, coordinates.name, version.takeIf { it.isNotBlank() })
        return ArtifactDetails(id, classifier, source, RecognitionEngine.confidence(source))
    }
}
