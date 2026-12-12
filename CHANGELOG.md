# Changes

## Unreleased · next major

- Downloads require HTTPS and a trusted SHA-256 or Ed25519 public key.
  See [migration instructions](docs/consumer.md). Unpinned local archives
  print a digest. A configured pin remains mandatory even with the opt-out.
- Three runnable delivery presets and a reproducible classpath benchmark.

[Released versions](https://github.com/brain-lv/gradle-vendor-plugin/releases)

The intended semantic versioning policy reserves incompatible public
configuration changes for major versions. Minor releases add compatible
features and patches correct defects.
