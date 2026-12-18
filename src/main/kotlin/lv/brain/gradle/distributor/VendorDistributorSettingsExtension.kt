/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import lv.brain.gradle.core.CategoryRule
import lv.brain.gradle.core.GroupRule
import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import java.io.File
import javax.inject.Inject

class ModuleFixes internal constructor(private val fixes: DependencyFixesSpec, private val name: String) {
    fun dependsOn(vararg targets: String) = fixes.add(*targets.map { "$name->$it" }.toTypedArray())
    fun exclude(vararg targets: String) = fixes.remove(*targets.map { "$name->$it" }.toTypedArray())
}

class LibraryRule {
    var group: String = ""
    var license: String? = null
    var privateLibrary: Boolean = false
}

// Plain nested DSL objects are not decorated by Gradle. Delegate Groovy blocks
// explicitly, keeping the caller's closure unchanged.
private fun <T : Any> nested(block: groovy.lang.Closure<*>): Action<T> = Action {
    val copy = block.rehydrate(this, block.owner, block.thisObject)
    copy.resolveStrategy = groovy.lang.Closure.DELEGATE_FIRST
    if (copy.maximumNumberOfParameters == 0) copy.call() else copy.call(this)
}

class LibraryRules internal constructor(private val rules: GroupRulesSpec) {
    fun match(pattern: String, configure: groovy.lang.Closure<*>) = match(pattern, nested<LibraryRule>(configure))

    fun match(pattern: String, configure: Action<in LibraryRule>) {
        val spec = LibraryRule()
        configure.execute(spec)
        require(pattern.isNotBlank() && '/' !in pattern && spec.group.isNotBlank()) {
            "libraries.match requires a filename pattern and a group."
        }
        val regex = pattern.split('*').joinToString(".*") { Regex.escape(it) }
        rules.file(regex, spec.group, if (spec.privateLibrary) "vendor-private" else null, spec.license)
    }
}

class DeliveryPolicy internal constructor(val strict: Property<Boolean>, private val denied: MutableList<String>) {
    fun denyLicenses(vararg patterns: String) {
        denied.addAll(patterns)
    }
}

/**
 * Selects the jars of one category inside `vendorDistributor { category("<name>") { ... } }`.
 *
 * Each category becomes a bundle that consumers add with `vendor.bundle("<name>")`.
 *
 * @property name the category name; it is also the name of the published bundle.
 */
open class CategorySpec(val name: String) {
    internal val patterns = mutableListOf<String>()

    /**
     * Adds jars to this category by Ant-style patterns relative to the vendor directory.
     *
     * A pattern that names a directory (`client/lib` or `client/lib/`) selects every jar below it, and a leading
     * `<vendor dir name>/` is accepted. A jar belongs to the first category whose pattern matches it; only jars matched
     * by some category are packaged; `include("**")` makes a category that takes every jar the others leave.
     *
     * ```kotlin
     * category("client") { include("client/lib", "shared/client-api.jar") }
     * ```
     *
     * @param globs one or more Ant-style patterns (`*`, `**`, `?`).
     */
    fun include(vararg globs: String) {
        patterns.addAll(globs)
    }
}

/**
 * Selects the files of the vendor folder that go into a distribution ZIP, inside
 * `vendorDistributor { distributionZip { ... } }` or `slimDistributionZip { ... }`.
 *
 * The generated `ivy/` folder, the module graph and every jar of a category are always packaged.
 */
open class ZipContentSpec {
    internal val includes = mutableListOf<String>()
    internal val excludes = mutableListOf<String>()

    /**
     * Packages the files matching these Ant-style patterns, relative to the vendor directory. `*` alone means every file.
     *
     * @param patterns one or more patterns (`*`, `**`, `?`).
     */
    fun include(vararg patterns: String) {
        includes.addAll(patterns)
    }

    /**
     * Leaves out the files matching these Ant-style patterns, even when an include matches them.
     *
     * @param patterns one or more patterns (`*`, `**`, `?`).
     */
    fun exclude(vararg patterns: String) {
        excludes.addAll(patterns)
    }
}

/**
 * Fixes to the dependencies the plugin finds between the jars, inside `vendorDistributor { dependencies { ... } }`. The
 * same as `vendor.dependencies.ignore`, `vendor.dependencies.add` and `vendor.dependencies.remove`.
 */
open class DependencyFixesSpec {
    internal val ignores = mutableListOf<String>()
    internal val adds = mutableListOf<String>()
    internal val removes = mutableListOf<String>()

    /**
     * Classes, packages and jars the dependency check ignores: they create no dependency, and no dependency on the jar
     * that holds them. An entry with `/` or ending in `.jar` is a jar (a path prefix in the vendor directory, such as
     * `client/lib/legacy-`, or an Ant-style pattern); any other entry is a class or package (`com.vendor.shaded`,
     * `com.*.internal.**`).
     */
    fun ignore(vararg entries: String) {
        ignores.addAll(entries)
    }

    /** Dependencies added to the found ones, as `from->to` with the module names of `module-dependencies.json`. */
    fun add(vararg entries: String) {
        adds.addAll(entries)
    }

    /** Found dependencies that are dropped, as `from->to` with the module names of `module-dependencies.json`. */
    fun remove(vararg entries: String) {
        removes.addAll(entries)
    }

    fun module(name: String, configure: groovy.lang.Closure<*>) = module(name, nested<ModuleFixes>(configure))

    fun module(name: String, configure: Action<in ModuleFixes>) {
        configure.execute(ModuleFixes(this, name))
    }
}

/**
 * The group rules of `vendorDistributor { rules { ... } }`: they give jars without Maven metadata their group, like
 * `vendor.rule.<n>` lines, and are tried in the order they are written, before the `vendor.rule.<n>` lines.
 *
 * ```kotlin
 * rules {
 *     file("""^(spring-[a-z-]+)-(\d.*)\.jar$""", "org.springframework", "open-source")
 *     packages(listOf("com.acme.engine", "com.acme.util"), "com.acme", "vendor-private")
 *     packages("org.example", "org.example")
 * }
 * ```
 *
 * The origin is optional: `open-source`, `vendor-public` or `vendor-private` (see `vendor.rule.<n>`).
 */
open class GroupRulesSpec {
    internal val rules = mutableListOf<GroupRule>()

    /**
     * A rule on the file name: group 1 of [regex] is the name, group 2 (optional) the version.
     *
     * @param regex matched against the whole file name, such as `^(spring-[a-z-]+)-(\d.*)\.jar$`.
     */
    @JvmOverloads
    fun file(regex: String, group: String, origin: String? = null, license: String? = null) {
        rules += parse("file(\"$regex\", ...)", "$regex -> ${target(group, origin, license)}")
    }

    /**
     * A rule on the packages of the classes: it takes every jar with a class in one of [packages] or below them. The
     * name and version come from the file name.
     */
    @JvmOverloads
    fun packages(packages: List<String>, group: String, origin: String? = null, license: String? = null) {
        rules += parse("packages(${packages.joinToString()}, ...)", "${GroupRule.PACKAGE_PREFIX}${packages.joinToString(",")} -> ${target(group, origin, license)}")
    }

    /** [packages] for one package. */
    @JvmOverloads
    fun packages(pkg: String, group: String, origin: String? = null, license: String? = null) = packages(listOf(pkg), group, origin, license)

    /** A rule written as a `vendor.rule.<n>` value: `<regex> -> <group> [origin]` or `package:<packages> -> <group> [origin]`. */
    fun add(rule: String) {
        rules += parse("add(\"$rule\")", rule)
    }

    private fun target(group: String, origin: String?, license: String?) =
        group.trim() + (origin?.let { " ${it.trim()}" } ?: "") + (license?.let { " license=${it.trim()}" } ?: "")

    private fun parse(where: String, raw: String): GroupRule =
        runCatching { GroupRule.parse("rules { $where }", raw) }.getOrElse { throw org.gradle.api.GradleException(it.message ?: "Invalid rule $where", it) }
}

/**
 * The `vendorDistributor { }` block in `settings.gradle(.kts)`, added by the `lv.brain.vendor-distributor` plugin.
 *
 * Every `vendor.*` key can be given here with [property]; the most used ones also have a typed property. A typed
 * property that is set wins over everything else; `property(...)` entries win over `vendor.local.properties` and
 * `vendor.properties`, but not over `-P`, `-D` or environment variables.
 *
 * ```kotlin
 * vendorDistributor {
 *     compilePackages.add("com.vendor")
 *     category("client") { include("client/lib") }
 *     category("server") { include("server/lib") }
 *     property("vendor.publish.url", "https://repo.acme.com/vendor")
 * }
 * ```
 */
open class VendorDistributorSettingsExtension @Inject constructor(objects: ObjectFactory) {
    val version: Property<String> = objects.property(String::class.java)
    internal val denied = mutableListOf<String>()

    fun bundle(name: String, configure: Action<in CategorySpec>) = category(name, configure)

    fun libraries(configure: Action<in LibraryRules>) = configure.execute(LibraryRules(groupRules))

    fun checks(configure: Action<in DeliveryPolicy>) = configure.execute(DeliveryPolicy(strict, denied))
    /**
     * Whether smaller `-slim.jar` copies of the jars are generated for compilation.
     * The original jars are still used at runtime and in tests. Defaults to `vendor.slimJars`, otherwise `false`.
     */
    val slimJars: Property<Boolean> = objects.property(Boolean::class.java)
    /**
     * The directory that holds the vendor jars. Defaults to `vendor.dir`, otherwise `<root>/vendor`.
     * The generated Ivy repository is written to its `ivy/` subdirectory.
     */
    val vendorDir: Property<File> = objects.property(File::class.java)

    /**
     * Package prefixes (`com.vendor`) of the jars that consumers compile against.
     *
     * Every other jar is only on the runtime classpath, except jars that the public API of a compile jar needs.
     * When empty, every jar is a compile jar. Defaults to `vendor.compilePackages`.
     */
    val compilePackages: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * How hidden a member of a compile package class may be and still put the jars its signature uses on the compile
     * classpath: `public`, `protected`, `package` (package-private) or `private`. Defaults to `vendor.compileVisibility`,
     * otherwise `package` (public, protected and package-private members).
     */
    val compileVisibility: Property<String> = objects.property(String::class.java)

    /**
     * The Java version (`org.gradle.jvm.version`) a module declares when its classes need different ones, as a jar built
     * for Java 8 that carries a few classes for Java 22: `main` (the version most classes need), `lowest`, `highest`
     * (the newest class), `off` (none) or a version number. Defaults to `vendor.jvmVersion`, otherwise `main`.
     */
    val jvmVersion: Property<String> = objects.property(String::class.java)

    /**
     * The same choice as [jvmVersion] for single modules, by module name (`jvmVersions.put("jline", "8")`). Defaults to
     * the `vendor.jvmVersion.<module>` entries.
     */
    val jvmVersions: MapProperty<String, String> = objects.mapProperty(String::class.java, String::class.java)

    /**
     * Whether and where jars without Maven metadata are identified by their SHA-1, and then their file name: `off`,
     * `central` (Maven Central's search), `settings` (the first Artifactory repository of `settings.gradle(.kts)`) or
     * the URL of an Artifactory. Defaults to `vendor.identify`, otherwise `off`.
     */
    val identify: Property<String> = objects.property(String::class.java)

    /** When `true`, every check fails the build instead of warning. Defaults to `vendor.strict`, otherwise `false`. */
    val strict: Property<Boolean> = objects.property(Boolean::class.java)

    /**
     * The checks that do not run: `missingClasses`, `jpms`, `licenses`, `pom`, `maven`. Defaults to `vendor.checks.off`.
     */
    val checksOff: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Folders and files of the vendor directory that are never scanned or packaged, as Ant-style patterns or folder
     * names (`tools`, `**` + `/test-data`). The generated `ivy/`, a top-level `build/` and hidden folders such as
     * `.gradle` are always left out. Defaults to `vendor.exclude`.
     */
    val exclude: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Classes and packages (`com.vendor.jdk22`, `com.vendor.Old*`) that are not seen: they make no dependency and no
     * dependency on their jar, the missing class check skips them, and they do not count for the Java version of their
     * jar. They are still packaged. Defaults to `vendor.ignore`.
     */
    val ignore: ListProperty<String> = objects.listProperty(String::class.java)

    /**
     * Required: the group of the bundles consumers depend on (`<group>.bundle:<category>:<version>`) and of the
     * distribution. Defaults to `vendor.group`.
     */
    val group: Property<String> = objects.property(String::class.java)

    /**
     * Required: the base group of the jars whose group could not be recovered (no pom, rule, search hit or group in the
     * manifest); they become `<jarGroup>.<category>:<name>:<version>`. Defaults to `vendor.jarGroup`.
     */
    val jarGroup: Property<String> = objects.property(String::class.java)

    /**
     * Which distribution ZIPs are built: `full` (`vendor-sdk-<version>.zip`, the default), `slim`
     * (`vendor-sdk-<version>-slim.zip`, only the jars of a category, the generated `ivy/` folder and the files of
     * [slimDistributionZip]) or `both`. Defaults to `vendor.zip`.
     */
    val zip: Property<String> = objects.property(String::class.java)

    /**
     * Whether the code of jars that carry a `pom.xml` is compared with the `pom.xml`: `off`, `warn` (names each vendor
     * jar their code uses but their `pom.xml` does not list) or `add` (also adds those dependencies).
     * `true` and `false` mean `warn` and `off`. Defaults to `vendor.pomCheck`, otherwise `off`.
     */
    val pomCheck: Property<String> = objects.property(String::class.java)

    /**
     * When `true`, the `lv.brain.vendor-patcher` plugin is applied to the root project and the numbered patches of
     * [patchesDir] are applied to a copy of the vendor folder (`build/vendor-patched/<name>`) before anything is
     * scanned or packaged. Defaults to `vendor.patcher`, otherwise `false`.
     */
    val patcher: Property<Boolean> = objects.property(Boolean::class.java)

    /** The folder with the numbered patch files. Defaults to `vendor.patchesDir`, otherwise `<root>/internal-patches`. */
    val patchesDir: Property<File> = objects.property(File::class.java)

    internal val zipContent = ZipContentSpec()
    internal val slimZipContent = ZipContentSpec()
    internal val dependencyFixes = DependencyFixesSpec()
    internal val rules = mutableListOf<CategoryRule>()
    internal val groupRules = GroupRulesSpec()
    internal val properties = linkedMapOf<String, String>()
    internal var customClassifier: CategoryClassifier? = null

    /**
     * Sets any `vendor.*` key, as a line of `vendor.properties` would: `property("vendor.publish.url", "https://...")`.
     * The value wins over `vendor.local.properties` and `vendor.properties`; `-P`, `-D` and environment variables win
     * over it.
     *
     * @param key the key, `vendor.` included.
     * @param value the value as `vendor.properties` would write it; lists are comma separated.
     */
    fun property(key: String, value: Any) {
        require(key.startsWith("vendor.")) { "vendorDistributor.property('$key', ...): the key must start with 'vendor.'." }
        properties[key] = when (value) {
            is Iterable<*> -> value.joinToString(",")
            is File -> value.path
            else -> value.toString()
        }
    }

    /**
     * Declares a category and selects its jars.
     *
     * ```kotlin
     * category("client") { include("client/lib") }      // Kotlin DSL
     * category('client') { include 'client/lib' }        // Groovy DSL
     * ```
     *
     * Can be called several times; categories are matched in the order they are declared, and a catch-all category
     * (`include("**")`) only after all others.
     *
     * @param name the category name, used as the bundle name (`vendor.bundle("<name>")`).
     * @param configure selects the jars of the category, see [CategorySpec.include].
     */
    fun category(name: String, configure: Action<in CategorySpec>) {
        val spec = CategorySpec(name)
        configure.execute(spec)
        rules.add(CategoryRule(name, spec.patterns.toList()))
    }

    /**
     * Group rules for jars without Maven metadata, tried in the order written and before the `vendor.rule.<n>` lines:
     *
     * ```kotlin
     * rules {
     *     file("""^(spring-[a-z-]+)-(\d.*)\.jar$""", "org.springframework", "open-source")
     *     packages(listOf("com.acme.engine", "com.acme.util"), "com.acme", "vendor-private")
     * }
     * ```
     *
     * @param configure the rules, see [GroupRulesSpec].
     */
    fun rules(configure: Action<in GroupRulesSpec>) {
        configure.execute(groupRules)
    }

    /**
     * Fixes the dependencies the plugin finds: `dependencies { ignore("com.vendor.shaded"); add("app->extra") }`.
     *
     * @param configure the fixes, see [DependencyFixesSpec].
     */
    fun dependencies(configure: Action<in DependencyFixesSpec>) {
        configure.execute(dependencyFixes)
    }

    /**
     * Selects the files of the vendor folder packaged into `vendor-sdk-<version>.zip`. Without includes every file is
     * packaged; defaults to `vendor.zip.include`.
     *
     * ```kotlin
     * distributionZip { include("client", "server", "docs"); exclude("docs/internal") }
     * ```
     *
     * @param configure selects the files, see [ZipContentSpec].
     */
    fun distributionZip(configure: Action<in ZipContentSpec>) {
        configure.execute(zipContent)
    }

    /**
     * Selects further files packaged into `vendor-sdk-<version>-slim.zip` (see [zip]); without includes it holds no
     * other files. Defaults to `vendor.zip.slimInclude`.
     *
     * @param configure selects the files, see [ZipContentSpec].
     */
    fun slimDistributionZip(configure: Action<in ZipContentSpec>) {
        configure.execute(slimZipContent)
    }

    /**
     * Assigns categories by code instead of (or in addition to) [category] includes.
     *
     * The function gets the path of each jar relative to the vendor directory and the jar file, and returns the
     * category name, or `null` to leave the jar to the include patterns. A build that uses a classifier cannot be stored
     * in the configuration cache, and `resolveVendorModules` then always runs.
     *
     * @param fn the classifier, see [CategoryClassifier].
     */
    fun classifier(fn: CategoryClassifier) {
        customClassifier = fn
    }
}
