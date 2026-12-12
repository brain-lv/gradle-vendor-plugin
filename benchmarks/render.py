# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Regenerate marked sections from recorded measurements."""
import json
from pathlib import Path
from statistics import median

downloads = json.loads(Path('benchmarks/download.json').read_text())
data = json.loads(Path('benchmarks/results.json').read_text())
transfer = ['| SDK | First download and build (s) |','|---|---|']
short = ['| SDK | Compile flat / filtered | Package clean / repeat (s) | Bundle clean / repeat (s) |',
         '|---|---|---|---|']
full = []
raw = ['| SDK | Operation | Median seconds | Compile/runtime |','|---|---|---|---|']
for size, row in data['runs'].items():
    if len(downloads[size]) != 5:
        raise ValueError(f'Incomplete downloads for {size}')
    transfer.append(f'| {size} | {median(downloads[size]):.3f} |')
    values = row['seconds']
    def seconds(key):
        if len(values[key]) < 5:
            raise ValueError(f'Insufficient observations for {size} {key}')
        return f'{median(values[key]):.3f}'
    def pair(mode):
        return seconds(mode+' clean')+' / '+seconds(mode+' repeat')
    for key in values:
        count = row['counts'].get(key.split()[0], '—')
        raw.append(f'| {size} | {key} | {seconds(key)} | {count} |')
    modes = ['flat','manual','plugin']
    counts = [row['counts'][key].split('/') for key in modes]
    short.append(f"| {size} | {counts[0][0]} / {counts[2][0]} | {pair('package')} | {pair('plugin')} |")
    full.extend([f'### {size} JARs','',
                 '| Metric | Flat | Manual every build | Filtered bundle |','|---|---|---|---|',
                 '| Compile | '+' | '.join(x[0] for x in counts)+' |',
                 '| Runtime | '+' | '.join(x[1] for x in counts)+' |',
                 '| Clean seconds | '+' | '.join(seconds(m+' clean') for m in modes)+' |',
                 '| Unchanged seconds | '+' | '.join(seconds(m+' repeat') for m in modes)+' |',
                 '| Add release | Copy, untimed | Revise list, untimed | '+seconds('package clean')+' s packaging + '+seconds('switch')+' s switch, review untimed |',
                 '| Missing / duplicate | May surface at runtime | Check list by hand | Missing references and duplicate classes can warn |',''])


def update(path, lines):
    p = Path(path)
    start, end = '<!-- timings -->','<!-- /timings -->'
    before, remainder = p.read_text().split(start)
    after = remainder.split(end)[1]
    p.write_text(before+start+'\n\n'+'\n'.join(lines)+'\n\n'+end+after)


Path('benchmarks/results.md').write_text('\n'.join(raw)+'\n')
update('site/comparison.md', full)
hardware = data['machine']
update('site/benchmarks.md', [f"{hardware['cpu']}, {hardware['ram_bytes']/2**30:.1f} GiB RAM, {hardware['os']}, {hardware['java']}, Gradle {hardware['gradle']}",'',
                              Path('benchmarks/results.md').read_text(), *transfer])
update('README.md', short)
update('docs/outreach.md', short)
