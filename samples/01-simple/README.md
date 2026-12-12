# Simple preset

From the checkout root with JDK 17+, Python 3.9+ and first-run access to Gradle and Maven Central

```sh
python3 samples/run.py 01
python3 samples/run.py 01 --offline
```

Expect Hello SDK after checksum verification. Open build/sdk/build/reports/vendor/index.html under this directory.
Apache Commons IO and Lang (Apache-2.0) plus the locally compiled API. Inspect client coordinates. Edit vendor.properties to override the printed preset. Generated distributor and consumer projects live under build/sdk and build/app.
