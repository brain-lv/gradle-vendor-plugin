<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# What does a smaller classpath buy you?

The application uses half of each SDK. We measured how long Gradle took to build it and how many libraries the compiler could see. These answer different questions.

<!-- timings -->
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

For the packaged binary and multi-project trials, run `./gradlew benchmarkScale benchmarkRender benchmarkCheck`. [Raw scale results](scale.json) · [Reproduce the previous-commit comparison](development.md#compare-consumer-performance).

## Why flat files can finish first

The flat build starts with loose JARs already on disk. Gradle can pass them straight to the compiler. A fresh bundle build also loads the plugin, verifies and unpacks the SDK, and resolves module metadata. This benchmark resolves both classpaths to check their sizes. All runtime JARs still have to resolve. The Java application is small, so there is little compilation work to save by shortening its compile classpath.

For everyday builds, keep the default shared SDK cache on a trusted worker, preserve Gradle's caches and run with `--configuration-cache --build-cache`. Check for configuration reuse on a second invocation. Keep checksum verification enabled. Measure an edit in your real project, then separately change a runtime-only library and check whether `compileJava` stays up to date. The current edit trial changes application code only.

## Reproduce the results

The Gradle runner uses the local checkout for the distributor and main consumer. The Portal consumer is a separate baseline.  [See the development guide](development.md#gradle-wrapper-tasks) for individual tasks.

From the checkout root with JDK 21 and the Java 17 toolchain installed, run the following. On Windows use `$env:JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"` and `.\gradlew.bat benchmarkFull` in PowerShell.

```sh
export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"
./gradlew benchmarkFull
```

For a quick check use `./gradlew benchmarkSmoke`. It writes to build/smoke and leaves published results alone. With dependencies cached, `./gradlew benchmarkSmoke --offline` skips the HTTP trial. Use `./gradlew benchmarkBuilds --offline` for the full local build matrix. Then run `./gradlew benchmarkDownloads benchmarkRender` online. Gradle requires online mode for a fresh loopback download.

[Raw build times](results.json) · [Raw downloads](download.json) · [All medians](results.md) · [Runner]($repo/blob/main/gradle/tools/Benchmarks.groovy)
