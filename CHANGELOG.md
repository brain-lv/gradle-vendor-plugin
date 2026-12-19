<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Changes

## 5.0.0 · Unreleased

### Breaking changes

- **Verify downloaded SDKs before extraction.** Use HTTPS and set `vendor.sha256` to the distributor's trusted checksum or configure `vendor.signing.publicKey` and supply the matching signature. For isolated tests, `vendor.allowHttp=true` permits HTTP and `vendor.verify=false` permits a missing pin. Neither setting bypasses a configured checksum or signature.
- **Dependencies follow the bundle on each classpath.** A client and server can request the same library from `libs.versions.toml` and resolve different SDK versions. If the bundle drops the library, ordinary Gradle resolution applies. Check for downgrades, especially security fixes. Conflicting bundles on one classpath fail. Set `vendor.alignVersions=false` to restore previous resolution behaviour.

### Consumer performance

- Reuse the Ivy inventory for alignment, module lookup, distribution overlap and classpath checks. Walk a bundle's dependencies when requested. A version catalog still enumerates all bundles.
- Reuse a ZIP extraction buffer across entries. Verification and traversal checks remain enabled.
- Compare packaged and checkout builds, configuration reuse and SDK changes with `./gradlew benchmarkScale benchmarkRender`.

### Diagnose and override

- Run `vendorDoctor`, `vendorExplain --jar=<name>` or `vendorConfig --key=<setting>`. Explore dependency paths and callers in the offline HTML report.
- Share local defaults through `vendor.defaultsFile`, override library and dependency rules in Kotlin or Groovy and protect application versions per project.
- Opt in to delivery locking with `writeVendorLock`. Preview per-bundle classpath changes with `simulateVendorUpgrade`. [Examples and limitations](docs/everyday.md).

### Review SDK changes and protect extensions

- Compare simultaneous versions, bundle membership, licences, compile visibility, class hierarchy, modifiers, signatures, constants and version-specific classes in the HTML upgrade report. Run `checkVendorCompatibility` to locate direct extension references to removed API symbols. Attach the patch status report for review.
- Shared extractions now use separate source and content directories. Expect a first extraction after upgrading. Project cache paths remain stable. Strict distributor checks now reject different content under identical coordinates. Fix the delivery or separate the identities before enabling strict mode.
- Recognition now uses a shared catalogue with package evidence. Review changed inferred groups and use explicit rules for private libraries. The standalone recognizer separates sources, tests and javadoc classifiers in filename fallback.
- Review direct and transitive placement in the HTML report. Numeric version downgrades now warn. Use `vendor.alignment.mode=report` to preview alignment or `vendor.alignment.downgrade=fail` to block numeric downgrades.

### Distributor and security

- **Compare original JARs with Maven Central or a trusted proxy.** Packaging and reports distinguish repackaging from changed classes and resources. A mismatch warrants investigation and can reflect a legitimate backport. The default is a warning. Strict builds can now fail on unapproved changes or unavailable evidence.
- **Review outbound lookups before packaging.** Assign a group and licence in a filename rule and use `vendor.maven.excludeLicenses` to keep matching JARs out of Maven requests. Use `vendor.verify.mode=off` to disable the comparison step alone.
- **Track advisories for identified libraries.** The [dependency submission guide](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/docs/dependabot.md) covers the consumer graph and distributor inventory. Submission is explicit. Dependabot cannot automatically replace a transitive JAR inside a vendor ZIP.

### Dependency trees and catalogs

- **Bundle roots no longer repeat libraries already supplied transitively.** Embedded POM dependencies are matched by group and version independently of JAR order.
- **Read versions by bundle.** Set `vendor.catalog=vendorLibs` and use `vendorLibs.client.commonsLang3` or `vendorLibs.versions.client.commonsLang3.get()`. The optional catalog is created by the consumer without editing your TOML.
- **Reuse artifact recognition outside Gradle.** Run `./gradlew recognizerJar` to build the standalone Java 17 library.

### Upgrade and rollback

- Use 5.0.0 for the distributor, consumer, consumer-project and patcher together. Gradle 8.11+ and Java 17+ remain required. Rebuild the SDK, verify the pin through a trusted channel and compare `./gradlew dependencies --configuration runtimeClasspath` before and after the upgrade.
- Try the [simple, enterprise and patched samples](https://github.com/brain-lv/gradle-vendor-plugin/tree/main/samples). The [benchmarks](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/site/benchmarks.md) compare the 5.0.0 checkout with flat files and manual filtering. A separate Portal baseline uses the published consumer. The application has no independent version requests, so this test cannot isolate alignment overhead.
- To roll back, restore the previous plugin versions, SDK archive, properties and trusted pin together.

If this release saved you time, consider [supporting maintenance](https://github.com/brain-lv/gradle-vendor-plugin#support-this-project).

[Released versions](https://github.com/brain-lv/gradle-vendor-plugin/releases)

The intended semantic versioning policy reserves incompatible public configuration changes for major versions. Minor releases add compatible features and patches correct defects.
