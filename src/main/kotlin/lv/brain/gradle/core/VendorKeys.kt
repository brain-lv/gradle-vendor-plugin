/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

/** Which plugin reads a key. */
internal enum class KeySide { DISTRIBUTOR, CONSUMER, BOTH }

/**
 * One `vendor.*` key.
 *
 * @property name the key, or for a key with a variable part (`vendor.rule.<n>`) its fixed prefix (`vendor.rule.`).
 * @property placeholder the variable part as the docs write it (`<n>`), or `null` for a fixed key.
 * @property replacedBy for a deprecated key: what to write instead, shown in the warning.
 * @property secret read only from `-P` and the environment, never from a file.
 */
internal data class VendorKey(
    val name: String,
    val side: KeySide,
    val placeholder: String? = null,
    val replacedBy: String? = null,
    val secret: Boolean = false
) {
    val dynamic: Boolean get() = placeholder != null
    val deprecated: Boolean get() = replacedBy != null

    /** The key as the docs write it: `vendor.rule.<n>`. */
    val docName: String get() = if (placeholder != null) name + placeholder else name

    fun matches(key: String): Boolean = if (dynamic) key.startsWith(name) && key.length > name.length else key == name

    fun usableOn(side: KeySide): Boolean = this.side == KeySide.BOTH || side == KeySide.BOTH || this.side == side
}

/**
 * Every `vendor.*` key the plugins know: the one list behind the property parsing, the unknown-key warning, the
 * deprecation warnings and the check that a key is used by the plugin it belongs to.
 */
internal object VendorKeys {
    private val D = KeySide.DISTRIBUTOR
    private val C = KeySide.CONSUMER
    private val B = KeySide.BOTH

    const val STRICT = "vendor.strict"
    const val CHECKS_OFF = "vendor.checks.off"

    /** The check names `vendor.checks.off` takes. */
    const val CHECK_MISSING_CLASSES = "missingClasses"
    const val CHECK_JPMS = "jpms"
    const val CHECK_LICENSES = "licenses"
    const val CHECK_POM = "pom"
    const val CHECK_MAVEN = "maven"
    const val CHECK_DUPLICATE_CLASSES = "duplicateClasses"
    val CHECKS = listOf(CHECK_MISSING_CLASSES, CHECK_JPMS, CHECK_LICENSES, CHECK_POM, CHECK_MAVEN, CHECK_DUPLICATE_CLASSES)

    private const val CHECKS_INSTEAD = "vendor.strict / vendor.checks.off"

    val ALL: List<VendorKey> = listOf(
        // both plugins
        VendorKey("vendor.version", B),
        VendorKey("vendor.defaultGroup", B),
        VendorKey("vendor.gitExclude", B),
        VendorKey(STRICT, B),
        VendorKey(CHECKS_OFF, B),
        VendorKey("vendor.sample", B),

        // distributor: basic
        VendorKey("vendor.dir", D),
        VendorKey("vendor.category.", D, placeholder = "<name>"),
        VendorKey("vendor.rule.", D, placeholder = "<n>"),
        VendorKey("vendor.compilePackages", D),
        VendorKey("vendor.identify", D),
        // distributor: advanced
        VendorKey("vendor.identify.username", D),
        VendorKey("vendor.identify.password", D, secret = true),
        VendorKey("vendor.compileVisibility", D),
        VendorKey("vendor.slimJars", D),
        VendorKey("vendor.jvmVersion", D),
        VendorKey("vendor.jvmVersion.", D, placeholder = "<module>"),
        VendorKey("vendor.dependencies.ignore", D),
        VendorKey("vendor.dependencies.add", D),
        VendorKey("vendor.dependencies.remove", D),
        VendorKey("vendor.pomCheck", D),
        VendorKey("vendor.missingClasses.scope", D),
        VendorKey("vendor.exclude", D),
        VendorKey("vendor.zip", D),
        VendorKey("vendor.zip.include", D),
        VendorKey("vendor.zip.slimInclude", D),
        VendorKey("vendor.patcher", D),
        VendorKey("vendor.patchesDir", D),
        VendorKey("vendor.signing.key", D),
        VendorKey("vendor.publish.url", D),
        VendorKey("vendor.publish.username", D),
        VendorKey("vendor.publish.password", D, secret = true),
        VendorKey("vendor.diff.baseline", D),
        VendorKey("vendor.mavenCheck.url", D),
        VendorKey("vendor.licenses.allow", D),
        VendorKey("vendor.licenses.deny", D),
        VendorKey("vendor.http.proxy", D),
        VendorKey("vendor.http.proxyUser", D),
        VendorKey("vendor.http.proxyPassword", D, secret = true),
        VendorKey("vendor.http.trustCerts", D),
        VendorKey("vendor.http.trustStorePassword", D, secret = true),
        // distributor: deprecated
        VendorKey("vendor.defaultCategory", D, replacedBy = "a catch-all category, vendor.category.<name>=**"),
        VendorKey("vendor.dependencyExcludeClasses", D, replacedBy = "vendor.dependencies.ignore"),
        VendorKey("vendor.dependencyExcludeJars", D, replacedBy = "vendor.dependencies.ignore"),
        VendorKey("vendor.dependencyAdd", D, replacedBy = "vendor.dependencies.add"),
        VendorKey("vendor.dependencyRemove", D, replacedBy = "vendor.dependencies.remove"),
        VendorKey("vendor.scanExcludes", D, replacedBy = "vendor.exclude"),
        VendorKey("vendor.zip.exclude", D, replacedBy = "vendor.exclude"),
        VendorKey("vendor.slimZip", D, replacedBy = "vendor.zip=both"),
        VendorKey("vendor.slimZip.include", D, replacedBy = "vendor.zip.slimInclude"),
        VendorKey("vendor.slimZip.exclude", D, replacedBy = "vendor.exclude"),
        VendorKey("vendor.missingClasses", D, replacedBy = CHECKS_INSTEAD),
        VendorKey("vendor.jpmsCheck", D, replacedBy = CHECKS_INSTEAD),
        VendorKey("vendor.licenses.unknown", D, replacedBy = CHECKS_INSTEAD),
        VendorKey("vendor.mavenCheck.failOn", D, replacedBy = CHECKS_INSTEAD),

        // consumer
        VendorKey("vendor.url", C),
        VendorKey("vendor.distributions", C),
        VendorKey("vendor.sha256", C),
        VendorKey("vendor.signing.publicKey", C),
        VendorKey("vendor.localZip", C),
        VendorKey("vendor.localDir", C),
        VendorKey("vendor.cacheMode", C),
        VendorKey("vendor.authToken", C),
        VendorKey("vendor.allowInsecureProtocol", C),
        VendorKey("vendor.clashCheck", C),
        VendorKey("vendor.clashIgnore", C),
        // consumer: deprecated
        VendorKey("vendor.cache", C, replacedBy = "vendor.cacheMode"),
        VendorKey("vendor.duplicateClasses", C, replacedBy = CHECKS_INSTEAD)
    )

    /** The keys a named consumer distribution takes as `vendor.<name>.<key>`. */
    val DISTRIBUTION_KEYS = listOf(
        "version", "url", "defaultGroup", "sha256", "signing.publicKey", "localZip", "localDir", "authToken", "allowInsecureProtocol"
    )

    /** The key that [key] is, or `null` when no plugin knows it. Fixed keys win over prefixes. */
    fun find(key: String): VendorKey? = ALL.firstOrNull { !it.dynamic && it.matches(key) } ?: ALL.firstOrNull { it.matches(key) }

    /**
     * Checks the keys a file (or the settings block) sets.
     *
     * @param keys the keys found.
     * @param side the plugin that reads them.
     * @param distributionNames the names of `vendor.distributions` (consumer), whose `vendor.<name>.<key>` entries are valid.
     * @return the warnings: unknown keys (with the closest known key) and deprecated keys (with what replaces them).
     * @throws IllegalArgumentException when a key belongs to the other plugin only.
     */
    fun check(keys: Collection<String>, side: KeySide, distributionNames: Collection<String> = emptyList()): List<String> {
        val wrongSide = ArrayList<String>()
        val warnings = ArrayList<String>()
        for (key in keys.distinct().sorted()) {
            if (!key.startsWith("vendor.")) continue
            if (side == C && isDistributionKey(key, distributionNames)) continue
            val known = find(key)
            when {
                known == null -> warnings += unknown(key, side, distributionNames)
                !known.usableOn(side) -> wrongSide += key
                known.secret -> warnings += "$key is a password and is not read from a file: pass it with -P$key or the " +
                    "environment variable ${envName(key)}."
                known.deprecated -> warnings += deprecation(key, known)
            }
        }
        require(wrongSide.isEmpty()) {
            val role = if (side == C) "consumer" else "distributor"
            val other = if (side == C) "lv.brain.vendor-distributor" else "lv.brain.vendor-consumer"
            "Invalid properties for $role in vendor.properties: ${wrongSide.joinToString(", ")}. They are settings of the $other plugin."
        }
        return warnings
    }

    fun deprecation(key: String, known: VendorKey = find(key)!!): String =
        "$key is deprecated and will be removed in a later version; use ${known.replacedBy} instead."

    /** The environment variable of a key: `vendor.http.proxyPassword` is `VENDOR_HTTP_PROXY_PASSWORD`. */
    fun envName(key: String): String = key.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase().replace('.', '_')

    private fun isDistributionKey(key: String, names: Collection<String>): Boolean = names.any { name ->
        val prefix = "vendor.$name."
        key.startsWith(prefix) && key.removePrefix(prefix) in DISTRIBUTION_KEYS
    }

    private fun unknown(key: String, side: KeySide, distributionNames: Collection<String>): String {
        val hint = suggestion(key, side, distributionNames)?.let { ", did you mean $it?" } ?: "."
        return "Unknown key $key in vendor.properties$hint It is ignored."
    }

    /** The known key closest to [key], when it is close enough to be a typo. */
    fun suggestion(key: String, side: KeySide, distributionNames: Collection<String> = emptyList()): String? {
        val candidates = ALL.filter { it.usableOn(side) && it.name != "vendor.sample" }.map { known ->
            if (!known.dynamic) known.name
            else {
                val segments = known.name.count { it == '.' }
                val rest = key.split('.').drop(segments).joinToString(".")
                if (rest.isEmpty()) known.docName else known.name + rest
            }
        } + distributionNames.flatMap { name -> DISTRIBUTION_KEYS.map { "vendor.$name.$it" } }
        val best = candidates.distinct().map { it to distance(key.lowercase(), it.lowercase()) }.minByOrNull { it.second } ?: return null
        val limit = maxOf(2, key.length / 5)
        return best.first.takeIf { best.second <= limit && it != key }
    }

    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }

    /**
     * The level of one check: what the deprecated key [oldKey] says when it is set, else `off` when [checksOff] names
     * it, else `fail` under [strict], else [default].
     */
    fun checkLevel(name: String, strict: Boolean, checksOff: Collection<String>, old: String?, default: String): String = when {
        old != null -> old
        checksOff.any { it.equals(name, ignoreCase = true) } -> "off"
        strict -> "fail"
        else -> default
    }

    /** Reads `vendor.checks.off`: check names, comma separated. */
    fun parseChecksOff(raw: String?, key: String = CHECKS_OFF): List<String> =
        DependencyExcludes.parseList(raw).map { value ->
            CHECKS.firstOrNull { it.equals(value, ignoreCase = true) }
                ?: throw IllegalArgumentException("Invalid $key '$value'. Use ${CHECKS.joinToString()}.")
        }.distinct()

    /** Reads a `true`/`false` key. */
    fun parseBoolean(raw: String?, key: String, default: Boolean): Boolean {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return default
        return value.lowercase().toBooleanStrictOrNull() ?: throw IllegalArgumentException("Invalid $key '$raw'. Use true or false.")
    }
}
