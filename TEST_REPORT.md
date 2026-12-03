# Phase 1 verification

The incoming PR head was 38000d3f. The behavior and workflow changes for this pass are at 91960163. Later documentation-only changes can trigger another PR run because the cumulative diff includes Android sources.

| Environment | Entry point | Observed result |
|---|---|---|
| Python, temporary SQLite | unittest discovery in memory-backend | 10 passed, including the blank-update preservation regression, conditional writes, deletion and pagination |
| FastAPI HTTP client | Lifespan, health, create, blank update, read-back and valid update | Passed with a stubbed embedding model |
| SQLite host migrations | verify-directive-migration.py, default and 7 8 | Both passed, retaining seeded rows in six and nine tables respectively |
| Node CI helper | Clean npm install without lifecycle scripts, npm test | Eight passed; 264 locked packages installed |
| Visual logic | Eye behavior and plasma motion scripts | Both passed, including 14 plasma motion checks |
| Browser | Neural Wave and Plasma WebGL with Chrome Headless Shell 151.0.7922.34 | Both passed, including state changes, shader rendering, context loss, disposal and fallback |
| Archive | SHA-256 check and unzip integrity test in downloads | Published fallback ZIP passed. Its embedded APK digest was independently compared to the archived checksum during the first pass |
| Local Android | Gradle wrappers | All seven previously started successfully. This workspace lacks /dev/kvm and an accepted Android SDK package license. The official tool downloaded; installation stopped at its license prompt |
| Hosted Android | JVM, lint and runtime | See the linked runs below for job results and verified revision |
| Real device and external services | Physical microphone, speaker identification, OEM settings, accessibility grants, provider requests | Unverified on this pass. No owner credentials, device or real user data used |

[Phase 1 JVM and lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47058779815) · [Phase 1 clean build and emulator](https://github.com/levinhocall/Jarvis-os/actions/runs/47058779796) · [Previous passing Android checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47054660433)

The runtime job verifies the debug APK signature before attempting instrumentation. The first runs had read-only repository permissions and retained no APK. Subsequent eligible runs can attach a verified artifact for a repository PR carrying the debug-apk label. A release from main or the historical fallback represents a different source revision. The final labeled run is the delivery source for this PR.

## First hosted run

The clean debug assembly, signature verification, emulator boot and JVM tests succeeded. The initial lint attempt received HTTP 429 from Maven Central for jsr305 3.0.2. Its retry was superseded by the next PR revision. The emulator executed 47 cases with eight failures. XNNPACK failed to reshape the mel model during interpreter construction. Five Room migration fixtures failed to deserialize with GeneratedSerializer.typeParametersSerializers AbstractMethodError before their migration assertions. Two UI tests expected the old legacy default after the explicit Neural Wave default change in 0554ea2d. The other 39 tests passed.

The correction retains the legacy renderer selection test and the full URL isolation assertion. It changes the mel interpreter only and keeps the original model digest and input shape checks. The debug dependency alignment uses the serialization ABI declared by Room migration 2.8.4. [Room migration metadata](https://dl.google.com/dl/android/maven2/androidx/room/room-migration-jvm/2.8.4/room-migration-jvm-2.8.4.pom)

[Corrected revision Android CI](https://github.com/levinhocall/Jarvis-os/actions/runs/47060991435) · [Corrected revision emulator](https://github.com/levinhocall/Jarvis-os/actions/runs/47060991586)

## Final validation handoff

At 66ece9a3 both JVM tests and lint passed. The emulator reported 46/47 passing: all five Room migration tests and both renderer tests recovered. The CPU-only attempt still failed constructing the mel interpreter because the default one-sample input was too short for convolution. A schema read verified that the pinned graph's input shape is [1, 1] with a dynamic signature and a private shape vector. The final loader supplies 1,760 samples in that vector in memory, before Java performs its eager allocation. The original model file, signature, weights and digest are preserved; no CPU-only override is needed. The host regression compared exact output arrays for silence and seeded non-silence with the reference resize. All bundled model digests, 30 wake frames, 30 VAD frames and the turn tensor smoke test passed.

The release evidence for the final pushed revision belongs to its own checks. Look up the exact PR head, the runtime job and the short-lived artifact in the PR. SOURCE_COMMIT and the APK checksum are included in successful downloads. [PR checks](https://github.com/levinhocall/Jarvis-os/pull/17/checks)

At 35e90a55, exact-source JVM and lint passed, as did clean debug assembly, signature verification, boot and all 47 API 36 instrumentation cases. This includes Vosk initialization and silence, foreground microphone ownership, accessibility service handoff, controls/navigation, encrypted database upgrades and the real neural model. Package validation passed. Upload failed because a shell step lacked the artifact SDK runtime context. The delivery correction runs the SDK inside the repository’s existing Node action. The final source is rebuilt and tested after that correction. [First full instrumentation pass](https://github.com/levinhocall/Jarvis-os/actions/runs/47063828276)
