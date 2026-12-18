<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Patched preset

From the checkout root with JDK 17+ and first-run access to Gradle and Maven Central

On Windows use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew samplePatched
./gradlew samplePatched --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Inspect the patched delivery. The simulated upgrade includes the timeout fix. Expect checkVendorPatches to fail on 001 and inspect build/sdk/build/reports/vendor-patches before retiring it. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.
