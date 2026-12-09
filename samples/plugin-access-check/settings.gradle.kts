/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

// Checks that a released version of the distributor plugin can be downloaded, the way a real build does it: from the
// Gradle Plugin Portal, or from the repository of your company (a JFrog Artifactory remote of https://plugins.gradle.org/m2/).
//
//   ./gradlew -p samples/plugin-access-check checkPluginAccess
//   ./gradlew -p samples/plugin-access-check checkPluginAccess -PpluginVersion=4.0.0 \
//       -PpluginRepository=https://acme.jfrog.io/artifactory/gradle-plugins \
//       -PpluginRepositoryUsername=me -PpluginRepositoryPassword=<token>
//
// The plugin is only resolved here, not applied, so this folder needs no vendor.properties. Use --refresh-dependencies
// to ask the repository again instead of using what Gradle downloaded before.
pluginManagement {
    val repository = providers.gradleProperty("pluginRepository").orNull
    repositories {
        if (repository == null) {
            gradlePluginPortal()
        } else {
            maven {
                name = "company"
                url = uri(repository)
                val username = providers.gradleProperty("pluginRepositoryUsername").orNull
                if (username != null) {
                    credentials {
                        this.username = username
                        password = providers.gradleProperty("pluginRepositoryPassword").orNull
                    }
                }
            }
        }
    }
    val version = providers.gradleProperty("pluginVersion").getOrElse("4.0.0")
    plugins {
        id("lv.brain.vendor-distributor") version version
    }
}

// Resolves the plugin marker: fails with "Plugin [id: 'lv.brain.vendor-distributor', ...] was not found" when the
// repository does not have it.
plugins {
    id("lv.brain.vendor-distributor") apply false
}

// The same repository for the project, which downloads the plugin jar itself in checkPluginAccess.
dependencyResolutionManagement {
    repositories {
        addAll(pluginManagement.repositories)
    }
}

rootProject.name = "plugin-access-check"
