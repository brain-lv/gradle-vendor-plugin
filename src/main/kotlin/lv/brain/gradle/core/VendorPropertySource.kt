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
 * Reads `vendor.*` keys, first match wins: a typed property of the settings block ([overrides]), `-P`, `-D`, the
 * environment variable, the `property(...)` entries of the settings block ([extra]), `vendor.local.properties`,
 * `vendor.properties`.
 *
 * Warnings about unknown keys are collected in [warnings].
 */
internal class VendorPropertySource(
    private val settings: Settings,
    extra: Map<String, String> = emptyMap(),
    private val overrides: Map<String, String> = emptyMap()
) {
    val rootDir: File = settings.rootDir
    private val fileProps = linkedMapOf<String, String>()
    private val fileSources = hashMapOf<String, String>()
    private val lookups = linkedMapOf<String, VendorSetting>()

    /** Warnings about the keys, without repeats. */
    val warnings = linkedSetOf<String>()

    /** Every key read so far, with the value and the source that won, in the order they were first read. */
    val settingsRead: Collection<VendorSetting> get() = lookups.values

    /** The keys of the files and of `property(...)` that were never read. */
    val unreadFileKeys: List<String> get() = fileProps.keys.filter { it !in lookups }

    init {
        loadRawProperties(File(rootDir, "vendor.properties"), fileProps, SOURCE_PROPERTIES)
        loadRawProperties(File(rootDir, "vendor.local.properties"), fileProps, SOURCE_LOCAL_PROPERTIES)
        extra.forEach { (key, value) ->
            fileProps[key.trim()] = value.trim()
            fileSources[key.trim()] = SOURCE_PROPERTY_CALL
        }
        get("vendor.defaultsFile")?.let { path ->
            val file = resolvePath(path)
            require(file.isFile) { "Missing vendor.defaultsFile: $file. Supply a local file or remove the setting." }
            val defaults = linkedMapOf<String, String>()
            val sources = fileSources.toMap()
            loadRawProperties(file, defaults, "shared defaults ($path)")
            fileSources.putAll(sources)
            defaults.forEach { (key, value) ->
                require(key != "vendor.defaultsFile" && !VendorConfigReport.isSecret(key)) {
                    "Remove $key from $file. Shared defaults cannot include secrets or another defaults file."
                }
                fileProps.putIfAbsent(key, value)
            }
        }
    }

    fun get(key: String, envKey: String? = null): String? = resolve(key, envKey).also { lookups[key] = it }.value

    private fun resolve(key: String, envKey: String?): VendorSetting {
        overrides[key]?.let { return VendorSetting(key, it.trim(), SOURCE_SETTINGS_BLOCK) }
        val providers = settings.providers
        val gradleProp = providers.gradleProperty(key).orNull
        if (!gradleProp.isNullOrBlank()) return VendorSetting(key, gradleProp.trim(), SOURCE_GRADLE_PROPERTY)

        val sysProp = providers.systemProperty(key).orNull
        if (!sysProp.isNullOrBlank()) return VendorSetting(key, sysProp.trim(), SOURCE_SYSTEM_PROPERTY)

        if (envKey != null) {
            val envVal = providers.environmentVariable(envKey).orNull
            if (!envVal.isNullOrBlank()) return VendorSetting(key, envVal.trim(), "environment variable $envKey")
        }

        val fileValue = fileProps[key]?.trim()?.takeIf { it.isNotEmpty() }
        return VendorSetting(key, fileValue, fileValue?.let { fileSources[key] })
    }

    fun requireVersion(): String =
        get("vendor.version", "VENDOR_VERSION")
            ?: error("Missing required 'vendor.version' in vendor.properties, vendor.local.properties, or -Pvendor.version")

    fun gitExclude(): Boolean = VendorKeys.parseBoolean(get("vendor.gitExclude", "VENDOR_GIT_EXCLUDE"), "vendor.gitExclude", true)

    fun strict(): Boolean = VendorKeys.parseBoolean(get(VendorKeys.STRICT, "VENDOR_STRICT"), VendorKeys.STRICT, false)

    fun checksOff(): List<String> = VendorKeys.parseChecksOff(get(VendorKeys.CHECKS_OFF, "VENDOR_CHECKS_OFF"))

    fun resolvePath(rawPath: String): File {
        val f = File(rawPath)
        return if (f.isAbsolute) f else File(rootDir, rawPath).canonicalFile
    }

    /** The keys of the files and of the settings block. */
    fun allFilePropertyKeys(): Set<String> = fileProps.keys + overrides.keys

    fun rawFileProperty(key: String): String? {
        val value = (overrides[key] ?: fileProps[key])?.trim()
        val source = if (key in overrides) SOURCE_SETTINGS_BLOCK else fileSources[key]
        lookups[key] = VendorSetting(key, value?.takeIf { it.isNotEmpty() }, source, fileOnly = true)
        return value
    }

    /** Checks the keys of the files and the settings block against [VendorKeys]; adds the warnings to [warnings]. */
    fun checkKeys(side: KeySide, distributionNames: Collection<String> = emptyList()) {
        warnings += VendorKeys.check(fileProps.keys, side, distributionNames)
    }

    private fun loadRawProperties(file: File, target: MutableMap<String, String>, source: String) {
        if (!file.exists()) return
        file.readLines(Charsets.UTF_8).forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) return@forEach
            val sepIdx = line.indexOfFirst { it == '=' || it == ':' }
            if (sepIdx > 0) {
                val key = line.substring(0, sepIdx).trim()
                val value = line.substring(sepIdx + 1).trim()
                target[key] = value
                fileSources[key] = source
            }
        }
    }

    internal companion object {
        const val SOURCE_SETTINGS_BLOCK = "settings block"
        const val SOURCE_GRADLE_PROPERTY = "Gradle property (-P or gradle.properties)"
        const val SOURCE_SYSTEM_PROPERTY = "system property (-D)"
        const val SOURCE_PROPERTY_CALL = "property() in the settings block"
        const val SOURCE_LOCAL_PROPERTIES = "vendor.local.properties"
        const val SOURCE_PROPERTIES = "vendor.properties"

        /** The sources from the highest precedence to the lowest, as `vendorConfig` explains them. */
        val PRECEDENCE = listOf(
            SOURCE_SETTINGS_BLOCK, "-P or gradle.properties", "-D", "environment variable", "property()",
            SOURCE_LOCAL_PROPERTIES, SOURCE_PROPERTIES, "shared defaults"
        )
    }
}

/** A key as the plugin read it: its [value] (`null` when not set) and the [source] the value came from. */
internal data class VendorSetting(val key: String, val value: String?, val source: String?, val fileOnly: Boolean = false)
