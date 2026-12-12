# Enterprise preset

From the checkout root with JDK 17+, Python 3.9+ and first-run access to Gradle and Maven Central

```sh
python3 samples/run.py 02
python3 samples/run.py 02 --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Inspect the server bundle, runtime-only helper, licence policy and build/sdk/build/vendor/vendor-sbom.cdx.json. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.

## Can an extension depend on an internal helper?

After building sample 02, run `python3 samples/boundary.py` from the repository root.
The same accidental reference compiles with flat files and fails against the
filtered client bundle. This middle failure is expected. The corrected
extension calls the public API and loads the helper at runtime. Expect
`Extension boundary verified.` The experiment uses separate projects under build/.
