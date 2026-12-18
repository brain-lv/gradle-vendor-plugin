<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->


# Diagnose a delivery and change one decision

Start with the distributor checkout. Put a vendor delivery in `vendor/`. If you already have working settings, skip the first command.

```sh
./gradlew initVendorDistributor
```

Open `build/vendor/vendor.properties.suggested`. Review the version, group, folder patterns and compile packages. Copy only the lines that fit your delivery into `vendor.properties`. Keep private libraries out of [remote lookups](maven-verification.md#keep-vendor-jars-local). The generator leaves your configuration untouched.

## Find the cause

```sh
./gradlew vendorDoctor
./gradlew vendorExplain --jar=spring-context
./gradlew vendorConfig --key=strict
```

Use a JAR from your own delivery in the second command. A module ID, artifact, group:artifact:version, filename or relative path works. Ambiguous names show all matches. Check the recognition source, group, licences, compile visibility, runtime placement, dependency evidence and callers. If a file is absent, check the category and exclusion patterns.

The distributor doctor runs the configured report checks, generates fresh suggestions and checks an existing lock. Identification and Maven verification follow your existing network settings. Use `--offline` to avoid remote access. Strict checks can stop the run before the summary. Resolve missing configuration or ZIP verification failures before Gradle can run tasks.

Open **build/reports/vendor/index.html**, expand a JAR and choose **Explore dependencies** or **What uses this JAR?** Each route shows one shortest path through the runtime graph. Follow a link for the underlying evidence. **Show all JARs** clears the focus.

In an application run `./gradlew :app:vendorDoctor` (replace app with the project name). It prints the distribution version and trust method and runs the enabled main classpath verification task when available. Run `./gradlew :app:dependencyInsight --configuration runtimeClasspath --dependency spring-context` for Gradle's final selection. The doctor cannot certify runtime compatibility.

## Keep team defaults easy to override

Create a trusted local file, for example `gradle/company.properties` in a distributor project.

```properties
vendor.licenses.deny=GPL-*,AGPL-*
vendor.slimJars=true
```

In each distributor's `vendor.properties`, add the following.

```properties
vendor.defaultsFile=gradle/company.properties
vendor.slimJars=false
```

The example keeps the company licence list and overrides slim JAR generation. Use a consumer-specific file for application defaults. Relative paths start at the settings directory. The defaults file has the lowest priority. Values replace entire keys. It cannot include another defaults file or secret keys. Review shared files before trusting them, particularly repository URLs, exclusions and verification settings. Defaults are conventions and can be overridden.

Set personal values in `vendor.local.properties`. Try one build with `./gradlew vendorDoctor -Pvendor.strict=true`. Inspect the winning input with `./gradlew vendorConfig --key=strict`. Typed settings that override a convention take priority over command-line flags. Prefer property files for settings developers should be able to change.

## Distributor overrides

The following settings assume a client API at `vendor/client/api-1.0.jar` and a helper at `vendor/tools/helper-1.0.jar`. Use the module IDs in your own report. The dependency example adds an edge for a runtime link such as reflection. Remove it if the plugin has already found the link.

### Kotlin settings.gradle.kts

```kotlin
vendorDistributor {
    version.set("7.4.0")
    group.set("org.sample")
    jarGroup.set("org.sample.internal")
    bundle("client") { include("client/**") }
    bundle("tools") { include("tools/**") }
    libraries {
        match("api-*.jar") {
            group = "org.customer"
            license = "LicenseRef-Contract"
            privateLibrary = true
        }
    }
    checks {
        strict = false
        denyLicenses("AGPL-*")
    }
    dependencies {
        module("api") { dependsOn("helper") }
    }
}
```

### Groovy settings.gradle

```groovy
vendorDistributor {
    version.set('7.4.0')
    group.set('org.sample')
    jarGroup.set('org.sample.internal')
    bundle('client') { include('client/**') }
    bundle('tools') { include('tools/**') }
    libraries {
        match('api-*.jar') {
            group = 'org.customer'
            license = 'LicenseRef-Contract'
            privateLibrary = true
        }
    }
    checks {
        strict = false
        denyLicenses('AGPL-*')
    }
    dependencies {
        module('api') { dependsOn('helper') }
    }
}
```

Use these blocks after applying the distributor settings plugin. `bundle` is an alias for `category`. A library pattern matches the complete filename, with `*` as a wildcard. Embedded Maven metadata still has priority for coordinates. Use `vendor.maven.exclude` for explicit privacy exclusions. The licence is a fallback. `denyLicenses` adds to the base deny list. Use `module("api") { exclude("helper") }` to remove a detected dependency instead of adding it. Check the resulting classpath. The dependency overrides use the existing add/remove lists and their precedence rules.

## Application overrides

In a project with the consumer project plugin, put this in `build.gradle.kts` or `build.gradle` before classpath resolution.

```kotlin
vendor {
    alignment {
        preventDowngrades()
        exclude("org.example:patched")
    }
}
```

Exclusions add to `vendor.alignment.exclude`. They leave version selection to Gradle for those modules. The guard blocks alignment to lower dotted numeric versions only. It does not enable disabled alignment or bypass classpath checks. [Review the available modes](consumer.md#review-version-selection).

## Review and lock a delivery

```sh
./gradlew writeVendorLock
./gradlew checkVendorLock
```

Review the root `vendor.lock.json` before committing it. It contains internal filenames, hashes and coordinates, so keep it within the approved audience. The lock records selected modules, dependency edges, category and compile decisions, SDK version, group and slim setting. Packaging checks it when present. Run `checkVendorLock` explicitly in CI to catch a deleted lock too. A mismatch stops the build. Inspect the changes before running `writeVendorLock` again. The lock detects drift. It does not restore old JARs, verify unrelated files or replace ZIP verification.

## Preview an upgrade

Keep the previous full distribution ZIP outside the new delivery. Point the distributor at the proposed folder and run the following.

```sh
./gradlew simulateVendorUpgrade --baseline=previous.zip
```

Open `build/reports/vendor-upgrade/index.html`. Review additions and removals on each bundle's compile and runtime paths, then review changed API signatures, licences and hashes. The preview compares the two SDK graphs without replacing the lock or publishing a ZIP. Application constraints and conflict resolution may change the result. Add `-Pvendor.extensions=extensions` to check compiled extensions. See [coverage and limitations](delivery-checks.md#review-an-sdk-upgrade).
