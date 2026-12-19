<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Guides for your next SDK release

Choose the question you need to answer, then follow the guide for the project you own.

| Question | Start here |
|---|---|
| Can client and server use different versions? | [Bundle alignment](alignment.html) |
| Which files stay private? | [Private library rules](maven-verification.html) |
| How can I identify a JAR outside Gradle? | [Standalone Java 17 recognizer](recognizer.md) |
| Why change a working build? | [An upgrade from an extension team's perspective](why.html) |
| What will it cost? | [Build timings](benchmarks.html) and [review effort](managers.html) |
| Can we roll back? | [Migration checklist](migration.html) |
| What will we ship? | [Inventory and licences](inventory.html) |
| How can we trust the ZIP? | [Verification settings](security.html) |
| Why did the build fail? | [Common errors](errors.html) and [troubleshooting](troubleshooting.md) |

## Find out what depends on a JAR

Run `./gradlew vendorDoctor` in your distributor. Open the HTML report, expand a JAR and choose **What uses this JAR?** to see a path to each caller. Use `./gradlew vendorExplain --jar=spring-context` for a text explanation of a selected library.

Before accepting the next SDK, run `./gradlew simulateVendorUpgrade --baseline=previous.zip`. Check the compile and runtime changes for each bundle. [Try the override and locking guide](everyday.md).

## For the platform team

Start with the [distributor guide](distributor.md). Review the generated dependency graph and [delivery checks](delivery-checks.md). Use the [patcher](patcher.md) if you need to carry local fixes across upgrades.

## For application and extension teams

The [consumer guide](consumer.md) covers Kotlin and Groovy, local overrides and version conflicts. Use the [reference](reference.md) to check property names, task outputs and defaults.

## FAQ

**Can we keep our existing repository manager?** Yes. Host the distribution ZIP there and point consumers to its HTTPS URL.

**What if the supplier already publishes complete Maven metadata?** Prefer the published modules unless you have another reason to maintain a separate delivery. [Compare approaches](comparison.html).

[Release history]($repo/releases) · [Development and testing](development.md)

## Which version should I install?

Use **$pluginVersion** for distributor, patcher, consumer and consumer-project. [Check all four Portal listings](development.md#release-checklist) before upgrading. The demo builds from source.

```kotlin
// Consumer settings.gradle.kts
plugins {
    id("lv.brain.vendor-consumer") version "$pluginVersion"
}
```

## Compatibility

| TestKit Gradle | Java 17 and 21 | DSL and features |
|---|---|---|
| 8.11.1 (floor) | integrationTestGradleMin | Kotlin, Groovy, configuration cache, Isolated Projects |
| 8.14.9 (8.x) | integrationTestGradle8 | Kotlin, Groovy, configuration cache, Isolated Projects |
| 9.9.4 (9.x) | integrationTestGradle9 | Kotlin, Groovy, configuration cache, Isolated Projects |

[CI build jobs]($repo/blob/main/.github/workflows/ci.yml) pair each TestKit JDK with Linux, macOS and Windows.
These are configured checks. See [run results](https://github.com/brain-lv/gradle-vendor-plugin/actions/workflows/ci.yml) for passing commits.
The consumer also requires Gradle 8.11 or newer. Older versions are unsupported.

## Project

[Roadmap](roadmap.md) · [Contributing](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/.github/CONTRIBUTING.md) · [Security policy](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/.github/SECURITY.md)
