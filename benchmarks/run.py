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
import zipfile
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
                java=next(line for line in command('java','-version').splitlines()
                          if line.startswith(('java version ', 'openjdk version '))),
                gradle=re.search('gradle-([0-9.]+)-bin',Path('gradle/wrapper/gradle-wrapper.properties').read_text())[1])


def fixture(folder, size, position):
    start = {'beginning':0, 'middle':size//4, 'end':size//2}[position]
    used = range(start,start+size//2)
    def package_name(i):
        return 'client' if i in used else 'lib'

    sdk = folder/'sdk'
    project(sdk,'distributor','vendor-sdk')
    libs = sdk/'vendor'
    classes = folder/'classes'
    sources = []
    rng = random.Random(42)
    for i in range(size):
        src = folder/f'C{i}.java'
        call = f'{package_name(i-1)}.C{i-1}.get()' if i else '1'
        package = package_name(i)
        src.write_text(header+f'package {package}; public class C{i} {{ public static int get() {{return {call};}} }}')
        sources.append(str(src))
    for i in (3,6):
        src = folder/f'D{i}.java'
        src.write_text(header+f'package extra; public class D{i} {{}}')
        sources.append(str(src))
    subprocess.run(['javac','--release','17','-d',str(classes),*sources],check=True)
    for i in range(size):
        dep = f'<dependencies><dependency><groupId>demo</groupId><artifactId>m{i-1:03}</artifactId><version>1.0</version></dependency></dependencies>' if i else ''
        files = [classes/f'{package_name(i)}/C{i}.class']
        if i in (2,3,5,6):
            files.append(classes/f'extra/D{3 if i<4 else 6}.class')
        jar(libs/f'm{i:03}-1.0.jar',files,{},f'm{i:03}',dep,rng.randbytes(rng.randint(32768,262144)))
    api = {}
    for path in sorted(libs.glob('*.jar')):
        with zipfile.ZipFile(path) as archive:
            for name in archive.namelist():
                if name.startswith('client/') and name.endswith('.class'):
                    api[path.name] = name[:-6].replace('/', '.')
    if list(api) != [f'm{i:03}-1.0.jar' for i in used]:
        raise ValueError('Unexpected API coverage')
    return sdk, api


def package(sdk, version):
    (sdk/'vendor.properties').write_text(f"""vendor.version={version}
vendor.group=demo.sdk
vendor.jarGroup=demo.lib
vendor.category.client=**
vendor.compilePackages=client
""")
    return ('packageVendorDistribution','vendorReport')


def application(folder, api, mode):
    app = folder/mode
    if mode=='plugin':
        project(app,'consumer','bench')
        (app/'vendor.properties').touch()
    else:
        app.mkdir(exist_ok=True)
        (app/'settings.gradle').write_text(header+"rootProject.name='bench'")
    deps = dict(plugin="implementation vendor.bundle('client')",
                flat="implementation fileTree('../sdk/vendor') { include '*.jar' }",
                manual=f"""implementation files(fileTree('../sdk/vendor').files.findAll {{ it.name in {list(api)} }})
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
    calls = ' + '.join(f'{name}.get()' for name in api.values())
    (source/'App.java').write_text(header+f'class App {{ int value = {calls}; }}')
    return app


def measure(n, position):
    folder = root/'build'/('half-smoke' if smoke else 'half')/str(n)/position
    sdk, api = fixture(folder,n,position)
    apps = {name:application(folder,api,name) for name in ['flat','manual','plugin']}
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
            expected = f'{n if path.name=="flat" else len(api)}/{n}'
            if counts[path.name] != expected:
                raise RuntimeError(f'{path.name} expected {expected}, saw {counts[path.name]}')
        print(n,position,key,samples[key],flush=True)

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
    data['runs'][size] = {}
    for position in (['middle'] if smoke else ['beginning','middle','end']):
        data['runs'][size][position] = measure(size,position)
        (dest/'results.json').write_text(json.dumps(data,indent=2)+'\n')
