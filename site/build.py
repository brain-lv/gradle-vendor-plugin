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
primary = dict(index='Home', why='Why use it?', demo='Demo', benchmarks='Benchmarks',
               comparison='Compare', guide='Guides')
secondary = dict(inventory='SBOM & licences', security='Security', migration='Migration',
                 managers='Plan a pilot', errors='Troubleshooting', support='Support')
pages = {**primary, **secondary}
if set(pages) != {p.stem for p in Path('site').glob('*.md')}:
    raise ValueError('Every page needs a navigation entry')


def menu(entries, current):
    return ''.join(f'<a href="{slug}.html"' + (' aria-current="page"' if slug == current else '')
                   + f'>{escape(label)}</a>' for slug, label in entries.items())


for asset in Path('site').glob('*.png'):
    shutil.copy(asset, out)
shutil.copy('site/site.css', out)
for slug, label in pages.items():
    source = Path(f'site/{slug}.md').read_text().replace('$repo', repo)
    title = escape(re.search(r'^# (.+)', source, re.M)[1])
    body = markdown.markdown(source, extensions=['tables','fenced_code'])
    intro = re.search(r'<p>(.+?)</p>', body, re.S)
    description = re.sub('<[^>]+>', '', intro[1]).replace('"', '&quot;')[:220]
    body = body.replace('<table>', '<div class="scroll" tabindex="0"><table>').replace('</table>', '</table></div>')
    html = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title} · Vendor SDK for Gradle</title>
<meta name="description" content="{description}">
<meta property="og:title" content="{title}">
<meta property="og:type" content="website">
<meta property="og:description" content="{description}">
<link rel="stylesheet" href="site.css"></head>
<body class="{slug}"><a class="skip" href="#content">Skip to content</a>
<header><div class="wrap"><span class="brand"><b aria-hidden="true">V</b> Vendor SDK for Gradle</span>
<nav aria-label="Main">{menu(primary, slug)}</nav></div></header>
<main class="wrap" id="content"><div class="eyebrow">{'Gradle plugins for Java teams' if slug=='index' else escape(label)}</div>
{body}</main>
<footer><div class="wrap"><strong>More guides</strong><nav aria-label="More">{menu(secondary, slug)}</nav>
<a href="{repo}">GitHub repository ↗</a></div></footer></body></html>"""
    (out / f'{slug}.html').write_text(html)

for slug in pages:
    html = (out/f'{slug}.html').read_text()
    for link in re.findall(r'(?:href|src)="([^"]+)"', html):
        if link.startswith('#') and f'id="{link[1:]}"' in html:
            continue
        if link.startswith(repo+'/blob/main/') or link.startswith(repo+'/tree/main/'):
            target = Path(link.split('/main/',1)[1])
        elif link.startswith('https://'):
            continue
        else:
            target = out/link
            if target.suffix == '.html' and target.stem not in pages:
                raise ValueError(f'{slug}: unknown page {link}')
        if not target.exists():
            raise SystemExit(f'{slug}: broken link {link}')
for doc in [Path('README.md'), *Path('docs').glob('*.md'), *Path('samples').glob('*/README.md')]:
    for link in re.findall(r'\]\(([^ )]+)\)', doc.read_text()):
        if ':' not in link and not (doc.parent/link.split('#')[0]).exists():
            raise SystemExit(f'{doc}: broken link {link}')
print(f'Checked {len(pages)} pages and local Markdown paths')
