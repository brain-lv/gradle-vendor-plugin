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

## Upgrade and choose a reference

`packageVendorDistribution`, slim packaging and `vendorReport` now run `verifyVendorAgainstMaven`. Review outbound access before upgrading. The default is warn and Maven Central. Use your trusted Maven repository root, not an Artifactory search API or a web UI.

```properties
vendor.verify.repository=https://repo.maven.apache.org/maven2
vendor.verify.mode=warn
# Instead choose one proxy root
# vendor.verify.repository=https://packages.example.org/artifactory/maven-central
# vendor.verify.repository=https://packages.example.org/repository/maven-central
```

The new URL takes precedence over `vendor.mavenCheck.url`. Requests use the Maven layout for the main JAR. A proxy verifies what the proxy serves. Confirm it mirrors the intended upstream without local replacement artifacts. For Basic authentication supply `VENDOR_VERIFY_USERNAME` and `VENDOR_VERIFY_PASSWORD` in the CI secret store or `vendor.verify.username` and `vendor.verify.password` in your personal Gradle properties. Use HTTPS with the final URL, without credentials or a query in it. Authenticated requests do not follow redirects. See [JVM proxy settings and additional trust roots](distributor.md#behind-a-company-proxy).

## Keep vendor JARs local

If you already assign groups by filename, add a licence to the same rule and list the licences to keep local once. No second filename list is needed.

```properties
vendor.rule.1=^(acme-.*)-([0-9].*)[.]jar$ -> com.acme license=LicenseRef-Contract
vendor.rule.2=^(partner-.*)-([0-9].*)[.]jar$ -> org.partner license=LicenseRef-Contract
vendor.maven.excludeLicenses=LicenseRef-Contract
```

For example, `acme-client-2.0.jar` becomes `com.acme:acme-client:2.0` when it lacks Maven coordinates. Assign only licences confirmed by your supplier. A rule supplies a missing licence to the local policy, HTML report and SBOM. Embedded licences stay authoritative for those checks. For privacy, **any** matching local declaration or rule licence blocks Maven requests, even if a POM supplies different coordinates or a rule says `vendor-public`. A licence available only from a remote POM cannot prevent the first request.

Use comma-separated names or SPDX identifiers. Matching ignores case, supports `*` and checks normalized names, like the local licence policy. For example, `vendor.maven.excludeLicenses=LicenseRef-*,Proprietary`. Exclusion never grants permission to use a licence. The existing `vendor-private` origin always blocks requests by itself.

### Optional filename and coordinate exclusions

Set the following in the distributor's `vendor.properties` **before the first lookup**. Replace the example names with your own.

```properties
vendor.maven.exclude=acme-*.jar,com.acme:*,com.acme.*:*,org.example:private-*
```

| Pattern | What stays local |
|---|---|
| `acme-*.jar` | Matching filenames in any folder, even when the embedded coordinates are different |
| `com.acme:*` | All artifacts in this exact group |
| `com.acme.*:*` | All subgroups |
| `org.example:private-*` | Only matching artifact names in that group |
| `*:internal-api` | That artifact in any group |

Patterns are case-sensitive. Only `*` is a wildcard. Match the filename including `.jar` or the group and artifact without a version. Any match blocks Maven verification, even in strict mode. The local report lists skipped modules. Unlike `vendor.exclude`, this keeps the files in the SDK, local dependency graph and licence checks.

The same filter runs **before** optional `vendor.identify` searches. With an unknown group the recognizer conservatively blocks a search when the locally inferred artifact matches. A rule like `com.acme:*` therefore blocks searches for all ungrouped JARs. Use filename patterns for renamed or opaque files whose intended coordinates cannot be inferred locally. For sensitive deliveries leave `vendor.identify=off` unless you have reviewed the remaining files.

If a matching `vendor.rule.N` declares `vendor-private`, that classification now applies even when a POM supplies the coordinates. Existing private-origin licence handling applies. For both kinds of exclusion, the SBOM retains local identity and hashes but omits the Maven package URL. The supplied snapshot converter skips these entries. The raw SBOM, build logs, reports and a consumer's independently submitted Gradle graph can still contain private names. Review them before sharing.

## Public candidates

Only public candidates are requested. These include open-source and vendor-public rules, embedded Maven identities and repository matches. Mark proprietary coordinates `vendor-private` before a build. Private rules, configured fallback groups and uncertain names are skipped. The verifier sends paths derived from coordinates, never the vendor JAR. A manifest or filename alone is insufficient here. Check the skipped list and add explicit public rules where appropriate. Separate identification lookups have their own settings.

| Setting | Behaviour |
|---|---|
| `warn` | Warn for changes, repackaging and unavailable evidence. Continue packaging. |
| `strict` | Fail for differences without approval, including resource changes, or an unavailable comparison. An absent artifact (404) alone does not fail. |
| `off` | Skip artifact comparison. Optional identification searches still run if enabled. |

`vendor.strict=true` selects strict automatically. Explicit `vendor.verify.mode=warn` downgrades the artifact gate only. It preserves strict published POM dependency and licence findings. `vendor.checks.off=maven` defaults verification to off. Explicit mode wins. Consumer `vendor.verify=false` controls ZIP pin requirements separately.

### Disable both remote lookups

For a private delivery set both properties in the distributor before the first scan.

```properties
vendor.identify=off
vendor.verify.mode=off
```

The first disables coordinate searches by hash and filename. The second stops comparisons against Maven. These flags do not control Gradle dependency downloads or separate CI uploads. For mixed deliveries, [exclude private files](#keep-vendor-jars-local) and keep comparison enabled for public libraries.

## Read the evidence

Run `./gradlew packageVendorDistribution vendorReport`. Open `build/reports/vendor/index.html` and archive `build/reports/vendor-maven-check/report.json` and `report.txt` alongside the CycloneDX inventory. Strict rejection writes `failure.html` in the check folder before stopping. Inspect `.mode` and `.repository`, then `.jars[]` for coordinates, status, expected checksum, actualSha256, summary and detail. `.skipped` names out-of-scope modules. Use `--info` for per-artifact log entries.

| Status | Meaning and response |
|---|---|
| match | Published checksum matches, or the reference JAR has the same SHA-256. A SHA-1-only match is labelled as such and is weaker evidence. |
| repackaged | Different archives have equivalent entries. Confirm the packaging process. |
| differs | Compare added, removed and modified classes and resources, including embedded POMs. A checksum mismatch without a downloadable reference leaves content differences unknown. Ask the vendor for provenance. |
| not found | Check the GAV, mirror coverage and whether the artifact is private. |
| not verified | Retry online with working credentials and trust settings. Unavailable evidence cannot establish equivalence. |
| allowlisted | Check the ticket, vendor hash, reason and UTC expiry. Repeat the review before expiry. |

The task reads the original delivery before the plugin's slim or stub transformation. It tries SHA-256 then SHA-1 sidecars. When absent or different it requests the artifact and checks any available reference digest. For different archives it ignores entry order, timestamps and directory entries. Manifest comparison ignores Built-By, Build-Jdk, Build-Jdk-Spec, Created-By, Build-Time and Build-Timestamp. Other attributes, signatures, resources and bytecode still matter. Each change category shows up to ten names and an omitted count. This is a byte comparison, not a semantic code audit.

Remote release results are stored under `~/.gradle/caches/vendor-maven` by repository, artifact path and vendor SHA-256. Approvals are reapplied on every run. Snapshot releases and negative responses are not stored as verdicts. `--offline` uses a cached verdict or reports not verified. A `file:` mirror is read locally each time. If an upstream release was overwritten, clear its repository cache directory before rechecking.

## Approve a specific change

Send the vendor the original GAV, both hashes, repository and changed entry names. Request a supported release or a documented backport. Test it with your extensions. Only after review put the exact observed hash and your own ticket in distributor properties.

```properties
vendor.verify.allow=group:artifact:version|vendorSHA256|review reason|ticket|YYYY-MM-DD
```

Replace the fields including the 64 hexadecimal digits of the vendor SHA-256. Separate multiple approvals with semicolons. Do not use field separators in reasons. Approval ends at the start of the given UTC date. A new vendor hash requires a new review. Avoid blanket exemptions.

[Try the offline exercise](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/01-simple/README.md) or [respond to an advisory](dependabot.md#respond-to-an-alert).
