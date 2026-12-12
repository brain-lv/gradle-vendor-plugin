# Use a vendor SDK folder of JARs in Gradle

Turn local JARs with no POM into a versioned Gradle dependency shared by every application.

```kotlin
// Before
implementation(fileTree("libs") { include("*.jar") })
// After
implementation(vendor.bundle("client"))
```

**Patcher** (optional fixes) → **Distributor** → versioned ZIP → **Consumer**

[Try the demo in 10 minutes](demo.html) · [Plugin Portal](https://plugins.gradle.org/plugin/lv.brain.vendor-distributor) · [README]($repo/blob/main/README.md) · [Samples]($repo/tree/main/samples)
[Support this project](support.html)
