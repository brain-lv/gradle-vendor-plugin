<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

<!--
The title and the "Release notes" section become the GitHub release when this pull request changes the version in
gradle/version.properties. Write them for the people who use the plugins. Without a version change nothing is released.
-->

## Release notes

<!-- Describe the user-visible change and who it affects.
Migration and rollback — include old and new settings and a working example.
Tests — list Gradle, JVM and OS coverage and any unverified combinations.
Benchmark impact — link raw observations, median and IQR, or explain why no timing changed.
Remove these prompts before publishing. -->

## Checks

- [ ] `./gradlew check` passes
- [ ] Docs updated (README, docs/, reference.md for new keys, tasks or messages)
- [ ] Version in gradle/version.properties changed, if this is a release

<!-- Release editor: include once when appropriate.
If this release saved you time, consider [supporting maintenance](https://github.com/brain-lv/gradle-vendor-plugin#support-this-project).
-->

Preview the Pages artifact locally. Page links are relative. Repository links
follow main. Review new files in the PR until they merge. The build checks
paths and headings against the checkout. Social cards and sitemap point at the production URL.
