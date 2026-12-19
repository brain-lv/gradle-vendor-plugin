#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>

set -eo pipefail
log=$(mktemp "${RUNNER_TEMP:?}/gradle-check.XXXXXX")
trap 'rm -f "$log"' EXIT
for delay in 30 90 0; do
  if ./gradlew "$@" 2>&1 | tee "$log"; then
    exit 0
  fi
  # Only retry a Maven Central download throttled during dependency resolution.
  if [[ "$delay" == 0 ]] || grep -Eq '(^> Task .*([Tt]est|spotless).* FAILED|tests completed, .*failed)' "$log" ||
     ! grep -Eq 'Could not resolve all (files|artifacts|dependencies) for configuration' "$log" ||
     ! grep -Fq "Could not GET 'https://repo.maven.apache.org/" "$log" ||
     ! grep -Fq 'Received status code 429' "$log"; then
    exit 1
  fi
  echo "::warning::Maven Central rate limited Gradle. Retrying in ${delay}s."
  sleep "$delay"
done
