/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.commonmark.ext.gfm.tables.TablesExtension
import static groovy.xml.XmlUtil.escapeXml

def pluginVersion = System.getProperty('site.version')
assert pluginVersion ==~ /[0-9]+[.][0-9]+[.][0-9]+(?:[-.][A-Za-z0-9.-]+)?/ : "Invalid site version: $pluginVersion"
def out = new File('build/pages')
if (out.exists() && !out.deleteDir()) throw new IOException("Cannot refresh $out")
out.mkdirs()
def repo = 'https://github.com/brain-lv/gradle-vendor-plugin'
def base = 'https://brain-lv.github.io/gradle-vendor-plugin/'
def search = [index:'Use a vendor SDK folder of JARs in Gradle', guide:'Gradle local JARs with no POM',
              errors:'Missing class in a vendor JAR in Gradle', comparison:'Gradle flatDir and transitive dependencies']
def primary = [index:'Home', why:'Why use it?', demo:'Demo', benchmarks:'Benchmarks', comparison:'Compare', guide:'Guides']
def secondary = [alignment:'Version alignment', 'maven-verification':'Compare JARs', dependabot:'Dependabot', inventory:'SBOM & licences', security:'Security', migration:'Migration',
                 managers:'Plan a pilot', errors:'Troubleshooting', support:'Support']
def pages = primary + secondary
def snapshot = new File(System.getProperty('docs.source'))
def contentDir = new File(snapshot,'content')
def generated = new File('build/docs-rendered')
def files = new File(snapshot,'assets').listFiles()
def sources = contentDir.listFiles().findAll { it.name.endsWith('.md') }.collectEntries { [(it.name):it] }
generated.listFiles().each { sources[it.name] = it }
sources.keySet().sort().each { name ->
    def slug = name.dropRight(3)
    if (!pages.containsKey(slug)) pages[slug] = slug.capitalize()
}
new File(snapshot,'data').eachFile { file -> new File(out,file.name).bytes = file.bytes }
def escape = { text -> escapeXml(text.toString()) }
def menu = { entries, current ->
    entries.collect { slug, label ->
        "<a href=\"${slug}.html\"" + (slug == current ? ' aria-current="page"' : '') + ">${escape(label)}</a>"
    }.join('')
}
files.findAll { it.name.endsWith('.png') || it.name in ['site.css','favicon.svg'] }.each {
    new File(out, it.name).bytes = it.bytes
}
def urls = pages.keySet().collect { "<url><loc>$base${it}.html</loc></url>" }.join('')
new File(out, 'sitemap.xml').text = '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">' + urls + '</urlset>'
def extensions = [TablesExtension.create()]
def parser = Parser.builder().extensions(extensions).build()
def renderer = HtmlRenderer.builder().sanitizeUrls(true).extensions(extensions).build()
def titles = [] as Set
def descriptions = [] as Set
def checkVersions = { content, doc ->
    (content =~ /\bid\s*\(?["']lv\.brain\.vendor-[a-z-]+["']\)?\s+version\s+["']([^"']+)["']/).each { match, version ->
        assert version == pluginVersion : "Stale plugin version in $doc: $match. Expected $pluginVersion"
    }
}
pages.each { slug, label ->
    def source = sources[slug + ".md"].text.replace('$repo', repo).replace('$pluginVersion', pluginVersion)
    checkVersions(source, slug)
    def title = escape(search[slug] ?: (source =~ /(?m)^# (.+)/)[0][1])
    def body = renderer.render(parser.parse(source))
    body = body.replaceAll(/href="([a-z0-9-]+)\.md(?=["#])/) { match, target -> "href=\"${target}.html" }
    def description = (body =~ /(?s)<p>(.+?)<\/p>/)[0][1].replaceAll(/<[^>]+>/, '').replace('"','&quot;').take(220)
    assert titles.add(title) && descriptions.add(description) : "Duplicate metadata on $slug"
    def levels = (body =~ /<h([1-6])>/).collect { it[1].toInteger() }
    assert levels.count(1) == 1 && levels.first() == 1 && levels.collate(2,1,false).every { a,b -> b <= a+1 } : "Invalid heading order on $slug"
    (body =~ /<img [^>]+>/).each { assert it =~ /alt="[^"]+"/ : "Missing image description on $slug" }
    def used = [:].withDefault { 0 }
    body = body.replaceAll(/<h([1-6])>(.*?)<\/h[1-6]>/) { all, level, titleText ->
        def key = titleText.replaceAll(/<[^>]+>|&[a-z]+;/,'').trim().toLowerCase(Locale.ROOT).replaceAll(/[^\p{L}\p{N} _-]/,'').replace(' ','-')
        def count = used[key]++
        def id = count ? "$key-$count" : key
        "<h$level id=\"$id\">$titleText</h$level>"
    }
    body = body.replace('<table>', '<div class="scroll" tabindex="0"><table>').replace('</table>', '</table></div>')
    new File(out, "${slug}.html").text = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} · Vendor SDK for Gradle</title>
<meta name="description" content="${description}">
<meta property="og:title" content="${title}">
<meta property="og:type" content="website">
<meta property="og:description" content="${description}">
<meta property="og:url" content="${base}${slug}.html">
<meta property="og:image" content="${base}report.png">
<meta property="og:image:alt" content="Sample inventory of the vendor API and Apache Commons libraries">
<link rel="icon" href="favicon.svg">
<link rel="stylesheet" href="site.css"></head>
<body class="${slug}"><a class="skip" href="#content">Skip to content</a>
<header><div class="wrap"><span class="brand"><b aria-hidden="true">V</b> Vendor SDK for Gradle</span>
<nav aria-label="Main">${menu(primary, slug)}</nav></div></header>
<main class="wrap" id="content"><div class="eyebrow">${slug == 'index' ? 'Gradle plugins for Java teams' : escape(label)}</div>
${body}</main>
<footer><div class="wrap"><strong>More guides</strong><nav aria-label="More">${menu(secondary, slug)}</nav>
<a href="${repo}">GitHub repository ↗</a></div></footer></body></html>"""
}

def checkHeading = { File target, String anchor, String link, origin ->
    def content = target.text.replaceAll(/(?ms)^```[^\n]*\n.*?^```[ \t]*$/, '')
    def headings = (content =~ /(?m)^#+ (.+)/).collect {
        it[1].trim().toLowerCase(Locale.ROOT).replaceAll(/[^\p{L}\p{N} _-]/,'').replace(' ','-')
    }
    assert anchor in headings : "Unknown heading $link in $origin"
}

pages.keySet().each { slug ->
    def html = new File(out, "${slug}.html").text
    (html =~ /(?:href|src)="([^"]+)"/).each { match, link ->
        if (link.startsWith('#') && html.contains("id=\"${link.substring(1)}\"")) return
        File target
        if (['blob','tree'].any { link.startsWith("$repo/$it/") }) {
            assert ['blob','tree'].any { link.startsWith("$repo/$it/main/") } : "Use the main branch for $link on $slug"
            def parts = link.split('/main/',2)[1].split('#',2)
            target = new File(parts[0])
            if (parts.size() == 2 && target.isFile()) {
                checkHeading(target, parts[1], link, slug)
            }
        } else if (link.startsWith('https://')) return
        else {
            def parts = link.split('#',2)
            target = parts[0] ? new File(out,parts[0]) : new File(out,slug+'.html')
            if (parts.size() == 2 && target.isFile()) assert target.text.contains("id=\"${parts[1]}\"") : "Missing $link on $slug"
        }
        assert target.exists() : "Broken link $link on $slug"
    }
}
def docs = new File('.').listFiles().findAll { it.name.endsWith('.md') } + new File('.github').listFiles().findAll { it.name.endsWith('.md') }
new File('samples').eachDir { dir ->
    def readme = new File(dir,'README.md')
    if (readme.exists()) docs << readme
}
docs.each { doc ->
    (doc.text =~ /\]\(([^ )]+)\)/).each { match, link ->
        if (link.startsWith(base)) {
            def fields = link.substring(base.size()).split('#',2)
            def page = new File(out,fields[0] ?: 'index.html')
            assert page.isFile() && (fields.size() == 1 || page.text.contains("id=\"${fields[1]}\"")) : "Broken Pages link $link in $doc"
            return
        }
        if (link.contains(':')) return
        def parts = link.split('#', 2)
        def target = parts[0] ? new File(doc.absoluteFile.parentFile, parts[0]) : doc
        assert target.exists() : "Broken link $link in $doc"
        if (parts.size() == 2 && target.isFile()) checkHeading(target, parts[1], link, doc)
    }
    checkVersions(doc.text, doc)
}
println "Checked ${pages.size()} pages and local Markdown paths"

new File('build/site-version.txt').text = pluginVersion + '\n'
