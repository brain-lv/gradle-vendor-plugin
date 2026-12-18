<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# What does a smaller classpath buy you?

The application uses half of each SDK. We measured how long Gradle took to build it and how many libraries the compiler could see. These answer different questions.

<!-- timings -->

Times show the median [Q1–Q3] in seconds unless labelled otherwise. The brackets span the middle half of observations (IQR).

Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · macOS-15.7.9-x86_64-i386-64bit-Mach-O · openjdk version "21.0.7" 2025-04-15 LTS · Gradle 9.9.4

## The decision for a 200-JAR delivery

**Fresh worker.** Flat files took 1.66 [1.56–2.09] s. The checkout took 5.23 [4.60–5.62] s and the published consumer took 3.07 [2.77–3.93] s. Budget for setup when a worker starts empty.

**After a code change.** Flat files took 1.55 [1.46–1.64] s and the checkout took 1.60 [1.44–1.78] s. On unchanged builds the middle halves of the two timing distributions overlap at every size.

**What changes for an extension author?** The compiler sees 100 libraries. All 200 still ship at runtime. A manual list achieves the same split. A bundle lets the SDK owner review the list once and share it with each application.

## What a developer waits for

### Clean build

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.44 [1.27–1.85] | 1.38 [1.20–1.55] | 3.42 [2.92–3.79] |
| 100 | 1.71 [1.66–2.17] | 1.73 [1.59–1.99] | 4.92 [4.46–6.68] |
| 200 | 1.66 [1.56–2.09] | 1.66 [1.40–1.78] | 5.23 [4.60–5.62] |

### Same build, no edits

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.24 [1.20–1.45] | 1.23 [1.13–1.33] | 1.38 [1.34–1.52] |
| 100 | 1.66 [1.47–1.78] | 1.64 [1.50–1.79] | 1.70 [1.53–2.01] |
| 200 | 1.34 [1.22–1.51] | 1.37 [1.31–1.59] | 1.51 [1.36–1.72] |

### Edit one Java source file

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.29 [1.19–1.36] | 1.25 [1.16–1.78] | 1.29 [1.23–1.56] |
| 100 | 1.77 [1.59–1.89] | 1.82 [1.64–2.24] | 1.84 [1.66–2.71] |
| 200 | 1.55 [1.46–1.64] | 1.46 [1.36–1.74] | 1.60 [1.44–1.78] |

## How much does loading from a checkout matter?

| SDK | Checkout clean | Portal 4.1.1 clean |
| --- | --- | --- |
| 10 | 3.42 [2.92–3.79] | 1.57 [1.50–1.78] |
| 100 | 4.92 [4.46–6.68] | 2.89 [2.58–4.51] |
| 200 | 5.23 [4.60–5.62] | 3.07 [2.77–3.93] |

Both consumers use the same pinned local ZIP. The published plugin is downloaded before the timed trials. The two versions also differ in code, so their difference is not a pure measurement of included-build overhead.

## Inside a clean bundle build

Separate diagnostic trials, in **milliseconds**. Each size uses five fresh middle-workload builds with configuration caching disabled. The init script resolves both classpaths explicitly before compilation. These builds include diagnostic logging and are separate from the main comparison.

| Phase (ms) | 10 JARs | 100 JARs | 200 JARs |
| --- | --- | --- | --- |
| Settings and plugin loading | 311.66 [308.12–329.85] | 439.85 [382.31–452.84] | 348.59 [342.30–411.83] |
| SHA-256 verification | 6.37 [6.16–6.50] | 92.17 [83.24–95.41] | 124.92 [112.65–129.26] |
| Unpack and staging | 44.18 [43.50–51.50] | 547.74 [544.20–551.34] | 727.61 [694.56–731.38] |
| Resolve classpaths | 18.30 [18.03–21.58] | 148.20 [130.68–159.78] | 225.17 [209.28–231.77] |
| Java compile task actions | 26.34 [22.57–30.47] | 85.20 [81.25–98.13] | 119.28 [113.31–120.38] |
| Other work | 1422.30 [1372.00–1475.76] | 2270.61 [1980.01–2389.29] | 1972.93 [1890.94–2266.92] |
| End to end | 1807.82 [1800.01–1879.20] | 3451.96 [3286.90–4021.91] | 3455.67 [3374.54–3833.23] |

For the largest delivery, unpacking took 727.61 [694.56–731.38] ms and checking the checksum took 124.92 [112.65–129.26] ms. Removing verification would leave the cost of unpacking, loading Gradle and resolving the repository. Keep the pin and reuse the extracted delivery between builds.

Settings includes plugin resolution, application and repository setup, excluding the two ZIP intervals. Other work includes wrapper startup, project configuration, classpath checks and task overhead. Each row is summarised independently, so the rows need not add up to the total.

## Release preparation and first use

The last two columns include a consumer build. These are separate scenarios. Do not add them together.

| SDK | Package | Package again | First download + build | Switch version + build |
| --- | --- | --- | --- | --- |
| 10 | 2.26 [1.86–2.75] | 1.34 [1.22–1.47] | 1.68 [1.60–1.73] | 3.00 [2.71–4.32] |
| 100 | 3.30 [3.03–3.85] | 1.68 [1.50–1.80] | 2.35 [2.27–2.47] | 5.24 [4.42–7.45] |
| 200 | 4.04 [3.34–5.14] | 1.63 [1.28–1.74] | 3.19 [3.07–3.30] | 4.88 [4.37–5.82] |

## Does API position matter?

Five clean builds per cell. Run order, cache state and background work can also affect the times.

| SDK | Position | Compile / runtime | Flat | Manual | Bundle |
| --- | --- | --- | --- | --- | --- |
| 10 | Beginning | 5 / 10 | 1.43 [1.23–1.44] | 1.30 [1.18–1.30] | 2.84 [2.84–3.20] |
| 10 | Middle | 5 / 10 | 1.29 [1.25–1.57] | 1.22 [1.15–1.38] | 3.42 [3.00–3.50] |
| 10 | End | 5 / 10 | 1.84 [1.53–1.97] | 1.81 [1.70–1.83] | 4.94 [3.49–6.60] |
| 100 | Beginning | 50 / 100 | 1.97 [1.70–2.39] | 1.89 [1.68–3.27] | 6.69 [6.66–6.91] |
| 100 | Middle | 50 / 100 | 1.71 [1.69–1.83] | 1.73 [1.55–1.74] | 5.64 [4.45–5.64] |
| 100 | End | 50 / 100 | 1.64 [1.64–2.38] | 1.72 [1.51–2.01] | 4.57 [4.47–4.62] |
| 200 | Beginning | 100 / 200 | 1.83 [1.66–2.06] | 1.72 [1.66–1.83] | 5.65 [5.35–6.84] |
| 200 | Middle | 100 / 200 | 1.57 [1.55–1.62] | 1.41 [1.40–1.66] | 5.34 [5.23–5.59] |
| 200 | End | 100 / 200 | 1.63 [1.47–2.13] | 1.43 [1.39–2.14] | 4.42 [4.25–4.67] |


<!-- /timings -->

## Would I adopt it for faster builds?

For a team that keeps developer caches between builds, compare unchanged builds and single edits. For CI workers starting from scratch, compare clean builds and first downloads. Measure your own SDK before setting a budget.

## Why less on the classpath can still take more time

**The compiler does not read every byte of every JAR.** This small app calls a limited API. A shorter list of files can make little difference to the work Java has to do. Starting Gradle, configuring the project and resolving dependencies still take time.

**A fresh delivery has extra steps.** The benchmark loads the plugin from the local checkout as an included Gradle build. A published plugin may have a different setup cost. The bundle build checks the ZIP against its trusted checksum, unpacks it and resolves the generated repository. The file builds start with the libraries already on disk. A clean comparison shows what a developer experiences in each setup. It cannot isolate the cost of verification alone.

**An unchanged build can skip work.** Gradle can reuse task outputs and configuration when inputs have not changed. The repeat column measures that case. The edit trial changes a Java expression and requires the compile task to run. Build-cache reads are disabled for that step.

**Manual filtering can work well.** In this test it has a correct list ready to use. We did not time the work to review and update that list after an SDK change. The manual case re-evaluates it on every build with configuration caching off. A hand-maintained solution that caches its configuration may behave differently.

## What to take to an architecture review

If the goal is faster compilation, repeat the test on your own application. Include a normal code edit and a clean CI worker. Tiny differences between medians can come from background work on the machine.

If the goal is to keep extensions off private implementation libraries, count which dependencies disappear from the compile classpath. Ask how often teams currently repeat that review. The plugin gives them a shared rule and a [report they can inspect](why.html). This experiment did not measure staff hours or prevented incidents.

## How to read and repeat the experiment

- Each SDK size has three workloads. The application directly calls code in 50% of the JARs. The same application source and delivery are used for all three approaches within a workload.
- Each main condition runs five times per workload. The main tables show the median of all 15 times at each size. The detailed table shows the median of each group of five. This was a shared development machine with other local work during part of the run. The trials used a fixed order. Differences between SDK sizes can reflect machine load. Lower times are faster. Counts are checked during the run.
- **Clean** removes project outputs, configuration cache and unpacked copies. Build-cache reads are disabled. The Gradle daemon and downloaded dependencies can stay warm. **Repeat** requests the build cache with source unchanged.
- The synthetic Java 17 libraries contain small classes, linked dependencies, embedded Maven metadata, duplicate classes and 32–256 KiB of resource data each. No remote identification is needed. A real SDK with large APIs or missing metadata can cost more to analyse.
- Times include the Gradle wrapper. The distributor column combines analysis, checks, the software inventory, HTML report and packaging. First downloads use a separate loopback HTTP server with a pinned SHA-256. There is no internet latency or TLS handshake. Do not subtract these separate trials to estimate transfer speed.
- The version change switches to a second prebuilt ZIP of the same libraries. It excludes Git checkout, release preparation and the work of fixing incompatible code.

These measurements were recorded before the runner moved to Gradle. The new runner uses the same workloads and size ranges with a different seeded generator for the resource bytes. [See the development guide]($repo/blob/main/docs/development.md#gradle-wrapper-tasks) for individual tasks.

From the checkout root with JDK 21 and the Java 17 toolchain installed, run the following. On Windows use `$env:JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"` and `.\gradlew.bat benchmarkFull` in PowerShell.

```sh
export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"
./gradlew benchmarkFull
```

For a quick check use `./gradlew benchmarkSmoke`. It writes to build/smoke and leaves published results alone. With dependencies cached, `./gradlew benchmarkSmoke --offline` skips the HTTP trial. Use `./gradlew benchmarkBuilds --offline` for the full local build matrix. Then run `./gradlew benchmarkDownloads benchmarkRender` online. Gradle requires online mode for a fresh loopback download.

[Raw build times]($repo/blob/main/benchmarks/results.json) · [Raw downloads]($repo/blob/main/benchmarks/download.json) · [All medians]($repo/blob/main/benchmarks/results.md) · [Runner]($repo/blob/main/gradle/tools/Benchmarks.groovy)
