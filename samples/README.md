<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Samples

A vendor delivery as it looks in practice, and an application that uses it. Both builds load the plugins from the
source of this repository.

* `vendor-sdk/`: the distributor. `acme-platform/lib` gets 15 open-source jars from Maven Central (the Spring jars
  carry no pom), `acme-platform/modules` the vendor's own `acme-core.jar`, built from source.
* `vendor-app/`: the consumer. It compiles against the vendor API only and runs with every jar.
* `plugin-access-check/`: checks that a released version of `lv.brain.vendor-distributor` can be downloaded, from
  the Gradle Plugin Portal or from your company's repository. Unlike the two above, it uses the published plugin.

```bash
./gradlew -p samples/vendor-sdk packageVendorDistribution
./gradlew -p samples/vendor-app run printVendorClasspaths
./gradlew -p samples/vendor-sdk verifyVendorAgainstMaven   # compares the jars with Maven Central
```

Both builds run with Isolated Projects (`gradle.properties`), which also turns on the configuration cache, so they show
what a build needs for it: `vendor-sdk` takes the jar of its `acme-core` project through a project dependency instead
of reading that project's tasks, and every project declares its own dependencies.

Both checks default to the branch version in [gradle/version.properties](../gradle/version.properties). Before publication, expect the Portal check to fail for that version. To check a previous release, supply `-PpluginVersion` to Gradle or a version as the first shell argument.

Is the published plugin reachable, for example through a JFrog Artifactory remote of `https://plugins.gradle.org/m2/`?

```bash
./gradlew -p samples/plugin-access-check checkPluginAccess
./gradlew -p samples/plugin-access-check checkPluginAccess --refresh-dependencies \
    -PpluginRepository=https://acme.jfrog.io/artifactory/gradle-plugins \
    -PpluginRepositoryUsername=me -PpluginRepositoryPassword=<token>
samples/plugin-access-check/check-urls.sh "" https://acme.jfrog.io/artifactory/gradle-plugins   # file by file, with curl
```

Put the password in `~/.gradle/gradle.properties` rather than on the command line. `check-urls.sh` reads credentials
from `REPO_USER` and `REPO_PASSWORD`. When the POMs are found but the jar is not, the repository does not follow the
Plugin Portal's redirect to `plugins-artifacts.gradle.org`.

In IntelliJ IDEA, open `samples/vendor-sdk`, run `packageVendorDistribution`, then add `samples/vendor-app` as a second
Gradle project (Gradle tool window, `+`).
