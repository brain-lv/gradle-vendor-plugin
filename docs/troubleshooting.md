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

## Migration for the next major version

**Unverified ZIP** means a download could inject code. Copy the distributor's
`vendor.sha256=…` line through a trusted channel, or set
`vendor.signing.publicKey` to the trusted Ed25519 public key. Publish the
adjacent .sig when signing with `vendor.signing.key`. A configured pin or
signature must pass before extraction, including with a local ZIP.

**Unsafe ZIP transport** means switch to HTTPS. For an isolated test server
only, `vendor.verify=false` permits HTTP and missing pins with a warning.
Remove `vendor.allowInsecureProtocol=false` for that HTTP test. Setting
allowInsecureProtocol alone no longer suffices. Never send credentials over HTTP.
Verification defaults to true. Use `vendor.<name>.verify` for named deliveries.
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

[Simple](../samples/01-simple/vendor.properties) bundles one folder.
[Enterprise](../samples/02-enterprise/vendor.properties) adds two categories,
strict checks, licence policy and API filtering. [Patched](../samples/03-patched/vendor.properties)
applies numbered fixes. These are editable property sets. Copy the file,
change paths and groups, and run `python3 samples/run.py 01` (or 02, 03)
from the root to print the sample settings and build. For an already applied
patch, review build/reports/vendor-patches and retire the redundant step.
