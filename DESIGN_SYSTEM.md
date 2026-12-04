# JARVIS OS ULTIMATE: Phase 2 design system

**Direction:** a quiet workspace, with the assistant’s motion and status taking focus rather than large neon containers or competing decorative elements. The Android prototype images are product references, not screens to trace or assets to ship. System and conversation controls should stay legible and immediately recognizable.

## Foundation

| Token | Light | Obsidian Dark | Pure AMOLED |
|---|---|---|---|
| Screen | #F7F8FA | #0B0D10 | #000000 |
| Surface | #FFFFFF | #14171C | #0D0D0F |
| Elevated control | #EDF1F6 | #1C2026 | #17171B |
| Primary text | #17191D | #F5F7FA | #FFFFFF |
| Muted text | #566170 | #A0A7B4 | #A3A3A9 |
| Accent | #245BD7 | #5B9CFF | #6DA8FF |
| On accent | #FFFFFF | #0B1423 | #081424 |
| Decorative border | #D8DEE8 | #343C48 | #37383F |

The values live in `Part 7/app/src/main/res/values/phase2_palette.xml`; View styles consume existing semantic attributes (`themeBg`, `themeSurface`, `themeInputBg`, `themeTextPrimary`, `themeTextMuted`, `themeAccent`, `colorOnPrimary`). Borders are decorative and should not be the only cue for an actionable control or keyboard focus. `JarvisDesignTheme` provides the same core role colors for new Compose components; legacy red, sunset and custom still use their existing View themes and are not separately mapped in the Compose bridge. Do not add duplicate per-screen hex values for these roles.

Use Android sans-serif/medium for UI and platform monospace for code where supported. Their system fallback covers scripts such as Hindi without bundling a font. Use sp for text and preserve platform font scaling. Base rhythm is 8, 16 and 24dp; typical primary-control radius 20dp; touch targets at least 48×48dp. Prefer a solid elevated surface, gentle selected fill and visible action labeling. Reserve motion and expressive color for real assistant state. Reuse platform/Material interaction and focus feedback. Disabled or unavailable states need plain text explanations and must not claim work is underway.

## Appearance behavior

Settings > Appearance persists the existing app preference and updates the theme. Follow system resolves to Light or Obsidian based on Android UI mode; AMOLED stays dark with an explicitly black screen background. The established quick theme cycle remains System → Light → Obsidian; the full picker also exposes AMOLED and prior Red, Sunset, and custom colors. AMOLED does not override an explicitly chosen in-app wallpaper. No database migration, vendor font or new dependency.

## Verification and limits

`AppearancePaletteInstrumentedTest` checks persisted AMOLED, true-black background lookup, core text on three background roles, and on-accent contrast. It does not establish whole-app visual accessibility. Custom colors and legacy routes may override global tokens or contain hardcoded accents; verify these per surface. Use before/after emulator artifacts and real large-text/TalkBack passes before claiming broad redesign compliance.
