# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
# Run with bash from the trusted main checkout, before running candidate code.
set -euo pipefail
[[ $GITHUB_REPOSITORY == brain-lv/gradle-vendor-plugin && $GITHUB_ACTOR_ID == 729174 &&
   $GITHUB_ACTOR == edgars-grinvalds && $GITHUB_TRIGGERING_ACTOR == edgars-grinvalds &&
   $GITHUB_REF == refs/heads/main && $PR =~ ^[1-9][0-9]*$ ]] || exit 1

api="repos/$GITHUB_REPOSITORY"
pr=$(gh api "$api/pulls/$PR")
if ! jq -e --arg repo "$GITHUB_REPOSITORY" --arg sha "$EXPECTED_SHA" '
    .state == "open" and .draft == false and .user.id == 729174 and
    .base.ref == "main" and .head.repo.full_name == $repo and
    (.head.sha == $sha or $sha == "") and
    ([.labels[].name | ascii_downcase] | index("no-beta") == null)
' <<< "$pr" >/dev/null; then
    echo "PR must be current, open, ready, owned by Edgars and in this repository without no-beta." >&2
    if [[ -n $CI_RUN && ${ALLOW_SKIP:-} == yes ]]; then exit 0; fi
    exit 1
fi
sha=$(jq -r '.head.sha' <<< "$pr")
[[ $sha =~ ^[a-f0-9]{40}$ ]]
runs=$(gh api "$api/actions/workflows/ci.yml/runs?event=pull_request&head_sha=$sha&per_page=100")
jq -e --arg repo "$GITHUB_REPOSITORY" --arg sha "$sha" --argjson pr "$PR" --arg run "$CI_RUN" '
    [.workflow_runs[] | select(.head_sha == $sha and .head_repository.full_name == $repo and
        any(.pull_requests[]; .number == $pr))] | max_by(.id) |
    .conclusion == "success" and .actor.id == 729174 and .triggering_actor.id == 729174 and
    ($run == "" or (.id | tostring) == $run)
' <<< "$runs" >/dev/null || {
    echo "Latest PR CI must pass on this commit under the owner account." >&2
    exit 1
}
echo "sha=$sha" >> "$GITHUB_OUTPUT"
