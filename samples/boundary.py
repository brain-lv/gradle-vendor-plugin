# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
#
"""Show the effect of an accidental import after running sample 02."""
import sys

sys.dont_write_bytecode = True
from run import gradle, header, pin, project, root

base = root/'samples/02-enterprise/build'
sdk = base/'sdk'
if not (sdk/'build/distributions/vendor-sdk-1.0.zip').is_file():
    raise SystemExit('Run python3 samples/run.py 02 first.')

# The shared Gradle helper forwards arguments after the sample name.
sys.argv.insert(1, 'boundary')
accidental = header + """public class Extension {
    private final library.Helper helper = new library.Helper();
}
"""
supported = header + """public class Extension {
    public static void main(String[] args) throws Exception {
        System.out.println(client.Api.message());
        System.out.println("Runtime loaded " + Class.forName("library.Helper").getName());
    }
}
"""


def app(name, dependency):
    folder = base/name
    folder.mkdir(exist_ok=True)
    (folder/'build.gradle').write_text(header + """plugins { id 'application' }
dependencies { """ + dependency + """ }
application { mainClass = 'Extension' }
""")
    source = folder/'src/main/java'
    source.mkdir(parents=True, exist_ok=True)
    (source/'Extension.java').write_text(accidental)
    return folder


flat = app('flat-extension', "implementation fileTree('../sdk/vendor/client') { include '*.jar' }")
(flat/'settings.gradle').write_text(header + "rootProject.name = 'flat-extension'\n")
gradle(flat, 'compileJava')
print('Flat files allowed the accidental dependency.')

bundle = app('bundle-extension', "implementation vendor.bundle('client')")
project(bundle, 'consumer', 'bundle-extension')
(bundle/'vendor.properties').touch()
pin(bundle, sdk)
failure = gradle(bundle, 'compileJava', fail=True)
if 'library.Helper' not in failure or ':compileJava FAILED' not in failure:
    raise SystemExit('Expected compilation to reject library.Helper.')
print('The filtered bundle rejected the accidental dependency.')

(bundle/'src/main/java/Extension.java').write_text(supported)
output = gradle(bundle, 'run')
if 'Hello SDK' not in output or 'Runtime loaded library.Helper' not in output:
    raise SystemExit('Expected the supported API and the runtime library to be available.')
print('Extension boundary verified.')
