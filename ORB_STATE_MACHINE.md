# Phase 3 orb state machine

Truth still comes from the active conversation snapshot, its source-aware timing, and the existing task-state stream. Rendered states cover idle, listening, user speaking, processing, assistant speaking, interruption and recovery, mute, loss of connection, permission failure, and runtime error. The present mission execution indicator may affect palette when execution is truly active; it does not make screen reading, searching, coding, collaboration or approval appear active without event support. These future distinctions are integration boundaries, not claimed features.

Verified state remains in control; the full orb does not automatically switch from an error to idle on a timer. Palette transitions interpolate without delaying text or actions. The accessible state is the native text label; decorative orb color and audio strokes are not extra screen reader events.
