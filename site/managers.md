# Reviewing a vendor release

A team can review the inventory, missing classes and licence exceptions
before handing a delivery to application teams. Retain the report, approved
digest, signed distribution and CycloneDX SBOM with release evidence.
A signature identifies the signing key. Licence declarations still require
review, and neither check guarantees that vendor code is safe.

To estimate time saved, measure staff minutes spent sorting files, chasing
missing libraries and updating each application during one manual upgrade.
Compare with the time to prepare and review a ZIP, resolve findings and
update pins across those same applications. Include repository hosting and
CI time on both sides. [Synthetic timings](benchmarks.html) measure build
cost only. Pilot with one application and keep a [rollback plan](migration.html).

## Used by

No organisations are named without approval. A pilot can be reported with
an anonymised delivery size, checks enabled, confirmed findings and limitations.
