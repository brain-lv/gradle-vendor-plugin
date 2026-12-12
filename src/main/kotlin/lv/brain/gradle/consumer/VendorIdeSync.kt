/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.consumer

import lv.brain.gradle.core.VendorRepositoryLayout
import org.gradle.api.Project
import org.gradle.api.attributes.Attribute

/**
 * Gives an IDE sync the original vendor jars for compiling.
 *
 * IntelliJ IDEA (and Android Studio) import a jar that is only on the compile classpath with the Provided scope,
 * which it also puts on the classpath of the tests it runs itself. With slim compile jars the IDE would then have both
 * the slim jar and the original one, and a test could run the stubs of the slim jar, which only throw.
 * During a sync this asks every resolvable configuration for the api variant with the original jar, so the IDE sees
 * one jar per module. Builds outside a sync, the command line and CI included, keep the slim jars.
 */
internal object VendorIdeSync {
    /** The system property IntelliJ IDEA and Android Studio set while they sync a Gradle build. */
    const val SYNC_PROPERTY = "idea.sync.active"

    private val CLASSES = Attribute.of(VendorRepositoryLayout.CLASSES_ATTRIBUTE, String::class.java)

    fun register(project: Project, ctx: ResolvedVendorContext) {
        if (!ctx.config.ideFullJars) return
        // Read only here: the value decides how the build is configured, so a sync gets its own configuration cache
        // entry and ordinary builds keep theirs.
        if (project.providers.systemProperty(SYNC_PROPERTY).orNull?.trim()?.equals("true", ignoreCase = true) != true) return
        project.configurations.configureEach {
            if (isCanBeResolved) attributes.attribute(CLASSES, VendorRepositoryLayout.CLASSES_FULL)
        }
    }
}
