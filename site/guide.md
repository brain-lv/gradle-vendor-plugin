# Guides for your next SDK release

Choose the question you need to answer, then follow the guide for the project you own.

| Question | Start here |
|---|---|
| Why change a working build? | [An upgrade from an extension team's perspective](why.html) |
| What will it cost? | [Build timings](benchmarks.html) and [review effort](managers.html) |
| Can we roll back? | [Migration checklist](migration.html) |
| What will we ship? | [Inventory and licences](inventory.html) |
| How can we trust the ZIP? | [Verification settings](security.html) |
| Why did the build fail? | [Common errors](errors.html) and [troubleshooting]($repo/blob/main/docs/troubleshooting.md) |

## For the platform team

Start with the [distributor guide]($repo/blob/main/docs/distributor.md). Review the generated dependency graph and [delivery checks]($repo/blob/main/docs/delivery-checks.md). Use the [patcher]($repo/blob/main/docs/patcher.md) if you need to carry local fixes across upgrades.

## For application and extension teams

The [consumer guide]($repo/blob/main/docs/consumer.md) covers Kotlin and Groovy, local overrides and version conflicts. Use the [reference]($repo/blob/main/docs/reference.md) to check property names, task outputs and defaults.

## FAQ

**Can we keep our existing repository manager?** Yes. Host the distribution ZIP there and point consumers to its HTTPS URL.

**What if the supplier already publishes complete Maven metadata?** Prefer the published modules unless you have another reason to maintain a separate delivery. [Compare approaches](comparison.html).

[Release history]($repo/releases) · [Development and testing]($repo/blob/main/docs/development.md)
