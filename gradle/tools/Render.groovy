/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import groovy.json.JsonSlurper
import java.math.RoundingMode

def sizes = ['10','100','200']
def positions = ['beginning','middle','end']
def modes = ['flat','manual','plugin']
def operations = ['package clean','package repeat','flat clean','flat repeat','manual clean','manual repeat',
                  'plugin clean','plugin repeat','switch','download','flat edit','manual edit','plugin edit','published clean']
def data = new JsonSlurper().parse(new File('benchmarks/results.json'))
def downloads = new JsonSlurper().parse(new File('benchmarks/download.json'))
def samples = [:]
sizes.each { size ->
    positions.each { pos ->
        def row = data.runs[size][pos]
        (modes + 'published').each { mode ->
            assert row.counts[mode] == "${mode == 'flat' ? size : size.toInteger().intdiv(2)}/$size"
        }
        operations.each { key ->
            def values = key == 'download' ? downloads[size][pos] : row.seconds[key]
            assert values.size() == 5 && values.every { it > 0 } : "Invalid observations for $size $pos $key"
            samples[[size,pos,key]] = values
        }
    }
}

// Inclusive quartiles. Preserve binary floating-point rounding of the archived measurements.
def quartiles = { values ->
    assert values.size() in [5,15] && values.every { it >= 0 }
    def sorted = values*.doubleValue().sort()
    [1,2,3].collect { q ->
        int index = (sorted.size()-1)*q
        int i = index.intdiv(4)
        int r = index % 4
        r ? (sorted[i]*(4-r) + sorted[i+1]*r) / 4d : sorted[i]
    }
}
def summary = { values ->
    def (lo, mid, hi) = quartiles(values).collect { new BigDecimal(it.doubleValue()).setScale(2, RoundingMode.HALF_EVEN) }
    "$mid [$lo–$hi]"
}
def pooled = { size, key -> positions.collectMany { samples[[size,it,key]] } }
def timing = { size, key, pos = null -> summary(pos ? samples[[size,pos,key]] : pooled(size,key)) }
def overlaps = sizes.every { size ->
    def (flat, plugin) = ['flat repeat','plugin repeat'].collect { quartiles(pooled(size,it)) }
    flat[0] <= plugin[2] && plugin[0] <= flat[2]
}
def repeat = overlaps ? 'On unchanged builds the middle halves of the two timing distributions overlap at every size.' :
    'Check the unchanged build ranges before budgeting CI time.'
def table = { headers, rows ->
    ([headers, ['---'] * headers.size()] + rows).collect { '| ' + it.join(' | ') + ' |' } + ['']
}
def bySize = { labels, keys ->
    table(['SDK'] + labels, sizes.collect { s -> [s] + keys.collect { timing(s,it) } })
}
def machine = data.machine
def memory = String.format(Locale.ROOT, '%.1f', machine.ram_bytes.doubleValue() / 1073741824d)
assert data.checkoutPluginVersion : 'Missing checkout version. Run benchmarkFull.'
def stack = "Plugin ${data.checkoutPluginVersion} (checkout) · $machine.cpu · $memory GiB · $machine.os · $machine.java · Gradle $machine.gradle"
def legend = 'Times show the median [Q1–Q3] in seconds unless labelled otherwise. The brackets span the middle half of observations (IQR).'
def intro = [legend,'',stack,'']
def shortTable = table(['SDK','Compile flat → bundle','Flat clean','Bundle clean','Flat repeat','Bundle repeat'],
    sizes.collect { s -> [s, "$s → ${s.toInteger().intdiv(2)}"] +
        ['flat clean','plugin clean','flat repeat','plugin repeat'].collect { timing(s,it) } })
shortTable += intro + ["Bundle times use the checkout. Clean builds include verification, unpacking and repository setup. $repeat The benefit is a reviewed compile boundary shared across projects."]

def comparison = intro + []
sizes.each { s ->
    def half = s.toInteger().intdiv(2)
    def rows = [['Compile JARs', s, half, half], ['Runtime JARs', s, s, s]]
    [clean:'Clean (s)', repeat:'Unchanged (s)', edit:'One edit (s)'].each { key, label ->
        rows << [label] + modes.collect { timing(s, it + ' ' + key) }
    }
    rows << ['Add a version','Copy, untimed','Review list, untimed',
             "${timing(s,'package clean')} s to package, ${timing(s,'switch')} s to switch. Review untimed."]
    rows << ['Missing or duplicate classes','May surface at runtime','Check the list and test',
             'Delivery and consumer checks can warn before release']
    comparison += ["### $s JARs",''] + table(['Measure','Flat files','Manual filter','Plugin bundle'], rows)
}

def profile = { s, key ->
    def series = data.runs[s].middle.profile_ms[key]
    assert series.size() == 5
    summary(series)
}
def phases = [load:'Settings and plugin loading', verification:'SHA-256 verification', unpack:'Unpack and staging',
              resolution:'Resolve classpaths', compile:'Java compile task actions', other:'Other work', total:'End to end']
def detail = intro + ['## The decision for a 200-JAR delivery','',
    "**Fresh worker.** Flat files took ${timing('200','flat clean')} s. The checkout took ${timing('200','plugin clean')} s and the published consumer took ${timing('200','published clean')} s. Budget for setup when a worker starts empty.", '',
    "**After a code change.** Flat files took ${timing('200','flat edit')} s and the checkout took ${timing('200','plugin edit')} s. $repeat", '',
    '**What changes for an extension author?** The compiler sees 100 libraries. All 200 still ship at runtime. A manual list achieves the same split. A bundle lets the SDK owner review the list once and share it with each application.', '',
    '## What a developer waits for','']
[clean:'Clean build', repeat:'Same build, no edits', edit:'Edit one Java source file'].each { key, label ->
    detail += ["### $label",''] + bySize(['Flat files','Manual filter','Plugin bundle'], modes.collect { it + ' ' + key })
}
detail += ['## Checkout and published consumer comparison', '']
detail += bySize(["Checkout ${data.checkoutPluginVersion} clean","Portal ${data.publishedPluginVersion} clean"],['plugin clean','published clean'])
detail += ['Both consumers use the same pinned local ZIP. The published plugin is downloaded before the timed trials. The version and loading method both change. This comparison cannot isolate the cost of the included build or predict the speed of a published 5.0.0 consumer.', '',
    '## Inside a clean bundle build', '',
    'Separate diagnostic trials, in **milliseconds**. Each size uses five fresh middle-workload builds with configuration caching disabled. The init script resolves both classpaths explicitly before compilation. These builds include diagnostic logging and are separate from the main comparison.', '']
detail += table(['Phase (ms)'] + sizes.collect { it + ' JARs' }, phases.collect { key, label ->
    [label] + sizes.collect { profile(it,key) }
})
detail += ["For the largest delivery, unpacking took ${profile('200','unpack')} ms and checking the checksum took ${profile('200','verification')} ms. Removing verification would leave the cost of unpacking, loading Gradle and resolving the repository. Keep the pin and reuse the extracted delivery between builds.", '',
    'Settings includes plugin resolution, application and repository setup, excluding the two ZIP intervals. Other work includes wrapper startup, project configuration, classpath checks and task overhead. Each row is summarised independently, so the rows need not add up to the total.', '',
    '## Release preparation and first use', '',
    'The last two columns include a consumer build. These are separate scenarios. Do not add them together.', '']
detail += bySize(['Package','Package again','First download + build','Switch version + build'],
                 ['package clean','package repeat','download','switch'])
detail += ['## Does API position matter?', '',
    'Five clean builds per cell. Run order, cache state and background work can also affect the times.', '']
detail += table(['SDK','Position','Compile / runtime','Flat','Manual','Bundle'], sizes.collectMany { s ->
    positions.collect { p -> [s,p.capitalize(),"${s.toInteger().intdiv(2)} / $s"] + modes.collect { timing(s,it+' clean',p) } }
})
def scale = new JsonSlurper().parse(new File('benchmarks/scale.json'))
assert scale.trials == 5
def workloadNames = [clean:'Clean project', repeat:'Unchanged', edit:'One Java edit',
                     'sync-classpaths':'IDE classpaths only', 'runtime-api':'Runtime library API change',
                     implementation:'Compile library body change']
def large = ['flatLarge':'Flat', 'binaryLarge':'Local binary']
if (scale.baseline) large.previousLarge = "Earlier binary (${scale.baseline})"
def observed = { mode, workload ->
    def runs = scale.rows.findAll { it.mode == mode && it.workload == workload }
    assert runs.size() == scale.trials && runs.every { it.seconds > 0 && it.compileTasks in 0..20 }
    runs
}
def time = { mode, workload -> summary(observed(mode,workload)*.seconds) }
def scaleSection = ['## Packaged plugin and multi-project builds','',
    "Plugin ${scale.checkoutPluginVersion} · ${scale.machine.cpu} · ${scale.machine.os} · JDK ${scale.machine.java} · Gradle ${scale.machine.gradle}", '',
    'Separate experiment, five trials per cell. Seconds are median [Q1–Q3]. Each application uses 100 of 200 JARs. The local binary is the shaded plugin JAR resolved from a private file repository. No Portal download is timed.', '',
    '### One project with a fresh extraction','']
scaleSection += table(['Flat','Checkout','Local binary'], [['flat','plugin','binary'].collect { time(it,'clean') }])
scaleSection += ['### Twenty parallel subprojects with an already extracted SDK','',
    'Each subproject has 50 Java classes. All use the same SDK. The build cache is disabled. A repeat must reuse configuration and run zero Java compile tasks. An edit must run exactly one. The IDE row resolves both classpaths with the IDE sync flag and compilation excluded. It omits editor startup, indexing and model import.', '']
scaleSection += table(['Operation'] + large.values().toList(), workloadNames.collect { key, label ->
    [label] + large.keySet().collect { time(it,key) }
})
scaleSection += ["Another workspace reusing the SDK took ${time('sharedLarge','clean')} seconds for a clean project build. This measures a second workspace with warm caches. It does not isolate time saved by sharing.", '',
    '### Did a dependency change trigger compilation?', '',
    'Java compile tasks executed per trial, out of 20. First we add a public method to an unused runtime library. Then we change a method body in a compile library. Flat files change in place. Bundle builds switch pinned SDK releases with those same changes. All three releases are pre-extracted. Switching also changes the consumer settings and can invalidate configuration.', '']
scaleSection += table(['Change'] + large.values().toList(), ['runtime-api','implementation'].collect { key ->
    [workloadNames[key]] + large.keySet().collect { observed(it,key)*.compileTasks.join(', ') }
})
detail += scaleSection
def notice = new File('README.md').text.replace('\r\n','\n').takeBefore('-->') + '-->'
assert notice.contains('Copyright (c) 2026 Edgars Grinvalds')
def raw = [notice, '', '# Build timings',''] + intro + table(['SDK','Operation','Beginning','Middle','End','All runs'],
    sizes.collectMany { s -> operations.collect { key -> [s,key] + (positions + [null]).collect { timing(s,key,it) } } })
def home = ['> **200 JARs at runtime, 100 at compile time.** The application uses half of this SDK. A manual filter and a bundle both keep the other half off the compile classpath. With a bundle, teams share the same reviewed boundary.']
raw += scaleSection
def outputs = ['benchmarks/results.md':raw.join('\n')]
['site/index.md':home, 'site/benchmarks.md':detail, 'site/comparison.md':comparison,
 'README.md':shortTable, 'docs/outreach.md':shortTable].each { path, lines ->
    def original = new File(path).text.replace('\r\n','\n')
    def start = '<!-- timings -->'
    def end = '<!-- /timings -->'
    assert original.count(start) == 1 && original.count(end) == 1
    outputs[path] = original.take(original.indexOf(start) + start.size()) + '\n\n' + lines.join('\n') + '\n\n' + original.substring(original.indexOf(end))
}
outputs.each { path, text ->
    def file = new File(path)
    if (args[0] == 'benchmarkCheck') {
        if (file.text.replace('\r\n','\n') != text) throw new IllegalStateException("Stale $path. Run ./gradlew benchmarkRender.")
    } else file.text = text
}
println "Validated ${outputs.size()} benchmark documents."
