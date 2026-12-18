/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import static Fixture.*

def samples = [sampleSimple:'01-simple', sampleEnterprise:'02-enterprise', samplePatched:'03-patched', sampleBoundary:'02-enterprise']
def sample = new File(root, 'samples/' + samples[args[0]])
def sdk = new File(sample, 'build/sdk')
def app = new File(sample, 'build/app')
def run = { File dir, String... tasks ->
    def output = build(dir, tasks.toList())
    print output
    output
}

if (args[0] == 'sampleBoundary') {
    def extension = { name, dependency ->
        def dir = new File(sample, 'build/' + name)
        write(dir, 'build.gradle', header + """plugins { id 'application' }
dependencies { $dependency }
application { mainClass = 'Extension' }
""")
        write(dir, 'src/main/java/Extension.java', header + '''public class Extension {
    private final library.Helper helper = new library.Helper();
}
''')
        dir
    }
    def flat = extension('flat-extension', "implementation fileTree('../sdk/vendor/client') { include '*.jar' }")
    write(flat, 'settings.gradle', header + "rootProject.name = 'flat-extension'\n")
    run(flat, 'compileJava')
    println 'Flat files allowed the accidental dependency.'
    def bundle = extension('bundle-extension', "implementation vendor.bundle('client')")
    project(bundle, 'consumer', 'bundle-extension')
    write(bundle, 'vendor.properties', '')
    pin(bundle, sdk)
    build(bundle, ['compileJava'], [':compileJava FAILED', 'Extension.java', 'package library does not exist', 'library.Helper'])
    println 'expected: extension cannot import internal helper ✓'
    write(bundle, 'src/main/java/Extension.java', header + '''public class Extension {
    public static void main(String[] args) throws Exception {
        System.out.println(client.Api.message());
        System.out.println("Runtime loaded " + Class.forName("library.Helper").getName());
    }
}
''')
    def output = run(bundle, 'run')
    assert output.contains('Hello SDK') && output.contains('Runtime loaded library.Helper')
    println 'Extension boundary verified.'
    return
}

project(sdk, 'distributor', 'vendor-sdk')
project(app, 'consumer', 'demo')
def config = new File(sample, 'vendor.properties').text
print config
// The generated demo modules have synthetic Maven names. Keep verification local.
def mirror = new File(sample, 'build/reference')
mirror.mkdirs()
write(sdk, 'vendor.properties', config + "\nvendor.verify.repository=${mirror.toURI()}\n")
write(app, 'vendor.properties', args[0] == 'sampleEnterprise' ? 'vendor.strict=true\n' : '')
def delivery = new File(sdk, 'vendor')
def classes = new File(sdk, 'classes')
compile(classes, new File(root, 'samples/fixture').listFiles().findAll { it.name.endsWith('.java') }.sort())
def assemble = { timeout ->
    jar(new File(delivery, 'client/api-1.0.jar'), [new File(classes, 'client/Api.class')],
        ['defaults.properties':"timeout=$timeout\n"], 'api')
}
assemble(30)
switch (args[0]) {
    case 'sampleSimple':
        def libs = new File(sample, 'build/libs')
        write(libs, 'settings.gradle', header + "rootProject.name='libs'\n")
        write(libs, 'build.gradle', header + '''repositories { mavenCentral() }
configurations { sdk }
dependencies {
    sdk 'org.apache.commons:commons-lang3:3.14.0'
    sdk 'commons-io:commons-io:2.15.1'
}
tasks.register('fetch', Copy) { from configurations.sdk; into '../sdk/vendor/client' }
''')
        run(libs, 'fetch')
        ['org/apache/commons/commons-lang3/3.14.0/commons-lang3-3.14.0.jar', 'commons-io/commons-io/2.15.1/commons-io-2.15.1.jar'].each { path ->
            def reference = new File(mirror, path)
            reference.parentFile.mkdirs()
            reference.bytes = new File(delivery, "client/${reference.name}").bytes
        }
        break
    case 'sampleEnterprise':
        jar(new File(delivery, 'client/helper-1.0.jar'), [new File(classes, 'library/Helper.class')], [:], 'helper')
        jar(new File(delivery, 'server/backend-1.0.jar'), [new File(classes, 'server/Backend.class')], [:], 'backend')
        break
    case 'samplePatched':
        write(delivery, 'obsolete.txt', 'old')
        write(delivery, 'banner.txt', 'before')
}
run(sdk, 'packageVendorDistribution', 'vendorReport', 'generateVendorSbom')
def digest = pin(app, sdk)
def report = new File(sdk, 'build/reports/vendor/index.html')
assert report.isFile()
println "Open report ${report.toURI()}"
println "vendor.sha256=$digest"
write(app, 'build.gradle', header + """plugins { id 'application' }
dependencies { implementation vendor.bundle('client') }
application { mainClass = 'Main' }
""")
if (args[0] == 'sampleSimple') {
    write(app, 'vendor.properties', 'vendor.catalog=vendorLibs\n')
    new File(app, 'build.gradle') << '''
dependencies { testImplementation vendorLibs.client.commonsLang3 }
assert vendorLibs.versions.client.commonsLang3.get() == '3.14.0'
'''
    def tests = run(app, 'dependencies', '--configuration', 'testCompileClasspath')
    assert tests.contains('org.apache.commons:commons-lang3:{strictly 3.14.0}') && !tests.contains('FAILED')
}
write(app, 'src/main/java/Main.java', header + 'public class Main { public static void main(String[] args) { System.out.println(client.Api.message()); } }')
assert run(app, 'run').contains('Hello SDK')
if (args[0] == 'samplePatched') {
    assemble(60)
    build(sdk, ['checkVendorPatches'], ['already', '001-timeout.patch'])
    println 'expected: upgrade already includes 001-timeout.patch ✓'
}
if (args[0] == 'sampleSimple') {
    def tree = run(app, 'dependencies', '--configuration', 'runtimeClasspath')
    def bom = new groovy.json.JsonSlurper().parse(new File(sdk, 'build/vendor/vendor-sbom.cdx.json'))
    ['org.apache.commons:commons-lang3:3.14.0', 'commons-io:commons-io:2.15.1'].each { gav ->
        assert tree.contains(gav) && !tree.contains(gav + ' FAILED')
        def (group, artifact, version) = gav.split(':')
        assert bom.components*.purl.contains("pkg:maven/$group/$artifact@$version".toString())
    }
}

if (args[0] == 'sampleSimple') {
    // Separate copy only. Neither the published artifact nor the working SDK is edited.
    def exercise = new File(sample, 'build/modified')
    project(exercise, 'distributor', 'modified-library')
    def target = new File(exercise, 'vendor/client/commons-lang3-3.14.0.jar')
    target.parentFile.mkdirs()
    target.bytes = new File(delivery, 'client/' + target.name).bytes
    java.nio.file.FileSystems.newFileSystem(target.toPath(), (ClassLoader) null).withCloseable { fs ->
        java.nio.file.Files.createDirectories(fs.getPath('/library'))
        java.nio.file.Files.copy(new File(classes, 'library/Helper.class').toPath(), fs.getPath('/library/Helper.class'))
    }
    def base = config + "\nvendor.verify.repository=${mirror.toURI()}\n"
    write(exercise, 'vendor.properties', base)
    def alarm = run(exercise, 'vendorReport', 'packageVendorDistribution')
    assert alarm.contains('added classes (1): library/Helper.class')
    def evidence = new File(exercise, 'build/reports/vendor/index.html')
    new File(exercise, 'alarm.html').bytes = evidence.bytes
    def sha = java.security.MessageDigest.getInstance('SHA-256').digest(target.bytes).encodeHex()
    def approval = "org.apache.commons:commons-lang3:3.14.0|$sha|Synthetic training class|DEMO|2099-01-01"
    write(exercise, 'vendor.properties', base + "vendor.verify.mode=strict\nvendor.verify.allow=$approval\n")
    run(exercise, 'vendorReport', 'packageVendorDistribution')
    assert evidence.text.contains('allowlisted')
    println 'Synthetic change detected and reviewed in ' + exercise
}
