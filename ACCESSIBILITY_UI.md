# Phase 2 Android UI accessibility

- Voice status has accessible text and does not rely on color. Decorative orb detail and marks should not create duplicate TalkBack stops.
- Primary actions in Home, Chat and Voice use 48 dp targets and accessible labels. Check focus after opening Workspace, history and provider setup.
- Home allows vertical scrolling in shorter windows and with larger fonts. The primary shell applies status bar, cutout, navigation bar and IME insets.
- Presentation respects the existing reduced-motion preference and system animator setting. Opening Chat or Voice does not authorize microphone capture; voice startup is explicit.

Large-text landscape (1.5×), real portrait Chat keyboard and core rotation have passed on an Android 16 emulator. Voice and Hands-free primary actions pair the shared on-accent label with the actual accent fill. The calculated palette ratios are 5.91:1 Light, 6.71:1 Obsidian and 7.66:1 AMOLED; an Android inflation test checks the actual resolved foreground and background for the scoped controls. This does not certify all app views or cover TalkBack, physical devices or foldable posture. Distinguish emulator, physical device and source evidence. Advanced screen-reading and automation are out of scope.

## Physical-device checks pending

Use a dedicated test install or profile. Do not clear a user's existing app data to start a test, enter production credentials, or capture private transcripts. Record package/source, Android version, device, display/font settings, exact steps and actual results. Do not mark these checks passed based on emulator screenshots.

| Flow | What to verify on the device |
| --- | --- |
| Home and Workspace | TalkBack focus follows the visible hierarchy and returns to the opening control after dismissing Workspace. Check the same entry points at the largest supported font setting. |
| Chat, composer and history | The keyboard does not cover the send control. TalkBack announces the editor and search field distinctly; opening and dismissing history does not lose the conversation or leave focus behind the sheet. |
| Voice and settings | Opening Voice is silent with microphone denied. No grant happens until the user starts voice. State is announced without duplicate orb announcements; mute and end have meaningful labels. Check text readability in all three themes. |
| Rotation and reduced motion | Check landscape, rotation preservation, large font, navigation return and reduced-motion settings. Record issues by device instead of assuming foldable coverage. |
