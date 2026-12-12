# Try the vendor SDK sample

From a fresh checkout with JDK 17 and Python 3.9+ on PATH, run

```sh
python3 samples/run.py 01
```

The first build fetches Gradle, plugin dependencies and two Apache Commons
libraries. Look for vendor.sha256 in the packaging log and **Hello SDK** in
the application output. Open
`samples/01-simple/build/sdk/build/reports/vendor/index.html` and compare
the generated API coordinates with Commons Lang and IO.

[Simple preset]($repo/tree/main/samples/01-simple) · [Enterprise checks]($repo/tree/main/samples/02-enterprise) · [Upgrade exercise]($repo/tree/main/samples/03-patched)
![Vendor modules report showing the API, Commons IO and Commons Lang](report.png)
