# Flash 内嵌方案（路线二：最小 NPAPI/ANP 宿主）— 可行性评估

结论先行：**可行，而且 ABI 层面的运气意外地好。** 代价是 1–2 周的逆向 + 宿主实现，
主要风险集中在 ANP 结构体版本对齐，不在链接兼容性。

---

## 1. 实测证据（对象：Adobe Flash Player 11.1.115.81 for Android）

来源：`archive.org/download/flash-player-11.1.115.81/install_flash_player_ics.apk`
（最后一版 Android Flash，4.0 时代，armeabi-v7a）

### 1.1 导出符号只有 4 个 —— 纯 NPAPI

```
NP_Initialize        NP_GetValue
NP_GetMIMEDescription  NP_Shutdown
```

没有 `ANP_*` 导出，也没有任何 `Java_*` 导出。也就是说：**它的宿主契约就是标准 NPAPI**，
宿主提供 `NPNetscapeFuncs` 函数表，拿回 `NPPluginFuncs`；Android 特有的窗口/事件通过
`NPP_SetWindow(NPWindow* → ws_info 指向 ANPWindow)` 与 `NPP_HandleEvent(ANPEvent*)` 传递。

### 1.2 依赖与 4.4 的兼容性（关键）

```
NEEDED: libc libdl libm liblog libandroid libstagefright libutils libEGL libui libstdc++ libGLESv2
```

把设备的这些库全拉下来做符号解析：

```
未定义符号 367 个 → 设备上能解析 359 个，缺 8 个
缺失的全是：android::VectorImpl::reservedVectorImpl1..8()   ← libutils 的 ABI 占位槽
```

**这 8 个只要写 8 个空函数就能补上**（经典 shim 手法）。换句话说：
**这个 2012 年的 .so 在 Android 4.4 上是可以被 dlopen 并链接的**，不卡在"符号找不到"。

### 1.3 渲染：它自带 EGL，宿主不用写 GL

`classes.dex` 只有 **66 KB / 18 个类**，其中最关键的是：

```
com.adobe.flashplayer.FlashEGL            ← 自己建 EGLContext / EGLSurface
com.adobe.flashplayer.FlashPaintSurface   ← Surface 挂载（surfaceCreated / nativeSurfaceCreated）
com.adobe.flashplayer.{DeviceInfo,SystemCapabilities,SettingsManager,HDMIUtils,
                       Accelerometer,CharsetUtils,RawConfigResources,TimeoutHandler,
                       FlashMediaScanner,FileChooserStub,HttpResponseHeaderIterator}
com.adobe.flashruntime.shared.VideoView
```

dex 里的字符串能看到 `eglCreateWindowSurface / eglCreatePbufferSurface / eglCreateContext`
的调用日志，native 侧则通过 JNI 调 `FlashEGL.getSurface()` / `FlashPaintSurface.initialize()`。

→ **宿主只需要给一个 Java `Surface`（来自 SurfaceView/TextureView），剩下 EGL 由它自己搞**。

### 1.4 它需要的系统 Java 类（全部是系统自带的，无需我们实现）

```
android/content/Context, res/AssetFileDescriptor, os/Build, os/SystemClock,
text/TextUtils, util/DisplayMetrics, java/io/FileDescriptor, net/HttpURLConnection …
```

没有 OpenSL 导入 → 音频大概率走 Java `AudioTrack`（M1 里确认）。

---

## 2. 宿主需要实现什么（清单，而不是概念）

| 层 | 要做的事 | 量级 |
|---|---|---|
| **NPN 函数表** | `memalloc/memfree`、`getvalue`（`NPNVjavacontext`、NPAPI version、useragent）、`invalidate/forceRedraw`、`setwindow`、`newstream/destroystream/requestread`（本地 SWF 走 stream）、`write/status`；JS 相关全部 stub（我们不需要 JS） | ~400 行 C++ |
| **NPWindow/ANP 结构** | 从 AOSP 4.3 `external/webkit/Source/WebKit/android/plugins/` 移植 `ANPBase.h`、`ANPWindow`、`ANPBitmap`、`ANPSurface`、`ANPEvent`（key/touch/motion）。**必须逐字段对齐 4.0 的 ABI** | ~300 行头文件 |
| **Java 侧** | Activity/SurfaceView；`DexClassLoader` 加载 Adobe 的 `classes.dex`（或把 18 个类并进自己 dex）；把 `Surface` 和 `JavaVM` 交给 native | ~200 行 Java |
| **输入** | `ANPEvent`（keyDown/keyUp + touch）；把 Android KeyEvent/MotionEvent/gamepad 翻译过去 | ~200 行 |
| **文件投喂** | 把 `.swf` 作为 `NPStream` 推给 `NPP_NewStream / NPP_WriteReady / NPP_Write`；或给它一个可 seek 的 URL（`file://`） | ~150 行 |
| **shim** | 8 个 `reservedVectorImpl` 空实现 | 5 行 |

合计约 **1200–1500 行**（不含调试），加上移植 AOSP glue 的理解成本。

---

## 3. 里程碑（每一步都便宜、都能证伪）

| # | 目标 | 通过标准 | 估时 |
|---|---|---|---|
| **M0** | `dlopen` + 8 个 shim + 调 `NP_Initialize`（喂一张空 NPN 表） | 返回 0，且拿回的 `NPPluginFuncs` 里 `new/destroy/setwindow/handleeEvent` 非空 | 半天 |
| **M1** | 传 `JavaVM`（`NPNVjavacontext`）+ 加载 Adobe dex + `NPP_New("application/x-shockwave-flash")` | 不崩，`NPP_New` 返回非 NULL 实例；日志出现 Flash 自己的初始化输出 | 1–2 天 |
| **M2** | `NPP_SetWindow` 给一个 `ANPWindow`（先软件位图路径）→ 投喂 `Gold Miner.swf` | 能看到画面（哪怕慢） | 2–3 天 |
| **M3** | Surface 路径（交给 `FlashEGL`）+ 盒子上测帧率 | 稳定 ≥30fps（黄金矿工）/ 冰火人可玩 | 2–4 天 |
| **M4** | 输入：键盘 + **两把手柄分别映射成 WASD / 方向键** | 两人同屏可玩（这是现成播放器都做不到的） | 2–3 天 |
| **M5** | 音频确认（大概率 Java AudioTrack）、存档（SharedObject 落到私有目录）、退出清理 | — | 1–2 天 |

**重要的正反馈**：M0/M1 只需要"能 dlopen + 调通初始化"，不涉及任何画面——
如果这一步就炸（比如它要求宿主是最初那个 Java 壳的特定行为），我们可以立刻止损，成本不到一天。

## 4. 五个真实风险

1. **ANP 结构体年代**：.so 编译自 4.0 的头文件；4.3 的 `ANPBase.h` 有改动。字段顺序/大小错一个，表现就是崩溃或花屏。对策：以 4.0 的 header 为准，逐字段核对；M2 会立刻暴露。
2. **NPN 版本协商**：`NPNetscapeFuncs.version` 给错会导致它走不同分支。对策：从 AOSP 源码取当时的值。
3. **Adobe dex 的类加载**：native 用类名反射（`FindClass("com/adobe/flashplayer/FlashEGL")`），必须能在**当前 ClassLoader**里找到 → 用同一 ClassLoader 加载它们（并进我们 dex 或 DexClassLoader + `setContextClassLoader`）。
4. **音频/视频路径**：视频走 `libstagefright`（4.0 语义），过场动画可能坏；游戏不需要视频。音频要 M1 确认。
5. **法律**：Adobe 的 `.so` + dex 是闭源商业件。**建议做成"运行时由用户自备"**——
   像 BIOS 一样：App 只随包带"宿主"，用户把 Flash Player APK 里的
   `lib/armeabi-v7a/libflashplayer.so` + `classes.dex` 放进 `/sdcard/GameBox/flash-runtime/`，
   App 启动时拷到私有目录并 dlopen。App 本身不分发 Adobe 代码。

## 4b. 输入设计（回答"要不要插键鼠"）

**不用插。** 宿主是我们自己写的，`NPP_HandleEvent(ANPEvent)` 里的
`kAnpKeyDown/kAnpKeyUp/kAnpMouseMove/kAnpMouseDown/…` 全可以由我们合成。

但 Flash 游戏只认"某个键被按下"和"鼠标在某个坐标点击"，它不会告诉我们它要什么。
所以策略是三层，而不是"每个游戏写一套代码"：

| 层 | 内容 | 谁维护 |
|---|---|---|
| 1. 内置默认 | `keyboard`：P1=`WASD`+`J/K`，P2=`↑↓←→`+`1/2`；`pointer`：右摇杆+A/B | 我们（一份代码） |
| 2. feed 里的 `input` | 每个游戏写清它要哪些键（见 `docs/feed.md` §4.3b） | 发布者/社区，纯数据 |
| 3. 用户覆盖 | 全屏按键映射网格，任意键可改，按 `crc32` 记住 | 用户 |

三种典型场景：

* **黄金矿工**（纯鼠标）：`mode=pointer`，右摇杆移光标、A 下钩、B 用炸药。
* **森林冰火人**（双人同键盘）：`mode=keyboard`，两个手柄分别绑定 P1/P2 →
  **这就是现成播放器做不到的地方**（它们根本没有双人键位映射）。
* **单人平台跳跃**（Nitrome 系多为方向键 + `Z/X`）：`mode=keyboard` 单人映射即可。

兜底：Android 本来就支持 USB 键鼠，真遇到怪键位，插上就能用——真实键鼠事件我们直接透传，
不做任何拦截。

**做不到的事**（要说清楚）：如果某游戏用了我们预设里没有的键（比如 `P`、`Shift`、组合键），
在有人补 `input` 之前，用户得进映射界面自己改。所以我们建议随 feed 首发
**20–30 个热门 Flash 游戏的人工 `input` 预设**，把"开箱即玩"覆盖到常见游戏。

## 5. 为什么值得做（相对"外部播放器"路线）

| | 外部播放器（Webgenie 等） | 自建宿主 |
|---|---|---|
| 依赖 | 需要找得到能装 4.4 的 APK，且不可控 | 只依赖 Adobe 运行时文件 |
| 手柄 | 基本不支持 | **两把手柄 → WASD / 方向键**，双人冰火人可玩 |
| 集成 | 跳出去、体验割裂 | 与海报墙/菜单/存档一致 |
| 性能 | 未知 | 可控（可直接 frameskip、降分辨率） |
| 风险 | 也可能装不上 | 结构体对齐/音频路径未验证 |

## 6. 如果 M1 失败，退路是什么

1. 外部播放器路线（Webgenie 1.6.x / AIR 版 SWF Player）——需要人工拿到 APK。
2. 老 Firefox(≤29) + hex-patch `libflashplayer.so`（有公开记录，能跑但脆）。
3. 放弃 Flash，改给女朋友准备"同类型"的家机/街机游戏（这条永远可用）。
