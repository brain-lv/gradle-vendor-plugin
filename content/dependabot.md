<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Dependabot can finally see inside your vendor SDK

A local file collection alone provides no Maven identity. Even a name and version from flatDir may lack the real group. GitHub needs identified packages and a submitted graph. Enable dependency graph and Dependabot alerts in repository security settings. Check the coordinates before sending inventory to GitHub, particularly private names and vendor forks.

## Application repository

Use this workflow in a trusted root Gradle application with a wrapper. Grant access to the SDK through your normal CI configuration. Keep write permission away from untrusted pull request code.

```yaml
name: Application graph
on:
  push:
    branches: [main]
  schedule:
    - cron: '17 4 * * 1'
permissions:
  contents: write
jobs:
  graph:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
        with:
          persist-credentials: false
      - uses: gradle/actions/dependency-submission@8da46b539cd8fe6ab27ca75128919a18d757604c # v6.4.1
        with:
          additional-arguments: --no-configuration-cache
```

Inspect [the action inputs](https://github.com/gradle/actions/blob/main/dependency-submission/action.yml) if the application has a different build root. Confirm the resolved components in **Insights → Dependency graph**. Check **Security → Dependabot alerts** for matching known advisories on the default branch. For [dependency review](https://docs.github.com/en/code-security/supply-chain-security/understanding-your-software-supply-chain/about-dependency-review) on bundle upgrade PRs supply snapshots for both base and head commits via a trusted workflow. Main and scheduled runs alone cannot show a PR's new graph.

## Packaging repository

Copy [snapshot.jq](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/gradle/tools/snapshot.jq) into gradle/tools/. This [snapshot API](https://docs.github.com/en/rest/dependency-graph/dependency-submission) adapter treats each packaged Maven component as a direct runtime inventory item and keeps links between included components. It omits entries without package URLs, including [Maven exclusions and vendor-private JARs](maven-verification.md#keep-vendor-jars-local). A separate Gradle submission can still expose those names. Review synthetic and private coordinates before enabling. Use a distinct correlator per distribution. Submit before promotion and **wait for review**. A successful upload does not certify the release.

```yaml
name: SDK graph
on:
  push:
    branches: [main]
  schedule:
    - cron: '37 4 * * 1'
permissions:
  contents: write
jobs:
  inventory:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
        with:
          persist-credentials: false
      - run: ./gradlew generateVendorSbom
      - run: jq -ef gradle/tools/snapshot.jq build/vendor/vendor-sbom.cdx.json > snapshot.json
      - run: gh api --method POST "repos/$GITHUB_REPOSITORY/dependency-graph/snapshots" --input snapshot.json
        env:
          GH_TOKEN: ${{ github.token }}
```

## Local evidence

Run from this checkout on JDK 17 with jq. No submission takes place.

```sh
./gradlew sampleSimple
./gradlew -p samples/01-simple/build/app dependencies --configuration runtimeClasspath
GITHUB_SHA=$(git rev-parse HEAD) GITHUB_REF=$(git symbolic-ref HEAD) GITHUB_RUN_ID=local jq -ef gradle/tools/snapshot.jq samples/01-simple/build/sdk/build/vendor/vendor-sbom.cdx.json > build/snapshot.json
jq '.manifests[].resolved[].package_url' build/snapshot.json
```

Sample 01 asserts that the application resolves `commons-io:commons-io:2.15.1` and `org.apache.commons:commons-lang3:3.14.0` through its single client bundle. The local distributor snapshot includes `pkg:maven/commons-io/commons-io@2.15.1` and `pkg:maven/org.apache.commons/commons-lang3@3.14.0` plus the synthetic demo API. This proves local Gradle visibility and snapshot generation. The hosted action's filtering, upload and any alerts must be verified on GitHub.

## Respond to an alert

1. Confirm the actual bytes and affected version with the vendor. Prefer a new tested delivery.
2. If necessary, apply a reviewed [patcher step](patcher.md), rebuild and test all extensions.
3. For an explicit override, document the reason and removal plan, run [clash checks](consumer.md), inspect both classpaths and repeat integration tests. Silently swapping a transitive JAR can break the vendor-tested combination.
4. If accepting risk, record the dismissal reason, owner, evidence and a review expiry in your tracker.

## Updating the bundle

[GitHub's Gradle support](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories) covers explicit declarations in build.gradle(.kts), gradle/libs.versions.toml and supported gradle.lockfile updates. An alert for an undeclared transitive JAR has no editable declaration for a security PR. Neither `vendor.properties` nor `vendor.bundle("client")` tells Dependabot how to upgrade the ZIP.

For a published Maven bundle with accessible metadata, declare `implementation("demo.sdk.bundle:client:1.0")` or put `client = { module = "demo.sdk.bundle:client", version = "1.0" }` under `[libraries]` and use `implementation(libs.client)`. Adapt coordinates and [registry secrets](https://docs.github.com/en/code-security/dependabot/working-with-dependabot/configuring-access-to-private-registries-for-dependabot) for Artifactory, Nexus or GitHub Packages. This example allows patch updates only.

```yaml
version: 2
registries:
  sdk:
    type: maven-repository
    url: https://packages.example.org/maven
    username: ${{secrets.SDK_USER}}
    password: ${{secrets.SDK_PASSWORD}}
updates:
  - package-ecosystem: gradle
    directory: /
    schedule:
      interval: weekly
    registries: [sdk]
    ignore:
      - dependency-name: "demo.sdk.bundle:client"
        update-types: ["version-update:semver-major", "version-update:semver-minor"]
```

A changed ZIP requires a new trusted SHA-256 pin. A stable signing key can validate successive signed ZIPs without a pin edit. Signing only removes that obstacle. For a Dependabot version PR you still need a parseable version and reachable registry, and any ZIP selection must follow that version. A separate Maven dependency does not update the consumer's ZIP settings.

### Community Renovate configuration to test

For adjacent version and hash lines and a trusted release feed returning `{"releases":[{"version":"…","digest":"…"}]}` with the **raw ZIP SHA-256** as digest, try this [regex manager](https://docs.renovatebot.com/modules/manager/regex/) with a [custom datasource](https://docs.renovatebot.com/modules/datasource/custom/). Test digest replacement in a dry run, require review of both fields and verify provenance independently.

```json
{
  "customDatasources": {
    "sdk": {"defaultRegistryUrlTemplate":"https://packages.example.org/sdk/releases.json","format":"json"}
  },
  "customManagers": [{
    "customType":"regex",
    "managerFilePatterns":["/(^|/)vendor\\.properties$/"],
    "matchStrings":["vendor\\.version=(?<currentValue>[^\\s]+)\\r?\\nvendor\\.sha256=(?<currentDigest>[a-fA-F0-9]{64})"],
    "depNameTemplate":"vendor-sdk",
    "datasourceTemplate":"custom.sdk",
    "versioningTemplate":"loose"
  }]
}
```

## Future offline advisory checks

A separate opt-in task could batch verified Maven package URLs against OSV and check newer release metadata separately. Cache timestamped results by source and version, distinguish stale or unavailable data from clean results, redact private coordinates and gate confirmed findings only in strict mode. No advisory service runs in this plugin.
