# Phase 2 UI architecture

Part 7 keeps the retained Fragment and Activity routes and progressively updates presentation. Existing services, Room, credentials, permission ownership, routing constants, and configurable legacy renderer assets are preserved. Home and Chat no longer render the old permanent dock. The Home Workspace menu reaches existing Voice, Missions, Memory, Coding, Controls, Vision, feature launcher and Settings actions.

| Surface | UI responsibility | Source of truth |
|---|---|---|
| Home and Workspace | Greeting, composer gateway, voice status/entry and contextual tools | Existing MainViewModel, voice snapshot and missions; system/app theme |
| Chat | Turns, attachments, empty state, composer and history | Existing conversation repository, live-session gate and attachment sanitation |
| Voice | Session controls, visual state, transcript and error/setup actions | VoicePresentationSnapshot, existing conversation service and mission execution |
| Appearance | Theme selection and settings | Shared skin attributes and existing persisted preferences |

The native orb is passive rendering, not a microphone or agent service. Home can still use the configured renderer. The legacy orb host retains its local-only WebView policy and pauses when not shown. Existing Phase 1 audio, database and accessibility behavior remains under regression test.

Dots, autonomous coding, GitHub operations and floating assistance must bind to verified capabilities before enabling controls. Use stable IDs and explicit idle, unavailable, approval, running, partial and error states. A code diff or artifact view receives actual repository/build data. This presentation adds no remote integration or overlay permission.

Work in progress. See the screen inventory for surfaces not yet restyled.
