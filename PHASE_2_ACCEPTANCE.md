# Phase 2 acceptance status

Phase 2 is in progress in [draft PR #18](https://github.com/levinhocall/Jarvis-os/pull/18). Do not merge on the basis of this checklist alone.

| Area | Last established evidence | Still to verify |
| --- | --- | --- |
| Baseline and scope | Source audit and routed-screen inventory against `62b97d5`; Phase 1 clean build, signature and 47 API 36 tests passed. Phase 2 changes use the active Part 7 target. | Distinguish presentation changes from unverified secondary routes. |
| Core visual direction | Real Android 16 screenshots of Home, Chat, Voice, Settings, Setup and Coding at 320×640. Home/Chat shown in Obsidian, Light and AMOLED. Latest inspected candidate `90b5a48` removed the Coding dock overlap. | Retest current and subsequent revisions. User design images are reference material, not emulator evidence. |
| Core functional UI | Existing chat history and attachment handling, explicit-start Voice controls and optional on-device setup. Theme change persists. `90b5a48` JVM, lint and Android runtime checks passed. | Existing text send still requires a LIVE session; no text-only transport was added. Check interaction and regression on the current revision. |
| Operational secondary screens | Memory, Permissions, Controls, hands-free settings and Privacy Shield are staged across draft candidates. Theme and route changes are presentation-only. | View current exact-source screens and test breakpoints/return navigation. Specialized activities that still use legacy UI are not marked redesigned. Do not request owner credentials or real permissions for a demo. |
| Accessibility and responsive | Accessible labels, 48dp targets, focus/navigation and reduced-motion paths were added where relevant. | Hosted 1.5× font, landscape and real-IME assertions; in-person TalkBack and foldable validation remain unverified. |
| Performance | Disposable-emulator launch observations are available with screenshot artifacts. | Record emulator frame observations with methodology, not a hardware 60 FPS sign-off. Physical benchmarks still needed. |
| Release evidence | The draft `90b5a48` signed debug APK and checksum were shared. | A candidate needs green JVM/lint, runtime, source-linked UI evidence and signed APK of the same final revision. No merge, signed release, tagging or Phase 3 work here. |

Do not treat Dot, dedicated GitHub workspace, advanced audio or agent-execution design foundations as working new capabilities. No fake data or new automation is included.
