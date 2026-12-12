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

data = json.loads(Path('benchmarks/results.json').read_text())
short = ['| SDK | Compile flat / filtered | Package clean / repeat (s) | Bundle clean / repeat (s) |',
         '|---|---|---|---|']
full = []
for size, row in data['runs'].items():
    values = row['seconds']
    def seconds(key):
        if len(values[key]) < 5:
            raise ValueError(f'Insufficient observations for {size} {key}')
        return f'{median(values[key]):.3f}'
    def pair(mode):
        return seconds(mode+' clean')+' / '+seconds(mode+' repeat')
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


update('site/comparison.md', full)
update('site/benchmarks.md', [', '.join(str(v) for v in data['machine'].values()),'',
                              Path('benchmarks/results.md').read_text()])
update('README.md', short)
