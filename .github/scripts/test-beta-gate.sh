# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
# Synthetic GitHub API responses only.
set -eu
export GITHUB_ACTOR=edgars-grinvalds GITHUB_TRIGGERING_ACTOR=edgars-grinvalds GITHUB_ACTOR_ID=729174
export GITHUB_REPOSITORY=brain-lv/gradle-vendor-plugin GITHUB_REF=refs/heads/main
export PR=12 CI_RUN=77 EXPECTED_SHA=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa GITHUB_OUTPUT=/dev/stdout
export request='{"state":"open","draft":false,"user":{"id":729174},"base":{"ref":"main"},"head":{"repo":{"full_name":"brain-lv/gradle-vendor-plugin"},"sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"},"labels":[]}'
export runs='{"workflow_runs":[{"id":77,"head_sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","head_repository":{"full_name":"brain-lv/gradle-vendor-plugin"},"pull_requests":[{"number":12}],"actor":{"id":729174},"triggering_actor":{"id":729174},"conclusion":"success"}]}'
gh() {
    case "$2" in
        */pulls/12) echo "$request" ;;
        */actions/workflows/ci.yml/*) echo "$runs" ;;
        *) exit 1 ;;
    esac
}
export -f gh
gate=.github/scripts/beta-gate.sh
[[ $(bash "$gate") == "sha=$EXPECTED_SHA" ]]
[[ $(CI_RUN='' EXPECTED_SHA='' bash "$gate") == "sha=$EXPECTED_SHA" ]]
deny() {
    if env "$@" bash "$gate" >/dev/null 2>&1; then echo "Unexpected authorization $*"; exit 1; fi
}
deny GITHUB_ACTOR_ID=1
deny GITHUB_TRIGGERING_ACTOR=another
deny GITHUB_REPOSITORY=fork/repo
deny GITHUB_REF=refs/heads/other
deny CI_RUN=78
deny EXPECTED_SHA=stale
for change in '.user.id=1' '.draft=true' '.state="closed"' '.labels=[{"name":"no-beta"}]' '.head.repo.full_name="fork/repo"'; do
    deny "request=$(jq -c "$change" <<< "$request")"
done
for change in '.actor.id=1' '.triggering_actor.id=1' '.conclusion="failure"' '.pull_requests=[]'; do
    deny "runs=$(jq -c ".workflow_runs[0] |= ($change)" <<< "$runs")"
done
echo "Beta gate checks passed"
