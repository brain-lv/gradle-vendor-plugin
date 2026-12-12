# What does a smaller classpath buy you?

The application uses half of each SDK. We measured how long Gradle took to build it and how many libraries the compiler could see. These answer different questions.

<!-- timings -->

> **200-JAR example.** The compiler saw 100 JARs instead of 200. All 200 stayed on the runtime classpath. The bundle was 4.17 s slower than flat files on a clean build and within 0.01 s of flat files on an unchanged build.

## What a developer waits for

Times are in seconds. Flat files include the whole SDK. The manual filter and plugin bundle expose the same number of compile libraries.

### Clean build

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.76 | 1.79 | 4.22 |
| 100 | 1.81 | 1.92 | 5.17 |
| 200 | 2.02 | 1.97 | 6.19 |

### Same build, no edits

| SDK | Flat files | Manual filter | Plugin bundle |
| --- | --- | --- | --- |
| 10 | 1.61 | 1.74 | 1.73 |
| 100 | 1.65 | 1.69 | 1.71 |
| 200 | 1.68 | 1.75 | 1.68 |

## What the platform team pays per release

Package once per release. Each application can then use that delivery. The download and switch columns include a consumer build. These are separate scenarios, so do not add them together.

| SDK | Package | Package again | First download + build | Switch version + build |
| --- | --- | --- | --- | --- |
| 10 | 2.65 | 1.85 | 2.78 | 2.39 |
| 100 | 3.35 | 1.78 | 5.33 | 3.43 |
| 200 | 4.60 | 1.81 | 4.97 | 4.10 |

## Does the position of the API matter?

Each row represents five clean builds per approach. The application uses half of the SDK in each case. Differences can also reflect cache state, run order and other work on the host. A single set of results cannot establish that position caused a difference.

| SDK | API position | Compile / runtime with bundle | Flat (s) | Manual (s) | Bundle (s) |
| --- | --- | --- | --- | --- | --- |
| 10 | Beginning | 5 / 10 | 1.63 | 1.57 | 3.88 |
| 10 | Middle | 5 / 10 | 1.89 | 1.91 | 4.54 |
| 10 | End | 5 / 10 | 2.08 | 1.79 | 4.39 |
| 100 | Beginning | 50 / 100 | 1.77 | 1.84 | 4.49 |
| 100 | Middle | 50 / 100 | 1.81 | 2.10 | 5.17 |
| 100 | End | 50 / 100 | 2.23 | 1.92 | 5.96 |
| 200 | Beginning | 100 / 200 | 1.78 | 1.87 | 6.01 |
| 200 | Middle | 100 / 200 | 1.92 | 1.88 | 5.76 |
| 200 | End | 100 / 200 | 2.55 | 2.20 | 7.28 |

## How much did times vary?

The middle half of the 15 measurements for each approach falls in these ranges. Overlap is a reason to be cautious about small differences. The full raw data includes the slowest starts.

| SDK | Flat clean (s) | Bundle clean (s) | Flat repeat (s) | Bundle repeat (s) |
| --- | --- | --- | --- | --- |
| 10 | 1.63–2.21 | 3.88–5.03 | 1.49–1.99 | 1.48–1.93 |
| 100 | 1.77–2.21 | 4.64–5.96 | 1.51–1.79 | 1.52–2.08 |
| 200 | 1.78–2.42 | 5.70–6.61 | 1.45–1.82 | 1.56–1.98 |

**Test machine** · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB RAM · macOS-15.7.9-x86_64-i386-64bit-Mach-O · openjdk version "26.0.2.1" 2026-08-18 · Gradle 9.9.1

<!-- /timings -->

## Would I adopt it for faster builds?

**For speed alone, no.** On this run, flat files had the lowest clean-build median at every SDK size. Removing half of the compile JARs did not halve build time. The manual filter also produced clean times close to flat files. The cost of the bundle comes with work those two builds do not perform.

For a team that keeps developer caches between builds, the repeat column is the better starting point. For a CI worker that starts from scratch on each job, look closely at the clean and first-download columns. Measure both with your own SDK before setting a CI budget.

The 200-JAR bundle took longest in the end workload, but the flat build also slowed down in that workload. The times do not show that placing a library earlier makes a build faster. The same caution applies to the first download, where the 200-JAR run happened to finish faster than the 100-JAR one.

## Why less on the classpath can still take more time

**The compiler does not read every byte of every JAR.** This small app calls a limited API. A shorter list of files can make little difference to the work Java has to do. Starting Gradle, configuring the project and resolving dependencies still take time.

**A fresh delivery has extra steps.** The benchmark loads the plugin from the local checkout as an included Gradle build. A published plugin may have a different setup cost. The bundle build checks the ZIP against its trusted checksum, unpacks it and resolves the generated repository. The file builds start with the libraries already on disk. A clean comparison shows what a developer experiences in each setup. It cannot isolate the cost of verification alone.

**An unchanged build can skip work.** Gradle can reuse task outputs and configuration when inputs have not changed. The repeat column measures that case. It does not predict the time to compile an edited source file.

**Manual filtering can work well.** In this test it has a correct list ready to use. We did not time the work to review and update that list after an SDK change. The manual case re-evaluates it on every build with configuration caching off. A hand-maintained solution that caches its configuration may behave differently.

## What to take to an architecture review

If the goal is faster compilation, repeat the test on your own application. Include a normal code edit and a clean CI worker. Tiny differences between medians can come from background work on the machine.

If the goal is to keep extensions off private implementation libraries, count which dependencies disappear from the compile classpath. Ask how often teams currently repeat that review. The plugin gives them a shared rule and a [report they can inspect](why.html). This experiment did not measure staff hours or prevented incidents.

## How to read and repeat the experiment

- Each SDK size has three workloads. The application directly calls code in 50% of the JARs. The same application source and delivery are used for all three approaches within a workload.
- Each condition runs five times per workload. The main tables show the median of all 15 times at each size. The detailed table shows the median of each group of five. Lower times are faster. Counts are checked during the run.
- **Clean** removes project outputs, configuration cache and unpacked copies. Build-cache reads are disabled. The Gradle daemon and downloaded dependencies can stay warm. **Repeat** requests the build cache with source unchanged.
- The synthetic Java 17 libraries contain small classes, linked dependencies, embedded Maven metadata, duplicate classes and 32–256 KiB of resource data each. No remote identification is needed. A real SDK with large APIs or missing metadata can cost more to analyse.
- Times include the Gradle wrapper. The distributor column combines analysis, checks, the software inventory, HTML report and packaging. First downloads use a separate loopback HTTP server with a pinned SHA-256. There is no internet latency or TLS handshake. Do not subtract these separate trials to estimate transfer speed.
- The version change switches to a second prebuilt ZIP of the same libraries. It excludes Git checkout, release preparation and the work of fixing incompatible code.

From the checkout root on Linux or macOS with a JDK and Python 3.9+ run

```sh
export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"
python3 benchmarks/run.py && python3 benchmarks/download.py && python3 benchmarks/render.py
```

With dependencies cached, add `--offline` to the first command. For a quick check use `python3 benchmarks/run.py --smoke`. The smoke run writes to build/smoke and leaves published results alone.

[Raw build times]($repo/blob/main/benchmarks/results.json) · [Raw downloads]($repo/blob/main/benchmarks/download.json) · [All medians]($repo/blob/main/benchmarks/results.md) · [Runner]($repo/blob/main/benchmarks/run.py)
