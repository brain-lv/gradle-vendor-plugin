<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Move from fileTree in 15 minutes

1. **Minutes 0–3.** Save the existing build and dependency reports on a
   branch. Record the runtime test that exercises the SDK. Check that the
   wrapper supports Java 17 and is at least Gradle 8.11. Older builds can
   keep fileTree until the build JVM and wrapper are upgraded.
2. **Minutes 3–8.** Follow the [quick start]($repo/blob/main/README.md).
   Copy libs into the distributor's vendor folder. Run
   `./gradlew initVendorDistributor` for suggested settings on a fresh delivery
   or copy the simple preset. Review the groups before packaging.
3. **Minutes 8–12.** Run `./gradlew packageVendorDistribution vendorReport`.
   Inspect missing classes, duplicate modules and licences. Put the ZIP on
   your approved HTTPS host and commit the trusted checksum with its version.
4. **Minutes 12–15.** Apply the consumer and replace the fileTree line with
   `implementation(vendor.bundle("client"))`. Compare dependency reports
   and run the same runtime test. Allow more time for large SDKs.

**Rollback.** Revert the settings, dependency and properties changes together.
Restore the saved libs directory and repeat the original test. Keep that
directory until the new delivery has been accepted.
