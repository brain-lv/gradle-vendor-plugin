/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.support

import java.io.File

/**
 * Gives a distributor fixture the required settings it does not set itself: `vendor.group` and `vendor.jarGroup`
 * (`lv.brain.vendor`) and one catch-all category `core`, so tests about other things need not repeat them.
 *
 * Only a project whose settings apply the distributor and that has a `vendor.properties` is touched, and only the keys
 * neither the file nor the settings set are added. A test that checks the missing settings puts [OPT_OUT] in its
 * `vendor.properties`.
 */
object TestDefaults {
    const val OPT_OUT = "# test: no defaults"

    fun ensure(projectDir: File): File {
        val props = File(projectDir, "vendor.properties")
        if (!props.isFile) return projectDir
        val settings = listOf("settings.gradle.kts", "settings.gradle").map { File(projectDir, it) }.filter { it.isFile }
            .joinToString("\n") { it.readText() }
        if ("vendor-distributor" !in settings) return projectDir
        val text = props.readText()
        if (OPT_OUT in text) return projectDir
        val keys = text.lines().map { it.trim() }.filter { !it.startsWith("#") && '=' in it }.map { it.substringBefore('=').trim() }.toSet()
        val added = ArrayList<String>()
        if ("vendor.group" !in keys && !Regex("""\bgroup\s*(\.set\(|=)""").containsMatchIn(settings)) {
            added += "vendor.group=lv.brain.vendor"
        }
        if ("vendor.jarGroup" !in keys && !Regex("""\bjarGroup\s*(\.set\(|=)""").containsMatchIn(settings)) {
            added += "vendor.jarGroup=lv.brain.vendor"
        }
        val categories = keys.any { it.startsWith("vendor.category.") } || "vendor.category." in settings ||
            Regex("""\bcategory\s*\(""").containsMatchIn(settings) || "classifier" in settings
        if (!categories) added += "vendor.category.core=**"
        // Never send synthetic coordinates to Central during automatic packaging checks.
        if ("vendor.verify.repository" !in keys && "vendor.mavenCheck.url" !in keys) {
            added += "vendor.mavenCheck.url=${File(projectDir, "fixture-repo").toURI()}"
        }
        if (added.isNotEmpty()) props.writeText(text.trimEnd() + "\n" + added.joinToString("\n") + "\n")
        return projectDir
    }
}
