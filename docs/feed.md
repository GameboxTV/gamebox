# Game Box Feed v1

**一份清单 + 每平台两份（名字 / 条目），合起来是一份目录，它是内容层的唯一真源。**
运行时的内置目录是 `assets/manifest.json.gz`（308 B）加 `assets/feed/<平台>.{names,games}.json.gz`
（8 份，合计 574 KB gz / 4.54 MB 原文，9892 条）。

拆的原因只有一个：**gzip 不能随机访问，所以「装在一起」就等于「每次全读」**。

* 单文件 4.4 MB 时，想读 ARCADE 也得解压并扫过前面所有平台 —— 实测 3.5 s。
* 按平台拆开后，切平台只读那一份（0.4–1.0 s）。
* 再把**名字和条目**分开：大厅只为了十几个本地文件的中文名，却要解析 2544 条游戏条目
  （url、crc、封面全用不上）。拆开后冷启动读的是 `FC.names.json.gz`（39 KB），
  条目等**打开下载页**才读。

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

**清单**（`manifest.json.gz`）—— 只描述有哪些平台、各几条，不含任何游戏：

```json
"feed": {
  "schema": "gamebox.feed/v1", "id": "gamebox-official",
  "updatedAt": "…", "generator": "gen-feed@4", "filter": "official",
  "count": 9892,
  "origins": { "rom": "https://archive.org", "cover": "https://fastly.jsdelivr.net" },
  "platforms": [ { "id": "FC", "count": 2544,
                   "names": "feed/FC.names.json.gz",
                   "games": "feed/FC.games.json.gz" }, … ]
}
```

`origins` 只是便利字段（连通性检查用）；真地址在条目里。

**名字分片**（`feed/<平台>.names.json.gz`，24–59 KB）—— 只有 §5 的 i18n：

```json
{
  "feed":  { "schema": "gamebox.feed/v1", "platform": "FC", "kind": "names" },
  "names": { "zh-Hans": { "Snow Bros. (Japan)": "雪人兄弟" }, "en": { … } }
}
```

**条目分片**（`feed/<平台>.games.json.gz`，71–158 KB）—— 只有 §4 的条目：

```json
{
  "feed":  { "schema": "gamebox.feed/v1", "platform": "FC", "kind": "games" },
  "games": [ …条目… ]
}
```

两个键可以任意顺序出现。不认识的键一律跳过 —— 这是 v1 唯一的向前兼容承诺，
**加字段不算破坏兼容**。

## 2.1 为什么是这种布局

| 布局 | 冷启动要读 | 实测（EC6108V9C） |
|---|---|---|
| 一个大文件 | 4.4 MB | 3.5 s（`android.util.JsonReader` 走一遍 token 就要 2.5 s） |
| 清单 + 每平台一份 | 1.27 MB（FC 整份） | 0.84 s |
| **清单 + 名字/条目两份** | 39 KB（只有名字） | **0.37 s**；条目开下载页才读（0.86 s） |

分片是**发布形态**，不是语义：身份、字段、规则都一样，只是打成几份。

---

## 3. `feed`（封皮）

```json
"feed": {
  "schema": "gamebox.feed/v1",
  "id": "gamebox-official",
  "name": "Game Box 官方目录",
  "updatedAt": "2026-11-29T18:16:17Z",
  "generator": "gen-feed@3",
  "filter": "official",
  "count": 9892
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `schema` | ✅ | `gamebox.feed/v1`。**认不出来就整份拒绝** |
| `id` | ✅ | 全局唯一 |
| `count` | ✅ | `games` 应有几条。不符只记日志（流式解析对不上账，不是致命错） |
| `updatedAt` | 建议 | 内容时间戳 |
| `name` / `generator` / `filter` | 可选 | 给人看：目录名、谁生成的、生成时套了什么过滤（`official` \| `none`） |

**整份拒绝的唯一条件是不认识 `schema`。** 没有体积上限、没有协议白名单、没有签名、
没有单文件大小上限 —— 有 `crc32` 就够了。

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

### 4.1 容器的落盘名

feed 不规定容器文件名。App 取 `urls[0]` 的最后一段（百分号解码）当落盘名，
取不到才退回 `name + ".zip"`。发布者请让 URL 末段看起来像文件名。

### 4.2 `cover` 的语义

| 情况 | 含义 | App 怎么做 |
|---|---|---|
| 有 `cover` | 这张图就是它的封面 | 下，缓存，失败下次再试 |
| 没有 `cover` 字段 | 不知道 / 没算过 | 不找图（v1 内置 feed 永远会算） |
| `"cover": null` | **明确没有封面** | 一次请求都不发 |

图是什么档位（盒图 / 标题画面 / 截图）由生成器决定，App 不关心 —— 它只管下载。
当前分布：**盒图 8503 · 标题画面 488 · 截图 6，合计 8997 / 9892 = 91%**。

`files[]` 是同一份数据的镜像；`rom` 和 `cover` 属于**条目**，不属于某个镜像。

---

## 5. `i18n`（名字，按语言分）

```json
"i18n": {
  "zh-Hans": {
    "names": {
      "FC":     { "Snow Bros. (Japan)": "雪人兄弟" },
      "ARCADE": { "mslug": "合金弹头" }
    }
  },
  "en": {
    "names": {
      "ARCADE": { "mslug": "Metal Slug - Super Vehicle-001" }
    }
  }
}
```

* **键是 `(platform, 规范名)`**，语言 tag 用 BCP 47（`zh-Hans`，不是 `zh_CN`）。
* **i18n 只作用于「显示名」这一个字段。** 平台 id、规范名、crc、地址、封面都不翻译。
* **加一种语言 = 加一个键。** 条目、生成器、App 都不用改结构：
  想要日语就写 `"ja": { "names": { … } }`。
* 取名字的顺序：**当前界面语言 → `en` → `name`**。
  主机条目的 `en` 通常省略（`name` 本身就是英文名）；街机的 `name` 是驱动名，
  所以 `en` 是必需的 —— 没有它，界面会露出 `mslug` 这种驱动名。
* 缺失不是错误：第三方英文 feed 只写 `name` 也能用。

当前覆盖：`zh-Hans` 8821（89%，FC 91% / SFC 87% / MD 86% / ARCADE 92%）、
`en` 1912（街机 91%）。

来源与授权：中文名来自 `rom-name-cn`（社区项目，README 要求「注明来源、勿商用」）
与 MamePlus 的 `mame_cn.lst`；英文官方名来自 MAME / FBNeo 的 DAT。
建议在 `i18n.<语言>.attribution` 写一句（可选字段）。

---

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

## 10. 体积（实测，2026-11-29）

分片（gz）：清单 308 B；名字 FC 39 / SFC 51 / MD 24 / ARCADE 59 KB；
条目 FC 112 / SFC 158 / MD 72 / ARCADE 71 KB。原文合计 4.54 MB。

解析耗时（EC6108V9C 实测）：清单 32–51 ms；名字 100–340 ms（FC 最慢）；
条目 400–880 ms（只有打开下载页才付这笔，且走「正在读取游戏目录…」）。

| 平台 | 条目 | 中文名 | 英文名 | 内层 rom crc | 封面 |
|---|---|---|---|---|---|
| FC | 2544 | 91% | —（= name） | 有 DAT 的那些 | 96% |
| SFC | 3570 | 87% | — | | 88% |
| MD | 1671 | 86% | — | | 88% |
| ARCADE | 2107 | 92% | 1912 | 无 | 91% |
| **合计** | **9892** | **89%** | 1912 | 3746 | **91%** |

比再上一版（2.87 MB / 478 KB）多出来的 ~96 KB 几乎全是封面地址和英文名 ——
换掉了运行时的文件名猜测。

---

## 11. 发布者最小工作流

```
1. 采：docs/sources.json 的 item → 分页读 /metadata/<id>/files
2. 归一：命名不许改；容器 crc32 / size 照抄；内层 ROM crc 从 DAT 取
3. 名字：中文名表 + 官方名 DAT → i18n 段（按语言分）
4. 封面：对着封面仓库的文件清单算好地址（盒图 → 标题画面 → 截图）
5. 自检：count == games.length；每条至少 1 个 url；各类覆盖率打日志
6. 发布：任意静态托管，gzip 一份
```

参考实现：`tools/gen-feed.py`（输入缓存在 `.cache/feed/`）。

---

## 12. 订阅：单份，不合并（ADR-0010）

**一份 feed = 一份目录，整份生效；某一时刻只有一份是「当前源」。**

* 不合并、不交叉、不按条目拼；换源＝整份替换。
* **内置不是特例，是源列表里的默认项**（id `gamebox-official`，内容来自 assets）：
  URL 源可以把它**顶掉**，也可以再切回来。
* 所以「同一游戏两份 feed 冲突怎么办」这个问题不存在 —— 同时生效的只有一条；
  `feed.id` 只用于标识一份源，不参与任何优先级判断。
* 同一份 feed 内 `(platform, name)` 唯一，是**生成器**的责任（`gen-feed.py` 保证）。

**订阅就是换个根路径。** 清单里所有路径**一律相对**（`feed/FC.names.json.gz`），
根在哪由「当前源」决定：

```
"source": "assets"                                 ← 内置：根是 APK 的 assets
"source": "https://user.github.io/gamebox-feed/"   ← 订阅：根是一个 URL
```

| | 根 | 读的方式 |
|---|---|---|
| 内置 | `assets/` | `getAssets().open(根 + 路径)` |
| 订阅 | `https://…/` | 下 `根 + manifest.json.gz`，其余按需下，落盘缓存 |

**清单本身在两种情况下是一模一样的字节**（路径相对）。所以：

* 发布者：把这 9 个文件原样丢到任意静态托管，完事 —— 不需要重新生成，也不需要改任何字段。
* 客户端：换一个「根」字符串。解析、缓存、显示、封面、下载一行都不用分叉。
* 刷新：**整份重下**（9 个文件，573 KB）。不做增量 —— 增量要引入版本比对和部分失效，
  换 573 KB 的流量不值这个复杂度。

还没定义：刷新是整份重下还是增量（当前 574 KB，整份重下最省事）。
另：**`input`（Flash 键位）** 归 Flash 那条线，不在 feed 里。
