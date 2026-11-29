# HANDOFF — Game Box 街机集成（已完成）

> 历史记录（2026-11-29 的现场）。文中的「随包目录」`drvrom.xml` / `listcn.txt` /
> `RomIndex` / `ArchiveOrgProvider` **已经全部删掉**，现在运行时只读
> `assets/gamebox-feed.json.gz`（见 `docs/feed.md`、`docs/adr/`）。
> 这里保留的是设备、FBA 桥、按键与踩坑记录，那些仍然有效。

日期：2026-11-29 · 状态：**FBA 街机已在 EC6108V9C 上跑通**（合金弹头 60fps、投币/开始/画面/存档全部实测）

---

## 1. 现状一览

| 项 | 状态 |
|---|---|
| FBA JNI bridge | ✅ 自研 `libarcadebridge.so`，dlopen `libfba.so` + dlsym |
| 渲染 | ✅ RGB565 → 1024×512 纹理，aspect-correct 居中，59–60 fps |
| 输入 | ✅ 投币/开始/方向/A-D 实测有效（需显式调 `InpInit()`，见 §4） |
| 存档/读档 | ✅ `mslug.zip.state0` 写盘、读取不崩溃（内容完整性待细验） |
| 街机 tab | ✅ Hall 第 4 个 tab「街机 ARCADE」，L1/R1 循环生效 |
| 离线目录 | ✅ `drvrom.xml` 2788 驱动 + `listcn.txt` 2987 中文名，下载页离线可列 |
| BIOS | ✅ 启动时从 assets 拷 `neogeo.zip`/`pgm.zip` 到 ROM 目录 |
| 竖屏游戏 | ✅ 1942 实测：画面转正 + pillarbox 竖屏显示，可投币进关卡 |
| 老 Capcom 板 | ✅ gng / 1942 正常进 attract（靠 `InpDIP()`，见 §4.3b）|
| 驱动覆盖 | ✅ NeoGeo(mslug) / CPS1(sf2) / CPS2(dino) / Capcom classic(1942) 均加载运行 |
| 封面 | ❌ 街机无封面（见 §7） |
| MAME4all 分支 | ❌ 未做（按原判断：FBA 已覆盖 CPS1/2/3 + NeoGeo + PGM + Cave，暂不需要） |

设备：`adb -s 10.0.0.210:5555`，安装后 `am start -n org.local.gamebox/.HallActivity`。

---

## 2. 代码结构（新增/改动）

```
jni/arcade_bridge.c          # 全部逆向结论落成的 JNI bridge（唯一新增原生代码）
jni/build-so.sh              # zig 编译（无需 NDK），两级：musl 头编译 → -nostdlib 链接
jni/pull-syslib.sh           # 从盒子拉 /system/lib 的 .so，供链接时生成 DT_NEEDED
src/org/local/gamebox/ArcadeBridge.java    # native 声明
src/org/local/gamebox/provider/ArcadeCatalog.java  # drvrom.xml + listcn.txt（GB18030）离线目录
assets/drvrom.xml, assets/listcn.txt       # 从 APK 解包带入（listcn 是 GB18030，不能按 UTF-8 读）
assets/bios/{neogeo,pgm}.zip               # BIOS（联网集里没有，必须自带）
jniLibs/armeabi-v7a/libfba.so              # 18 MB，APK 压缩后总大小 10.7 MB
jniLibs/armeabi-v7a/libarcadebridge.so     # ~43 KB
```

改动文件：`EmuActivity`（ARCADE 分支）、`HallActivity`（4 个 tab + `ProviderRegistry.attach`）、
`Library`（arcade romBase/BIOS 过滤/中文名）、`GameEntry`（新增只读 `title`）、
`ArchiveOrgProvider`（ARCADE 目录与下载 URL）、`DownloadActivity`（中文名 + 中文搜索）、
`ContentProvider`（新增 `attach(Context)`）、`SearchActivity`（文案）、`build.sh`（自动重编 bridge）。

---

## 3. 构建（关键：没有 NDK）

```bash
jni/pull-syslib.sh        # 只需一次：拉设备 /system/lib/{libc,libdl,liblog,m,z,GLESv1_CM,EGL}.so 到 /tmp/syslib
./build.sh                # 检测 arcade_bridge.c 有更新会先调 jni/build-so.sh，再 aapt2/javac/d8/apksigner
```

`build.sh` 会自动重编 bridge。手动只编原生：`./jni/build-so.sh`。

踩过的坑：
* zig 的 `-target arm-linux-androideabi` 不提供 libc → 用 `arm-linux-musleabi` + **两阶段**（先 `-c` 用 musl 头编，再 `-nostdlib -shared` 链接）。一步到位会报 `stdio.h not found`（因为 jni.h 要 stdio.h）。
* 必须显式把 `/tmp/syslib/*.so` 列在链接命令行，否则 `--as-needed` 会把 `libdl/liblog/libGLESv1_CM` 的 `DT_NEEDED` 全丢掉，运行时 `dlopen` 解析不到符号。
* bridge 里没有任何 `<android/log.h>`/`<GLES/gl.h>` 依赖，全部自己声明 ABI，省掉 NDK。

---

## 4. 逆向结论（本轮新确认，**之前文档没写的**）

### 4.1 dlopen 参数
**KitKat 的 linker 不接受 `RTLD_GLOBAL`**（`invalid flags to dlopen: 6/102`）。只能 `dlopen(path, 2)`。

### 4.2 初始化序列
```
dlopen("libfba.so", RTLD_NOW)
fbaInit(romDir, NULL, (void*)1)   # 第 3 参数被原样返回，用作成功哨兵；非空 path 表示走 5 缓冲环形帧缓冲
fbaLoadRom(zipPath)               # 0 = 成功
InpInit()                         # ← 必须！见 4.3
loop { setKeys → fbaCoreLoop(1) → glTexSubImage2D(fbaGetVideoData()) }
```

### 4.3 输入：**必须显式调 InpInit**
* `fbaSetKeyState(player, mask)` 只写 `globals+0x18+player*4`（32 位掩码）。
* `fbaCoreLoop` 内部调 `InpMake(globals+0x18)` 把掩码翻译成驱动输入。
* 但 `InpMake` 开头读一个私有表标志 `[table+4]`，**为 0 就直接 return**。这张表由 `InpInit()`（导出符号 `_Z7InpInitv`）建立，而 `InpInit` 原本只被 `libmain.so`（有签名校验）调用。
* **不调 `InpInit()` 的表现：画面正常、任何按键都无反应**（本轮踩了很久）。
* 位序（由 `InpInit→DoInputBlank` 的 strstr 常量反解，与 `AppConfig.keyMapValue` 完全一致）：
  `UP=1<<0 DOWN=1<<1 LEFT=1<<2 RIGHT=1<<3 COIN=1<<4 START=1<<5 A..F=1<<6..1<<11`
* 第二重保险：bridge 还会用 `BurnDrvGetInputInfo` 按名字（`P1 Coin`/`P1 Fire 1`/`P1 Button A`…）绑定每个输入自己的字节变量，`InpInit` 失败时直接写字节。

### 4.3b DIP 默认值：还要调 `InpDIP()`
和 `InpInit()` 成对的问题。`gng` / `1942` 这类老 Capcom 板子若 DIP 全为 0，
游戏会一直停在开机 DIP/自检页面（表现为**画面冻结、机器却在跑**）：
* 判定方法：`--ez dumpframe true` 会输出 `frame N checksum ...`；校验和在变说明 CPU 在跑，
  画面不变 = 游戏逻辑停在自检页。
* 修复：`dlsym("_Z6InpDIPv")` → 在 `loadRom` 之后调用，把驱动自己的 DIP 默认值写进 dip 单元。
  调用前后对比：gng 从"DIP/输入测试页"变成 `PLEASE DEPOSIT COIN` 的 attract。
* 这两个函数原本都只被 `libmain.so`（签名校验）调用，所以自研 bridge 必须自己补。

### 4.3c 按键：街机必须用原始键码，不能过 translateLegacy()
随机附带的手柄发的是**通用按键码 188..195（KEYCODE_BUTTON_1..8）**，不是标准的 96..100。
主机 core 用的 `translateLegacy()` 里 190/189/191/188 → 96/97/99/100 是给 FC/SFC/MD 用的，
若街机分支也走这条链，四个面键会**全部错位**（191 变成 C、188 变成 D…）。

正确做法（与 `AppConfig.fbaDefaultKeymap` 一致，直接映射原始码）：

| 物理键 | 键码 | 街机位 |
|---|---|---|
| A | 191 | `1<<6` |
| B | 190 | `1<<7` |
| C | 188 | `1<<8` |
| D | 189 | `1<<9` |
| E/L1 | 193 / 192 | `1<<10` |
| F/R2 | 195 / 194 | `1<<11` |
| 投币 | 196 (SELECT 109) | `1<<4` |
| 开始 | 197 (START 108) | `1<<5` |
| 方向 | 19/20/21/22 | `1<<0..3` |

同时保留标准手柄码（96 A / 97 B / 99 X / 100 Y / 102 L1 / 103 R1 / 108 START / 109 SELECT）。

### 4.3d 竖屏游戏的方向需要旋转（含符号开关）
竖屏驱动（`flags & 4`）**画面是竖的，但方向输入仍在旋转前的坐标系里**：
玩家按"上"，飞机却往左右跑。XiaoJi 为此备了两张表（`keyMapValue` / `keyMapValueRot`），
rot 表就是一次 90° 旋转：`上→右、右→下、下→左、左→上`。

bridge 侧实现：`EmuActivity.rotateDir()` / `rotateDirReverse()`，由 `dirMode` 控制：
* `0 自动`（默认）= 竖屏驱动才旋转，用 rot 表
* `1 不旋转`
* `2 反向旋转`

游戏内菜单（BACK）里有「方向：自动/不旋转/反向旋转」可直接切换并持久化（`SharedPreferences "gamebox" / arcadeDirMode`）。
**为什么做成开关**：旋转的正负号取决于该板子画面朝哪边转，是二选一的手感问题，推理定不了，只能实机试。
**实机结论（1942，用户手测）：`自动` 正确**，即竖屏驱动需要做 90° 旋转（上→右、右→下、下→左、左→上）。
横屏驱动不受影响。

⚠️ 注意：这条经验只对"掩码路径"（`fbaSetKeyState` → 核心内 `InpMake`）验证过。
若哪天 `InpInit()` 失效、回退到 bridge 的**直接写字节**路径，方向是否还需要这次旋转是未知的
（核心内部可能对竖屏驱动已经做过一次旋转）——两条路径的方向语义没有对齐验证过。
摇杆→方向用**双阈值**（按下 0.45、松开 0.30），比单一 0.5 更好打斜向且不会在临界点抖动。
排查手柄可用 `--ez loginput true`，会逐键打印 `arcade key <code> -> bit 0x..`。

### 4.4 结构体 ABI（差点踩雷）
`BurnInputInfo` 在设备上是 `{char* szName; u8 nType; void* pVal; char* szInfo;}` —— **没有 32 位 nMask**，`pVal` 指向的是**每输入一个字节**的标志（P1 Up/Down/Left/Right 是连续字节 0x…20/21/22/23）。

### 4.5 视频
* `fbaGetVideoData()` 返回环形缓冲里 `(帧计数+4)%5` 那一块，**pitch == width*2**（`libmain.so:drawGL` 直接用 `glTexSubImage2D(…, w, h, GL_RGB, GL_UNSIGNED_SHORT_5_6_5, ptr)`，没有 pitch 参数）。
* 纹理固定 **1024×512**，每次只上传左上角 `w×h` 子矩形，uv 用 `w/1024, h/512`。
* **必须用环形缓冲**：`fbaInit` 传 NULL 会走"单缓冲"分支，NeoGeo 直接全黑。环形缓冲代价是 1 帧延迟，可以接受。
* 实测尺寸：mslug `304×224`、sf2/dino `384×224`、1942 `256×224`。

### 4.5b 竖屏（本轮用原始帧 dump 定死，别猜）
* `fbaNeedRotVideo()` 其实是 `BurnDrvGetFlags()` 的尾调用。位语义：**bit2 (0x4) = 竖屏，bit1 (0x2) = 翻转**（1942 返回 0x5 = working|竖屏）。
* **FBA 不预旋转**：竖屏游戏返回的是 `256×224` 的帧，里面装的是一张**顺时针转了 90° 的 224×256 图像**。
  验证方法：`nativeDumpFrame(path)` 把 `header(w,h,flags) + RGB565` 落盘，离线按 256×224 / 224×256 两种解码 + `magick -rotate ±90` 对照 —— 结论是 **CCW 90° 得到正立图**。
* 渲染：竖屏时显示矩形用 `(h,w)` 交换成竖构图，texcoord 用
  `{(su,sv), (0,sv), (su,0), (0,0)}`（对应顶点 `(x1,y0),(x1,y1),(x0,y0),(x0,y1)`）；
  若同时翻转（flags&2）则再转 180°：`{(0,0), (su,0), (0,sv), (su,sv)}`。

### 4.5c 驱动输入命名有两套
`InpInit→DoInputBlank` 是 strstr 匹配 `coin/start/up/down/left/right/fire 1..6`，所以两种命名都能吃：
* 带前缀：`P1 Coin` / `p1 fire 1` / `P1 Button A`（NeoGeo、CPS、PGM）
* 无前缀：`Coin 1` / `Start 1` / `Up` / `Fire 1`（1942 这类 classic 板子）
bridge 的 fallback 解析器两种都支持，并会**拒绝** `Up (Cocktail)` 这类重复行（方向词必须占满剩余字符串）。

### 4.6 状态
`fbaSaveState(path)` → `BurnStateSave(path,1)`；`fbaLoadState` 同理。文件名用 `<rom>.zip.state0`。mslug 的 state 只有 ~3 KB（内容偏少，读取后回到开机画面——**待细验是否只存了外壳**）。

---

## 5. 数据源

* **FBNeo 1G1R non-merged**：`https://archive.org/download/fbneo-1g1r-non-merged-rom-set_202605/{drv}.zip`（flat item，单文件直链）；**BIOS 不在里面**，用 assets 自带。
* ⚠️ **本机与盒子都访问不到 archive.org**：DNS 被污染（`archive.org → 199.59.149.207 / 108.160.163.112`），TCP 443 也连不通；`allorigins/corsproxy/codetabs` 等代理同样 5xx。myrient 已于 2026-03-31 关站。
  可用的替代下载路径（本轮实测 200）：`media.githubusercontent.com/media/<user>/<repo>/<branch>/<path>`。
  mslug 实测来源：`Royalvice/royalvice.github.io@main/public/arcade/roms/mslug.zip`（13,165,412 B，FBNeo 命名 `201-c1.c1`…）。
* 街机目录**不依赖网络**：`assets/drvrom.xml`（2788 驱动，含 board 分类）+ `assets/listcn.txt`（GB18030，2987 中文名，命中率很高：mslug→合金弹头、sf2→街霸 II 天下斗士…）。

---

## 5b. ROM 版本兼容性（重要）

这个内核是 **FBNeo 0.2.97 的某个具体快照**，每个驱动要求的 rom dump 版本可能不同。
两个来源实测结果相反，**不存在"一个集全通"**：

| ROM | FBNeo 1G1R 新集 | MAME 0.37b5 老集 |
|---|---|---|
| mslug / sf2 / dino | ✅ 加载并运行 | 未测 |
| gng | ❌ `loadRom = -1`（rom 命名体系不同：`gg1.bin` vs `gg2-1.1d` 之类） | ✅ 加载并运行 |
| 1942 | ✅ 加载并运行 | ❌ `loadRom = -1` |

两个集连文件命名体系都不一样（`sb-0.f1` / `sr-01.c11` vs `03k_sb-8.bin` / `1-c11.bin`）。
`drvrom.xml` 里那 2788 条是**驱动名**，与用哪个 rom 集无关。
下载源目前用 FBNeo 1G1R；遇到 `loadRom = -1` 的驱动，换 `MAME0.37b5RomCollectionByGhostware` 那个 item 的同名 zip 通常就能用。
App 侧已在加载失败时提示"ROM 与内核版本不匹配，换个源试试"。

## 5d. 下载链路（标准化，已按开源前端的做法重排）

业界（RetroArch / EmulationStation / RomM / Skyscraper / Playmatch）的共同做法是
**hash 定身份 + 本地库为中心 + 元数据缓存**，没有谁内置"在线搜游戏再下载"。我们照这个来：

```
① 解析   随包索引 assets/index/<平台>.tsv.gz  = "标准名<TAB>zip字节数"
          （由 tools/gen-index.py 从 archive.org 内层 zip 的成员列表生成；
            6494/4123/3230 条, gzip 85/52/41 KB）
② 搜索   只有一套实现：RomIndex.search()
          排序 = 精确基础名 > 基础名前缀 > 名字前缀 > token 顺序 > 包含
                 命中 (Pirate)/(Beta)/(Unl)/(Aftermarket) 的条目 +100 压后
③ 取字节 archive.org 直链，不列目录、不调 API
④ 校验   下载后用**权威 size**（来自同一份 listing）核对长度；
          不一致立即删除并报错。随后解压算内层 ROM 的 CRC32 + 文件名 + 大小，
          作为这份拷贝的本地身份（RetroArch 的 rdb / Skyscraper 的 cache 思路）
```

**没有做的事（有意的）**：没有拿第三方 DAT 的 CRC 去比对。实测过：libretro 的
No-Intro 补充 DAT 里 `Mega Man X (USA)` 记的是 `84256207`，而包里那份内层
`.sfc` 实际是 `1033eba4` —— 拿它校验会**误删好文件**。listing 不提供 CRC，
只有 size，所以只能以 size 为准。

`download()` 的成功日志形如：
`download 0-to-X (...).zip: 2740B ok, inner crc 853cb053 (....nes, 24592B)`

### 已删除：中文搜索 / 多语言层
`TitleAlias`、`assets/i18n/titles.tsv.gz`、gen-index 的 Wikidata 导出全部移除。
理由（实测数据）：Wikidata 的 P400 平台字段覆盖不全（《魂斗罗》正传没进表，只有外传），
简繁混杂；Hasheous 名字搜索 4–23 秒且间歇 TLS 失败；MiNERVA 只有 torrent。
主机侧改为**按标准名搜索**（和主流前端一致），街机侧保留 listcn.txt 的中文名用于**显示**。

## 5c. 下载页搜索（ARCADE）

街机目录用**中文名 + 驱动名**双字段索引，所以不需要知道文件名：
* 输 `合金` → 17 个（合金弹头 mslug / 合金弹头 2 mslug2 / 合金救助者 meltsavr …）
* 输 `拳皇` → 75 个（拳皇 2001 加强版 第2套 kf2k1pa …）
* 输英文片段也行：`slug`、`mslug`
* 匹配前做 fold（小写 + 去掉标点空格）再比对，所以 `metal-slug`/`Metal Slug` 之类写法不影响
* 排序：驱动名精确命中 > 驱动名前缀 > 中文名前缀 > 其他

另外**不用输字也能玩**：
* 顶部有板卡分类按钮（Neo Geo MVS / CPS2 / CPS1 / PolyGameMaster / System 16B / Taito Misc / DECO IC16 / Taito-F2 / 其他），数据来自 `drvrom.xml` 的 `<board>` 字段
* 空查询时直接列出（上限 200 条）可浏览

`--es q <关键字>` 可以预填搜索框（调试/深链用，adb 打不了中文就靠它验证）。

⚠️ 主机平台（FC/SFC/MD）**没有**中英文对照表，中文搜不到，只能搜 No-Intro 英文名——页面上已按平台显示不同提示。

## 6. 已验证的操作路径（可直接复现）

```bash
adb -s 10.0.0.210:5555 push mslug.zip /mnt/sdcard/Games/ARCADE/
adb -s 10.0.0.210:5555 shell am start -n org.local.gamebox/.EmuActivity \
    --es emu ARCADE --es rom /mnt/sdcard/Games/ARCADE/mslug.zip
# 投币 = SELECT(109)，开始 = START(108)，A=96 B=97 X=99 Y=100
adb -s 10.0.0.210:5555 shell input keyevent 109   # CREDIT 00 → 01
adb -s 10.0.0.210:5555 shell input keyevent 108   # 进游戏
```

日志：`adb logcat -s gamebox:* arcadebridge:*`（有 `fps 60` 滚动输出、`bound 20 input cells`、`InpInit -> ok=1`、`InpDIP applied`）。

### 诊断开关（intent extra，只在排查时用）
| extra | 作用 |
|---|---|
| `--ez dumpframe true` | 打开 debug 日志（每 300 帧一行 `frame N checksum`），并在第 240 帧把原始帧写 `/mnt/sdcard/<rom>.raw`（8 字节头 + RGB565） |
| `--ez dumpinputs true` | 打印驱动的输入表（名字 + pVal 地址） |
| `--ez dumproms true` | 打印驱动期望的 rom 列表 |
| `--ez noinputs true` | 完全停止写输入单元（区分"输入写坏了" vs "游戏自己的问题"） |
| `--ez loginput true` | 逐键打印街机键码→位掩码（校对手柄用） |

---

## 7. 已知缺口 / 下一步

1. **街机封面**：`LibretroThumbnailsProvider` 现在对 ARCADE 直接返回 null。要接 ADB（`http://adb.arcadeitalia.net`，必须 gzip；证书是 ECDSA，API19 有握手风险）或改用 libretro FBNeo 缩略图（键是全名不是驱动名，需要标题映射）。
2. **存档完整性**：mslug state 只有 3 KB，读取后回开机画面，需要用真正进入关卡后再验一次。
3. ~~1942 停在自检画面~~ → **已解决**（缺 `InpDIP()`，见 §4.3b）。
4. **MAME4all 路由**：仍只有 FBA 一条分支（`EmuActivity` 里 `arcade` 布尔，路由到未来 MAME 需要 `ArcadeBackend` 接口）。
5. **投币/开始键位可配**：`SettingsActivity` 里还没暴露（当前硬编码 SELECT=投币、START=开始，与原 AppConfig 一致）。
6. 音频：`fbaSetSoundEnable(1)` 已调，未做主观听感验证。
7. 2P：`padMask[4]` 已支持，但没接第二个手柄实测。

---

## 8. 复用速查（绝对路径）

| 内容 | 路径 |
|---|---|
| 源码 | `~/Code/gamebox/` |
| 小鸡解包 core | `/tmp/xj-apk/lib/armeabi-v7a/` |
| 小鸡 assets | `/tmp/xj-apk/assets/` |
| jadx 源码 | `/tmp/xj-jadx/sources/` |
| 系统库（链接用） | `/tmp/syslib/` |
| 设备 ROM | `/mnt/sdcard/Games/ARCADE/` |
| 设备数据 | `/mnt/sdcard/GameBox/{covers,db,catalog-*.txt}` |
