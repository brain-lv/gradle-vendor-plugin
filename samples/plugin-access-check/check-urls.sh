#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>

# Checks each file Gradle downloads for lv.brain.vendor-distributor, with curl, and says which one fails.
#
#   samples/plugin-access-check/check-urls.sh [version] [repository]
#   samples/plugin-access-check/check-urls.sh "" https://acme.jfrog.io/artifactory/gradle-plugins
#
# Credentials, when the repository needs them: REPO_USER and REPO_PASSWORD in the environment.
set -u
VERSION="${1:-}"
if [[ -z "$VERSION" ]]; then
  VERSION=$(sed -n 's/^pluginVersion=//p' "$(dirname "$0")/../../gradle/version.properties")
fi
if [[ ! "$VERSION" =~ ^[0-9]+[.][0-9]+[.][0-9]+([-.][A-Za-z0-9.-]+)?$ ]]; then
  echo "Pass a version or set pluginVersion in gradle/version.properties." >&2
  exit 2
fi
REPO="${2:-https://plugins.gradle.org/m2}"
REPO="${REPO%/}"
AUTH=()
if [ -n "${REPO_USER:-}" ]; then AUTH=(-u "$REPO_USER:${REPO_PASSWORD:-}"); fi

FILES=(
  "lv/brain/vendor-distributor/lv.brain.vendor-distributor.gradle.plugin/$VERSION/lv.brain.vendor-distributor.gradle.plugin-$VERSION.pom"
  "lv/brain/gradle-vendor-plugin/$VERSION/gradle-vendor-plugin-$VERSION.pom"
  "lv/brain/gradle-vendor-plugin/$VERSION/gradle-vendor-plugin-$VERSION.module"
  "lv/brain/gradle-vendor-plugin/$VERSION/gradle-vendor-plugin-$VERSION.jar"
)

failed=0
echo "Repository: $REPO"
for file in "${FILES[@]}"; do
  # -L follows the redirect of the Plugin Portal to plugins-artifacts.gradle.org; the hosts on the way are printed.
  result=$(curl -sS -L ${AUTH[@]+"${AUTH[@]}"} -o /dev/null -w '%{http_code} %{num_redirects} %{url_effective}' "$REPO/$file" 2>&1)
  code="${result%% *}"
  if [ "$code" = "200" ]; then
    echo "  OK    $file"
  else
    echo "  FAIL  $file -> $result"
    failed=1
  fi
done

if [ "$failed" = 0 ]; then
  echo "lv.brain.vendor-distributor $VERSION is accessible."
else
  echo "Not accessible. Behind JFrog: the remote must point to https://plugins.gradle.org/m2/, follow redirects, and reach"
  echo "plugins-artifacts.gradle.org; clear its cached 'not found' answers (Zap caches) after a new release."
fi
exit "$failed"
