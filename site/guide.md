# How Gradle finds transitive dependencies for flat fileTree JARs

The distributor reads embedded Maven coordinates, manifests and filename rules.
It uses POM dependencies or bytecode references to connect modules. Inspect
the HTML report and module-dependencies.json to see why a dependency appears.
The ZIP contains the delivery and a generated repository with module metadata.
The consumer resolves bundles from that repository. Set vendor.compilePackages
to expose API JARs and the types their signatures need while retaining the
full runtime dependencies.

## FAQ

Already have a repository? Use it directly if the vendor publishes complete metadata.
Need Groovy examples or help resolving a missing class? Start with these guides.

- [consumer]($repo/blob/main/docs/consumer.md)
- [delivery-checks]($repo/blob/main/docs/delivery-checks.md)
- [development]($repo/blob/main/docs/development.md)
- [distributor]($repo/blob/main/docs/distributor.md)
- [patcher]($repo/blob/main/docs/patcher.md)
- [reference]($repo/blob/main/docs/reference.md)
- [troubleshooting]($repo/blob/main/docs/troubleshooting.md)
[Releases]($repo/releases)
