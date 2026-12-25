# TabloSignalToolbox Task 1 — Back Button Correction Report

**Report Date:** 2026-12-25
**Canonical Project:** /home/mike/Git/TabloSignalToolbox
**GitHub Repository:** mike111769/TabloSignalToolbox
**Branch:** main
**Commit:** 7432133d61505460ef732b811dc9863041b906ef

---

## Task 1: Android TV Back Button Behavior Fix

### Problem

Pressing the Android TV Back button from the top-level dashboard screen did not exit the application. Instead, it navigated between the DUAL (dashboard) and CHANNELS screens in a loop, with no path to return to the Android TV launcher.

### Root Cause

`onBackPressed()` in `MainActivity.kt` handled `Screen.DUAL` (the top-level dashboard) by calling `renderChannels("Both tuner sessions were released.")`, which navigated to the CHANNELS screen instead of exiting. From CHANNELS, Back returned to DUAL, creating a navigation loop.

### Fix Applied

**File:** `app/src/main/java/com/tablotoolbox/signal/MainActivity.kt`
**Change:** `Screen.DUAL` case now calls `finish()` instead of `renderChannels(...)`.

### Back Button Behavior After Fix

| Screen | Back Button Action | Rationale |
|--------|-------------------|-----------|
| LOGIN | `finish()` | Exit app (unchanged) |
| CHANNELS | `renderDualScreen("Dashboard")` | Navigate "up" to dashboard (unchanged) |
| DIAGNOSTICS | `renderDualScreen("Dashboard")` | Navigate "up" to dashboard (unchanged) |
| DUAL (dashboard) | `stopAllDual()` + `finish()` | Exit to Android TV launcher (FIXED) |
| MONITOR | `stopTest(returnToChannels = true)` | Stop measurement, return to channels (unchanged) |

### Rules Honored

| Restriction | Status |
|-------------|--------|
| No `System.exit()` or termination hacks | Honored — uses standard `finish()` |
| Preserve login state and credentials | Honored — no data cleared |
| Preserve Back navigation within nested screens | Honored — CHANNELS→DUAL, MONITOR→CHANNELS |
| No modification to unrelated functionality | Honored — only `onBackPressed()` changed |
| Tuner sessions released before exit | Honored — `stopAllDual()` called first |

---

## Build Verification

| Property | Value |
|----------|-------|
| Build Command | `./gradlew :app:assembleDebug` |
| Build Result | BUILD SUCCESSFUL |
| Build Time | 17s |
| Gradle Version | 8.11.1 |
| Java Version | OpenJDK 17.0.21.1 |
| Tasks | 35 actionable (4 executed, 31 up-to-date) |

### APK Output

| Property | Value |
|----------|-------|
| Path | `app/build/outputs/apk/debug/app-debug.apk` |
| Size | 70,972,747 bytes (~67.7 MB) |
| SHA256 | 8425ea817db9da9b06ab51fb68bf6b1acb51e556daff544fa904316f050c5946 |
| Timestamp | 2026-12-25 14:04:58 |
| ARMv7 Libraries | All 18 present |
| APK Packaging | Valid, no errors |
| AndroidManifest.xml | Present |
| classes.dex | Present |

### Device Installation

| Property | Value |
|----------|-------|
| Target | `192.168.0.137:5555` (ONN 4K Streaming Box) |
| Android Version | 14 |
| Install Command | `adb -s 192.168.0.137:5555 install -r ...` |
| Install Result | Success |
| Installed Package | `com.tablotoolbox.signal` |
| Installed Version | 0.4.0 (versionCode=4) |

---

**Audit Method:** Source edit, Gradle build, APK verification, ADB installation. No unrelated functionality modified.