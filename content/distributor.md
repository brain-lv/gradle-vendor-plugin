<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Distributor plugin (`lv.brain.vendor-distributor`)

Build a versioned SDK from local JARs, review its dependency tree and choose what extensions can compile against.

These examples target 5.0.0. If the release is unavailable on the Plugin Portal, [try the local demo](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md#the-first-run).

The distributor plugin turns a folder of vendor jars into a versioned ZIP that holds a ready-made repository. Apply it in `settings.gradle(.kts)` of the build that holds the vendor folder.

## Setup

Suppose you maintain a repository containing third-party or internal JARs organized like this:

```
vendor-sdk-repo/
├── vendor/
│   ├── client/lib/
│   │   ├── example-log-api-2.0.16.jar
│   │   └── example-json-2.11.0.jar
│   └── server/lib/
│       ├── example-util-33.3.1-jre.jar
│       └── custom-protocol-2.4.1.jar
├── vendor.properties
└── settings.gradle.kts

```

### Getting started (`initVendorDistributor`)

Four keys are required: `vendor.version`, `vendor.group`, `vendor.jarGroup` and at least one `vendor.category.<name>`.
Most distributions add `vendor.dir`, `vendor.rule.<n>`, `vendor.compilePackages` and `vendor.identify`. Everything else is [advanced](reference.md#distributor-properties-vendorproperties)
and has a sensible default.

To start from the jars you have rather than from an empty file, apply the plugin (Step 2) and run

```
./gradlew initVendorDistributor
```

It works even while `vendor.properties` is still the generated sample, and writes `build/vendor/vendor.properties.suggested`:

* `vendor.group` and `vendor.jarGroup` (`com.example.vendor` while they are not set: replace it with your own reverse domain);
* one `vendor.category.<name>` per top folder of the vendor folder (`vendor.category.core=**` when all jars are in one folder);
* a `vendor.rule.<n>` for the jars that name no group of their own (they would otherwise get `<vendor.jarGroup>.<category>`), with the main package of their classes as the group;
* `vendor.compilePackages`, guessed from the largest package of the jars without Maven metadata (the vendor's own code).

Review it, copy what fits into `vendor.properties`, and run `./gradlew vendorReport` to see the result. Nothing else is changed.

### Step 1: Configure `vendor.properties`

Create `vendor.properties` in the root of your distributor repository (on the first run without one, the plugin creates a sample for you, see [The first run](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/README.md#the-first-run)):

```
# Required: version of the packaged ZIP and generated bundles
vendor.version=2026.1.0

# Required: group of the bundles consumers use (com.acme.sdk.bundle:client)
vendor.group=com.acme.sdk

# Required: group of the jars whose group is found nowhere (com.acme.sdk.lib.client:<name>)
vendor.jarGroup=com.acme.sdk.lib

# Optional: custom folder path if your JARs aren't in ./vendor
# vendor.dir=third-party-jars

# Required, at least one: categories, one bundle each (or use category(...) in settings.gradle.kts).
# vendor.category.core=** puts every jar into one bundle.
vendor.category.client=client/lib
vendor.category.server=server/lib

# Optional: group for custom JARs that carry no Maven coordinates of their own
vendor.rule.1=^custom-(.+)-(\d+.*)\.jar$ -> lv.brain.vendor.custom

# Optional: only the vendor's API jars (and what their API needs) on the consumers' compile classpath
vendor.compilePackages=com.vendor

# Optional: find the real coordinates of jars without Maven metadata on Maven Central
vendor.identify=central

# Optional, for CI: every check fails instead of warning
# vendor.strict=true

```

Without `vendor.group`, `vendor.jarGroup` or a category the build stops and shows both ways to set them (here or in
the settings block). A key the plugin does not know is reported with the closest known one (`Unknown key vendor.compilePackage in
vendor.properties, did you mean vendor.compilePackages?`).

### Step 2: Configure `settings.gradle.kts`

Apply `lv.brain.vendor-distributor` and group your JARs into named categories. The required settings can be set here
instead of in `vendor.properties`; a value set here wins:

```
plugins {
    id("lv.brain.vendor-distributor") version "5.0.0"
}

rootProject.name = "vendor-sdk-distributor"

vendorDistributor {
    group.set("com.acme.sdk")
    jarGroup.set("com.acme.sdk.lib")
    slimJars.set(true)

    category("client") {
        include("client/lib/**")
    }

    category("server") {
        include("server/lib/**")
    }
}

```

#### Groovy DSL (`settings.gradle`)

The same configuration in Groovy; use `=` or `.set(...)` for properties:

```groovy
plugins {
    id 'lv.brain.vendor-distributor' version '5.0.0'
}

rootProject.name = 'vendor-sdk-distributor'

vendorDistributor {
    slimJars = true
    // vendorDir = new File(rootDir, 'vendor')      // default: <root>/vendor
    // property 'vendor.publish.url', 'https://repo.acme.com/vendor'   // any vendor.* key

    category('client') {
        include 'client/lib/**'
    }

    category('server') {
        include 'server/lib/**', '**/shared/*.jar'  // several patterns in one call
    }

    category('misc') {
        include '**'                                // catch-all: the jars no other category takes
    }
}
```

Every `vendor.*` key can be set in this block with `property(key, value)`; the most used ones also have a typed name
(`slimJars`, `compilePackages`, `identify`, `strict`, `exclude`, `zip`, ..., see the DSL column of the
[reference](reference.md#distributor-settings)). A typed property wins over every other source;
`property(...)` wins over `vendor.local.properties` and `vendor.properties` but not over `-P`, `-D` and environment
variables, so a developer or CI can still override it.

Full control with a closure (it runs first; return `null` to let the `include` patterns decide; a closure disables up-to-date checks and the configuration cache for the vendor tasks):

```groovy
vendorDistributor {
    classifier { String relativePath, File jar ->
        relativePath.startsWith('client/') ? 'client' : null
    }
}
```

#### How `include` works

* Patterns are Ant-style (like Gradle's own `include(...)`) and relative to the vendor directory: `*` stays inside one folder, `**` matches any number of folders (including none), `{a,b}` and `[abc]` are supported.
* `client/lib/**`, `**/client/**`, `client/**/*.jar`, plain `client/lib` and `client/lib/` all select the jars below `client/lib`. A leading `./` or `<vendor dir name>/` (e.g. `vendor/client/**`) is ignored.
* Only jars matched by an `include` become modules and are put into a bundle. Jars that match nothing are not modules but are still packaged as plain files, and the build warns about them (naming the first few). They are not read either: no task opens, hashes or looks them up (`identifyVendorJars` included), and a change to them does not make the distributor tasks run again. (With a custom `classifier { }` every jar is read, since only the classifier knows its category.) To keep them in a bundle, add a catch-all category: `vendor.category.misc=**` or `category("misc") { include("**") }`. A catch-all category is matched after every other category, whatever its name or position, so it only takes what the others leave.
* The generated `ivy/` folder, a top-level `build/` folder and hidden folders and files (`.gradle`, `.vendor`, `.git`, `.idea`, ...) are never scanned or packaged. Leave out more with `vendor.exclude` (folder names or Ant-style patterns, comma separated) or `exclude.add("tools/legacy")` in the DSL.
* A category that matches no jar prints a warning with its patterns, so typos are visible.
* If you declare no category at all, every jar goes into the `core` bundle.
* Categories declared in the `vendorDistributor` block are checked before `vendor.category.<name>` entries of `vendor.properties`; the first category whose include matches a jar wins (catch-all categories last).
* A jar that exists at several paths with the same coordinates is packaged once and belongs to every category it was found in.
* `include(...)` only means "select these jars" **inside** `category("…") { }`. Anywhere else in `settings.gradle.kts` (directly in `vendorDistributor { }`, or after it) it is Gradle's own project include and would create a bogus project such as `:client/lib/**`; the plugin stops with an explanatory message when that happens.

#### How a jar's `group:artifact:version` is chosen

The plugin uses, in this order: the Maven metadata a jar carries (`pom.properties`, `pom.xml`), then the first `vendor.rule.<n>` that matches the file name, then, with [`vendor.identify`](#identifying-jars-in-a-repository-vendoridentify), a repository that holds exactly this file (found by its SHA-1), then a repository file with the same name, then an explicit manifest group. Before guessing a group from packages or module names, the [offline catalogue](recognizer.md#inspect-recognition-evidence) checks for matching filename and package evidence. The final fallback is the file name with the group `<vendor.jarGroup>.<category>`.

A manifest is often good but incomplete:

* **No group or catalogue match** (no `Implementation-Vendor-Id`): the name and version come from the manifest and the group is guessed (identity `manifest-guessed`) from `Automatic-Module-Name` or `Bundle-SymbolicName` without its last segment (`com.acme.client.api` gives `com.acme.client`), else from the package most of the jar's classes are in (`com/acme/engine/...` gives `com.acme.engine`). At most three segments are kept. The build names the guessed groups so you can check them; a `vendor.rule.<n>` sets the real one. When there is nothing to guess from, the jar gets `<vendor.jarGroup>` and counts as *partly recovered*.
* **No version**: a group the manifest gives is still used, with the name and version from the file name (`widgets-4.2.jar`). Without a group either, the jar is named by its file name.

Append `license=ID` to a filename or package rule to supply a missing licence. Keep the optional origin before the licence. Use one identifier without spaces. For example, in Kotlin settings:

```kotlin
vendorDistributor {
    rules { file("^(acme-.*)-([0-9].*)[.]jar$", "com.acme", license = "LicenseRef-Contract") }
    property("vendor.maven.excludeLicenses", "LicenseRef-Contract")
}
```

[Use the equivalent properties and read about embedded licences](maven-verification.md#keep-vendor-jars-local).

Many real SDKs ship open-source jars without Maven metadata (the Spring jars, for example, have only a manifest that names no group) next to the vendor's own jars that carry nothing at all. Map them with rules on the file name, and say what each one is:

| Origin | Meaning | Looked up in Maven Central |
| ----- | ----- | ----- |
| `open-source` (or `oss`) | A public open-source library. | yes |
| `vendor-public` | Vendor code that the vendor also publishes in a public repository. | yes |
| `vendor-private` (or `vendor`) | Vendor code that is not published anywhere. | never |

```properties
# group 1 of the regex is the name, group 2 (optional) the version
vendor.rule.1=^(spring-boot[a-z-]*)-(\d.*)\.jar$ -> org.springframework.boot open-source
vendor.rule.2=^(spring-security-[a-z0-9-]+?)-(\d.*)\.jar$ -> org.springframework.security open-source
vendor.rule.3=^(spring-[a-z-]+)-(\d.*)\.jar$ -> org.springframework open-source
vendor.rule.4=^(acme-sdk-api)-(\d.*)\.jar$ -> com.acme.public vendor-public
vendor.rule.5=^(acme-[a-z-]+?)(?:-(\d[\w.]*))?\.jar$ -> com.acme.platform vendor-private
```

**By package.** When the file names say little but the code does, match on the packages of the jar's classes with `package:` instead of a regex. The rule takes every jar with a class in one of the packages or below them (`com.acme.engine` also takes `com.acme.engine.impl`, not `com.acme.enginex`); several packages are comma separated:

```properties
vendor.rule.6=package:com.acme.engine -> com.acme vendor-private
vendor.rule.7=package:org.example.util, org.example.text -> org.example open-source
```

When a manifest title or a rule repeats the declared version as a trailing `-<version>`, the recognizer removes that suffix from the inferred artifact name. A title of `example-lib-2.1` with version `2.1` gives `example-lib`. Embedded Maven coordinates retain their published names.

The name and version of a jar a package rule takes come from its file name (`engine-core-3.2.jar` gives `engine-core:3.2`), else the version from the manifest, else `vendor.version`. File name and package rules can be mixed; the first one that matches wins.

**In `settings.gradle.kts`.** The same rules can be written in a `rules { }` block, one call per rule, in the order they are tried, so no numbers are needed. A raw string (`"""..."""`) keeps the regex as it is, without doubled backslashes; the origin is optional:

```kotlin
vendorDistributor {
    rules {
        file("""^(spring-boot[a-z-]*)-(\d.*)\.jar$""", "org.springframework.boot", "open-source")
        file("""^(spring-security-[a-z0-9-]+?)-(\d.*)\.jar$""", "org.springframework.security", "open-source")
        file("""^(spring-[a-z-]+)-(\d.*)\.jar$""", "org.springframework", "open-source")
        packages("com.acme.engine", "com.acme", "vendor-private")
        packages(listOf("org.example.util", "org.example.text"), "org.example", "open-source")
        add("^(legacy-[a-z]+)\\.jar$ -> com.acme.legacy")   // a vendor.rule.<n> value as it is
    }
}
```

```groovy
// settings.gradle (Groovy)
vendorDistributor {
    rules {
        file('^(spring-security-[a-z0-9-]+?)-(\\d.*)\\.jar$', 'org.springframework.security', 'open-source')   // \\ in Groovy strings
        file('^(spring-[a-z-]+)-(\\d.*)\\.jar$', 'org.springframework', 'open-source')   // \\ in Groovy strings
        packages(['com.acme.engine', 'com.acme.util'], 'com.acme', 'vendor-private')
    }
}
```

The rules of the block are tried before the `vendor.rule.<n>` lines of `vendor.properties`, which still work, as does `property("vendor.rule.1", "...")`. A wrong rule stops the build and names the call.

* A rule wins over the manifest, but not over a `pom.properties` or `pom.xml` inside the jar.
* Without a version in the file name, the version comes from the manifest, else `vendor.version`.
* The origin is recorded in `module-dependencies.json` and in the SBOM. Jars without a rule have the origin `unknown`.
* Only `open-source` and `vendor-public` jars, and jars without a rule that carry their own Maven metadata, are looked up in a Maven repository (see [Checking the vendor jars against Maven Central](delivery-checks.md#checking-the-vendor-jars-against-maven-central)); `vendor-private` jars never leave the build.
* `resolveVendorModules` sums up where the groups came from, and `--info` adds one line per jar with its coordinates and the way they were found (`pom.properties in the jar`, `pom.xml in the jar`, `Maven search by SHA-1 in Maven Central`, `Maven search by file name in ...`, the matching `vendor.rule`, `MANIFEST.MF of the jar`):

  ```
  Vendor groups of 15 jar(s): 9 from pom.properties, 3 by Maven search (SHA-1), 1 from vendor.rule, 1 guessed from packages (name and version from the manifest); 1 not recovered (--info names each jar and where its group came from)
  Vendor group: lib/spring-core-6.1.3.jar -> org.springframework:spring-core:6.1.3 (Maven search by SHA-1 in Maven Central)
  Vendor: the group of 1 jar(s) is guessed from their module name or packages, their manifest names none: com.acme.engine (1). Check them; a vendor.rule.<n> sets the real group.
  ```

* Every jar whose group could not be recovered, and so ended up in the default group, is named in a warning, so none is left unmapped by accident. Jars whose manifest gave a name and version but no group (and nothing to guess one from) are listed apart from those nothing in the jar names:

  ```
  Vendor: the group of 1 jar(s) could not be recovered, so they got a default group under lv.brain.vendor:
    nothing in the jar names it (no pom.properties, pom.xml or usable manifest), and no vendor.rule.<n>:
      ext/legacy-helper.jar -> lv.brain.vendor.core:legacy-helper:1.0.0
  Look them up by SHA-1 and file name with vendor.identify=central (or settings, or an Artifactory URL), or give them their real group with a rule such as vendor.rule.1=^(name-prefix.*?)-(\d.*)\.jar$ -> <group> open-source, vendor-public or vendor-private.
  ```

#### Identifying jars in a repository (`vendor.identify`)

Manifests are often not a reliable source: vendors put a product name with a build tag into `Implementation-Title` (`acme-client-nightly-build`), use a placeholder group or copy the manifest of another library. Maven Central knows better. With `vendor.identify=central` the task `identifyVendorJars` asks Central's search API for every jar that carries no Maven metadata of its own:

1. by the jar's **SHA-1**: a hit means Central holds exactly this file, so its coordinates are certain (identity `repository-sha1`). This wins over the manifest.
2. by the jar's **file name** (`<name>-<version>.jar`), when the SHA-1 is unknown (the vendor rebuilt or patched the jar): the coordinates are taken when all hits agree (identity `repository-name`).

Jars a `vendor.rule.<n>` matches are not looked up at all: a rule is the fastest and surest way to name a jar.

```properties
# vendor.properties of the distributor
vendor.identify=central
```

Behind a company proxy, see [Behind a company proxy](#behind-a-company-proxy).

* **Maven Central by default.** The search goes to `https://search.maven.org`, which knows every artifact on Central, not only what a company mirror happens to have cached. A JFrog/Artifactory remote repository that proxies Central does not help here: its search API only sees the files someone already downloaded through it.
* **Your own Artifactory** is still possible, for jars that are only there (internal uploads): `vendor.identify=https://acme.jfrog.io/artifactory`, or `vendor.identify=settings` to take the first Artifactory repository of `settings.gradle(.kts)` with its `credentials { }`. It is searched with Artifactory's REST API (`api/search/checksum`, `api/search/artifact`), which needs a user who may read the repositories; set `vendor.identify.username` and the Gradle property `vendor.identify.password` (or `VENDOR_IDENTIFY_PASSWORD`; a password without a user name is sent as a Bearer token).
* A rate limit (HTTP 429) or a temporary server error (502, 503, 504) is retried up to 3 times, waiting as long as the server's `Retry-After` asks (at most 15 seconds) or 1, 2 and 4 seconds; the same holds for `verifyVendorAgainstMaven`, which also keeps the `.pom` and `.jar.sha1` files of released versions it read in `~/.gradle/caches/vendor-maven/` and does not download them again.
* [Keep vendor JARs local](maven-verification.md#keep-vendor-jars-local) with `vendor.maven.exclude=acme-*.jar,org.example:private-*`. This blocks both identification and verification requests.
* Only the SHA-1 and the file name are sent. Jars a `vendor.rule.<n>` matches are never looked up, and neither are jars with their own `pom.properties` or `pom.xml`.
* The answers are kept in `build/vendor/jar-identities.properties` (`<sha1>=<group>:<name>:<version> sha1|name`, `-` when the repository does not know the jar), so each jar is asked for once; `./gradlew identifyVendorJars --refresh` asks again. `resolveVendorModules` runs it first and needs no network itself.
* **A cache on this machine.** Every answer is also kept in `~/.gradle/caches/vendor-identify/` (one file per search repository), shared by all builds and projects of the machine: a jar that was found once is recognised from then on, also after `clean` or in another checkout, without a request. A hit is kept for good (the same bytes always have the same coordinates); "not known" is believed for 7 days, then asked again. `--refresh` bypasses the cache; deleting the folder is safe.
* **A rule instead of a search.** Jars found by a search are named in a warning, with ready `vendor.rule.<n>` lines (one per group, for files named `<name>-<version>.jar`) to add to `vendor.properties`. With them the jars are recognised by their file name, on every machine and without network:

  ```
  Vendor identify: 3 jar(s) were recognised by a search for their SHA-1 (...). To recognise them without a search, add these lines to vendor.properties ...
    vendor.rule.4=^(spring-core|spring-beans)-(\d[^/]*)\.jar$ -> org.springframework open-source
  ```
* A jar identified by SHA-1 counts as published: `verifyVendorAgainstMaven` checks it, and the SBOM gives it a Maven `purl`.

A jar that carries several Maven descriptors (a fat or shaded jar with the `pom.properties` and `pom.xml` of every library inside it) is identified by its manifest or file name instead, and its dependencies are found from its code.

If two *different* files end up with the same coordinates, only the first one is packaged and the build log warns about the others; identical copies are merged silently. Use a `vendor.rule.<n>` or rename one of them to keep both.

#### Behind a company proxy

The plugins have no proxy settings of their own: they use Gradle's, the standard JVM proxy properties. Set them once in
`gradle.properties` and they apply to the whole build: dependency downloads, the consumer's download of the
distribution, and the requests the distributor tasks make themselves (`identifyVendorJars`, `verifyVendorAgainstMaven`,
`publishVendorMavenRepository`).

```properties
# gradle.properties: the project's, or ~/.gradle/gradle.properties to keep it out of Git
systemProp.https.proxyHost=proxy.acme.com
systemProp.https.proxyPort=3128
systemProp.http.proxyHost=proxy.acme.com
systemProp.http.proxyPort=3128
# hosts reached directly, separated by |, with * as a wildcard
systemProp.http.nonProxyHosts=localhost|127.0.0.1|*.acme.internal
```

* `https.*` applies to `https://` URLs (Maven Central, most repositories), `http.*` to `http://` URLs.
  `http.nonProxyHosts` applies to both.
* **A proxy that asks for a password**: add `systemProp.https.proxyUser` and `systemProp.https.proxyPassword` (and the
  `http.` pair for `http://` URLs). Put the password in `~/.gradle/gradle.properties`, not in the project. The JDK sends
  no Basic credentials when it opens a tunnel to an `https://` URL through a proxy, so also add
  `systemProp.jdk.http.auth.tunneling.disabledSchemes=` (empty). For `http://` URLs, add
  `systemProp.jdk.http.auth.proxying.disabledSchemes=` (empty) if your JDK's default lists `Basic`.
* **A proxy that inspects TLS** shows its own certificate, and the JDK does not trust it (`PKIX path building failed`,
  `unable to find valid certification path`). Give the proxy's root certificate to the distributor tasks with
  `vendor.http.trustCerts=certs/acme-proxy-ca.pem`. A comma-separated list of PEM, DER, `.jks`, `.p12` or `.pfx` files
  is accepted; the password of a trust store goes in `-Pvendor.http.trustStorePassword` or
  `VENDOR_HTTP_TRUST_STORE_PASSWORD`. For Gradle's own downloads, add the certificate to the trust store of the JDK
  that runs Gradle, or point `systemProp.javax.net.ssl.trustStore` at a trust store that holds it.
* Gradle's guide to the same properties: [Accessing the web through a proxy](https://docs.gradle.org/current/userguide/networking.html#sec:accessing_the_web_via_a_proxy).

### Optional: a small compile classpath (`vendor.compilePackages`)

By default every jar of a bundle is on the compile classpath and the runtime classpath. Vendor SDKs usually ship one API of their own plus hundreds of third-party jars that nobody compiles against, and handing all of them to javac and the IDE makes compiling and indexing slow. List the packages of the vendor's own API and only those jars are compiled against; everything else is runtime only:

```properties
# vendor.properties of the distributor (package prefixes, comma separated)
vendor.compilePackages=com.vendor
```

```kotlin
// or in settings.gradle.kts            // or in settings.gradle (Groovy)
vendorDistributor {                     vendorDistributor {
    compilePackages.add("com.vendor")       compilePackages = ['com.vendor']
}                                       }
```

This is where the compile-time gain is: hundreds of jars leave the compile classpath of every consumer (in the [sample](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/README.md), 4 of 16 jars are compiled against).

* A jar with classes in `com.vendor` or a subpackage is a **compile jar**. `com.vend` does not match `com.vendor`.
* Jars that the API of the compile package classes needs are added to the compile classpath automatically, so compiling against a bundle does not fail with `class file for ... not found`. The API is followed class by class, see [below](#which-jars-the-api-needs-vendorcompilevisibility).
* If javac still needs a jar that is not added automatically, add a package of that jar to `vendor.compilePackages`.
* Every other jar is **runtime only**: a bundle puts it on the runtime classpath but not on the compile classpath, and no slim jar is generated for it.
* `resolveVendorModules` reports how many jars ended up on each side (`--info` lists them), and warns if the packages match nothing.
* Without the setting nothing changes: every jar is on both classpaths.

#### Which jars the API needs (`vendor.compileVisibility`)

Starting from the classes in `vendor.compilePackages`, the plugin follows every class their signatures use: the superclass and interfaces, and the types of fields, method parameters, return values and declared exceptions, including generic type arguments. The classes reached are followed in turn, in whichever jar they are, and every jar that holds one of them goes on the compile classpath. Only the classes reached count: a third-party jar is added for the types the vendor API exposes from it, not because of the rest of its own API, and a jar is not added because an unrelated class in the same jar uses something. Method bodies never count.

Which members count is set by `vendor.compileVisibility`; a member counts when both it and its class are at least that visible:

| Value | Members whose signatures count |
| ----- | ----- |
| `public` | public members of public classes |
| `protected` | public and protected members: what code outside the vendor packages, including subclasses, can use |
| `package` (`package-private`, default) | public, protected and package-private members and classes, so code that lives in the vendor's packages compiles too |
| `private` | every member, private ones included |

```properties
vendor.compilePackages=com.acme.platform.core,com.acme.platform.bo
vendor.compileVisibility=public
```

`module-dependencies.json` records for every compile jar why it is one (`compileReason`, e.g. `exposed by acme-core: protected API of com.acme.platform.core.Trade uses org.example.time.Instant`), and `--info` prints the same. To find good packages for `vendor.compilePackages`, run [`analyzeVendorDependencies`](consumer.md#which-vendor-jars-your-code-needs-to-compile) in a consumer project: it lists the vendor packages its code uses.

#### Bundles list only the top modules

A bundle (`vendor.bundle("client")`) depends on the modules of its category that no other module of the category already brings in. A module that another module of the bundle depends on, directly or further down, is reached through that module, so it is not listed a second time; the compile classpath and the runtime classpath are worked out separately. The classpaths are the same as before, but the dependency tree in the IDE and in `dependencies` no longer shows every module both at the top and again below another one (`(*)`).

The consumer plugin needs no change in the build scripts: `implementation vendor.bundle('client')` now simply resolves a smaller compile classpath. A runtime-only module can still be compiled against when it is named explicitly, which is what happens when a project declares the same `group:artifact:version` itself.

### Step 3: Build the Distribution ZIP

Run the packaging task:

```
./gradlew packageVendorDistribution

```

This creates:
`build/distributions/vendor-sdk-2026.1.0.zip`

Upload this ZIP file to your artifact server, S3 bucket, or release page.

Building the same input twice gives the same ZIP.

#### Nothing runs during Gradle sync

Applying `lv.brain.vendor-distributor` does not touch the jars, so an IDE import or sync stays fast no matter how many jars are in the vendor folder. The work happens only when you run one of these tasks:

| Task | Purpose |
| ----- | ----- |
| `resolveVendorModules` | Selects jars by the category includes and resolves the dependencies between them (`build/vendor/module-dependencies.json`). Cacheable. |
| `generateVendorIvyRepo` | Prepares the vendor folder for direct use (`<vendor.dir>/ivy`). Run it once if you point consumers at the folder with `vendor.localDir`. |
| `packageVendorDistribution` | Runs both and builds the distribution ZIP. Cacheable. |

All three are incremental: when no vendor jar or setting changed they are `UP-TO-DATE`. They are registered in the root project of the distributor build, in the task group `vendor`, together with the SBOM, signing, Maven export and diff tasks listed under [Tasks](reference.md#tasks).

The generated `ivy/` folder refers to the jars next to it, so keep `ivy/` inside the vendor folder and do not move jars around after generating it. The ZIP holds the whole vendor folder by default, see [What goes into the ZIP](#what-goes-into-the-zip).

A consumer only accepts distributions with the repository layout of its own plugin version. If a future version changes the layout, the consumer stops with a message asking you to rebuild the distribution with the matching distributor.

**In the distributor build itself** every project gets a `vendor<Category>` configuration (`vendorClient`, `vendorServer`, ...) that depends on the bundle of that category, so the SDK can be compiled and tested from the repository that builds it.

## API-only jars (`vendor.slimJars`)

With `vendor.slimJars=true` the distributor also builds a `-slim.jar` of every compile jar: the same classes and signatures without private members and static initializers, and with every method body replaced by `throw new UnsupportedOperationException("Compile-only stub from a vendor slim jar (vendor.slimJars): put the original vendor jar on the runtime classpath")`. Consumers compile against these and run with the full jars; if a slim jar ever reaches a runtime classpath, that message says so instead of a wrong result.

A slim jar has no `META-INF/services/` files, so compilers do not find annotation processors, compiler plugins or Groovy AST transformations in it: their classes cannot run from a slim jar. To run an annotation processor of a vendor jar, put the full jar on the processor path, for example `annotationProcessor files("<path to the jar>")`.

The gain is small in most builds: `javac` only reads the classes your code uses, and Gradle reads a vendor jar once and remembers it. It helps most with very large jars on slow disks. Use `vendor.compilePackages` for a small compile classpath; switch on `vendor.slimJars` only when you measure a gain.

### Slim jars in IntelliJ IDEA

IntelliJ IDEA (and Android Studio) import a jar that is only on the compile classpath with the *Provided* scope, and they put Provided jars on the classpath of the tests they run themselves. With slim jars a test run by the IDE would then see both the slim and the original jar, and fail with the `UnsupportedOperationException` of the slim jar (distributions from distributor 4.1.0 and older: `java.lang.ClassFormatError: Absent Code attribute in method that is not native or abstract`).

So every module with a slim jar also has a second api variant, `vendorFullApiElements`, with the original jar, the same dependencies and the attribute `lv.brain.vendor.classes=full`. Gradle only selects it when it is asked for. The consumer asks for it while the IDE syncs (the IDE sets the system property `idea.sync.active=true`), so the IDE sees one, complete jar per module, still limited to the compile jars of `vendor.compilePackages`, and navigating into vendor code shows the method bodies. Command-line and CI builds keep compiling against the slim jars, and their configuration cache entries are not affected. `vendor.ideFullJars=false` in the consumer turns this off. Distributions from distributor 4.1.0 and older have no such variant: rebuild them with the current distributor, or let Gradle run the tests (*Settings, Build Tools, Gradle, Run tests using: Gradle*).

To see what Gradle compiles against:

```bash
./gradlew :app:dependencyInsight --configuration compileClasspath --dependency <module>
```

The selected variant is `apiElements` (`org.gradle.usage = java-api`); its file is the `-slim.jar` when slim jars are on. The task `printVendorClasspaths` of the [sample application](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/vendor-app/build.gradle.kts) prints both classpaths.

## What goes into the ZIP

`packageVendorDistribution` packages the whole vendor folder, with its folder structure, into `vendor-sdk-<version>.zip`: the jars of every category, the other jars as plain files, and every other file (documentation, configuration, native libraries). The generated `ivy/` folder, `module-dependencies.json` and the bill of materials `vendor-sbom.cdx.json` are always added, and a `<zip>.sha256` checksum file is written next to the ZIP; the folders and files that are never scanned (see [How `include` works](#how-include-works)) are never packaged.

```properties
# vendor.properties of the distributor (comma separated Ant-style patterns or folder names)
vendor.zip.include=client, server, docs
vendor.exclude=docs/internal, **/*.log
```

```kotlin
// or in settings.gradle.kts
vendorDistributor {
    exclude.addAll("docs/internal", "**/*.log")
    distributionZip { include("client", "server", "docs") }
}
```

`vendor.exclude` leaves files out of everything: they are neither scanned nor packaged. `distributionZip { exclude(...) }`
leaves files out of the full ZIP only.

* `vendor.zip.include` defaults to every file (`**`; a single `*` means the same). The jars of the categories are packaged even when the patterns leave them out, so the distribution always works.
* **Slim ZIP.** `vendor.zip` chooses the ZIPs: `full` (default), `both` or `slim` (DSL: `zip.set("both")`). With `both` or `slim`, `packageVendorSlimDistribution` builds `vendor-sdk-<version>-slim.zip`, and `packageVendorDistribution` runs it; with `slim` the full ZIP is not built. The slim ZIP holds only the jars of the categories, `ivy/`, `module-dependencies.json` and `vendor-sbom.cdx.json`, plus the files of `vendor.zip.slimInclude` (DSL: `slimDistributionZip { include(...) }`). Not to be confused with `vendor.slimJars`, which makes the `-slim.jar` files used for compiling.
* Consumers use either ZIP the same way: point `vendor.url` or `vendor.localZip` at the `-slim.zip` to use it. The two are unpacked into separate folders (`<version>` and `<version>-slim`), so switching between them never mixes their contents.
* A changed file that is packaged runs `packageVendorDistribution` again; the other tasks stay up to date.

## Gradle plugins in the vendor folder

A jar in the vendor folder that is a Gradle plugin (it contains `META-INF/gradle-plugins/<id>.properties`) can be applied by its id in every consumer project, without a version, a `buildscript { classpath ... }` block or `apply plugin`:

```kotlin
// build.gradle.kts of a consumer project
plugins {
    java
    id("com.vendor.tool")
}
```

* The distributor records the plugin ids of such jars (`module-dependencies.json` lists them per module). The jar stays in place, and the jars it needs come with it from the module graph, as for any other module.
* Plugin jars are kept out of the category bundles, so they never land on your application's classpath.
* The consumer settings plugin adds the vendor repository to the plugin repositories of the build. If `settings.gradle(.kts)` declares no `pluginManagement { repositories { } }`, the Gradle Plugin Portal stays available as well.
* Only project plugins can be shipped this way. A settings plugin in the vendor folder cannot be used, because the distribution is unpacked only while the consumer settings plugin is applied.
* Two jars that define the same plugin id stop `generateVendorIvyRepo` with a message naming both.

## Build cache

`resolveVendorModules`, `generateVendorIvyRepo` and `generateVendorSbom` can be taken from the Gradle build cache, so a clean checkout, a CI agent or a teammate does not redo the work when the vendor jars and settings are the same. `packageVendorDistribution` is not cached on purpose: building the ZIP from the cached results takes a few seconds, while storing and loading a ZIP of every vendor jar in the cache takes longer. Turn the build cache on in the distributor's `gradle.properties`:

```properties
org.gradle.caching=true
```

* The results do not depend on where the project is checked out, so a shared remote build cache works across machines and CI agents.
* The distribution ZIP and the slim JARs are reproducible: building the same input again gives the same bytes.
* Any change to a vendor JAR's content, a property or a DSL setting runs the affected tasks again; changing a file's timestamp alone does not.
* Without the build cache the tasks are still skipped as `UP-TO-DATE` while nothing changed.
* When some jars change, `resolveVendorModules` reads only those again: what each jar references is kept in `build/vendor/scan-cache` and reused while the jar's content is the same. Deleting the folder is safe; it is filled again on the next run.
* A `classifier { ... }` closure cannot be cached; use category includes to keep the tasks cacheable.

How long it takes, measured on an SDK of 300 jars (282 MB: 20 renamed copies of 15 real open-source jars, so every class exists 20 times), on a laptop (Apple silicon, JDK 17, Gradle 9.9) with a warm Gradle daemon:

| Build | Time |
| ----- | ----- |
| Distributor, first run (scan every jar, generate, package) | 12.8 s |
| Distributor, nothing changed (`UP-TO-DATE`) | 2.0 s |
| Distributor, one jar changed | 13.0 s |
| Distributor, clean checkout with a build cache hit | 6.6 s |
| Consumer, first build (unpack, resolve both classpaths) | 4.9 s |
| Consumer, next build (configuration cache hit) | 1.6 s |

Most of the time of a distributor run goes into writing the ZIP; a consumer pays only for the first build of a version.

On the consumer side, a `vendor.localZip` that is rebuilt with the same version is unpacked again automatically, and a deleted unpacked copy is restored on the next build.

## Direct dependencies only

The plugin finds out which jars each jar needs, and declares only the dependencies that another dependency of the same jar does not already bring in. With jars 1, 2, 3 and 4 where 3 and 2 depend on 4, and 1 uses all of them:

```
before:  1 -> 2, 3, 4     2 -> 4     3 -> 4
after:   1 -> 2, 3        2 -> 4     3 -> 4
```

* Applies to every jar, whatever its group. Jar 1 still gets jar 4, through 2 and 3: the classpath of a project is the same either way; fewer dependencies are just declared.
* Bundles are not reduced: a bundle lists every module of its category.
* `resolveVendorModules` prints how many dependencies were left out (`--info` lists them).

## Leaving classes and jars out of the dependency check

Sometimes a class or a jar must not take part: a legacy package that references half of the SDK, a shaded copy, a test-only jar, or a helper class that closes a circular dependency. The distributor can exclude them:

```properties
# vendor.properties of the distributor (comma separated classes, packages and jars)
vendor.dependencies.ignore=com.vendor.legacy, com.vendor.util.Internal*, org.shaded.**, client/lib/legacy-, tools/, **/test-*.jar
```

```kotlin
// or in settings.gradle.kts
vendorDistributor {
    dependencies { ignore("com.vendor.legacy", "client/lib/legacy-") }
}
```

```groovy
// or in settings.gradle (Groovy)
vendorDistributor {
    dependencies { ignore 'com.vendor.legacy', 'client/lib/legacy-' }
}
```

An entry with a `/` or ending in `.jar` is a jar; any other entry is a class or package.

An excluded class or jar is **invisible**: it is treated as if it did not exist in the vendor folder, in both directions. What it references creates no dependency, and what references it creates no dependency on the jar that holds it. The jars are still packaged and still belong to their categories; only the dependency check ignores them.

**Classes** are named like in Java source, with dots (`com/vendor/Foo` and `com/vendor/Foo.class` work as well):

* `com.vendor.Foo` excludes that class and its inner classes (`Foo$Inner`), nothing else. `com.vendor.FooBar` stays.
* `com.vendor.shaded` excludes everything in that package and below it. `com.vendor.shadedother` stays.
* `*` stands for any characters inside one name segment, `**` for any characters including dots, `?` for one character: `com.*.internal`, `com.vendor.Old*`, `org.**.impl`.

**Jars** are matched against the path of the jar below the vendor directory, with forward slashes:

* A pattern without wildcards is a **prefix** of that path: `client/lib/legacy-` excludes `client/lib/legacy-1.0.jar` and `client/lib/legacy-tools-2.jar`; `tools/` excludes every jar below `tools`.
* A pattern with wildcards is an Ant style pattern, as in the category includes: `**/legacy-*.jar`, `server/lib/{old,ancient}-*.jar`. A comma inside `{ }` belongs to the pattern.
* A leading `<vendor folder name>/` is accepted, as in the category includes.

What it does and does not change:

* Dependencies and circular dependencies caused only by the excluded classes and jars disappear, and the compile classpath follows.
* Which jars are compile jars because they define a class in `vendor.compilePackages` is **not** changed by an exclusion. An excluded class or jar in a compile package still makes its jar a compile jar.
* `resolveVendorModules` names the excluded jars and warns about every pattern that matched nothing, which is nearly always a typo.
* Only the distributor decides this, in `vendor.properties` or in the `vendorDistributor` block (the block wins when both set the list). Consumers have nothing to configure.

## Fixing dependencies by hand

The distributor matches dependencies from each jar's `pom.xml` against the whole inventory. Without a POM it uses the jar's code. A jar can sort before or after the one that uses it.

For POM dependencies, the distributor looks up the group and artifact together. If several versions match, it uses the declared version or a version managed in the same POM. Management alone does not add a dependency. The scan does not fetch external parent POMs or imported BOMs. If the group differs, a unique artifact name can still match.

If a dependency is wrong or missing, fix it by name using the `moduleId`s in `build/vendor/module-dependencies.json`:

```properties
# vendor.properties of the distributor (comma separated, from->to)
vendor.dependencies.add=app-core->commons-lite
vendor.dependencies.remove=app-ui->legacy-tools
```

```kotlin
// or in settings.gradle.kts
vendorDistributor {
    dependencies {
        add("app-core->commons-lite")
        remove("app-ui->legacy-tools")
    }
}
```

* An added dependency counts like one listed in a `pom.xml`, so it is never the one dropped to break a circle.
* An unknown name fails the build and lists the known ones; a removed dependency that was not found is a warning.

To ignore classes rather than single dependencies, name them in `vendor.dependencies.ignore` (only the dependency check skips them), or in `vendor.ignore` (no check sees them, and they do not count for the Java version of their jar either). Both take classes and packages, comma separated, and wildcards (`com.vendor.Old*`); the ignored classes are still packaged:

```properties
vendor.ignore=com.vendor.ffm, com.vendor.legacy.Old*
```

A `pom.xml` is trusted as it is: a jar with one is not read for its code. To find what a `pom.xml` leaves out, turn on the pom check (`vendor.pomCheck=warn`, or `pomCheck.set("warn")` in the settings block). It reads those jars too and prints the line to add, without changing anything (`vendor.pomCheck=add` adds them instead; under `vendor.strict` a finding fails the build):

```
Vendor pom check: app-core uses commons-lite (4 reference(s), e.g. com.acme.Core -> org.lite.Lite), which its pom.xml does not list. If app-core needs it, add vendor.dependencies.add=app-core->commons-lite, or set vendor.pomCheck=add
```

## Detail logs

`resolveVendorModules` and `identifyVendorJars` write what they did to `build/vendor/logs/`, one file per part, and end with a line that says where:

```
Vendor details of resolveVendorModules: /work/acme-sdk/build/vendor/logs (jars.log, identity.log, dependencies.log, checks.log, dependency-map.log)
```

| File | What it holds |
| ----- | ----- |
| `jars.log` | Which jars were selected for which category, which were skipped, and the `vendor.dependencies.ignore` / `vendor.ignore` entries that matched nothing. |
| `identity.log` | Every jar's `group:artifact:version` and where it came from (pom, rule, Maven search, manifest, guess), the jars whose group could not be recovered, and coordinates used twice. |
| `dependencies.log` | How the graph was built: the compile jars and why, dependencies added or removed by hand, the pom check, broken circular dependencies with their evidence, and the dependencies left out because another path covers them. |
| `dependency-map.log` | Every module, in dependency order: its coordinates, category and jar, identity, origin, compile or runtime only, Java version, each dependency with example class references that cause it, and the modules that use it. |
| `checks.log` | Missing classes, the module path check, licences and the Java version of jars with classes for several versions. |
| `identify.log` | `identifyVendorJars`: for every jar whether it was looked up, skipped (own Maven metadata, a `vendor.rule`) or known from an earlier search, and the answer. |

The files hold every detail, also those the build log shows only with `--info`, so a normal run is enough to find out what happened. A file is only written when its part has something to say; each run replaces the files of the run before.

## Troubleshooting: circular vendor jar dependencies

When two or more jars depend on each other in a circle, the plugin drops one of those dependencies (all jars are still packaged). The warning names the cycle and why each dependency exists:

```
Breaking circular vendor JAR dependency: alpha -> beta
  cycle: alpha -> beta -> alpha
  alpha -> beta   (removed from the module metadata)
      com.alpha.A references com.beta.B (that class is defined in several jars: beta, beta-copy; the first one is used)
  beta -> alpha
      com.beta.B references com.alpha.A
```

* The dropped dependency is the weakest one of the circle: a dependency listed in a jar's own `pom.xml` is kept over one found in the code, and among those found in the code the one with the fewest references is dropped (on a tie, the first in alphabetical order). The result is the same on every machine and every run.

* The lines below a dependency show why the dependency exists. Three examples are shown; `--info` shows up to ten.
* `(that class is defined in several jars ...)` means a shaded or duplicated copy, which can create dependencies that are not real. Remove the copy or keep both jars in the same category. A jar that carries its own copy of a class always uses that copy, so the copy never makes it depend on another jar.
* Classes that are defined in more than one jar are summed up in one line, `Vendor: <n> class(es) are defined in more than one jar (...)`; `--info` lists the jars and examples, and `module-dependencies.json` has them under `sharedClasses`.
* `(matched by artifactId only, the groupId differs)` is a pom dependency that was linked by artifact name alone.
* If one class is the only reason for a dependency that should not exist, ignore it with `vendor.dependencies.ignore` (see above).
* The warning is only printed when `resolveVendorModules` actually runs; `--rerun` forces the task to run again.
