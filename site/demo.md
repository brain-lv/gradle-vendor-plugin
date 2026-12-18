<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Try the vendor SDK sample

From a [fresh checkout]($repo) with JDK 17 on PATH, run this command in the project root.

Windows PowerShell

```powershell
.\gradlew.bat sampleSimple
```

Linux or macOS

```sh
./gradlew sampleSimple
```

Expect `vendor.sha256=` followed by 64 hex digits and **Hello SDK**. Use the printed **Open report** link. The sample generates an SDK project inside its own build folder, then Gradle writes the report inside that project.

If [javac is missing]($repo/blob/main/docs/troubleshooting.md#java-is-missing), put a full JDK on PATH. If [no cached version is available]($repo/blob/main/docs/troubleshooting.md#no-cached-version-available), run online once without `--offline`.

## See the difference for an extension

[Try the accidental import test](why.html) to see a dependency fail at compile time and remain available at runtime.

## Choose the next exercise

[Simple preset]($repo/tree/main/samples/01-simple) · [Enterprise checks]($repo/tree/main/samples/02-enterprise) · [Upgrade exercise]($repo/tree/main/samples/03-patched)


![Vendor modules report showing the API, Commons IO and Commons Lang](report.png)
