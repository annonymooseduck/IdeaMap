# IdeaMap Milestone 1 verification — 25 October 2026

- Debug application and Android instrumentation APKs: built successfully.
- JVM tests: 8 passed, zero failures/errors.
- Android lint: zero errors, 13 advisory warnings. These concern pinned dependency
  versions, KAPT versus KSP, and conservative free-space checks.
- APK permission audit: no INTERNET permission.
- APK backup XML audit: cloud and device-transfer exclusions are packaged.
- Debug APK signature: verified with Android SDK apksigner.
- Room schema: version 1 exported and included with the source.
- Gradle distribution SHA-256 and Android command-line tools repository checksum: matched.

The Android instrumentation suite compiled, but was not executed: adb found no
connected device. Microphone capture, playback, screen-lock behavior, Samsung power
management, permission flows and process termination still require the supplied
phone checklist. No physical phone tests are claimed.

Build command:

`gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest --no-daemon`

The app targets Android API 36 with minimum API 29. Android 17 compatibility must
be confirmed on the user's phone. No later milestones have been implemented.
