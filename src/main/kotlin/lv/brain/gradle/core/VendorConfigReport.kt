/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.DefaultTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.options.Option
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/** The text of the `vendorConfig` task: every key the plugin read, its value and the source that won. */
internal object VendorConfigReport {
    const val TASK_NAME = "vendorConfig"
    private const val MASK = "****"

    /**
     * @param plugin the plugin id, for the heading.
     * @param src the source the configuration was loaded from.
     * @param notes further lines about settings that are not keys, such as rules of the settings block.
     */
    fun lines(plugin: String, src: VendorPropertySource, notes: List<String> = emptyList()): List<String> {
        val read = src.settingsRead.sortedBy { it.key }
        val set = read.filter { it.value != null }
        val unset = read.filter { it.value == null }.map { it.key }
        val width = set.maxOfOrNull { it.key.length } ?: 0
        // A plain ArrayList: the configuration cache of Gradle 8 cannot read back the list buildList returns.
        return ArrayList<String>().apply {
            add("Vendor configuration of $plugin in ${src.rootDir}")
            add("Highest first: ${VendorPropertySource.PRECEDENCE.joinToString(" > ")}")
            add("")
            if (set.isEmpty()) add("No vendor.* key is set.")
            set.forEach { add("  ${it.key.padEnd(width)} = ${display(it)}   [${it.source}]") }
            if (notes.isNotEmpty()) {
                add("")
                notes.forEach { add("  $it") }
            }
            if (unset.isNotEmpty()) {
                add("")
                add("Not set, so their defaults apply:")
                unset.forEach { add("  $it") }
            }
            val unread = src.unreadFileKeys.sorted()
            if (unread.isNotEmpty()) {
                add("")
                add("Set, but not read by $plugin (see the warnings about unknown keys):")
                unread.forEach { add("  $it") }
            }
            add("")
            add("All keys and their defaults: https://brain-lv.github.io/gradle-vendor-plugin/reference.html")
        }
    }

    /** Only masked text crosses the settings/project boundary. */
    fun explanations(src: VendorPropertySource): Map<String, String> = src.settingsRead.associate { setting ->
        val key = setting.key
        val current = if (setting.value == null) "$key is unset. The plugin applies its default or fallback."
            else "$key = ${display(setting)}   [${setting.source}]"
        val hint = when {
            setting.source == VendorPropertySource.SOURCE_SETTINGS_BLOCK ->
                "Change the typed setting in settings.gradle(.kts). It takes precedence over -P and local files."
            isSecret(key) || display(setting) == MASK ->
                "Keep credentials out of commands and committed files. Use a private configuration source."
            setting.fileOnly && setting.source == VendorPropertySource.SOURCE_PROPERTY_CALL ->
                "Edit property() in settings.gradle(.kts). This rule is read from settings and files only."
            setting.fileOnly -> "Override this entry in vendor.local.properties with $key=<value>."
            else -> {
                val example = when (key) {
                    "vendor.strict", "vendor.slimJars" -> "true"
                    "vendor.alignment.mode" -> "report"
                    "vendor.zip" -> "both"
                    "vendor.cacheMode" -> "project"
                    else -> "<value>"
                }
                val local = if (setting.source == null || setting.source == VendorPropertySource.SOURCE_PROPERTIES ||
                    setting.source == VendorPropertySource.SOURCE_LOCAL_PROPERTIES || setting.source.startsWith("shared defaults (")
                ) "\nFor this checkout, set $key=$example in vendor.local.properties." else ""
                "For one build, pass -P$key=$example.$local"
            }
        }
        key to "$current\n$hint"
    }

    private fun display(setting: VendorSetting): String {

        if (isSecret(setting.key)) return MASK
        val value = setting.value.orEmpty()
        if ((setting.key.endsWith(".url", ignoreCase = true) || setting.key == "vendor.verify.repository") && value.any { it in "@?#" }) return MASK
        return value
    }

    /** Passwords, tokens and private keys are never printed. */
    internal fun isSecret(key: String): Boolean {
        if (VendorKeys.find(key)?.secret == true) return true
        val last = key.substringAfterLast('.').lowercase()
        return last.endsWith("password") || last.endsWith("token") || last == "secret" || key.endsWith(".signing.key")
    }
}

/**
 * Prints the effective `vendor.*` configuration: each key the plugin read, its value and where it came from (the settings
 * block, `-P` or `gradle.properties`, `-D`, an environment variable, `property()`, `vendor.local.properties` or
 * `vendor.properties`), and the keys that keep their defaults. Passwords, tokens and private keys are masked.
 */
@DisableCachingByDefault(because = "Prints the configuration")
abstract class VendorConfigTask : DefaultTask() {
    /** The lines to print, worked out when the settings are read. */
    @get:Input
    abstract val report: ListProperty<String>

    @get:Input
    abstract val explanations: MapProperty<String, String>

    @get:Input
    @get:Optional
    @get:Option(option = "key", description = "Explain one setting and how to override it, for example --key=strict.")
    abstract val key: Property<String>

    init {

        group = "help"
        description = "Shows each vendor.* setting, its value and where it came from."
        doNotTrackState("Prints the configuration every time it runs")
    }

    @TaskAction
    fun print() {
        val requested = key.orNull
        if (requested == null) {
            report.get().forEach { logger.quiet(it) }
            return
        }
        val name = "vendor." + requested.trim().removePrefix("vendor.")
        val values = explanations.get()
        val result = values[name] ?: run {
            val suggestion = VendorKeys.suggestion(name, KeySide.BOTH)?.takeIf { it in values && it != name }
            val help = suggestion?.let { " Did you mean --key=$it?" }.orEmpty()
            throw org.gradle.api.GradleException("$name was not read in this build.$help Run ./gradlew vendorConfig to list settings.")
        }
        logger.quiet(result)

    }
}
