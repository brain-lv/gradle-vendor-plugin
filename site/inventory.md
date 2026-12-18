<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# What ships in the SDK?

A [software bill of materials (SBOM)](https://cyclonedx.org/capabilities/sbom/) is an ingredient list for software. [CycloneDX](https://cyclonedx.org/) is a standard way to write that list so different tools can read it.

Suppose a security team asks whether an affected library arrived in a particular vendor release. Open the inventory for that release, search for the component and compare its version and file hash. Then check which applications deployed the release.

## Read the inventory

Run `./gradlew generateVendorSbom` in the distributor. Open `build/vendor/vendor-sbom.cdx.json`. The distributor also puts the inventory in the delivery ZIP.

| Field | What it tells you | Question to ask |
|---|---|---|
| Name and version | The library identified in the delivery | Is this the version under review? |
| SHA-256 | A fingerprint of the file | Are two copies with the same name identical? |
| Licence | The terms declared in the metadata | Is the licence allowed, missing or unclear? |
| Package URL | A standard component identifier when coordinates are known | Can our other tools recognise this component? |
| Dependencies | Links between components | Which other libraries bring it in? |

A file hash helps compare bytes. It does not establish who supplied them. [Verify the delivery](security.html) with a trusted pin or signing key.

## Turn the licence list into a release check

For example, a team that has reviewed its policy might use these distributor settings in CI.

```properties
vendor.licenses.deny=GPL-*, AGPL-*
vendor.strict=true
```

The check reads declared licences from POMs and manifests. The [SPDX licence list](https://spdx.org/licenses/) explains identifiers such as Apache-2.0 and MIT. With strict mode, a missing declaration can stop the build. JARs marked `vendor-private` are outside the licence check. Review them separately.

For a library with multiple licences, check which alternative is permitted. For incomplete metadata, review the original terms and use `verifyVendorAgainstMaven` where applicable. See the [full delivery checks]($repo/blob/main/docs/delivery-checks.md).

## Know the limits

The inventory describes the vendor delivery. An application can add more libraries or exclude files during packaging. Check the final installation too. Generating an inventory alone does not scan for vulnerabilities or settle licence obligations.

[Try the enterprise sample]($repo/tree/main/samples/02-enterprise) · [Review a release](managers.html)

## Use the same library versions in your application

When enabled, the consumer creates a version catalog with separate aliases for each bundle. In sample 01 the application uses `vendorLibs.client.commonsLang3` to request the SDK's exact Commons Lang version for its tests. The dependency follows the selected SDK without a second version number to maintain. [Enable the consumer catalog]($repo/blob/main/docs/consumer.md#use-the-sdk-version-catalog).

## Read a dependency tree

Suppose a delivery contains three JARs. The client API requires a codec, which in turn requires a parser. When the metadata establishes that chain, Gradle can show why each library is present.

```text
client bundle
└── client-api
    └── codec
        └── parser
```

The bundle lists the root. The other JARs arrive through dependencies. A separate library with no incoming edge remains a root. Shared dependencies may appear on several paths. Gradle’s `(*)` marks a subtree already shown. Run `./gradlew dependencies --configuration runtimeClasspath` and compare it with `compileClasspath` to review the boundary.

## Identify one JAR outside Gradle

Run `./gradlew recognizerJar` once in this checkout. With Java 17 or newer, run `java -jar build/libs/artifact-recognizer.jar path/to/library.jar` to print `group:artifact:version`. Recognition starts offline. An empty field means the value is unknown. [Use the library from Java or Kotlin and configure repository lookups]($repo/blob/main/docs/recognizer.md).
