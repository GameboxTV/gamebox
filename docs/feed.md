# Game Box Feed v1

**一个 gzip 过的 JSON 文件 = 一份目录。** 运行时的内置目录就是
`assets/gamebox-feed.json.gz`（9892 条，3.01 MB 原文 / 478 KB gz）。

这份文件只解决一件事：**告诉 App「网上有什么，怎么下」**。
「我这台机器怎么跑」不在这里 —— 见 §2。这条边界是整份规范的地基，其它条款都是它的推论。

---

## 1. 一条边界

feed 里只有两类东西：

| 内容 | 属于谁 | 例子 |
|---|---|---|
| **身份** | feed | 平台 id、No-Intro / FBNeo 规范名 |
| **下载方式** | feed | `urls`、容器 `crc32`、`size` |

| 内容 | 属于谁 | 例子 |
|---|---|---|
| 平台表（内核 .so、ROM 后缀、BIOS 名单、封面仓库名、界面文案） | 软件（`Platform.java`、`Cores.java`、`LibretroThumbnailsProvider`） | `nesmain`、`.nes/.unf`、`neogeo`、`Nintendo_-_Nintendo_Entertainment_System` |
| 界面文字（按钮、提示、平台短名） | 软件 | 「下载中」「红白机」 |
| 按键映射 | 未定（Flash 那条线，见 `docs/flash-embed-plan.md`） | — |

为什么这么切：ROM 的后缀、需要哪个内核、需要哪几个 BIOS，取决于**你装的这个 App**，
不取决于网络上有哪些文件。把它们放进 feed，等于让发布者替用户决定他的机器长什么样。

后果之一是：**第三方 feed 只要写「平台 + 名字 + 地址」就能用**，不认识 `ARCADE`
这种 id 的平台，App 只是不显示（没有对应内核就等于没有这个平台），不报错、不崩。

---

## 2. 顶层结构

```json
{
  "feed":  { …封皮… },
  "i18n":  { …可选：名字的本地化… },
  "games": [ …条目，唯一的大数组… ]
}
```

三个键都可以以任意顺序出现（解析器按流式顺序读，不回头）。
不认识的键一律跳过 —— 这是 v1 唯一的向前兼容承诺，**加字段不算破坏兼容**。

顶层以外的任何键都没有定义。

---

## 3. `feed`（封皮）

```json
"feed": {
  "schema": "gamebox.feed/v1",
  "id": "gamebox-official",
  "name": "Game Box 官方目录",
  "updatedAt": "2026-11-29T17:32:48Z",
  "generator": "gen-feed@2",
  "filter": "official",
  "count": 9892
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `schema` | ✅ | `gamebox.feed/v1`。**认不出来就整份拒绝**，不要猜 |
| `id` | ✅ | 全局唯一。多 feed 并存时用来去重、命名缓存目录 |
| `count` | ✅ | `games` 应有几条。不符只记日志（流式解析时对不上账，不能当致命错误） |
| `updatedAt` | 建议 | 内容时间戳。刷新语义留给订阅那一步，当前只展示 |
| `name` | 可选 | 给人看的目录名 |
| `generator` | 可选 | 谁生成的、哪个版本 |
| `filter` | 可选 | 生成时套了什么过滤，见 §7。取值 `official` \| `none` |

**整份拒绝的唯一条件是不认识 `schema`。** 没有体积上限、没有协议白名单、没有签名、
没有单文件大小上限 —— 有 `crc32` 就够了，校验比签名更贴近「我下到的这盘卡带对不对」。

---

## 4. `games[]`（条目）

```json
{
  "platform": "FC",
  "name": "Snow Bros. (Japan)",
  "files": [
    { "crc32": "4a1f9c33", "size": 65536,
      "urls": ["https://archive.org/download/<item>/Snow%20Bros.%20%28Japan%29.zip"] }
  ],
  "dump": { "file": "Snow Bros. (Japan).nes", "size": 65536, "crc32": "4a1f9c33" }
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `platform` | ✅ | 平台 id（`FC` / `SFC` / `MD` / `ARCADE`）。App 不认识的 id → 该条目丢弃 |
| `name` | ✅ | **规范名原文，不带扩展名，不剥标签**。No-Intro / FBNeo 命名 |
| `files` | ✅ | 至少一条。每条 = 同一个容器的不同镜像 |
| `files[].urls` | ✅ | 至少一个**可 GET 的绝对地址**。按顺序试，前一个失败换下一个 |
| `files[].crc32` | 建议 | 容器（下载到的那个文件）的 CRC32，8 位小写十六进制 |
| `files[].size` | 建议 | 容器字节数。进度条 + crc 缺失时的兜底校验 |
| `dump` | 可选 | **包内 ROM** 的 `file` / `size` / `crc32`。换容器重打包也认得出来 |

没有 `id`、`title`、`region`、`quality`、`year`、`publisher`、`media`、`tags`：
- 身份就是 `(platform, name)`（§6）；
- 地区/版本/质量都能从 `name` 的标签派生出来，派生规则归消费方；
- `id` 曾经想用 `"fc:crc:xxx"`，否决了 —— 换容器重打包 id 就变（ADR-0002）；
- 封面地址不写进 feed：它跟「用哪个封面仓库」绑在一起，那是软件的事（§1）。

### 4.1 容器的落盘名

feed 不规定容器文件名。App 取 `urls[0]` 的最后一段（百分号解码）当落盘名，
取不到才退回 `name + ".zip"`。所以发布者请让 URL 的末段看起来像个文件名
（`Snow Bros. (Japan).zip`），否则用户文件夹里会出现一堆 `download`。

### 4.2 多条 `files` 的优先级

`files[]` 是**同一份数据的镜像**，不是「多版本」。按数组顺序试；第一个成功的为准。
`dump` 属于条目，不属于某一条 `files` —— 镜像之间的内层 ROM 必须一样。

---

## 5. `i18n`（可选）

```json
"i18n": {
  "zh-Hans": {
    "attribution": "名字来自 rom-name-cn（社区项目）与 MamePlus mame_cn.lst",
    "names": {
      "FC":     { "Snow Bros. (Japan)": "雪人兄弟" },
      "ARCADE": { "mslug": "合金弹头" }
    }
  }
}
```

* **键是 `(platform, 规范名)`**，语言 tag 用 BCP 47（`zh-Hans`，不是 `zh_CN`）。
* **缺失就退回 `name`。** 第三方英文 feed 完全不带 `i18n` 也照常工作。
* `attribution` 可选但强烈建议：几个来源的授权要求「注明来源、勿商用」。
* 这里只放**游戏名**。按钮、提示、平台短名是软件自己的 i18n，不进 feed。

当前内置 feed 的中文覆盖：8821 / 9892 = 89%（FC 91% / SFC 87% / MD 86% / ARCADE 92%）。
剩下约 1070 条多为冷门街机与测试版，显示时退回 No-Intro 英文名。

---

## 6. 身份与搜索键

**身份 = `(platform, name)`。** 两条身份相同的条目是同一个游戏。

`name` 用规范名原文，**不剥标签**：`Snow Bros. (Japan)` 就是它，不是 `Snow Bros.`。
理由有两条，都是实测的：

1. No-Intro 名是社区通用键，Retool 的 DAT、libretro-thumbnails 的封面文件都认它；
2. 剥了标签就分不清 `Snow Bros. (Japan)` 和 `Snow Bros. (USA)`，而这两个不是同一个东西
   —— 日版标题画面一键进 Time Mode，美版要输 20 个键（TCRF 有记录）。

搜索、去重、封面、游戏元数据全部以它为准。地区、版本、「正不正版」都是它的派生。

---

## 7. 条目规则

### 7.1 只放正版

生成器丢掉：`(Beta N)` `(Proto N)` `(Demo N)` `(Pirate)` `(Unl)` `(Aftermarket)`、
`[b..]` `[h..]` 这类坏 dump 标记、`N-in-1` 合卡。

**不做 1G1R，不做推荐标记，不做「显示全部」开关。** 同一个游戏有 5 个地区版就 5 条，
用户自己挑。曾经想用 Retool 的 1G1R DAT 当白名单，被否了：DAT 的地区优先级是
**偏好**不是**质量**（ADR-0006）。全部正版 5853 → 9892 条，只多 180 KB。

### 7.2 `filter` 字段

`"official"` 表示已按 7.1 过滤；`"none"` 表示什么都留着（`gen-feed.py --full`）。
App 不因为这个字段改变行为，它只是给人看的。

### 7.3 街机

街机条目的 `name` 是 **FBNeo 驱动名**（`mslug`），不是标题。中文名靠 `i18n` 补
（覆盖 92%），没有就显示驱动名。驱动名与标题的对应关系不从命名里猜 —— 猜错过
（`005`→「おねだり☆Princess」、`airass`→「阿帕奇空中突击」，见 ADR-0007）。

---

## 8. 三种校验值，各管一件事

| 值 | 字段 | 管什么 | 不符时 |
|---|---|---|---|
| 容器 crc | `files[].crc32` | **传输校验**：下到的这个文件对不对 | 删掉，换下一个 url，全失败就报错 |
| 容器字节数 | `files[].size` | 进度条 + 兜底 | 同上 |
| 包内 ROM crc | `dump.crc32` | **身份校验**：解压后是不是「那一盘卡带」 | 只记日志，不拦（容器可能是另一个好 dump） |

不要发明第四个。没写 `crc32` 的条目也能下，只是没有传输校验；`size` 也没有就完全靠 HTTP 长度。

---

## 9. 消费方（App）必须遵守的

1. **流式解析。** `android.util.JsonReader` + `GZIPInputStream`，一次读完，不要
   `new JSONObject(整份字符串)`：3 MB 的树在这台 2014 年的 Cortex-A7 上内存和耗时都吃不消。
2. **按平台过滤，只物化需要的。** 解析在后台线程做一次，结果缓存；解析期间界面不建树。
3. **`core` 是能力对照，不是防御。** feed 里若出现 `core` 字段（v1 没有），只用于
   「这个平台我能不能跑」的对照。App 只认随包带的 `.so`：没带内核就不显示该平台。
4. **不认识的平台 id 丢弃，不报错。**
5. **平台 id 之外的一切都由软件决定**：后缀、BIOS、封面仓库、界面文案。

---

## 10. 体积预算（实测，2026-11-30）

| 平台 | 条目 | 容器 crc 覆盖 | 内层 dump crc | 中文名 |
|---|---|---|---|---|
| FC | 2544 | 100% | 有 DAT 的那些 | 91% |
| SFC | 3570 | 100% | | 87% |
| MD | 1671 | 100% | | 86% |
| ARCADE | 2107 | 100% | | 92% |
| **合计** | **9892** | **100%** | 3746 | **89%** |

原文 3.01 MB，gzip 后 478 KB。一条平均 320 字节 —— 大头是 archive.org 的 URL。
「全部正版」比「1G1R」多 4039 条，只多 180 KB gz，所以没有理由为了体积做 1G1R。

---

## 11. 发布者最小工作流

```
1. 采：docs/sources.json 里的 item → 分页读 /metadata/<id>/files
2. 归一：命名不许改；容器的 crc32 / size 照抄；内层 ROM crc 从 DAT 里取
3. 组装：§3 / §4 / §5
4. 自检：count == games.length；每条至少 1 个 url；crc32 覆盖率打日志
5. 发布：任意静态托管；gzip 一份给弱设备
```

参考实现：`tools/gen-feed.py`（输入在 `.cache/feed/`，输出 `assets/gamebox-feed.json.gz`）。
它跑完会打印上面 §10 那张表，覆盖率掉下来能当场看见。

---

## 12. 还没定义的（v2 再说）

* **多 feed 合并。** 身份冲突（同 `(platform, name)`）时保留哪条、`files[].urls` 要不要取并集 ——
  等订阅功能真做的时候定。现在只有一份内置 feed，同一个文件内出现重复条目视为生成器 bug。
* **增量刷新。** `updatedAt` + HTTP `ETag` 的语义。
* **`input`（Flash 键位）。** 归 Flash 那条线，别现在做。
