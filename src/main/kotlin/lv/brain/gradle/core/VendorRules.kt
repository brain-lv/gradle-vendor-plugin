/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import java.io.Serializable

/**
 * A `vendor.rule.<n>` entry: jars whose file name matches [regex] get the group [group].
 *
 * @property regex matched against the jar file name; group 1 is the module name, group 2 the version.
 * @property group the group given to matching jars.
 * @property origin `open-source` for a public open-source library, `vendor-public` for vendor code that is published in a
 *   public repository, `vendor-private` for vendor code that is not, or `null` when not said.
 */
data class GroupRule @JvmOverloads constructor(
    val regex: Regex,
    val group: String,
    val origin: String? = null,
    /** Packages (`com.acme.engine`): the rule takes a jar with classes in one of them or below; [regex] is not used then. */
    val packages: List<String> = emptyList(),
    val license: String? = null
) : Serializable {
    /** The rule as written: the file name regex, or `package:<packages>`. */
    val pattern: String get() = if (packages.isEmpty()) regex.pattern else PACKAGE_PREFIX + packages.joinToString(",")

    /**
     * Whether the rule takes a jar.
     *
     * @param classes the internal names of the jar's classes (`com/acme/engine/Engine`), for a package rule.
     * @return the match of the file name regex, an empty result for a package rule, or `null` when it does not match.
     */
    fun match(fileName: String, classes: Collection<String>): MatchResult? {
        if (packages.isEmpty()) return regex.matchEntire(fileName)
        val prefixes = packages.map { it.replace('.', '/') + "/" }
        return if (classes.any { cls -> prefixes.any { cls.startsWith(it) } }) NO_GROUPS.matchEntire("") else null
    }

    companion object {
        /** Starts a rule that matches a jar by the packages of its classes instead of its file name. */
        const val PACKAGE_PREFIX = "package:"
        private val NEVER = Regex("(?!)")
        private val NO_GROUPS = Regex("")
        private val PACKAGE = Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*")

        /** A public open-source library. */
        const val OPEN_SOURCE = "open-source"

        /** Vendor code that the vendor also publishes in a public repository. */
        const val VENDOR_PUBLIC = "vendor-public"

        /** Vendor code that is not published anywhere. */
        const val VENDOR_PRIVATE = "vendor-private"

        /** The allowed values of [origin]. */
        val ORIGINS = setOf(OPEN_SOURCE, VENDOR_PUBLIC, VENDOR_PRIVATE)

        /** Short forms accepted for [origin]. */
        val ORIGIN_ALIASES = mapOf("oss" to OPEN_SOURCE, "vendor" to VENDOR_PRIVATE)

        /** The origins whose jars can be found in a public Maven repository. */
        val PUBLISHED_ORIGINS = setOf(OPEN_SOURCE, VENDOR_PUBLIC)

        /**
         * Reads `<regex> -> <group> [open-source|vendor-public|vendor-private]`, or
         * `package:<package>[,<package>...] -> <group> [...]` for a rule on the packages of a jar's classes.
         */
        fun parse(key: String, raw: String): GroupRule {
            val parts = raw.split("->", limit = 2).map { it.trim() }
            require(parts.size == 2 && parts[1].isNotEmpty()) {
                "Invalid rule '$key=$raw'. Expected format: <regex> -> <group> [open-source|vendor-public|vendor-private], " +
                    "or package:<package>[,<package>...] -> <group> [...]"
            }
            val target = parts[1].split(Regex("\\s+")).toMutableList()
            val license = if (target.size > 1 && target.last().startsWith("license=")) target.removeAt(target.lastIndex).substringAfter('=') else null
            val origin = target.getOrNull(1)?.lowercase()?.let { ORIGIN_ALIASES[it] ?: it }
            require(target.size <= 2 && (origin == null || origin in ORIGINS) &&
                (license == null || license.matches(Regex("[A-Za-z0-9][A-Za-z0-9.+_-]*")))
            ) {
                "Invalid rule '$key=$raw': after the group use optional open-source, vendor-public or vendor-private " +
                    "and an optional licence identifier, for example license=LicenseRef-Proprietary."
            }
            if (parts[0].startsWith(PACKAGE_PREFIX)) {
                val packages = parts[0].removePrefix(PACKAGE_PREFIX).split(',').map { it.trim().removeSuffix(".*").removeSuffix(".") }
                    .filter { it.isNotEmpty() }
                require(packages.isNotEmpty() && packages.all { PACKAGE.matches(it) }) {
                    "Invalid rule '$key=$raw': after package: give one or more package names, comma separated (package:com.acme.engine -> com.acme)."
                }
                return GroupRule(NEVER, target[0], origin, packages, license)
            }
            return GroupRule(Regex(parts[0]), target[0], origin, license = license)
        }
    }
}

/**
 * The include patterns of one category, from `category("<name>") { include(...) }` or `vendor.category.<name>`.
 *
 * @property category the category name.
 * @property patterns Ant-style patterns relative to the vendor directory.
 */
data class CategoryRule(
    val category: String,
    val patterns: List<String>
) : Serializable {
    @Transient
    private var compiled: Pair<String?, List<Regex>>? = null

    /**
     * Whether this category takes every jar (`**`): it is matched only after every other category, so a catch-all such
     * as `vendor.category.misc=**` collects what the others leave.
     */
    val catchAll: Boolean get() = patterns.isNotEmpty() && patterns.all { isCatchAll(it) }

    companion object {
        private val CATCH_ALL = setOf("**", "**/*", "**/*.jar", "*", "*.jar")

        internal fun isCatchAll(pattern: String): Boolean = pattern.trim().replace('\\', '/').trimStart('/') in CATCH_ALL
    }

    /**
     * Whether a jar belongs to this category.
     *
     * @param relativeUnixPath the jar path relative to the vendor directory, with `/` separators.
     * @param vendorDirName the name of the vendor directory; a pattern may start with it.
     */
    fun matches(relativeUnixPath: String, vendorDirName: String? = null): Boolean {
        val path = relativeUnixPath.replace('\\', '/').trimStart('/')
        return regexes(vendorDirName).any { it.matches(path) }
    }

    private fun regexes(vendorDirName: String?): List<Regex> {
        compiled?.let { (name, regexes) -> if (name == vendorDirName) return regexes }
        val fresh = patterns.flatMap { PathPatterns.compile(it, vendorDirName) }
        compiled = vendorDirName to fresh
        return fresh
    }
}
