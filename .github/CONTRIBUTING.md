<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Contributing

Start with a synthetic reproduction and the smallest change that covers
both Gradle DSLs. Include a regression test, update the reference and
troubleshooting guides and keep MPL notices intact. Run `./gradlew spotlessApply`
and `./gradlew check`. See [development](https://brain-lv.github.io/gradle-vendor-plugin/development.html) and
[security reporting](SECURITY.md). Support is best effort with no response SLA.

## Compatibility targets

| Gradle | Build JVM | CI platforms |
|---|---|---|
| 8.11.1 and 8.14.9 | Java 17 and 21 TestKit | Linux, macOS, Windows |
| 9.9.4 | Java 17 and 21 TestKit | Linux, macOS, Windows |

These are matrix targets. Check the [CI history](https://github.com/brain-lv/gradle-vendor-plugin/actions/workflows/ci.yml)
for actual outcomes. The plugins target Java 17 bytecode and the oldest
tested Gradle API and Kotlin runtime is 8.11. Upgrade the wrapper and
build JVM first or keep the current file dependencies on older builds.
