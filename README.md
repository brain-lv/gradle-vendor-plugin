<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Vendor SDK documentation

This branch holds the Markdown, assets and measured data for 5.0.0. The plugin branch supplies the renderer. Edit the sources here, commit them and pin the full revision in the plugin's `gradle/version.properties`. Keep `version.properties` aligned with the release.

From the plugin checkout run `./gradlew docsPreview -PdocsDir=../gradle-vendor-plugin-docs` during editing. Then run `./gradlew docsCheck` without an override. Publish the documentation branch before the plugin branch. Only the pinned revision can go live.

Use one file per topic in `content/`. Keep links between guides relative. The build inserts the tables from `data/` at the timing markers. No HTML output belongs in Git.
