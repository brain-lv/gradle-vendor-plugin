# Verify a vendor ZIP before unpacking

A vendor ZIP contains code that will run in your applications. Before sharing it, make sure teams can verify which delivery they received.

## What changes in the next major version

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
only, `vendor.verify=false` permits HTTP and missing pins with a warning.
Remove `vendor.allowInsecureProtocol=false` for that HTTP test. Setting
allowInsecureProtocol alone no longer suffices. Never send credentials over HTTP.
Verification defaults to true. Use `vendor.<name>.verify` for named deliveries.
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
