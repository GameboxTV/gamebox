# 更新记录

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号跟随 `AndroidManifest.xml`。

## [0.4] - 2026-12-02

首个可对外分发的版本。面向 Android 4.4 / `armeabi-v7a` 电视盒子。

### 新增

- **五个平台**：FC / SFC / MD（进程内模拟器内核）、ARCADE（`libfba.so` + BIOS）、
  FLASH（外部运行时）。
- **内容源是本地列表**：出厂一条官方源，可新增、改名、改地址、删除、切换；
  同时只生效一条，切换即整份重下。电视上能切换，增删改在手机网页上做（同一 WiFi 扫码）。
- **订阅源与主仓分离**：目录产物托管在 [gamebox-feed](https://github.com/GameboxTV/gamebox-feed)，
  清单里的分片是绝对地址，客户端不做路径拼接。
- **Flash 运行时插件化**：不再随包内嵌，按当前内容源的 `plugins[]` 从
  [gamebox-runtime](https://github.com/GameboxTV/gamebox-runtime/releases) 按需下载安装。
- **内置 mbedTLS 3.6.8**（`libtls.so` + 全量根证书），修复 Android 4.4 上
  OpenSSL 缺 GCM / 缺 ISRG 根证书导致的 HTTPS 失败；`Net` 自行处理 301/302/303/307/308
  与 chunked。
- **手柄与键位**：多手柄热插拔槽位、Flash 键位学习、街机竖屏方向旋转。

### 变更

- 目录不再随 APK 打包（安装包从 55 MB 降到 11 MB）。
- 清单不再写条数，客户端解析后自己数。
- 构建改用 mise 管工具链（JDK 27 / Android SDK 23.0 / zig / PMD），无 Gradle。

### 已知限制

- 仅 `armeabi-v7a`；`targetSdkVersion` 19。
- 首次启动需要联网拉目录；游戏要自己下载。
- FLASH 还需要设备自行安装 Adobe Flash Player 11.1（不由本项目分发）。
