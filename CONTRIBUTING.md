# Contributing

Start with a synthetic reproduction and the smallest change that covers
both Gradle DSLs. Include a regression test, update the reference and
troubleshooting guides and keep MPL notices intact. Run `./gradlew spotlessApply`
and `./gradlew check`. See [development](docs/development.md) and
[security reporting](SECURITY.md). Support is best effort with no response SLA.

## Compatibility targets

| Gradle | Build JVM | CI platforms |
|---|---|---|
| 8.11.1 and 8.14.6 | Java 17+ supported by that Gradle release | Linux, macOS, Windows |
| 9.9.2 | Java 17+ supported by that Gradle release | Linux, macOS, Windows |

These are matrix targets. Check the [CI history](https://github.com/brain-lv/gradle-vendor-plugin/actions/workflows/ci.yml)
for actual outcomes. The plugins target Java 17 bytecode and the oldest
tested Gradle API and Kotlin runtime is 8.11. Upgrade the wrapper and
build JVM first or keep the current file dependencies on older builds.
