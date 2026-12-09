# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>

"""Prints the release notes of a pull request body (PR_BODY): the "## Release notes" section of the template, or the
whole body when it has no such section, without HTML comments."""
import os
import re

body = re.sub(r"<!--.*?-->", "", os.environ.get("PR_BODY", ""), flags=re.S).replace("\r\n", "\n")
match = re.search(r"^##\s+Release notes\s*$(.*?)(?=^##\s|\Z)", body, flags=re.M | re.S | re.I)
print((match.group(1) if match else body).strip())
