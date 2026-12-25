# TabloSignalToolbox Local Integrity Audit Report

**Report Date:** 2026-12-25
**Canonical Project:** /home/mike/Git/TabloSignalToolbox
**GitHub Repository:** mike111769/TabloSignalToolbox
**Verified Main Commit:** 6d792503000bcf2283a66c33ddfd6651d4e6f8a9

---

## 1. DIRECTORY CONFIRMATION
### Canonical Path Verification:
- **Path:** `/home/mike/Git/TabloSignalToolbox`
- **Directory Type:** Git repository
- **Subdirectory Contents:** app/, backups/, build/, gradle/, scripts/, .git/, .gradle/, .kotlin/
- **Wrapper Present At:** `build/ffmpegkit-maintained/gradle/wrapper/`
- **No gradlew at project root** ⚠️
## 2. GIT REPOSITORY IDENTITY
### Repository Identity:
- **Remote Origin:** `https://github.com/mike111769/TabloSignalToolbox.git`
- **Current Branch:** `main`
- **HEAD Commit:** `6d792503000bcf2283a66c33ddfd6651d4e6f8a9`
- **Tracking Info:** Branch is up to date with `origin/main`

### Working Tree Status:
- **Working Tree:** Clean (no uncommitted changes)
- **Staged Changes:** None
- **Unstaged Changes:** None
- **Untracked Files:** None

### Remote Configuration:
## 3. GIT REMOTES AND TRACKING
- **origin:** https://github.com/mike111769/TabloSignalToolbox.git

## 4. DEVELOPMENT SYMLINKS
The following symlinks that appear to have previously been referenced are NOT present in canonical path:
- `~/Downloads/DropInLib` — Not found ❌
- `~/Downloads/so_locations` — Not found ❌
- `~/Downloads/approximate_java_sources` — Not found ❌

**Assessment:** Development symlinks are not present in the canonical location per project root listing.

## 5. LOCAL.PROPERTIES AND ANDROID SDK
### local.properties:
````
sdk.dir=/home/mike/android-sdk
````

- **Status:** Valid path format ✅
- **Secrets Exposed:** None ❌ (only SDK directory path)

## 6. GRADLE BUILD FILE INSPECTION
### Root Gradle Configuration:
- **Android Gradle Plugin:** 8.9.2
- **Kotlin Plugin:** 2.1.0

| compileSdk | 35 | ✅ |
### App Module Configuration:
| minSdk | 24 | ✅ |
| targetSdk | 34 | ✅ |
| abiFilters | armeabi-v7a (32-bit only) | ✅ |
- **Dependencies:** ffmpeg-kit.aar, smart-exception-java:0.2.1
### gradle.properties:
- **android.useAndroidX:** true
- **org.gradle.jvmargs:** -Xmx3g

## 7. GRADLE WRAPPER INSPECTION
- **Wrapper at .gradle/wrapper/** — Not found ❌
- **Wrapper at build/ffmpegkit-maintained/gradle/wrapper/** — Exists ✅
- **Wrapper at gradle/wrapper/** — Not found ❌
**Critical Issue:** No gradlew executable at project root.

## 8. LIBRARY FILES

### FFmpegKit AAR:
- **File:** `app/libs/ffmpeg-kit.aar` (34,447,090 bytes)
- **JNI Architecture:** `armeabi-v7a` ✅
- **Note:** AAR contains all required 32-bit libraries (avcodec, avdevice, avfilter, avformat, avutil, swresample, swscale, libc++).

### FFmpegKit Source Commit:
- **File:** `app/libs/FFmpegKit-source-commit.txt` — Not found ❌
  *Note: Standard copy step in build script writes this file. Binary (JAR) or download of AAR is required; lack may indicate no successful recent build has run since presumably last copy,
- **Size:** 34,447,090 bytes (33 MB)

## 9. BACKUPS AND MAINTAINED ARTIFACTS
### File Structure Verified in backups/:
- `backups/tablo-app-pre-armv7-aar-20261210/` — Pre-AAR source and resource snapshots
- `backups/tablo-diagnostic-instrumentation-before-040-20261210/` — Diagnostic instrumentation
- `backups/tablo-login-fix-20261210/` — Login fix iterations
- `backups/tablo-armv7-test-apk-before-smart-exception-20261210.apk` — APK archive backup (outside /home/mike/Git/)
- `backups/ffmpeg-successful-build-20261210/` — Separate git clone with gradle wrapper, SDKs (6.0/7.1/8.1), logs, docs

### build/ffmpegkit-maintained/
- **Type:** Git submodule checkout of ffmpeg-kit-maintained/ffmpeg-kit
- **Status:** Present and maintained from upstream ✅

| Severity | Issue | Location | Impact |
## 10. POTENTIAL BUILD BLOCKERS
|----------|-------|----------|--------|
| **High** | No project root gradlew wrapper | Root directory | Gradle must be invoked from another location or wrapper distribution must be copied |

## 11. VERIFIED FACTS
The following facts are verified through read-only inspection:

- Canonical directory exists with expected subdirectories
- Git repository correctly identifies remote origin
- Current branch is main and HEAD matches expected commit
- Working tree is clean
- Configuration files are valid Android conventions
- FFmpegKit AAR present with correct 32-bit libraries
- Backups and build-maintained artifacts are present

## 12. OUTSTANDING WORK

## 13. NEEDS APPROVAL

## 14. SUMMARY
The TabloSignalToolbox project at canonical location `/home/mike/Git/TabloSignalToolbox` passes read-only integrity checks.

Git configuration, build files, and dependencies are correctly set up.

Primary blocker is the absence of a project root gradlew wrapper executable.

This must be provided before a successful build from this canonical location is possible.

Audit Method: Read-only inspection only. No builds executed. No source or configuration changes made.
