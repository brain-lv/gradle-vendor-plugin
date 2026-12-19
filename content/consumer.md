<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Consumer plugin (`lv.brain.vendor-consumer`)

Use versioned SDK bundles from Java applications, align third-party libraries and share verified extractions.

These examples target 5.0.0. If the release is unavailable on the Plugin Portal, [try the local demo](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md#the-first-run).

The consumer plugin downloads a vendor distribution, keeps one unpacked copy per version and lets every project of your build use its jars like normal dependencies. Apply it in `settings.gradle(.kts)` of the application build.

## Speed up repeat builds

Keep the default shared SDK cache on a trusted worker. Keep the same ZIP location and pin across projects that share a delivery. Use `vendor.cacheMode=project` when you need separate project copies. Avoid deleting Gradle's caches between builds. Run `./gradlew classes --build-cache --configuration-cache` twice, then change one source file and check which compile tasks ran. Use the packaged plugin in ordinary application builds once available.

The consumer reuses the inventory read for version alignment or catalog generation in classpath checks and module lookups. Bundle traversal is deferred until a classpath requests a bundle. An explicit catalog needs all bundles. Changing SDK settings or the archive can invalidate configuration. A cache hit still requires the configured verification checks. Compare [measurements and limitations](results.md#packaged-plugin-and-multi-project-builds) before sizing CI workers.

## Setup

### Step 1: Configure `vendor.properties`

In the root of your application repository, create `vendor.properties` (commit this file to Git; on the first run without one, the plugin creates a sample for you, see [The first run](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md#the-first-run)):

```
vendor.version=2026.1.0
vendor.url=https://artifacts.example.com/vendor-sdk/vendor-sdk-{version}.zip
vendor.sha256=<paste the trusted 64 hex digits>

```

> **Note:** `{version}` is automatically replaced with `vendor.version`.

### Step 2: Apply the Settings Plugin in `settings.gradle.kts`

```
plugins {
    id("lv.brain.vendor-consumer") version "5.0.0"
}

rootProject.name = "my-enterprise-app"
include(":app-server")

```

### Step 3: Add Dependencies in `app-server/build.gradle.kts`

Apply `lv.brain.vendor-consumer-project` to use the `vendor` helper inside `dependencies`:

```
plugins {
    java
    id("lv.brain.vendor-consumer-project")
}

repositories {
    mavenCentral()
}

dependencies {
    // Pulls in every JAR grouped under the "client" and "server" categories
    implementation(vendor.bundle("client"))
    implementation(vendor.bundle("server"))

    // Or depend on a single module from the vendor SDK, by name (add the group when the name is not unique)
    // implementation(vendor.module(name = "example-json"))
    // implementation(vendor.module(group = "org.example.json", name = "example-json"))
}

```

In a Groovy build script the same is `implementation vendor.bundle('client')` and `implementation vendor.module('example-json')` or `implementation vendor.module('org.example.json', 'example-json')`. No `plugins` entry is needed there: the settings plugin applies the project plugin to every project. The Kotlin DSL needs the entry to get the typed `vendor` accessor.

`vendor.module` returns the exact coordinates the distribution publishes the module under; its version is the version of the jar, not the version of the distribution. A name that exists in several groups needs the group, and an unknown name fails with the list of available modules.

When you run `./gradlew build`:

1. Gradle downloads `vendor-sdk-2026.1.0.zip` once and extracts it below `~/.gradle/caches/vendor-sdk/2026.1.0/`.

2. Compilation (`compileClasspath`) uses the jars the distribution marks for compiling: only the vendor's API with `vendor.compilePackages`, and the `-slim.jar` copies with `vendor.slimJars`.

3. Runtime and tests (`runtimeClasspath`, `testRuntimeClasspath`) automatically resolve the full original JARs.

**Downloading.** The archive is downloaded once per version and does not interfere with your other repositories. `vendor.authToken` is sent as HTTP Basic authentication with the user name `token`; use HTTPS and a trusted pin. Builds running at the same time share one unpacked copy.

The consumer plugin applies the `java` plugin to a project that has no Java plugin of its own, so `implementation` and the `vendor` helper exist everywhere.

## Automatic bundle version alignment

Starting with 5.0.0, the consumer defaults to `vendor.alignVersions=true`. Keep your usual dependency in `gradle/libs.versions.toml` and declare it alongside the bundle.

```kotlin
dependencies {
    implementation(vendor.bundle("client"))
    implementation(libs.commons.lang3)
}
```

For each classpath the plugin looks at directly declared and inherited SDK bundles. It matches external dependency requests by group and artifact against those bundles' direct and transitive SDK modules. A server project can use the same TOML alias alongside `vendor.bundle("server")` and get a different version. The TOML file and version accessors still show the project's declared value. This works independently of `vendor.catalog`.

If the SDK drops a library, Gradle resolves your original request using the available repositories and normal conflict rules. No matching bundle means no alignment. A bundle brought in only transitively through another project does not activate the rule. Incompatible versions on one classpath fail with [a conflict message](troubleshooting.md#vendor-version-conflict).

**Review upgrades for downgrades.** The vendor version can be older than a security fix you requested. Check the selection reason with `./gradlew dependencyInsight --configuration runtimeClasspath --dependency commons-lang3`. To restore ordinary Gradle resolution across all distributions, add `vendor.alignVersions=false` to the consumer's `vendor.properties`. Existing clash checks still apply.

### Which declaration should I use?

| Your goal | Declaration | If the SDK drops the library |
|---|---|---|
| Use the curated SDK classpath | `implementation(vendor.bundle("client"))` | The bundle stops supplying it |
| Keep a fallback | `implementation(libs.commons.lang3)` alongside the bundle | Gradle resolves your original request |
| Request the exact SDK version | `implementation(vendorLibs.client.commonsLang3)` | Update the missing alias in the build |
| Read the SDK version as text | `vendorLibs.versions.client.commonsLang3.get()` | Update the missing alias in the build |

The last two options require the catalog setting below. Adding an explicit library can put a runtime-only dependency on the compile classpath.

## Use the SDK version catalog

When your application needs a library that also ships in the SDK, use the SDK's version instead of copying a number into your build. Enable the catalog in the consumer's `vendor.properties`.

```properties
vendor.catalog=vendorLibs
```

The consumer settings plugin creates a Gradle catalog from the selected SDK's Ivy metadata at sync time. Each bundle gets its own namespace. Your existing `libs` stays separate. There is no TOML file to copy or import. Try the client bundle in [sample 01](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/01-simple/README.md).

```kotlin
// build.gradle.kts
dependencies {
    implementation(vendorLibs.client.commonsLang3)
}
val sdkLangVersion = vendorLibs.versions.client.commonsLang3.get()
```

```groovy
// build.gradle
dependencies {
    implementation vendorLibs.client.commonsLang3
}
def sdkLangVersion = vendorLibs.versions.client.commonsLang3.get()
```

Use the library alias to request the exact version. A version string used in an ordinary dependency declaration loses the strict constraint. Importing the catalog alone neither adds dependencies nor enforces versions across unrelated configurations. Keep using `vendor.bundle("client")` for the vendor's curated classpath. An explicit dependency can expose a library the bundle keeps off the compile classpath.

If the server bundle ships a different Commons Lang version, use `vendorLibs.server.commonsLang3` or read `vendorLibs.versions.server.commonsLang3.get()` in the server project. Keep incompatible strict requests on separate classpaths. A catalog lists the SDK's declared versions before Gradle resolves conflicts.

Aliases include direct and transitive SDK modules. Artifact names become camel case within each bundle. When names collide within one bundle, the plugin adds group names and, where needed, version suffixes. Check IDE completion after upgrading. For multiple SDKs, set a distinct catalog name for each, such as `vendor.billing.catalog=billingLibs`.

## Local development and overrides

To test a locally built vendor ZIP or an unpacked folder without touching the committed `vendor.properties`, create `vendor.local.properties` next to it in the consumer project root. Git ignores this file automatically (see [Keeping local files out of Git](#keeping-local-files-out-of-git)), and its values override `vendor.properties` (`-P`, `-D` and the environment variables override both). Relative paths are resolved against the consumer project root. `vendor.url` can stay set in `vendor.properties`; nothing is downloaded when a local path is configured.

```
# Option A: the zip made by `./gradlew packageVendorDistribution` in the distributor project.
# Shared extractions are separated below ~/.gradle/caches/vendor-sdk/<version>/<source-key>/<digest> (or .vendor/<version> with vendor.cacheMode=project).
vendor.localZip=../vendor-sdk-repo/build/distributions/vendor-sdk-2026.1.0.zip
# vendor.cacheMode=project

# Option B: the distributor's vendor folder itself, used in place (no unpacking).
# Run `./gradlew generateVendorIvyRepo` in the distributor project first, it creates <vendor.dir>/ivy.
# vendor.localDir=../vendor-sdk-repo/vendor
```

Only consumer keys belong in the consumer's files. Distributor settings (`vendor.dir`, `vendor.category.<name>`, `vendor.rule.<n>`, `vendor.compilePackages`, `vendor.identify`, `vendor.dependencies.*`, `vendor.exclude`, `vendor.zip*`, `vendor.http.*`, ...; the [reference](reference.md) lists them all) are rejected there, and the consumer keys are rejected in a distributor. A key neither plugin knows is a warning that names the closest known key, so a typo such as `vendor.localzip` does not go unnoticed. `vendor.version`, `vendor.gitExclude`, `vendor.strict` and `vendor.checks.off` belong to both.

**A local ZIP still has to match any configured pin.** For a different local build, copy the trusted distributor’s `vendor.sha256=…` line into `vendor.local.properties` alongside the local path. A configured public key also requires the matching adjacent signature. Setting `vendor.verify=false` cannot bypass either check.

To switch a pinned SDK temporarily, set the version and trusted digest together. Set `SDK_SHA256` from the approved release record first.

```sh
./gradlew compileJava -Pvendor.version=2026.2.0 "-Pvendor.sha256=${SDK_SHA256:?Set SDK_SHA256 first}"
```

With only a trusted signing key configured, changing the version is enough when both releases use that key and provide their signatures.

Inspect each classpath using Gradle’s built-in reports.

```sh
./gradlew dependencies --configuration compileClasspath
./gradlew dependencies --configuration runtimeClasspath
```

In a multiproject build, use a task path such as `:client:dependencies`. Declare the bundle in the project that uses it. This Groovy example works with Isolated Projects.

```groovy
// client/build.gradle
dependencies {
    implementation vendor.bundle('client')
}
```

### Keeping local files out of Git

`vendor.local.properties` and the `.vendor/` folder (used with `vendor.cacheMode=project`) belong to one developer's machine and must never be committed. Both plugins keep them out of Git for you:

* Nothing is written to `.gitignore`, so applying the plugin leaves no change for you to commit.
* The entries are added to the repository's local exclude file, `.git/info/exclude`. Git reads it just like a `.gitignore`, but it is never committed or shared.
* It also works when the Gradle project is not at the root of the repository. For example, with this layout:

  ```
  my-repo/
  ├── .git/
  └── consumer-project/
      ├── settings.gradle.kts
      ├── vendor.properties
      └── vendor.local.properties
  ```

  `my-repo/.git/info/exclude` gets:

  ```
  # Added automatically by lv.brain.gradle vendor plugin
  /consumer-project/vendor.local.properties
  /consumer-project/.vendor/
  ```

* Only those two paths are excluded, so a `vendor.local.properties` or `.vendor` folder elsewhere in the repository is not affected.
* Entries that are already there are not added again, and anything else in the exclude file is left as it is.
* Outside a Git repository the plugin does nothing.

To check that it works, run `git status` after the first build: neither `vendor.local.properties` nor `.vendor/` should be listed. `git check-ignore -v consumer-project/vendor.local.properties` shows the line that excludes the file.

**Turning it off.** Set `vendor.gitExclude=false` if you manage ignores yourself (for example, a committed `.gitignore` shared by the whole team):

```
# vendor.properties (or vendor.local.properties)
vendor.gitExclude=false
```

It can also be set for a single run with `-Pvendor.gitExclude=false` or the `VENDOR_GIT_EXCLUDE=false` environment variable. Turning it off does not remove entries that were already added: delete the lines below the `# Added automatically by lv.brain.gradle vendor plugin` comment in `.git/info/exclude` if you want them gone.

## Gradle versions and Isolated Projects

All three plugins (distributor, consumer and patcher) need **Gradle 8.11 or newer** and are compatible with the configuration cache and with **Isolated Projects** (`org.gradle.isolated-projects=true`, or `org.gradle.unsafe.isolated-projects=true` before Gradle 9.7). An older Gradle fails at once with a message that names the plugin and both versions. Every release is tested on the latest Gradle 8 and Gradle 9, and checked to use only the Kotlin standard library that Gradle 8.11 runs plugins with.

What that means for your builds:

* **Each project declares its own vendor dependencies.** `dependencies { implementation(vendor.bundle("client")) }` in the script of the project that needs it works as before, with or without Isolated Projects.
* **`allprojects { }` / `subprojects { }` in the root script** that use `implementation(...)` or `vendor.bundle(...)` configure the other projects from the outside, which Isolated Projects forbids for every plugin. Without Isolated Projects the consumer plugin still prepares all projects before the root script runs, so those scripts keep working. With Isolated Projects, move the `dependencies { }` block into the script of each project, or into a convention plugin that each project applies.
* **The distributor** tasks (`resolveVendorModules`, `generateVendorIvyRepo`, `packageVendorDistribution`) live in the root project.
* **`vendorDistributor { classifier { ... } }`** is a lambda and cannot be stored in the configuration cache. The build still runs, but its cache entry is discarded. Use category includes (`category("x") { include(...) }` or `vendor.category.<name>`) to keep the cache.
* The configuration cache entry is reused from the second build on, also right after a new version was downloaded.
* An IDE sync (`idea.sync.active`) is configured differently from a command-line build, so it gets a configuration cache entry of its own and leaves the entries of command-line builds alone.
* The [samples](https://github.com/brain-lv/gradle-vendor-plugin/tree/main/samples) run with Isolated Projects switched on.
* The authentication token is only used to download the archive; it is not stored in the configuration cache.
* Gradle downloads the archive, so behind a company proxy Gradle's own settings apply (`systemProp.https.proxyHost`,
  `systemProp.https.proxyPort` and so on in `gradle.properties`); see [Behind a company proxy](distributor.md#behind-a-company-proxy).

## Several vendor distributions in one build

A consumer build can use the distributions of several vendors. Name them in `vendor.distributions` and configure each with its own keys:

```properties
# vendor.properties of the consumer
vendor.distributions=acme, beta

vendor.acme.version=2026.1.0
vendor.acme.url=https://repo.example.com/acme/vendor-sdk-{version}.zip
vendor.acme.sha256=<paste the trusted 64 hex digits>

vendor.beta.version=5.4.0
vendor.beta.url=https://repo.example.com/beta/vendor-sdk-{version}.zip
vendor.beta.signing.publicKey=MCowBQYDK2VwAyEA...
```

```kotlin
dependencies {
    implementation(vendor.from("acme").bundle("client"))
    implementation(vendor.from("beta").module(name = "beta-core"))
}
```

* Every key of a single distribution works per name: `vendor.<name>.version`, `url`, `localZip`, `localDir`, `authToken`, `sha256`, `verify`, `allowHttp`, `signing.publicKey`, `allowInsecureProtocol`. The group of the bundles is read from each distribution (the `vendor.group` of its distributor), so it is not configured here. The environment variables are `VENDOR_<NAME>_VERSION`, `VENDOR_<NAME>_URL`, and so on.
* The unnamed distribution (`vendor.version`, `vendor.url`, ...) can stay next to the named ones and is used by `vendor.bundle(...)` directly. Without it, `vendor.bundle(...)` fails and asks for `vendor.from(...)`.
* Each distribution is unpacked into its own folder (`<cache>/<name>/<version>`), so two vendors with the same version number never mix, and each module is looked up only in the distribution that has it.
* `vendor.alignVersions`, `vendor.cacheMode`, `vendor.clashCheck`, `vendor.clashIgnore`, `vendor.strict`, `vendor.checks.off` and `vendor.gitExclude` apply to all of them.
* When two distributions publish the same module (`group:name:version`) with different content, for example two bundles named `com.acme.bundle:core` because both distributors use the same `vendor.group`, the build fails and lists them. Build one of them with its own `vendor.group` and `vendor.jarGroup`.

## Which vendor jars your code needs to compile

`./gradlew analyzeVendorDependencies` (`analyzeTestVendorDependencies` for the test source set, and so on) compiles the source set and works out from its classes which vendor jars the compile classpath really needs:

1. the jars of the vendor classes your code uses (in signatures and in method bodies), and
2. the jars of every class the API of those classes exposes: supertypes and the types in the signatures of their public, protected and package-private members, followed class by class through all vendor jars of the runtime classpath. `--visibility=public|protected|package|private` changes which members count (default `package`).

```
Vendor dependencies of project ':app' (source set 'main'): the code needs 23 of 412 vendor jar(s) to compile (9 used directly, 14 through their API); 371 vendor jar(s) on the compile classpath are not needed, 0 needed jar(s) are runtime only. Report: .../build/reports/vendor-dependencies/main.txt
  suggested vendor.compilePackages=com.acme.platform.bo,com.acme.platform.core,com.acme.platform.service
```

The report (`build/reports/vendor-dependencies/<source set>.txt` and `.json`) lists every needed jar with the reason (`com.acme.App uses com.acme.platform.core.Trade`, or `protected API of com.acme.platform.core.Trade uses org.example.time.Instant`), the vendor jars on the compile classpath that compiling does not need, needed jars that are only on the runtime classpath (marked `!`), and the vendor packages your code uses. Put the suggested packages into `vendor.compilePackages` of the distributor, so that the next distribution puts only those jars, and what their API needs, on the compile classpath of every consumer.

The task only reads files and changes nothing; it is not part of `build`.

## Vendor jars that clash with your own dependencies

When the distribution was built with `vendor.compilePackages`, your project compiles against a few vendor jars but **runs** with all of them, including the vendor's copies of third-party libraries (for example `org.lite:commons-lite:3.8`). By default [alignment](#automatic-bundle-version-alignment) rewrites matching requests before this check. With alignment disabled, the project could compile against one jar and run with another. To catch this, the task `verifyVendorClasspath` (`verifyTestVendorClasspath` for the test source set, and so on) runs before `compileJava` and fails when the **same `group:artifact` has a different version**:

```
Vendor runtime jars clash with the dependencies of root project 'app' (source set 'main'):

  org.lite:commons-lite
      vendor distribution:  3.8
      project ':' asks for 3.12  [compile + runtime classpath]
      runtime classpath gets:  3.12
```

It counts as a clash when

1. the runtime classpath does not end up with the version the vendor distribution asks for, because your project or one of your dependencies requires another one, or
2. a dependency declared by one of your projects, `compileOnly` included, asks for another version than the vendor does.

A third-party library that asks for a *lower* version than the vendor's is not a clash (the vendor version wins, as usual). Ways out: use the vendor's version in your build, take the library from the vendor bundle, or accept the difference with `vendor.clashIgnore`.

* The check is fast, is skipped while nothing changed, and never runs during a Gradle sync.
* It only knows the coordinates the distribution gives a jar. A vendor jar whose identity was guessed from its file name (group `<vendor.jarGroup>.<category>`) is not recognised as `org.lite:commons-lite`, so versions cannot be compared. When your runtime classpath has a library with the same artifact name, the check prints a warning instead, because both jars may end up on the classpath:

  ```
  Vendor jars named only by their file may be the same library as a dependency of project ':app' (source set 'main'):
    vendor lv.brain.vendor.core:commons-lite:3.8  and  org.lite:commons-lite:3.12 (asked for by project ':app')
  ```

  Give the jar its real coordinates with a `vendor.rule.<n>` on the distributor side and the clash check compares the versions, or list either coordinate in `vendor.clashIgnore`. This warning also runs for distributions without runtime-only jars, as long as `vendor.clashCheck` is `auto`.
* It is active when the distribution has runtime-only jars (`vendor.clashCheck=auto`, the default). Older distributions, and distributions built without `vendor.compilePackages`, are not checked for clashes; they only get the warning about jars named by their file.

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

## Review version selection

Use `vendor.alignment.mode=report` to log requested and vendor versions while Gradle resolves normally. The default `vendor` aligns matching requests. Set `prefer` to align equal or lower numeric requests while leaving newer and nonnumeric requests to Gradle. Set `off` or `vendor.alignVersions=false` to disable alignment. The legacy false switch takes precedence.

```properties
vendor.alignment.mode=vendor
vendor.alignment.downgrade=fail
vendor.alignment.exclude=org.example:patched,com.internal:*
```

A downgrade compares dotted numeric parts, so 3.10 is newer than 3.9. Qualifiers, ranges and dynamic versions are outside this comparison. With default alignment those requests still follow the SDK. Review them using `dependencyInsight`. The downgrade policy accepts `warn` (default), `allow` or `fail`. Exclusions skip alignment only. Classpath checks and Gradle constraints still apply.

Shared ZIPs use a hash of the source and verification settings plus the archive digest. Different SDKs with the same version can coexist. Project cache mode retains its old paths. Give simultaneous builds of different SDKs separate project directories when using that mode.
