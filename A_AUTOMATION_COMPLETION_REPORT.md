# Phase A: Automation status (not final)

Active application: Part 7. Implementation baseline: main `97152c1`. Only Phase A is authorized. This clean-room change did not use Maya code, assets, or private services. Maya observations describe breadth, not independently measured behavior.

## First implementation batch

- **Implemented but unverified on device:** exact Wi-Fi/Bluetooth settings shortcuts in English, Hindi and Hinglish for recognized commands. The route selects a uniquely resolved exported Android system handler and requests navigation only. The response does not claim the settings screen was seen or change Wi-Fi/Bluetooth state.
- **Implemented but unverified on device:** the mission path records accepted app/Home intents as potentially dispatched even when no foreground confirmation arrives, while requiring a matching observation to report verification. Uncertain launches do not automatically retry through the mission recovery adapter. This does not claim every legacy replanning path obeys the same rule.
- **Implemented but unverified on device:** screen summaries now label third-party texts as untrusted, quote bounded single-line observations, filter recognized instruction patterns and avoid copying current editable text into the model-facing label. Invisible and password nodes are excluded from this summary; full inspections and sanitizer hits no longer log their raw contents. These changes reduce risk, not a universal prompt-injection guarantee.
- Added focused tests for exact destinations, launch evidence and multilingual screen-label rendering. Manual APK generation and end-to-end/device testing are deferred per owner direction. CI remains enabled.

## Second implementation batch: YouTube search

- **Implemented but unverified on device:** explicit English compound and Hinglish search commands use the results-only route rather than autoplay. Local commands, Live, and mission tools request an encoded public YouTube results URL through Android; a missing app handler can fall back to an HTTPS handler. This route uses no accessibility action, privileged launch fallback, API key, or playback.
- Dispatch is not proof that results rendered. The mission records unverified evidence and does not mark the search action safe to replay automatically. Parser regression fixtures cover search versus explicit play; real YouTube foreground/results and browser fallback remain final-device test cases.

## Third implementation batch: execution and data safety

- **Implemented; full runtime verification pending:** deterministic execution no longer revives an already stopped mission and records whether a tool attempt actually began. Local and AI paths honor Stop arriving while a start checkpoint is being persisted; AI stops on timeout or an unverified non-replayable tool instead of replanning into a possible duplicate. Focused regression fixtures cover checkpoint cancellation and unverified search dispatch.
- **Implemented; device verification pending:** passive scanner checks accessibility instance/window revision, device lock and protected-window state before releasing results. Known protected financial apps are not read. This does not guarantee that Android has already delivered all pending window events.
- **Implemented:** newly saved or edited workflows retain only reviewed, referenced variable values. This does not silently rewrite existing workflows or implement automatic learning.
- Explicit English, Hindi (Devanagari) and Hinglish searches route separately from playback, including search terms with playback words. Focused parser JVM checks passed; this is not Vosk accuracy or proof of a real results screen.

## Remaining work and acceptance gates

- **Partially implemented:** existing consent-based screen reading/OCR, supported app opening, bounded scroll, mission checkpoints and typed tool registry. Verify behavior on a disposable emulator and authorized devices. Different layouts, timeouts, stale windows and cancellation require evidence.
- **Not implemented by this batch:** universal multi-step Android task coverage, picker-specific multi-app workflows and full new action coverage; new workflow learning/runtime controls are not acceptance-tested. Any addition must bind app scope and approval to the action and report actual outcomes.
- **Blocked until tests are authorized and devices available:** real phone, multilingual speech, each app/version, accessibility permissions, emergency stop and full regression. Do not infer bilingual speech recognition accuracy from command-parser fixtures.
- Credentials, authentication gates, protected screens, hidden capture and unauthorized actions are excluded. No Phase B changes.

No full Phase A completion or Maya automation parity claim.

## Continuation checkpoint

Last base: main 2bf662ba. Next: verify exact integrated SHA on Android and JVM CI, fix regressions, then exercise bounded read-only cross-app navigation and independently observed results in a disposable fixture. Test real application variants, permissions, speech, and emergency stop during final authorized device verification. Never equate a successful dispatch, a checkpoint, or parser tests with a real device result.
