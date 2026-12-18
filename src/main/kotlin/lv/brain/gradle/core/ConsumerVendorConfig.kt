/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.initialization.Settings
import java.io.File

/**
 * The effective consumer configuration, available as `vendor.vendorConfig` in consumer projects.
 *
 * @property version `vendor.version`: the distribution version to use.
 * @property distributionUrl `vendor.url`: download URL, `{version}` is replaced with [version].
 * @property allowInsecureProtocol `vendor.allowHttp`: explicitly permits a plain `http://` URL.
 * @property localZipOverride `vendor.localZip`: a local distribution ZIP used instead of downloading.
 * @property localVendorDirOverride `vendor.localDir`: a local vendor folder used in place.
 * @property cacheMode `vendor.cacheMode`: `gradle` (`~/.gradle/caches/vendor-sdk`) or `project` (`.vendor/`).
 * @property authToken `vendor.authToken`: token for HTTP Basic authentication of the download.
 * @property clashCheck `vendor.clashCheck`: `auto`, `true` or `false`.
 * @property clashIgnore `vendor.clashIgnore`: `group:artifact` patterns the clash check skips.
 * @property gitExclude `vendor.gitExclude`: whether `vendor.local.properties` and `.vendor/` are kept out of Git.
 * @property sha256 `vendor.sha256`: the SHA-256 the distribution ZIP must have, checked before it is unpacked.
 * @property duplicateClasses `warn`, `fail` or `off` for classes that a vendor jar shares with
 *   another jar of the runtime classpath.
 * @property signingPublicKey `vendor.signing.publicKey`: the public key whose signature the distribution ZIP must carry.
 * @property name the name from `vendor.distributions`, or `null` for the default distribution.
 * @property ideFullJars `vendor.ideFullJars`: whether an IDE sync (IntelliJ IDEA, Android Studio) gets the original
 *   jars instead of the slim compile jars, so that tests run by the IDE do not load bodiless classes.
 */
data class ConsumerVendorConfig(
    val version: String,
    val distributionUrl: String?,
    val allowInsecureProtocol: Boolean,
    val localZipOverride: File?,
    val localVendorDirOverride: File?,
    val cacheMode: String,
    val authToken: String?,
    val clashCheck: String = "auto",
    val clashIgnore: List<String> = emptyList(),
    val gitExclude: Boolean = true,
    val sha256: String? = null,
    val duplicateClasses: String = "warn",
    val signingPublicKey: String? = null,
    val name: String? = null,
    val ideFullJars: Boolean = true,
    val verify: Boolean = VERIFY_DEFAULT,
    val catalog: String? = null,
    val alignVersions: Boolean = true,
    val alignmentMode: String = "vendor",
    val downgrade: String = "warn",
    val alignmentExclude: List<String> = emptyList()
) {
    /** The name used in messages: `default` for the unnamed distribution. */
    val displayName: String get() = name ?: "default"
    companion object {
        private const val VERIFY_DEFAULT = true
        private val RESERVED_NAMES = setOf(
            "default", "signing", "publish", "diff", "zip", "slimzip", "rule", "category", "local", "cache", "distributions"
        )
        private val NAME = Regex("[a-z][a-z0-9_-]*")

        /** The default distribution, or the first named one when only named distributions are configured. */
        fun load(settings: Settings): ConsumerVendorConfig = loadAll(settings).first()

        /**
         * Every distribution the build uses: the default one (`vendor.version`, `vendor.url`, ...) and each name of
         * `vendor.distributions` (`vendor.<name>.version`, `vendor.<name>.url`, ...).
         *
         * @param warn gets the warnings about unknown keys.
         */
        fun loadAll(settings: Settings, warn: (String) -> Unit = {}): List<ConsumerVendorConfig> = loadAll(settings, {}, warn)

        /** [loadAll], also handing [source] the property source, for `vendorConfig`. */
        internal fun loadAll(
            settings: Settings,
            source: (VendorPropertySource) -> Unit,
            warn: (String) -> Unit
        ): List<ConsumerVendorConfig> {
            VendorSample.check(settings, VendorSample.Role.CONSUMER)
            val src = VendorPropertySource(settings)
            source(src)
            val names = DependencyExcludes.parseList(src.get("vendor.distributions")).map { it.lowercase() }
            names.forEach { name ->
                require(NAME.matches(name) && name !in RESERVED_NAMES) {
                    "Invalid name '$name' in vendor.distributions. Use lower-case letters, digits, '-' and '_' " +
                        "(not ${RESERVED_NAMES.sorted().joinToString()})."
                }
            }
            require(names.size == names.distinct().size) { "vendor.distributions lists a name twice: ${names.joinToString()}" }
            src.checkKeys(KeySide.CONSUMER, names)

            val clashCheck = (src.get("vendor.clashCheck") ?: "auto").lowercase()
            require(clashCheck in setOf("auto", "true", "false")) {
                "Invalid vendor.clashCheck '$clashCheck'. Use auto, true or false."
            }
            fun option(key: String, default: String, vararg choices: String): String =
                (src.get(key)?.trim() ?: default).also {
                    require(it in choices) { "Invalid $key. Choose ${choices.joinToString()}." }
                }
            val shared = ConsumerVendorConfig(
                alignmentMode = option("vendor.alignment.mode", "vendor", "vendor", "prefer", "report", "off"),
                downgrade = option("vendor.alignment.downgrade", "warn", "warn", "fail", "allow"),
                alignmentExclude = src.get("vendor.alignment.exclude").orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() },
                version = "",
                distributionUrl = null,
                allowInsecureProtocol = false,
                localZipOverride = null,
                localVendorDirOverride = null,
                cacheMode = src.get("vendor.cacheMode", "VENDOR_CACHE_MODE") ?: "gradle",
                authToken = null,
                clashCheck = clashCheck,
                clashIgnore = src.get("vendor.clashIgnore")
                    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                gitExclude = src.gitExclude(),
                duplicateClasses = VendorKeys.checkLevel(VendorKeys.CHECK_DUPLICATE_CLASSES, src.strict(), src.checksOff(), "warn"),
                alignVersions = src.get("vendor.alignVersions")?.let {
                    requireNotNull(it.toBooleanStrictOrNull()) { "Invalid vendor.alignVersions '$it'. Use true or false." }
                } ?: true,
                ideFullJars = src.get("vendor.ideFullJars")?.let {
                    requireNotNull(it.trim().toBooleanStrictOrNull()) { "Invalid vendor.ideFullJars '$it'. Use true or false." }
                } ?: true
            )

            val result = ArrayList<ConsumerVendorConfig>()
            if (names.isEmpty() || src.get("vendor.version", "VENDOR_VERSION") != null) result += distribution(src, null, shared)
            names.forEach { result += distribution(src, it, shared) }
            src.warnings.forEach(warn)
            return result
        }

        private fun distribution(src: VendorPropertySource, name: String?, shared: ConsumerVendorConfig): ConsumerVendorConfig {
            fun key(k: String) = if (name == null) "vendor.$k" else "vendor.$name.$k"
            fun env(k: String) = if (name == null) "VENDOR_$k" else "VENDOR_${name.uppercase().replace('-', '_')}_$k"
            fun get(k: String, envKey: String? = null) = src.get(key(k), envKey?.let(::env))

            val version = get("version", "VERSION")
                ?: error("Missing required '${key("version")}' in vendor.properties, vendor.local.properties, or -P${key("version")}")
            val distributionUrl = get("url", "URL")
            val verify = get("verify")?.toBooleanStrictOrNull() ?: VERIFY_DEFAULT
            val allowInsecure = get("allowHttp") == "true" && get("allowInsecureProtocol") != "false"
            val publicKey = (get("signing.publicKey", "SIGNING_PUBLIC_KEY") ?: name?.let { src.get("vendor.signing.publicKey", "VENDOR_SIGNING_PUBLIC_KEY") })
                ?.let { VendorSignature.readKeyText(it, src::resolvePath) }
                ?.also { VendorSignature.publicKey(it) }
            return shared.copy(
                name = name,
                version = version,
                distributionUrl = distributionUrl,
                allowInsecureProtocol = allowInsecure,
                verify = verify,
                catalog = get("catalog")?.also {
                    require(it.matches(Regex("[a-z][a-zA-Z0-9]+")) && it != "vendor") {
                        "Invalid ${key("catalog")}. Choose an unused catalog name, for example ${key("catalog")}=vendorLibs."
                    }
                },
                localZipOverride = get("localZip", "LOCAL_ZIP")?.let { src.resolvePath(it) },
                localVendorDirOverride = get("localDir", "LOCAL_DIR")?.let { src.resolvePath(it) },
                authToken = get("authToken", "AUTH_TOKEN"),
                sha256 = get("sha256", "SHA256")?.trim()?.lowercase()?.also {
                    require(Regex("[0-9a-f]{64}").matches(it)) { "Invalid ${key("sha256")} '$it'. Use the 64 hex digits of the SHA-256." }
                },
                signingPublicKey = publicKey
            )
        }
    }
}
