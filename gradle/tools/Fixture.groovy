/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import java.security.MessageDigest
import java.util.zip.*
import javax.tools.ToolProvider

class Fixture {
    static final File root = new File('.').canonicalFile
    static final String header = new File(root, 'build.gradle.kts').text.split('\\*/', 2)[0] + '*/\n'
    static final boolean windows = File.separator == '\\'

    static File write(File base, String path, String content) {
        def file = new File(base, path)
        file.parentFile.mkdirs()
        file.text = content
        file
    }

    static String build(File folder, List tasks, List expectedFailure = []) {
        def wrapper = new File(root, windows ? 'gradlew.bat' : 'gradlew')
        def command = windows ? ['cmd.exe', '/d', '/c', 'call', wrapper.absolutePath] : [wrapper.absolutePath]
        command += ['-p', folder.absolutePath, '--max-workers=2', '--console=plain']
        ['configuration-cache', 'build-cache'].each {
            if (!tasks.contains('--no-' + it)) command << '--' + it
        }
        if (Boolean.getBoolean('tools.offline')) command << '--offline'
        def process = new ProcessBuilder((command + tasks)*.toString()).redirectErrorStream(true)
        def env = process.environment()
        env.JAVA_HOME = System.getProperty('java.home')
        env.JAVA_TOOL_OPTIONS = (env.JAVA_TOOL_OPTIONS ?: '') + ' -Duser.language=en -Dfile.encoding=UTF-8'
        def child = process.start()
        String output
        try {
            output = child.inputStream.getText('UTF-8')
            boolean failed = child.waitFor() != 0
            if (failed != !expectedFailure.empty || !expectedFailure.every { output.contains(it) }) {
                throw new IllegalStateException("Unexpected result from $folder $tasks\n$output")
            }
        } finally {
            if (child.alive) child.destroy()
        }
        output
    }

    static void project(File dir, String plugin, String name) {
        def checkout = new File(root, 'build/tools/checkout')
        def relative = dir.canonicalFile.toPath().relativize(checkout.toPath()).toString().replace('\\', '/')
        write(dir, 'settings.gradle', header + """pluginManagement { includeBuild('$relative') }
plugins { id 'lv.brain.vendor-$plugin' }
rootProject.name = '$name'
""")
    }

    static void compile(File classes, List<File> sources) {
        classes.mkdirs()
        def compiler = ToolProvider.systemJavaCompiler
        if (!compiler) throw new IllegalStateException('Use a full JDK 17+ with javac.')
        def options = ['--release', '17', '-d', classes.absolutePath] + sources*.absolutePath
        if (compiler.run(null, null, null, options as String[]) != 0) throw new IllegalStateException('Fixture compilation failed')
    }

    static void jar(File file, List classes, Map entries, String module, String dependency = '', byte[] padding = null) {
        file.parentFile.mkdirs()
        def pom = """<project><modelVersion>4.0.0</modelVersion><groupId>demo</groupId>
<artifactId>$module</artifactId><version>1.0</version>
<licenses><license><name>MPL-2.0</name></license></licenses>$dependency</project>"""
        new ZipOutputStream(file.newOutputStream()).withCloseable { zip ->
            def add = { String name, byte[] bytes ->
                def entry = new ZipEntry(name)
                entry.setTimeLocal(java.time.LocalDateTime.of(1980, 1, 2, 0, 0))
                entry.method = ZipEntry.STORED
                entry.size = bytes.length
                def crc = new CRC32()
                crc.update(bytes)
                entry.crc = crc.value
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            add("META-INF/maven/demo/$module/pom.xml", pom.bytes)
            classes.each { add(it.parentFile.name + '/' + it.name, it.bytes) }
            entries.each { name, value -> add(name, value.bytes) }
            if (padding) add('payload.bin', padding)
        }
    }

    static File archive(File sdk, String version) {
        new File(sdk, "build/distributions/vendor-sdk-${version}.zip")
    }

    static String pin(File app, File sdk, String version = '1.0') {
        def zip = archive(sdk, version)
        def hash = new File(zip.path + '.sha256').text.tokenize().first()
        assert MessageDigest.getInstance('SHA-256').digest(zip.bytes).encodeHex().toString() == hash
        write(app, 'vendor.local.properties', """vendor.version=$version
vendor.cacheMode=project
vendor.localZip=../sdk/build/distributions/${zip.name}
vendor.sha256=$hash
""")
        hash
    }
}
