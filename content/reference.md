<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Reference

[← Back to the README](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md)

Every property, DSL option, task and error message of the plugins.

## Shared defaults and overrides

Both settings plugins accept `vendor.defaultsFile`, an optional trusted local file relative to the settings directory. Its values have the lowest priority. See [everyday commands and Kotlin/Groovy examples](everyday.md) for `version`, `bundle`, `libraries.match`, `checks.denyLicenses`, `dependencies.module` and project `vendor.alignment`.

## Distributor properties (`vendor.properties`)

Most setups need only the six **basic** keys. The **advanced** ones are grouped by what they are for. Every key can
also be set in `settings.gradle(.kts)`, see [The settings block](#distributor-settings). A key the
plugin does not know gets a warning that names the closest known key (`Unknown key vendor.compilePackage, did you mean
vendor.compilePackages?`).

### Basic

| Property | DSL (`vendorDistributor { }`) | Env variable | Default | Description |
| ----- | ----- | ----- | ----- | ----- |
| `vendor.version` | — | `VENDOR_VERSION` | *(required)* | Release version of the SDK and bundles. |
| `vendor.group` | `group` | — | *(required)* | Group of the bundles (`<group>.bundle:<category>:<version>`, what consumers depend on through `vendor.bundle(...)`) and of the distribution itself. Consumers read it from the distribution. Use your own reverse domain (`com.acme.sdk`). |
| `vendor.jarGroup` | `jarGroup` | — | *(required)* | Base group of the JARs whose group could not be recovered (no pom, rule, search hit or group in the manifest): they become `<jarGroup>.<category>:<name>:<version>`, and the Maven check never looks them up. |
| `vendor.dir` | `vendorDir` | `VENDOR_DIR` | `vendor` | Directory containing the vendor JARs to scan. |
| `vendor.category.<name>` | `category("<name>") { include(...) }` | — | — | Comma-separated Ant-style patterns (relative to `vendor.dir`) assigning jars to a category; same rules as `include(...)`. A jar goes to the first category that matches it; a catch-all category (`**`, such as `vendor.category.misc=**`) only takes the jars no other category matches. At least one category is required (`vendor.category.core=**` puts every jar into one bundle); jars that match none are not scanned and are left out with a warning. |
| `vendor.rule.<n>` | — | — | — | Regex rule `<regex> -> <group> [open-source\|vendor-public\|vendor-private] [license=ID]` for JARs without Maven metadata, on the file name; or `package:<package>[,<package>...] -> <group> [...]` for the JARs with classes in those packages (or below); it wins over the manifest. Rules are tried in the alphabetical order of their keys (`vendor.rule.10` comes before `vendor.rule.2`). See [How a jar's `group:artifact:version` is chosen](distributor.md#how-a-jars-groupartifactversion-is-chosen). |
| `vendor.compilePackages` | `compilePackages` | — | *(not set)* | Package prefixes (comma separated, `com.vendor`) whose jars are compiled against. Every other jar is runtime only, except jars that the public API of a compile jar needs. Not set: all jars are on the compile classpath. |
| `vendor.identify` | `identify` | `VENDOR_IDENTIFY` | `off` | `off`, `central` (Maven Central's search), `settings` (the first Artifactory repository of `settings.gradle(.kts)`, with its credentials) or the URL of an Artifactory (`https://acme.jfrog.io/artifactory`, or a repository URL below it). `identifyVendorJars` then looks up the jars without Maven metadata by SHA-1, then by file name, and `resolveVendorModules` uses the coordinates it finds. `true` means `central`. See [Identifying jars in a repository](distributor.md#identifying-jars-in-a-repository-vendoridentify). |

`./gradlew initVendorDistributor` suggests these keys for the jars of `vendor.dir`, see [Getting started](distributor.md#getting-started-initvendordistributor).

### Advanced: compile classpath and module metadata

| Property | DSL | Env variable | Default | Description |
| ----- | ----- | ----- | ----- | ----- |
| `vendor.compileVisibility` | `compileVisibility` | — | `package` | `public`, `protected`, `package` (or `package-private`) or `private`: how hidden a member of a compile package class may be and still put the jars its signature uses on the compile classpath. See [Which jars the API needs](distributor.md#which-jars-the-api-needs-vendorcompilevisibility). |
| `vendor.slimJars` | `slimJars` | — | `false` | When `true`, creates API-only `-slim.jar` files for compilation. See [API-only jars](distributor.md#api-only-jars-vendorslimjars). |
| `vendor.jvmVersion` | `jvmVersion` | — | `main` | The Java version (`org.gradle.jvm.version`) a module declares when its classes need different ones: `main` (most classes), `lowest`, `highest`, `off` or a number. See [Java version](delivery-checks.md). |
| `vendor.jvmVersion.<module>` | `jvmVersions` | — | — | The same for one module, by its module name. |

### Advanced: dependency fixes

| Property | DSL | Default | Description |
| ----- | ----- | ----- | ----- |
| `vendor.dependencies.ignore` | `dependencies { ignore(...) }` | *(not set)* | Classes, packages and jars (comma separated) that the check for dependencies between the jars does not see. An entry with `/` or ending in `.jar` is a jar, as a prefix of the path below `vendor.dir` (`client/lib/legacy-`) or an Ant-style pattern; it is still packaged. Any other entry is a class or package (`com.vendor.legacy`, `com.vendor.Old*`): it creates no dependency, and no dependency on its jar. |
| `vendor.ignore` | `ignore` | *(not set)* | Classes and packages (comma separated: `com.vendor.ffm`, `com.vendor.Old*`) that are not seen at all: they create no dependency and no dependency on their jar, the missing class check skips them, and they do not count for the Java version of their jar (`javaVersion`, `classJavaVersions`). They are still packaged. Use it for optional parts, such as classes for a newer Java that are only loaded when it runs. |
| `vendor.dependencies.add` | `dependencies { add(...) }` | *(not set)* | Dependencies added by hand, comma separated `from->to` module names. See [Fixing dependencies by hand](distributor.md#fixing-dependencies-by-hand). |
| `vendor.dependencies.remove` | `dependencies { remove(...) }` | *(not set)* | Found dependencies that are dropped, comma separated `from->to` module names. |
| `vendor.pomCheck` | `pomCheck` | `off` | `warn` also reads the code of jars with a `pom.xml` and warns about vendor jars it uses that the `pom.xml` does not list; `add` adds those dependencies too. `true`/`false` mean `warn`/`off`. |

### Advanced: checks

| Property | DSL | Env variable | Default | Description |
| ----- | ----- | ----- | ----- | ----- |
| `vendor.strict` | `strict` | `VENDOR_STRICT` | `false` | Every check fails the build instead of warning: missing classes, the module path check, jars without a licence, `vendor.pomCheck=warn`, and the `differs`, `dependencies` and `licenses` findings of `verifyVendorAgainstMaven`. Meant for CI. |
| `vendor.checks.off` | `checksOff` | `VENDOR_CHECKS_OFF` | *(not set)* | Checks that do not run, comma separated: `missingClasses`, `jpms`, `licenses` (jars without a licence), `pom`, `maven` (defaults Maven verification to off). |
| `vendor.missingClasses.scope` | — | — | `vendor` | `vendor`: classes that only open-source jars use are only counted; `all`: they are reported like the others. |
| `vendor.licenses.allow` | — | — | *(not set)* | Licence patterns a jar may have (SPDX ids or names, `*` wildcard). See [Licence policy](delivery-checks.md#licence-policy). |
| `vendor.licenses.deny` | — | — | *(not set)* | Licence patterns no jar may have. |
| `vendor.verify.repository` | — | `VENDOR_VERIFY_REPOSITORY` | legacy URL or Central | [Reference repository root](maven-verification.md), including Artifactory or Nexus. |
| `vendor.verify.mode` | — | `VENDOR_VERIFY_MODE` | warn | Strict fails on unapproved changes and unavailable comparisons. Off skips comparison only. [Control identification separately](maven-verification.md#disable-both-remote-lookups). |
| `vendor.verify.allow` | — | `VENDOR_VERIFY_ALLOW` | empty | Semicolon-separated [approvals](maven-verification.md#approve-a-specific-change) with GAV, exact hash, reason, ticket and UTC expiry. |
| `vendor.verify.username`, `vendor.verify.password` | — | `VENDOR_VERIFY_USERNAME`, `VENDOR_VERIFY_PASSWORD` | empty | Basic authentication via personal Gradle properties or environment only. |
| `vendor.maven.excludeLicenses` | — | `VENDOR_MAVEN_EXCLUDE_LICENSES` | empty | Skip remote search and verification for [locally known licences](maven-verification.md#keep-vendor-jars-local). Comma-separated names and SPDX patterns, `*` wildcard. |
| `vendor.maven.exclude` | — | `VENDOR_MAVEN_EXCLUDE` | empty | Comma-separated filename or `group:artifact` patterns. [Keep matches out of search and verification](maven-verification.md#keep-vendor-jars-local). |
| `vendor.mavenCheck.url` | — | `VENDOR_MAVEN_CHECK_URL` | Maven Central | Legacy comparison repository. Prefer `vendor.verify.repository`, which takes precedence. |

### Advanced: packaging

| Property | DSL | Default | Description |
| ----- | ----- | ----- | ----- |
| `vendor.exclude` | `exclude` | *(not set)* | Folders and files below `vendor.dir` (comma separated folder names or Ant-style patterns) that are never scanned or packaged, in addition to `ivy/`, a top-level `build/` and hidden folders. |
| `vendor.zip` | `zip` | `full` | Which distribution ZIPs `packageVendorDistribution` builds: `full` (`vendor-sdk-<version>.zip`), `slim` (`vendor-sdk-<version>-slim.zip`: the jars of the categories, `ivy/` and the files of `vendor.zip.slimInclude`) or `both`. See [What goes into the ZIP](distributor.md#what-goes-into-the-zip). |
| `vendor.zip.include` | `distributionZip { include(...) }` | `**` | Files of `vendor.dir` packaged into the full ZIP. The jars of the categories are always packaged. `distributionZip { exclude(...) }` leaves files out of the full ZIP only. |
| `vendor.zip.slimInclude` | `slimDistributionZip { include(...) }` | *(not set)* | Further files packaged into the slim ZIP. |
| `vendor.patcher` | `patcher` | `false` | Applies the numbered patches before scanning and packaging. See [Patching vendor files](patcher.md). |
| `vendor.patchesDir` | `patchesDir` | `internal-patches` | Folder with the numbered patch files. |
| — | `classifier { relativePath, jar -> category or null }` | — | Custom classifier, runs before the includes. Disables up-to-date checks and the configuration cache for the vendor tasks. |

### Advanced: release

| Property | DSL | Env variable | Default | Description |
| ----- | ----- | ----- | ----- | ----- |
| `vendor.signing.key` | — | `VENDOR_SIGNING_KEY` (the key itself) | *(not set)* | The private key file that signs the distribution ZIPs. See [Signed distributions](delivery-checks.md#signed-distributions). |
| `vendor.publish.url` | — | `VENDOR_PUBLISH_URL` | *(not set)* | The Maven repository `publishVendorMavenRepository` uploads to (`https://...` or `file:...`). |
| `vendor.publish.username` | — | `VENDOR_PUBLISH_USERNAME` | *(not set)* | The user for `vendor.publish.url`. |
| `vendor.publish.password` | — | `VENDOR_PUBLISH_PASSWORD` | *(not set)* | Its password: only `-Pvendor.publish.password` or the environment variable, never a file. |
| `vendor.diff.baseline` | — | — | *(not set)* | The earlier distribution ZIP that `diffVendorDistribution` compares with (or pass `--baseline=<zip>`). |
| `vendor.gitExclude` | — | `VENDOR_GIT_EXCLUDE` | `true` | Keeps `vendor.local.properties` and `.vendor/` out of Git. See [Keeping local files out of Git](consumer.md#keeping-local-files-out-of-git). |

### Advanced: network

These apply to the requests the distributor tasks make themselves: `identifyVendorJars`, `verifyVendorAgainstMaven`,
`publishVendorMavenRepository`. The proxy is Gradle's own (`systemProp.https.proxyHost`, `proxyPort`, `proxyUser`, `proxyPassword` and
`systemProp.http.nonProxyHosts` in `gradle.properties`); see [Behind a company proxy](distributor.md#behind-a-company-proxy).

| Property | Env variable | Default | Description |
| ----- | ----- | ----- | ----- |
| `vendor.identify.username` | `VENDOR_IDENTIFY_USERNAME` | with `settings`: the user of that repository | User name for the search of `vendor.identify`. A password without a user name is sent as a Bearer token (an Artifactory access token). |
| `vendor.identify.password` | `VENDOR_IDENTIFY_PASSWORD` | with `settings`: the password of that repository | Its password: only `-P` or the environment variable. |
| `vendor.http.trustCerts` | `VENDOR_HTTP_TRUST_CERTS` | — | Root certificates trusted in addition to the JDK's, comma separated: PEM files (one or several certificates), DER files, or `.jks` / `.p12` / `.pfx` trust stores. For a company proxy that inspects TLS. |
| `vendor.http.trustStorePassword` | `VENDOR_HTTP_TRUST_STORE_PASSWORD` | — | Password of the trust stores of `vendor.http.trustCerts`: only `-P` or the environment variable. |

## Distributor settings

Every key of the tables can be given in `settings.gradle(.kts)` with `property(...)`; the most used ones also have a
typed DSL name (the DSL column).

```kotlin
vendorDistributor {
    compilePackages.add("com.vendor")                    // typed: wins over every other source
    category("client") { include("client/lib") }
    dependencies { ignore("com.vendor.shaded"); add("app-core->commons-lite") }
    rules { packages("com.acme.engine", "com.acme", "vendor-private") }  // vendor.rule.<n>, in order, before the file's
    ignore.add("com.vendor.ffm")                         // not seen by any check, nor the Java version
    property("vendor.publish.url", "https://repo.acme.com/vendor")  // any key, as vendor.properties writes it
}
```

**Precedence**, highest first: a typed DSL property that is set, `-Pkey=value`, `-Dkey=value`, the environment variable
(where the table lists one), `property(...)` in the settings block, `vendor.local.properties`, `vendor.properties`.
`vendor.rule.<n>`, `vendor.category.<name>` and `vendor.jvmVersion.<module>` are read from the files and `property(...)`.
Categories of `category(...)` come before those of the files.

## Consumer properties (`vendor.properties` / `vendor.local.properties`)

| Property | Env variable | Default | Description |
| ----- | ----- | ----- | ----- |
| `vendor.version` | `VENDOR_VERSION` | *(required)* | Version of the vendor SDK to download/resolve. |
| `vendor.url` | `VENDOR_URL` | — | Download URL template (supports `{version}` placeholder). |
| `vendor.authToken` | `VENDOR_AUTH_TOKEN` | — | Optional HTTP Basic auth token for private artifact servers. |
| `vendor.verify` | — | true | Require a pin or public key on downloads. False permits missing pins only. Configured checks always run. |
| `vendor.alignment.mode` | — | `vendor` | `vendor`, `prefer`, `report` or `off`. See [version selection](consumer.md#review-version-selection). |
| `vendor.alignment.downgrade` | — | `warn` | `warn`, `fail` or `allow` for alignment to a lower dotted numeric version. |
| `vendor.alignment.exclude` | — | empty | Comma-separated group:artifact globs. A star matches any sequence. |
| `vendor.alignVersions` | — | `true` | [Align matching requests](consumer.md#automatic-bundle-version-alignment) to the SDK bundles on each classpath. Set `false` for standard Gradle resolution. Applies to all distributions. |
| `vendor.catalog` | — | unset | [Create a bundle-scoped catalog](consumer.md#use-the-sdk-version-catalog) under this name. Use `vendor.<name>.catalog` for a named distribution. |
| `vendor.allowHttp` | — | false | Allow HTTP with a warning. Does not waive verification. |
| `vendor.allowInsecureProtocol` | — | restricted | Legacy false vetoes HTTP. True alone never permits HTTP. |
| `vendor.cacheMode` | `VENDOR_CACHE_MODE` | `gradle` | `gradle` (`~/.gradle/caches/vendor-sdk`) or `project` (`.vendor/`). |
| `vendor.localZip` | `VENDOR_LOCAL_ZIP` | — | Local ZIP file path override (skips remote download). |
| `vendor.localDir` | `VENDOR_LOCAL_DIR` | — | Local unpacked directory override (skips ZIP extraction). |
| `vendor.clashCheck` | — | `auto` | `auto` checks when the distribution has runtime-only jars, `true` always, `false` never. See "Vendor jars that clash with your own dependencies". |
| `vendor.clashIgnore` | — | — | Comma-separated `group:artifact` patterns (`*` is a wildcard) that the clash check skips. |
| `vendor.ideFullJars` | — | `true` | With slim jars, an IntelliJ IDEA or Android Studio sync gets the original jars for compiling, so tests the IDE runs itself do not load bodiless classes. See [Slim jars in IntelliJ IDEA](distributor.md#slim-jars-in-intellij-idea). |
| `vendor.sha256` | `VENDOR_SHA256` | — | The SHA-256 the distribution ZIP must have; checked before it is unpacked. |
| `vendor.signing.publicKey` | `VENDOR_SIGNING_PUBLIC_KEY` | — | The public key (file path or one-line base64) whose signature the ZIP must carry. |
| `vendor.distributions` | — | — | Names of further distributions, each configured with `vendor.<name>.<key>`. See [Several vendor distributions in one build](consumer.md#several-vendor-distributions-in-one-build). |
| `vendor.strict` | `VENDOR_STRICT` | `false` | Classes a vendor jar shares with another jar of the runtime classpath fail the build instead of warning. |
| `vendor.checks.off` | `VENDOR_CHECKS_OFF` | — | `duplicateClasses` turns that check off. |
| `vendor.gitExclude` | `VENDOR_GIT_EXCLUDE` | `true` | Keeps `vendor.local.properties` and `.vendor/` out of Git. See [Keeping local files out of Git](consumer.md#keeping-local-files-out-of-git). |

**Precedence**, highest first: `-Pkey=value`, `-Dkey=value`, the environment variable (where the table lists one),
`vendor.local.properties`, `vendor.properties`. A key the consumer does not know gets a warning with the closest known
key; a distributor key fails the build.

## Consumer helper (`vendor { }`)

| Call | Result |
| ----- | ----- |
| `vendor.bundle("client")` | `<vendor.group>.bundle:client:<vendor.version>` (the `vendor.group` of the distributor, read from the distribution): every module of the category (its compile jars on the compile classpath, all of them at runtime). |
| `vendor.module(name = "x")`, `vendor.module(group = "g", name = "x")` | The exact coordinates the distribution publishes the module under. Unknown, ambiguous (several groups or versions) and bundle names fail with an explanation. |
| `vendor.from("acme")` | A named distribution of `vendor.distributions`, with the same `bundle`, `module`, `file` and `files`. |
| `vendor.files("conf")` | A file tree of that folder of the unpacked distribution, for `Copy`, `Zip` or `distributions { }`. |
| `vendor.file("conf/app.properties")` | One file of the unpacked distribution. |

## Tasks

| Task | Where | Output |
| ----- | ----- | ----- |
| `vendorDoctor` | distributor or consumer | Distributor checks, HTML report, suggested settings and optional lock comparison. Consumer trust method and enabled main classpath checks. |
| `vendorExplain --jar=<name>` | distributor | Selected JAR coordinates, classification, dependency evidence and callers |
| `writeVendorLock` | distributor | Writes or replaces `vendor.lock.json` at the project root |
| `checkVendorLock` | distributor | Requires the lock and fails on changed decisions |
| `simulateVendorUpgrade --baseline=previous.zip` | distributor | `build/reports/vendor-upgrade/` with bundle impact in index.html and diff.json |
| `vendorConfig` | distributor and consumer, root project | use [`--key=strict`](troubleshooting.md#change-one-setting) to explain one setting and its override options. Without a filter it prints each `vendor.*` key the plugin read, its value and its source, and the keys that keep their defaults; passwords, tokens and private keys are masked |
| `initVendorDistributor` | distributor, root project; runs even while `vendor.properties` is the generated sample | `build/vendor/vendor.properties.suggested` |
| `identifyVendorJars` | distributor, root project; writes `build/vendor/logs/identify.log`; run by `resolveVendorModules` unless `vendor.identify=off` (`--refresh` asks again for every jar); jars a `vendor.rule.<n>` matches are not looked up | `build/vendor/jar-identities.properties`, and the machine cache `~/.gradle/caches/vendor-identify/` |
| `resolveVendorModules` | distributor, root project | `build/vendor/module-dependencies.json`, and the detail logs `build/vendor/logs/jars.log`, `identity.log`, `dependencies.log`, `dependency-map.log`, `checks.log` |
| `generateVendorIvyRepo` | distributor, root project | `<vendor.dir>/ivy/` |
| `packageVendorDistribution` | distributor, root project; skipped with `vendor.zip=slim` | `build/distributions/vendor-sdk-<vendor.version>.zip` |
| `packageVendorSlimDistribution` | distributor, root project, with `vendor.zip=slim` or `both`; run by `packageVendorDistribution` | `build/distributions/vendor-sdk-<vendor.version>-slim.zip` |
| `generateVendorSbom` | distributor, root project | `build/vendor/vendor-sbom.cdx.json` (also in the ZIP) |
| `vendorReport` | distributor, root project | `build/reports/vendor/index.html` |
| `verifyVendorAgainstMaven` | distributor, root project; packaging and vendorReport run this automatically. Release verdicts, POMs and checksums are cached in `~/.gradle/caches/vendor-maven/` | `build/reports/vendor-maven-check/report.txt`, `report.json` |
| `generateVendorSigningKey` | distributor, root project | `build/vendor-signing/vendor-signing.key` and `.pub` |
| `diffVendorDistribution` | distributor, root project | `build/reports/vendor-diff/` with index.html, diff.txt and diff.json |
| `checkVendorCompatibility` | distributor, root project | Same files under `build/reports/vendor-compatibility/`. Supply `--baseline=previous.zip` and `-Pvendor.extensions=extensions`. |
| `exportVendorMavenRepository` | distributor, root project | `build/vendor-maven-repo/` |
| `publishVendorMavenRepository` | distributor, root project | uploads to `vendor.publish.url` |
| `applyVendorPatches` | patcher (distributor root project with `vendor.patcher=true`) | `build/vendor-patched/<vendor folder name>/` |
| `checkVendorPatches` | patcher | `build/vendor-patches/check.ok`, report in `build/reports/vendor-patches/` |
| `vendorPatchStatus` | patcher | one line per step, report in `build/reports/vendor-patches/status.txt` |
| `prepareVendorPatchWorkspace` | patcher | `build/vendor-patch-workspace/<vendor folder name>/` (`--reset` discards unsaved changes) |
| `createVendorPatch` | patcher | the next numbered steps in the patches folder (`--name=<what it fixes>`) |
| `refreshVendorPatches` | patcher | rewrites `.patch` steps that apply only at moved lines |
| `verify<SourceSet>VendorClasspath` (`verifyVendorClasspath`, `verifyTestVendorClasspath`, ...) | consumer, every project with a Java plugin, unless the clash check and the duplicate classes check are both off | `build/vendor/<task name>.ok` |
| `analyze<SourceSet>VendorDependencies` (`analyzeVendorDependencies`, `analyzeTestVendorDependencies`, ...; `--visibility=public\|protected\|package\|private`) | consumer, every project with a Java plugin | `build/reports/vendor-dependencies/<source set>.txt` and `.json` |

All three comparison tasks accept Gradle project properties `-Pvendor.extensions` (one JAR or a directory of JARs), `-Pvendor.patchReport` (path to a text report) and `-Pvendor.failOnImpact=true` (default false). These three options belong on the command line or in gradle.properties. [Upgrade checks](delivery-checks.md#review-an-sdk-upgrade).

## `module-dependencies.json`

`resolveVendorModules` writes a report to `build/vendor/module-dependencies.json` (it is also included in the ZIP). Use it when troubleshooting: it lists every selected module with its coordinates, category, whether it is a compile jar (and why: `compileReason`; the `compileVisibility` used is at the top), where its coordinates come from (`identity`: `pom.properties`, `pom.xml`, `repository-sha1`, `rule`, `repository-name`, `manifest`, `manifest-guessed` (name and version from the manifest, group guessed from the module name or packages) or `file-name`), the Gradle plugin ids it defines, and its dependencies, its SHA-256, Java version and licenses, together with the classes found in several jars (`sharedClasses`), the classes no jar has (`missingClasses`), the findings of the pom check (`pomCheck`), the excluded jars, the dependencies left out as redundant, and the circular dependencies that were broken.

## Errors and what they mean

On Gradle 8.13 or newer, the findings of the checks (missing classes, module path, licences, the Maven check, classpath clashes and duplicate classes) are also reported to Gradle's Problems API: they appear in `build/reports/problems/problems-report.html` and in IDEs that read it, with what to do and a link to these docs. Where to start from a symptom: [Troubleshooting](troubleshooting.md).

| Message starts with | Cause and fix |
| ----- | ----- |
| `The plugin '...' needs Gradle 8.11 or newer` | Upgrade the wrapper: `./gradlew wrapper --gradle-version 8.11` (or newer). |
| `No vendor.properties was found, so the ... plugin created a sample` / `... is still the generated sample` | Adjust the generated `vendor.properties` as its comments explain. See [The first run](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md#the-first-run). |
| `Missing required 'vendor.version'` | Set `vendor.version` in `vendor.properties`, `vendor.local.properties` or with `-Pvendor.version`. |
| `Either 'vendor.url', 'vendor.localZip', or 'vendor.localDir' must be configured.` | The consumer has nowhere to get the distribution from. |
| `Configured vendor.localDir does not exist` | Fix the path (relative paths are resolved against the consumer project root). |
| `Expected Ivy repository directory not found` | The unpacked distribution has no `ivy/` folder: it was not built by `packageVendorDistribution`, or `generateVendorIvyRepo` has not run for a `vendor.localDir`. Rebuild it. |
| `The vendor distribution in ... was built by an older distributor` | The distribution was built by a plugin version with another repository layout. Rebuild it with `packageVendorDistribution` of the same plugin version as the consumer and publish it again. |
| `Vendor modules share a repository folder` | Two jars get coordinates that map to the same folder (for example `a-1:2` and `a:1-2`). Give one of them another identity with a `vendor.rule.<n>`. |
| `Vendor module '...' has the group/name/version '...', which cannot be used` | The coordinates contain `/`, `\`, `..` or `:`. Give the jar another identity with a `vendor.rule.<n>`. |
| `vendor.dependencies.add / vendor.dependencies.remove name unknown module(s)` | Use the `moduleId`s of `build/vendor/module-dependencies.json`; the message lists them. |
| `These dependencies are both added and removed` | Keep each `from->to` in one of the two lists only. |
| `No unique version matched` | Several jars match a POM dependency. Remove extra copies or set `vendor.dependencies.add=from->to` with the [intended module IDs](troubleshooting.md#a-dependency-appears-directly-under-the-bundle). |
| `Invalid vendor.dependencies.add entry` | Write each entry as `from->to`. |
| `Vendor: <n> class(es) in <m> package(s) are used by vendor jars but are in no vendor jar` | A jar is missing from the vendor folder, or the classes are optional. See [Delivering installations](delivery-checks.md#delivering-installations). |
| `The vendor distribution ... has the SHA-256 ..., but vendor.sha256 expects ...` | The ZIP is damaged or another release; check `vendor.version` and `vendor.url`, or update `vendor.sha256`. |
| `vendor.file(s)('...'): ... is not in the vendor distribution` | The distributor did not package that folder (`vendor.zip.include`), or the consumer uses a slim ZIP. |
| `Vendor jars share classes with other jars of the runtime classpath` | See "Duplicate classes" in [Delivering installations](delivery-checks.md#delivering-installations). |
| `... is only compatible with JVM runtime version 21 or newer` / `... compatible with Java 21` | A vendor jar needs a newer Java than the project targets. Raise the project's Java version or ask the vendor for an older build. |
| `Vendor module path check: ...` | A warning: jars with the same module name, or packages split between named modules. See [Delivering installations](delivery-checks.md#delivering-installations). |
| `... has no signature` / `The signature of the vendor distribution ... does not match vendor.signing.publicKey` | The `.sig` file is missing, or the ZIP was changed or signed with another key; nothing was unpacked. |
| `Vendor distributions publish the same module with different content` | See [Several vendor distributions in one build](consumer.md#several-vendor-distributions-in-one-build). |
| `This build has no default vendor distribution` / `vendor.from('...'): there is no vendor distribution` | Use `vendor.from("<name>")` with a name of `vendor.distributions`. |
| `diffVendorDistribution needs the earlier distribution` | Pass `--baseline=<zip>` or set `vendor.diff.baseline`. |
| `Uploading ... failed with HTTP ...` | Check `vendor.publish.url` and the credentials; a release repository refuses a version that is already there. |
| `Vendor: the group of <n> jar(s) could not be recovered` | A warning: turn on `vendor.identify`, or add a `vendor.rule.<n>` with `open-source`, `vendor-public` or `vendor-private` for those jars. See [How a jar's `group:artifact:version` is chosen](distributor.md#how-a-jars-groupartifactversion-is-chosen). |
| `Vendor Maven check` with `differs` or `not verified` | [Investigate a possible rebuild or missing evidence](troubleshooting.md#maven-verification). |
| `Vendor licence policy: <n> jar(s) have a licence that ... do not accept` | Remove the jars, accept the licence in `vendor.licenses.allow`, or mark the vendor's own code `vendor-private`. See [Licence policy](delivery-checks.md#licence-policy). |
| `Vendor identify: <n> jar(s) were recognised by a search for their SHA-1` | A warning with `vendor.rule.<n>` lines; add them to `vendor.properties` so these jars are named by their file name, without a search. |
| `Vendor licence policy: <n> jar(s) declare no licence` | A warning; run `verifyVendorAgainstMaven` to read their published licences, or add `licenses` to `vendor.checks.off`. |
| `Vendor Maven check failed (vendor.strict)` | A finding that fails the build under `vendor.strict`; the report names the jars. |
| `Vendor pom check: ...` | A `pom.xml` misses a dependency the code uses (a warning, an error under `vendor.strict`). Add it with `vendor.dependencies.add` if it is needed, or set `vendor.pomCheck=add`. |
| `The Gradle plugin id '...' is defined by two vendor jars` | Keep only one of the jars, or leave one out with `vendor.exclude`. |
| `Invalid properties for distributor/consumer in vendor.properties` | A key of the other plugin is in the file, see "Consumer properties" and "Distributor properties". |
| `Vendor groups of <n> jar(s): ...` | Information: where the groups came from; `--info` adds a `Vendor group: <jar> -> <coordinates> (<how>)` line per jar. |
| `Unknown key vendor.... in vendor.properties, did you mean ...?` | A warning: a typo, or a key of an older or newer plugin version. The key is ignored. |
| `Vendor distributor: vendor.group, vendor.jarGroup, a category (vendor.category.<name>) must be set` | Set the ones it names, in `vendor.properties` or in `vendorDistributor { }`; the message shows both. `./gradlew initVendorDistributor` suggests values. |
| `The vendor distribution ... has no bundles (no ivy/<group>.bundle folder)` | Its distributor put no jar into a category. Check its categories, rebuild and publish it again. |
| `Vendor: <n> jar(s) match no category and are left out of the distribution` | A warning: add an include for them, a catch-all category (`vendor.category.misc=**`), or leave the folders out with `vendor.exclude`. |
| `The settings script calls include(...) with vendor file pattern(s) outside a category` | Move the pattern into `category("<name>") { include(...) }`. |
| `vendor.module(): no module ...` / `vendor.module(): '<name>' exists in several groups` | Check the name against the listed modules, or pass the group. |
| `Vendor runtime jars clash with the dependencies of ...` | See "Vendor jars that clash with your own dependencies". |
| `Breaking circular vendor JAR dependency` | A warning, not an error: see "Troubleshooting: circular vendor jar dependencies". |
| `Vendor: <n> class(es) are defined in more than one jar` | Information: shaded or copied classes. `--info` names the jars; see "Troubleshooting: circular vendor jar dependencies". |
| `Vendor jars named only by their file may be the same library as ...` | A warning of the clash check: see "Vendor jars that clash with your own dependencies". |
| `Vendor patch step <n> of <m> failed` | A patch step does not apply; the message names the file, the hunk, the likely cause and the fix. See [Patching vendor files](patcher.md). |
| `Invalid patch steps in ...` | Two steps share a number, or a numbered file is not a `.patch`/`.diff`. |

## ZIP verification in 5.0.0

**Unverified ZIP** means a download could inject code. Copy the distributor's
`vendor.sha256=…` line through a trusted channel, or set
`vendor.signing.publicKey` to the trusted Ed25519 public key. Publish the
adjacent .sig when signing with `vendor.signing.key`. A configured pin or
signature must pass before extraction, including with a local ZIP.

**Unsafe ZIP transport** means switch to HTTPS. For an isolated test server
only, `vendor.allowHttp=true` permits HTTP and warns about exposed traffic.
It still requires a checksum or key. Separately, `vendor.verify=false`
permits a missing pin and warns, but still requires HTTPS.
If migrating from the preview, replace the combined opt-out with only the
exception you need. Unpinned HTTP requires both exceptions.
Remove `vendor.allowInsecureProtocol=false` for that HTTP test. Setting
allowInsecureProtocol alone no longer suffices. Never send credentials over HTTP.
Verification defaults to true. Use `vendor.<name>.verify` and `vendor.<name>.allowHttp` for named deliveries.
Unpinned `vendor.localZip` warns and prints the digest. Local directories are trusted.
For **Illegal ZIP entry outside target directory**, reject the archive and
request a clean delivery.

Distributor policy for CI

```properties
vendor.licenses.deny=GPL-*, AGPL-*
vendor.strict=true
```

Denied licences fail. Strict mode also fails unknown licences and missing classes.

## Sample presets

[Simple](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/01-simple/vendor.properties) bundles one folder.
[Enterprise](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/02-enterprise/vendor.properties) adds two categories,
strict checks, licence policy and API filtering. [Patched](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/03-patched/vendor.properties)
applies numbered fixes. These are editable property sets. Copy the file,
change paths and groups, and run `./gradlew sampleSimple` (or `sampleEnterprise`, `samplePatched`)
from the root to print the sample settings and build. For an already applied
patch, review build/reports/vendor-patches and retire the redundant step.

## Integration test JDK

In this repository only, `-PintegrationJava=21` selects JDK 21 for the TestKit
matrix. The default is 17. For a missing toolchain, install the requested JDK
and JDK 17, then check `./gradlew javaToolchains`.

## Standalone recognizer settings

Use [recognizer.properties](recognizer.md#optional-repository-searches)
with the Java API or `java -jar artifact-recognizer.jar --settings recognizer.properties file.jar`.
The standalone options below belong in that file, separate from the Gradle plugin's settings.

| Setting | Default | Purpose |
|---|---|---|
| `vendor.identify` | `off` | Select `central`, `artifactory` or the HTTPS URL of an Artifactory server |
| `vendor.identify.url` | Central Search for `central` | Override the search API base or supply the required Artifactory URL |
| `vendor.identify.repository` | All accessible repositories | Artifactory repository key for the search |
| `vendor.identify.byName` | `true` | Allow lookup by name after the checksum search |
| `vendor.identify.timeoutSeconds` | `20` | Connection and request timeout in seconds, 1–300 |
| `vendor.identify.passwordEnv` | Unset | Environment variable holding a token or password |
| `vendor.identify.username` | Unset | Send Basic authentication instead of Bearer with a secret |
| `vendor.identify.password` | Unset | In-memory secret, takes precedence over the environment variable |
| `vendor.jarGroup`, `vendor.version`, `vendor.rule.N` | Unset | Local defaults and ordered identification rules |
