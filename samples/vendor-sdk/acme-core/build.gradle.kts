/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

plugins {
    `java-library`
}

// The distributor adds the Ivy repository of the vendor folder to every project of this build, and the vendor folder
// also holds Jackson and commons-lang3. The vendor's own code compiles against Maven Central, not against the jars of
// the delivery it is part of; otherwise compiling would depend on the tasks that fill acme-platform/lib.
repositories {
    exclusiveContent {
        forRepository { mavenCentral() }
        filter {
            includeGroup("com.fasterxml.jackson.core")
            includeGroup("org.apache.commons")
        }
    }
    mavenCentral()
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(17) }
}

dependencies {
    compileOnly("com.fasterxml.jackson.core:jackson-databind:2.16.1")
    compileOnly("org.apache.commons:commons-lang3:3.14.0")
}

// Like many vendor jars: no version in the file name and no Maven metadata inside.
tasks.jar {
    archiveVersion.set("")
}
