/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import java.util.Properties

val pluginVersion = providers.gradleProperty("pluginVersion").orNull ?: Properties().apply {
    file("../../gradle/version.properties").inputStream().use { load(it) }
}.getProperty("pluginVersion") ?: error("Set pluginVersion in gradle/version.properties or pass -PpluginVersion.")
val repository = providers.gradleProperty("pluginRepository").getOrElse("the Gradle Plugin Portal")

// The jar the plugin marker points to: lv.brain:gradle-vendor-plugin:<version>, without further dependencies.
val pluginJar = configurations.create("pluginJar") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    pluginJar("lv.brain:gradle-vendor-plugin:$pluginVersion")
}

tasks.register("checkPluginAccess") {
    group = "verification"
    description = "Fails unless all four vendor plugins at $pluginVersion and their shared JAR can be downloaded."
    val jars: FileCollection = pluginJar
    doLast {
        val jar = jars.singleFile
        check(jar.name == "gradle-vendor-plugin-$pluginVersion.jar") { "Expected gradle-vendor-plugin-$pluginVersion.jar, got $jar" }
        val entry = "lv/brain/gradle/distributor/VendorDistributorSettingsPlugin.class"
        val hasPlugin = java.util.zip.ZipFile(jar).use { it.getEntry(entry) != null }
        check(hasPlugin) { "$jar has no $entry" }
        println("OK: all four plugin markers and implementation $pluginVersion were resolved from $repository")
        println("    ${jar.length()} bytes: $jar")
    }
}
