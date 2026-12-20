/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

// Read untrusted documentation as data. Never execute scripts from the docs branch.
def props = new Properties()
new File('gradle/version.properties').withInputStream { props.load(it) }
def version = props.pluginVersion
def ref = props.documentationRef
def pin = props.documentationCommit
assert ref == "docs/${version.tokenize('.').take(2).join('.')}" && ref ==~ /docs\/[0-9]+\.[0-9]+/ : "Invalid documentationRef for $version"
assert pin ==~ /[0-9a-f]{40}/ : 'Set documentationCommit to a full commit ID in gradle/version.properties'
def out = new File('build/documentation').absoluteFile
def preview = System.getProperty('docs.dir')
def source = preview ? new File(preview) : out
if (!preview) {
    def cache = new File('build/docs.git').absoluteFile
    def git = { List cmd, boolean probe = false ->
        def process = new ProcessBuilder((['git'] + cmd)*.toString()).redirectErrorStream(true).start()
        def log = process.inputStream.getText('UTF-8')
        if (probe) return process.waitFor() == 0
        if (process.waitFor()) throw new IllegalStateException("Cannot fetch $ref at $pin. Check the branch and network.\n$log")
        log.trim()
    }
    def repo = ["--git-dir=$cache"]
    if (!cache.exists()) git(['init','--bare',cache.path])
    def contains = { List options, String branch ->
        git(options + ['merge-base','--is-ancestor',pin,branch],true)
    }
    def branch = "refs/heads/$ref".toString()
    if (!contains(repo,branch)) {
        def local = [branch,"refs/remotes/origin/$ref"].find { contains([],it.toString()) }
        if (!local && Boolean.getBoolean('tools.offline')) {
            throw new IllegalStateException("Missing offline docs $pin. Fetch $ref or run ./gradlew docsFetch online first.")
        }
        def remote = local ? new File('.').canonicalPath : 'https://github.com/brain-lv/gradle-vendor-plugin.git'
        git(repo + ['fetch','--no-tags','--no-recurse-submodules',remote,"+${local ?: branch}:$branch"])
    }
    assert contains(repo,branch) : "Pinned documentationCommit $pin must belong to $ref"
    def entries = git(repo + ['ls-tree','-r',pin]).readLines()
    entries.each { line ->
        assert line ==~ /100644 blob [a-f0-9]+\t((assets|content|data)\/[a-zA-Z0-9_.-]+|version.properties|LICENSE|README.md|REUSE.toml)/ : "Unexpected documentation entry $line"
    }
    if (out.exists() && !out.deleteDir()) throw new IOException("Cannot refresh $out")
    out.mkdirs()
    git(['-C',out.path] + repo + ["--work-tree=$out",'restore',"--source=$pin",'--worktree','--','.'])
}
def manifest = new Properties()
new File(source,'version.properties').withInputStream { manifest.load(it) }
assert manifest.pluginVersion == version : "Documentation version ${manifest.pluginVersion} does not match plugin $version"
println preview ? "Local preview only: $source" : "Verified $ref at $pin for $version"
