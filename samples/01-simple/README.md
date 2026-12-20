<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Simple preset

From the checkout root with JDK 17+ and first-run access to Gradle and Maven Central

Windows PowerShell

```powershell
.\gradlew.bat sampleSimple
```

Linux or macOS

```sh
./gradlew sampleSimple
./gradlew sampleSimple --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Apache Commons IO and Lang (Apache-2.0) plus the locally compiled API. Inspect client coordinates. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.

## Match the SDK version in application tests

The app enables per-bundle aliases with `vendor.catalog=vendorLibs`. Its tests request `vendorLibs.client.commonsLang3`. The sample checks the strict version in `testCompileClasspath` and reads `vendorLibs.versions.client.commonsLang3.get()`. [Use it in your project](https://brain-lv.github.io/gradle-vendor-plugin/consumer.html#use-the-sdk-version-catalog).

## Investigate a synthetic change

The same command checks Commons Lang and IO against local reference copies from the Gradle download. In a separate exercise it adds the sample's compiled `library/Helper.class` to a copy of Commons Lang 3.14.0 (Apache-2.0). The original JAR stays unchanged. This training copy is for local use only.

1. Open `build/modified/alarm.html`. Check the added class and compare both hashes. A difference can be a legitimate backport.
2. Read `build/modified/vendor.properties`. The exercise calculates the actual hash, adds a demonstration ticket, reason and expiry and enables strict verification.
3. Compare `build/modified/build/reports/vendor/index.html` and `build/modified/build/reports/vendor-maven-check/report.json`. Both record the approval. In production [review the change](https://brain-lv.github.io/gradle-vendor-plugin/maven-verification.html) before granting any exception.

The consumer also prints its resolved runtime graph. See [local snapshot generation](https://brain-lv.github.io/gradle-vendor-plugin/dependabot.html#local-evidence).
