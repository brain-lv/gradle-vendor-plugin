<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Dependabot can finally see inside your vendor SDK

A folder of local files gives GitHub no reliable Maven versions to match against advisories. Give reviewers a dependency graph before they approve the next delivery.

## Choose where to submit

| Where | What to do | What to confirm |
|---|---|---|
| Application | [Run Gradle dependency submission]($repo/blob/main/docs/dependabot.md#application-repository) on trusted main pushes and weekly with contents write permission | Find the SDK's runtime components in Insights → Dependency graph |
| Distributor | [Convert the CycloneDX inventory and submit a snapshot]($repo/blob/main/docs/dependabot.md#packaging-repository) before promotion | Check Security → Dependabot alerts and review the delivery before shipping |

[Sample 01 evidence]($repo/blob/main/docs/dependabot.md#local-evidence) shows Commons IO and Lang in Gradle's resolved graph and a local SDK snapshot. Confirm the hosted upload in your own repository. For dependency review on upgrade PRs supply both base and head snapshots.

## Know what an alert means

Only known advisories matching real coordinates can surface. Shaded, renamed and unidentified components may escape detection. Check any vendor rebuild with the supplier. [Request a fixed SDK first]($repo/blob/main/docs/dependabot.md#respond-to-an-alert), then consider a tested patch or documented override. Record an expiry for accepted risk.

[Dependabot cannot edit an undeclared transitive JAR](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories). A version PR needs a supported declaration and reachable Maven metadata. Signing lets a stable key verify the next ZIP. A checksum pin needs a separate trusted update. [Compare update options]($repo/blob/main/docs/dependabot.md#updating-the-bundle).
