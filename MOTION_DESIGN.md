# Phase 2 motion design

Motion should explain where an interaction moved or what the assistant is doing. Standardize small touch feedback near 140 ms and ordinary screen/element transitions near 220 ms, within the existing native motion pipeline. On critical controls do not wait for a flourish to finish. No animated decoration is required when showing content, permissions, or errors.

- **Inputs and navigation:** ripple and focus state immediately; transitions should not block Back, voice controls, or keyboard entry. Prefer fading and small translations to bounces or large moves.
- **Assistant status:** Idle/standby should settle; Listening, Thinking, Speaking, Executing and Error are only communicated when the real service state supports them, paired with readable labels. Use small palette interpolation and reserve higher-energy motion for actual activity.
- **Reduced motion:** honor Android Animator Duration Scale and the existing JARVIS reduced motion preference (`VisualMotionSettings`). Never replace the textual status with animation. Motion should not create repeated TalkBack announcements.
- **Lifecycle:** stop continuous rendering when hidden, detached, in background, or with reduced motion enabled; verify on-device where available.
- **Phase 3 remains out of scope:** the above establishes UI behavior, not a new audio-reactive engine, microphone sampler or GPU rendering stack.

The shared `JarvisDesign` durations are defaults for new UI. Existing independent renderers retain their controls and must be measured separately. This document is a motion contract, not a performance result.
