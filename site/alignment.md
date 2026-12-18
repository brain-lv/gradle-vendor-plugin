<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# One catalog, different client and server versions

A client and a server can share a project version catalog even when the supplier tests them against different library releases. The consumer aligns each classpath separately. Your team owns the fallback version in `gradle/libs.versions.toml`.

## Keep the dependency you already declare

```kotlin
// client/build.gradle.kts
dependencies {
    implementation(vendor.bundle("client"))
    implementation(libs.commons.lang3)
}
```

In the server project use `vendor.bundle("server")` with the same library alias. The plugin matches group and artifact across each declared or inherited bundle’s dependency tree. No per-library mapping is required. The TOML file keeps its original value.

## What happens when the SDK changes?

The [consumer integration test]($repo/blob/main/src/test/kotlin/lv/brain/gradle/dsl/DistributionZipTest.kt) uses a synthetic `org.example:api` library. Its project requests 5.0 on each individual classpath.

| Classpath | SDK supplies | Resolved in the test |
|---|---|---|
| Client | 1.0 | 1.0 |
| Server | 3.4 | 3.4 |
| Tools | No matching library | 5.0 from the project repository |
| Client and server together | 1.0 and 3.4 | Conflict |
| Alignment disabled | Client or server version | 5.0 under ordinary Gradle resolution |

A fallback requires a repository that serves the dependency. Keep incompatible bundles on separate classpaths. A bundle supplied only through another project does not activate alignment.

## Check for a downgrade before shipping

The SDK may contain an older version than a security fix your team requested. Inspect the selected version and why Gradle chose it.

```sh
./gradlew :client:dependencyInsight --configuration runtimeClasspath --dependency commons-lang3
```

Set `vendor.alignVersions=false` in the consumer’s `vendor.properties` to restore ordinary Gradle resolution. Clash checks remain active according to their own settings.

## When the SDK must supply the library

Enable `vendor.catalog=vendorLibs` and request `implementation(vendorLibs.client.commonsLang3)` for a strict dependency. Read `vendorLibs.versions.client.commonsLang3.get()` when you only need the version text. If the supplier removes the library, the alias disappears too.

[Compare declaration options]($repo/blob/main/docs/consumer.md#which-declaration-should-i-use) · [Try the catalog in sample 01]($repo/tree/main/samples/01-simple)

## Protect an application fix

Use `vendor.alignment.mode=report` for an initial review. With default alignment, `vendor.alignment.downgrade=fail` stops a change from a higher dotted numeric version to a lower one. Check preview versions and ranges separately. Set `vendor.alignment.exclude=org.example:patched` to let Gradle resolve an exception.
