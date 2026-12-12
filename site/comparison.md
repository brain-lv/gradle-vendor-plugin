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

Manual selection here uses a known filename. It has no graph discovery cost.
A changed version needs review of filenames with both file approaches.
For the plugin, package once and update the version and trusted pin.
See [workload and limitations](benchmarks.html).

<!-- timings -->
<!-- /timings -->
