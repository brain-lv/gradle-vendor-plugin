# Verify a vendor ZIP before unpacking

## Migration for the next major version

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

Distributor policy for CI

```properties
vendor.licenses.deny=GPL-*, AGPL-*
vendor.strict=true
```

Denied licences fail. Strict mode also fails unknown licences and missing classes.
