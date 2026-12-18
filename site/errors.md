<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Missing class in a vendor JAR or duplicate class in a Gradle vendor SDK

![Simple delivery inventory with three JARs](report.png)

This clean sample is the starting point. For a real incident, filter the
report to entries needing attention, expand the affected module and share
a redacted screenshot. Check paths, package names and customer data first.

- **Missing class.** Check which vendor class refers to it and request the
  omitted dependency. Optional references from open-source libraries may
  only be counted. See [delivery checks]($repo/blob/main/docs/delivery-checks.md).
- **Duplicate class.** Compare runtime artifacts and align versions before
  excluding a dependency. Look for an embedded copy in the vendor SDK.
- **Unverified ZIP.** Obtain the SHA-256 from the distributor through a
  trusted channel and put vendor.sha256 in vendor.properties.
- **Unsafe ZIP transport.** Change vendor.url to HTTPS.
- **Patch already applied.** Compare the upstream change and retire the
  redundant step after checking the next delivery.

## An upgrade that includes a local fix

The patched sample produced this diagnostic on its simulated upgrade.

```text
Vendor patch step 1 of 3 failed: 001-timeout.patch
The change of this hunk is already in the file, at line 1:
```

[Repeat the exercise]($repo/tree/main/samples/03-patched) and compare the
timeout in the delivery with the first patch. Keep the replacement and
deletion steps until their changes have landed upstream too.
