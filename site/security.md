<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Verify a vendor ZIP before unpacking

A vendor ZIP contains code that will run in your applications. Before sharing it, make sure teams can verify which delivery they received.

## Download requirements since 5.0.0

Downloads require HTTPS and a trusted checksum or signing key. Choose how your team wants to approve new deliveries.

| Method | What the release owner shares | What the application team reviews |
|---|---|---|
| SHA-256 checksum | The ZIP and its checksum through a trusted channel | The version and new fingerprint on every upgrade |
| Signature | The ZIP and a separate signature alongside it | The trusted public key and any changes to that key |

## Fix a blocked download

**Unverified ZIP** means a download could inject code. Copy the distributor's
`vendor.sha256=…` line through a trusted channel, or set
`vendor.signing.publicKey` to the trusted Ed25519 public key. Publish the
adjacent .sig when signing with `vendor.signing.key`. A configured pin or
signature must pass before extraction, including with a local ZIP.

**Unsafe ZIP transport** means switch to HTTPS. For an isolated test server
only, `vendor.allowHttp=true` permits HTTP and warns about exposed traffic.
It still requires a checksum or key. Separately, `vendor.verify=false`
permits a missing pin and warns, but still requires HTTPS.
If migrating from the preview, replace the combined opt-out with only the
exception you need. Unpinned HTTP requires both exceptions.
Remove `vendor.allowInsecureProtocol=false` for that HTTP test. Setting
allowInsecureProtocol alone no longer suffices. Never send credentials over HTTP.
Verification defaults to true. Use `vendor.<name>.verify` and `vendor.<name>.allowHttp` for named deliveries.
Unpinned `vendor.localZip` warns and prints the digest. Local directories are trusted.
For **Illegal ZIP entry outside target directory**, reject the archive and
request a clean delivery.

## Check declared licences in CI

```properties
vendor.licenses.deny=GPL-*, AGPL-*
vendor.strict=true
```

The build fails on a denied licence. Strict mode can also stop the release for missing declarations or missing classes referenced by vendor code.

[How to read the software inventory](inventory.html) · [Signing and delivery checks]($repo/blob/main/docs/delivery-checks.md)

## Check the contents before signing

[Compare the original JARs with Maven](maven-verification.html) and ask about legitimate vendor rebuilds. [Submit the dependency graph](dependabot.html) for known advisory alerts.
