<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Developing the plugins

[← Back to the README](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md)

## Gradle wrapper tasks

Run these commands from the checkout root. Use a full JDK 17 or newer.
The plugin build uses a Java 17 toolchain. Install JDK 17 alongside
JDK 21 when reproducing the Java 21 measurements. In PowerShell replace
`./gradlew` with `.\gradlew.bat`. The first run downloads dependencies.

| Command | Result |
|---|---|
| `./gradlew sampleSimple` | Build and pin the demo ZIP, run the app and print the HTML report URL |
| `./gradlew sampleEnterprise` | Run the strict client/server delivery |
| `./gradlew sampleBoundary` | Build the enterprise demo, reject the accidental import and run the repaired app |
| `./gradlew samplePatched` | Apply three steps and check the simulated upgrade |
| `./gradlew samples` | Run all the above |
| `./gradlew benchmarkSmoke` | One 10-JAR trial, profile and transfer under `build/smoke` |
| `./gradlew benchmarkScale benchmarkRender` | Measure 200 JARs, the local binary, 20 subprojects and SDK changes. Write `build/benchmarks/scale.json` and refresh the tables |
| `./gradlew benchmarkFull` | Replace `build/benchmarks/results.json` and `build/benchmarks/download.json`, then regenerate tables |
| `./gradlew benchmarkBuilds` | Measure the build matrix and profiles only |
| `./gradlew benchmarkDownloads` | Repeat transfers from existing `benchmarkBuilds` fixtures |
| `./gradlew benchmarkRender` | Render local observations under build/benchmarks |
| `./gradlew benchmarkCheck` | Validate pinned observations and generate the site tables |
| `./gradlew siteBuild` | Check links, headings and metadata and build `build/pages` |
| `./gradlew sitePreview` | Build and serve at http://127.0.0.1:8000/ until Ctrl+C |
| `./gradlew releaseNotes` | Read `PR_BODY` and write `build/release-notes.md` without publishing |

Use `./gradlew tasks --group "Vendor development"` to list the tools.
The tasks use Gradle's bundled Groovy and the JDK. The site uses CommonMark
with table support, verified by Gradle. No separate scripting runtime is required.

The generated projects include a copy of the plugin sources in
`build/tools/checkout` to avoid competing with the running build for locks.
Run the wrapper task again after editing plugin sources to refresh that copy.
The benchmark times individual wrapper calls and excludes fixture generation.
For a comparable run, set `JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2`.
The original published run predates this runner migration. The seeded payload
generator changed, so regenerated synthetic files can differ byte for byte.

With warm caches, append `--offline` to sample tasks or `benchmarkBuilds`.
Offline smoke skips the fresh HTTP transfer. Gradle requires online mode
even for a new loopback URL. Use `benchmarkDownloads benchmarkRender`
after a full offline build run. Keep the fixtures until transfers finish.

## Running plugin tests

```
./gradlew test                          unit tests, and the Groovy and Kotlin DSL tests on the Gradle that builds the plugin
./gradlew integrationTest               the same DSL tests plus the full pipeline, on Gradle 8.11 (the oldest supported),
                                        the latest Gradle 8 and Gradle 9
./gradlew check                         both of the above (check -x integrationTest skips the Gradle matrix)

```

This build itself runs with Isolated Projects, which also turns on the configuration cache (`gradle.properties`); keep `build.gradle.kts` free of cross-project access and of lambdas that capture script values. The SonarQube plugin does not support it yet: `sonar` runs, but its configuration cache entry is discarded. The tests cover the Groovy and Kotlin DSL, Isolated Projects for all three plugins and the configuration cache, and the integration tests run on pinned Gradle versions: 8.11.1, the oldest the README promises, and the latest Gradle 8 and 9 (currently 8.14.9 and 9.9.4). Raise the 8.11.1 pin only together with the minimum in the README and in `GradleSupport`. A Gradle deprecation warning fails these runs.

```
./gradlew integrationTestGradle9 -PintegrationGradle9=9.9.4            another version (same for integrationGradle8 and integrationGradleMin)
./gradlew integrationTest -PintegrationGradleHome8=/opt/gradle-8.14.9 \
                          -PintegrationGradleHome9=/opt/gradle-9.9.4   installed distributions instead of a download
./gradlew integrationTest -PintegrationWarningMode=all                 print deprecations instead of failing on them
```

The tests build their own jars and vendor folders, so they need nothing but the Gradle distributions (and, apart from `VendorPluginEndToEndTest`, no Maven repository).

Every Monday the workflow `Gradle preview` runs the integration tests on the next Gradle: the release candidate, when there is one, and the nightly. A failure there is a warning of a change that is coming, before users meet it. Start it by hand from the Actions tab to try a new nightly at once.

## How long a large SDK takes

```
./gradlew benchmark                                        1000 jars of 20 classes each
./gradlew benchmark -PbenchmarkJars=5000 -PbenchmarkClasses=50
```

It builds a synthetic SDK, runs `generateVendorIvyRepo` once on fresh jars and once more with `--rerun-tasks`, when the scans come from the cache, and prints both times. They are also written to `build/reports/benchmark/vendor-benchmark.txt`. It is not part of `check`, because the times depend on the machine. Compare them before and after a change to the scanner, the graph or the caches.

## Updating dependencies

Every dependency of the build is checked against the SHA-256 checksums in `gradle/verification-metadata.xml`. After changing a version, update the checksums with:

```
./gradlew -p gradle/maintenance updateVerificationMetadata
```

The separate maintenance build can start before a new root plugin is trusted.
It generates metadata in a scratch checkout with an empty Gradle home,
checks existing artifact hashes and replaces the tracked XML only on success.
To compare an XML file without updating anything, run
`./gradlew -p gradle/maintenance checkVerificationMetadata -Pcandidate=/absolute/path/to/metadata.xml`.

Dependabot proposes updates every Monday, at the earliest 7 days after a release. For its pull requests the workflow `Dependabot verification metadata` runs the same script, commits the new checksums to the pull request and starts CI on that commit. Review the release notes of the update before merging.

## Releasing

A release starts from a pull request into `main` that changes `pluginVersion` in `gradle/version.properties`:

1. Set `pluginVersion` in [gradle/version.properties](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/gradle/version.properties), using one line such as `pluginVersion=5.0.0`. The plugin build, Pages, publication workflows and standalone access check use this value even in a checkout without tags.
2. Open the pull request. Its title becomes the title of the GitHub release and its description becomes the release notes, so write them for the people who use the plugins.
3. While the pull request is open, the `Release / check` job says whether merging it releases. It fails when merging would release and the description is empty.
4. Merge. The workflow `Release` runs `./gradlew check publishPlugins` on the merge commit in the `plugin-portal` environment, and after a successful publish creates the tag `v<version>` and the GitHub release.

Merging does not release when the version already has a tag `v<version>`, when it ends with `-SNAPSHOT`, or when the pull request has the label `no-release`. To change the notes after the release, edit the GitHub release.

A release created by hand in the GitHub UI still publishes through the workflow `Publish to Gradle Plugin Portal`; its tag must match the version in `gradle/version.properties`.

The pull request template has a "Release notes" section to write them in.

Sign the commits with your own GPG or SSH key, so GitHub shows them as Verified:

```
git config --global gpg.format ssh
git config --global user.signingkey ~/.ssh/id_ed25519.pub
git config --global commit.gpgsign true
```

Then add the same public key on GitHub under Settings, SSH and GPG keys, as a Signing key. A squash merge made on GitHub is signed by GitHub.

Repository settings that make this safe:

- Require the `Release / check` and CI jobs as status checks on `main`, so a release can only come from a green pull request.
- Give the `plugin-portal` environment required reviewers if every publish should wait for an approval.

## Pages and plugin publication

The plugin repository owns the Gradle tasks. Only Markdown, assets, raw results, a version file and licensing metadata belong on the independent documentation branch. The version, branch and full Git commit in `gradle/version.properties` form one release record. Never point a release at a moving branch tip.

1. For a new release line, branch from the previous documentation branch. Set `pluginVersion` in the docs checkout to match the plugin. Update the examples and reference. For a correction keep the same version.
2. Run `./gradlew docsPreview -PdocsDir=../gradle-vendor-plugin-docs` in the plugin checkout. This local preview is separate from the pinned build. Do not edit the generated copies under `build/`.
3. Commit the documentation. Copy its full `git rev-parse HEAD` into `documentationCommit`, set `documentationRef` to the corresponding `docs/major.minor` branch, then run `./gradlew docsCheck`. Publish that branch before opening the plugin PR. Keep pinned commits reachable.
4. Require the documentation job in branch protection. It checks the exact revision, property reference, examples and site against the PR code, without requiring the new Portal release. After publication the deployment verifies all four Portal markers and the implementation JAR. A failed gate leaves the previous site live. Rerun Pages from main after delayed approval or for a same-version correction.
5. For an older release, check out its plugin tag and run `./gradlew docsPreview`. The plugin tag pins its original documentation. A clean clone needs Git and network access on first use. Offline builds can use a local docs branch or a previously fetched revision.

Run `./gradlew benchmarkFull benchmarkScale` separately from other tests. Review the JSON under `build/benchmarks/` and copy approved results into the documentation branch's `data/` before pinning. Timings are never taken from a developer's unreviewed output in a Pages release.

## Compare consumer performance

Use JDK 21 with the Java 17 toolchain installed. Run `./gradlew benchmarkScale benchmarkRender benchmarkCheck`. The task builds the shaded consumer JAR into a local Maven layout under `build/`. No publishing credentials or global Maven installation are required. Use `--offline` when the wrapper and project dependencies are cached. Run separately from tests or other benchmarks to avoid resource contention. The regular `benchmarkFull` matrix and this scale experiment have separate JSON files.

For an optional matched comparison, build a **trusted** earlier commit with the same version. The following commands reproduce the baseline used for the initial comparison on macOS or Linux. Use a fresh output directory and keep the two builds on the same JDK.

```sh
export JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=2
mkdir -p build/scale-before-2a57212
git archive 2a57212 src/main gradle build.gradle.kts settings.gradle.kts gradle.properties LICENSE | tar -x -C build/scale-before-2a57212
./gradlew -p build/scale-before-2a57212 shadowJar --offline --max-workers=1
./gradlew benchmarkScale benchmarkRender benchmarkCheck -PbenchmarkBaseline=2a57212 --offline --max-workers=1
```

The runner resolves the two JARs from separate file repositories. Each trial alternates the order of the main contenders. The second workspace always runs after the first. Single-project trials clear project outputs, configuration and project-local SDK extraction. Multi-project trials keep extracted SDKs, clear project outputs and configuration at the start of each trial and disable build-cache reads throughout. The three release archives differ in SDK version and the two library edits described in the results. Times include wrapper startup. Do not compare these samples directly with the earlier three-position matrix.

## Release checklist

- [ ] Choose one version for all four IDs. Reserve a major version for incompatible defaults. The target for all four plugins is **5.0.0**. Confirm `pluginVersion` in `gradle/version.properties` before release.
- [ ] Check descriptions, tags and configuration-cache declarations in all four plugin declarations. Run the compatibility matrix, README demo and sample checks.
- [ ] Review the release workflow and version before merging. The single publication produces the common implementation JAR and four markers that depend on it. Verify the implementation first, then [patcher](https://plugins.gradle.org/plugin/lv.brain.vendor-patcher) and [distributor](https://plugins.gradle.org/plugin/lv.brain.vendor-distributor), then [consumer-project](https://plugins.gradle.org/plugin/lv.brain.vendor-consumer-project) and [consumer](https://plugins.gradle.org/plugin/lv.brain.vendor-consumer). Hold the announcement until all four pages show the same release and keywords.
- [ ] In a fresh checkout run `./gradlew -p samples/plugin-access-check checkPluginAccess --refresh-dependencies` after publication. Use `-PpluginVersion=...` only to test a different release. This sample has no included build. Its settings resolve all four markers and the task checks the implementation JAR.
- [ ] Update the README, guides, sample default and site together after the smoke test succeeds.

## Reproduce the CI matrix

Install JDK 17 for compilation and the selected runtime. Use
`./gradlew check -PintegrationJava=17` or `./gradlew check -PintegrationJava=21`.
The property selects the TestKit integration test launcher. Compilation and
the default unit test task stay on Java 17. See [CI](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/.github/workflows/ci.yml)
for each OS job. The benchmark workflow is manual for full runs and executes
a smoke workload on branch pushes and pull requests.

## Maintainer launch checklist

- [ ] Review the [release checklist](#release-checklist) before merging. Hold the release until the migration and all runner results have been reviewed.
- [ ] After merge, select GitHub Actions under Settings → Pages. Check Home, the demo, report and guides on the public URL.
- [ ] Publish all four plugins together and run the clean Portal smoke test above. Check the public versions before sharing links.
- [ ] Confirm Latvian tax treatment with an accountant. Complete GitHub Sponsors and/or Ko-fi enrolment, including identity and payout setup. Verify each public profile before uncommenting its entry in [FUNDING.yml](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/.github/FUNDING.yml). Replace the Ko-fi placeholder with the confirmed handle. Enable Sponsorships under Settings → General → Features and test the Sponsor button signed out.
- [ ] Record the [demo](demo.md). Check links in each posting format. Publish the article, Show HN and community announcements only after the public demo works. Submit list entries according to each community’s rules.

## Owner-only Portal publishing

In brain-lv/gradle-vendor-plugin, only edgars-grinvalds (GitHub ID 729174) can initiate or rerun publication.
Stable PR releases require the owner to author and merge a same-repository PR into main. Manual stable
releases must be published by the owner. Public CI remains available to contributors.

Once Publish Beta is on main, successful owner-run PR CI triggers a public beta for an open, ready,
owner-authored same-repository PR into main. Add `no-beta` before CI finishes to skip it.
The `no-release` label controls stable releases separately. To publish again after green PR CI,
choose **Actions → Publish Beta → Run workflow → main** and enter the PR number.
Forks, bots, other users and stale commits cannot qualify. If GitHub omits the PR association,
the workflow fails closed. Check the CI run and PR head before retrying.

Start with a numeric X.Y.Z in gradle/version.properties. Only the runner checkout changes to
`X.Y.Z-beta.PR.RUN.ATTEMPT`. Use the exact version in the run summary for all four plugins.
These are public Portal versions. No beta tag, GitHub release or Pages deployment is created.
If Portal indexing takes longer than the verification retries, rerun only the failed verification job.

Keep publishing and signing secrets exclusively in the plugin-portal environment. Protect main,
workflow changes and release tags. For account-level enforcement even if another writer edits a workflow,
select only edgars-grinvalds as required environment reviewer, allow self-review and disable administrator
bypass. This adds an approval before publication. Review the exact candidate SHA and build scripts
before approval because Gradle executes that code with publishing credentials.
