<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Enterprise preset

From the checkout root with JDK 17+ and first-run access to Gradle and Maven Central

On Windows use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew sampleEnterprise
./gradlew sampleEnterprise --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Inspect the server bundle, runtime-only helper, licence policy and build/sdk/build/vendor/vendor-sbom.cdx.json. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.

## Can an extension depend on an internal helper?

To build sample 02 and test the boundary, run `./gradlew sampleBoundary` from the repository root.
The same accidental reference compiles with flat files and fails against the
filtered client bundle. This middle failure is expected. The corrected
extension calls the public API and loads the helper at runtime. Expect
`Extension boundary verified.` The experiment uses separate projects under build/.
