# Tablo Signal Toolbox — Integrated Dashboard / Tone / Native Report Update

This bundle contains the coordinated source changes prepared from the source archive supplied on 2026-12-11.

## Files
- `app/src/main/java/com/tablotoolbox/signal/MainActivity.kt`
  - Opens the dual-tuner dashboard after login / saved-session validation.
  - Adds Dashboard / Channels / Diagnostics navigation.
  - Adds blue and purple rounded tuner panels, central Picture Quality gauge, rounded remote-focusable controls, and real Tablo tuner occupancy display.
  - Central gauge and tone use the lowest valid score among active tuners.
  - Adds periodic physical tuner snapshot refresh.
  - Generates the runtime native-library report after FFmpeg starts.
- `app/src/main/java/com/tablotoolbox/signal/ToneEngine.kt`
  - 100% is continuous.
  - Lower scores produce increasingly spaced, gentle beeps.
  - Missing measurement is silent; no zero-score buzz.
- `app/src/main/java/com/tablotoolbox/signal/NativeCodecDetector.kt`
  - New runtime report writer.
  - Writes `filesDir/diagnostics/native-codec-report.txt`.
  - Compares APK-packaged native libraries with libraries mapped in the app process and records CPU feature lines.

## Apply
Extract this ZIP into the project root (`~/Downloads/TabloSignalToolbox`) and allow it to overwrite the two existing Kotlin files. The new detector file will be added.

The original project backup should remain untouched.

## Build on the Ubuntu project machine
```bash
clear
cd ~/Downloads/TabloSignalToolbox || exit 1
"$HOME/.local/share/tablo-gradle-wrapper/gradlew" :app:testDebugUnitTest :app:assembleDebug
```

APK output:
`app/build/outputs/apk/debug/app-debug.apk`

## Important validation note
This source bundle was prepared from the supplied source archive. The Android SDK and local FFmpegKit AAR were not included in that archive, so a full Android Gradle build and ONN runtime test have NOT been performed here. Run the build above before installing. If Gradle reports an error, share the complete error output before installing the APK.

The native report distinguishes packaged libraries from libraries mapped at runtime. A mapped NEON-labelled library is evidence that it was loaded, but the report does not claim to prove that a particular decode executed NEON instructions.
