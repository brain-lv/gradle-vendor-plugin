# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
[.components[] | select(.purl? | strings | startswith("pkg:maven/"))] as $libs |
if ($libs | length) == 0 then error("No Maven package URLs in SBOM") else
(.dependencies | map({key:.ref,value:.dependsOn}) | from_entries) as $edges |
($libs | map(."bom-ref")) as $ids |
{version:0, sha:env.GITHUB_SHA, ref:env.GITHUB_REF, scanned:(now|todateiso8601),
 job:{correlator:"vendor-sdk", id:env.GITHUB_RUN_ID},
 detector:{name:"vendor-cyclonedx", version:"1", url:"https://github.com/brain-lv/gradle-vendor-plugin"},
 manifests:{"vendor-sbom.cdx.json":{name:"vendor-sbom.cdx.json",
 resolved:($libs | map(."bom-ref" as $id | {key:$id,value:{package_url:.purl,
 relationship:"direct", scope:"runtime",
 dependencies:[$edges[$id][]? | select(. as $dep | $ids | index($dep))]}}) | from_entries)}}}
end
