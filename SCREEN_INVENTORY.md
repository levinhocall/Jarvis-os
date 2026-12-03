# Android screen inventory

Baseline: `62b97d5`, `Part 7/app/src/main`. “Routed” means a launcher, button, system, intent or service route was found in source; it is **not** evidence of a run on an emulator or phone. External services, grants, sensors, hardware and user credentials may be required. Not every class in the source is a current destination. Emulator verification belongs in the UI test report.

| Surface | Current route and implementation | Redesign or verification requirement |
|---|---|---|
| Launcher / initial setup | Launcher aliases → `MainActivity`. Android theme/launcher plus startup and permission handling; no standalone multi-screen onboarding flow found. | Preserve package/aliases. Verify cold launch and independent permission denial; only advertise actual setup. |
| Home | `MainActivity` → `HomeFragment`, XML with renderer, repeated shortcuts, status, errors, memory, language and screen share. | Primary reference-led screen. Retain real handlers and disable unsupported actions instead of faking results. |
| Chat and New Chat | Main dock/Home → `ChatFragment`, XML/RecyclerView; new conversation confirmation, local session repository, composer and system attachment picker. | Preserve existing data and LIVE/no-implicit-mic guard. Verify persistence, scroll position, IME and failure. |
| Chat history / search | `ChatHistoryBottomSheet` exists; no active caller found. History data exists via conversation repository. No standalone active search route found. | Wire and verify a real route or mark as not delivered; no fake threads. |
| Voice | Home voice or Feature Hub → `VoiceModeActivity`, XML + orb presenter; transcript, controls, permission/setup recovery and renderer appearance. | Keep session ownership, actual status, mute/end/interrupt, optional transcript, reduced motion. |
| Voice enrollment / wake / hands free | `VoiceEnrollmentActivity`, `WakeWordActivity`, `HandsFreeActivity`; Settings/Controls/Hub. | Keep enrollment/test/removal, runtime microphone privacy and device prerequisites. |
| Settings / theme | Main → `SettingsFragment`; `ThemeSelectionBottomSheet`, profile, locale, voice, memory, apps, privacy, security PIN and app identity. `SettingsActivity` also declared; no launcher route found. | Centralize appearance tokens/preferences, preserve existing values and subordinate screens. |
| Persona / AI provider | Settings or Hub → `PersonaActivity` and `ApiConnectionActivity`; also Voice settings route. | Keep real local preferences and provider validation; don't require a key in tests. |
| Controls / permissions | Main → `ControlsFragment`; Settings/Hub/Controls → `PermissionActivity`; Android grants via system settings. | Maintain distinct grant explanations and correct denied/revoked outcomes. |
| Privacy / Overlay avatar | Settings/Hub → `PrivacyShieldActivity`, `OverlayAvatarActivity`. | Retain safeguards and separate overlay permission; no new always-on service. |
| Tools / workspace search | Home → `FeatureHubActivity`, programmatic searchable registry and additional tools; Controls links All Tools. | Preserve registry coverage. Hub is preferred secondary navigation. |
| Coding & Dev | `CodingDevFragment` registered in shell. Environment-dependent Git/test/build/command/log UI. Inspect visible entry after dock change. | Preserve approval gates and expose only supported paths; future editor/GitHub workspace is not an active control. |
| Missions / workflows | Dock/Hub → `MissionDeskActivity`, including workflow-library intent and `WorkflowBuilderDialog`. Hub has active-task controls and persisted Mission History dialogs. | Keep truthfully reported progress, cancellation, permission gating and persisted history. |
| Memory / Recall | Dock/Settings/Hub → `MemoryActivity`; local list/CRUD and `RecallCoreBottomSheet` source. | Preserve encrypted persistence, deletion confirmation and empty/error states. |
| Screen assistance / Vision | Home → Android media-projection consent and live frame verification; Hub → `NeuralLensActivity`. | Keep capture separate from camera, require active session where applicable, distinguish stop/denied/no frames. |
| Notifications | Hub → `NotificationHistoryActivity`; separate link to Android notification-listener settings. | History depends on actual access/data; never grant implicitly. |
| Documents / Browser | Hub → `DocumentStudioActivity`, `JarvisBrowserActivity`. | Keep system picker, existing local document behavior and safe browsing constraints. |
| Appearance / avatar / media / logs | Hub → `AuraControlActivity`; Aura → `AvatarStudioActivity`, `MediaStudioActivity`, `DecisionLogsActivity`. Some logs also have notification route. | Preserve state, real actions and provider boundaries; verify nested Back. |
| Wallpapers / Map | Hub → `VideoWallpaperActivity`, Android plasma wallpaper picker and `AmoledMapActivity`. | Preserve OS preview/activation, map network/permission behavior and system returns. |
| Ideas / learning | Hub → `IdeasActivity`, `EnglishTeacherActivity`. | Distinguish local data vs provider-backed calls. |
| Extra directives | Hub → `BrainDumpActivity`, `HermesContextActivity`, `AirGesturesActivity`, `NetworkAuditActivity`, `AirspaceRadarActivity`, `PolyglotActivity`. | Preserve all routes; verify prerequisites/error paths without presenting unavailable sensor/network/provider results as verified. |
| Whiteboard | `WhiteboardActivity` from conversation tool via service. | Validate controlled route if environment supports it; not a primary tab. |
| Emergency contact | `EmergencyContactActivity` from Aura or monitor notification. | Preserve opt-in and cancellation. Don't trigger a call during UI verification. |
| Updates | `UpdatesFragment` source; no primary navigation caller found. | Inventory as dormant boundary, not a shipped notification center. |
| Independent Dots, detailed Projects/GitHub/editor/terminal/artifact dashboards, usage center | No complete user-facing suite found at this baseline. Existing workbench/mission/log facilities are separate and must not be misrepresented. | Document interface foundations where useful. Avoid empty placeholder navigation or fake data. |

The Phase 2 draft connects the visible Chat history control to the existing Room-backed sheet. Its local search filters the most recent 100 stored message records grouped into visible turns, not the entire archive, contacts, attachments or external sources. It leaves saved conversations and the existing confirmed delete action unchanged.
