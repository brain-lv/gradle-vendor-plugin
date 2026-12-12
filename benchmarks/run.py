# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Measure complete Gradle invocations, including wrapper startup."""
import json
from pathlib import Path
import platform
import random
import re
import shutil
import statistics
import subprocess
import sys
import time

sys.dont_write_bytecode = True
sys.path.insert(0, 'samples')
from run import gradle, header, jar, pin, project, root

smoke = '--smoke' in sys.argv
sys.argv[1:] = ['benchmark','--max-workers=2'] + (['--offline'] if '--offline' in sys.argv else [])
dest = root/('build/smoke' if smoke else 'benchmarks')
dest.mkdir(exist_ok=True, parents=True)


def machine():
    def command(*args):
        return subprocess.check_output(args, stderr=subprocess.STDOUT, text=True).strip()
    if sys.platform == 'darwin':
        cpu = command('sysctl','-n','machdep.cpu.brand_string')
        ram = command('sysctl','-n','hw.memsize')
    else:
        cpu = re.search(r'model name\s+: (.*)', Path('/proc/cpuinfo').read_text())[1]
        ram = int(Path('/proc/meminfo').read_text().split()[1])*1024
    return dict(cpu=cpu, ram_bytes=int(ram), os=platform.platform(),
                java=command('java','-version').splitlines()[0],
                gradle=re.search('gradle-([0-9.]+)-bin',Path('gradle/wrapper/gradle-wrapper.properties').read_text())[1])


def fixture(folder, size):
    sdk = folder/'sdk'
    project(sdk,'distributor','vendor-sdk')
    libs = sdk/'vendor'
    classes = folder/'classes'
    sources = []
    rng = random.Random(42)
    for i in range(size):
        src = folder/f'C{i}.java'
        call = f'lib.C{i-1}.get()' if i else '1'
        package = 'client' if i == size-1 else 'lib'
        src.write_text(header+f'package {package}; public class C{i} {{ public static int get() {{return {call};}} }}')
        sources.append(str(src))
    subprocess.run(['javac','--release','17','-d',str(classes),*sources],check=True)
    for i in range(size):
        dep = f'<dependencies><dependency><groupId>demo</groupId><artifactId>m{i-1}</artifactId><version>1.0</version></dependency></dependencies>' if i else ''
        files = [next(classes.glob(f'*/C{i}.class'))]
        if i in (3,6):
            files.append(classes/f'lib/C{i-2}.class')
        jar(libs/f'm{i}-1.0.jar',files,{},f'm{i}',dep,rng.randbytes(rng.randint(32768,262144)))
    return sdk


def package(sdk, version):
    (sdk/'vendor.properties').write_text(f"""vendor.version={version}
vendor.group=demo.sdk
vendor.jarGroup=demo.lib
vendor.category.client=**
vendor.compilePackages=client
""")
    return ('packageVendorDistribution','vendorReport')


def application(folder, size, mode):
    app = folder/mode
    if mode=='plugin':
        project(app,'consumer','bench')
        (app/'vendor.properties').touch()
    else:
        app.mkdir(exist_ok=True)
        (app/'settings.gradle').write_text(header+"rootProject.name='bench'")
    deps = dict(plugin="implementation vendor.bundle('client')",
                flat="implementation fileTree('../sdk/vendor') { include '*.jar' }",
                manual=f"""implementation files(fileTree('../sdk/vendor').files.findAll {{ it.name == 'm{size-1}-1.0.jar' }})
    runtimeOnly fileTree('../sdk/vendor') {{ include '*.jar' }}""")
    (app/'build.gradle').write_text(header+"""plugins { id 'java' }
dependencies {
    """+deps[mode]+"""
}
tasks.register('measure') {
    dependsOn 'classes'
    def cp = configurations.compileClasspath.incoming.files
    def rt = configurations.runtimeClasspath.incoming.files
    doLast { println "COUNTS=${cp.files.size()}/${rt.files.size()}" }
}
""")
    source = app/'src/main/java'
    source.mkdir(parents=True,exist_ok=True)
    (source/'App.java').write_text(header+f'class App {{ int value = client.C{size-1}.get(); }}')
    return app


def measure(n):
    folder = root/'build/measure'/str(n)
    sdk = fixture(folder,n)
    apps = {name:application(folder,n,name) for name in ['flat','manual','plugin']}
    second = folder/'second'
    project(second,'distributor','vendor-sdk')
    shutil.copytree(sdk/'vendor',second/'vendor',dirs_exist_ok=True,ignore=shutil.ignore_patterns('ivy'))
    gradle(second,*package(second,'2.0'))
    samples = {}
    counts = {}

    def timed(key, path, *args):
        start = time.perf_counter()
        output = gradle(path,*args)
        samples.setdefault(key,[]).append(round(time.perf_counter()-start,3))
        if path!=sdk:
            counts[path.name]=re.search(r'COUNTS=(\d+/\d+)',output)[1]
        print(n,key,samples[key],flush=True)

    for _ in range(1 if smoke else 5):
        for path in [sdk,*apps.values()]:
            for rel in ['build','.gradle/configuration-cache','.vendor']:
                if (path/rel).exists():
                    shutil.rmtree(path/rel)
        tasks = package(sdk,'1.0')
        timed('package clean',sdk,*tasks,'--no-build-cache')
        timed('package repeat',sdk,*tasks)
        pin(apps['plugin'],sdk)
        for mode,app in apps.items():
            opts = ['--no-configuration-cache'] if mode=='manual' else []
            timed(mode+' clean',app,'measure','--no-build-cache',*opts)
            timed(mode+' repeat',app,'measure',*opts)
        archive = second/'build/distributions/vendor-sdk-2.0.zip'
        for suffix in ['', '.sha256']:
            shutil.copy(str(archive)+suffix,sdk/'build/distributions')
        pin(apps['plugin'],sdk,'2.0')
        timed('switch',apps['plugin'],'measure')
        (folder/'partial.json').write_text(json.dumps(dict(seconds=samples,counts=counts)))
    return dict(seconds=samples,counts=counts)


data = dict(machine=machine(),runs={})
for size in ([10] if smoke else [10,100,200]):
    data['runs'][size]=measure(size)
    (dest/'results.json').write_text(json.dumps(data,indent=2)+'\n')
    lines=['| SDK | Operation | Median seconds | Compile/runtime |','|---|---|---|---|']
    for n,row in data['runs'].items():
        for key,values in row['seconds'].items():
            counts=row['counts'].get(key.split()[0],'—')
            lines.append(f'| {n} | {key} | {statistics.median(values):.3f} | {counts} |')
    (dest/'results.md').write_text('\n'.join(lines)+'\n')
