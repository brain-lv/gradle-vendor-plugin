/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

import lv.brain.artifact.ArtifactCoordinates;
import lv.brain.artifact.ArtifactRecognizer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;

class RecognizerCheck {
    static File jar(Path dir, String name, Map<String, String> contents) throws IOException {
        var path = dir.resolve(name);
        try (var out = new JarOutputStream(Files.newOutputStream(path))) {
            for (var entry : contents.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return path.toFile();
    }

    static void expect(ArtifactCoordinates actual, String group, String artifact, String version) {
        if (!Objects.equals(group, actual.group()) || !artifact.equals(actual.artifact())
                || !Objects.equals(version, actual.version())) throw new AssertionError(actual);
    }

    public static void main(String[] args) throws IOException {
        var dir = Files.createDirectories(Path.of(args[0]));
        var spring = jar(dir, "spring-security-config-6.3.1.jar", Map.of("org/springframework/security/config/Example.class", ""));
        expect(ArtifactRecognizer.identify(spring), "org.springframework.security", "spring-security-config", "6.3.1");
        if (!"catalogue".equals(ArtifactRecognizer.inspect(spring).source())) throw new AssertionError("Catalogue is missing");
        var renamed = jar(dir, "renamed-9.jar", Map.of("META-INF/maven/demo/api/pom.properties",
            "groupId=demo\nartifactId=api\nversion=1.2\n"));
        expect(ArtifactRecognizer.identify(renamed), "demo", "api", "1.2");
        var pom = jar(dir, "library.jar", Map.of("META-INF/maven/demo/helper/pom.xml",
            "<project><parent><groupId>demo</groupId><version>3</version></parent><artifactId>helper</artifactId></project>"));
        expect(ArtifactRecognizer.identify(pom), "demo", "helper", "3");
        var manifest = jar(dir, "client.jar", Map.of("META-INF/MANIFEST.MF",
            "Manifest-Version: 1.0\nBundle-License: Apache License 2.0\nImplementation-Title: client\nImplementation-Version: 2\nAutomatic-Module-Name: org.example.client\n\n"));
        expect(ArtifactRecognizer.identify(manifest), "org.example", "client", "2");
        var plain = jar(dir, "my-sdk-1.0-rc1.jar", Map.of());
        expect(ArtifactRecognizer.identify(plain), null, "my-sdk", "1.0-rc1");
        expect(ArtifactRecognizer.identify(plain, null, null, List.of("(my-sdk)-(.+)\\.jar -> demo")), "demo", "my-sdk", "1.0-rc1");
        remoteChecks(dir, plain, renamed, manifest);
        var bare = jar(dir, "unknown.jar", Map.of());
        expect(ArtifactRecognizer.identify(bare), null, "unknown", null);
        expect(ArtifactRecognizer.identify(bare, "my.group", "9"), "my.group", "unknown", "9");
        Files.writeString(bare.toPath(), "invalid archive");
        try {
            ArtifactRecognizer.identify(bare);
            throw new AssertionError("Corrupt archive accepted");
        } catch (java.util.zip.ZipException expected) {
            System.out.println("Standalone recognition checks passed.");
        }
    }

    static void remoteChecks(Path dir, File plain, File renamed, File manifest) throws IOException {
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var headers = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var uri = exchange.getRequestURI();
                requests.add(uri.getPath() + "?" + java.net.URLDecoder.decode(uri.getRawQuery(), java.nio.charset.StandardCharsets.UTF_8));
                headers.add(exchange.getRequestHeaders().getFirst("Authorization"));
                String reply;
                int status = 200;
                if (uri.getPath().startsWith("/missing/")) {
                    status = 404;
                    reply = "";
                } else if (uri.getPath().startsWith("/denied/")) {
                    status = 403;
                    reply = "";
                } else if (uri.getPath().startsWith("/redirect/")) {
                    status = 302;
                    exchange.getResponseHeaders().set("Location", "/other");
                    reply = "";
                } else if (uri.getPath().startsWith("/bad/")) {
                    reply = "<html>Sign in</html>";
                } else if (uri.getPath().startsWith("/central/")) {
                    reply = "{\"response\":{\"docs\":[{\"g\":\"remote\",\"a\":\"client\",\"v\":\"7\"}]}}";
                } else if (uri.getPath().endsWith("/solrsearch/select")) {
                    reply = uri.getQuery().startsWith("q=1:") ? "{\"response\":{\"docs\":[]}}" :
                        "{\"response\":{\"docs\":[{\"g\":\"central\",\"a\":\"my-sdk\",\"v\":\"1.0-rc1\"}]}}";
                } else {
                    reply = uri.getPath().endsWith("/checksum") ? "{\"results\":[]}" :
                        "{\"results\":[{\"uri\":\"https://example.invalid/artifactory/api/storage/proxy/org/acme/my-sdk/1.0-rc1/my-sdk-1.0-rc1.jar\"}]}";
                }
                var bytes = reply.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var url = "http://127.0.0.1:" + server.getAddress().getPort();
            var file = dir.resolve("recognizer.properties");
            Files.writeString(file, "vendor.identify=central\nvendor.identify.url=" + url + "/central\n");
            var central = ArtifactRecognizer.configured(file.toFile());
            expect(central.identify(renamed), "demo", "api", "1.2");
            var settings = new Properties();
            settings.setProperty("vendor.identify", "central");
            settings.setProperty("vendor.identify.url", url);
            settings.setProperty("vendor.rule.1", "(my-sdk)-(.+)[.]jar -> local");
            expect(ArtifactRecognizer.configured(settings).identify(plain), "local", "my-sdk", "1.0-rc1");
            assert requests.isEmpty();
            settings.setProperty("vendor.maven.excludeLicenses", "Apache-*");
            expect(ArtifactRecognizer.configured(settings).identify(manifest), "org.example", "client", "2");
            assert requests.isEmpty();
            settings.remove("vendor.maven.excludeLicenses");
            expect(central.identify(manifest), "remote", "client", "7");
            assert requests.get(0).matches("/central/solrsearch/select[?]q=1:\"[a-f0-9]{40}\"&rows=20&wt=json");
            settings.remove("vendor.rule.1");
            for (var pattern : List.of("my-*.jar", "*:my-sdk", "org.example:*")) {
                settings.setProperty("vendor.maven.exclude", pattern);
                expect(ArtifactRecognizer.configured(settings).identify(plain), null, "my-sdk", "1.0-rc1");
                assert requests.size() == 1;
            }
            settings.remove("vendor.maven.exclude");
            expect(ArtifactRecognizer.configured(settings).identify(plain), "central", "my-sdk", "1.0-rc1");
            assert requests.get(2).contains("a:\"my-sdk\" AND v:\"1.0-rc1\"");
            settings.setProperty("vendor.identify.byName", "false");
            expect(ArtifactRecognizer.configured(settings).identify(plain), null, "my-sdk", "1.0-rc1");
            assert requests.size() == 4;
            settings.clear();
            settings.setProperty("vendor.identify", "artifactory");
            settings.setProperty("vendor.identify.url", url + "/artifactory/proxy");
            settings.setProperty("vendor.identify.repository", "proxy");
            settings.setProperty("vendor.identify.password", "fixture");
            expect(ArtifactRecognizer.configured(settings).identify(plain), "org.acme", "my-sdk", "1.0-rc1");
            assert requests.get(4).startsWith("/artifactory/api/search/checksum?sha1=");
            assert requests.get(5).equals("/artifactory/api/search/artifact?name=my-sdk-1.0-rc1.jar&repos=proxy");
            assert headers.get(4).equals("Bearer fixture");
            settings.setProperty("vendor.identify.username", "tester");
            expect(ArtifactRecognizer.configured(settings).identify(plain), "org.acme", "my-sdk", "1.0-rc1");
            assert headers.get(6).equals("Basic " + Base64.getEncoder().encodeToString("tester:fixture".getBytes()));
            settings.setProperty("vendor.identify.url", url + "/missing");
            expect(ArtifactRecognizer.configured(settings).identify(plain), null, "my-sdk", "1.0-rc1");
            for (var prefix : List.of("denied", "redirect", "bad")) {
                settings.setProperty("vendor.identify.url", url + "/" + prefix);
                int before = requests.size();
                try {
                    ArtifactRecognizer.configured(settings).identify(plain);
                    throw new AssertionError("Unexpected fallback for " + prefix);
                } catch (IOException expected) {
                    assert !expected.getMessage().contains("fixture");
                    assert requests.size() == before + 1;
                }
            }
            settings.setProperty("vendor.identify.url", "http://example.invalid/artifactory");
            try {
                ArtifactRecognizer.configured(settings);
                throw new AssertionError("HTTP accepted");
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains("HTTPS");
            }
            var custom = ArtifactRecognizer.withLookup((hash, name) -> {
                assert hash.length() == 40 && name.equals(plain.getName());
                return new ArtifactCoordinates("private", "custom", "2");
            });
            expect(custom.identify(plain), "private", "custom", "2");
            System.out.println("Remote recognition checks passed.");
        } finally {
            server.stop(0);
        }
    }
}
