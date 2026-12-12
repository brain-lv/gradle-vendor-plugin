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
