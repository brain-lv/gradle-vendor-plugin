/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

def body = (System.getenv('PR_BODY') ?: '').replace('\r\n', '\n').replaceAll(/(?s)<!--.*?-->/, '')
def section = body =~ /(?ims)^##[ \t]+Release notes[ \t]*$(.*?)(?=^##\s|\z)/
def notes = (section.find() ? section.group(1) : body).trim()
def output = new File('build/release-notes.md')
output.parentFile.mkdirs()
output.text = notes ? notes + '\n' : ''
