<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Why use the vendor plugin?

Imagine your team owns a platform and several customers run their own extensions. A supplier sends an update on Friday. One library has disappeared. Before approving the release, you need to know **which extension relies on it, what changed and whether you can roll back**.

## See why a library is there

A folder tells you which files arrived. A dependency tree shows how the application reaches a library. For example, an extension might depend on a client that brings in a JSON library.

```text
Order extension
└── Client bundle
    └── Vendor client
        └── JSON library
```

This example is illustrative. In your own consumer, run

```sh
./gradlew dependencies --configuration runtimeClasspath
```

Follow a branch of the [Gradle dependency tree](https://docs.gradle.org/current/userguide/viewing_debugging_dependencies.html) to the library. Then open the distributor's HTML report to see why it linked the two JARs. A reference found in bytecode is a useful lead. Test optional features and dynamically loaded classes too.

## Give extension authors a clear boundary

If an extension compiles against everything the vendor ships, a developer can accidentally import a library the vendor uses internally. A later update can replace that library without changing the supported API.

- **Compile classpath** means the libraries a developer can import when building the extension. Set `vendor.compilePackages` to focus it on the supported API and the types its signatures need.
- **Runtime classpath** means the libraries the application needs when it runs. The remaining implementation libraries stay available here.

Run `./gradlew analyzeVendorDependencies` in the extension project. Its report lists the JARs your code uses, where it uses them and which compile dependencies appear unnecessary. Review that list with the extension owner. Filtering the compiler does not isolate running code.

### Try an accidental import

Our [enterprise sample]($repo/tree/main/samples/02-enterprise) includes a helper that the application needs only at runtime. Run this from the checkout root.

```sh
./gradlew sampleBoundary
```

| What the extension does | Observed result |
|---|---|
| Imports the helper with every JAR on the compile classpath | Java accepts the dependency. |
| Compiles the same source against the filtered bundle | Java rejects the reference to `library.Helper`. |
| Uses the supported API and loads the helper at runtime | The application prints `Hello SDK` and `Runtime loaded library.Helper`. |

The failed compilation in the middle is intentional. Look for **Extension boundary verified** at the end. A manual filter can enforce the same rule. With the bundle, the platform team defines it once for all extensions.

## Put evidence in the upgrade review

In the distributor, compare the candidate against the ZIP your teams use today.

```sh
./gradlew diffVendorDistribution --baseline=previous-sdk.zip
```

Read `build/reports/vendor-diff/diff.txt`. Look for removed methods and fields, changed JARs, new dependencies and Java version changes. Match those findings against the extension reports. Give the team that owns the affected extension a specific test to run.

Keep the version, trusted checksum and report with the change request. If a local fix is involved, `checkVendorPatches` can flag a patch the supplier has already included. [See the upgrade exercise](errors.html).

## Answer the licence question before release

Check declared licences against your policy and send missing information to the person who reviews exceptions. Give that reviewer a [CycloneDX software inventory](inventory.html) listing the components in this delivery. Keep a separate inventory for everything else the final application ships.

## Reuse the delivery across builds

Publish the reviewed ZIP to an approved host. Teams point to that release and verify it against a trusted checksum or signing key. A developer can keep several versions locally and switch branches without manually replacing a shared libs folder.

| What is cached | What the team can reuse |
|---|---|
| Vendor delivery | The unpacked SDK under the Gradle user home, or a project copy with `vendor.cacheMode=project` |
| [Gradle build cache](https://docs.gradle.org/current/userguide/build_cache.html) | Outputs of eligible tasks when their inputs match |
| [Gradle configuration cache](https://docs.gradle.org/current/userguide/configuration_cache.html) | The configured task graph when the build configuration is still valid |

A new CI worker with an empty cache still needs the delivery. Keep the approved ZIP available, and treat caches as disposable. Switching to a different version still has a cost. [See measured switch times](benchmarks.html).

## Is the extra work worth it?

For a few independent JARs in one project, maintaining a distributor can be more work than keeping the files. If your supplier already provides a complete Maven repository, start there.

For several teams repeating the same checks, try one release with one extension. Compare the time spent identifying changes and resolving questions. If the review gets easier, reuse the same delivery in the next application.

<div class="actions"><a class="primary" href="demo.html">Try the sample →</a><a href="managers.html">Plan a pilot</a></div>

## Which extensions need attention?

Compare the new SDK with the last approved ZIP and point the check at your compiled extension JARs.

```sh
./gradlew checkVendorCompatibility --baseline=previous.zip -Pvendor.extensions=extensions
```

Open `build/reports/vendor-compatibility/index.html`. Use the affected class names to assign upgrade work and the licence, bundle and API changes to plan review. The scanner checks direct references across the whole SDK. Keep integration tests for reflection, classpath differences and runtime behaviour.
