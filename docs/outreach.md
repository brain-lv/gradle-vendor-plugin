<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Maintainer drafts · hold for review

## Discovery

Suggested GitHub description — Turn a vendor SDK folder of JARs into
versioned Gradle bundles with transitive dependencies, verification and SBOMs.

Suggested topics — gradle-plugin, vendor-sdk, dependency-management, sbom,
kotlin-dsl, java. Add android only after validating Android builds.

**awesome-gradle** · dependency management

- [Vendor SDK Gradle plugins](https://github.com/brain-lv/gradle-vendor-plugin) —
  Replace flat local JAR dependencies with a versioned repository, Kotlin
  and Groovy bundle accessors and a delivery report. MPL-2.0.

**awesome-kotlin** · Gradle Kotlin DSL

- [Vendor SDK bundles](https://github.com/brain-lv/gradle-vendor-plugin) — Use
  `implementation(vendor.bundle("client"))` to compile Kotlin extensions
  against a reviewed subset of a vendor delivery.

## 75-second recording

Use a clean checkout with JDK 17. On Windows use
`.\gradlew.bat sampleSimple`. Show the actual `vendor.sha256=` value and
**Open report** link printed by the run. Keep private directories out of frame.

- 0–10 s. Show the flat libs folder and the original fileTree declaration.
- 10–30 s. Run `./gradlew sampleSimple` from the checkout. Label any
  time cut for downloads. Show the client preset and synthetic API source.
- 30–45 s. Pause on vendor.sha256. Show the pinned consumer properties.
- 45–65 s. Open samples/01-simple/build/sdk/build/reports/vendor/index.html,
  expand the API row and point out both Apache Commons libraries.
- 65–75 s. Show the bundle line and Hello SDK. End on the demo link.

## Technical post · Our vendor gave us 200 JARs and no POMs

Imagine a delivery with 200 files and no dependency descriptors. A Gradle
fileTree can compile the application today. What tells the next developer
which libraries belong to the public API when the next delivery arrives?

Start small. Clone [the project](https://github.com/brain-lv/gradle-vendor-plugin)
and run `./gradlew sampleSimple`. Open the generated report. Check that
the library names and versions match the delivery, then inspect the reasons
for each dependency. Embedded POMs are useful when present. Filename rules
and bytecode references can help fill gaps. Reflection still needs review.

Package the approved delivery once. Pin its SHA-256 in the consumer and
replace the directory with `implementation(vendor.bundle("client"))`.
Use vendor.compilePackages to select the API. Compare the runtime report
before rolling this out across applications.

The test app calls half the SDK. Check the compile counts first. Then
compare a fresh worker with a developer rebuilding the same checkout.

<!-- timings -->

| SDK | Compile flat → bundle | Flat clean | Bundle clean | Flat repeat | Bundle repeat |
| --- | --- | --- | --- | --- | --- |
| 10 | 10 → 5 | 1.44 [1.27–1.85] | 3.42 [2.92–3.79] | 1.24 [1.20–1.45] | 1.38 [1.34–1.52] |
| 100 | 100 → 50 | 1.71 [1.66–2.17] | 4.92 [4.46–6.68] | 1.66 [1.47–1.78] | 1.70 [1.53–2.01] |
| 200 | 200 → 100 | 1.66 [1.56–2.09] | 5.23 [4.60–5.62] | 1.34 [1.22–1.51] | 1.51 [1.36–1.72] |

Times show the median [Q1–Q3] in seconds unless labelled otherwise. The brackets span the middle half of observations (IQR).

Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · macOS-15.7.9-x86_64-i386-64bit-Mach-O · openjdk version "21.0.7" 2025-04-15 LTS · Gradle 9.9.4

Bundle times use the checkout. Clean builds include verification, unpacking and repository setup. On unchanged builds the middle halves of the two timing distributions overlap at every size. The benefit is a reviewed compile boundary shared across projects.

<!-- /timings -->

[Measured table and methodology](https://brain-lv.github.io/gradle-vendor-plugin/benchmarks.html)

### When to skip it

For a standalone JAR, a file dependency may suffice. Keep an existing
repository if the supplier already publishes a usable dependency graph.
The plugins require Gradle 8.11+ and Java 17+.

The benchmark uses synthetic JARs with POMs. It cannot predict how long
a real no-POM SDK takes to identify. If your vendor publishes correct Maven
metadata, start there instead. I maintain these plugins and welcome synthetic
examples of deliveries that need better explanations.

## Show HN · hold until Pages, samples and demo are live

Show HN: Gradle bundles for vendor SDKs shipped as loose JARs

I built a way to turn an SDK folder into a versioned ZIP that Gradle can
resolve. The demo builds a fake API alongside two open-source libraries.
I’d like feedback on which dependency explanations you’d need before
accepting a new SDK. https://brain-lv.github.io/gradle-vendor-plugin/demo.html

## Gradle forum

How do you review changes in proprietary SDK folders? I maintain these
[plugins](https://github.com/brain-lv/gradle-vendor-plugin). The enterprise
sample separates compile and runtime JARs and produces a [CycloneDX](https://cyclonedx.org/) [software bill of materials (SBOM)](https://cyclonedx.org/capabilities/sbom/).
I’d particularly like feedback on configuration cache and Isolated Projects.

## Kotlin Slack #gradle

I maintain a Gradle settings plugin for SDK folders. The Kotlin accessor
is `implementation(vendor.bundle("client"))`. The [demo](https://brain-lv.github.io/gradle-vendor-plugin/demo.html)
builds a local ZIP. Is there a Kotlin DSL example you’d like added?

## r/gradle

If your vendor ships a directory, how do you catch missing classes before
deployment? I’m testing [a report](https://brain-lv.github.io/gradle-vendor-plugin/errors.html) that ties findings
to individual JARs. I maintain the project. Synthetic edge cases welcome.

## Stack Overflow templates · adapt only to a relevant question

**fileTree.** A file collection carries no transitive dependency graph.
Request Maven coordinates or publish the artifacts with reviewed POMs.
For a changing SDK folder, the vendor distributor I maintain can also
generate a repository. Verify the inferred edges against the vendor docs.

**flatDir.** Gradle's flat directory lookup does not consume your POM.
Use Maven layout and a Maven repository declaration when you have metadata.
If you only have loose JARs, one alternative is my vendor SDK plugin.

**Local JARs.** For a single standalone JAR try
`implementation(files("libs/client.jar"))`. Declare required libraries
separately. For several projects sharing an SDK, consider a versioned
repository or the ZIP-based plugin I maintain.

## LinkedIn

For Java and Android leads in the Baltics and across Europe, what evidence
does your release review require when a supplier ships binaries? I maintain
Gradle plugins that produce a dependency report, checksum and CycloneDX
inventory. Try the Java sample before assessing fit for your own build.
[Review guide](https://brain-lv.github.io/gradle-vendor-plugin/managers.html)

## Story approval worksheet

Record the approved anonymised context, delivery size, previous workflow,
measured baseline, findings confirmed by the team, remediation and time
after adoption. Obtain written approval for every figure and attribution.
Leave unpublished until approved.

## Company tier proposals for review

Recognition — an approved logo on the README and site.
Triage — recognition plus priority issue review, without a resolution SLA.
Partner — triage plus a quarterly roadmap call. Confirm capacity before offering.

## Monthly note

Month and release, Plugin Portal figures where available, GitHub visitors,
clones and star change, CI sample successes and failures, sponsor clicks
where reported, common onboarding questions and one improvement to test.
Record unavailable metrics as unknown. CI runs do not count as users.
Use aggregate platform figures only. No plugin telemetry.
