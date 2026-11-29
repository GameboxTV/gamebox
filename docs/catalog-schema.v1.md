# Game Box 目录文档规范 v1

一份 JSON = 一个平台的完整可下载目录。它替代"运行时去抓/去猜"的所有逻辑：
App 只做三件事——**读它、按名字搜、按 `archives[]` 下载并用 crc32 校验**。

生成方（`tools/gen-catalog.py`）可以随便换源、加源；App 端不随源变化而改动。
这就是这个文档存在的唯一理由：**把"目录/身份"从"某个资源站"里解耦出来**。

---

## 1. 顶层

```json
{
  "schemaVersion": 1,
  "generatedAt": "2026-11-29T23:40:00Z",
  "generator": "tools/gen-catalog.py@1",
  "platform": { "id": "FC", "title": "Nintendo Entertainment System", "ext": [".nes", ".unf"] },
  "sources": [
    { "item": "ef_nintendo_entertainment_-system_-no-intro_2024-04-23",
      "kind": "archive.org-item", "files": 6489, "fetchedAt": "2026-11-29T23:38:00Z" }
  ],
  "entries": [ ... ]
}
```

| 字段 | 说明 |
|---|---|
| `schemaVersion` | 整数。不兼容变更时 +1，App 遇到不认识的版本就拒绝加载 |
| `platform.id` | 与 App 内部平台一致：`FC` / `SFC` / `MD` / `ARCADE` |
| `platform.ext` | 内层 ROM 合法扩展名，用于校验"解出来的是不是 ROM" |
| `sources[]` | 这份文档聚合了哪些源，便于排查"某条为什么没了" |

## 2. 条目（一条 = 一个可下载的游戏文件）

```json
{
  "name": "Contra (USA)",
  "title": "Contra",
  "region": "USA",
  "quality": "official",
  "dump": null,
  "archives": [
    {
      "crc32": "88e02440",
      "size": 89689,
      "urls": [
        "https://archive.org/download/ef_nintendo_entertainment_-system_-no-intro_2024-04-23/Contra%20%28USA%29.zip"
      ],
      "via": "archive.org:ef_nintendo_entertainment_-system_-no-intro_2024-04-23"
    }
  ]
}
```

### 2.0 为什么要写死完整 URL（核心约定）

目录文档是**唯一的"怎么下"的指令集**，App 不理解任何站点的目录结构：

* 条目里给的是可直接 GET 的 **绝对 URL**，App 不需要知道 `item` / `path` 的拼接规则。
* 于是换站/加站只改生成器：同一个文件在多个地方存在，就把多个 URL 塞进同一个
  `urls[]`（同一份内容、同一个 `crc32`），App 按顺序试。
* 也因此可以**并包**：目录可以同时聚合若干互不相干的集合（大包、单游戏条目、镜像），
  谁有就用谁，不存在"绑死在某一个 item 上"。
* `via` 只是溯源信息（调试用），App 不解析；`urls` 才是契约。

### 2.1 身份（最重要的设计决定）

有两层 CRC，不要混：

| 字段 | 含义 | 何时有 |
|---|---|---|
| `dump.crc32` | **内层 ROM 的 CRC32** —— 这盘卡带的真实身份，跨源不变 | 只有当 DAT 或实测能给到时；可为 `null` |
| `archives[].crc32` | **该文件内容的 CRC32** —— 传输身份；`urls[]` 里所有镜像共享同一个值 | 来自源站 metadata，几乎总有 |

规则：

* **游戏身份** = `dump.crc32`（有则用），否则退化为 `name`。
* **下载校验** = `archives[i].crc32`，边下边算，**不用解压**。这是防截断/防串档的硬校验。
* 想验证"内核能不能跑"（例如 `gng` 那种版本不匹配），靠的是 `dump.crc32` 与内核期望值一致——这层可以后加。

### 2.2 `quality`：从 No-Intro 命名标签自动推导，不靠人工判断

| 值 | 触发（名字里出现） | 含义 |
|---|---|---|
| `official` | 无以下标签 | 正版零售 dump |
| `unlicensed` | `(Unl)` | 未授权 |
| `aftermarket` | `(Aftermarket)` | 官方复刻/再发行 |
| `pirate` | `(Pirate)` | 盗版/魔改卡 |
| `beta` | `(Beta)` | 测试版 |
| `proto` | `(Proto)` | 原型版 |
| `demo` | `(Demo)` | 演示版 |
| `hack` | `(Hack)` 或 `[h…]` / `[b…]` | 改版 / bad dump |

一个条目取**第一个命中的标签**，优先级按上表从上到下。App 用它做默认过滤与排序：
默认优先 `official`，其余在列表里明示标签、排后面（用户仍可下载）。

### 2.3 `region`

取名字里最后一个 `(…)` 里的地区词：`World` / `USA` / `Europe` / `Japan` / `Asia` /
`Brazil` / `Korea` / `China` / `Taiwan` 等。多个地区用逗号（`USA, Europe`）。未知为 `null`。

### 2.4 多源有两层，别混

| 层级 | 表达 | 含义 |
|---|---|---|
| **镜像** | 同一个 `archives[i].urls[]` 里的多个 URL | **同一份字节**（crc32 相同），只是存放位置不同 |
| **不同 dump** | `archives[]` 里的不同元素（crc32 不同） | 同名文件的不同版本（例如正版 vs 盗版 vs 重打包） |

App 策略：`archives[0]` 优先，其中的 `urls[]` 逐个试；失败再退到 `archives[1]`。
全部失败才报错。这样"某个包被删了"不会让游戏消失。

## 3. 生成规则（gen-catalog.py）

1. 对每个源 item：`GET /metadata/<id>/files?start=&count=500` 分页拉文件列表
   （每文件自带 `name/size/crc32/mtime`，这是唯一权威来源）。
2. 只保留 `platform.ext` 或无扩展名的 `.zip` 成员，跳过 `.xml/.sqlite/.torrent/图片`。
3. 用文件名解析出 `title/region/quality`（纯字符串规则，见 §2.2/§2.3）。
4. 多源按 `name` 合并，`archives[]` 去重（同 item 同 path 只留一条）。
5. 把每个文件展开成绝对 URL，写进 `archives[i].urls[]`；同一 (name, crc32) 的
   不同来源合并成镜像列表（这就是"并包"）。
6. 输出 `assets/catalog/<platform>.json.gz`（App 端读 gzip）。

## 4. App 端契约

* 只读本文件；**不再**抓网页目录、不再拼 zip 成员路径、不再手挑 item。
* 搜索：`name`/`title` 上做 fold + token 排序（`quality != official` 降权）。
* 下载：`archives[0]` 起逐个尝试 → 边下边算 CRC32 → 与本条 `archives[i].crc32` 比对 →
  不一致删除并换下一个源；全失败才报错。
* 可选：解压后若 `dump.crc32` 存在则再校验一次（强度更高，代价是多一次读盘）。

## 5. 版本策略

* 加字段：不改 `schemaVersion`，App 忽略未知字段。
* 改语义/删字段：`schemaVersion += 1`。
* 单平台文档目标体积：≤ 200 KB gzip（FC 目前 ~6.5k 条）。
