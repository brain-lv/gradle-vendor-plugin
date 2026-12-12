# Gradle fileTree JARs and transitive dependencies

## When not to use this plugin

Prefer the vendor's official Maven repository when its metadata is complete.
One or two self-contained JARs can be simpler as files. Stay with your
existing dependencies if the build cannot run Gradle 8.11+ on Java 17+.

| Approach | Versions and transitives | Clash detection | Licence and SBOM | Signing and verification | Offline and branch changes | Setup and maintenance |
|---|---|---|---|---|---|---|
| fileTree | File names only | Add checks | Add tools | Check files separately | Local folder must match checkout | Copy files, reconcile upgrades |
| JARs in Git | Git history, no dependency graph | Add checks | Add tools | Review committed bytes | Checkout restores tracked files | Easy start, binaries grow history |
| flatDir with handwritten POMs | flatDir ignores POMs, use Maven layout to read them | Limited metadata | Add tools | Pin separately | Maintain local folder | Keep descriptors in sync |
| Local Maven | Coordinates and POM edges | Gradle version resolution | Add tools | Gradle verification or signatures | Stage each version locally | Publish metadata per module |
| Artifactory or Nexus | Hosts versioned modules and supplied metadata | Gradle plus optional policies | Product and tooling dependent | Configure client trust | Cached modules offline | Operate service and publish releases |
| Vendor ZIP | Versioned bundles and inferred edges | Version checks and duplicate warnings | Licence rules and [CycloneDX](https://cyclonedx.org/) [SBOM](inventory.html) | Pin or signature for downloads | Cache or local ZIP per version | Review inferred graph per delivery |

A repository manager can also host the ZIP. Inspect inferred dependencies
when reflection, optional modules or incomplete POMs are involved.

## Efficiency

Each application uses half of the SDK. Both filtered builds expose the same number of compile JARs. The manual case starts with a reviewed list. The plugin shares the policy through a versioned bundle.

[Read the detailed timings and limitations](benchmarks.html).

<!-- timings -->

### 10 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 10 | 5 | 5 |
| Runtime JARs | 10 | 10 | 10 |
| Clean build (s) | 1.76 | 1.79 | 4.22 |
| Unchanged build (s) | 1.61 | 1.74 | 1.73 |
| Add a version | Copy, untimed | Review list, untimed | 2.65 s to package, 2.39 s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 100 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 100 | 50 | 50 |
| Runtime JARs | 100 | 100 | 100 |
| Clean build (s) | 1.81 | 1.92 | 5.17 |
| Unchanged build (s) | 1.65 | 1.69 | 1.71 |
| Add a version | Copy, untimed | Review list, untimed | 3.35 s to package, 3.43 s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 200 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 200 | 100 | 100 |
| Runtime JARs | 200 | 200 | 200 |
| Clean build (s) | 2.02 | 1.97 | 6.19 |
| Unchanged build (s) | 1.68 | 1.75 | 1.68 |
| Add a version | Copy, untimed | Review list, untimed | 4.60 s to package, 4.10 s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |


<!-- /timings -->
