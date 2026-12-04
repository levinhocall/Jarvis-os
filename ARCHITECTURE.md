# Architecture

Part 7 is the active Android application. Parts 1–6 are independent tutorial snapshots with their own settings, app module, wrapper and assets. Their project-relative paths support direct Android Studio import. Moving their repeated Vosk files into a common directory would change that contract.

| Boundary | Implementation and data flow |
|---|---|
| Android entry | Launcher aliases target MainActivity. The manifest declares separate microphone, media projection, wallpaper, voice interaction and accessibility components. Runtime permission and system role grants control access. |
| UI | Native layouts and Kotlin activities coexist with Compose and bundled WebView assets. OrbWebHost uses WebViewAssetLoader. WallpaperCatalog resolves raw resources by name at runtime. |
| Voice | VoskModelManager prepares bundled recognition and speaker assets off the UI thread. Optional neural wake processing crosses the neural-runtime module’s Java boundary into LiteRT. ONNX Runtime supplies additional local inference. The JNI echo-cancellation library compiles from a digest-pinned WebRTC archive in CMake. |
| Local data | Room schema v9 and SQLCipher support on-device storage. MemoryDatabase registers migrations from v1 through v9. Historical exports and instrumentation fixtures have distinct consumers even where their contents match. |
| Optional backend | The Part 7 Gradle build sets the memory-sync endpoint to empty. Independently, FastAPI serves embeddings and scoped memory over HTTP. Sentence Transformers supplies vectors. SQLite stores content, embeddings, timestamps and tombstones. BEGIN IMMEDIATE serializes conditional writes. List synchronization uses timestamp and ID cursors. Search scores active rows within one scope in process. |
| Build and distribution | Part 7 uses compile/target SDK 36, min SDK 26, Gradle 8.11.1, NDK 28.2.13676358 and CMake 3.22.1. Verification, emulator testing and optional APK publication have separate workflows. |

## Phase 2 presentation

See [UI architecture](UI_ARCHITECTURE.md) and [design system](DESIGN_SYSTEM.md). Part 7 retains its existing runtime boundaries. Shared resource palettes serve XML and the Compose bridge; reusable read-only workspace components do not activate agents or remote operations.

### Phase 3 voice presentation

The native Voice screen consumes the conversation service’s existing derived audio facts through the lifecycle-aware presentation store. The renderer does not own microphone, TTS, network, or task execution. See [voice orb architecture](VOICE_ORB_ARCHITECTURE.md), [graphics](GRAPHICS_ENGINE.md), and [audio boundaries](AUDIO_VISUALIZATION.md).
