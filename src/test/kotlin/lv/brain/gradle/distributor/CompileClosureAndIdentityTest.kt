/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.consumer.VendorCatalog
import lv.brain.gradle.consumer.VendorIndex
import lv.brain.gradle.core.VendorModuleRef
import lv.brain.gradle.core.GroupRule
import lv.brain.gradle.distributor.VendorIvyDependencyMapper.ResolvedDep
import lv.brain.gradle.distributor.VendorIvyDependencyMapper.ResolvedModule
import lv.brain.gradle.support.SyntheticJars
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File

/** API visibility levels, the class-level compile closure, bundle roots and jar identities from a repository. */
class CompileClosureAndIdentityTest {

    @TempDir
    lateinit var tmp: File

    @Test
    fun `bundle members are reused within a snapshot and refreshed for a new delivery`() {
        fun module(group: String, name: String, dependency: String = "") {
            val file = File(tmp, "ivy/$group/$name-1/ivy-1.xml")
            file.parentFile.mkdirs()
            val edge = if (dependency.isEmpty()) "" else """<dependency org="demo" name="$dependency" rev="1"/>"""
            file.writeText("""<ivy-module><info organisation="$group" module="$name" revision="1"/><dependencies>$edge</dependencies></ivy-module>""")
        }
        module("demo.bundle", "client", "api")
        module("demo.bundle", "server", "internal")
        module("demo", "api", "helper")
        module("demo", "helper", "api")
        module("demo", "internal")
        val index = VendorIndex(tmp, "1")
        val client = VendorModuleRef("demo.bundle", "client", "1")
        val first = index.members(client)
        assertEquals(listOf("api", "helper"), first.map { it.artifact })
        module("demo", "api", "internal")
        org.junit.jupiter.api.Assertions.assertSame(first, index.members(client))
        assertEquals(listOf("api", "internal"), VendorIndex(tmp, "1").members(client).map { it.artifact })
    }

    private fun members(name: String, superName: String = "java/lang/Object", classAccess: Int = Opcodes.ACC_PUBLIC, vararg fields: Pair<Int, String>): ByteArray {
        val cw = ClassWriter(0)
        cw.visit(Opcodes.V17, classAccess, name, null, superName, null)
        fields.forEachIndexed { i, (access, type) -> cw.visitField(access, "f$i", "L$type;", null, null).visitEnd() }
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun `signature references carry the widest visibility they are used at`() {
        val jar = File(tmp, "api.jar")
        SyntheticJars.write(jar, mapOf(
            "com/acme/Api.class" to members(
                "com/acme/Api", "org/base/Base", Opcodes.ACC_PUBLIC,
                Opcodes.ACC_PUBLIC to "org/pub/Pub",
                Opcodes.ACC_PROTECTED to "org/prot/Prot",
                0 to "org/pkg/Pkg",
                Opcodes.ACC_PRIVATE to "org/priv/Priv",
                Opcodes.ACC_PRIVATE to "org/pub/Pub",
                Opcodes.ACC_PUBLIC to "com/acme/Own"
            ),
            "com/acme/Own.class" to members("com/acme/Own")
        ))
        val raw = RawReferenceScanner.scan(jar, setOf("com/acme/Api", "com/acme/Own"))

        fun at(level: Int) = raw.signatureTargets("com/acme/Api", level).toSet()
        assertEquals(setOf("org/base/Base", "org/pub/Pub", "com/acme/Own"), at(ApiVisibility.PUBLIC))
        assertEquals(at(ApiVisibility.PUBLIC) + "org/prot/Prot", at(ApiVisibility.PROTECTED))
        assertEquals(at(ApiVisibility.PROTECTED) + "org/pkg/Pkg", at(ApiVisibility.PACKAGE))
        assertEquals(at(ApiVisibility.PACKAGE) + "org/priv/Priv", at(ApiVisibility.PRIVATE))
        assertEquals(setOf("org/base/Base", "org/pub/Pub", "org/prot/Prot"), raw.api.getValue("com/acme/Api").toSet(), "api keeps its meaning")
    }

    @Test
    fun `visibility names are parsed`() {
        assertEquals(ApiVisibility.PROTECTED, ApiVisibility.parse(null))
        assertEquals(ApiVisibility.PUBLIC, ApiVisibility.parse("Public"))
        assertEquals(ApiVisibility.PACKAGE, ApiVisibility.parse("package-private"))
        assertEquals(ApiVisibility.PRIVATE, ApiVisibility.parse("private"))
        assertThrows<IllegalArgumentException> { ApiVisibility.parse("internal") }
    }

    private fun module(id: String, deps: List<String>, compile: Boolean = true, api: List<String>? = null) = ResolvedModule(
        moduleId = id, groupId = "g", artifactId = id, version = "1", jarRelativePath = "$id.jar", resolutionSource = "bytecode-scan",
        dependsOn = deps.map { ResolvedDep(it, "g", it, "1") }, apiDependsOn = api?.map { ResolvedDep(it, "g", it, "1") },
        categories = listOf("client"), compile = compile
    )

    @Test
    fun `catalog aliases are deterministic for duplicate artifacts, multiple versions and reserved names`() {
        val modules = listOf(
            module("util", emptyList()),
            module("util", emptyList()).copy(version = "2"),
            module("util", emptyList()).copy(groupId = "other"),
            module("commons-lang3", emptyList()),
            module("class", emptyList()),
            module("42", emptyList())
        )
        val refs = modules.map { VendorModuleRef(it.groupId, it.artifactId, it.version) }
        val aliases = VendorCatalog.aliases(refs)
        assertEquals(aliases, VendorCatalog.aliases(refs.reversed()))
        assertEquals(
            listOf("commonsLang3", "gUtilV1", "gUtilV2", "lib42", "libClass", "otherUtil"),
            aliases.keys.toList()
        )
    }

    @Test
    fun `a bundle lists only the modules no other module of the bundle brings in`() {
        val modules = listOf(
            module("app", listOf("core", "util")),
            module("core", listOf("util")),
            module("util", emptyList()),
            module("tool", emptyList()),
            module("cycle-a", listOf("cycle-b")),
            module("cycle-b", listOf("cycle-a"))
        )
        val roots = BundleRoots(modules)
        assertEquals(listOf("app", "cycle-a", "tool"), roots.runtimeRoots(modules).map { it.moduleId })
    }

    @Test
    fun `compile roots are worked out on the api dependencies`() {
        val modules = listOf(
            module("api", listOf("rt", "model"), api = listOf("model")),
            module("model", emptyList()),
            module("rt", listOf("model"), compile = false, api = emptyList())
        )
        val roots = BundleRoots(modules)
        assertEquals(listOf("api"), roots.runtimeRoots(modules).map { it.moduleId })
        assertEquals(listOf("api"), roots.apiRoots(modules).map { it.moduleId })
        val apiWithoutModel = modules.map { if (it.moduleId == "api") module("api", listOf("rt", "model"), api = emptyList()) else it }
        assertEquals(listOf("api", "model"), BundleRoots(apiWithoutModel).apiRoots(apiWithoutModel).map { it.moduleId })
    }

    @Test
    fun `maven paths and identity lines are read`() {
        assertEquals(JarCoordinates("org.acme.util", "lib", "9.1"), JarIdentities.fromMavenPath("org/acme/util/lib/9.1/lib-9.1.jar"))
        assertEquals(JarCoordinates("org.acme", "lib", "9.1"), JarIdentities.fromMavenPath("/org/acme/lib/9.1/lib-9.1-sources.jar"))
        assertNull(JarIdentities.fromMavenPath("lib/9.1/other.jar"))

        val found = FoundIdentity(JarCoordinates("org.acme", "lib", "9.1"), JarIdentities.NAME)
        assertEquals(found, JarIdentities.parse(JarIdentities.format(found)))
        assertNull(JarIdentities.parse(JarIdentities.format(null)))
    }

    @Test
    fun `several hits are narrowed by the file name`() {
        val a = JarCoordinates("org.a", "lib", "1.0")
        val relocated = JarCoordinates("org.b", "lib-core", "1.0")
        assertEquals(a, IdentifyVendorJarsTask.choose(listOf(a, a), "lib-1.0.jar"))
        assertEquals(a, IdentifyVendorJarsTask.choose(listOf(relocated, a), "lib-1.0.jar"))
        assertNull(IdentifyVendorJarsTask.choose(listOf(a, JarCoordinates("org.c", "lib", "1.0")), "lib-1.0.jar"))
        assertNull(IdentifyVendorJarsTask.choose(emptyList(), "lib-1.0.jar"))
    }

    @Test
    fun `artifactory checksum and name search results become coordinates`() {
        val api = File(tmp, "artifactory/api/search").apply { mkdirs() }
        File(api, "checksum@sha1=abc").writeText(
            """{"results":[{"uri":"https://acme.jfrog.io/artifactory/api/storage/maven-remote-cache/org/example/example-time/6.0/example-time-6.0.jar"}]}"""
        )
        File(api, "artifact@name=acme-core-1.0.jar").writeText(
            """{"results":[{"uri":"https://acme.jfrog.io/artifactory/api/storage/libs-release/com/acme/acme-core/1.0/acme-core-1.0.jar"}]}"""
        )
        val search = ArtifactorySearch(File(tmp, "artifactory/maven-virtual").toURI().toString(), SearchHttp(null, null))
        assertEquals(listOf(JarCoordinates("org.example", "example-time", "6.0")), search.bySha1("abc"))
        assertEquals(listOf(JarCoordinates("com.acme", "acme-core", "1.0")), search.byFileName("acme-core-1.0.jar"))
        assertEquals(emptyList<JarCoordinates>(), search.bySha1("unknown"))
    }

    @Test
    fun `artifactory urls are recognised`() {
        assertEquals("https://acme.jfrog.io/artifactory", IdentifyRepository.artifactoryBase("https://acme.jfrog.io/artifactory/maven-virtual/"))
        assertEquals("https://artifactory.example.com/artifactory", IdentifyRepository.artifactoryBase("https://artifactory.example.com"))
        assertEquals(true, IdentifyRepository.isArtifactory("https://repo.acme.com/artifactory/libs"))
        assertEquals(true, IdentifyRepository.isArtifactory("https://acme.jfrog.io/libs"))
        assertEquals(false, IdentifyRepository.isArtifactory("https://repo.maven.apache.org/maven2"))
    }

    @Test
    fun `a rule beats a repository hit, a hit by sha1 or by name beats the manifest`() {
        val jar = File(tmp, "acme-platform-7.0.0.jar")
        SyntheticJars.write(jar, mapOf("com/acme/A.class" to SyntheticJars.clazz("com/acme/A")))
        val facts = VendorJarScanner.readFacts(jar)
        val rule = GroupRule(Regex("^(acme-[a-z]+)-(\\d.*)\\.jar$"), "com.acme.rule")
        val bySha1 = FoundIdentity(JarCoordinates("com.acme", "platform", "7.0.0"), JarIdentities.SHA1)
        val byName = bySha1.copy(source = JarIdentities.NAME)

        fun identify(rules: List<GroupRule>, found: FoundIdentity?) =
            VendorJarScanner.identify(jar, facts, "core", "lv.brain.vendor", "1.0", rules, found)

        assertEquals("com.acme.rule", identify(listOf(rule), bySha1).first.group)
        assertEquals("com.acme.rule", identify(listOf(rule), byName).first.group)
        assertEquals(bySha1.coordinates to VendorJarScanner.IDENTITY_REPOSITORY_SHA1, identify(emptyList(), bySha1))
        assertEquals(byName.coordinates to VendorJarScanner.IDENTITY_REPOSITORY_NAME, identify(emptyList(), byName))
        assertEquals(VendorJarScanner.IDENTITY_FILE_NAME, identify(emptyList(), null).second)
    }

    @Test
    fun `the machine cache keeps hits for good and forgets unknown jars after a week`() {
        val dir = File(tmp, "cache")
        val day = java.time.Duration.ofDays(1).toMillis()
        IdentifyCache(dir, "https://search.maven.org", now = 0).apply {
            put("aa", "org.a:a:1 sha1")
            put("bb", "-")
            save()
        }
        IdentifyCache(dir, "https://search.maven.org", now = 6 * day).apply {
            assertEquals("org.a:a:1 sha1", get("aa"))
            assertEquals("-", get("bb"))
            assertNull(get("cc"))
        }
        IdentifyCache(dir, "https://search.maven.org", now = 8 * day).apply {
            assertEquals("org.a:a:1 sha1", get("aa"))
            assertNull(get("bb"), "asked again after a week")
        }
        assertNull(IdentifyCache(dir, "https://acme.jfrog.io/artifactory", now = 0).get("aa"), "each repository has its own answers")
        assertNull(IdentifyCache(null, "x").apply { put("aa", "org.a:a:1 sha1"); save() }.get("zz"))
    }

    @Test
    fun `found jars become rule suggestions when their file name gives the same coordinates`() {
        val jars = listOf(
            "guava-33.0.0-jre.jar" to JarCoordinates("com.google.guava", "guava", "33.0.0-jre"),
            "failureaccess-1.0.2.jar" to JarCoordinates("com.google.guava", "failureaccess", "1.0.2"),
            "gson-2.11.0.jar" to JarCoordinates("com.google.code.gson", "gson", "2.11.0"),
            "platform-7.0.0.jar" to JarCoordinates("com.acme", "acme-platform", "7.0.0")
        )
        val lines = IdentifyVendorJarsTask.suggestedRules(jars, 3, GroupRule.OPEN_SOURCE)
        assertEquals(
            listOf(
                "vendor.rule.3=^(gson)-(\\d[^/]*)\\.jar$ -> com.google.code.gson open-source",
                "vendor.rule.4=^(failureaccess|guava)-(\\d[^/]*)\\.jar$ -> com.google.guava open-source"
            ),
            lines
        )
        val rule = GroupRule.parse("vendor.rule.4", lines[1].substringAfter('='))
        jars.take(2).forEach { (file, c) ->
            assertEquals(listOf(c.name, c.version), rule.regex.matchEntire(file)!!.groupValues.drop(1), file)
        }
    }
}
