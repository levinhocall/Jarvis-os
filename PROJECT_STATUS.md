# Current status: Maya parity track

**Source baseline:** Part 7 at `2c43aa8`. **Target:** December 25, 2026, not a guaranteed release. See [Maya → JARVIS parity baseline](MAYA_JARVIS_PARITY_MATRIX.md) for statuses and test gates distinct from the historical phases below.

- **Completed evidence:** source-linked [UI evidence](https://github.com/levinhocall/Jarvis-os/actions/runs/47561181530) and [lint/JVM](https://github.com/levinhocall/Jarvis-os/actions/runs/47561181515) passed at the baseline. Actual emulator screenshots were reviewed; Chat's provider setup path and wide Home spacing remain follow-ups. The prior [Android runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47531213144) at `fd1db30` verified the debug APK signature and mic-free Send with a test reply (72 passed, 5 skipped in the primary suite).
- **Current implementation:** typed wake mic revocation fails closed instead of entering the retry loop; recoverable interruptions retain the three-attempt budget. Three focused host Kotlin/JUnit policy tests passed. Service-level Android CI and real-device wake behavior are not yet verified for this candidate.
- **Active next:** finish the dispatcher inventory; make Gemini setup discoverable directly from Chat without starting the mic; verify Android wake/Chat and capture updated UI evidence.
- **Pending/blocked:** no live Gemini result or real-phone voice benchmark; no verified production host or release signing. No final APK. No claimed full parity.

## Phase A: Advanced Android automation (in progress)

- First batch: allowlisted Android Settings navigation, truthful dispatch evidence, and untrusted screen-label handling. See [Phase A completion report](A_AUTOMATION_COMPLETION_REPORT.md) for coverage and open gates.
- Second batch: separate YouTube search from playback across local commands, Live and mission routing. Android results rendering remains unverified.
- Third batch: dispatch-boundary stop and replay safeguards, stale/private screen checks, multilingual search coverage, and reviewed-only values in the workflow library. Exact integrated CI and device verification remain separate.
- Existing CI is the only APK build path for this batch. Manual real-device and full workflow verification remain deferred until the owner requests final testing. No Phase B work.

## Voice feedback batch

- Home shows a single service-backed voice status across orb styles, including idle and connection recovery. The Voice screen adds a theme-aware marker beside the existing accessible status, without a new animation loop or overlay permission.
- Home Voice opens existing controls. No Home Stop was wired to emergency or interruption paths because those can cancel unrelated automation. Dedicated session-only Stop and system-wide edge effects remain separate work.
- Previous Ice Blue Home and Scan/Memory routing passed Android 16, lint/JVM and screenshot CI at `fcf5af9`. This new batch needs its own exact Android check.

## UI reference batch

- Home uses theme-aware blue-white surfaces in Light and keeps Dark/AMOLED. Scan and Memory open the existing screens; no new background sensor permission or feature is implied. The setup guide groups the same optional routes in raised cards.
- Added emulator coverage for Home shortcut navigation and minimum touch targets. Static XML and Git whitespace checks passed. Hosted Android runtime, fresh screenshots and debug APK verification are required for this batch before calling it done.

## Current delivery batch

- [Wide Home, Voice and adaptive UI](https://github.com/levinhocall/Jarvis-os/actions/runs/47608875317), [Android runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47608875376), and [lint/JVM](https://github.com/levinhocall/Jarvis-os/actions/runs/47608875340) passed at `a5c095b`. Before/after Home renders reviewed; no physical-device claim.
- The Chat parser maps malformed provider responses onto a stable error without surfacing provider content. The local speech scorer adds Unicode character error rate alongside word error rate. The synthetic scorer passed; Kotlin, Android and APK verification for this batch are tracked in exact-commit CI. Real Hinglish accuracy and live Gemini remain unmeasured.
- Batch related changes and test one exact commit rather than handing out an APK for every small fix. Final production verification and authorized release signing are separate.

# Phase 1 status

The active review extends PR #17 from commit `38000d3f`. Part 7 is the release target. The seven tutorial directories remain independently buildable projects.

The two earlier passes fixed wrapper permissions and checksums, APK instructions, memory timestamp indexing and CI dependencies. They removed one redundant checksum, 18 unused Android resources and 24 obsolete lint entries. Both Android CI jobs passed on the incoming head. This pass is reviewing backend behavior, Docker build inputs, dependency remediation and release verification. See TEST_REPORT.md for the resulting checks.

The backend correction and Docker allowlist passed 10 unit tests and a disposable HTTP smoke test. Both renderer suites, both migration checks, CI-helper tests and fallback ZIP/embedded APK integrity checks passed. The corrected source and runtime workflow were fast-forwarded to PR #17 at 91960163. GitHub accepted the read-only build and emulator job. Eight moderate CI-tool dependency advisories remain open. No forced SDK changes were applied.

API 36 run 47058779796 built and signature-verified the debug APK, booted an emulator and executed all 47 instrumentation cases. Eight failed. The failures included a dynamic mel-model tensor allocation, five Room fixture serializer linkage failures, and two assertions that still expected the retired renderer default. Commit 66ece9a3 retains the shipped models, enables CPU kernels only for the dynamic mel input, aligns debug serialization with Room metadata, and checks both the current default and the explicit legacy choice. The same suite is running again.

The second hosted run passed JVM and lint and 46 of 47 Android cases. Only the mel interpreter initialization remained. The final fix applies the real frame size to a digest-checked in-memory graph before initial allocation, preserving the on-disk weights. Its host output-equivalence regression and the neural suite passed. All intended code and documentation now go through exact-source hosted validation on the labeled PR. Use the PR checks and the owner's delivery report for the final SHA, downloadable artifact and test outcome. The dependency and real-device gates remain open.

All 47 instrumentation tests, JVM tests and lint passed at 35e90a55. The APK passed package checks. The remaining upload error was isolated to a shell-step runtime context. Verified downloads now use the existing Node action and the final labeled run rebuilds from the source recorded in SOURCE_COMMIT.

## Phase 2: premium Android UI (merged; historical verification notes below)

Phase 1 landed in main at 62b97d5. The [exact main checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401648) and [47 Android 16 tests, debug signer and APK checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401660) passed. Physical-device testing and eight moderate CI SDK transitive advisories remain open.

[Draft PR #18](https://github.com/levinhocall/Jarvis-os/pull/18) starts from that baseline. See [UI audit](UI_UX_AUDIT.md), [screen inventory](SCREEN_INVENTORY.md) and [verification report](UI_TEST_REPORT.md). The first implementation focuses on Home/Workspace, Chat, explicit-start Voice, and Appearance. No advanced voice, autonomous agent, screen automation, or coding backend changes are included. The redesign is not published or complete until hosted checks and actual screenshots are verified.

### Verified UI evidence so far

[Ten Android 16 screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47081988244/artifacts/15708135206) from 2b323d5 were exported with matching source revision. The Coding dock overlap found in review has a follow-up fix. Memory, Permissions, and responsive verification are still under test. Keep this phase in draft until the latest candidate checks and acceptance evidence are complete.

At `2b857fd`, [JVM and lint passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47094203882), and the full [Android UI evidence workflow](https://github.com/levinhocall/Jarvis-os/actions/runs/47094204010) passed with 15 source-linked emulator screenshots plus large-text landscape and real Chat keyboard tests. The exact-source runtime/APK workflow hit Maven Central HTTP 429 on its first attempt; see the run and UI_TEST_REPORT.md for evidence and limitations. Phase 2 remains in draft.

At `2ef58da`, [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702415), [emulator runtime and APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702276) and [wide plus compact visual checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702232) passed. Review of the 1000×1350 emulator frames found that Home's orb and Chat's composer needed width limits. The follow-up is in draft and checks that both are centered at the larger width. This does not establish physical tablet, foldable, TalkBack, power or 60 FPS performance.

At `a51312a`, [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333317), [Android 16 runtime and signature](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333264), and [UI/adaptive checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333786) passed. The 22-screen archive includes the visually inspected AI Providers setup without a key. No live provider calls were made. Recent on-device Chat history search was pushed next at `28eb342`; exact-source verification is separate. Phase 2 has not been merged or signed off.

The refreshed Chat history at `9de3bd1` passed [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321238), [runtime/signature](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321418) and [Android UI/adaptive](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321144). The next batch groups previously identified operational screens so they can be qualified together. Phase 2 remains open pending exact batch results, remaining screen scope, and physical-device checks.

### Phase 2 handoff

[PR #18 merged](https://github.com/levinhocall/Jarvis-os/pull/18) at `4c54fe7`. Both automatic main gates passed. The signed debug APK was verified and delivered; the owner later reported two separate Chat defects. [PR #19](https://github.com/levinhocall/Jarvis-os/pull/19) tracks the fixes without changing the already-delivered APK. Formal multi-device and TalkBack certification are not established.

## Phase 3 Voice Orb (source published)

Main commit [`3494a70`](https://github.com/levinhocall/Jarvis-os/commit/3494a70e2f940cd8399897a436becc651b6d5a31) adds the fullscreen voice renderer, existing microphone/audio features, procedural GPU shading, Canvas fallback, quality tiers and appearance controls. [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47266672602) passed. [Android 16 runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47266672710) is tracked separately. See [architecture](VOICE_ORB_ARCHITECTURE.md) and [device checks](GRAPHICS_PERFORMANCE.md); no production frame-rate, thermal or physical-device claim.

## Phase 4 Screen Intelligence (first candidate)

The existing explicit semantic read now excludes locked/system/private screens, refuses stale or unavailable observations, filters editable and sensitive nodes, and no longer attempts automatic Recall Core storage. No background screen capture, new Android permissions or automated actions were added. See [screen intelligence](SCREEN_INTELLIGENCE.md). Acceptance and Android verification are still pending.

Phase 4 candidate: explicit on-device Latin OCR read a synthetic image in Android 16 CI (61 passed; 3 opt-in skips). The same JVM lane passed; lint was blocked before execution by Maven Central HTTP 429 and retried. Capture lifecycle changes add session-scoped cancellation and prevent stale frames after stop; these changes require hosted regression and Android consent/revocation verification. No final Phase 4 artifact yet.

Phase 4 screen-off evidence: [Android 16 runtime on 2926d68](https://github.com/levinhocall/Jarvis-os/actions/runs/47289284084) verified one separately selected real active-capture test: after Android consent and a fresh synthetic frame, turning the screen off stopped sharing and cleared cached frames. The primary suite passed 62 tests with 4 skips, including that separately run case. This does not test a vendor status-chip or prove general Android action support. Lint flagged the singleton Context field; the next candidate limits session registration to a weak reference to the Android Application and needs fresh exact-source CI.
