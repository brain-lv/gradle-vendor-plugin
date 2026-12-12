# Developing the plugins

[← Back to the README](../README.md)

## Running plugin tests

```
./gradlew test                          unit tests, and the Groovy and Kotlin DSL tests on the Gradle that builds the plugin
./gradlew integrationTest               the same DSL tests plus the full pipeline, on Gradle 8.11 (the oldest supported),
                                        the latest Gradle 8 and Gradle 9
./gradlew check                         both of the above (check -x integrationTest skips the Gradle matrix)

```

This build itself runs with Isolated Projects, which also turns on the configuration cache (`gradle.properties`); keep `build.gradle.kts` free of cross-project access and of lambdas that capture script values. The SonarQube plugin does not support it yet: `sonar` runs, but its configuration cache entry is discarded. The tests cover the Groovy and Kotlin DSL, Isolated Projects for all three plugins and the configuration cache, and the integration tests run on pinned Gradle versions: 8.11.1, the oldest the README promises, and the latest Gradle 8 and 9 (currently 8.14.6 and 9.9.2). Raise the 8.11.1 pin only together with the minimum in the README and in `GradleSupport`. A Gradle deprecation warning fails these runs.

```
./gradlew integrationTestGradle9 -PintegrationGradle9=9.9.2            another version (same for integrationGradle8 and integrationGradleMin)
./gradlew integrationTest -PintegrationGradleHome8=/opt/gradle-8.14.6 \
                          -PintegrationGradleHome9=/opt/gradle-9.9.2   installed distributions instead of a download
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
gradle/update-verification-metadata.sh
```

It downloads everything into an empty Gradle home, adds the checksums of new versions and stops if a version that is already listed is served with a different checksum.

Dependabot proposes updates every Monday, at the earliest 7 days after a release. For its pull requests the workflow `Dependabot verification metadata` runs the same script, commits the new checksums to the pull request and starts CI on that commit. Review the release notes of the update before merging.

## Releasing

A release starts from a pull request into `main` that changes `version` in `build.gradle.kts`:

1. Set the new version in `build.gradle.kts`, for example `version = "4.1.0"`.
2. Open the pull request. Its title becomes the title of the GitHub release and its description becomes the release notes, so write them for the people who use the plugins.
3. While the pull request is open, the `Release / check` job says whether merging it releases. It fails when merging would release and the description is empty.
4. Merge. The workflow `Release` runs `./gradlew check publishPlugins` on the merge commit in the `plugin-portal` environment, and after a successful publish creates the tag `v<version>` and the GitHub release.

Merging does not release when the version already has a tag `v<version>`, when it ends with `-SNAPSHOT`, or when the pull request has the label `no-release`. To change the notes after the release, edit the GitHub release.

A release created by hand in the GitHub UI still publishes through the workflow `Publish to Gradle Plugin Portal`; its tag must match the version in `build.gradle.kts`.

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
