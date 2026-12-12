# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
from pathlib import Path
import re
import sys
import shutil
from html import escape

sys.path.insert(0, 'build/site-lib')
import markdown

out = Path('build/pages')
out.mkdir(parents=True, exist_ok=True)
repo = 'https://github.com/brain-lv/gradle-vendor-plugin'
pages = sorted(Path('site').glob('*.md'))
nav = ' '.join(f'<a href="{p.stem}.html">{p.stem.title()}</a>' for p in pages).replace(">Index<", ">Home<")
for asset in Path('site').glob('*.png'):
    shutil.copy(asset, out)
for page in pages:
    source = page.read_text().replace('$repo', repo)
    title = escape(re.search(r'^# (.+)', source, re.M)[1])
    body = markdown.markdown(source, extensions=['tables','fenced_code'])
    html = f"""<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title} · Vendor SDK</title><meta property="og:title" content="{title}">
<meta property="og:type" content="website">
<meta property="og:description" content="Package local JARs with their transitive dependencies for Gradle.">
<style>body{{margin:auto;max-width:60rem;padding:4vw;font:18px/1.6 system-ui;color:#172944}}
nav{{display:flex;flex-wrap:wrap;gap:1em;border-bottom:3px solid #009982;padding-bottom:1em}}
a{{color:#00685e}}h1{{line-height:1.12;font-size:clamp(2rem,5vw,3rem)}}
pre,table{{display:block;overflow:auto}}pre{{background:#132740;color:#dbfff5;padding:1em}}
td,th{{padding:.5em;text-align:left;border-bottom:1px solid #bbc}}img{{max-width:100%}}
p,li{{overflow-wrap:anywhere}}</style><nav>{nav}</nav><main>{body}</main></html>"""
    (out / (page.stem+'.html')).write_text(html)
for page in pages:
    for link in re.findall(r'(?:href|src)="([^"]+)"', (out/(page.stem+'.html')).read_text()):
        if link.startswith(repo+'/blob/main/') or link.startswith(repo+'/tree/main/'):
            target = Path(link.split('/main/',1)[1])
        elif link.startswith('https://'):
            continue
        else:
            target = out/link
        if not target.exists():
            raise SystemExit(f'{page}: broken link {link}')
for doc in [Path('README.md'), *Path('docs').glob('*.md'), *Path('samples').glob('*/README.md')]:
    for link in re.findall(r'\]\(([^ )]+)\)', doc.read_text()):
        if ':' not in link and not (doc.parent/link.split('#')[0]).exists():
            raise SystemExit(f'{doc}: broken link {link}')
print(f'Checked {len(pages)} pages and local Markdown paths')
