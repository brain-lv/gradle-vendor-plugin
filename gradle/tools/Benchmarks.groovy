/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import static Fixture.*
import com.sun.net.httpserver.HttpServer
import groovy.json.JsonOutput
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

// Keep the comparison reproducible even while the checkout targets an unpublished version.
@groovy.transform.Field final String portalVersion = new groovy.json.JsonSlurper().parse(new File(root, 'benchmarks/results.json')).publishedPluginVersion
def smoke = args[0] == 'benchmarkSmoke'
def trials = smoke ? 1 : 5
def dest = new File(root, smoke ? 'build/smoke' : 'benchmarks')
def sizes = smoke ? [10] : [10, 100, 200]
def positions = smoke ? ['middle'] : ['beginning', 'middle', 'end']
def folderFor = { n, position -> new File(root, "build/${smoke ? 'half-smoke' : 'half'}/$n/$position") }

def machine() {
    def cpu = System.getenv('PROCESSOR_IDENTIFIER') ?: System.getProperty('os.arch')
    def mem = java.lang.management.ManagementFactory.operatingSystemMXBean.totalMemorySize
    if (System.getProperty('os.name').startsWith('Mac')) {
        cpu = ['sysctl','-n','machdep.cpu.brand_string'].execute().text.trim()
        mem = ['sysctl','-n','hw.memsize'].execute().text.trim().toLong()
    } else if (new File('/proc/cpuinfo').exists()) {
        cpu = new File('/proc/cpuinfo').readLines().find { it.startsWith('model name') }?.split(':', 2)?.last()?.trim() ?: cpu
    }
    def wrapper = new File(root, 'gradle/wrapper/gradle-wrapper.properties').text
    [cpu:cpu, ram_bytes:mem, os:['os.name','os.version','os.arch'].collect { System.getProperty(it) }.join(' '),
     java:System.getProperty('java.runtime.version'), gradle:(wrapper =~ /gradle-([\d.]+)-bin/)[0][1]]
}

def fixture(File folder, int size, String position) {
    int start = [beginning:0, middle:size.intdiv(4), end:size.intdiv(2)][position]
    def used = start..<(start + size.intdiv(2))
    def pkg = { i -> i in used ? 'client' : 'lib' }
    def module = { i -> String.format(Locale.ROOT, 'm%03d', i) }
    def sdk = new File(folder, 'sdk')
    project(sdk, 'distributor', 'vendor-sdk')
    def libs = new File(sdk, 'vendor')
    def classes = new File(folder, 'classes')
    def sources = (0..<size).collect { i ->
        def call = i ? "${pkg(i-1)}.C${i-1}.get()" : '1'
        write(folder, "C${i}.java", header + "package ${pkg(i)}; public class C$i { public static int get() {return $call;} }")
    }
    [3,6].each { i -> sources << write(folder, "D${i}.java", header + "package extra; public class D$i {}") }
    compile(classes, sources)
    def rng = new Random(42)
    size.times { i ->
        def dep = i ? "<dependencies><dependency><groupId>demo</groupId><artifactId>${module(i-1)}</artifactId><version>1.0</version></dependency></dependencies>" : ''
        def files = [new File(classes, "${pkg(i)}/C${i}.class")]
        if (i in [2,3,5,6]) files << new File(classes, "extra/D${i < 4 ? 3 : 6}.class")
        byte[] payload = new byte[32768 + rng.nextInt(262144 - 32768 + 1)]
        rng.nextBytes(payload)
        jar(new File(libs, module(i) + '-1.0.jar'), files, [:], module(i), dep, payload)
    }
    def api = [:]
    libs.listFiles().findAll { it.name.endsWith('.jar') }.sort().each { file ->
        new ZipFile(file).withCloseable { zip ->
            zip.entries().each { entry ->
                if (entry.name.startsWith('client/') && entry.name.endsWith('.class')) {
                    api[file.name] = entry.name.dropRight(6).replace('/', '.')
                }
            }
        }
    }
    assert api.keySet().toList() == used.collect { module(it) + '-1.0.jar' }
    api
}

def configureSdk(File sdk, String version) {
    write(sdk, 'vendor.properties', """vendor.version=$version
vendor.verify.repository=${new File(sdk, "reference").toURI()}
vendor.group=demo.sdk
vendor.jarGroup=demo.lib
vendor.category.client=**
vendor.compilePackages=client
""")
    ['packageVendorDistribution','vendorReport']
}

def application(File folder, Map api, String mode) {
    def app = new File(folder, mode)
    if (mode == 'plugin') project(app, 'consumer', 'bench')
    else {
        def plugin = mode == 'published' ? "plugins { id 'lv.brain.vendor-consumer' version '$portalVersion' }\n" : ''
        write(app, 'settings.gradle', header + plugin + "rootProject.name='bench'\n")
    }
    if (mode in ['plugin','published']) write(app, 'vendor.properties', '')
    def dependency = "implementation vendor.bundle('client')"
    if (mode == 'flat') dependency = "implementation fileTree('../sdk/vendor') { include '*.jar' }"
    if (mode == 'manual') dependency = """implementation files(fileTree('../sdk/vendor').files.findAll { it.name in ${api.keySet().toList().inspect()} })
    runtimeOnly fileTree('../sdk/vendor') { include '*.jar' }"""
    write(app, 'build.gradle', header + """plugins { id 'java' }
dependencies {
    $dependency
}
""" + '''tasks.register('measure') {
    dependsOn 'classes'
    def cp = configurations.compileClasspath.incoming.files
    def rt = configurations.runtimeClasspath.incoming.files
    doLast { println "COUNTS=${cp.files.size()}/${rt.files.size()}" }
}
''')
    def calls = api.values().collect { it + '.get()' }.join(' + ')
    write(app, 'src/main/java/App.java', header + "class App { int value = $calls; }")
    app
}

void reset(File app) {
    ['build','.vendor','.gradle/configuration-cache'].each {
        def dir = new File(app, it)
        if (dir.exists() && !dir.deleteDir()) throw new IOException("Cannot clear $dir")
    }
}

def profile(File app, File sdk, int trials) {
    pin(app, sdk)
    def phases = [:].withDefault { [] }
    trials.times {
        reset(app)
        def start = System.nanoTime()
        def output = build(app, ['measure','--no-build-cache','--no-configuration-cache','--info',
            '--init-script',new File(root,'benchmarks/profile.gradle').absolutePath])
        def elapsed = System.nanoTime() - start
        def duration = { key ->
            def matches = output =~ /Vendor $key ns=(\d+)/
            assert matches.count == 1 : "Missing or repeated $key interval"
            matches[0][1].toLong()
        }
        def times = ['verification','unpack','resolution','compile'].collectEntries { [(it):duration(it)] }
        times.load = duration('settings') - times.verification - times.unpack
        times.other = elapsed - times.values().sum()
        times.total = elapsed
        times.each { key, ns ->
            assert ns >= 0
            phases[key] << (ns / 1000000).round(3)
        }
    }
    phases
}

def measure(File folder, int n, String position, int trials) {
    def api = fixture(folder, n, position)
    def sdk = new File(folder, 'sdk')
    def apps = ['flat','manual','plugin','published'].collectEntries { [(it):application(folder, api, it)] }
    def second = new File(folder, 'second')
    project(second, 'distributor', 'vendor-sdk')
    def copy = { src, dst ->
        dst.parentFile.mkdirs()
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
    new File(sdk, 'vendor').listFiles().findAll { it.name.endsWith('.jar') }.each {
        copy(it, new File(second, 'vendor/' + it.name))
    }
    build(second, configureSdk(second, '2.0'))
    def stageSecond = { app ->
        ['', '.sha256'].each { suffix ->
            copy(new File(archive(second, '2.0').path + suffix), new File(archive(sdk, '2.0').path + suffix))
        }
        pin(app, sdk, '2.0')
    }
    stageSecond(apps.published)
    build(apps.published, ['measure'])
    def seconds = [:].withDefault { [] }
    def counts = [:]
    def timed = { String key, File path, List tasks ->
        def start = System.nanoTime()
        def output = build(path, tasks)
        seconds[key] << ((System.nanoTime() - start) / 1000000000).round(3)
        if (path != sdk) {
            counts[path.name] = (output =~ /COUNTS=(\d+\/\d+)/)[0][1]
            assert counts[path.name] == "${path.name == 'flat' ? n : api.size()}/$n"
        }
        println "$n $position $key ${seconds[key]}"
        output
    }
    trials.times { trial ->
        ([sdk] + apps.values()).each { reset(it) }
        def tasks = configureSdk(sdk, '1.0')
        timed('package clean', sdk, tasks + '--no-build-cache')
        timed('package repeat', sdk, tasks)
        pin(apps.plugin, sdk)
        pin(apps.published, sdk)
        apps.each { mode, app ->
            def opts = mode == 'manual' ? ['--no-configuration-cache'] : []
            timed(mode + ' clean', app, ['measure','--no-build-cache'] + opts)
            if (mode == 'published') return
            timed(mode + ' repeat', app, ['measure'] + opts)
            def source = new File(app, 'src/main/java/App.java')
            def original = source.text
            try {
                source.text = original.replace('int value = ', "int value = ${trial+1} + ")
                def output = timed(mode + ' edit', app, ['measure','--no-build-cache'] + opts)
                assert output =~ /(?m)^> Task :compileJava\s*$/
            } finally {
                source.text = original
            }
        }
        build(apps.plugin, ['measure'])
        stageSecond(apps.plugin)
        timed('switch', apps.plugin, ['measure'])
    }
    def result = [seconds:seconds, counts:counts]
    if (position == 'middle') result.profile_ms = profile(apps.plugin, sdk, trials)
    result
}

def download(File folder, int n, int trials) {
    def app = new File(folder, 'plugin')
    def zip = archive(new File(folder, 'sdk'), '1.0')
    assert zip.isFile() : 'Run ./gradlew benchmarkBuilds first.'
    def hash = new File(zip.path + '.sha256').text.tokenize().first()
    def config = new File(app, 'vendor.local.properties')
    def previous = config.bytes
    try {
        (1..trials).collect {
            reset(app)
            def server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
            def fetched = new AtomicBoolean()
            server.createContext('/') { exchange ->
                try {
                    if (exchange.requestURI.path != '/' + zip.name) {
                        exchange.sendResponseHeaders(404, -1)
                    } else if (exchange.requestMethod == 'HEAD') {
                        exchange.responseHeaders.set('Content-Length', zip.length().toString())
                        exchange.sendResponseHeaders(200, -1)
                    } else {
                        exchange.sendResponseHeaders(200, zip.length())
                        Files.copy(zip.toPath(), exchange.responseBody)
                        fetched.set(true)
                    }
                } finally {
                    exchange.close()
                }
            }
            server.start()
            try {
                config.text = """vendor.version=1.0
vendor.cacheMode=project
vendor.allowHttp=true
vendor.sha256=$hash
vendor.url=http://127.0.0.1:${server.address.port}/${zip.name}
"""
                def start = System.nanoTime()
                def output = build(app, ['measure','--no-build-cache'])
                def elapsed = System.nanoTime() - start
                assert fetched.get() && output.contains("COUNTS=${n.intdiv(2)}/$n")
                (elapsed / 1000000000).round(3)
            } finally {
                server.stop(0)
            }
        }
    } finally {
        config.bytes = previous
    }
}

def save = { file, data -> write(dest, file, JsonOutput.prettyPrint(JsonOutput.toJson(data)) + '\n') }
if (args[0] == 'benchmarkScale') {
    def version = System.getProperty('scale.version')
    def dir = new File(root, 'build/scale')
    def sdk = new File(dir, 'sdk')
    def api = fixture(dir, 200, 'end')
    def binary = """pluginManagement {
    repositories { maven { url = uri('../../scale-repo'); metadataSources { artifact() } } }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == 'lv.brain.vendor-consumer') useModule('lv.brain:gradle-vendor-plugin:$version')
    }
}
plugins { id 'lv.brain.vendor-consumer' version '$version' }
rootProject.name = 'bench'
"""
    // Preserve all other bytes and coordinates while changing a single library.
    def changes = ['2.0':0, '3.0':199]
    def originals = [:]
    def modified = [:]
    def pack = { release ->
        build(sdk, configureSdk(sdk, release))
        ['', '.sha256'].each { suffix ->
            def src = new File(archive(sdk, release).path + suffix)
            Files.copy(src.toPath(), new File(dir,src.name).toPath(),StandardCopyOption.REPLACE_EXISTING)
        }
    }
    pack('1.0')
    changes.each { release, i ->
        def name = String.format(Locale.ROOT, 'm%03d', i)
        def file = new File(sdk, "vendor/$name-1.0.jar")
        def pkg = i == 0 ? 'lib' : 'client'
        def body = i == 0 ? 'return 1;} public static int added(){return 2;' : 'return client.C198.get()+1;'
        def src = write(dir, "changed/C${i}.java", header + "package $pkg; public class C$i { public static int get() {$body} }")
        def target = new File(dir, 'changed/classes')
        target.mkdirs()
        def compiler = javax.tools.ToolProvider.systemJavaCompiler
        assert compiler.run(null, null, null, '--release','17','-cp',new File(dir,'classes').path,'-d',target.path,src.path) == 0
        originals[file] = file.bytes
        def replacement = new File(target,"$pkg/C${i}.class").bytes
        def temp = new File(dir, "${name}.jar")
        new ZipFile(file).withCloseable { old ->
            new java.util.zip.ZipOutputStream(temp.newOutputStream()).withCloseable { out ->
                old.entries().each { e ->
                    def entry = new java.util.zip.ZipEntry(e.name)
                    entry.time = e.time
                    out.putNextEntry(entry)
                    out.write(e.name == "$pkg/C${i}.class" ? replacement : old.getInputStream(e).bytes)
                    out.closeEntry()
                }
            }
        }
        modified[release] = [file, temp.bytes]
        file.bytes = temp.bytes
        pack(release)
    }
    originals.each { file, bytes -> file.bytes = bytes }
    (['1.0'] + changes.keySet()).each { release ->
        ['', '.sha256'].each { suffix ->
            def destFile = new File(archive(sdk, release).path + suffix)
            Files.copy(new File(dir,destFile.name).toPath(),destFile.toPath(),StandardCopyOption.REPLACE_EXISTING)
        }
    }
    def rows = []
    def measureBuild = { app, label, tasks, count ->
        def start = System.nanoTime()
        def out = build(app, tasks + ['--parallel','--no-build-cache'])
        def elapsed = (System.nanoTime() - start) / 1000000000
        def cp = app.name.startsWith('flat') ? 200 : 100
        assert out.readLines().count { it == "COUNTS=$cp/200" } == count
        def compiled = out.readLines().count { it ==~ /^> Task :(p[0-9]+:)?compileJava$/ }
        if (label == 'clean') assert compiled == count
        if (label == 'repeat') assert out.contains('Reusing configuration cache') && compiled == 0
        if (label == 'edit') assert compiled == 1
        rows << [mode:app.name, workload:label, seconds:elapsed.round(3), compileTasks:compiled]
        println rows.last()
    }
    def apps = ['flat','plugin','binary'].collect { mode ->
        def app = application(dir,api,mode)
        if (mode == 'binary') {
            write(app,'settings.gradle',header + binary)
            write(app,'vendor.properties','')
        }
        if (mode != 'flat') pin(app,sdk)
        app
    }
    def baseline = System.getProperty('scale.baseline')
    def modes = ['flatLarge','binaryLarge','sharedLarge']
    if (baseline) {
        assert baseline ==~ /[0-9a-f]{7,40}/ : 'Use a commit hash for benchmarkBaseline'
        def jarName = "gradle-vendor-plugin-${version}.jar"
        def previous = new File(root,"build/scale-before-$baseline/build/libs/$jarName")
        def destJar = new File(root,"build/baseline-repo/lv/brain/gradle-vendor-plugin/$version/$jarName")
        destJar.parentFile.mkdirs()
        Files.copy(previous.toPath(),destJar.toPath(),StandardCopyOption.REPLACE_EXISTING)
        modes << 'previousLarge'
    }
    def large = modes.collect { mode ->
        def app = new File(dir,mode)
        def flat = mode == 'flatLarge'
        def projects = (0..<20).collect { "p$it".toString() }
        def settings = mode == 'previousLarge' ? binary.replace('scale-repo','baseline-repo') : binary
        write(app,'settings.gradle',header + (flat ? "rootProject.name='bench'\n" : settings) + "include(${projects.inspect()})\n")
        write(app,'vendor.properties','')
        def script = new File(apps[flat ? 0 : 2],'build.gradle').text.replace('../sdk/vendor','../../sdk/vendor')
        projects.eachWithIndex { projectName, p ->
            write(app,"$projectName/build.gradle",script)
            50.times { j ->
                def n = p*50+j
                write(app,"$projectName/src/main/java/A${n}.java",header + "public class A$n { int value = client.C${100+n%100}.get(); }")
            }
        }
        app
    }
    def select = { app, release ->
        pin(app,sdk,release)
        def file = new File(app,'vendor.local.properties')
        file.text = file.text.replace('cacheMode=project','cacheMode=gradle')
    }
    def tasks = ['measure']
    apps.each { build(it,tasks) }
    // Warm both binary implementations and all SDK extractions before comparing upgrades.
    large.each { app ->
        if (app == large[0]) build(app,tasks)
        else ['2.0','3.0','1.0'].each { release ->
            select(app,release)
            build(app,tasks)
        }
    }
    trials.times { trial ->
        (trial % 2 ? apps.reverse() : apps).each { app ->
            reset(app)
            measureBuild(app,'clean',tasks,1)
        }
        def flat = large[0]
        def bundle = large[1]
        def shared = large[2]
        def order = [flat,bundle]
        if (baseline) order << large[3]
        if (trial % 2) order = order.reverse()
        (order + shared).each { app ->
            reset(app)
            def original = new File(app,'p0/src/main/java/A0.java')
            original.text = original.text.replace('value = 1 + ', 'value = ')
            20.times { p -> new File(app,"p$p/build").deleteDir() }
            if (app != flat) select(app,'1.0')
            measureBuild(app,'clean',tasks,20)
            if (app != shared) {
                measureBuild(app,'repeat',tasks,20)
                def source = new File(app,'p0/src/main/java/A0.java')
                source.text = source.text.replace('value = ', 'value = 1 + ')
                measureBuild(app,'edit',tasks,20)
                measureBuild(app,'sync-classpaths',tasks + ['-Didea.sync.active=true','--no-configuration-cache','-x','compileJava'],20)
            }
        }
        try {
            modified.each { release, change ->
                change[0].bytes = change[1]
                order.findAll { it != flat }.each { select(it,release) }
                def label = release == '2.0' ? 'runtime-api' : 'implementation'
                order.each { measureBuild(it,label,tasks,20) }
            }
        } finally {
            originals.each { file, bytes -> file.bytes = bytes }
        }
    }
    save('scale.json',[checkoutPluginVersion:version, baseline:baseline, machine:machine(), trials:trials, rows:rows])
    return
}
if (args[0] != 'benchmarkDownloads') {
    def version = new Properties()
    new File(root, 'build/tools/checkout/gradle/version.properties').withInputStream { version.load(it) }
    def results = [checkoutPluginVersion:version.getProperty('pluginVersion'), publishedPluginVersion:portalVersion, machine:machine(), runs:[:]]
    sizes.each { n ->
        results.runs[n] = positions.collectEntries { pos -> [(pos):measure(folderFor(n,pos), n, pos, trials)] }
    }
    save('results.json', results)
}
if (args[0] != 'benchmarkBuilds' && !Boolean.getBoolean('tools.offline')) {
    def transfers = sizes.collectEntries { n ->
        [(n):positions.collectEntries { pos ->
            def times = download(folderFor(n,pos), n, trials)
            println "$n $pos download $times"
            [(pos):times]
        }]
    }
    save('download.json', transfers)
}
