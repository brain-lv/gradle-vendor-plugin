# What does a Gradle vendor SDK build cost?

Run `python3 benchmarks/run.py` from the checkout root on Linux or macOS with
Python 3.9+ and a JDK. After priming Gradle, add `--offline`. The PR smoke
test uses `--smoke` for one ten-JAR cycle in build/smoke.

## Workload

Seed 42 selects 32–256 KiB of resource data per JAR. Each Java 17 class
calls the preceding library in a method body. Every module embeds a POM
with the same edge, so no Maven Central identification is required.
Two JARs also copy an earlier class. This stresses resolution and archive I/O.
It does little bytecode work compared with a large real SDK.

Five separate wrapper invocations per condition are timed end to end.
Each cycle clears project build outputs, the configuration cache and the
unpacked SDK. Clean tasks disable build-cache reads. Repeat tasks request
the build cache and reuse eligible configuration. The manual baseline
selects a known filename during configuration each time, so that comparison
includes the cost of disabling configuration reuse. The runner leaves the daemon, dependency
cache and included plugin outputs in place. The consumer source stays unchanged.

Packaging measures identification, inference, checks, SBOM, ZIP and HTML
report together. Each consumer compiles the same class and resolves both
classpaths. The plugin reads a local ZIP with a SHA-256 pin. Switch measures
changing the pin and version to a second prebuilt distribution of the same
libraries. Neither includes remote transfer, manual onboarding or Git checkout.
Local Maven export and separate phase timings are outside this run.

[Runner]($repo/blob/main/benchmarks/run.py)

<!-- timings -->

Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz, 16.0 GiB RAM, macOS-15.7.9-x86_64-i386-64bit-Mach-O, openjdk version "26.0.2.1" 2026-08-18, Gradle 9.9.1

| SDK | Operation | Median seconds | Compile/runtime |
|---|---|---|---|
| 10 | package clean | 9.266 | — |
| 10 | package repeat | 5.173 | — |
| 10 | flat clean | 5.459 | 10/10 |
| 10 | flat repeat | 5.439 | 10/10 |
| 10 | manual clean | 5.412 | 1/10 |
| 10 | manual repeat | 5.588 | 1/10 |
| 10 | plugin clean | 15.810 | 1/10 |
| 10 | plugin repeat | 5.595 | 1/10 |
| 10 | switch | 8.767 | — |
| 100 | package clean | 10.345 | — |
| 100 | package repeat | 5.295 | — |
| 100 | flat clean | 6.597 | 100/100 |
| 100 | flat repeat | 5.983 | 100/100 |
| 100 | manual clean | 5.779 | 1/100 |
| 100 | manual repeat | 6.037 | 1/100 |
| 100 | plugin clean | 16.771 | 1/100 |
| 100 | plugin repeat | 6.029 | 1/100 |
| 100 | switch | 10.021 | — |
| 200 | package clean | 11.549 | — |
| 200 | package repeat | 6.272 | — |
| 200 | flat clean | 6.482 | 200/200 |
| 200 | flat repeat | 5.895 | 200/200 |
| 200 | manual clean | 6.204 | 1/200 |
| 200 | manual repeat | 5.784 | 1/200 |
| 200 | plugin clean | 19.578 | 1/200 |
| 200 | plugin repeat | 5.962 | 1/200 |
| 200 | switch | 11.553 | — |

| SDK | First download and build (s) |
|---|---|
| 10 | 7.862 |
| 100 | 10.153 |
| 200 | 12.631 |

<!-- /timings -->

## First download

After the main run, `python3 benchmarks/download.py` measures a fresh
loopback HTTP GET, SHA-256 verification, unpack and clean consumer build.
The temporary test server binds only to 127.0.0.1. The HTTP opt-out keeps
the configured pin enforced. Each run checks that a GET actually occurred.
This is a local transfer with no TLS or WAN latency.

Reproduce all tables from the checkout root in one shell command

```sh
python3 benchmarks/run.py && python3 benchmarks/download.py && python3 benchmarks/render.py
```

[Offline observations]($repo/blob/main/benchmarks/results.json) ·
[Loopback observations]($repo/blob/main/benchmarks/download.json)

The download trials ran separately under different load, so their times
cannot be subtracted from the local ZIP trials to estimate transfer cost.
The recorded offline run overlapped other Java builds on a busy machine.
It includes daemon restarts and included-build recompilations during the first 10 and 100 JAR cycles.
Interpret the medians as observations on this host. Compare classpaths
before drawing conclusions about developer time or infrastructure costs.
