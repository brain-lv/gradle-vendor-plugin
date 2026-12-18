<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Is a shared SDK worth maintaining?

The strongest reason to try this plugin is repeated work. If every team reviews the same vendor files, the cost grows each time another application adopts the SDK. A shared distributor gives those teams one release to inspect and a record of what changed.

## Run a pilot on one real upgrade

Choose a release you have already shipped. Ask an extension owner and the release engineer to repeat the review using the plugin. Compare their findings against the accepted release.

| Record | Current process | With a shared delivery |
|---|---|---|
| Preparation | Minutes spent sorting JARs for each application | Minutes to maintain the distributor and review the report |
| Extension impact | Time spent finding callers of a removed API | Time to compare the release diff with each extension report |
| Licence review | Time spent collecting declarations | Time to review the [software inventory](inventory.html) and resolve exceptions |
| Delivery | Time spent copying and checking files | Time to publish the ZIP, update pins and restore CI caches |
| Follow-up | Questions and defects found after approval | Findings confirmed before and after approval |

Count work done once separately from work repeated per application. Record the time to test the application in both cases. Add the cost of CI, storage and maintenance, including the first setup.

## Agree on a pass before you start

- Have an extension import an internal helper. Its build should reject the import. The supported API should still compile and run with that helper available at runtime.
- Change a delivery without changing its trusted checksum. CI should stop before extraction. Restore the approved version and rebuild from the saved pin.
- Give the [CycloneDX inventory](https://cyclonedx.org/capabilities/sbom/) to the licence reviewer. Assign an owner to every unknown or denied licence. The inventory records evidence. Reviewers still decide whether the team can ship.
- Set a time budget for a fresh CI worker and an ordinary code edit. Compare both against the current setup. Count time spent repairing manual filters in every extension.

Proceed only if the release engineer can reproduce the delivery, the extension tests pass, policy exceptions are resolved and the team accepts the measured costs.

## Decide with your own figures

**Net staff hours saved per release** = previous total staff hours − shared preparation hours − all application update hours.

Multiply by your own hourly cost and subtract any extra infrastructure costs. Track confirmed defects separately. A warning that nobody investigated is weak evidence of a prevented incident.

If a pilot saves time, the result gives you a basis for deciding what ongoing maintenance is worth. If the only goal is a faster local build, read the [benchmark results](benchmarks.html) before adopting.

[Start the pilot](migration.html) · [Support maintenance](support.html)
