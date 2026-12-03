# Phase 1 repository audit

## Baselines and recovery

Main and backup/v4-pre-cleanup-2026-12-03 both pointed to a178d02a. Release tag debug-ci-apk-44866921930 also identifies that source. The incoming PR #17 head was 38000d3f. The fetch found 43 remote branches (excluding origin/HEAD), 40 tags, and 1,081 commits reachable from the fetched remote heads and tags. GitHub listed 29 releases and seven open PRs (#1, #3, #6, #7, #14, #15 and #17). Only the existing audit branch receives changes. Use a separate worktree at the corresponding source commit to recover any earlier tutorial, APK evidence or removed file.

Tracked checkout size sums the blob length for every path in `git ls-tree -rl REV`. Repeated assets count at each path. Untracked caches, build output, filesystem block overhead and .git are excluded.

| Tree | Tracked paths | Bytes |
|---|---:|---:|
| Main before the PR, a178d02a | 1,529 | 571,612,306 |
| Incoming Phase 1 head, 38000d3f | 1,510 | 571,590,645 |
| Phase 1 documented tree | 1,520 | 571,620,384 |

Git history has a different denominator. Packing objects reachable from fetched remote heads and tags into one stream with `git for-each-ref --format='%(objectname)' refs/remotes refs/tags | git pack-objects --stdout --revs | wc -c` produced 180,963,559 bytes at intake. The existing local store used 178,230 KiB of pack files plus 244 KiB in loose objects at fetch time. Pack compression and object reuse explain why these numbers differ from a checkout. New commits add history even when their trees remove files.

## Inventory at the incoming head

| Area | Paths | Tracked bytes | Decision |
|---|---:|---:|---|
| Part 1 | 57 | 175,729 | Standalone foundation tutorial |
| Part 2 | 73 | 71,117,265 | First bundled offline recognizer |
| Part 3 | 114 | 71,608,706 | Accessibility and memory tutorial |
| Part 4 | 133 | 72,335,889 | Audio and interruption tutorial |
| Part 5 | 136 | 72,419,942 | System integration tutorial |
| Part 6 | 144 | 87,456,559 | Screen-sharing tutorial |
| Part 7 | 790 | 108,780,850 | Active Android application and neural library |
| downloads | 4 | 87,203,412 | Published fallback, checksum and provenance |
| docs | 30 | 182,737 | Historical evidence, specifications and notices |
| .github | 14 | 162,338 | Six workflows and the local CI service action |
| memory-backend | 10 | 33,510 | Optional FastAPI service, deployment and tests |
| Root files | 5 | 113,708 | Attribution, README, ignore rules and historical reports |

All seven manifests parsed. Their declared uses-permission counts are 4, 8, 15, 17, 18, 21 and 28 respectively. In Part 7, the main JVM source directory has 336 files, resources 169, packaged assets 59 and native source inputs seven. The test trees contain 121 host and 17 Android test files, including fixtures. Ten Room schema files serve current and historical database classes.

## Cleanup and dependency decisions

The previous duplicate scan grouped identical Git blobs across all 1,528 paths after the first pass and found 150 repeated-blob groups. The second pass checked lint, XML, Kotlin, generated bindings, scripts and dynamic resource names. It removed 17 drawables and one layout, plus 24 obsolete lint entries. The APK checksum retained in the ZIP matched the removed root copy. The precise path-level changes, including every deletion, are available with `git diff --name-status a178d02a...HEAD` and in [PR #17](https://github.com/levinhocall/Jarvis-os/pull/17/files).

The seven wrappers are independent launch inputs. Vosk models repeat in successive tutorials by design. CMake reads the pinned WebRTC archive and a unit test reads the compressed audio fixture. Both archive paths are live dependencies. The named ZIP is a documented download. Room fixtures, launcher aliases, dynamically selected wallpapers and active chat binding also have consumers. No tracked files matched the final ignore patterns. Representative .jks, .keystore, .env and SQLite sidecar paths were ignored; .env.example remained available. Retaining the original paths preserves Android Studio imports, test discovery and published URLs.

The first pass patched cross-spawn and fast-xml-parser within the CI SDK ranges. A clean install resolved 264 packages. The current audit still reports eight moderate transitive findings, zero high and zero critical. archiver-utils requests glob ^10.0.0; @actions/glob requests minimatch ^10.2.5. The registry proposes changing @actions/artifact 6.3.1 to 2.1.4 and @actions/cache 6.3.0 to 6.2.0. A clean SDK import and helper tests alone cannot establish compatibility for changing archive and cache semantics on hosted runners. Track upstream supported fixes.

Android dependency families include Compose/AndroidX, CameraX, ML Kit, OkHttp, Room/SQLCipher, WorkManager, osmdroid, Vosk/JNA, ONNX Runtime and LiteRT. Lifecycle versions are explicitly constrained for the current compile SDK. Python uses bounded FastAPI, Uvicorn, Sentence Transformers and NumPy ranges. A reproducible complete Python/Gradle third-party license and advisory inventory remains open.

## License and operational findings

The root and tutorial directories carry the project's custom attribution license. Part 7 ships seven license or notice files for ONNX Runtime, OpenWakeWord, Silero, Smart Turn, WebRTC and Whisper turn-model provenance. OpenWakeWord distinguishes the Apache-2.0 code from CC BY-NC-SA 4.0 pretrained weights. The Vosk speech-model README identifies its copyright owner. The speaker-model README gives Kaldi recipe provenance. Preserve these records and confirm any model redistribution rights that the records do not establish. Native provenance is in Part 7/app/src/main/cpp/third_party/PROVENANCE.md. Additional attribution is in docs/THIRD_PARTY_NOTICES.md. The CI lockfile declares predominantly MIT, Apache-2.0 and ISC licenses; one entry lacks a license field. Model-specific commercial rights and transitive package obligations require separate verification.

The independent memory service now rejects blank updates before invoking the model. Its Docker context is restricted to the inputs actually copied by the Dockerfile. SQLite search still materializes and scores active rows within a scope. No production memory volume was available for a scale benchmark. The Android manifest, backup/network config, accessibility grants, signing and fixture scan are discussed in SECURITY.md. Device acoustics, real provider calls and physical-device behavior require separate evidence. See TEST_REPORT.md.

The hosted regression pass also identified a Room instrumentation serializer ABI mismatch, stale renderer expectations, and an initial tensor shape too short for LiteRT convolution. The debug app now aligns serialization to Room's declared 1.8.1 ABI. No production migration or schema was altered. The mel shape correction is restricted to an in-memory copy after a full model digest check. Its host equivalence test exercises both silence and non-silence. See TEST_REPORT.md for the two intermediate emulator runs and the final verification route.
