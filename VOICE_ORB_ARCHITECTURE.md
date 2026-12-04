# Phase 3 voice orb architecture

Status: implementation in progress; not merged, packaged or device-validated. The current Phase 2 theme, controls and navigation are the visual baseline. The Phase 3 worktree must be reconciled with the accepted Phase 2 commit before publishing.

## Design reference

The supplied still shows four useful treatments: a clean white-to-blue volume with slow-looking surface drift; a dense three-dimensional distribution of distinct blue points; curved cyan and violet fluid folds with controlled central shading; and a centered voice interface with secondary controls. The design uses these as visual direction, never as an asset. A still cannot establish the reference animation's cadence, easing or response to audio. Test the live implementation against those qualities separately.

The full orb should have a soft, lens-like core, directional lighting and visible dark separation between detail layers. Nearby particles should read as points, not a continuous neon border. A small orb uses the same identity and a lower density without independent high-power loops.

## Live integration boundary

- VoiceModeActivity collects the session's existing VoicePresentationSnapshot only while visible. Retain the verified textual status, permission gating and explicit mic interaction.
- Source of truth is the active conversation service. Mic levels derive from its existing echo-processed PCM path. No extra AudioRecord, media permission, analytics upload or audio storage.
- Gemini playback visualization uses accepted PCM measured against the active AudioTrack playback head. Android/external TTS use verified playback callbacks only; they get no fabricated waveform. Keep stale data and old interruption generations out of the rendered state.
- The previously available standalone Compose orb includes reusable shader, motion and particle code but is not the mounted VoiceModeActivity renderer. Integrate reusable pieces with the actual native Voice surface, preserving the Phase 2 Canvas and explicit legacy paths. The Home surface is separately budgeted and should not host a full visual loop.
- Start with the Android 13+ RuntimeShader path ([Android API reference](https://developer.android.com/reference/android/graphics/RuntimeShader)), with a native Canvas fallback for earlier APIs, disabled acceleration, or initialization failure. Do not infer performance from GPU support.

## Deferred checks

Systematic APK, physical microphone and TTS behavior, vendor GPU shader compilation, 60/90/120 Hz measurements, battery and thermal budgets, accessibility/TalkBack, and foldable checks are deferred to the owner's final verification request. Lightweight checks, unit cases and documentation should be kept with source. No new autonomous agent execution, Phase 4 work, or new audio engine is introduced here.

## First local integration slice

The dedicated voice Activity opts into a shared renderer; Home keeps its inexpensive Phase 2 surface and the explicit legacy path remains available. The runtime path renders only while the View and window are visible. A compact, non-cinematic gradient fallback is available without AGSL. The GPU surface uses analytic depth and fluid domain warping; three batches of projected particles add discrete depth. The adaptive policy lowers quality only after persistent frame misses and recovers slowly, subject to power, thermal and compatibility ceilings. No measured target is asserted.

The retained audio facts now include capture-generation microphone band proxies from the same frame, guarded by freshness, mute and interruption. Pending: complete settings, reusable mini orb surfaces, extended activity-state wiring, and Android execution of the prepared unit and future device tests. No user-facing setting is advertised before it drives the active renderer.

A reusable Compose mini orb is now used by the existing presentation-only Dot identity row. It uses cached Canvas shading, a fixed tiny point set and an optional shared host clock, never one GPU loop per row. It has no agent controller and does not invent activity.
