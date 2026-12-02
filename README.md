# GameBox

> A lightweight Android TV retro game frontend (`API 19+`, `armeabi-v7a`) built directly with `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner` — no Gradle required.

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 4.4+ / API 19](https://img.shields.io/badge/Android-4.4%2B%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)](#requirements)
[![No Gradle](https://img.shields.io/badge/build-aapt2%20%2B%20d8%20%2B%20apksigner-F5A623)](#building)
[![Feed](https://img.shields.io/badge/feed-GameboxTV%2Fgamebox--feed-2563EB?logo=github&logoColor=white)](https://github.com/GameboxTV/gamebox-feed)
[![Runtime](https://img.shields.io/badge/runtime-GameboxTV%2Fgamebox--runtime-2563EB?logo=github&logoColor=white)](https://github.com/GameboxTV/gamebox-runtime)

**English** · [简体中文](README.zh-CN.md)

---

<p align="center">
  <img src="docs/images/hall.png" alt="GameBox running on an Android 4.4 TV box" width="880">
</p>
<p align="center"><sub>Hall on a Hi3798MV100 set-top box (Android 4.4.2, 1280×720) — 5 platforms, covers and names coming straight from the feed.</sub></p>

---

## Overview

`org.local.gamebox` ("游戏盒") is a D-pad and gamepad-first launcher and emulator frontend designed for legacy Android 4.4 TV boxes and set-top boxes (`minSdkVersion 19`, `targetSdkVersion 19`), with full Leanback TV banner support.

Supported platforms (`src/org/local/gamebox/Platform.java`):

| Platform | Label | Execution backend |
|---|---|---|
| `FC` | 红白机 | `libnesmain.so` (in-process `:emu`) |
| `SFC` | 超任 | `libsnesmain.so` (in-process `:emu`) |
| `MD` | 世嘉 | `libmdmain.so` (in-process `:emu`) |
| `ARCADE` | 街机 | `libarcadebridge.so` + `libfba.so` + BIOS (`assets/bios/`) |
| `FLASH` | 小游戏 | External runtime [`GameboxTV/gamebox-runtime`](https://github.com/GameboxTV/gamebox-runtime) (`com.gamebox.runtime.flash`) |

Key capabilities:

- **Decoupled catalog feeds**: Catalogs are fetched from a single active feed root (defaulting to [`GameboxTV/gamebox-feed`](https://github.com/GameboxTV/gamebox-feed)) into `filesDir/feeddata/`, with split `i18n` and `games` gzip shards for fast cold starts on low-power ARMv7 TV boxes.
- **Phone-assisted source management**: The TV shows a LAN QR code (`SourceActivity`); a phone browser (`SourceServer`) lists every feed source, lets you add / rename / edit / delete / switch, and the TV itself can switch between saved sources with the D-pad.
- **Built-in TLS 1.2+ stack for Android 4.4**: Bundles `mbedTLS 3.6.8` (`jni/tls_jni.c` -> `libtls.so`) and `assets/cacert.pem` in `TlsSocket` / `Net` so ROM/feed/cover downloads over modern HTTPS CDNs (such as `archive.org` and `raw.githubusercontent.com`) work reliably on Android 4.4.2 devices lacking modern cipher suites and root CAs.
- **Gamepad & Flash keymap learning**: Multi-slot controller hot-plug management (`GamepadPorts`), vertical arcade orientation/input rotation, and interactive button-to-key remapping (`KeymapDialog` + `FlashMenuActivity`).

---

## Companion Repositories

- **[GameboxTV/gamebox-feed](https://github.com/GameboxTV/gamebox-feed)** — Official static catalog feed (`manifest.json.gz` and per-platform `feed/*.json.gz`). Specification: [docs/feed.md](docs/feed.md).
- **[GameboxTV/gamebox-runtime](https://github.com/GameboxTV/gamebox-runtime)** — Standalone Flash SWF runtime container (`com.gamebox.runtime.flash`) communicating via Intent/broadcast protocol. Specification: [docs/runtime-protocol.md](docs/runtime-protocol.md).

---

## Project Layout

```text
.
├── AndroidManifest.xml       # App manifest (minSdk 19, Leanback + launcher entries, :emu process)
├── build.sh                  # Pure Android SDK build script (no Gradle)
├── assets/
│   ├── bios/                 # Arcade BIOS archives copied alongside ROMs (neogeo.zip, pgm.zip)
│   ├── cacert.pem            # Public CA bundle for embedded mbedTLS 3.6.8
│   └── fonts/                # MaterialIcons-Regular.ttf
├── docs/
│   ├── adr/                  # Architecture Decision Records (0001–0013)
│   ├── feed.md               # GameBox Feed v1 specification
│   └── runtime-protocol.md   # Host <-> external runtime protocol v1
├── jni/
│   ├── arcade_bridge.c       # JNI bridge dlopen()ing libfba.so + GLESv1 texture upload
│   ├── tls_jni.c             # JNI wrapper around mbedTLS 3.6.8
│   ├── build-so.sh           # Rebuilds libarcadebridge.so via zig cc
│   ├── build-tls.sh          # Downloads mbedTLS 3.6.8 and rebuilds libtls.so via zig cc
│   └── pull-syslib.sh        # Pulls device /system/lib/*.so stubs for DT_NEEDED linking
├── jniLibs/armeabi-v7a/      # Emulator cores and prebuilt native JNI libraries
├── res/mipmap-*/             # App icons and Android TV banners
├── src/                      # Pure Java sources (java -source 8, zero third-party JARs)
├── tools/
│   ├── icon/icon.svg         # Source vector icon
│   └── make-icon.py          # Generates mipmap icons & TV banners (rsvg-convert + Pillow)
└── GLOSSARY.md               # Domain terminology
```

---

## Building

### Requirements

- **JDK** (`java`, `javac`, `jar`, `keytool`)
- **Android SDK** (`build-tools/35.0.0`, `platforms/android-35`, `cmdline-tools/23.0/bin/d8`)
  - Set `ANDROID_SDK_ROOT` or `ANDROID_HOME` (defaults to `~/.local/share/mise/installs/android-sdk/latest`)

### Build APK

```bash
./build.sh
```

Outputs a signed `gamebox.apk` (using `$KEYSTORE`, defaulting to `~/.android/gamebox-debug.keystore`).

> Note: the Flash runtime is **not** bundled in this APK. It is fetched on demand from the active feed's `plugins[]` entry (a GitHub Release asset of [gamebox-runtime](https://github.com/GameboxTV/gamebox-runtime/releases)). Adobe Flash Player 11.1 (`com.adobe.flashplayer`) is not distributed here and must already be installed on the device.

### Rebuilding Native JNI Libraries (Optional)

Prebuilt `libarcadebridge.so` and `libtls.so` are tracked in `jniLibs/armeabi-v7a/` so standard APK builds do not require `zig` or a connected device.

To rebuild `libarcadebridge.so` or `libtls.so` from `jni/` using `zig@0.17.1` (managed via `mise`):

```bash
DEV=<adb-serial> ./jni/pull-syslib.sh   # pulls /system/lib/*.so to /tmp/syslib
./jni/build-so.sh                       # builds jniLibs/armeabi-v7a/libarcadebridge.so
./jni/build-tls.sh                      # fetches mbedTLS 3.6.8 into .cache/ and builds libtls.so
# or force rebuild during APK build:
BUILD_JNI=1 ./build.sh
```

---

## Documentation

- [GLOSSARY.md](GLOSSARY.md) — Project terminology
- [docs/feed.md](docs/feed.md) — Feed v1 schema, sharding, and source switching
- [docs/runtime-protocol.md](docs/runtime-protocol.md) — External runtime launch, events, and commands
- [docs/adr/](docs/adr/) — Architecture Decision Records (`0001`–`0013`)

---

## License & Third-Party Components

First-party Java sources, C bridges, build scripts, and documentation in this repository are released under the [MIT License](LICENSE).

Third-party binaries and assets included for target device compatibility remain subject to their respective upstream licenses:

- `jniLibs/armeabi-v7a/lib{nesmain,snesmain,mdmain,fba}.so` and `assets/bios/*.zip` — prebuilt emulator cores and arcade BIOS packages
- `mbedTLS 3.6.8` (built into `libtls.so` by `jni/build-tls.sh`) — dual-licensed under Apache-2.0 / GPL-2.0-or-later
- `assets/fonts/MaterialIcons-Regular.ttf` and `tools/icon/icon.svg` — Apache-2.0
