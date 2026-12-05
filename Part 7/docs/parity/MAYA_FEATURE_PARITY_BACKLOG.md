# Maya-inspired JARVIS feature parity

Scope: the Maya 5.2.71 Level 1 and Level 2 reports inform product and engineering goals, not implementation source, a reuse license, or proof of runtime behavior. This is a broad backlog, not a personal-use-only shortlist. Each item should reuse existing JARVIS code and be independently verified before being described as complete.

| Track | Reuse in JARVIS | Open work and acceptance evidence |
| --- | --- | --- |
| Voice and conversation | Vosk, optional Hindi pack, shared microphone ownership, Gemini Live, AEC3, Silero and Smart Turn | Separate text chat from microphone sessions, Hindi/Hinglish noise and interruption benchmarks, evaluate residual echo, second-stage wake checks and licensed optional offline neural TTS. Compare battery and accuracy on physical phones. |
| Phone and accessibility | Consent-based screen read, OCR, typed actions, reviewed macros and cancellation | Build opt-in, bounded workflows for supported apps, verify results and stop on ambiguous or protected screens. No authentication, lock-screen or other platform-control bypass. |
| AI tools and Dots | Provider adapters, typed registry, MissionEngine, checkpoints and approvals | Progressive tool exposure, safe retries, traceable results and owner-scoped durable workers; validate one complete hosted task before expanding. |
| Coding and integrations | Coding UI, Termux bridge, read-only GitHub client, private task queue | Authorized repo workflows and isolated builds; verify permissions, logs, artifacts and cancellation. Optional device bridge, smart home and provider integrations need enrolled devices or scoped credentials. No unrestricted shell or offensive workflows. |
| Work and media | Local reminders, notes, OCR, existing document and media entry points | Camera and document workflows, exports, research, business tools, messaging and social drafts; any external effect must use the applicable authorization/approval. Media helpers must respect app and platform controls. |
| Memory | Encrypted Room/SQLCipher, export/import and standalone FastAPI/SQLite/MiniLM | Evaluate opt-in on-device semantic recall, then test backed-up data recovery. Do not turn on cloud sync by default. |
| Experience and extensions | AMOLED, reactive orb, overlay and wallpaper foundations | Avatar and appearance packs, workspace widgets, whiteboard and optional games/coaching; verify lifecycle, accessibility and low-RAM behavior. |
| Transport and performance | Session resumption, process recovery and existing audio/render lifecycle | Deprioritize periodic screen frames when the outbound socket queue is busy, then measure slow-network behavior. Profile CPU, RAM, thermals and battery before adding heavier models. |
| Deployment and release | Authenticated private-task backend and Android emulator CI | Validate an authorized private HTTPS deployment, device upgrade with data retained, essential end-to-end tests, and signed APK. No paid hosting or production signing without authorization. |

Use original code and assets, or upstream components with verified licenses. Preserve JARVIS's current working paths and approval boundaries.
