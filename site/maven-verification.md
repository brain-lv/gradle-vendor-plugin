<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Detect when a vendor silently changes a known library

A vendor can keep the library name and version while changing the code. Give the release reviewer the original checksum, the delivered checksum and a short list of changed classes. A backport can be legitimate. A difference alone does not establish malicious intent.

## Try a controlled change

Run `./gradlew sampleSimple`. The exercise adds one synthetic class to a separate copy of Apache Commons Lang and compares it with an untouched local reference. No vulnerability is implied. The report below is from that exercise.

![Commons Lang 3.14.0 comparison showing the added library/Helper.class, reference and vendor hashes and approval instructions](maven-diff.png)

[Run the exercise and inspect the approval]($repo/blob/main/samples/01-simple/README.md). After the first download it works offline.

## Keep private names out of Maven requests

Assign the group and licence once, then skip the same licence across your SDK.

```properties
vendor.rule.1=^(acme-.*)-([0-9].*)[.]jar$ -> com.acme license=LicenseRef-Contract
vendor.maven.excludeLicenses=LicenseRef-Contract
```
 Matching files stay in the SDK. Neither Maven search nor verification receives their names or hashes. [Choose patterns and review privacy limits]($repo/blob/main/docs/maven-verification.md#keep-vendor-jars-local).

## Decide whether to ship

| Verdict | Next step |
|---|---|
| Match | Check which digest the repository supplied. |
| Repackaged | Normalized entries match. Confirm the packaging change. |
| Differs | Ask for a change record and test the modified classes and resources. |
| Not found | Confirm the coordinates and proxy coverage. |
| Not verified | Restore access or rerun online. |
| Allowlisted | Check the reason, ticket, hash and expiry. |

Packaging warns by default. `vendor.verify.mode=strict` blocks unapproved changes and unavailable comparisons. The check reads the original delivery before generating compile stubs. Review which public coordinates may leave your network or [use an authenticated Artifactory or Nexus mirror]($repo/blob/main/docs/maven-verification.md).

[Dependabot](dependabot.html) matches known advisories to submitted versions. The Maven comparison can flag a change even when no advisory describes it. Neither check proves a library is safe.

## Keep supplier names and hashes private

Before the first scan, map private filenames to a group and a licence confirmed by the supplier. Put this example in the distributor’s `vendor.properties` and adapt the pattern to your delivery.

```properties
vendor.rule.1=^(acme-.*)-([0-9].*)[.]jar$ -> com.acme license=LicenseRef-Contract
vendor.maven.excludeLicenses=LicenseRef-Contract
```

A matching file such as `acme-client-2.0.jar` stays out of both identification searches and Maven comparisons. Other public libraries remain eligible for verification. A licence exclusion does not approve the licence for use.

For public libraries, set `vendor.verify.repository` to an approved Maven proxy. This controls comparison only. Keep `vendor.identify=off` unless you also approve a search endpoint. [Configure credentials, exclusions and fully local checks]($repo/blob/main/docs/maven-verification.md).
