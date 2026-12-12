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
| Vendor ZIP | Versioned bundles and inferred edges | Version checks and duplicate warnings | Licence rules and CycloneDX | Pin or signature for downloads | Cache or local ZIP per version | Review inferred graph per delivery |

A repository manager can also host the ZIP. Inspect inferred dependencies
when reflection, optional modules or incomplete POMs are involved.

## Efficiency

On this workload, both filtered builds produced the same classpath sizes.
The local ZIP added work on clean builds. The plugin supplies a reviewed
dependency graph and reusable compile rules, while the manual case assumes
you already know exactly which file the compiler needs.

Manual selection here uses a known filename. It has no graph discovery cost.
A changed version needs review of filenames with both file approaches.
For the plugin, package once and update the version and trusted pin.
See [workload and limitations](benchmarks.html).

<!-- timings -->

### 10 JARs

| Metric | Flat | Manual every build | Filtered bundle |
|---|---|---|---|
| Compile | 10 | 1 | 1 |
| Runtime | 10 | 10 | 10 |
| Clean seconds | 5.459 | 5.412 | 15.810 |
| Unchanged seconds | 5.439 | 5.588 | 5.595 |
| Add release | Copy, untimed | Revise list, untimed | 9.266 s packaging + 8.767 s switch, review untimed |
| Missing / duplicate | May surface at runtime | Check list by hand | Missing references and duplicate classes can warn |

### 100 JARs

| Metric | Flat | Manual every build | Filtered bundle |
|---|---|---|---|
| Compile | 100 | 1 | 1 |
| Runtime | 100 | 100 | 100 |
| Clean seconds | 6.597 | 5.779 | 16.771 |
| Unchanged seconds | 5.983 | 6.037 | 6.029 |
| Add release | Copy, untimed | Revise list, untimed | 10.345 s packaging + 10.021 s switch, review untimed |
| Missing / duplicate | May surface at runtime | Check list by hand | Missing references and duplicate classes can warn |

### 200 JARs

| Metric | Flat | Manual every build | Filtered bundle |
|---|---|---|---|
| Compile | 200 | 1 | 1 |
| Runtime | 200 | 200 | 200 |
| Clean seconds | 6.482 | 6.204 | 19.578 |
| Unchanged seconds | 5.895 | 5.784 | 5.962 |
| Add release | Copy, untimed | Revise list, untimed | 11.549 s packaging + 11.553 s switch, review untimed |
| Missing / duplicate | May surface at runtime | Check list by hand | Missing references and duplicate classes can warn |


<!-- /timings -->
