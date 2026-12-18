<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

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

Times show the median [Q1–Q3] in seconds unless labelled otherwise. The brackets span the middle half of observations (IQR).

Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · macOS-15.7.9-x86_64-i386-64bit-Mach-O · openjdk version "21.0.7" 2025-04-15 LTS · Gradle 9.9.4

### 10 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 10 | 5 | 5 |
| Runtime JARs | 10 | 10 | 10 |
| Clean (s) | 1.44 [1.27–1.85] | 1.38 [1.20–1.55] | 3.42 [2.92–3.79] |
| Unchanged (s) | 1.24 [1.20–1.45] | 1.23 [1.13–1.33] | 1.38 [1.34–1.52] |
| One edit (s) | 1.29 [1.19–1.36] | 1.25 [1.16–1.78] | 1.29 [1.23–1.56] |
| Add a version | Copy, untimed | Review list, untimed | 2.26 [1.86–2.75] s to package, 3.00 [2.71–4.32] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 100 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 100 | 50 | 50 |
| Runtime JARs | 100 | 100 | 100 |
| Clean (s) | 1.71 [1.66–2.17] | 1.73 [1.59–1.99] | 4.92 [4.46–6.68] |
| Unchanged (s) | 1.66 [1.47–1.78] | 1.64 [1.50–1.79] | 1.70 [1.53–2.01] |
| One edit (s) | 1.77 [1.59–1.89] | 1.82 [1.64–2.24] | 1.84 [1.66–2.71] |
| Add a version | Copy, untimed | Review list, untimed | 3.30 [3.03–3.85] s to package, 5.24 [4.42–7.45] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 200 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 200 | 100 | 100 |
| Runtime JARs | 200 | 200 | 200 |
| Clean (s) | 1.66 [1.56–2.09] | 1.66 [1.40–1.78] | 5.23 [4.60–5.62] |
| Unchanged (s) | 1.34 [1.22–1.51] | 1.37 [1.31–1.59] | 1.51 [1.36–1.72] |
| One edit (s) | 1.55 [1.46–1.64] | 1.46 [1.36–1.74] | 1.60 [1.44–1.78] |
| Add a version | Copy, untimed | Review list, untimed | 4.04 [3.34–5.14] s to package, 4.88 [4.37–5.82] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |


<!-- /timings -->
