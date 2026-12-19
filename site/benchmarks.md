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

Plugin 5.0.0 (checkout) · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · Mac OS X 15.7.9 x86_64 · 21.0.7+6-LTS · Gradle 9.9.4

## The decision for a 200-JAR delivery

**Fresh worker.** Flat files took 1.70 [1.60–2.02] s. The checkout took 5.58 [5.10–6.24] s and the published consumer took 3.61 [3.41–3.91] s. Budget for setup when a worker starts empty.

**After a code change.** Flat files took 1.53 [1.48–1.65] s and the checkout took 1.77 [1.66–1.89] s. On unchanged builds the middle halves of the two timing distributions overlap at every size.

**What changes for an extension author?** The compiler sees 100 libraries. All 200 still ship at runtime. A manual list achieves the same split. A bundle lets the SDK owner review the list once and share it with each application.

## What a developer waits for

### Clean build

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.58 [1.51–1.75] | 1.58 [1.38–1.65] | 3.96 [3.56–4.24] |
| 100 | 1.62 [1.50–1.70] | 1.51 [1.44–1.58] | 4.50 [4.30–5.08] |
| 200 | 1.70 [1.60–2.02] | 1.61 [1.48–1.78] | 5.58 [5.10–6.24] |

### Same build, no edits

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.45 [1.43–1.54] | 1.48 [1.37–1.51] | 1.54 [1.40–1.61] |
| 100 | 1.39 [1.30–1.46] | 1.40 [1.30–1.51] | 1.57 [1.43–1.66] |
| 200 | 1.29 [1.27–1.54] | 1.37 [1.33–1.53] | 1.55 [1.51–1.85] |

### Edit one Java source file

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.54 [1.50–1.62] | 1.52 [1.40–1.57] | 1.52 [1.46–1.65] |
| 100 | 1.54 [1.42–1.65] | 1.56 [1.48–1.62] | 1.66 [1.58–1.72] |
| 200 | 1.53 [1.48–1.65] | 1.51 [1.46–1.73] | 1.77 [1.66–1.89] |

## Checkout and published consumer comparison

| SDK | Checkout 5.0.0 clean | Portal 4.1.1 clean |
| --- | --- | --- |
| 10 | 3.96 [3.56–4.24] | 1.82 [1.71–1.94] |
| 100 | 4.50 [4.30–5.08] | 2.60 [2.43–2.71] |
| 200 | 5.58 [5.10–6.24] | 3.61 [3.41–3.91] |

Both consumers use the same pinned local ZIP. The published plugin is downloaded before the timed trials. The version and loading method both change. This comparison cannot isolate the cost of the included build or predict the speed of a published 5.0.0 consumer.

## Inside a clean bundle build

Separate diagnostic trials, in **milliseconds**. Each size uses five fresh middle-workload builds with configuration caching disabled. The init script resolves both classpaths explicitly before compilation. These builds include diagnostic logging and are separate from the main comparison.

| Phase (ms) | 10 JARs | 100 JARs | 200 JARs |
| --- | --- | --- | --- |
| Settings and plugin loading | 373.05 [362.10–374.73] | 454.73 [425.66–458.00] | 576.78 [542.01–577.74] |
| SHA-256 verification | 5.79 [5.62–6.05] | 59.43 [57.58–60.48] | 110.66 [109.84–112.54] |
| Unpack and staging | 48.92 [47.95–56.20] | 387.87 [361.39–400.13] | 669.24 [655.27–669.71] |
| Resolve classpaths | 21.88 [17.44–21.99] | 123.59 [107.65–127.85] | 246.78 [241.66–263.13] |
| Java compile task actions | 24.66 [23.11–27.39] | 51.88 [49.78–75.63] | 87.76 [83.68–104.22] |
| Other work | 1580.52 [1408.44–1650.12] | 1812.71 [1682.72–1848.85] | 2084.56 [2022.38–2207.46] |
| End to end | 2070.76 [1884.84–2089.05] | 2890.57 [2686.82–3020.38] | 3830.11 [3691.20–3875.36] |

For the largest delivery, unpacking took 669.24 [655.27–669.71] ms and checking the checksum took 110.66 [109.84–112.54] ms. Removing verification would leave the cost of unpacking, loading Gradle and resolving the repository. Keep the pin and reuse the extracted delivery between builds.

Settings includes plugin resolution, application and repository setup, excluding the two ZIP intervals. Other work includes wrapper startup, project configuration, classpath checks and task overhead. Each row is summarised independently, so the rows need not add up to the total.

## Release preparation and first use

The last two columns include a consumer build. These are separate scenarios. Do not add them together.

| SDK | Package | Package again | First download + build | Switch version + build |
| --- | --- | --- | --- | --- |
| 10 | 2.74 [2.48–3.32] | 1.59 [1.54–1.65] | 3.79 [3.74–3.98] | 3.86 [3.30–4.21] |
| 100 | 3.15 [2.95–3.48] | 1.56 [1.48–1.61] | 5.90 [5.69–6.32] | 4.56 [4.39–4.80] |
| 200 | 4.45 [3.90–5.23] | 1.61 [1.49–1.76] | 7.95 [7.77–8.46] | 6.13 [5.89–8.08] |

## Does API position matter?

Five clean builds per cell. Run order, cache state and background work can also affect the times.

| SDK | Position | Compile / runtime | Flat | Manual | Bundle |
| --- | --- | --- | --- | --- | --- |
| 10 | Beginning | 5 / 10 | 1.75 [1.55–1.75] | 1.41 [1.35–1.45] | 3.54 [3.42–3.59] |
| 10 | Middle | 5 / 10 | 1.58 [1.51–1.61] | 1.64 [1.55–1.77] | 4.24 [4.07–4.25] |
| 10 | End | 5 / 10 | 1.56 [1.49–1.69] | 1.60 [1.58–1.60] | 3.96 [3.71–4.04] |
| 100 | Beginning | 50 / 100 | 1.74 [1.62–1.75] | 1.51 [1.38–1.57] | 4.19 [4.04–4.31] |
| 100 | Middle | 50 / 100 | 1.58 [1.50–1.65] | 1.57 [1.43–1.68] | 5.17 [5.00–5.33] |
| 100 | End | 50 / 100 | 1.52 [1.45–1.64] | 1.51 [1.50–1.52] | 4.50 [4.39–4.52] |
| 200 | Beginning | 100 / 200 | 1.70 [1.60–1.70] | 1.52 [1.46–1.61] | 5.31 [5.13–5.50] |
| 200 | Middle | 100 / 200 | 1.64 [1.54–1.73] | 1.49 [1.45–1.60] | 5.58 [5.06–5.60] |
| 200 | End | 100 / 200 | 1.81 [1.75–2.22] | 1.77 [1.67–3.19] | 6.20 [5.95–9.98] |

## Packaged plugin and multi-project builds

Plugin 5.0.0 · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · Mac OS X 15.7.9 x86_64 · JDK 21.0.7+6-LTS · Gradle 9.9.4

Separate experiment, five trials per cell. Seconds are median [Q1–Q3]. Each application uses 100 of 200 JARs. The local binary is the shaded plugin JAR resolved from a private file repository. No Portal download is timed.

### One project with a fresh extraction

| Flat | Checkout | Local binary |
| --- | --- | --- |
| 1.47 [1.46–1.47] | 4.33 [4.32–4.40] | 2.51 [2.51–2.54] |

### Twenty parallel subprojects with an already extracted SDK

Each subproject has 50 Java classes. All use the same SDK. The build cache is disabled. A repeat must reuse configuration and run zero Java compile tasks. An edit must run exactly one. The IDE row resolves both classpaths with the IDE sync flag and compilation excluded. It omits editor startup, indexing and model import.

| Operation | Flat | Local binary | Earlier binary (2a57212) |
| --- | --- | --- | --- |
| Clean project | 3.99 [3.98–4.08] | 4.86 [4.83–4.92] | 6.07 [5.97–6.17] |
| Unchanged | 1.29 [1.28–1.31] | 1.50 [1.49–1.52] | 1.56 [1.52–1.57] |
| One Java edit | 1.37 [1.31–1.38] | 1.43 [1.43–1.46] | 1.46 [1.45–1.46] |
| IDE classpaths only | 1.29 [1.26–1.31] | 1.66 [1.66–1.72] | 1.67 [1.67–1.68] |
| Runtime library API change | 1.48 [1.47–1.50] | 2.95 [2.75–2.95] | 4.51 [4.46–4.67] |
| Compile library body change | 1.37 [1.34–1.38] | 2.93 [2.80–3.12] | 4.37 [4.36–4.74] |

Another workspace reusing the SDK took 4.68 [4.67–4.71] seconds for a clean project build. This measures a second workspace with warm caches. It does not isolate time saved by sharing.

### Did a dependency change trigger compilation?

Java compile tasks executed per trial, out of 20. First we add a public method to an unused runtime library. Then we change a method body in a compile library. Flat files change in place. Bundle builds switch pinned SDK releases with those same changes. All three releases are pre-extracted. Switching also changes the consumer settings and can invalidate configuration.

| Change | Flat | Local binary | Earlier binary (2a57212) |
| --- | --- | --- | --- |
| Runtime library API change | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 |
| Compile library body change | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 |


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

In the matched 5.0.0 comparison, the largest improvements came during clean multi-project builds and SDK changes. Flat files still finished first. Both approaches avoided Java compile tasks after the two library changes. This fixture shows no extra compilation avoidance from filtering. Use the spread of the timings when judging small differences.

For the packaged binary and multi-project trials, run `./gradlew benchmarkScale benchmarkRender benchmarkCheck`. [Raw scale results]($repo/blob/main/benchmarks/scale.json) · [Reproduce the previous-commit comparison]($repo/blob/main/docs/development.md#compare-consumer-performance).

## Why flat files can finish first

The flat build starts with loose JARs already on disk. Gradle can pass them straight to the compiler. A fresh bundle build also loads the plugin, verifies and unpacks the SDK, and resolves module metadata. This benchmark resolves both classpaths to check their sizes. All runtime JARs still have to resolve. The Java application is small, so there is little compilation work to save by shortening its compile classpath.

For everyday builds, keep the default shared SDK cache on a trusted worker, preserve Gradle's caches and run with `--configuration-cache --build-cache`. Check for configuration reuse on a second invocation. Keep checksum verification enabled. Measure an edit in your real project, then separately change a runtime-only library and check whether `compileJava` stays up to date. The current edit trial changes application code only.

## Reproduce the results

The Gradle runner uses the local checkout for the distributor and main consumer. The Portal consumer is a separate baseline.  [See the development guide]($repo/blob/main/docs/development.md#gradle-wrapper-tasks) for individual tasks.

From the checkout root with JDK 21 and the Java 17 toolchain installed, run the following. On Windows use `$env:JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"` and `.\gradlew.bat benchmarkFull` in PowerShell.

```sh
export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"
./gradlew benchmarkFull
```

For a quick check use `./gradlew benchmarkSmoke`. It writes to build/smoke and leaves published results alone. With dependencies cached, `./gradlew benchmarkSmoke --offline` skips the HTTP trial. Use `./gradlew benchmarkBuilds --offline` for the full local build matrix. Then run `./gradlew benchmarkDownloads benchmarkRender` online. Gradle requires online mode for a fresh loopback download.

[Raw build times]($repo/blob/main/benchmarks/results.json) · [Raw downloads]($repo/blob/main/benchmarks/download.json) · [All medians]($repo/blob/main/benchmarks/results.md) · [Runner]($repo/blob/main/gradle/tools/Benchmarks.groovy)
