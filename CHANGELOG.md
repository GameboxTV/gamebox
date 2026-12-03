# 更新记录

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号跟随 `AndroidManifest.xml`。

## [0.10.1] - 2026-12-03

### 修复

- **搜索完崩溃**：`download_results` 的格式串写成了 `搜索「%1$s」：%1$d 个`，
  第二个占位符指向了字符串参数，`getString` 直接抛 `IllegalFormatConversionException`。
  改成 `%2$d`。
- `feed_err_platform_read` 带 `%1$s` 但界面按无参取用，会抛
  `MissingFormatArgumentException`；改成不带占位符，平台 id 留在日志里。

### 新增

- `tools/check-strings.py`：检查 `getString` / `str` 的参数与 strings.xml 的占位符是否对得上
  （个数、`%d` 收到字符串字面量），已接进 `mise run check`。

## [0.10.0] - 2026-12-03

### 新增

- **真正的 i18n**：界面文案全部进 `res/values/strings.xml`（英文默认）与
  `values-zh-rCN`，代码里用 `getString(R.string.…)`；`aapt2 link --java` 生成 `R.java`。
- **失败分类**：数据层抛 `Fail`（`NETWORK` / `NOT_FOUND` / `BAD_FEED` / `VERIFY` /
  `IO` / `BAD_INPUT`），界面按分类显示本地化原因，原始异常只进日志。
- **显示名跟随设备语言**：`zh-CN/SG → zh-Hans`、`zh-TW/HK/MO → zh-Hant`、其它 → `en`，
  都没有就落规范名。

### 变更

- 源码里不再有面向用户的中文字面量（`rg` 只剩注释）。
- 日志与异常消息统一英文，不翻译；约定写进 `CONTRIBUTING.md`。
- `Platform` 的短名、`Theme` 的主题名改成资源 id，跟随语言切换。

## [0.9.5] - 2026-12-03

### 新增

- **i18n 的工程前提打通**：`aapt2 link --java` 生成 `R.java`，界面文案可以用
  `getString(R.string.…)`。默认资源是英文（`res/values/`），中文在
  `res/values-zh-rCN/`，系统按 locale 自动选。
- 首批文案进资源：应用名（桌面显示）、设置页的「检查更新」及副标题。
  `build.sh` 和 `tools/check.sh` 走同一条 aapt2 路径，`R.java` 一并编译。

## [0.9.4] - 2026-12-03

### 变更

- **下载页和搜索页的行统一**：标题只显示显示名（有中文用中文），规范名 / 文件名退到副标题；
  显示名和规范名相同时不重复。FLASH 那些 `1100_gold_miner` 之类不会再出现在标题里。

## [0.9.3] - 2026-12-03

与 0.9.2 内容相同，用于验证手动发版入口。

## [0.9.2] - 2026-12-03

### 变更

- **列表改成虚拟滚动（数据虚拟化）**：照 RecyclerView 的分工，`getCount()` 只报总条数，
  某一行真要显示时才计算它的文本和图标。五千条的目录不再一次性构造五千个行对象。
- 排序挪到后台，只在读到目录时做一次。
- 搜索放到后台线程，带请求序号：输入变化后，旧请求回来的结果直接丢弃。
- 封面在列表滚动期间不排队，停稳后统一补，避免快速滑动塞满请求队列。

## [0.9.1] - 2026-12-03

### 变更

- **下载页和搜索页共用同一套列表组件**（`ui/GameListView` + `ui/GameRow`）：
  小封面、行高、边距、字号只有一份实现，两个页面填数据就行。
- 搜索页的结果从海报墙换成列表：一屏能看十几条，空查询时直接翻着挑。
- 搜索页进入时焦点落在列表，不再自动弹键盘；按「上」回搜索框才弹。

## [0.9] - 2026-12-03

### 变更

- **搜索页也显示全量**：空查询时列出本地全部游戏（海报墙），不用先输入就能挑；
  输入后照旧过滤。

## [0.8] - 2026-12-03

### 变更

- **下载页不再需要先搜索**：进页面就按显示名（有中文名用中文名）列出整份目录，
  直接用遥控器翻着挑、按 A 下载。搜索框保留，按「上」回到输入框才弹键盘。
- 街机原来只给前 200 条，现在和其它平台一样给全量。

## [0.7] - 2026-12-03

### 修复

- **提示条不再跨页面残留**：原来是一个静态 `ArrayDeque` + `showing` 布尔量，页面切走时
  队列不清、状态不复位，旧消息会等到下一个页面才弹出来（例如「已删除」出现在下载页）。
  现在照 Material `SnackbarManager` 的做法：只有 `current` / `next` 两个槽，
  记录用 `WeakReference` 持有 Activity，超时由主线程 Handler 统一调度，
  页面销毁后弱引用自然为空，队列里不会留下待显示的旧消息。
- 提示条最多同时存在一条：后来的消息会先把当前这条送走，不再排队堆积。

## [0.6] - 2026-12-03

### 新增

- **设置 → 检查更新**：查 GitHub Releases 的最新版本，跟本机 `versionCode` 比对，
  有新版本就下载 APK 并拉起系统安装框。

### 变更

- 设置页的版本号改为读实际安装的版本（以前写死 `v0.4`）。
- 下载并安装 APK 的逻辑抽到 `ui/ApkInstall`，Flash 组件和 App 自更新共用一份。

## [0.5] - 2026-12-03

工程化：构建、检查、发布都不再依赖某台开发机。

### 新增

- **GitHub Actions**：打 `v*` tag 自动构建并发布 APK（签名取自 `KEYSTORE_BASE64` secret）；
  main 与 PR 跑 `ci.yml`，只检查不发布。
- **mise 管工具链**：JDK 27、Android SDK 23.0、zig 0.17.1、PMD 7.30.0、
  google-java-format 2.0.0 全部写进 `mise.toml`，`mise.lock` 锁住下载地址与校验和。
- **任务入口**：`mise run sdk / format / check / build / install / jni / release`。
  `./build.sh` 与 `./tools/check.sh` 在非 mise 环境里会自己 `mise exec` 进来。

### 变更

- 全仓按 Google Java Style（AOSP 变体，4 空格、100 列）格式化；
  `mise run check` 用 `--dry-run` 比对，格式漂移直接失败。
- `mise run check` 增加 PMD 死代码检查（未使用的字段/方法/变量/形参/import），
  首次接入清掉 11 处人工遗漏的死代码。
- 补 `.editorconfig`、`CONTRIBUTING.md`、issue 与 PR 模板。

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
