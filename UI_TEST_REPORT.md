# Phase 2 UI verification

Status: in development; Phase 2 is not complete.

| Check | Result |
|---|---|
| Baseline 62b97d5 build, signed APK, JVM and lint | [Passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401648) |
| Baseline Android 16 runtime | [47 passed, no failures](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401660); actual Home frame inspected |
| Baseline Home, Chat, Settings and Voice screenshots | [Hosted evidence run](https://github.com/levinhocall/Jarvis-os/actions/runs/47079858996), test-only commit 1c4f109; app source unchanged |
| First UI candidate b4aeffe | [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47080175000), [runtime and APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47080174965), and [screen evidence](https://github.com/levinhocall/Jarvis-os/actions/runs/47080174992): initial attempt; see later verified revisions below |
| Physical device, real provider, TalkBack, cold startup, battery and foldable checks | Not verified; emulator frame observations are recorded below |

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

## Verification of 2b857fd

- [JVM and Android lint passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47094203882). [Android UI evidence and adaptive tests passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47094204010), including 1.5× landscape text and actual portrait IME bounds.
- [15 real emulator screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47094204010/artifacts/15713182864) verified against `SOURCE_COMMIT`. Visually checked Controls, Hands-free settings and Privacy Shield at 320×640. Review found “Voice connection: ready” on a fresh emulator without an active session; the follow-up distinguishes session idle from connecting.
- Confirmed Window FrameMetrics for a single warm emulator UI-evidence run, not a production benchmark: default main workspace 47 samples, 10 deadline misses, mean 42.66 ms and max 183.68 ms; Light 13/1, mean 12.33 ms; AMOLED 13/1, mean 16.82 ms. The other observed windows had zero frame samples after listener attachment; no result for them. The workload differed across themes, includes capture/load activity and cannot be used to rank themes. No 60 FPS, physical-device, cold startup, battery or TalkBack sign-off.
- The first [exact-source signed-APK/runtime attempt](https://github.com/levinhocall/Jarvis-os/actions/runs/47094203788) was blocked by Maven Central HTTP 429 during dependency resolution, before runtime tests or APK publication. Retried the failed job; see the latest attempt for outcome.

## Exact candidate `2ef58da`

| Evidence | Verified result |
|---|---|
| [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702415) | Passed |
| [Android 16 runtime and signature](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702276) | Passed; [installable signed debug artifact](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702276/artifacts/15729467091), ZIP SHA-256 `d747fd50789a214401ceab128c44b0ab2a6f342078d5ade9922f0c944d414e41` |
| [Visual and adaptive workflow](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702232) | 20 source-linked Android frames; compact and wide layouts, 1.5× text in landscape and real Chat keyboard passed |
| [Screenshot archive](https://github.com/levinhocall/Jarvis-os/actions/runs/47118702232/artifacts/15730101429) | SHA-256 `5d69aa08f6c73e8ccc2c381a63f79a7af72cb85d8d6797dbf1d924d9221a4cea`; `SOURCE_COMMIT` verified. Three 1000×1350 PNGs from a forced Android 16 emulator viewport are not physical tablet or foldable screenshots. |
| Wide visual review | Tools search stays readable; Home orb and Chat composer spanned too much of the wide viewport. Follow-up centers and caps both, with width/position assertions. |
| [Phase 1 before frame](https://github.com/levinhocall/Jarvis-os/actions/runs/47071401660/job/144131469638) | Home JPEG exported in the `Home visual evidence from disposable emulator` step, exact main `62b97d5`; decoded and inspected at 360×720. This screenshot is not the same viewport as the compact after image, so do not use the pair as a pixel-level comparison. SHA-256 `122ee34cd08dc9ed178b71fc1998b2cb2146694539b7b450849f6b395546db08`. |

At `d17a372`, the actual Android inflation [contrast test](https://github.com/levinhocall/Jarvis-os/actions/runs/47113321773) passed for Voice and Hands-free buttons in Light, Obsidian, and AMOLED (55 runtime tests passed, three opt-in cases skipped). At `6866c65`, the [Tools screen runtime check](https://github.com/levinhocall/Jarvis-os/actions/runs/47108204087) passed for live filtering, empty results and restoring the search after activity recreation.

## Wide reading column and live Personalization preview

- `59ac1cf`: [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47124449106), [Android runtime/signature](https://github.com/levinhocall/Jarvis-os/actions/runs/47124448884) (55 passed, three skipped), and [compact/wide/large-text/IME checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47124449019) passed. [20 source-linked emulator PNGs](https://github.com/levinhocall/Jarvis-os/actions/runs/47124449019/artifacts/15733370985) verified after visually inspecting the corrected width on Home/Chat and the compact Home idle state.
- `e60536f`: [Persona live-preview test passed](https://github.com/levinhocall/Jarvis-os/actions/runs/47130483457) among 56 passing Android runtime tests, three skipped. The [21-source-frame archive](https://github.com/levinhocall/Jarvis-os/actions/runs/47130483436/artifacts/15738056155) includes Personalization. Inspection identified a pre-existing generated display-name fallback shown as if user-configured. The follow-up reads only the explicitly configured name for the preview; it does not change the legacy voice-session fallback. An intermediate lint gate reported two findings, addressed by adding the preferred-name autofill hint and removing the unused artwork.

## Exact candidate `a51312a`: credential-free provider setup

- [JVM and lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333317) passed. [Android 16 runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333264) passed 56 of 59 planned cases; three opt-in cases were skipped in runtime and the UI/adaptive workflow passed separately.
- [22 Android 16 screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333786/artifacts/15745234005), ZIP SHA-256 `bb3cc44bc495cf15ef78ba0282eb0bbe3381a5147055c5e7ea991078c7b83fc3` and matching `SOURCE_COMMIT`. Visually inspected the new AI Providers no-key state. No API credentials were entered and no provider call was made.
- [Signed debug APK archive](https://github.com/levinhocall/Jarvis-os/actions/runs/47142333264/artifacts/15743014973); APK SHA-256 `32aad300726450864183df32624b567eb49d243cc437577410f199a6ba4c7e47`. APK and evidence downloads require GitHub access and expire. The checksum above is for the APK inside the archive, not the ZIP.

## Exact candidate `28eb342`: recent on-device Chat history search

- [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47148199673), [Android runtime and APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47148199640), and [Android UI/adaptive](https://github.com/levinhocall/Jarvis-os/actions/runs/47148199546) passed. Runtime: 56 passed, three opt-in cases skipped, no failures. The host tests exercise case-insensitive, literal and Hindi matching.
- [23 actual emulator screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47148199546/artifacts/15748738476) have matching `SOURCE_COMMIT`. The visible Chat sheet and search box were inspected with an empty store. The next run verifies matched and unmatched queries with local synthetic Room rows and exports a populated filtered frame. These rows exist only in the disposable emulator test and are removed after it.
- [Signed debug APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47148199640/artifacts/15746564597), APK SHA-256 `4a0b4f5e2610696965199ab163c50fde72b0cc912fcdef8058f0fb996a154a67`.

## Exact candidate `2b159ae`: populated Chat History

- [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47154675179), [Android runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47154675096) and [UI/adaptive](https://github.com/levinhocall/Jarvis-os/actions/runs/47154675277) passed. Runtime: 56 passed, three opt-in cases skipped. The separate UI workflow used two disposable Room entries and verified the expected unfiltered responses, the matching assistant response to an uppercase query, no-results copy, and restoration after clearing the query.
- [24 source-linked screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47154675277/artifacts/15751488950), archive SHA-256 `bb263daa30a3a52a6cf35370df69ec2a3e32588658ad2acec69d958433bb8deb`. We checked the filtered History frame against the real screen. In that frame History still uses the older red bubble artwork; the follow-up applies the Chat palette and hides labels when one side is blank.
- [Verified signed debug APK](https://github.com/levinhocall/Jarvis-os/actions/runs/47154675096/artifacts/15751982094), APK SHA-256 `204426b975dc97a856ce8287f339844a4d1680295949db49e086d532f6c0f919`.
- Latest warm emulator sample: 16 deadline misses across 73 valid default-window samples, mean 43.73 ms, maximum 233.46 ms. The active capture workflow now includes testing and navigating the populated History modal. Frame samples belong to the Activity window and do not directly measure the modal or isolated UI interactions. These results still do not establish a physical or production frame-rate target.

## Exact candidate `9de3bd1`: History shares the Chat palette

- [JVM/lint](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321238), [Android runtime](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321418) and [UI/adaptive](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321144) passed. Runtime: 56 passed, three opt-in cases skipped. The separate UI lane covered populated History, wide layout, large font and the real keyboard.
- The [24 exact-source screenshots](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321144/artifacts/15755260238) match the commit. Visually checked the populated History result: the neutral user bubble and unframed assistant response now follow Chat. Screenshot archive SHA-256: `bcdfa0dab044d66741e47dda458162bf5b6319accebe985dc5a7ba729810e560`.
- [Signed debug trial](https://github.com/levinhocall/Jarvis-os/actions/runs/47160321418/artifacts/15755240612), APK SHA-256 `f81956d43462fda800592e64fc075050afca1ad018ac10ebd9c10f615a5448e1`. This is not a sign-off for a physical phone, TalkBack, live provider access or production performance.

### Operational screen batch under verification

The updated evidence workflow exercises denied-microphone Voice Enrollment, opted-out Notification History without Android notification listener access, and a real empty Document Studio. No audio is recorded, no notification listener is enabled, and no personal document is opened. Document Studio retains its secure window; its validation is on the actual view state rather than a screenshot. Results remain pending until the exact batch runs.

## Notification, enrollment and document batch

- The first batch reproduced a Notification History launch exception when its header inflated before list initialization. The follow-up orders widget initialization correctly and keeps notification access as an input to the existing lifecycle-aware flow. Never enable notification listener access during verification.
- `100b7e3` passed [UI and adaptive checks](https://github.com/levinhocall/Jarvis-os/actions/runs/47179774886), including [26 exact-source screens](https://github.com/levinhocall/Jarvis-os/actions/runs/47179774886/artifacts/15764155084). No-access Notification History and mic-denied Voice Enrollment were visually inspected. Document Studio was checked via real view assertions with a synthetic draft including Activity recreation; its protected window was neither bypassed nor screenshotted.
- Verified narrow follow-ups remove redundant root background painting and an unreferenced legacy drawable. The signed APK and results for this exact final batch should not be reported as green until hosted checks finish.
