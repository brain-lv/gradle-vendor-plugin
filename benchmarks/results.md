<!--
This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
-->

# Build timings

Times show the median [Q1–Q3] in seconds unless labelled otherwise. The brackets span the middle half of observations (IQR).

Plugin 5.0.0 (checkout) · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · 16.0 GiB · Mac OS X 15.7.9 x86_64 · 21.0.7+6-LTS · Gradle 9.9.4

| SDK | Operation | Beginning | Middle | End | All runs |
| --- | --- | --- | --- | --- | --- |
| 10 | package clean | 3.14 [2.73–3.43] | 2.57 [2.35–2.74] | 2.86 [2.39–3.22] | 2.74 [2.48–3.32] |
| 10 | package repeat | 1.59 [1.58–1.60] | 1.54 [1.45–1.61] | 1.65 [1.53–1.66] | 1.59 [1.54–1.65] |
| 10 | flat clean | 1.75 [1.55–1.75] | 1.58 [1.51–1.61] | 1.56 [1.49–1.69] | 1.58 [1.51–1.75] |
| 10 | flat repeat | 1.45 [1.42–1.53] | 1.45 [1.34–1.47] | 1.50 [1.45–1.56] | 1.45 [1.43–1.54] |
| 10 | manual clean | 1.41 [1.35–1.45] | 1.64 [1.55–1.77] | 1.60 [1.58–1.60] | 1.58 [1.38–1.65] |
| 10 | manual repeat | 1.41 [1.32–1.49] | 1.48 [1.42–1.51] | 1.48 [1.44–1.50] | 1.48 [1.37–1.51] |
| 10 | plugin clean | 3.54 [3.42–3.59] | 4.24 [4.07–4.25] | 3.96 [3.71–4.04] | 3.96 [3.56–4.24] |
| 10 | plugin repeat | 1.65 [1.60–1.67] | 1.54 [1.42–1.56] | 1.38 [1.37–1.43] | 1.54 [1.40–1.61] |
| 10 | switch | 4.07 [4.05–4.36] | 3.52 [3.31–3.75] | 3.29 [3.25–4.66] | 3.86 [3.30–4.21] |
| 10 | download | 4.20 [4.01–4.44] | 3.77 [3.74–3.80] | 3.74 [3.64–3.77] | 3.79 [3.74–3.98] |
| 10 | flat edit | 1.50 [1.38–1.63] | 1.53 [1.50–1.59] | 1.61 [1.54–1.65] | 1.54 [1.50–1.62] |
| 10 | manual edit | 1.41 [1.41–1.49] | 1.52 [1.52–1.60] | 1.53 [1.40–1.55] | 1.52 [1.40–1.57] |
| 10 | plugin edit | 1.60 [1.50–1.68] | 1.60 [1.40–1.61] | 1.46 [1.45–1.52] | 1.52 [1.46–1.65] |
| 10 | published clean | 1.95 [1.83–2.02] | 1.82 [1.72–1.90] | 1.71 [1.59–1.72] | 1.82 [1.71–1.94] |
| 100 | package clean | 3.36 [3.07–3.38] | 3.15 [2.95–3.45] | 3.07 [2.96–3.51] | 3.15 [2.95–3.48] |
| 100 | package repeat | 1.62 [1.60–1.64] | 1.56 [1.48–1.59] | 1.49 [1.46–1.51] | 1.56 [1.48–1.61] |
| 100 | flat clean | 1.74 [1.62–1.75] | 1.58 [1.50–1.65] | 1.52 [1.45–1.64] | 1.62 [1.50–1.70] |
| 100 | flat repeat | 1.45 [1.39–1.47] | 1.35 [1.32–1.40] | 1.27 [1.26–1.40] | 1.39 [1.30–1.46] |
| 100 | manual clean | 1.51 [1.38–1.57] | 1.57 [1.43–1.68] | 1.51 [1.50–1.52] | 1.51 [1.44–1.58] |
| 100 | manual repeat | 1.41 [1.28–1.52] | 1.51 [1.27–1.56] | 1.34 [1.32–1.40] | 1.40 [1.30–1.51] |
| 100 | plugin clean | 4.19 [4.04–4.31] | 5.17 [5.00–5.33] | 4.50 [4.39–4.52] | 4.50 [4.30–5.08] |
| 100 | plugin repeat | 1.43 [1.36–1.55] | 1.66 [1.66–1.67] | 1.54 [1.43–1.64] | 1.57 [1.43–1.66] |
| 100 | switch | 4.56 [4.42–4.88] | 4.42 [4.25–4.73] | 4.57 [4.38–4.61] | 4.56 [4.39–4.80] |
| 100 | download | 5.67 [5.46–5.70] | 6.39 [6.36–6.47] | 5.74 [5.70–5.90] | 5.90 [5.69–6.32] |
| 100 | flat edit | 1.54 [1.42–1.71] | 1.58 [1.47–1.72] | 1.44 [1.43–1.57] | 1.54 [1.42–1.65] |
| 100 | manual edit | 1.53 [1.52–1.57] | 1.71 [1.65–1.74] | 1.44 [1.41–1.51] | 1.56 [1.48–1.62] |
| 100 | plugin edit | 1.66 [1.64–1.68] | 1.67 [1.60–1.73] | 1.62 [1.56–1.78] | 1.66 [1.58–1.72] |
| 100 | published clean | 2.44 [2.32–2.64] | 2.67 [2.48–2.69] | 2.60 [2.59–2.84] | 2.60 [2.43–2.71] |
| 200 | package clean | 3.94 [3.85–4.20] | 4.16 [3.81–4.45] | 5.21 [4.72–6.72] | 4.45 [3.90–5.23] |
| 200 | package repeat | 1.60 [1.54–1.61] | 1.43 [1.43–1.63] | 1.84 [1.74–2.58] | 1.61 [1.49–1.76] |
| 200 | flat clean | 1.70 [1.60–1.70] | 1.64 [1.54–1.73] | 1.81 [1.75–2.22] | 1.70 [1.60–2.02] |
| 200 | flat repeat | 1.28 [1.27–1.38] | 1.25 [1.25–1.29] | 1.68 [1.68–2.29] | 1.29 [1.27–1.54] |
| 200 | manual clean | 1.52 [1.46–1.61] | 1.49 [1.45–1.60] | 1.77 [1.67–3.19] | 1.61 [1.48–1.78] |
| 200 | manual repeat | 1.35 [1.33–1.37] | 1.33 [1.30–1.38] | 1.62 [1.58–2.86] | 1.37 [1.33–1.53] |
| 200 | plugin clean | 5.31 [5.13–5.50] | 5.58 [5.06–5.60] | 6.20 [5.95–9.98] | 5.58 [5.10–6.24] |
| 200 | plugin repeat | 1.52 [1.46–1.53] | 1.75 [1.67–1.86] | 1.84 [1.52–3.31] | 1.55 [1.51–1.85] |
| 200 | switch | 6.08 [5.95–6.15] | 6.01 [5.83–6.13] | 9.35 [6.81–10.21] | 6.13 [5.89–8.08] |
| 200 | download | 7.91 [7.80–8.17] | 9.29 [8.01–9.74] | 7.86 [7.43–7.95] | 7.95 [7.77–8.46] |
| 200 | flat edit | 1.53 [1.49–1.56] | 1.49 [1.48–1.50] | 1.76 [1.67–3.05] | 1.53 [1.48–1.65] |
| 200 | manual edit | 1.49 [1.46–1.51] | 1.45 [1.45–1.51] | 1.80 [1.77–2.75] | 1.51 [1.46–1.73] |
| 200 | plugin edit | 1.76 [1.68–1.82] | 1.77 [1.76–1.82] | 2.01 [1.57–3.34] | 1.77 [1.66–1.89] |
| 200 | published clean | 3.42 [3.39–3.48] | 3.52 [3.14–3.61] | 4.10 [3.83–5.66] | 3.61 [3.41–3.91] |

## Packaged plugin and multi-project builds

Plugin 5.0.0 · Intel(R) Core(TM) i7-8750H CPU @ 2.20GHz · Mac OS X 15.7.9 x86_64 · JDK 21.0.7+6-LTS · Gradle 9.9.4

Separate experiment, five trials per cell. Seconds are median [Q1–Q3]. Each application uses 100 of 200 JARs. The local binary is the shaded plugin JAR resolved from a private file repository. No Portal download is timed.

### One project with a fresh extraction

| Flat | Checkout | Local binary |
| --- | --- | --- |
| 1.47 [1.46–1.47] | 4.33 [4.32–4.40] | 2.51 [2.51–2.54] |

### Twenty parallel subprojects with an already extracted SDK

Each subproject has 50 Java classes. All use the same SDK. The build cache is disabled. A repeat must reuse configuration and run zero Java compile tasks. An edit must run exactly one. The IDE row resolves both classpaths with the IDE sync flag and compilation excluded. It omits editor startup, indexing and model import.

| Operation | Flat | Local binary | Earlier binary (2a57212) |
| --- | --- | --- | --- |
| Clean project | 3.99 [3.98–4.08] | 4.86 [4.83–4.92] | 6.07 [5.97–6.17] |
| Unchanged | 1.29 [1.28–1.31] | 1.50 [1.49–1.52] | 1.56 [1.52–1.57] |
| One Java edit | 1.37 [1.31–1.38] | 1.43 [1.43–1.46] | 1.46 [1.45–1.46] |
| IDE classpaths only | 1.29 [1.26–1.31] | 1.66 [1.66–1.72] | 1.67 [1.67–1.68] |
| Runtime library API change | 1.48 [1.47–1.50] | 2.95 [2.75–2.95] | 4.51 [4.46–4.67] |
| Compile library body change | 1.37 [1.34–1.38] | 2.93 [2.80–3.12] | 4.37 [4.36–4.74] |

Another workspace reusing the SDK took 4.68 [4.67–4.71] seconds for a clean project build. This measures a second workspace with warm caches. It does not isolate time saved by sharing.

### Did a dependency change trigger compilation?

Java compile tasks executed per trial, out of 20. First we add a public method to an unused runtime library. Then we change a method body in a compile library. Flat files change in place. Bundle builds switch pinned SDK releases with those same changes. All three releases are pre-extracted. Switching also changes the consumer settings and can invalidate configuration.

| Change | Flat | Local binary | Earlier binary (2a57212) |
| --- | --- | --- | --- |
| Runtime library API change | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 |
| Compile library body change | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 | 0, 0, 0, 0, 0 |
