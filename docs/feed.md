# Game Box Feed v1

**一份清单 + 每平台两份（i18n / 条目），合起来是一份目录，它是内容层的唯一真源。**
运行时缓存在本地的目录是 `filesDir/feeddata/manifest.json.gz`（~372 B）加 `filesDir/feeddata/feed/<平台>.{i18n,games}.json.gz`。
默认官方内容源托管在 GitHub Raw（`https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/`），不再随 APK 打包内置一份。

拆的原因只有一个：**gzip 不能随机访问，所以「装在一起」就等于「每次全读」**。

* 单文件 4.4 MB 时，想读 ARCADE 也得解压并扫过前面所有平台 —— 实测 3.5 s。
* 按平台拆开后，切平台只读那一份（0.4–1.0 s）。
* 再把**i18n 和条目**分开：大厅只为了十几个本地文件的中文名，却要解析 2544 条游戏条目
  （url、crc、封面全用不上）。拆开后冷启动读的是 `FC.i18n.json.gz`（39 KB），
  条目等**打开下载页**才读。
* **人类可读的东西只有 i18n 一份**：当前存显示名（§5），
  以后加简介等字段也只是往同一个对象里加字段 —— 不再新增分片、不再新增清单字段。

清单小到可以随时读，报「目录共几条」不碰任何游戏。详见 ADR-0009。

这份文件回答三个问题：**这是什么游戏、名字怎么写、从哪下**。
「我这台机器怎么跑」不在里面 —— 见 §1。

---

## 1. 一条边界

| 内容 | 属于谁 |
|---|---|
| **身份**（平台 id、No-Intro / FBNeo 规范名） | feed |
| **名字**（各种语言怎么叫它） | feed（`i18n` 段） |
| **下载方式**（ROM 的 url / crc32 / size，封面的 url） | feed |
| 平台表（内核 .so、ROM 后缀、BIOS 名单） | 软件（`Platform.java`、`Cores.java`） |
| 界面文字（按钮、提示、平台短名） | 软件 |
| 封面图缓存在哪、镜像怎么重试 | 软件 |

一条判据：**「网上有这个东西、它叫什么、在哪」进 feed；「我这台机器怎么用」留软件。**

所以封面地址在 feed 里（生成期算好，运行时照下），而封面仓库的镜像策略、
缓存目录、解码尺寸在软件里。谁也不需要猜文件名。

---

## 2. 结构

**清单**（`manifest.json.gz`）—— 只描述有哪些平台、分片在哪，不含任何游戏：

```json
"feed": {
  "schema": "gamebox.feed/v1", "id": "gamebox-official",
  "updatedAt": "…", "generator": "gen-feed@4", "filter": "official",
  "origins": { "rom": "https://archive.org", "cover": "https://fastly.jsdelivr.net" },
  "platforms": [ { "id": "FC",
                   "i18n": "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/feed/FC.i18n.json.gz",
                   "games": "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/feed/FC.games.json.gz" }, … ],
  "plugins": [ { "id": "flash", "package": "com.gamebox.runtime.flash",
                 "version": 1, "size": 39807512, "crc32": "5c17af4b",
                 "urls": [ "https://…/flash-runtime-1.apk" ] } ]
}
```

`origins` 只是便利字段（连通性检查用）；真地址在条目里。
`plugins` 可选，见 §3.1：它描述的是「外部运行时」这种组件，不是游戏。

**i18n 分片**（`feed/<平台>.i18n.json.gz`，25–180 KB）—— 所有人类可读的字段（§5）：

```json
{
  "feed":  { "schema": "gamebox.feed/v1", "platform": "FLASH", "kind": "i18n" },
  "i18n": {
    "zh-Hans": {
      "16Q3-PHKR-Q976": { "name": "死神VS火影1.7" },
      "SMJE-YZ6G-HQA2": { "name": "森林冰火人中文版" }
    },
    "en": { "16Q3-PHKR-Q976": { "name": "Bleach vs Naruto 1.7" } }
  }
}
```

一层语言 → 一层身份 → **一个对象**。`name` 必填，其余可选；加新字段（`desc`、`hint`…）
不需要动分片结构，也不需要在清单里登记。

**条目分片**（`feed/<平台>.games.json.gz`，71–158 KB）—— 只有 §4 的条目：

```json
{
  "feed":  { "schema": "gamebox.feed/v1", "platform": "FC", "kind": "games" },
  "games": [ …条目… ]
}
```

两份分片里两个键可以任意顺序出现。不认识的键一律跳过 —— 这是 v1 唯一的向前兼容承诺，
**加字段不算破坏兼容**。

## 2.1 为什么是这种布局

| 布局 | 冷启动要读 | 实测（EC6108V9C） |
|---|---|---|
| 一个大文件 | 4.4 MB | 3.5 s（`android.util.JsonReader` 走一遍 token 就要 2.5 s） |
| 清单 + 每平台一份 | 1.27 MB（FC 整份） | 0.84 s |
| **清单 + i18n/条目两份** | 39 KB（只有 i18n） | **0.37 s**；条目开下载页才读（0.86 s） |

分片是**发布形态**，不是语义：身份、字段、规则都一样，只是打成几份。

---

## 3. `feed`（封皮）

```json
"feed": {
  "schema": "gamebox.feed/v1",
  "id": "gamebox-official",
  "name": "Game Box 官方目录",
  "updatedAt": "2026-12-02T15:20:30Z",
  "generator": "gen-feed@4",
  "filter": "official"
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `schema` | ✅ | `gamebox.feed/v1`。**认不出来就整份拒绝** |
| `id` | ✅ | 全局唯一 |
| `updatedAt` | ✅ | 内容时间戳。客户端**只比它**决定要不要整份重下 |
| `name` / `generator` / `filter` | 可选 | 给人看：目录名、谁生成的、生成时套了什么过滤（`official` \| `none`） |

**整份拒绝的唯一条件是不认识 `schema`。** 没有体积上限、没有协议白名单、没有签名、
没有单文件大小上限 —— 有 `crc32` 就够了。

**清单里不写条数。** 条数由客户端解析后自己数：写进清单就是二手数据，改一条忘同步一次
就出现「清单说 2544、实际 2543」，而客户端对不上账时也只能记日志。

### 3.1 `plugins[]`（可选：外部运行时组件）

有些平台不是「App 自己带内核跑」，而是交给**另一个 App**跑（目前只有 `FLASH`）。
那个 App 就是一个组件，它怎么下、多大、几版，属于「下载方式」，所以放这里。

```json
"plugins": [
  { "id": "flash",
    "package": "com.gamebox.runtime.flash",
    "version": 2015422361,
    "size": 39950872,
    "crc32": "eb48a440",
    "abi": "armeabi-v7a",
    "minSdk": 19,
    "urls": [ "https://github.com/GameboxTV/gamebox-runtime/releases/download/runtime-1/flash-runtime-1.apk" ] }
]
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `id` | ✅ | 组件标识，App 用它找自己需要的那个。第一个是 `flash` |
| `package` | ✅ | 目标包名。App 用它查「装没装」和「装的几版」 |
| `version` | ✅ | 整数，与 Android `versionCode` 同义。App 只要求 `>=` 自己需要的版本 |
| `urls` | ✅ | 按顺序试的镜像，与 `files[].urls` 完全同构 |
| `size` / `crc32` | 建议 | 和 ROM 同一套校验（§8），下完先核大小再核 crc |
| `abi` / `minSdk` | 可选 | 不满足就不提示安装，直接说「这台机器不支持」 |

三条规则（与 ADR-0005 同思路：能力是否存在是事实，不是错误）：

1. **没有 `plugins` 这一节 = 这个内容源不提供组件**。App 不报错，用时提示一句。
2. 组件是**另一个包名**，只按 `package` + `version` 判定，不验签名、不做白名单。
3. 装组件需要用户在系统安装框上点一次「安装」（Android 不允许静默安装），
   所以 `plugins[]` 只解决「从哪下」，不解决「怎么装上」。

**宿主不内嵌组件 APK**：官方源的这个字段指向
[`gamebox-runtime` 的 Release 附件](https://github.com/GameboxTV/gamebox-runtime/releases)，
换版本只需改 `version` / `crc32` / `urls`，宿主不用重新发版。
运行时的依赖（Adobe Flash Player 11.1）不由 feed 分发，也不做检测之外的处理。

---

## 4. `games[]`（条目）

条目里**没有任何人类可读的名字**，名字全在 `i18n`（§5）。一条 = 身份 + 下载。

```json
{
  "platform": "ARCADE",
  "name": "mslug",
  "files": [
    { "crc32": "d123fe67", "size": 129656,
      "urls": ["https://archive.org/download/<item>/mslug.zip"] }
  ],
  "rom":   { "file": "201-p1.p1", "size": 1048576, "crc32": "…" },
  "cover": "https://fastly.jsdelivr.net/gh/libretro-thumbnails/MAME@master/Named_Boxarts/Metal%20Slug%20-%20Super%20Vehicle-001.png"
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `platform` | ✅ | 平台 id（`FC` / `SFC` / `MD` / `ARCADE`）。App 不认识的 id → 该条目丢弃 |
| `name` | ✅ | **规范名（No-Intro 名 / FBNeo 驱动名），不剥标签**。身份 + i18n 的键 |
| `files` | ✅ | 至少一条，每条 = 同一个容器的不同镜像 |
| `files[].urls` | ✅ | 至少一个**可 GET 的绝对地址**，按顺序试 |
| `files[].crc32` | 建议 | 容器（下载到的那个文件）的 CRC32，8 位小写十六进制 |
| `files[].size` | 建议 | 容器字节数，进度条 + crc 缺失时的兜底 |
| `rom` | 可选 | **包内 ROM** 的 `file` / `size` / `crc32`（身份校验，3746 条有） |
| `cover` | 可选 | 封面图的绝对地址。**没有就是没有** —— 见 §4.2 |

没有 `id`、`title`、`region`、`quality`、`i18n` 内联字段：
- 身份就是 `(platform, name)`；
- 地区/版本/质量都能从 `name` 的标签派生；
- 名字只有 `i18n` 一个地方（§5），加语言不需要动条目结构。

### 4.1 容器的落盘名（**合同**，不是描述）

**落盘名 = `name` + `urls[0]` 末段的扩展名。** 三件事都依赖这一条：

1. 本地库按文件名反查 feed（`Library.romBaseOf` → `Feed.find`），查的是 `name`；
2. i18n 的显示名、`controls` 的键都是 `name`；
3. 落盘名是唯一让「下载完还能认出这是哪个游戏」的东西。

所以 `name` 必须是**文件名安全、唯一**的字符串，且 URL 末段的扩展名要真实（`.zip` / `.swf`）。
URL 末段叫什么本身无所谓 —— `<sha256>.swf`、`game.swf` 都行，落盘时会换成 `name`。

生成器必须在写盘前断言：`(platform, name)` 全局唯一、`fileName()` 落盘文件名安全（非空、无路径分隔符与非法字符）。
不满足就失败，不要产出一份看起来正常、实际下载后查不到名字或写盘失败的 feed。

### 4.2 `cover` 的语义

| 情况 | 含义 | App 怎么做 |
|---|---|---|
| 有 `cover` | 这张图就是它的封面 | 下，缓存，失败下次再试 |
| 没有 `cover` 字段 | 不知道 / 没算过 | 不找图（v1 官方 feed 永远会算） |
| `"cover": null` | **明确没有封面** | 一次请求都不发 |

图是什么档位（盒图 / 标题画面 / 截图）由生成器决定，App 不关心 —— 它只管下载。
当前覆盖：**FC 2452/2544 · SFC 3156/3570 · MD 1469/1671 · ARCADE 1920/2107 ·
FLASH 4969/5019，合计 13966 / 14911 = 93%**（其余是 `"cover": null`）。

`files[]` 是同一份数据的镜像；`rom` 和 `cover` 属于**条目**，不属于某个镜像。

### 4.3 `controls`（可选：按键映射）

外部运行时平台（`FLASH`）专用。**一组 = `[游戏键, 设备键]`**，读作「游戏要这个键 ← 手柄这个键」。
两边都是 **Android keycode 数字**，没有名字、没有动作词表。

```json
"controls": {
  "1P": [[21,21], [22,22], [19,19], [20,20], [62,96], [54,97]],
  "2P": [[19,188], [20,189]]
}
```

| 规则 | |
|---|---|
| 一组必须恰好两个数 | 不是两个、或出现 `<= 0` → **丢这一组**，不丢整条、不整份拒绝 |
| 同一个游戏键可以出现多组 | `[[21,21],[21,96]]` = 左方向键和手柄 A 都是「左」（查表按设备键，这个能力是白给的） |
| 一个设备键只能属于一个游戏键 | 运行时取首命中，写了也只算第一组 |
| 写了 `2P` 分区 | 才是双人游戏；没写就是单人 |
| 没写 `controls` | 全部原样透传（方向键能玩，其它键按下去没反应） |
| 玩家覆盖 | 只覆盖右边那一列，按**游戏键**对齐；以 feed 声明的游戏键为准，对不上的本地记录忽略 |

玩家号怎么来：运行时按**手柄设备的枚举下标**（第 0 个手柄 = 1P，第 1 个 = 2P）
把事件分到 `1P` / `2P` —— 与 RetroArch（`[设备索引].cfg`）、Dolphin（按设备排序分配端口）一致。
两个同型号手柄靠下标区分，所以不需要存设备名或 deviceId。**feed 只谈端口，不谈设备。**

### 4.4 为什么是裸键码

* 运行时那边是 `int[]` 里查表 → `new KeyEvent(action, dst)`，**一张翻译表都不用有**；
  游戏侧那一列按原样交给 Gecko，由它自己翻成 DOM keyCode，不存在「我们一张表、Gecko 一张表」漂移的可能。
* 动作名（`jump` / `fire`）一个游戏一套，第三方写一个游戏就得发明一组名字，词表无限膨胀；
  键码是有限的公共空间，写出来两边都能直接用。
* 代价：数字的含义绑定在本项目这套运行时栈上（Gecko + Flash 插件）。换栈时这些游戏要重新验证 ——
  可接受，因为 feed 只是默认值，玩家覆盖永远优先。

走线：feed 的 `Map<String,int[][]>` → 合成玩家 diff → `Controls.keymap()` 补 `player` 前缀
→ 三元组 `[player, 设备键, 游戏键, …]` → `gb.keymap`（ADR-0011）。

---

## 5. `i18n`（人类可读的文字，按语言分）

```json
"i18n": {
  "zh-Hans": {
    "Snow Bros. (Japan)": { "name": "雪人兄弟" },
    "mslug":              { "name": "合金弹头" }
  },
  "en": {
    "mslug": { "name": "Metal Slug - Super Vehicle-001" }
  }
}
```

* 键是**身份**（`(platform, name)` 里的 `name`），值是一个对象，`name` 必填。
* 语言 tag 用 BCP 47；取名字的顺序是「当前界面语言 → `en` → 规范名」。
* 界面文字（按钮、提示、平台短名）**不进 feed**。
* 这一份分片是**每个平台一个文件**，文件本身已经带了平台，所以里面不再套一层平台。


## 6. 身份与搜索键

**身份 = `(platform, name)`。** 两条身份相同的条目是同一个游戏。

`name` 用规范名原文，**不剥标签**：`Snow Bros. (Japan)` 就是它，不是 `Snow Bros.`。

1. No-Intro 名是社区通用键，Retool 的 DAT、libretro-thumbnails 的封面文件都认它；
2. 剥了标签就分不清 `Snow Bros. (Japan)` 和 `Snow Bros. (USA)` —— 日版标题画面一键进
   Time Mode，美版要输 20 个键（TCRF 有记录）。

地区、版本、「正不正版」都是它的派生。

---

## 7. 条目规则

### 7.1 只放正版

丢掉 `(Beta N)` `(Proto N)` `(Demo N)` `(Pirate)` `(Unl)` `(Aftermarket)`、
`[b..]` `[h..]` 坏 dump 标记、`N-in-1` 合卡。

**不做 1G1R、不做推荐标记、不做「显示全部」开关。** 多版本就多版本。

### 7.2 街机

`name` 是 FBNeo 驱动名（`mslug`），显示名走 `i18n`（`en` 补官方名，`zh-Hans` 补中文名），
封面地址按 `en` 名字对 libretro 的命名约定算好。

---

## 8. 三种校验值，各管一件事

| 值 | 字段 | 管什么 | 不符时 |
|---|---|---|---|
| 容器 crc | `files[].crc32` | **传输校验**：下到的这个文件对不对 | 删掉，换下一个 url |
| 容器字节数 | `files[].size` | 进度条 + 兜底 | 同上 |
| 包内 ROM crc | `rom.crc32` | **身份校验**：解压后是不是「那一盘卡带」 | 只记日志，不拦 |

封面不做校验（它不是身份，坏了就是一张丑图）。

---

## 9. 消费方（App）必须遵守的

1. **按需要什么读什么**：清单 → 当前平台的名字 → （打开下载页才）当前平台的条目。
   其余平台的名字在后台预热（低优先级、单线程 —— 并发解析会互相抢 GC，
   每份从 0.2 s 涨到 1.3 s 以上）。
2. **自己扫字节，别用 `android.util.JsonReader`**：官方解析器在这台盒子上走一遍
   4.4 MB 的 token 要 2.5 s（逐字符解码 UTF-8 + 每个字段名 `new String`）。
   手写扫描器把字段名按字节比，只给要保留的值分配字符串，同样的活在设备上快 4 倍
   （桌面 JVM 上快 60 倍，剩下的差距是 dalvik 解释执行）。
3. **显示名走 §5 的回退链**；条目里没有名字可读。
4. **有 `cover` 才去下**；`null` 表示确认没有。
5. **不认识的平台 id 丢弃，不报错。** 内核 .so 随包带，没带就没有这个平台。

---

## 10. 体积（实测，2026-12-02）

分片（gz）：清单 372 B；名字 FC 40 / SFC 52 / MD 25 / ARCADE 61 / FLASH 179 KB；
条目 FC 112 / SFC 158 / MD 72 / ARCADE 71 / FLASH 187 KB。全量 11 个文件约 948 KB。

解析耗时（EC6108V9C 实测）：清单 32–51 ms；名字 100–340 ms（FC 最慢）；
条目 400–880 ms（只有打开下载页才付这笔，且走「正在读取游戏目录…」）。

| 平台 | 条目 | 中文名 | 英文名 | 内层 rom crc | 封面 |
|---|---|---|---|---|---|
| FC | 2544 | 91% | —（= name） | 有 DAT 的那些 | 96% |
| SFC | 3570 | 87% | — | | 88% |
| MD | 1671 | 86% | — | | 88% |
| ARCADE | 2107 | 92% | 1912 | 无 | 91% |
| FLASH | 5019 | 3%（zh-Hans 171 条） | — | 无 | 99% |
| **合计** | **14911** | — | 1912 | 3746 | **93%** |

比再上一版（2.87 MB / 478 KB）多出来的 ~96 KB 几乎全是封面地址和英文名 ——
换掉了运行时的文件名猜测。

---

## 11. 发布者最小工作流

```
1. 采：archive.org 对应合集 item → 分页读 /metadata/<id>/files
2. 归一：命名不许改；容器 crc32 / size 照抄；内层 ROM crc 从 DAT 取
3. 名字：中文名表 + 官方名 DAT → i18n 段（按语言分）
4. 封面：对着封面仓库的文件清单算好地址（盒图 → 标题画面 → 截图）
5. 自检：count == games.length；每条至少 1 个 url；各类覆盖率打日志
6. 发布：任意静态托管，gzip 一份（官方 feed 托管在 GameboxTV/gamebox-feed）
```

---

## 12. 订阅：一份本地源列表，同时只生效一条（ADR-0010 / ADR-0012）

**一份 feed = 一份目录，整份生效；某一时刻只有一份是「当前源」。**

* 不合并、不交叉、不按条目拼；换源＝整份替换。
* **源列表存在这台机器上**：每条是 `(名字, 根 URL)`，出厂只有一条 default 条目
  （`https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/`）。
  它就是列表里的普通一员，可以改名、可以删、可以再加几条。
* 所以「同一游戏两份 feed 冲突怎么办」这个问题不存在 —— 同时生效的只有一条；
  `feed.id` 只用于标识一份源，不参与任何优先级判断。
* 同一份 feed 内 `(platform, name)` 唯一，是**生成器**的责任。

**名字是本地属性，不进 feed。** 显示名按这个顺序取：

1. 用户给这条源起的名字（换源页上填，可随时改）；
2. 没填 → 清单自报的 `feed.name`（`"Game Box 官方目录"`）；
3. 再没有 → URL 的 host + path（`raw.githubusercontent.com/gamebox-feed`）。

改名字只改本地这一份，不触发下载；也不要求发布者配合。

**一条源 = 一个清单地址**，清单里所有分片写的都是**绝对 URL**，客户端拿到什么下什么，
不做任何路径拼接：

```json
"games": "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/feed/FC.games.json.gz"
```

| | 填什么 | 读的方式 |
|---|---|---|
| 任意源（内置默认或自定义） | `https://…/manifest.json.gz` | 按清单里的绝对 URL 逐个下到 `filesDir/feeddata/`，按需读 |

代价与收益：

* 清单是自包含的，客户端里没有「根」这个概念，也就没有拼接出错的可能。
* 反向代价：**清单不可移植** —— 想换一个托管地址（镜像、局域网自建源），要生成一份
  写着自己地址的清单。发布者本来就是自己出清单，所以这条只影响「原样拷一份」这个用法。
* 刷新：**整份重下**。不做增量 —— 增量要引入版本比对和部分失效，不值这个复杂度。

### 增删改查在哪做

| 操作 | 电视（遥控器） | 手机网页 |
|---|---|---|
| 看列表 / 切换 | ✅ 方向键选中、确认键切换 | ✅ 点卡片 |
| 新增（名字 + 清单地址） | ✖ | ✅「新增内容源」 |
| 改名字 / 改地址 | ✖ | ✅「编辑」 |
| 删除 | ✖ | ✅（删光就是没有源，不自动补回） |

盒子只有遥控器，输 URL 是折磨（这台机器的输入法还会把 ASCII 当拼音吃掉），
所以文字输入全在手机上：

1. 电视上进「设置 → 内容源」，这一屏显示 `http://<局域网IP>:8020` 和一个二维码；
2. 手机连同一个 WiFi，扫码打开那个页面；
3. 页面里增删改，或点卡片切换；
4. App 整份下载到 `filesDir/feeddata/`，全部成功才切换；失败就丢掉半成品，旧的源照旧能用；
5. 页面和电视上都会显示结果（几秒）。

HTTP 服务只在这一屏显示期间开着，退出即关。
