<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Give every team the same vendor SDK

A supplier sends a folder of JARs. Your teams need to know what changed, which libraries their code can use and what will ship. Review the delivery once, then give every Gradle project a versioned bundle.

<div class="actions"><a class="primary" href="demo.html">Run the 10-minute demo →</a><a href="why.html">Why use the plugin?</a></div>

Read the [installation guide for $pluginVersion](guide.html).

<div class="flow" aria-label="From vendor files to an application">
<div><small>01 · Patcher</small><strong>Keep local fixes</strong>Replay only the fixes you still need. Skip this step for a clean delivery.</div>
<div><small>02 · Distributor</small><strong>Review one release</strong>Inspect dependencies and licences. Package a repository and inventory in one ZIP.</div>
<div><small>03 · Consumer</small><strong>Build against a bundle</strong>Verify the ZIP, reuse the cached delivery and declare the API your project needs.</div>
</div>

[Keep client and server versions separate](alignment.html) · [Control what goes to Maven](maven-verification.html)

## What changes in a pull request?

With a shared folder, a reviewer may have to compare dozens of binary files. With a bundle, the application team can review the SDK version and checksum alongside a report of changes to the public API.

```kotlin
// Before · each project receives every JAR
implementation(fileTree("libs") { include("*.jar") })

// After · the project asks for the client bundle
implementation(vendor.bundle("client"))
```

[See the migration and rollback plan](migration.html)

## A smaller compile classpath. The full runtime.

<!-- timings -->

> **200 JARs at runtime, 100 at compile time.** The application uses half of this SDK. A manual filter and a bundle both keep the other half off the compile classpath. With a bundle, teams share the same reviewed boundary.

<!-- /timings -->

[Compare build times and trade-offs](benchmarks.html) · [Compare with Maven and fileTree](comparison.html)

## Catch an accidental dependency in code review

An extension imports a helper that the vendor never promised to support. The build passes today. The next SDK release replaces the helper, and the extension breaks.

In our sample, the filtered bundle catches that import at compile time. After the extension uses the supported API, the application still loads the helper at runtime.

[Run the extension test](why.html) · [See the licence and inventory checks](inventory.html)

## Start with the problem you have today

- **An extension broke after an upgrade.** [Trace a dependency and compare releases](why.html).
- **Security wants a list of shipped libraries.** [Review licences and the software inventory](inventory.html).
- **A build works on one machine only.** [Check the version, checksum and local overrides](security.html).
- **You need to justify a pilot.** [Measure review time and upgrade effort](managers.html).

Gradle 8.11+ · Java 17+ · Kotlin and Groovy DSL · Linux, macOS and Windows

[Plugin Portal](https://plugins.gradle.org/plugin/lv.brain.vendor-distributor) · [README]($repo/blob/main/README.md) · [Samples]($repo/tree/main/samples) · [Support this project](support.html)
