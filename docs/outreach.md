# Maintainer drafts · hold for review

## Discovery

Suggested GitHub description — Turn a vendor SDK folder of JARs into
versioned Gradle bundles with transitive dependencies, verification and SBOMs.

Suggested topics — gradle-plugin, vendor-sdk, dependency-management, sbom,
kotlin-dsl, java. Add android only after validating Android builds.

List submission for Gradle or Kotlin build tools

- [Vendor SDK Gradle plugins](https://github.com/brain-lv/gradle-vendor-plugin) —
  Replace flat local JAR dependencies with a versioned repository, Kotlin
  and Groovy bundle accessors and a delivery report. MPL-2.0.

## 75-second recording

- 0–10 s. Show the flat libs folder and the original fileTree declaration.
- 10–30 s. Run `python3 samples/run.py 01` from the checkout. Label any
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
and run `python3 samples/run.py 01`. Open the generated report. Check that
the library names and versions match the delivery, then inspect the reasons
for each dependency. Embedded POMs are useful when present. Filename rules
and bytecode references can help fill gaps. Reflection still needs review.

Package the approved delivery once. Pin its SHA-256 in the consumer and
replace the directory with `implementation(vendor.bundle("client"))`.
Use vendor.compilePackages to select the API. Compare the runtime report
before rolling this out across applications.

Median seconds across 15 builds per size with half the SDK in use

<!-- timings -->

| SDK | Flat clean (s) | Bundle clean (s) | Flat repeat (s) | Bundle repeat (s) |
| --- | --- | --- | --- | --- |
| 10 | 1.76 | 4.22 | 1.61 | 1.73 |
| 100 | 1.81 | 5.17 | 1.65 | 1.71 |
| 200 | 2.02 | 6.19 | 1.68 | 1.68 |


<!-- /timings -->

[Measured table and methodology](../site/benchmarks.md)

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
is `implementation(vendor.bundle("client"))`. The [demo](../samples/01-simple)
builds a local ZIP. Is there a Kotlin DSL example you’d like added?

## r/gradle

If your vendor ships a directory, how do you catch missing classes before
deployment? I’m testing [a report](../site/errors.md) that ties findings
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
[Review guide](../site/managers.md)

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
