# Phase 2 Android UI accessibility

- Voice status has accessible text and does not rely on color. Decorative orb detail and marks should not create duplicate TalkBack stops.
- Primary actions in Home, Chat and Voice use 48 dp targets and accessible labels. Check focus after opening Workspace, history and provider setup.
- Home allows vertical scrolling in shorter windows and with larger fonts. The primary shell applies status bar, cutout, navigation bar and IME insets.
- Presentation respects the existing reduced-motion preference and system animator setting. Opening Chat or Voice does not authorize microphone capture; voice startup is explicit.

Large-text landscape (1.5×), real portrait Chat keyboard and core rotation have passed on an Android 16 emulator. Voice and Hands-free primary actions pair the shared on-accent label with the actual accent fill. The calculated palette ratios are 5.91:1 Light, 6.71:1 Obsidian and 7.66:1 AMOLED; an Android inflation test checks the actual resolved foreground and background for the scoped controls. This does not certify all app views or cover TalkBack, physical devices or foldable posture. Distinguish emulator, physical device and source evidence. Advanced screen-reading and automation are out of scope.
