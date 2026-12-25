# TabloSignalToolbox Build Setup Verification Report

**Report Date:** 2026-12-25
**Canonical Project:** /home/mike/Git/TabloSignalToolbox
**GitHub Repository:** mike111769/TabloSignalToolbox
**Branch:** main
**Verified Commit:** 6d792503000bcf2283a66c33ddfd6651d4e6f8a9

---

## 1. Shared Gradle Wrapper

### Existence
- **Path:** `/home/mike/.local/share/tablo-gradle-wrapper/gradlew`
- **Status:** EXISTS and executable ✅
- **Size:** 5,766 bytes
- **Permissions:** rwxrwxr-x (owner: mike)

---

## 2. Gradle Distribution Version

### Wrapper Configuration
- **File:** `/home/mike/.local/share/tablo-gradle-wrapper/gradle/wrapper/gradle-wrapper.properties`
- **Distribution URL:** `https://services.gradle.org/distributions/gradle-8.11.1-bin.zip`
- **Gradle Version:** 8.11.1

### Cached Distribution
- **Cache directory:** `/home/mike/.gradle/wrapper/dists/`
- **gradle-8.11.1-bin:** Cached ✅
- **gradle-8.7-bin:** Also cached (not required by this wrapper config)

### Runtime Verification
- `gradlew --version` output confirms Gradle 8.11.1 ✅
- Kotlin: 2.0.20
- Groovy: 3.0.22
- Ant: Apache Ant 1.10.14
- Launcher JVM: 17.0.21.1 (Ubuntu)
- OS: Linux 7.0.0-48-generic amd64

---

## 3. Java Version and AGP 8.9.2 Compatibility

### Installed Java
- **Version:** openjdk 17.0.21.1 (2026-11-17)
- **Build:** 17.0.21.1+2-1-26.04.1-Ubuntu
- **JVM:** OpenJDK 64-Bit Server VM (mixed mode, sharing)
- **javac:** 17.0.21.1

### AGP 8.9.2 Compatibility
- **AGP 8.9.2 minimum JDK:** JDK 17
- **Installed JDK:** 17.0.21.1 ✅
- **Compatibility:** Compatible ✅

---

## 4. Android SDK

### Location
- **SDK path from local.properties:** `sdk.dir=/home/mike/android-sdk`
- **ANDROID_SDK_ROOT environment variable:** Not set (not required)
- **ANDROID_HOME environment variable:** Not set (not required)
- **SDK directory exists:** /home/mike/android-sdk ✅

### Platform 35
- **Android platform 35:** Installed ✅
- **Path:** `/home/mike/android-sdk/platforms/android-35/`
- **Required for:** compileSdk = 35 ✅

### Build Tools
- **Build tools 35.0.0:** Installed ✅
- **Build tools 34.0.0:** Installed ✅
- **Required:** AGP 8.9.2 typically requires build-tools 35.x or 34.x ✅

### Platform Tools
- **Installed:** Yes ✅
- **Includes:** adb, fastboot, sqlite3, etc.

### NDK
- **NDK r27c (27.2.12479018):** Installed ✅
- **NDK r27 (27.0.12077973):** Also installed
- **Required:** NDK r27c (27.2.12479018) per build.gradle.kts ✅

---

## 5. FFmpegKit AAR

### File Presence
- **Path:** `app/libs/ffmpeg-kit.aar`
- **Size:** 34,447,090 bytes (~33 MB) ✅
- **Permissions:** rw-rw-r--

### Content Integrity
- **armeabi-v7a libraries:** 19 entries found ✅
- **Native libraries present:** libavcodec, libavdevice, libavfilter, libavformat, libavutil, libswresample, libswscale, libc++, libffmpegkit
- **Architecture:** 32-bit ARM (armeabi-v7a) ✅
- **Matches build requirement:** abiFilters = armeabi-v7a only ✅

---

## 6. Root-Level Gradle Wrapper

### Current Status
- **gradlew at project root:** NOT FOUND ❌
- **gradle/wrapper/ at project root:** NOT FOUND ❌
- **Root wrapper directory:** None exists

### What Would Be Needed
To enable a project-local Gradle wrapper, the following would be required:
1. Copy `/home/mike/.local/share/tablo-gradle-wrapper/gradlew` to project root as `gradlew`
2. Copy `/home/mike/.local/share/tablo-gradle-wrapper/gradle/wrapper/` to project root as `gradle/wrapper/`
3. Ensure `gradlew` is executable
4. Optionally, run `wrapper` task to regenerate wrapper with project-specific settings

**No wrapper was created or modified during this inspection (read-only).**

---

## Compatibility Summary

| Component | Required | Installed | Status |
|-----------|----------|-----------|--------|
| Gradle Wrapper | 8.x (from wrapper config) | 8.11.1 | ✅ Compatible |
| Java/JDK | 17+ | 17.0.21.1 | ✅ Compatible |
| Android Gradle Plugin | 8.9.2 | Declared in build.gradle.kts | ✅ Declared |
| compileSdk | 35 | android-35 installed | ✅ Installed |
| targetSdk | 34 | Platform available | ✅ Available |
| minSdk | 24 | Platform available | ✅ Available |
| Build Tools | 35.x | 35.0.0 installed | ✅ Installed |
| NDK | 27.2.12479018 | Installed | ✅ Installed |
| FFmpegKit AAR | armeabi-v7a | 33 MB, 32-bit ARMv7 | ✅ Present |
| Root Gradle Wrapper | project-local gradlew | Not found | ⚠️ Missing |

---

## Remaining Setup Requirements

1. **Root-level Gradle Wrapper:** No project-local `gradlew` exists at `/home/mike/Git/TabloSignalToolbox/`. The shared wrapper at `/home/mike/.local/share/tablo-gradle-wrapper/gradlew` is available and functional, but for standard Gradle project conventions, a project-local wrapper should be added (copy from shared location).

2. **No builds executed:** This was a read-only verification only. No build was run.

3. **No modifications made:** No source, configuration, Gradle, or wrapper files were changed.

---

**Audit Method:** Read-only inspection only. No source changes, configuration changes, Gradle modifications, wrapper creation, or builds executed.
