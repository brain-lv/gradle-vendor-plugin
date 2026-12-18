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
if (args[0] != 'benchmarkDownloads') {
    def results = [publishedPluginVersion:portalVersion, machine:machine(), runs:[:]]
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
