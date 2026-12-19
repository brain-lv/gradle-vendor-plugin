<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Delivery checks

Review missing classes, licence policy, Maven comparisons and module compatibility before shipping.

What the distributor checks before a vendor delivery reaches your customers, and how to review it.

## Reviewing the module graph

```bash
./gradlew vendorReport
```

writes `build/reports/vendor/index.html`, a page of everything `resolveVendorModules` found. It opens in any browser without a network connection, so it can be attached to a ticket or sent to the vendor.

* **Needs attention** collects what you should look at: circular dependencies that were broken (with the reasons for each edge), classes vendor jars use but no jar has, jars that only got the default group, module path problems, dependencies a `pom.xml` does not list, and jars without a licence.
* **For information** lists the packages that only open-source jars miss (usually optional dependencies) and the jars that define the same classes.
* **Jars** lists every jar with its coordinates, categories and whether it is on the compile classpath. Open one to see where its identity, origin, licence and Java version come from, why it is on the compile classpath, each dependency with the classes that cause it, the dependencies that were left out because another one brings them, and the jars that use it. Filter by name, group, licence or category, or show only compile jars or jars that need attention.

The page is written from `module-dependencies.json`, so it always matches the distribution.

## Delivering installations

The plugins check a vendor delivery before your customer runs it, and hand you what an installation needs.

**On the distributor side**

* **Missing classes.** In the HTML report, expand a JAR with a missing-class badge to see the exact names it references. Search for a fully qualified class name to find the affected JARs. The JSON report records these names under `missingClasses[].classesByModule`. Packages used only by open-source libraries appear separately as potentially optional dependencies.

  `resolveVendorModules` warns when vendor code uses classes that are in no vendor jar and not in the JDK, so a jar the vendor forgot to ship is found at build time, not as a `NoClassDefFoundError` at the customer:

  ```
  Vendor: 3 class(es) in 1 package(s) are used by vendor jars but are in no vendor jar and not in the JDK (Java 17): org.slf4j (3 class(es), used by commons-lite). Add the missing jars to the vendor folder, leave them out with vendor.dependencies.ignore if they are optional, or add missingClasses to vendor.checks.off. --info lists the classes; module-dependencies.json has them under missingClasses.
  ```

  `vendor.strict=true` turns it into an error, `vendor.checks.off=missingClasses` turns it off. Classes used only as annotations are not reported.

  Open-source libraries often refer to optional dependencies (Spring Boot, for example, has code for Logback, Tomcat and many more that only runs when they are there). Classes that only open-source jars use (jars marked `open-source`, and jars without a rule that carry their own Maven metadata) are therefore only counted, never failed on:

  ```
  Vendor: 1977 class(es) in 682 package(s) that only open-source jars use are not in the distribution, usually optional dependencies of those libraries (--info lists them; vendor.missingClasses.scope=all reports them as missing).
  ```

  `vendor.missingClasses.scope=all` reports them like the others.
* **Java version.** Each module declares the Java version its classes need. A project that targets an older Java gets Gradle's own error at once, naming the jar, instead of an `UnsupportedClassVersionError` at runtime.

  Some libraries carry classes for several Java versions outside `META-INF/versions`: built for Java 8, with an optional part compiled for Java 22 that is only loaded on a Java 22 runtime. Such a module declares the version **most of its classes** need, so it is not refused on Java 17; `module-dependencies.json` lists the class count per Java version (`classJavaVersions`), and the build log names each jar whose newest classes need more than it declares. `vendor.jvmVersion` changes the rule for all modules, `vendor.jvmVersion.<module>` for one:

  | Value | Declared Java version |
  | ----- | ----- |
  | `main` (default) | the version most classes need; on a tie the newer one |
  | `lowest` | the version of the oldest classes |
  | `highest` | the version the newest class needs (the strictest) |
  | `off` | none: Gradle accepts the jar on any Java |
  | `8`, `17`, ... | exactly this version |

  ```properties
  vendor.jvmVersion.term-lib=8        # or in settings.gradle.kts: jvmVersions.put("term-lib", "8")
  ```

  To leave the optional classes out of the count altogether, name their package in `vendor.ignore`. They are still packaged, but they count for no Java version, make no dependency and are not checked for missing classes, so the module declares the version of the remaining classes, whatever the rule:

  ```properties
  vendor.ignore=org.example.term.ffm  # or in settings.gradle.kts: ignore.add("org.example.term.ffm")
  ```
* **Bill of materials.** `generateVendorSbom` writes a [CycloneDX](https://cyclonedx.org/) [software bill of materials (SBOM)](https://cyclonedx.org/capabilities/sbom/) (`vendor-sbom.cdx.json`) with every vendor jar, its SHA-256, its licenses (from the `pom.xml` or `Bundle-License`), a `pkg:maven` URL when the jar has real coordinates, and the dependencies. It is packaged into every distribution ZIP.
* **Checksum.** `packageVendorDistribution` writes `vendor-sdk-<version>.zip.sha256` next to the ZIP. Publish it with the ZIP. To prove who built it as well, sign it: see [Signed distributions](#signed-distributions).
* **Java module path.** Jars that work on the class path can fail on the module path. `resolveVendorModules` warns when one module name (from `module-info` or `Automatic-Module-Name`) is used by several jars, or when a package is split between named modules; `module-dependencies.json` lists every module name and every split package under `jpms`. `vendor.strict=true` makes it an error, `vendor.checks.off=jpms` turns it off.
* **What changed.** `./gradlew diffVendorDistribution --baseline=<earlier vendor-sdk zip>` (or `vendor.diff.baseline`) lists jars added, removed and changed, new and dropped dependencies, Java version changes, and the public classes, methods and fields that are gone, in `build/reports/vendor-diff/diff.txt` and `diff.json`.
* **A Maven repository.** `exportVendorMavenRepository` writes every module and bundle as a normal Maven repository (`build/vendor-maven-repo`: jars, slim jars, `pom.xml`, Gradle module metadata, checksums), usable without the consumer plugin. `publishVendorMavenRepository` uploads it with HTTP `PUT` to `vendor.publish.url` (Nexus, Artifactory, or a `file:` folder), with `vendor.publish.username` and the password from the Gradle property `vendor.publish.password` or the environment variable `VENDOR_PUBLISH_PASSWORD`.

**On the consumer side**

* **Checksum check.** With `vendor.sha256=<64 hex digits>` the ZIP is checked before it is unpacked; a damaged or swapped file fails the build and is not unpacked.
* **Vendor files in the installation.** `vendor.files("conf")` is a file tree of a folder of the distribution (configuration, native libraries, licenses), and `vendor.file("conf/app.properties")` a single file:

  ```kotlin
  distributions {
      main {
          contents {
              from(vendor.files("conf")) { into("conf") }
              from(vendor.files("native/linux-x64")) { into("lib/native") }
          }
      }
  }
  ```

  The files must be in the ZIP (`vendor.zip.include`; a slim ZIP holds only `vendor.zip.slimInclude`).
* **Duplicate classes.** `verifyVendorClasspath` warns when a vendor jar shares classes with another jar of the runtime classpath, for example the vendor's `commons-lite-3.8.jar` and your own copy of the same library under another name:

  ```
  Vendor jars share classes with other jars of the runtime classpath of project ':app' (source set 'main'):
    commons-lite-3.8.jar (vendor) and lite-copy-1.0.jar: 1 class(es), e.g. org.lite.Lite
  ```

  `vendor.strict=true` in the consumer makes it an error, `vendor.checks.off=duplicateClasses` turns it off. Only jars of external libraries are compared; your own projects are not built for it.

## Checking the vendor jars against Maven Central

Packaging (including slim ZIPs) and `vendorReport` now run `verifyVendorAgainstMaven` automatically. This can send public coordinates to Maven Central. Review the [repository and privacy settings](maven-verification.md) before upgrading. Compare the original vendor files, then use the [dependency submission recipes](dependabot.md) to review known advisories separately.

Run `./gradlew verifyVendorAgainstMaven` for the text and JSON reports alone. For matching artifacts the task also reads available published POMs. With `vendor.strict=true`, missing published dependency paths and denied published licences can still fail independently of the byte comparison. See [licence policy](#licence-policy).

## Signed distributions

A checksum proves the ZIP is intact; a signature also proves who built it. The keys are plain Java keys (Ed25519, RSA or EC), so nothing else has to be installed.

1. Create a key pair once on the distributor side:

   ```bash
   ./gradlew generateVendorSigningKey
   ```

   It writes `build/vendor-signing/vendor-signing.key` (secret) and `vendor-signing.pub`, and prints the line for consumers. Move the private key to a safe place; the task never overwrites an existing key.
2. Sign every distribution ZIP: set `vendor.signing.key=<path to the key file>` in the distributor's `vendor.properties`, or put the key itself into the environment variable `VENDOR_SIGNING_KEY` (for CI). `packageVendorDistribution` then writes `vendor-sdk-<version>.zip.sig` next to the ZIP; publish it at the same URL with `.sig` appended.
3. Consumers set the public key, as a path to the `.pub` file or as the one-line value the task printed:

   ```properties
   vendor.signing.publicKey=MCowBQYDK2VwAyEA...
   ```

   The ZIP is checked before it is unpacked; a missing signature or one that does not match fails the build and nothing is unpacked. A downloaded distribution brings its `.sig` from the same place; for `vendor.localZip` it must lie next to the ZIP.

## Licence policy

The licences of the vendor jars come from their `pom.xml` or their manifest (`Bundle-License`). A policy turns them into a check:

```properties
# vendor.properties of the distributor (comma separated, * is a wildcard)
vendor.licenses.allow=Apache-2.0, MIT, BSD-*, EPL-2.0
vendor.licenses.deny=GPL-*, AGPL-*
```

* Licence names are matched both as written and as their SPDX id, so `The Apache Software License, Version 2.0` and `https://www.apache.org/licenses/LICENSE-2.0` both count as `Apache-2.0`.
* A jar passes when one of its licences is allowed and not denied (a dual-licensed jar needs one acceptable licence). Without `allow`, every licence that `deny` does not name is fine.
* A jar that fails stops `resolveVendorModules` with the list of jars and licences. Jars marked `vendor-private` are not checked.
* Jars that declare no licence are a warning; `vendor.strict=true` makes them an error and `vendor.checks.off=licenses` turns the warning off. Many jars name their licence only in the `pom.xml` published to Maven Central: `verifyVendorAgainstMaven` reads it there, checks it against the same policy, and fails under `vendor.strict` too.
* The SBOM carries the SPDX id where one is known.

## Review an SDK upgrade

Keep the previous full distribution ZIP. Point the distributor at the new delivery. Place your compiled extension JARs in `extensions/` and run the following from the distributor project.

```sh
./gradlew diffVendorDistribution --baseline=previous.zip
./gradlew checkVendorCompatibility --baseline=previous.zip -Pvendor.extensions=extensions
```

Open `build/reports/vendor-diff/index.html` for the whole delivery or `build/reports/vendor-compatibility/index.html` for the extension review. Both directories include `diff.json` and `diff.txt`. Add `-Pvendor.failOnImpact=true` to fail on affected references after writing the reports. For patched SDKs run `./gradlew vendorPatchStatus` first and append `-Pvendor.patchReport=build/reports/vendor-patches/status.txt` to the comparison. Refresh that file after each upgrade and check it for private information before sharing.

When either side has several versions, the comparison matches exact versions and reports the rest as additions and removals. Review changed licences, bundle names and compile visibility. The API inventory includes modifiers, hierarchy, generic signatures, constants and separate entries under META-INF/versions. A removed signature is a review item. It can reflect a compatible change.

The extension scan compares the combined API of the entire old and new SDK. It reports direct class, method and field references to removed symbols. A symbol retained in a different bundle can mask a break. It does not simulate JVM linkage, inheritance, reflection, dynamic calls or multi-release runtime selection. Recompile and run integration tests on the target JDK before approving an upgrade.

For duplicate coordinates, identical copies share one module. Equivalent repackaging ignores ZIP order, timestamps and selected manifest build fields. Different content warns with both paths, categories and hashes. Warning mode keeps the first file for all matching bundles. Strict mode stops. Ask the supplier to correct the delivery before relying on either variant.
