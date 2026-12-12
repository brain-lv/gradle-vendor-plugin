# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Generate all public tables from the same five runs per workload."""
import json
from pathlib import Path
from statistics import median

positions = ('beginning', 'middle', 'end')
sizes = ('10', '100', '200')
modes = ('flat', 'manual', 'plugin')
tasks = ('package clean', 'package repeat', 'flat clean', 'flat repeat',
         'manual clean', 'manual repeat', 'plugin clean', 'plugin repeat', 'switch', 'download')


def update(path, lines):
    p = Path(path)
    start, end = '<!-- timings -->', '<!-- /timings -->'
    before, remainder = p.read_text().split(start)
    after = remainder.split(end)[1]
    p.write_text(before+start+'\n\n'+'\n'.join(lines)+'\n\n'+end+after)


def observations():
    data = json.loads(Path('benchmarks/results.json').read_text())
    downloads = json.loads(Path('benchmarks/download.json').read_text())
    values = {}
    for size in sizes:
        for position in positions:
            row = data['runs'][size][position]
            for mode in modes:
                expected = size if mode == 'flat' else str(int(size)//2)
                if row['counts'][mode] != f'{expected}/{size}':
                    raise ValueError(f'Unexpected classpath for {size} {position} {mode}')
            timings = {**row['seconds'], 'download': downloads[size][position]}
            for key in tasks:
                series = timings[key]
                if len(series) != 5 or not all(t > 0 for t in series):
                    raise ValueError(f'Invalid observations for {size} {position} {key}')
                values[size, position, key] = series
    return data['machine'], values


machine, samples = observations()


def seconds(size, key, position=None):
    if position:
        return median(samples[size, position, key])
    return median(t for p in positions for t in samples[size, p, key])


def table(labels, rows):
    def line(cells):
        return '| ' + ' | '.join(str(cell) for cell in cells) + ' |'
    return [line(labels), line(['---']*len(labels)), *(line(row) for row in rows), '']


def time_table(labels, keys):
    return table(['SDK', *labels], [[s, *(f'{seconds(s,k):.2f}' for k in keys)] for s in sizes])


def gap(size, key):
    difference = seconds(size, 'plugin '+key) - seconds(size, 'flat '+key)
    if abs(difference) < .005:
        return 'within 0.01 s of flat files'
    return f'{abs(difference):.2f} s {"slower" if difference > 0 else "faster"} than flat files'


def comparison(size):
    return [f'### {size} JARs', ''] + table(
        ['Measure','Flat files','Manual filter','Plugin bundle'],
        [['Compile JARs',size,int(size)//2,int(size)//2],
         ['Runtime JARs',size,size,size],
         ['Clean build (s)', *(f'{seconds(size,m+" clean"):.2f}' for m in modes)],
         ['Unchanged build (s)', *(f'{seconds(size,m+" repeat"):.2f}' for m in modes)],
         ['Add a version','Copy, untimed','Review list, untimed',
          f'{seconds(size,"package clean"):.2f} s to package, {seconds(size,"switch"):.2f} s to switch. Review untimed.'],
         ['Missing or duplicate classes','May surface at runtime','Check the list and test',
          'Delivery and consumer checks can warn before release']])


home = ['''> **200 JARs at runtime, 100 at compile time.** In the 200-JAR test, the application used half the SDK. Both a manual filter and the bundle kept the other half off the compiler’s classpath. With a bundle, each team can reuse the same reviewed boundary.''']
short = time_table(['Flat clean (s)','Bundle clean (s)','Flat repeat (s)','Bundle repeat (s)'],
                   ['flat clean','plugin clean','flat repeat','plugin repeat'])
detail = [
    f'> **200-JAR example.** The compiler saw 100 JARs instead of 200. All 200 stayed on the runtime classpath. The bundle was {gap("200","clean")} on a clean build and {gap("200","repeat")} on an unchanged build.',
    '', '## What a developer waits for', '',
    'Times are in seconds. Flat files include the whole SDK. The manual filter and plugin bundle expose the same number of compile libraries.', '',
    '### Clean build', '',
    *time_table(['Flat files','Manual filter','Plugin bundle'],[m+' clean' for m in modes]),
    '### Same build, no edits', '',
    *time_table(['Flat files','Manual filter','Plugin bundle'],[m+' repeat' for m in modes]),
    '## What the platform team pays per release', '',
    'Package once per release. Each application can then use that delivery. The download and switch columns include a consumer build. These are separate scenarios, so do not add them together.', '',
    *time_table(['Package','Package again','First download + build','Switch version + build'],
                ['package clean','package repeat','download','switch']),
    '## Does the position of the API matter?', '',
    'Each row represents five clean builds per approach. The application uses half of the SDK in each case. Differences can also reflect cache state, run order and other work on the host. A single set of results cannot establish that position caused a difference.', '',
    *table(['SDK','API position','Compile / runtime with bundle','Flat (s)','Manual (s)','Bundle (s)'],
           [[s,p.title(),f'{int(s)//2} / {s}',*(f'{seconds(s,m+" clean",p):.2f}' for m in modes)]
            for s in sizes for p in positions]),
    '## How much did times vary?', '',
    'The middle half of the 15 measurements for each approach falls in these ranges. Overlap is a reason to be cautious about small differences. The full raw data includes the slowest starts.', '',
]


def spread(s, key):
    series = sorted(t for p in positions for t in samples[s,p,key])
    return f'{series[3]:.2f}–{series[11]:.2f}'


detail += table(['SDK','Flat clean (s)','Bundle clean (s)','Flat repeat (s)','Bundle repeat (s)'],
                [[s, *(spread(s,k) for k in ['flat clean','plugin clean','flat repeat','plugin repeat'])] for s in sizes])
detail.append(f"**Test machine** · {machine['cpu']} · {machine['ram_bytes']/2**30:.1f} GiB RAM · {machine['os']} · {machine['java']} · Gradle {machine['gradle']}")
raw = ['# Median seconds by SDK and workload',''] + table(
    ['SDK','Operation','Beginning','Middle','End','All runs'],
    [[s,k,*(f'{seconds(s,k,p):.3f}' for p in (*positions,None))] for s in sizes for k in tasks])
Path('benchmarks/results.md').write_text('\n'.join(raw))
update('site/index.md', home)
update('site/benchmarks.md', detail)
update('site/comparison.md', [line for size in sizes for line in comparison(size)])
update('README.md', short)
update('docs/outreach.md', short)
