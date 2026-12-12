# Patched preset

From the checkout root with JDK 17+, Python 3.9+ and first-run access to Gradle and Maven Central

```sh
python3 samples/run.py 03
python3 samples/run.py 03 --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Inspect the patched delivery. The simulated upgrade includes the timeout fix. Expect checkVendorPatches to fail on 001 and inspect build/sdk/build/reports/vendor-patches before retiring it. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.
