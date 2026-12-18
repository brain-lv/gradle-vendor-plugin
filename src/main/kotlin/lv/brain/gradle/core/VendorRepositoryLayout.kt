/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.core

import org.gradle.api.GradleException
import org.gradle.api.artifacts.dsl.RepositoryHandler
import java.io.File
import java.net.URI
import java.util.Properties
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

internal object VendorRepositoryLayout {
    const val IVY_DIR = "ivy"

    const val LAYOUT_FILE = "vendor-layout.properties"

    const val PLUGINS_FILE = "vendor-plugins.json"

    const val LAYOUT_VERSION = 2

    const val IVY_PATTERN = "$IVY_DIR/[organisation]/[module]-[revision]/ivy-[revision].xml"
    const val ARTIFACT_PATTERN = "$IVY_DIR/[organisation]/[module]-[revision]/[artifact]-[revision](-[classifier]).[ext]"

    const val UP_TO_VENDOR_ROOT = "../../../"

    /**
     * The attribute of the api variant that holds the original jar of a module with a slim compile jar. Consumers
     * that do not ask for it get the slim jar: Gradle prefers the variant without extra attributes.
     */
    const val CLASSES_ATTRIBUTE = "lv.brain.vendor.classes"

    /** The value of [CLASSES_ATTRIBUTE] that selects the original jar for compiling. */
    const val CLASSES_FULL = "full"

    /** The name of the api variant with the original jar. */
    const val FULL_API_VARIANT = "vendorFullApiElements"

    /** The suffix of the group of the category bundles: `<vendor.group>.bundle`. */
    const val BUNDLE_SUFFIX = ".bundle"

    /**
     * The group of the category bundles of the distribution in [vendorRoot] (`<vendor.group>.bundle`), read from its
     * `ivy` folder, or `null` when it has none or more than one.
     */
    fun bundleGroup(vendorRoot: File): String? =
        File(vendorRoot, IVY_DIR).listFiles { f -> f.isDirectory && f.name.endsWith(BUNDLE_SUFFIX) }
            ?.singleOrNull()?.name

    fun moduleDirPath(group: String, module: String, version: String): String = "$IVY_DIR/$group/$module-$version"

    fun rootUri(vendorRoot: File): URI = URI(vendorRoot.toURI().toString().trimEnd('/') + "/")

    fun RepositoryHandler.addVendorIvyRepository(repositoryName: String, vendorRoot: File, onlyModules: List<String>? = null) {
        ivy {
            name = repositoryName
            url = rootUri(vendorRoot)
            if (onlyModules != null) {
                content {
                    onlyModules.forEach { coordinate -> includeModule(coordinate.substringBefore(':'), coordinate.substringAfter(':')) }
                }
            }
            patternLayout {
                ivy(IVY_PATTERN)
                artifact(ARTIFACT_PATTERN)
            }
            metadataSources {
                gradleMetadata()
                ivyDescriptor()
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun plugins(vendorRoot: File): Map<String, String> {
        val file = File(File(vendorRoot, IVY_DIR), PLUGINS_FILE)
        if (!file.isFile) return emptyMap()
        return (groovy.json.JsonSlurper().parse(file) as? Map<String, Any?>).orEmpty()
            .mapNotNull { (id, coordinates) -> (coordinates as? String)?.let { id to it } }
            .toMap(sortedMapOf())
    }

    fun moduleCoordinates(vendorRoot: File): Set<String> =
        modules(vendorRoot).mapTo(LinkedHashSet()) { "${it.group}:${it.artifact}" }

    fun modules(
        vendorRoot: File,
        onDependencies: ((VendorModuleRef, List<VendorModuleRef>) -> Unit)? = null
    ): List<VendorModuleRef> {
        fun dirs(parent: File): List<File> = parent.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty()
        val builder = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }.newDocumentBuilder()
        val result = ArrayList<VendorModuleRef>()
        for (group in dirs(File(vendorRoot, IVY_DIR))) {
            for (moduleDir in dirs(group)) {
                val descriptor = moduleDir.listFiles { f -> f.isFile && f.name.startsWith("ivy-") && f.name.endsWith(".xml") }
                    ?.minByOrNull { it.name } ?: continue
                val info = runCatching {
                    builder.parse(descriptor).documentElement.getElementsByTagName("info").item(0) as? org.w3c.dom.Element
                }.getOrNull() ?: continue
                val org = info.getAttribute("organisation")
                val name = info.getAttribute("module")
                val rev = info.getAttribute("revision")
                if (org.isEmpty() || name.isEmpty() || rev.isEmpty()) continue
                val module = VendorModuleRef(org, name, rev)
                result.add(module)
                if (onDependencies != null) {
                    val deps = info.ownerDocument.getElementsByTagName("dependency")
                    onDependencies(module, List(deps.length) { index ->
                        val dep = deps.item(index) as org.w3c.dom.Element
                        VendorModuleRef(dep.getAttribute("org"), dep.getAttribute("name"), dep.getAttribute("rev"))
                    })
                }
            }
        }
        return result.sortedWith(compareBy({ it.group }, { it.artifact }, { it.version }))
    }
}

internal data class VendorLayout(
    val compileSplit: Boolean,
    val layoutVersion: Int? = null,
    val fileNameIdentity: List<String> = emptyList()
) {
    companion object {
        fun file(vendorRoot: File): File = File(File(vendorRoot, VendorRepositoryLayout.IVY_DIR), VendorRepositoryLayout.LAYOUT_FILE)

        fun read(vendorRoot: File): VendorLayout {
            val file = file(vendorRoot)
            if (!file.isFile) return VendorLayout(compileSplit = false)
            val props = Properties().apply { file.inputStream().use { load(it) } }
            return VendorLayout(
                compileSplit = props.getProperty("compileSplit")?.trim().equals("true", ignoreCase = true),
                layoutVersion = props.getProperty("layoutVersion")?.trim()?.toIntOrNull(),
                fileNameIdentity = props.getProperty("fileNameIdentity").orEmpty().split(',').map { it.trim() }.filter { it.count { c -> c == ':' } == 2 }
            )
        }

        fun requireCurrent(vendorRoot: File) {
            val found = read(vendorRoot).layoutVersion
            if (found == VendorRepositoryLayout.LAYOUT_VERSION) return
            val what = if (found == null) "an older distributor" else "a distributor with repository layout $found"
            throw GradleException(
                "The vendor distribution in $vendorRoot was built by $what; this plugin needs repository layout " +
                    "${VendorRepositoryLayout.LAYOUT_VERSION}. Rebuild the distribution with the new distributor " +
                    "(the same plugin version as the consumer, task packageVendorDistribution) and publish it again."
            )
        }
    }
}
