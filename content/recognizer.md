<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Identify a JAR from Java or Kotlin

Run `./gradlew recognizerJar` from the checkout. Copy
`build/libs/artifact-recognizer.jar` into your project's `libs/` folder.
It runs on Java 17+ and defaults to offline recognition. The
distributor and this library use the same local recognition code.

## Command line

```sh
java -jar build/libs/artifact-recognizer.jar path/to/library.jar
```

The output is one line in `group:artifact:version` order. An empty field
means the value is unknown. A missing or unreadable archive fails the command.

## Java

In a Gradle project, add `implementation(files("libs/artifact-recognizer.jar"))`
to the dependencies block. A plain Java project can put the same file on
its compile and runtime classpaths.

```java
import java.io.File;
import java.io.IOException;
import lv.brain.artifact.ArtifactCoordinates;
import lv.brain.artifact.ArtifactRecognizer;

class Example {
    public static void main(String[] args) throws IOException {
        ArtifactCoordinates id = ArtifactRecognizer.identify(new File(args[0]));
        System.out.println(id.group());
        System.out.println(id.artifact());
        System.out.println(id.version());
    }
}
```

## Kotlin

```kotlin
import java.io.File
import lv.brain.artifact.ArtifactRecognizer

val id = ArtifactRecognizer.identify(File("libs/my-sdk-1.0.jar"))
println(id.artifact)
```

The group and version can be null. For example, a bare file named
`my-sdk-1.0.jar` yields `:my-sdk:1.0`. Use the overload below to set defaults
and optional [distributor rules](distributor.md). Pass the rule values in
priority order without property keys.

```java
var id = ArtifactRecognizer.identify(
    file, "local.vendor", "unspecified",
    java.util.List.of("(my-sdk)-(.+)\\.jar -> com.example")
);
```

## Optional repository searches

Copy [the example settings](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/samples/recognizer.properties) to a trusted UTF-8
`recognizer.properties` file. Choose **one** of the
following configurations. The default is `vendor.identify=off`.

### Maven Central

```properties
vendor.identify=central
```

This uses [Maven Central Search](https://search.maven.org). To use an internal
mirror of the same search API, also set `vendor.identify.url` to its HTTPS
base URL. It must serve `/solrsearch/select`. A Maven download URL alone
does not provide this search API.

### JFrog Artifactory

```properties
vendor.identify=artifactory
vendor.identify.url=https://company.example/artifactory
vendor.identify.repository=maven-remote-cache
vendor.identify.passwordEnv=ARTIFACTORY_TOKEN
```

Replace the example host and repository key with your own. The optional key
sets the `repos` search parameter. Without it, search covers accessible
repositories on the selected server. A repository URL such as
`vendor.identify=https://company.example/artifactory/libs-release` also
works. The path locates the server. Set `vendor.identify.repository`
explicitly to scope the search.

The server must expose the Artifactory checksum and artifact search APIs.
A proxy may only know artifacts already cached on that server. A miss never
triggers a second request to public Central.

Set `ARTIFACTORY_TOKEN` in the calling process's environment. With no
username, the value is sent as a Bearer token. Add
`vendor.identify.username` for Basic authentication. For public access,
omit both credential settings. Java callers can supply
`vendor.identify.password` directly in memory. Keep credentials out of
source control. Only load settings you trust because they select the
destination and can name an environment variable.

### Run with settings

```sh
java -jar build/libs/artifact-recognizer.jar --settings recognizer.properties library.jar
```

Reuse one recognizer for multiple files. A configuration is read once.

```java
var recognizer = ArtifactRecognizer.configured(new File("recognizer.properties"));
ArtifactCoordinates id = recognizer.identify(new File("library.jar"));
```

Or configure it in memory.

```java
var settings = new java.util.Properties();
settings.setProperty("vendor.identify", "central");
settings.setProperty("vendor.identify.byName", "false");
var recognizer = ArtifactRecognizer.configured(settings);
```

The standalone library accepts `vendor.jarGroup`, `vendor.version` and
numbered `vendor.rule.N` entries as local defaults and rules. Java
properties files require double backslashes for literal regex escapes.
Gradle settings discovery and the Gradle lookup cache remain plugin features.

### What leaves the machine?

Configured recognizers also accept `license=ID` on group rules and `vendor.maven.excludeLicenses=LicenseRef-*` to keep matching locally declared licences out of remote searches.

Set `vendor.maven.exclude=acme-*.jar,org.example:internal-*` in the recognizer properties to skip remote search by filename or local coordinates. [Unknown groups are matched conservatively](maven-verification.md#keep-vendor-jars-local). This applies to the configured recognizer. An application providing its own lookup callback controls that callback itself.

Embedded Maven coordinates and matching rules take precedence and skip
network access. Otherwise the recognizer sends a SHA-1 search query. It
never uploads the JAR. A checksum miss can send the file name to Artifactory
or the artifact and version to Central. Set `vendor.identify.byName=false`
to send only the checksum. Even a hash can reveal which library you use.
Search matches are identification hints, not integrity checks.

With no match, recognition continues with manifest and file-name hints.
An empty result or HTTP 404 counts as a miss. Authentication errors,
redirects and other HTTP failures raise `IOException`. The client uses
the JVM's proxy and trust settings and requires HTTPS except for local
tests on `127.0.0.1`. Set `vendor.identify.timeoutSeconds` from 1 to 300
to change the default 20-second timeout.

### Other repository APIs

Use a callback for a company index, a Nexus integration or a local cache.
It receives the SHA-1 and file name after embedded metadata and rules have
been checked. Return complete coordinates on a match or null for a miss.

```java
java.util.Map<String, ArtifactCoordinates> index = new java.util.HashMap<>();
var recognizer = ArtifactRecognizer.withLookup((sha1, fileName) -> index.get(sha1));
```

Run `./gradlew recognizerTest` to exercise the packaged JAR from a
[standalone Java client](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/src/recognizerTest/java/RecognizerCheck.java).
The same test runs during `check`. The library is MPL 2.0. The bundled
Kotlin runtime and Gson use Apache 2.0.

## Inspect recognition evidence

`ArtifactRecognizer.inspect(file)` and `configuredRecognizer.inspect(file)` expose coordinates, classifier, source and confidence. The offline [catalogue](https://github.com/brain-lv/gradle-vendor-plugin/blob/main/src/main/resources/lv/brain/artifact/catalogue.tsv) requires a filename pattern and matching class package. A filename alone cannot establish the group. A catalogue hit is an inference and does not grant permission to query a remote repository. Configure exclusions before enabling optional lookups. Keep embedded Maven coordinates or supply explicit rules for exceptions.

For filename-only identifiers the standalone API separates the suffixes `sources`, `tests` and `javadoc`. A qualifier such as `RC1` stays in the version. Distributor module names retain their existing classifier handling. Keep source and documentation archives out of runtime categories.
