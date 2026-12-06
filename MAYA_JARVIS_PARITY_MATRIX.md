# Maya → JARVIS functional parity

## Baseline and limits

JARVIS source baseline: [`2c43aa8`](https://github.com/levinhocall/Jarvis-os/commit/2c43aa807e91d4e7ea2bf9222e879689d80d90ca), active app **Part 7**. Reference: supplied Maya 5.2.71 Omega static report, 5,549 lines; all 46 archive entries passed ZIP integrity checks and were extracted into private scratch. The standalone report matches the archived report byte for byte. Its JARVIS baseline (`e81b082`) is older than this review. Private reference material, credentials, endpoints, proprietary code, assets and weights do not belong in the repository.

**Verified** below means a cited test exercised that behavior in the stated environment. **Partial** means existing source or narrower verification with a remaining gap; **Pending** means no supported implementation identified in this baseline review; **Restricted** means intentionally out of scope. The phase numbers below refer to the *Maya parity roadmap*, not the historical JARVIS roadmap. Target December 25, 2026 is not a release guarantee.

| Track | Existing JARVIS evidence | Status and next work | Verification gate |
|---|---|---|---|
| 1 · Architecture | Part 7 release app; earlier history retained; GitHub lint, JVM, runtime, backend and UI lanes | Partial. Reconcile inventory, dependencies and latest results without repeating cleanup. | Source-linked CI; no release claim from docs. |
| 2 · Shared audio | `AudioRecorder`, `MicrophoneOwnership`, `Aec3Native`, existing audio pipeline | Partial. Review shared-buffer ownership, lifecycle and licensed DTLN DSP options before integrating; no second capture. | Single recorder under contention; echo and noise benchmarks. |
| 3 · Wake word | Optional OpenWakeWord, Vosk, configurable wake phrases, existing ownership and restart guards | Partial. Failure diagnostics and second-stage robustness remain open. | Permission denial/revocation, lifecycle, real-device wake FAR/FRR. |
| 4 · Offline speech | Vosk and optional Hindi pack; Android offline dictation where available | Partial. No verified Sherpa-ONNX or measured Hinglish target. | Licensed model provenance; reproducible Hindi/English/Hinglish WER/CER and command completion. |
| 5 · Neural speech | `VoiceSynthesisRouter` and Android/existing optional engines | Partial. No verified bundled Kokoro/VITS parity. | Streaming latency, interruption, stale audio, Bluetooth and memory/thermal behavior. |
| 6 · Live conversation | `VoiceSessionManager`, `VoiceInterruptionCoordinator`, `SmartTurnDetector`, mic-free Gemini text path | Partial. Verify true full duplex and addressee behavior under real audio. | Live provider path and barge-in on authorized device; no fake-wave claims. |
| 7 · AI router | `CognitiveRouter`, `MultiAgentCouncil`, provider settings | Partial. Verify fallback, routing, streaming and inherited cost limits across providers. | Offline and authorized provider runs; cancellation and failure recovery. |
| 8 · Tools | `ToolRegistry`, `MissionEngine`, typed parameters, action approvals | Partial. Audit exact available tools separately; preserve approval gates under discovery and retries. | Schema validation, deduplication, disabled tools, immutable approvals and no spoofing. |
| 9 · Accessibility | Explicit semantic read, OCR, bounded scroll, protected-field and screen-off safeguards | Partial. No general verified third-party app click/type workflow. Authentication bypass excluded. | Consent, stale-state rejection, bounded deterministic action, verification and cancellation. |
| 10 · Vision | `ScreenCaptureManager`, `NeuralLensActivity`; opt-in capture and on-device OCR | Partial. Broader camera/vision workflow not verified. | Foreground consent, fixed test inputs, revocation and no retention by default. |
| 11 · System assistant | Supported app launch/dialer and existing device-action paths | Partial. Role, alarm, reminder, media and file behavior require per-action verification. | Denied permissions, bounded results and intentional handoff for calls/settings. |
| 12 · Communication | Scoped intent/draft paths and registry declarations | Partial. Registrations are not proof of external sends or authorization. | Explicit approval of recipient/content; HTTPS/provider auth; no silent send or monitoring. |
| 13 · Browser | `JarvisBrowserActivity` | Partial. Legitimate form help and read-only research can be tested separately; credentials/payment/OTP automation excluded. | Isolated origins, safe downloads, permission and sensitive-field protections. |
| 14 · Coding | `CodingDevFragment`, `DevToolRegistry`, `TermuxBridge` and read-only public GitHub metadata | Partial. No verified remote authorized edit/test/build pipeline. Defensive-only security review; no offensive agent. | Isolated authorized repo, bounded commands, explicit approval, real tests and artifact. |
| 15 · Build/deploy | Repo GitHub Actions builds, signs debug, and publishes artifacts | Partial. Does not prove an in-app build/deploy workflow or production host. | Exact SHA-to-artifact evidence, authorized destinations, no paid deployment by default. |
| 16 · PC connectivity | No verified paired remote execution in this review | Pending. Require explicit, revocable enrollment and observable actions. | Authorized computer, credential revocation and repeatable secure transfer. |
| 17 · Memory | `MemoryRepository`, SQLCipher/Room, encrypted local storage, portable backup tests | Partial. Validate relevance, user controls and per-project isolation. | Persistence, export/deletion, expired and sensitive data exclusion. |
| 18 · Proactive tasks | `PrivateTaskClient`, authenticated lightweight backend queue and restart fixture | Partial. No live host or verified independent Dots deployment. | Mobile-to-live-host restart, task ownership, retry, idempotency and cancellation. |
| 19 · Biometrics | `OwnerVoiceManager`, voice enrollment UI | Partial. Speaker enrollment is not authorization; Android platform biometrics needed for appropriate sensitive use. | Independent false accept/reject and Android platform authorization tests. |
| 20 · UI/UX | Home, Chat and Voice live screens; `PremiumVoiceOrbView`, GPU fallback, theme options | Partial. Visual review, distinct route/theme mapping, 3D avatar, real-device accessibility/performance remain open. | Exact-source captures, compact/large-text/TalkBack, keyboard, real frame timing. |
| 21 · Extended | Document Studio text import and selected existing automation paths | Partial. Broader office, games, CRM, driving and media catalog not verified individually. | Feature-specific tests; finance information only, no payments; safe driving UX. |
| 22 · Security | `CapabilitySandbox`, `PromptInjectionSanitizer`, `FinancialScreenPolicy`, SQLCipher, checkpoint/secret masking foundations | Partial. Verify every new integration is fail-closed and that permissions are revocable. | Threat review, boundary tests, least privilege, cancellation and redaction. |
| 23 · Performance | Screen frame backpressure and adaptive orb; no physical benchmarks from static audit | Partial. Measure and improve before claiming advantage. | Repeatable CPU/GPU/RAM/latency/power/thermal/endurance results. |
| 24 · Production | Prior debug APK, emulator tests and signature verification | Pending. No final production-signed APK, platform upgrade proof or live service release. | Authorized signing, in-place upgrade, final test matrix and direct verified APK. |

## Phase A update: Android action scope

First batch: native Wi-Fi/Bluetooth settings navigation; accepted app or Home launch is distinguished from verified foreground state; model-facing screen labels are bounded and treated as untrusted. These are scoped improvements, not broad Maya cross-app parity. See [Phase A implementation and remaining gates](A_AUTOMATION_COMPLETION_REPORT.md).

## Dispatcher inventory

[All 308 catalog rows](Part%207/docs/parity/MAYA_TOOL_INVENTORY.md) mapped in a first source pass. Exact-source observations and bounded analogues are not runtime parity; unverified rows are not claims of absence.

## Runtime evidence

- [Android 16 run on `fd1db30`](https://github.com/levinhocall/Jarvis-os/actions/runs/47531213144): 72 passed, 5 skipped in the primary suite. Mic-free Send retry was tested with a controlled response, exact history and the microphone staying off. Not a live Gemini test. CI verified the debug APK and signature.
- [Android UI evidence on `2c43aa8`](https://github.com/levinhocall/Jarvis-os/actions/runs/47561181530) and [lint/JVM](https://github.com/levinhocall/Jarvis-os/actions/runs/47561181515) passed. Separate screenshot review does not establish real-device behavior.
- The supplied Maya report is static evidence. Its tool counts and source observations do not establish every handler is deployed or available, nor measured voice accuracy, latency, battery life, graphics performance or server behavior.

### Phase A follow-up: public YouTube search

JARVIS has a results-only navigation route for supported English/Hinglish requests, separated from autoplay in local commands, Live and missions. Rendered results, browser fallback and Maya workflow parity are not verified on a device.

Phase A follow-up: bounded stop at dispatch checkpoints, input-language routing, passive screen freshness checks, and reviewed-only workflow variables are implemented. Full phone automation parity, generalized workflow learning and real-device verification remain open.
