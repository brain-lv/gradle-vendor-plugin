<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Troubleshooting

Start from what you see. Each entry says what to run or read, and which setting changes it. The full list of messages is in [Errors and what they mean](reference.md#errors-and-what-they-mean).

## First: where the plugin looks

| What | Where |
| ----- | ----- |
| Which value each `vendor.*` key has, and where it came from | `./gradlew vendorConfig` |
| Every finding of a check, with what to do | `build/reports/problems/problems-report.html` (Gradle 8.13 or newer) |
| Why a jar got its group, category and dependencies (distributor) | `build/vendor/logs/` (`identity.log`, `jars.log`, `dependencies.log`, `dependency-map.log`, `checks.log`) |
| The module graph as data (distributor) | `build/vendor/module-dependencies.json` |
| The module graph as a page (distributor) | `./gradlew vendorReport`, then `build/reports/vendor/index.html` |
| Each step in the build log | add `--info` |

## A value is not the one I set

Run `./gradlew vendorConfig`. It lists each key the plugin read, its value and its source:

```
Vendor configuration of lv.brain.vendor-distributor in /work/vendor-sdk
Highest first: settings block > -P or gradle.properties > -D > environment variable > property() > vendor.local.properties > vendor.properties

  vendor.compileVisibility = public   [settings block]
  vendor.group             = com.acme.sdk   [vendor.properties]
  vendor.zip               = both   [Gradle property (-P or gradle.properties)]

Not set, so their defaults apply:
  vendor.pomCheck
  ...
```

- A value from a higher source hides the one you edited. A forgotten line in `vendor.local.properties` or `~/.gradle/gradle.properties` is the usual cause.
- A key listed under "Set, but not read" is misspelt, or belongs to the other plugin. The build also warns about it with a suggestion.
- Passwords, tokens and private keys are shown as `****`.

## A jar is missing from the distribution

1. Look for `Vendor: <n> jar(s) match no category and are left out of the distribution`. Add an include for the jar to a category, or a catch-all category such as `vendor.category.misc=**`.
2. Check `vendor.exclude` and `vendor.zip.include` in `vendorConfig`: they leave jars or folders out on purpose.
3. `jars.log` lists every jar that was read and every jar that was skipped, with the reason.

## A jar has the wrong group, name or version

1. Run `./gradlew resolveVendorModules --info`, or read `build/vendor/logs/identity.log`. There is one line per jar: `Vendor group: <jar> -> <coordinates> (<how>)`.
2. Fix it with a `vendor.rule.<n>`: by file name, or by package (`package:com.acme -> com.acme.sdk vendor-private`). Rules come before everything else. See [How a jar's `group:artifact:version` is chosen](distributor.md#how-a-jars-groupartifactversion-is-chosen).
3. For open-source jars with no metadata, `vendor.identify=central` finds the real coordinates by their SHA-1. See [Identifying jars in a repository](distributor.md#identifying-jars-in-a-repository-vendoridentify).

## A class is missing when the application compiles

1. Run `./gradlew analyzeVendorDependencies` in the consumer. `build/reports/vendor-dependencies/main.txt` says which vendor jars your code uses and why.
2. With `vendor.compilePackages`, the compile classpath holds only the jars your API packages expose. Raise `vendor.compileVisibility` (`public`, `protected`, `package`, `private`), or add the package to `vendor.compilePackages`. See [Which jars the API needs](distributor.md#which-jars-the-api-needs-vendorcompilevisibility).
3. `module-dependencies.json` says for every module whether it is a compile jar, and why (`compileReason`).

## A test run by IntelliJ IDEA fails with `Compile-only stub` or `Absent Code attribute`

`UnsupportedOperationException: Compile-only stub from a vendor slim jar`, or with distributions from distributor 4.1.0 and older `java.lang.ClassFormatError: Absent Code attribute in method that is not native or abstract`, means a slim jar is on the classpath of a running program. IntelliJ IDEA puts compile-only jars on the classpath of the tests it runs itself. Rebuild the distribution with distributor 4.1.1 or newer and sync the IDE again; check that the consumer does not set `vendor.ideFullJars=false`. See [Slim jars in IntelliJ IDEA](distributor.md#slim-jars-in-intellij-idea). Running tests through Gradle (*Settings, Build Tools, Gradle, Run tests using: Gradle*) also avoids it.

## A class is missing at run time

1. The distributor warns with `Vendor: <n> class(es) in <m> package(s) are used by vendor jars but are in no vendor jar`. The problems report and `checks.log` list the packages and the jars that use them.
2. If the classes come from a jar the vendor did not ship, add it to the vendor folder. If they are optional, name them in `vendor.dependencies.ignore`. See [Delivering installations](delivery-checks.md#delivering-installations).
3. A dependency the bytecode scan cannot see, such as one loaded by reflection, is added by hand with `vendor.dependencies.add=from->to`. See [Fixing dependencies by hand](distributor.md#fixing-dependencies-by-hand).

## A dependency appears directly under the bundle

Run `./gradlew dependencies --configuration compileClasspath` in the consumer project.
If Spring Boot brings in Spring Context, expect Context only below Boot. A shared
dependency such as Spring Core can appear under two libraries that both need it.
Gradle marks a repeated subtree with `(*)`.

If Gradle shows the expected tree but IntelliJ shows extra direct entries, reload the Gradle project.
If both show duplicates, check the bundle's `ivy/<bundle-group>/<category>-<version>/<category>-<version>.module`
inside the actual ZIP. The `apiElements` dependencies are the direct compile entries and
`runtimeElements` lists the direct runtime entries. A rescan alone leaves an existing ZIP unchanged.
Rebuild with `./gradlew packageVendorDistribution --rerun-tasks`, point the consumer at the new
distribution and update its checksum from the trusted distributor output.

Open `build/vendor/module-dependencies.json` and check the parent's `dependsOn` list.
For example, if Spring Boot declares Spring Core 6.1.3 and the folder also contains 5.3.0,
the older copy can still appear directly under the bundle because the bundle includes both jars.

`No unique version matched` means several jars share the requested group and artifact and
the embedded POM cannot identify one of them. The distributor skips that POM link.
Remove unintended copies or set `vendor.dependencies.add=from->to` using the actual module IDs.
Run `./gradlew generateVendorIvyRepo --rerun-tasks` and check the graph again.
See [Fixing dependencies by hand](distributor.md#fixing-dependencies-by-hand).

## The same library is on the classpath twice

`Vendor runtime jars clash with the dependencies of ...`, or `Vendor jars share classes with other jars of the runtime classpath`: the vendor ships a copy of a library your build also gets from Maven. Exclude one of the two, or list it in `vendor.clashIgnore`. See [Vendor jars that clash with your own dependencies](consumer.md#vendor-jars-that-clash-with-your-own-dependencies).

## The download fails

| Symptom | What to do |
| ----- | ----- |
| `407 Proxy Authentication Required`, or a timeout behind a company proxy | Set Gradle's proxy properties in `gradle.properties`. See [Behind a company proxy](distributor.md#behind-a-company-proxy). |
| `PKIX path building failed` | The proxy or the server uses a company certificate: add it with `vendor.http.trustCerts`. |
| `401` or `403` | Set `vendor.authToken` with `-P` or the environment variable `VENDOR_AUTH_TOKEN`, never in a committed file. |
| `The vendor distribution ... has the SHA-256 ..., but vendor.sha256 expects ...` | The ZIP is damaged or another release. Check `vendor.version` and `vendor.url` in `vendorConfig`. |

## The build is slow

- The jar scans are cached by content in `build/vendor/scan-cache`, so only new or changed jars are read again. A CI build that starts from a clean checkout reads every jar; keep that folder between runs to avoid it. See [Build cache](distributor.md#build-cache).
- The answers of `vendor.identify` and the files of `verifyVendorAgainstMaven` are kept in `~/.gradle/caches/vendor-identify` and `~/.gradle/caches/vendor-maven`.
- `vendor.identify` searches the repository once per jar. The warning `Vendor identify: <n> jar(s) were recognised by a search` prints `vendor.rule.<n>` lines; add them to `vendor.properties` to skip the search.
- `./gradlew benchmark` in this repository shows what a large SDK costs on your machine. See [Developing the plugins](development.md#how-long-a-large-sdk-takes).

## Still stuck

Open an issue at <https://github.com/brain-lv/gradle-vendor-plugin/issues> and attach:

- the output of `./gradlew vendorConfig`, which hides secrets;
- the failing command with `--info`;
- the files in `build/vendor/logs/`.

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

## First run

### Java is missing

If the launcher cannot find `javac`, install a full JDK 17 or 21. Put its bin directory on PATH and point JAVA_HOME to the JDK root. Check `java -version` and `javac -version` in the same terminal before retrying.

### No cached version available

The first run downloads the wrapper, plugin dependencies and Apache Commons. Remove `--offline`, check the Gradle proxy settings and rerun `./gradlew sampleSimple` or `.\gradlew.bat sampleSimple` on Windows. Do not disable ZIP verification to fix dependency downloads.

## Missing pin

An unverified ZIP can contain substituted code. Get the distributor's trusted `vendor.sha256=` line or configure `vendor.signing.publicKey`. For an isolated test only, `vendor.verify=false` permits a missing pin. It does not allow HTTP.

## HTTP transport

HTTP exposes traffic. Switch `vendor.url` to HTTPS. For loopback tests use `vendor.allowHttp=true` with a trusted pin. Remove any conflicting `vendor.allowInsecureProtocol=false`. Never send credentials over HTTP.

## Wrong checksum

Stop and confirm the intended version with the distributor. A different hash could indicate tampering. Obtain the correct archive and a separately trusted `vendor.sha256=` line. Never copy a failed download's observed digest into policy.

## Unsafe entry

Reject a ZIP containing absolute paths, parent traversal, Windows drive names or backslashes. Use relative paths with forward slashes. The consumer extracts into a fresh directory, checks each path and creates new regular files only. Unix link payloads stay ordinary data. A later entry cannot write through them. Keep the reserved `.vendor-ready` marker out of the archive. Ask the distributor to review its inputs and rerun `./gradlew packageVendorDistribution`.

## Bad signature

Check that the ZIP and adjacent .sig came from the same release. Ask the owner to run `./gradlew packageVendorDistribution` with the approved private key. Confirm the trusted public key independently before any rotation.

## Version clash

Match the version in the application's dependencies to the vendor release, or remove the redundant declaration. Run `./gradlew verifyVendorClasspath` before testing runtime behaviour.

## Licence denied

Replace the offending JAR with an approved version and run `./gradlew resolveVendorModules`. Do not bypass an explicit deny rule by relabelling a third-party JAR.

## Patch failure

Review the named file and step in build/reports/vendor-patches. Update the diff or retire a change already included upstream. Run `./gradlew checkVendorPatches` before packaging.

## Integration test JDK

In this repository only, `-PintegrationJava=21` selects JDK 21 for the TestKit
matrix. The default is 17. For a missing toolchain, install the requested JDK
and JDK 17, then check `./gradlew javaToolchains`.

## Standalone recognizer cannot find a remote artifact

Use [the recognizer settings file](recognizer.md#optional-repository-searches).
The one-argument Java method and CLI command are offline by default. Local Maven
coordinates or matching rules skip the search. Use the search API base for a
compatible server. A download-only repository may return 404, leaving you
with a local estimate. An HTML login page causes an invalid search response.
Use the final HTTPS URL because the recognizer rejects redirects.

For HTTP 401 or 403, check search permissions, the environment variable named
by `vendor.identify.passwordEnv` and whether the service expects a username.
Use an Artifactory cache repository key visible to that account. For timeouts,
check JVM proxy and trust settings before increasing
`vendor.identify.timeoutSeconds`. To stop sending filenames, set
`vendor.identify.byName=false`. To stop all remote queries, set
`vendor.identify=off`.

## Vendor version conflict

If two bundles require different versions of the same group and artifact, put them on separate classpaths or in separate projects. Review the versions named in the error. To manage resolution yourself set `vendor.alignVersions=false` in the consumer's `vendor.properties`. For `Invalid vendor.alignVersions`, use `true` or `false`. [Alignment guide](consumer.md#automatic-bundle-version-alignment)

## SDK catalog missing or invalid

For `No bundles found`, check that `vendor.version` matches the selected distribution and the SDK contains category bundles. Remove `vendor.catalog` to disable the catalog.

For an invalid or duplicate name, choose an unused name such as `vendor.catalog=vendorLibs`. Start with a lowercase ASCII letter followed by one or more letters or digits. Avoid `vendor` and existing catalogs such as `libs`. Refresh Gradle and use IDE completion to see bundle and library aliases. See [SDK catalog setup](consumer.md#use-the-sdk-version-catalog).

## Maven verification

**Invalid rule** — put the licence last, for example `vendor.rule.1=^(acme-.*)-([0-9].*)[.]jar$ -> com.acme license=LicenseRef-Contract`. Use one identifier without spaces. Check `vendor.maven.excludeLicenses` if a library is unexpectedly skipped.

**Invalid vendor.maven.exclude** — use `vendor.maven.exclude=acme-*.jar,org.example:private-*`. Omit paths and versions from coordinate patterns. If identification skips too many JARs, narrow the artifact pattern. [See how unknown groups are handled](maven-verification.md#keep-vendor-jars-local).

* **differs** — a vendor rebuild or backport may be legitimate. Confirm the reference repository, obtain the change record and compare the changed entries before approving anything.
* **not verified** — confirm access, credentials and TLS trust, then run `./gradlew verifyVendorAgainstMaven` online. For a strict failure read `build/reports/vendor-maven-check/failure.html`.
* **Invalid modification approval** — supply every field in `vendor.verify.allow=group:artifact:version|vendorSHA256|reason|ticket|YYYY-MM-DD`. Use a real vendor hash and UTC expiry.
* Set `vendor.verify.mode=warn` to investigate. Use a clean HTTPS repository URL without credentials and set both `VENDOR_VERIFY_USERNAME` and `VENDOR_VERIFY_PASSWORD` for private mirrors. See [all verdicts](maven-verification.md).

## Upgrade checks in 5.0.0

- **Found as different files** — compare the two hashes and paths. Request corrected vendor files. Distinct filenames can use separate `vendor.rule.<n>` entries when embedded Maven coordinates do not already determine the identity.
- **Would downgrade** — inspect `./gradlew dependencyInsight --configuration runtimeClasspath --dependency commons-lang3`. To preserve normal resolution for this module set `vendor.alignment.exclude=org.apache.commons:commons-lang3`.
- **Supply extension JARs** — run `./gradlew checkVendorCompatibility --baseline=previous.zip -Pvendor.extensions=extensions` with compiled JARs in that directory.
- **Removed SDK references** — open `build/reports/vendor-compatibility/index.html`, update the affected extension and rebuild it. If a baseline JAR is missing, provide the complete earlier ZIP.

## Delivery diagnostics

- **Missing vendor.defaultsFile** — check the path relative to the settings directory. Remove nested defaults and secret keys from shared files.
- **No selected JAR matches** — run `./gradlew vendorReport`, check the category and exclusion patterns and retry `vendorExplain --jar=<moduleId>`.
- **Missing vendor.lock.json** — restore the tracked file or review the initial delivery before running `./gradlew writeVendorLock`.
- **Vendor lock differs** — run `./gradlew simulateVendorUpgrade --baseline=previous.zip` and review the delivery. Keep `checkVendorLock` in CI. Refresh the lock separately only after approval.
- **Doctor stops before printing** — Gradle must first finish setup and required checks. Fix the reported configuration, verification or strict policy failure. [See the diagnostic guide](everyday.md).

## Change one setting

Run these commands in a configured SDK or application build.

```sh
./gradlew vendorConfig --key=strict
./gradlew vendorConfig --key=vendor.strict -Pvendor.strict=true
```

The first command shows the selected input and its source. The second previews a one-build override. The plugin accepts either spelling of the key. An unset key uses the plugin's default or fallback. A key that was never read in this build produces a diagnostic. Run `./gradlew vendorConfig` to see the available settings.

For a personal setting, copy the property into `vendor.local.properties`. For a team default use `vendor.properties`. For example, `vendor.category.client=client/**` can replace that file-based category locally. Categories and numbered rules are read from files and settings. A typed setting in the distributor block takes priority over command-line properties. To make a typed setting overridable, move its default into `vendor.properties` and remove the typed assignment.

The command runs after Gradle settings evaluation. If SDK verification fails during setup, fix the verification error first. Never pass tokens or signing keys on the command line.
