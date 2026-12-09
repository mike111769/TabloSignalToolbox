# Tablo Signal Toolbox (Android TV)

Android TV source project for the ONN Google TV box and Tablo 4th Generation OTA DVR.

## Important: ONN 32-bit requirement

The ONN box reported `armeabi-v7a,armeabi` from `ro.product.cpu.abilist`. This project is therefore configured for **`armeabi-v7a` only**. It must not be built with a 64-bit-only FFmpeg package.

The maintained FFmpegKit project (`ffmpegkit-maintained/ffmpeg-kit`) does support building 32-bit ARM from source, but its ready-made Maven/GitHub AAR downloads do **not** include `armeabi-v7a`. The 32-bit AAR must be generated locally before building this app.

### Build the required 32-bit FFmpegKit AAR (Ubuntu)

The maintainer's build guide is here:
https://github.com/ffmpegkit-maintained/ffmpeg-kit/blob/main/docs/BUILD.md

Requirements:
- Ubuntu/Linux (the maintainer says the native build pipeline runs on Linux or macOS)
- OpenJDK 17
- Android SDK command-line tools and platform 35
- Android NDK r27c (`27.2.12479018`)
- Git and the native build dependencies listed in the maintainer's BUILD.md

From the project folder, run:

```bash
sudo apt update
sudo apt install -y autoconf automake libtool pkg-config curl git build-essential yasm nasm gperf texinfo bison ragel python3 python3-pip unzip zip wget meson ninja-build doxygen cmake autogen autopoint groff gtk-doc-tools libtasn1-bin openjdk-17-jdk
```

Install NDK r27c through Android SDK Manager / `sdkmanager` if it is not already installed:

```bash
sdkmanager "platform-tools" "platforms;android-35" "ndk;27.2.12479018"
```

Then run:

```bash
chmod +x scripts/build_ffmpeg_32bit.sh
./scripts/build_ffmpeg_32bit.sh
```

The script clones the maintained FFmpegKit source (including submodules), builds its LGPL `--full` variant while excluding 64-bit and x86 ABIs, verifies that the resulting AAR contains `jni/armeabi-v7a/`, and copies it to `app/libs/ffmpeg-kit.aar`. It records the exact source commit in `app/libs/FFmpegKit-source-commit.txt`.

**The script deliberately stops if the generated AAR does not contain 32-bit ARM libraries.** Do not remove that check or substitute the published 64-bit AAR.

The AAR is generated locally and is not included in this source ZIP. This keeps the repository upload manageable and ensures the binary is genuinely built for the target ABI. After running the script successfully, open the project folder in Android Studio and build the APK.

## What the app does

- Signs in to the Tablo account. The password is used for sign-in only and is not saved.
- Stores the returned account/device tokens encrypted with Android Keystore.
- Discovers the Tablo device URL from the account instead of hard-coding its current LAN IP.
- Loads the OTA channel lineup and keeps a local copy for up to 7 days. It checks for a refresh after 24 hours and also has a manual refresh button.
- Attempts the Tablo watch request immediately when a channel is selected (the equivalent of TabloView's **Try Anyway** action). It does not stop for a preliminary tuner warning. If Tablo rejects the request because the physical tuners are busy, the app reports that and does not start a measurement.
- Offers a normal single-channel test and an optional dual-tuner screen with two independent channel lists side by side. Each side can start, stop, and monitor its own Tablo session, FFmpeg process, percentage, and tone.
- Decodes the video with FFmpeg without displaying it, and calculates the same rolling picture-integrity percentage used by TabloView.
- Shows a wide, rounded red-to-yellow-to-green meter with a large numeric percentage. The optional tone is three beeps per second, from 220 Hz at 0% to 1,320 Hz at 100%. No-signal is represented by a low 110 Hz buzz.
- Stops FFmpeg and sends the Tablo session release request when the user presses Back, stops a tuner, or leaves the app.

This first cut lists OTA channels; it does not yet show a full program-by-program EPG grid.

## What the percentage means

It is not RF signal strength, antenna voltage, or dBm. Tablo does not provide that raw measurement through the stream API. The percentage estimates the share of broadcast video frames arriving intact. The meter follows FFmpeg's log for:

- packets dropped as corrupt;
- corrupt decoded frames;
- frames missing from the video timeline.

It uses the same 15-second startup-copy allowance, missing-frame threshold, and 3-second rolling badge average as TabloView's `app/reception.py`. A pause in FFmpeg progress is not scored as damage by itself; if frames arrive later, the timeline is checked for missing frames. If FFmpeg receives no frames for 5 seconds after progress had started, the badge changes to No Signal.

A low score points to missing/damaged picture data somewhere along the antenna-to-Tablo-to-stream path. A high, stable score while another playback app pauses suggests the pause may be farther downstream in the streaming/playback path, but this test alone cannot prove that distinction.

## Safety around recordings

The app attempts the watch request first rather than relying on a potentially stale tuner snapshot or asking for a second confirmation. Tablo decides whether it can assign a physical tuner; a rejected/busy response is shown as a busy condition. Every successful test reserves a tuner while it runs. The app does not currently read the Tablo's upcoming recording schedule, so stop tests when finished and avoid leaving one running near a scheduled recording.

The app also requests session release when it is stopped or backgrounded. As with any client, a network interruption can prevent the release request from reaching the Tablo; the Tablo may then hold that tuner until its own session timeout.

## Build the Android app (after the AAR step)

Open the `TabloSignalToolbox` folder in Android Studio. Gradle is configured to package only `armeabi-v7a` and expects `app/libs/ffmpeg-kit.aar` to exist. Choose **Build > Build Bundle(s) / APK(s) > Build APK(s)**. The debug APK should appear at:

`app/build/outputs/apk/debug/app-debug.apk`

Project settings:
- Android Gradle Plugin 8.9.2
- Kotlin Android 2.1.0
- compile SDK 35, target SDK 34, min SDK 24
- FFmpegKit: locally built maintained LGPL full AAR for `armeabi-v7a`

## Current build status / limitations

This is a source project, not a tested APK. The FFmpegKit 32-bit build script has been prepared from the maintainer's published build instructions, but it has **not yet been run in this workspace**. The complete Android application has also not been built or tested on the ONN device. The first real-device test must verify account sign-in, guide response shape, both simultaneous watch sessions, tuner refusal when truly busy, session cleanup, and real-time decoding. The meter warns when FFmpeg reports decoding below 0.95x real time, because a slow decoder can skew a frame-integrity reading.

The app currently selects the first profile and first Tablo device returned for the account. A multiple-device/profile picker and scheduled-recording look-ahead are not implemented yet.

## License and attribution

The reception-scoring port is derived from TabloView's `app/reception.py` and is provided under GPL-3.0; see `LICENSE`. Credit: JoeDV / TabloView, https://github.com/JoeDV/TabloView.

The maintained FFmpegKit dependency is the non-GPL LGPL-3.0 build. Its source and build instructions are maintained at https://github.com/ffmpegkit-maintained/ffmpeg-kit. See `THIRD_PARTY_NOTICES.md` and the upstream project's license/notices.
