# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Run from the checkout root with Python 3.9+."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import zipfile

root = Path(__file__).resolve().parents[1]
wrapper = root / ('gradlew.bat' if sys.platform == 'win32' else 'gradlew')
header = (root/'samples/vendor-sdk/settings.gradle.kts').read_text().split('*/')[0]+'*/\n'


def gradle(folder, *tasks, fail=False):
    flags = [flag for flag in ('configuration-cache','build-cache') if '--no-'+flag not in tasks]
    result = subprocess.run([str(wrapper), '-p', str(folder), *('--'+flag for flag in flags),
                             *tasks, *sys.argv[2:]], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    print(result.stdout)
    if bool(result.returncode) != fail:
        raise SystemExit('Unexpected build outcome')
    return result.stdout


def project(folder, plugin, name):
    folder.mkdir(parents=True, exist_ok=True)
    (folder/'settings.gradle').write_text(header + f"""pluginManagement {{ includeBuild('{os.path.relpath(root, folder).replace(chr(92), "/")}') }}
plugins {{ id 'lv.brain.vendor-{plugin}' }}
rootProject.name = '{name}'
""")


def jar(path, classes, entries, module, dependency='', padding=b''):
    path.parent.mkdir(parents=True, exist_ok=True)
    pom = f"""<project><modelVersion>4.0.0</modelVersion><groupId>demo</groupId>
<artifactId>{module}</artifactId><version>1.0</version>
<licenses><license><name>MPL-2.0</name></license></licenses>{dependency}</project>"""
    with zipfile.ZipFile(path, 'w') as archive:
        def add(key, data):
            archive.writestr(zipfile.ZipInfo(key), data)
        add(f'META-INF/maven/demo/{module}/pom.xml', pom)
        for name in classes:
            add(name.name if name.parent.name == 'classes' else name.parent.name+'/'+name.name, name.read_bytes())
        for key, data in entries.items():
            add(key, data)
        if padding:
            add('payload.bin', padding)


def pin(app, sdk, version='1.0'):
    archive = sdk/f'build/distributions/vendor-sdk-{version}.zip'
    digest = Path(str(archive)+'.sha256').read_text().split()[0]
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == digest
    (app/'vendor.local.properties').write_text(f"""vendor.version={version}
vendor.cacheMode=project
vendor.localZip=../sdk/build/distributions/{archive.name}
vendor.sha256={digest}
""")


def main():
    sample = next((root/'samples').glob(sys.argv[1]+'-*'))
    sdk, app = sample/'build/sdk', sample/'build/app'
    project(sdk, 'distributor', 'vendor-sdk')
    project(app, 'consumer', 'demo')
    config = (sample/'vendor.properties').read_text()
    print(config)
    (sdk/'vendor.properties').write_text(config)
    (app/'vendor.properties').write_text('vendor.strict=true\n' if sys.argv[1]=='02' else '')
    delivery = sdk/'vendor'
    classes = sdk/'classes'
    subprocess.run(['javac','--release','17','-d',str(classes),*map(str,sorted((root/'samples/fixture').glob('*.java')))],check=True)
    api = delivery/'client/api-1.0.jar'

    def assemble(timeout):
        jar(api, [classes/'client/Api.class'], {'defaults.properties':f'timeout={timeout}\n'}, 'api')
    assemble(30)
    if sys.argv[1]=='01':
        libs = sample/'build/libs'
        libs.mkdir(exist_ok=True)
        (libs/'settings.gradle').write_text(header+"rootProject.name='libs'\n")
        (libs/'build.gradle').write_text(header+"""repositories { mavenCentral() }
configurations { sdk }
dependencies {
    sdk 'org.apache.commons:commons-lang3:3.14.0'
    sdk 'commons-io:commons-io:2.15.1'
}
tasks.register('fetch', Copy) { from configurations.sdk; into '../sdk/vendor/client' }
""")
        gradle(libs,'fetch')
    if sys.argv[1]=='02':
        jar(delivery/'client/helper-1.0.jar',[classes/'library/Helper.class'],{},'helper')
        jar(delivery/'server/backend-1.0.jar',[classes/'server/Backend.class'],{},'backend')
    if sys.argv[1]=='03':
        (delivery/'obsolete.txt').write_text('old')
        (delivery/'banner.txt').write_text('before')
    gradle(sdk,'packageVendorDistribution','vendorReport','generateVendorSbom')
    pin(app,sdk)
    (app/'build.gradle').write_text(header+"""plugins { id 'application' }
dependencies { implementation vendor.bundle('client') }
application { mainClass = 'Main' }
""")
    source = app/'src/main/java'
    source.mkdir(parents=True, exist_ok=True)
    (source/'Main.java').write_text(header+'public class Main { public static void main(String[] args) { System.out.println(client.Api.message()); } }')
    assert 'Hello SDK' in gradle(app,'run')
    if sys.argv[1]=='03':
        assemble(60)
        output = gradle(sdk,'checkVendorPatches',fail=True)
        assert 'already' in output.lower() and '001' in output


if __name__ == '__main__':
    main()
