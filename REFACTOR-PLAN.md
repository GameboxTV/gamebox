# 重构路线

七个候选不是七件事同时干，是一条线。这份文件是进度表，做完一个勾一个。

## 为什么是这个顺序

一句话：**先改大家都依赖的东西，再改只有一处在用的东西；先改数据层，再改画面层。**

越靠前的东西，改完之后后面每一步都会变轻。反过来（先改画面、后改地基）就是每一处都要返工。

## 第 0 步 ✅ 能回滚

已经做了：`git init` + 一次 baseline 提交（`4c60f0a`）。

这一条比下面六条都重要。没有版本控制连做六个重构，等于蒙着眼睛走钢丝。
每一步做完提交一次，出错就 `git checkout .` 回来。

顺手记一句：`jniLibs/` 里那 23 MB 第三方 .so 也进了库，因为它们是别人编译好、我们没法重建的东西，丢了就没了。
`libarcadebridge.so` 没进库，它由 `jni/arcade_bridge.c` 编出来，`build.sh` 会自动重编。

## 六步

顺序是按依赖排的，不是按重要性排的。

### ✅ 1. 危险红收进 Theme（候选 7）

- 做了什么：`Theme` 新增 `DANGER` / `KEY_A` / `KEY_B` / `KEY_X` / `KEY_Y` / `KEY_NEUTRAL`；
  换掉 7 处 `0xFFE57373` 字面量（Notify / TopBar / ActionMenu ×2 / Detail ×2 / Settings），
  `HintBar` 不再自带一套颜色，改为从 Theme 取。
- 一个判断：`DANGER` 没有沿用 `0xFFE57373`，而是换成 `0xFFFF5A5F`。
  原因就是那个 bug：`0xFFE57373` 同时是「珊瑚红」主题的 primary。
  换主题色会影响 6 列预设要重新配，改 DANGER 只影响 7 个调用点，代价小得多。
- 验收：已上机。琥珀主题下删除行是艳红、焦点环是琥珀；切到珊瑚红后删除行仍然明显比焦点环更艳，不再糊成一片。
- ✅ 五条手测全过（顺带确认：设置页显示「游戏目录 FC 2 · SFC 2 · MD 3」——街机确实漏了，第 2 步要修）

### ✅ 2. 平台有名字了（候选 1）

- 做了什么：新建 `Platform`（id / 中文名 / 是否街机 / 后缀表 / BIOS 名单 / 内核 .so / `all()` / `consoles()`）。
  文件、库、元数据库、两个 provider、索引的 platform 参数全部从 `String` 换成 `Platform`；
  `GameEntry.platform` 和 `RomEntry.platform` 现在也是 `Platform`。
- 结果：`grep -rn '"ARCADE"' src/` 只剩 Platform 自己那一行；6 份平台列表全部消失。
- 顺手修掉：BIOS 名单 8 vs 2、ROM 后缀 8 vs 7、设置页封面统计漏街机（现在显示「红白机 2 · 超任 2 · 世嘉 3 · 街机 5」）。
- 顺手：`ArchiveOrg` 认不出平台时不再静俏回退到 FC；`ContentProvider.catalog` 的死参数 `force` 拿掉；
  删掉两段死代码（`httpGet` / `archiveOrg.cacheFile`）；删掉没用的 `libFor`。
- 一个判断：封面仓库名（`repoFor`）留在 `LibretroThumbnailsProvider`，没搬进 Platform。
  那个字符串描述的是 libretro 的目录布局，不是平台本身；以后换封面源时不应改平台表。
- 没有做的：`SearchActivity` 里那句「FC / SFC / MD / 街机」改成了从 `Platform.all()` 拼，
  但它属于本步顺手治好的第七份清单。
- 验收：已上机。大厅四个 tab 正常、街机列出 5 个游戏且 BIOS 被过滤、1942 跑了 60fps、
  本地搜索「共 12 个游戏」对得上、设置在 adb 直启也不崩。

### ✅ 3. 内容层理干净（候选 5 + 候选 4）

- 3a `Net` 只剩三件事：`status` / `getText` / `getFile`。三个方法统一约定：
  null = 上游确认没有（404），抛 = 这次不行，下次再试。临时文件、改名、大小校验全收进去。
- 3b `ContentProvider` 拆成 `RomSource` + `CoverSource`。封面缓存路径不再以 static `cacheFile()`
  漏给四个界面，改成 `cached()` / `get()` / `refresh()`。
- 初始化改由 `App` 放 context，`ArcadeCatalog` 自己保证自己加载过。
  删掉 `ProviderRegistry.attach`、两个 Activity 里的 attach 调用、`setRom/setCover`。
- 顺手修掉：从 adb 直起设置页、按「同步目录」会撞「未初始化」（现在不会）。
- 顺手修掉：设置页那个不发请求却提示「同步完成」的按钮，改成真的重读三个索引并报数。
- 顺手删掉：Libretro 里 `saw404` 那段等价分支（从未生效过）、`httpGet`、`ArchiveOrg.cover()` 空实现。
- 验收：已上机。真下载了一个 ROM（`download ok: Snow Brothers (USA).zip 92097B`，内含 .nes）；
  封面走了新路径；设置页两个 probe 正常；「校验下载目录」报「13847 个游戏（红白机 6494 · 超任 4123 · 世嘉 3230）」。

这两个必须一起做，拆开做会重写两遍。

- 3a `Net` 深化：`getText(url)` / `getFile(url, dest, cb)`；null = 确认没有，抛 = 暂时失败；内部管 .part + rename + 校验
- 3b `ContentProvider` 按能力拆成 `RomSource` 和 `CoverSource`；封面缓存路径不再漏给界面
- 为什么在 Library 之前：第三步做完，Library 的「刷新封面」才有干净的接口可调
- 顺手修掉：设置页那个不发请求的「重新同步目录」；`attach()` 只在两个页调用的初始化地雷
- 验收：`LibretroThumbnailsProvider.cacheFile` 在界面层不再出现

### ✅ 4. 本地游戏只有一个入口（候选 2）

- `Library` 现在是唯一入口：`scan` / `find` / `rename` / `delete` / `refreshCover` /
  `markPlayed` / `play` / `openDetail` / `scrapeAsync`。凡「改了要存盘」的动作，存盘在里面做完。
- `GameDb` 变成 package-private：界面层想改东西只能走 Library，「忘了存盘」这件事不可能再发生。
- 换掉的重复：3 份改名、3 份删除、4 份封面刷新、4 处手写 `emu`/`rom` Intent、
  3 份封面位图解码（收进 `ui/CoverImage` 一份）。
- `GameDb.reset()` 同时清内存和文件 —— 修掉那条实证过的 bug：
  「重新刮削全部」删了文件但内存 cache 还在，重刮又把旧数据原样写回。
- 删除现在连元数据和封面一起清（以前只删文件，db 里留垃圾）。
- `markPlayed` 挪到后台线程；`scrapeAsync` 改成最后一次性落盘（以前每刮一张重写整个 JSON）。
- `CoverSource` 新增 `count` / `clearAll` —— 缓存有多少、清空，是它自己的事。
- 新增 `ui/CoverImage`：解码 + 缓存 + 按文件 mtime 自动失效。
  `GameCard.clearCache()` 这个「业务代码要记得喊」的约定消失了。
- **修掉一个真 bug**：`refresh` 以前是「先删旧图再取新图」，取不到就两手空空。
  现在是「先取到临时文件，成功才替换；只有上游确认没有才删旧的」。
- 验收：已上机。改名写盘 + 回读、删除（文件/元数据/封面一起没）、
  刷封面成功替换、进游戏 60fps 且 `lastPlayed` 落盘、
  「重新刮削全部」按下后 db 文件真的消失再重建（customName 清空）。

### ✅ 5. 内核 seam（候选 3）

- 新增 `core/`：`CoreSession` 一条 seam + `ConsoleCore` / `ArcadeCore` 两个 adapter + `Cores` 工厂。
- `EmuActivity` **688 → 408 行**，`if (arcade)` **12 → 0**。它现在只做三件事：
  把事件翻成「玩家 + 原始码」、管菜单、铺一块 GL 画布。
- 接口上两个关键决定：
  - `textureCoords(out8)` —— 帧缓冲形状是内核的事（主机核一块正方形，FBA 固定
    1024x512 用左上角，竖屏/翻转板还要转），渲染器只管按比例居中
  - `key(player, code, down)` —— 直接吃原始 Android 键码，各核自己翻译。
    两套映射表、32 位掩码记账、方向旋转全从 Activity 挪进 adapter
- 街机的诊断开关和 `.state0` 存档路径也跟着 adapter 走。
- 顺带：SELECT+START 开菜单的两份重复判断合成一份。
- 验收：已上机，三种情况都过：
  - 主机核（FC，Snow Bros）256x224 全纹理，60fps，存/读档、退出
  - 街机竖屏（1942）256x224 转正 + pillarbox，投币、开始、方向模式切换、退出
  - 街机横屏（dino）384x224 letterbox，60fps

### ✅ 6. 界面收口（候选 6）

- 新增 `PosterGrid`：五列网格 + 卡片适配器 + 焦点/选中同步 + 第一行上键的出口。
- 新增 `SearchField`：搜索框样式 + 输入防抖 + 按需弹输入法 + 下键出口。
- 下键出口做成 `DownTarget.focus()` 而不是「一个 View」——空列表要落到第一项，
  街机页中间还夹着一排分类按钮。
- 5 份 `private int dp(int v) { return Ui.dp(v); }` 删掉；`Selection` 变成 PosterGrid 的内部实现。
- 验收：已上机。大厅左右移卡、上键回 tab、搜索页自动弹输入法、
  下载页 chips + 列表 + 已下载勾、封面缩略图都正常。

**还没做（已知、留着）**：「图标 + 文字」行还写着 4 份（详情页动作行 / 设置页 row /
ActionMenu 的菜单行 / 大厅 tab），焦点环背景还有 5 份。这几处的内边距和状态各不相同，
合起来要逐屏对视觉，风险大于收益 —— 不是不知道，是排后面。

## 每一步怎么验收

没有测试，所以每步装到盒子上，手测这五条：

1. 冷启动进大厅，海报墙有图，第一张卡有焦点环
2. L1/R1 切四个平台不崩，空目录有提示文案
3. 按 X 进下载页，搜一个游戏，能下完，回大厅能看到封面
4. 按 A 进游戏，投币能玩，B 出菜单，退出不崩
5. 设置页切一次主题，清一次封面缓存

五条全过 → 提交。过不了 → 不进下一步。

### ✅ 7. 内容层收成一个 feed（这一轮）

前六步没动目录层，这一轮动的就是它。

- **规范先落盘**：`docs/feed.md` 定稿 + 八条 ADR + `GLOSSARY.md`。
  一句话：feed 只管「网上有什么、怎么下」，平台表/内核/后缀/BIOS/封面仓库名全归软件。
- **新增 `org.local.gamebox.feed`**：`Feed`（流式解析内置 feed、按平台物化、搜索、i18n 显示名）、
  `FeedGame`（身份 + 下载方式）、`Name`（折叠与排序键，从 RomIndex + DownloadActivity 两套合成一套）。
- **新增 `provider/FeedRomSource`** 实现 `RomSource`：URL 是 feed 里写好的完整地址，
  它不懂 archive.org 的 item 布局；下载后按 crc32 + 包内 dump crc 验。
- **`Net.getFile`** 多一个 `expectedCrc32`（边下边算）；**`Net` 的 connect 串行化**，见下面的坑。
- **下载页**：街机板卡分类（CPS1/CPS2…那排 chips）删掉了 —— 那套分类来自 `drvrom.xml`，
  按 ADR-0001 归软件侧数据，而软件侧已经没有它了。搜中文名从 0 条变成能用（i18n 覆盖 92%）。
  搜索从「主机一条实现 + 街机又抄一条」合成一条（`Feed.search`）。
- **海报墙/详情页/本地搜索用 feed 的名字**：`Library.scan` 给每条填
  `Feed.displayName(platform, romBase)`，于是主机也显示中文名（雪人兄弟 / 魂斗罗），
  `romBase` 仍是身份（封面、删除、改名都认它）。
- **删掉**：`RomIndex`、`ArchiveOrgProvider`、`ArcadeCatalog`、`assets/index/*.tsv.gz`、
  `assets/drvrom.xml`。`assets/` 现在只有 `gamebox-feed.json.gz` + `bios/` + `fonts/`。
- 验收：已上机，六条全过：
  - 冷启动大厅 9892 条解析 **3.2 秒**（后台线程），Dalvik 堆 10.8 MB，切平台零成本
  - 四个平台 tab 都正常，街机 6 个本地游戏显示中文名
  - 下载：FC `Contra (USA)` 87 KB，**容器 crc 通过 + 包内 dump crc 与 Retool DAT 对上**；
    街机 `mslug2` 19 MB 下完
  - 进游戏：Contra 出标题画面，1942 走 FBA 桥正常
  - 本地搜索：输入「魂斗罗」→ 匹配 2 个（FC + SFC 的魂斗罗 3）
  - 设置页：`校验下载目录` → 9892 个（红白机 2544 · 超任 3570 · 世嘉 1671 · 街机 2107）· 2026-11-29

**这一轮踩到的坑（值得记住）**：这台盒子的系统 libssl 在**并发 TLS 握手**时会 double free
（tombstone 落在 `ssl_parse_serverhello_tlsext` → `CRYPTO_free` → `dlfree`），
一屏 8 行封面各起一个线程去要图就能把进程带走，Java 层拦不住。现在 connect（握手）串行化，
封面取图收成 `Library` 里的单线程池。另外 `archive.org` 的存储节点偶发握手失败
（同一地址桌面 curl 正常），`Net.getFile` 会降级用 http 再试一次（crc32 才是校验，ADR-0005）。

**这一轮留下的**：
- 下载页/搜索页一进去就弹输入法，遥控器要先按 B 关掉才能翻列表。改法不难（进页面先给列表焦点），
  但要连「空查询显示什么」一起想，没在这一轮动。
- `Feed` 解析 3.2 秒：冷启动大厅会空等它。可以挪进 `App` 的启动线程和界面叠着跑，收益约 0.5 秒。
- 订阅的语义已经定死（ADR-0010）：单份不合并、内置是源列表里的默认项、
  订阅＝换个根路径、刷新＝整份重下（573 KB）。本轮不做，但没有待定项了。

### ✅ 8. feed 形状定稿（这一轮）

用户三句话定了形状，前两版都被否掉了：

1. 「i18n 要符合规范」→ i18n 是**按语言分层的一节**，加语言＝加一个键；
   条目里不带任何人类可读的名字（一度加过 `zh`/`title` 字段，删了）。
2. 「不是应该放到 feed 里头吗」→ **封面地址进 feed**，生成期算好，运行时照下，不猜文件名。
   ADR-0001 的「封面仓库归软件」那条更正了。
3. 「为什么要和 DAT 去比」→ 不和社区格式做兼容性工程。DAT / CSV / lst 只是生成器的原料。

条目的最终形状（6 个字段，能省的全省）：

```
platform  name                      ← 身份
files[{crc32, size, urls[]}]        ← 下载（容器）
rom{file, size, crc32}              ← 包内 ROM（3746 条有）
cover                               ← 封面地址（8997 条有）
```

`i18n` = `{ "zh-Hans": {names}, "en": {names} }`，回退链 `当前语言 → en → name`。

生成器新增三个输入（全部缓存在 `.cache/feed/`）：`MAME.dat`（6.7 MB，街机官方名）、
`FBNeo - Arcade Games.dat`（1.9 MB，补 MAME 缺的驱动）、四个封面仓库的 tree 清单
（MAME 那份 11 MB）。封面地址生成时按「盒图 → 标题画面 → 截图」挑，
文件名里的 `:` `/` 换成 `_` / ` - `（libretro 的命名规则），最后 `quote()` 转义。

app 侧：`Feed` 多读 `rom`/`cover`、i18n 收所有语言；`LibretroThumbnailsProvider`
换成 `FeedCoverSource`（那张「平台 → 仓库名」的表和两个 URL 模板整段删掉）。

验收（上机）：街机封面 **0 → 1920/2107**（1942 / 恐龙新世纪 / 合金弹头 1·2 / 街霸 2 都有盒图）；
`akatana` 这种没中文名的显示 `Akai Katana (2010/ 8/13 MASTER VER.)` 而不是驱动名；
下载页用英文名能搜到（`metal` → 14 条）；feed 478 → 570 KB，解析 3.5 s。

踩到的坑：生成器一开始把封面地址里的空格原样写进 URL
（`1942 (Revision B).png`），盒子上一个都下不来 —— 必须 `urllib.parse.quote`。

### ✅ 9. 解析：3.5 s → 0.84 s（这一轮）

冷启动停在大厅「扫描中…」3.5 秒，用户问「为什么现在就解析、算法不能优化吗」。量完发现：

```
解压 4.4 MB                 214 ms
JsonReader 全量解析         3467 ms   ← 其中 2543 ms 只是走完 token，一个对象都不建
只物化当前平台（其余跳过）   2782 ms   ← 只省 685 ms，剩下的读还是要读
先解码成 String 再解析       2563 ms   ← 换个 Reader 只省 900 ms
```

两件事：

- **拆发布形态**：`manifest.json.gz`（260 B）+ `feed/<平台>.json.gz` 四份。
  切平台只解压/解析那一份，内存里也只留当前平台。
- **手写扫描器** `feed/Json.java`：整块 `byte[]` + 字段名按字节比 + 只给要留的值分配字符串。
  桌面 JVM 上同样数据 39 ms，设备 705 ms（dalvik 解释执行，剩下的不是算法问题）。

结果：冷启动 3.5 s → 0.84 s（清单 36 + FC 840）。

再往下一层：大厅只为了十几个本地文件的中文名，却要解析 2544 条游戏条目。
把「名字」和「条目」也拆开（`<平台>.names.json.gz` / `<平台>.games.json.gz`）之后，
冷启动 → **0.37 s**（清单 32 + FC 名字 339），条目等打开下载页才读（0.86 s）。

其余平台的名字后台低优先级预热（0.1–0.3 s 每份），切 tab 零等待。踩到两个坑都记进 ADR-0009 了：并发预热会互抢 GC（每份 0.4 → 1.3 s 以上），
`largeHeap` 在这台 ROM 上**没用**（上限本来 256 MB，GC 是分配速率驱动的），已撤回。

### ✅ 10. 内容源可以在手机上改（这一轮）

用户要求：内容源变成可输入的，封面源那一行去掉；但电视上输入不现实，
所以做一个 Web 服务 —— 电视显示地址 + 二维码，手机在同一个 WiFi 下打开就填。
参考 TV Box 的做法。

- **`feed/Source`**：当前内容的「根」—— 内置（assets）或一个 URL。
  清单里路径全是相对的，所以换源就是一个字符串（ADR-0010）。
  切换时整份下到 `filesDir/feeddata.new/`，9 个文件全成功才改名，失败丢弃、旧源不受影响。
- **`ui/SourceServer`**：手写的小 HTTP 服务（只有 `GET /`、`POST /set`、`GET /reset`），
  端口 8020（占用则试 8021–8023），只在这一屏显示期间开着。
- **`SourceActivity`**：`http://<IP>:8020` 大字 + 二维码 + 当前源 + 状态；
  二维码是自己写的编码器（`ui/Qr`，字节模式、L 级、版本 1–4、掩码 0），
  用 zxing 解码验过（v2/v3/v4 三种长度都读得出）。
- 设置页：「ROM 目录 / 封面源」两行并成一行「内容源」+「重下当前内容源」。
  `LibretroThumbnails` 那套仓库表早就没了，现在封面地址完全由 feed 决定。

端到端验过：本机起 `python3 -m http.server` 当订阅源 →
盒子扫码页 `POST /set` → 0.6 s 下完 9 个文件 → 大厅照常显示（读的是 filesDir）
→ `GET /reset` 切回内置；错误地址（没有 manifest）会报错并保持内置不变。

## 现在的位置

**十步都做完了**，每一步都上机验过、单独提交。剩下的是候选 7 之外的已知重复（见第 6 步末尾）
和第 7 步末尾那条（订阅：换根路径 + 整份重下，ADR-0010；本轮不做，没有待定项）。
「一进页面就弹输入法」不是问题 —— 下载/搜索页本来就要输入，划掉了。

回滚任意一步：`git revert <commit>` 或 `git checkout <commit> -- <path>`。
