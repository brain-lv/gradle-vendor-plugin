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
includes the cost of disabling configuration reuse. The daemon, dependency
cache and included plugin build stay warm. No source changes between builds.

Packaging measures identification, inference, checks, SBOM, ZIP and HTML
report together. Each consumer compiles the same class and resolves both
classpaths. The plugin reads a local ZIP with a SHA-256 pin. Switch measures
changing the pin and version to a second prebuilt distribution of the same
libraries. Neither includes remote transfer, manual onboarding or Git checkout.
Local Maven export and separate phase timings are outside this run.

[Runner]($repo/blob/main/benchmarks/run.py)

<!-- timings -->
<!-- /timings -->
