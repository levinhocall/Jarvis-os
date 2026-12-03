# Phase 2 UI verification

Status: in development; Phase 2 is not complete.

| Check | Result |
|---|---|
| Baseline 62b97d5 build, signed APK, JVM and lint | [Passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401648) |
| Baseline Android 16 runtime | [47 passed, no failures](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401660); actual Home frame inspected |
| Baseline Home, Chat, Settings and Voice screenshots | [Hosted evidence run](https://github.com/levinhocall/Jarvis-os/actions/runs/47079858996), test-only commit 1c4f109; app source unchanged |
| First UI candidate b4aeffe | [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47080175000), [runtime and APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47080174965), and [screen evidence](https://github.com/levinhocall/Jarvis-os/actions/runs/47080174992): pending |
| Physical device, real provider, TalkBack, frame timing, startup, battery and foldable checks | Not measured in this pass so far |

The cloud dev host lacks Android SDK and KVM. Use hosted API 36 checks. Target reference images are not evidence of the running redesign.

## Verification of 2b323d5

- The Android 16 [evidence workflow](https://github.com/levinhocall/Jarvis-os/actions/runs/47081988244) passed and produced [10 source-linked PNGs](https://github.com/levinhocall/Jarvis-os/actions/runs/47081988244/artifacts/15708135206). Home, Chat, Voice, Coding, Settings and Setup were visually inspected. The first Coding frame shows the legacy dock overlaying output; the follow-up gives Coding a close action and removes the dock from that screen.
- Home and Chat render distinct Obsidian, Light and AMOLED palettes. The viewport was 320×640, font scale 1.0. The recorded 3,418/1,189/1,104 ms are single ActivityScenario launch observations (default/Light/AMOLED), not startup comparisons, cold-start benchmarks, FPS or device-performance claims.
- [Verification CI](https://github.com/levinhocall/Jarvis-os/actions/runs/47081988568): JVM dependency download received HTTP 429 from Maven Central; lint flagged three compatibility attributes and the Coding input label. Follow-up fixes these scoped lint findings without editing the baseline. Verify on the follow-up's exact source.

## Subsequent responsive and operational checks

- Added an opt-in Android 16 test for Home, Chat and Voice at 1.5× text in landscape, and for Chat editor/send bounds above the real portrait IME. A disposable-emulator wrapper restores the original font and hardware-keyboard IME settings; the screen-evidence workflow runs it after exporting the screenshot artifact.
- Memory and Permissions presentation are updated. The workflow also captures those screens without adding test memories or requesting permissions from the screen.
- These additional tests and frames are pending hosted execution; they do not constitute TalkBack, foldable, or physical-device sign-off.

## Verification of 2bf73c3 and follow-up

- [Android 16 UI evidence](https://github.com/levinhocall/Jarvis-os/actions/runs/47087444096) passed, including the opt-in 1.5× text and landscape suite and the real portrait keyboard bounds check. [12 source-linked screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47087444096/artifacts/15709008423) include Memory and Permissions. Both were visually inspected on the emulator. This is not TalkBack or physical-device sign-off.
- JVM tests passed. New lint findings in Permissions/Memory were corrected without changing the baseline: compound icons, one weighted list container, compatible spacing and unused assets removed after reference checks. Recheck on the follow-up's exact source.
- The follow-up also restyles the existing Controls, Hands-free settings and Privacy Shield screens while keeping the original routes and safeguards. Their screenshots and emulator window frame metrics are pending; the metrics are not an FPS or physical performance benchmark.
