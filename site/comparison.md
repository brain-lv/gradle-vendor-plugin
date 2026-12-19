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

Plugin 5.0.0 (checkout) · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · Mac OS X 15.7.9 x86_64 · 21.0.7+6-LTS · Gradle 9.9.4

### 10 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 10 | 5 | 5 |
| Runtime JARs | 10 | 10 | 10 |
| Clean (s) | 1.58 [1.51–1.75] | 1.58 [1.38–1.65] | 3.96 [3.56–4.24] |
| Unchanged (s) | 1.45 [1.43–1.54] | 1.48 [1.37–1.51] | 1.54 [1.40–1.61] |
| One edit (s) | 1.54 [1.50–1.62] | 1.52 [1.40–1.57] | 1.52 [1.46–1.65] |
| Add a version | Copy, untimed | Review list, untimed | 2.74 [2.48–3.32] s to package, 3.86 [3.30–4.21] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 100 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 100 | 50 | 50 |
| Runtime JARs | 100 | 100 | 100 |
| Clean (s) | 1.62 [1.50–1.70] | 1.51 [1.44–1.58] | 4.50 [4.30–5.08] |
| Unchanged (s) | 1.39 [1.30–1.46] | 1.40 [1.30–1.51] | 1.57 [1.43–1.66] |
| One edit (s) | 1.54 [1.42–1.65] | 1.56 [1.48–1.62] | 1.66 [1.58–1.72] |
| Add a version | Copy, untimed | Review list, untimed | 3.15 [2.95–3.48] s to package, 4.56 [4.39–4.80] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |

### 200 JARs

| Measure | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| Compile JARs | 200 | 100 | 100 |
| Runtime JARs | 200 | 200 | 200 |
| Clean (s) | 1.70 [1.60–2.02] | 1.61 [1.48–1.78] | 5.58 [5.10–6.24] |
| Unchanged (s) | 1.29 [1.27–1.54] | 1.37 [1.33–1.53] | 1.55 [1.51–1.85] |
| One edit (s) | 1.53 [1.48–1.65] | 1.51 [1.46–1.73] | 1.77 [1.66–1.89] |
| Add a version | Copy, untimed | Review list, untimed | 4.45 [3.90–5.23] s to package, 6.13 [5.89–8.08] s to switch. Review untimed. |
| Missing or duplicate classes | May surface at runtime | Check the list and test | Delivery and consumer checks can warn before release |


<!-- /timings -->
