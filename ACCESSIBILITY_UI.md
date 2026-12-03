# Phase 2 Android UI accessibility

- Voice status has accessible text and does not rely on color. Decorative orb detail and marks should not create duplicate TalkBack stops.
- Primary actions in Home, Chat and Voice use 48 dp targets and accessible labels. Check focus after opening Workspace, history and provider setup.
- Home allows vertical scrolling in shorter windows and with larger fonts. The primary shell applies status bar, cutout, navigation bar and IME insets.
- Presentation respects the existing reduced-motion preference and system animator setting. Opening Chat or Voice does not authorize microphone capture; voice startup is explicit.

TalkBack, large text, screen rotation and compact width must still be exercised on the app. Distinguish emulator, physical device and source evidence. Advanced screen-reading and automation are out of scope.
