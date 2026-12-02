# GameBox（游戏盒）

> 面向 Android TV / 电视盒子的轻量级复古游戏前端（`API 19+`，`armeabi-v7a`），纯 `aapt2` + `javac` + `d8` + `zipalign` + `apksigner` 构建，无需 Gradle。

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 4.4+ / API 19](https://img.shields.io/badge/Android-4.4%2B%20%2F%20API%2019%2B-3DDC84?logo=android&logoColor=white)](#环境要求)
[![ABI armeabi-v7a](https://img.shields.io/badge/ABI-armeabi--v7a-555555)](#环境要求)
[![No Gradle](https://img.shields.io/badge/build-aapt2%20%2B%20d8%20%2B%20apksigner-F5A623)](#构建说明)
[![Feed](https://img.shields.io/badge/feed-GameboxTV%2Fgamebox--feed-2563EB?logo=github&logoColor=white)](https://github.com/GameboxTV/gamebox-feed)
[![Runtime](https://img.shields.io/badge/runtime-GameboxTV%2Fgamebox--runtime-2563EB?logo=github&logoColor=white)](https://github.com/GameboxTV/gamebox-runtime)

[English](README.md) · **简体中文**

---

<p align="center">
  <img src="docs/images/hall.png" alt="游戏盒在 Android 4.4 电视盒子上运行" width="880">
</p>
<p align="center"><sub>Hi3798MV100 机顶盒（Android 4.4.2，1280×720）上的大厅：5 个平台，封面与名字都来自 feed。</sub></p>

---

## 简介

`org.local.gamebox`（游戏盒）是为 Android 4.4 老旧电视盒子与机顶盒设计的游戏大厅与模拟器前端（`minSdkVersion 19`、`targetSdkVersion 19`），原生适配遥控器 / 手柄操作及 Android TV Leanback 桌面 banner。

当前支持的平台（见 [Platform.java](src/org/local/gamebox/Platform.java)）：

| 平台 | 中文名 | 运行方式 |
|---|---|---|
| `FC` | 红白机 | `libnesmain.so`（独立 `:emu` 进程） |
| `SFC` | 超任 | `libsnesmain.so`（独立 `:emu` 进程） |
| `MD` | 世嘉 | `libmdmain.so`（独立 `:emu` 进程） |
| `ARCADE` | 街机 | `libarcadebridge.so` + `libfba.so` + BIOS（`assets/bios/`） |
| `FLASH` | 小游戏 | 外部运行时 [`GameboxTV/gamebox-runtime`](https://github.com/GameboxTV/gamebox-runtime)（`com.gamebox.runtime.flash`） |

主要特性：

- **内容与软件分离**：默认从 [`GameboxTV/gamebox-feed`](https://github.com/GameboxTV/gamebox-feed) 拉取分片 gzip 目录到 `filesDir/feeddata/`，按 `i18n` 与 `games` 懒加载以优化低性能盒子冷启动速度。
- **手机扫码管理内容源**：电视上显示局域网二维码（`SourceActivity`）；手机浏览器（`SourceServer`）里可新增 / 改名 / 改地址 / 删除 / 切换，电视上也能用方向键在已存源之间切换。
- **内置 mbedTLS 3.6.8（解决 Android 4.4 HTTPS 兼容）**：在 `jni/tls_jni.c` 编译 `libtls.so` 并随包携带 `assets/cacert.pem`，由 `TlsSocket` / `Net` 显式处理 TLS 1.2+ 与跨协议重定向，保证老系统能正常从 `archive.org`、`raw.githubusercontent.com` 等站点拉取目录、封面和 ROM。
- **手柄与键位学习**：支持多手柄热插拔槽位管理（`GamepadPorts`）、竖屏街机方向旋转、以及 Flash 游戏内菜单与按键映射学习（`KeymapDialog` + `FlashMenuActivity`）。

---

## 关联仓库

- **[GameboxTV/gamebox-feed](https://github.com/GameboxTV/gamebox-feed)** — 官方静态游戏目录仓库（`manifest.json.gz` 与各平台 `feed/*.json.gz`），格式规范见 [docs/feed.md](docs/feed.md)。
- **[GameboxTV/gamebox-runtime](https://github.com/GameboxTV/gamebox-runtime)** — 独立 Flash SWF 运行时容器（`com.gamebox.runtime.flash`），通信协议见 [docs/runtime-protocol.md](docs/runtime-protocol.md)。

---

## 目录结构

```text
.
├── AndroidManifest.xml       # 清单（minSdk 19、Leanback 入口、:emu 独立进程）
├── mise.toml / mise.lock     # 钉死工具链：JDK 27、Android SDK、zig、PMD
├── build.sh                  # 纯 SDK 构建脚本（无 Gradle）
├── assets/
│   ├── bios/                 # 街机必需 BIOS（neogeo.zip、pgm.zip）
│   ├── cacert.pem            # 供内置 mbedTLS 使用的公共根证书包
│   └── fonts/                # MaterialIcons-Regular.ttf
├── docs/
│   ├── adr/                  # 架构决策记录（0001–0013）
│   ├── feed.md               # Feed v1 格式规范
│   └── runtime-protocol.md   # 宿主 ↔ 外部运行时协议 v1
├── jni/
│   ├── arcade_bridge.c       # 动态加载 libfba.so 并上传 GLESv1 纹理的 JNI 桥
│   ├── tls_jni.c             # mbedTLS 3.6.8 JNI 封装
│   ├── build-so.sh           # 使用 zig cc 重编 libarcadebridge.so
│   ├── build-tls.sh          # 下载 mbedTLS 3.6.8 并重编 libtls.so
│   └── pull-syslib.sh        # 从设备拉取 /system/lib/*.so 用于 DT_NEEDED 链接
├── jniLibs/armeabi-v7a/      # 模拟器核心与预编译 JNI 动态库
├── res/mipmap-*/             # 应用图标与 Android TV banner
├── src/                      # 纯 Java 源码（-source 8，无第三方 JAR 依赖）
├── tools/
│   ├── format.sh             # google-java-format（AOSP 风格）
│   ├── check.sh              # 格式漂移 + javac -Xlint -Werror + PMD
│   ├── pmd-ruleset.xml       # 死代码规则
│   ├── icon/icon.svg         # 图标矢量源文件
│   └── make-icon.py          # 图标与 TV banner 生成脚本（依赖 rsvg-convert、Pillow）
└── GLOSSARY.md               # 术语表
```

---

## 构建说明

### 工具链（mise）

所有构建依赖都钉在 [`mise.toml`](mise.toml) 与 [`mise.lock`](mise.lock) 里：JDK 27、
Android SDK 23.0（build-tools 35.0.0、`platforms/android-35`、`d8`）、zig 0.17.1、PMD 7.30.0。

```bash
mise install
```

| 任务 | 做什么 |
|---|---|
| `mise run build` | `aapt2` → `javac` → `d8` → `zipalign` → `apksigner` → `gamebox.apk` |
| `mise run format` | 用 google-java-format 重排 `src/`（Google Java Style 的 AOSP 变体） |
| `mise run check` | 格式漂移 + `javac -Xlint:all -Werror` + PMD 死代码规则（[tools/pmd-ruleset.xml](tools/pmd-ruleset.xml)） |
| `mise run install` | 装到 `DEV` 设备（`adb install -r`） |
| `mise run jni` | 从 `jni/` 重编 `libtls.so` / `libarcadebridge.so`（需要 `DEV` 与设备 syslib） |
| `mise run icons` | 重新生成图标与 TV banner（依赖系统的 `rsvg-convert` 与 Pillow） |

`DEV`（adb 序列号）写在被 gitignore 的 `mise.local.toml` 里：

```toml
[env]
DEV = "10.0.0.210:5555"
```

`./build.sh` 与 `./tools/check.sh` 也能单独跑：没设 `ANDROID_SDK_ROOT` 时它们会用
`mise exec` 重新进入工具链环境 —— 所以 clone 下来只要装了 mise 就能构建。

产物是已签名的 `gamebox.apk`（`$KEYSTORE`，默认 `~/.android/gamebox-debug.keystore`）。

> 说明：Flash 运行时**不内嵌**在本 APK 里，而是按当前内容源的 `plugins[]` 按需下载并拉起系统安装框（地址为 [gamebox-runtime](https://github.com/GameboxTV/gamebox-runtime/releases) 的 Release 附件）。Adobe Flash Player 11.1（`com.adobe.flashplayer`）不由本项目分发，需设备自行安装。

### 重编原生库（可选）

`jniLibs/armeabi-v7a/` 里已经带了 `libarcadebridge.so` 与 `libtls.so`，常规构建既不需要 `zig`
也不需要连设备。

```bash
DEV=<adb-serial> ./jni/pull-syslib.sh   # 从设备拉 /system/lib/*.so 到 /tmp/syslib
mise run jni                            # 或：./jni/build-so.sh && ./jni/build-tls.sh
BUILD_JNI=1 mise run build              # 打包时强制重编
```

---

## 文档导航

- [GLOSSARY.md](GLOSSARY.md) — 项目核心词汇表
- [docs/feed.md](docs/feed.md) — Feed v1 规范、分片与换源机制
- [docs/runtime-protocol.md](docs/runtime-protocol.md) — 外部运行时启动、事件与控制协议
- [docs/adr/](docs/adr/) — 架构决策记录（`0001`–`0013`）

---

## 协议与第三方声明

本仓库自研的 Java 源码、C 桥接层、构建脚本与文档基于 [MIT License](LICENSE) 开源。

为保证旧设备兼容性而随附的第三方二进制与资源仍遵循各自原有许可：

- `jniLibs/armeabi-v7a/lib{nesmain,snesmain,mdmain,fba}.so` 与 `assets/bios/*.zip` — 预置模拟器核心与街机 BIOS
- `mbedTLS 3.6.8`（由 `jni/build-tls.sh` 编译为 `libtls.so`）— Apache-2.0 / GPL-2.0-or-later 双许可
- `assets/fonts/MaterialIcons-Regular.ttf` 与 `tools/icon/icon.svg` — Apache-2.0
