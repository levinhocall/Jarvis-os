# Contributing

Open the directory for the tutorial you intend to change. For current application work open Part 7. Preserve the repository attribution and third-party notices. Keep model provenance and migration fixtures alongside their consumers.

From Part 7, use JDK 17 and the Android SDK versions listed in ARCHITECTURE.md. Run the following before proposing Android changes.

```sh
./gradlew clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 scripts/verify-directive-migration.py
python3 scripts/verify-directive-migration.py 7 8
```

On a disposable API 36 emulator, run `./gradlew :app:connectedDebugAndroidTest`. For renderer changes run both WebGL scripts using Playwright and a matching Chromium. Set CHROMIUM_EXECUTABLE_PATH if Chromium lives outside /usr/bin/chromium.

For backend changes run `python -m unittest discover -s tests` in memory-backend with the API and numerical dependencies installed. Tests create temporary databases and substitute embeddings. For CI service changes run `npm ci --ignore-scripts && npm test` inside .github/actions/ci-services.

When removing resources, check generated bindings, manifests, XML references, dynamic lookups, CMake inputs, test resources and release download links. Include the verified commit and the test environment in the pull request. [Android SDK tooling](https://developer.android.com/tools/sdkmanager)
