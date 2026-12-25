# TabloSignalToolbox Android Debug Build Completion Report

**Report Date:** 2026-12-25
**Canonical Project:** /home/mike/Git/TabloSignalToolbox
**GitHub Repository:** mike111769/TabloSignalToolbox
**Branch:** main
**Baseline Commit:** 6d792503000bcf2283a66c33ddfd6651d4e6f8a9
**Build Commit:** 7432133d61505460ef732b811dc9863041b906ef

---

## Build Result: BUILD SUCCESSFUL ✓

**Gradle Command:** `./gradlew :app:assembleDebug`
**Build Time:** 1m 42s
**Gradle Version:** 8.11.1
**Java Version:** OpenJDK 17.0.21.1

**Tasks:** 35 actionable tasks — 17 executed, 18 up-to-date

---

## APK Output

| Property | Value |
|----------|-------|
| Path | `app/build/outputs/apk/debug/app-debug.apk` |
| Full Path | `/home/mike/Git/TabloSignalToolbox/app/build/outputs/apk/debug/app-debug.apk` |
| Size | 70,883,601 bytes (~67.6 MB) |
| SHA256 | `3a8e0d082f88ca63cad090258a521e982385105d3b8a1856595da3279dceb918` |
| Timestamp | 2026-12-25 13:50 |

---

## APK Verification

### Native Libraries (armeabi-v7a)

All 18 expected native libraries present:

| Library | Status |
|---------|--------|
| libavcodec.so | ✓ |
| libavcodec_neon.so | ✓ |
| libavdevice.so | ✓ |
| libavdevice_neon.so | ✓ |
| libavfilter.so | ✓ |
| libavfilter_neon.so | ✓ |
| libavformat.so | ✓ |
| libavformat_neon.so | ✓ |
| libavutil.so | ✓ |
| libavutil_neon.so | ✓ |
| libc++_shared.so | ✓ |
| libffmpegkit.so | ✓ |
| libffmpegkit_abidetect.so | ✓ |
| libffmpegkit_armv7a_neon.so | ✓ |
| libswresample.so | ✓ |
| libswresample_neon.so | ✓ |
| libswscale.so | ✓ |
| libswscale_neon.so | ✓ |

### Packaging Validity

`unzip -t` result: **No errors detected in compressed data** ✓

### Required Components

| Component | Status |
|-----------|--------|
| AndroidManifest.xml | ✓ Present |
| classes.dex | ✓ Present |
| armeabi-v7a native libraries | ✓ All 18 present |

---

## Build Warnings (non-blocking)

Kotlin compilation produced deprecation warnings in `MainActivity.kt`:

- Line 177:16 — `var statusBarColor: Int` is deprecated
- Line 178:16 — `var navigationBarColor: Int` is deprecated
- Line 1452:18 — Declaration overrides a deprecated member

These are informational only and do not affect build success.

---

## Restrictions Honored

| Restriction | Status |
|-------------|--------|
| No project or Gradle cache cleaning | ✓ Honored |
| No Gradle/Java/SDK/NDK installation or update | ✓ Honored |
| No source file changes | ✓ Honored |
| No dependency or Kotlin version changes | ✓ Honored |
| No build configuration changes | ✓ Honored |
| No APK installation on ONN device | ✓ Honored (device testing is separate) |
| Python used for report creation | ✓ Honored |

---

## Completion Summary

The TabloSignalToolbox Android debug APK has been successfully built:

- **Build Result:** BUILD SUCCESSFUL ✓
- **APK Location:** `app/build/outputs/apk/debug/app-debug.apk`
- **APK Size:** 70,883,601 bytes (~67.6 MB)
- **SHA256:** `3a8e0d082f88ca63cad090258a521e982385105d3b8a1856595da3279dceb918`
- **Architecture:** armeabi-v7a (32-bit ARM) ✓
- **Native Libraries:** All 18 FFmpegKit libraries present ✓
- **APK Packaging:** Valid ✓

The APK is ready for device testing on the ONN box (separate task). No installation was performed.

---

**Audit Method:** Build executed via `./gradlew :app:assembleDebug`. Read-only verification of APK contents. No source modifications.
