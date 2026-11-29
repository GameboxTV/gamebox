# Game Box Feed v1（单文件订阅源规范）

**一个 JSON 文件 = 一个订阅源。** 放任何静态托管（GitHub / GitLab / Pages / jsDelivr / nginx），
App 只做一件事：`GET <url>` → 解析 → 缓存 → 按平台和名字过滤。

设计取舍先说清：

* **单文件**：订阅就是一个 URL，用户不用理解目录结构，发布者只需上传一次。
* **自描述**：平台定义、质量分级、镜像、封面地址全部写在 feed 里，所以
  **加平台 / 加镜像 / 加精选集都不需要改 App**。
* **可流式解析**：body 是一个 JSON 对象，`games` 是扁平数组；用 gzip 后 FC+SFC+MD+ARCADE
  约 1.3 MB，弱设备上按需一次性读入（后续可平滑加 `"lineDelimited": true` 变体）。
* **只为下载服务**：每条都带 `crc32` + `size` + 可 GET 的 `urls[]`，让"下载"变成"可校验安装"。

---

## 1. 结构总览

```json
{
  "feed":    { …封皮与版本… },
  "platforms": [ …平台定义… ],
  "collections": [ …可选：精选集/分类… ],
  "games":   [ …条目（唯一必填的大数组）… ]
}
```

## 2. `feed`（封皮）

```json
"feed": {
  "schema": "gamebox.feed/v1",
  "id": "gamebox-official",
  "name": "Game Box 官方目录",
  "description": "No-Intro / FBNeo 标准命名；逐文件 CRC32 校验",
  "homepage": "https://example.org/gamebox",
  "maintainer": "you@example.org",
  "license": "仅索引与元数据；ROM 版权归各自权利人",
  "updatedAt": "2026-11-30T00:10:00Z",
  "generator": "tools/gen-feed.py@1",
  "count": 18000,
  "encoding": { "gzip": true, "lineDelimited": false }
}
```

| 字段 | 必填 | 语义 |
|---|---|---|
| `schema` | ✅ | `gamebox.feed/v1`。**不认识的 schema 就整体拒绝**，不要猜 |
| `id` | ✅ | 全局唯一。App 用它去重（同一 feed 订阅两次只留一个）与命名缓存目录 |
| `updatedAt` | ✅ | 整份 feed 的时间戳；配合 HTTP `ETag`/`Last-Modified` 判断是否需要重下 |
| `count` | ✅ | `games` 长度，用于校验下载完整性 |
| `encoding.gzip` | 建议 | 内容是否为 gzip（App 也按魔数自动判断，别只信字段） |
| `encoding.lineDelimited` | 建议 | 预留：为超大 feed 提供 NDJSON 变体 |

## 3. `platforms`（平台定义随 feed 走）

```json
{
  "id": "FC",
  "title": "Nintendo Entertainment System",
  "aliases": ["NES", "Famicom", "红白机"],
  "ext": [".nes", ".unf"],
  "bios": [],
  "core": { "lib": "nesmain" },
  "coverRepo": "Nintendo_-_Nintendo_Entertainment_System"
}
```

* `aliases` 让 App/搜索能接受 `NES`、`红白机` 这类写法，**不用在代码里硬编码**。
* `bios` 列该平台需要的 BIOS 文件名（街机才有），App 可据此提示缺 BIOS。
* `core` 是"用哪个内核"，`coverRepo` 是"封面目录名"——都属于平台的定义，跟着 feed 走。

## 4. `games`（条目）

```json
{
  "id": "fc:crc:88e02440",
  "platform": "FC",
  "name": "Contra (USA)",
  "title": "Contra",
  "region": "USA",
  "revision": null,
  "quality": "official",
  "year": 1988,
  "publisher": "Konami",
  "players": 2,
  "tags": ["run-and-gun"],
  "collections": ["retail"],
  "dump":   { "crc32": "a4e2c5d8", "size": 131088, "file": "Contra (USA).nes" },
  "files":  [ { "crc32": "88e02440", "size": 89689,
                "urls": ["https://archive.org/download/<item>/Contra%20%28USA%29.zip"] } ],
  "media":  { "boxart": "https://thumbnails.libretro.com/…/Named_Boxarts/Contra%20%28USA%29.png" },
  "changedAt": "2026-11-30T00:10:00Z"
}
```

### 4.1 必填 / 可选

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | ✅ | 稳定标识。推荐 `"<platform>:crc:<文件CRC32>"`，退化时用 `"<platform>:name:<name>"` |
| `platform` | ✅ | 必须是 `platforms[].id` 之一 |
| `name` | ✅ | 标准名（No-Intro 风格，**不含扩展名**）。搜索/去重/封面的键 |
| `files[].urls` | ✅ | 至少一个可 GET 的**绝对地址** |
| `files[].crc32` | 强烈建议 | 文件内容的 CRC32（8 位小写十六进制）→ App 边下边校验 |
| `files[].size` | 强烈建议 | 字节数；crc32 缺失时的兜底校验 + 进度 |
| `title` | 建议 | 去掉地区/版本标签的标题，用于显示与搜索 |
| `quality` | 建议 | 见 §4.2；缺省视为 `official` |
| `region` | 建议 | `World/USA/Europe/Japan/Asia/China/…`，多个用逗号 |
| `dump` | 可选 | **内层 ROM** 的 crc/size/文件名（跨源不变的真实身份）；有则强度更高 |
| `media.boxart` | 可选 | 封面绝对 URL；没有就让 App 按 `name` 自己找 |
| `collections` | 可选 | 关联到 `collections[].id`（精选集/来源分组） |
| `changedAt` | 可选 | 增量同步用 |

### 4.2 `quality` 分级（自动从命名标签推导）

| 值 | 触发 | 显示建议 |
|---|---|---|
| `official` | 无标签 | 默认优先 |
| `unlicensed` | `(Unl)` | 标注"未授权" |
| `aftermarket` | `(Aftermarket)` | 标注"复刻" |
| `beta` / `proto` / `demo` | `(Beta)` / `(Proto)` / `(Demo)` | 标注，排后 |
| `pirate` | `(Pirate)` | 标注，排后 |
| `hack` | `(Hack)` / `[h…]` / `[b…]` | 标注，排后 |

**不隐藏任何分级**：用户有权下自己想下的版本，App 只是排序和标注。

### 4.3b `input`：Flash 游戏的按键映射（数据，不是代码）

Flash 游戏只认两类输入：**键盘按键** 和 **鼠标**。所以我们不需要为每个游戏写逻辑，
只需要在 feed 里描述"这个游戏要哪些键"：

```json
"input": {
  "mode": "keyboard",              // keyboard | pointer | hybrid
  "players": [
    { "map": { "up": "W", "down": "S", "left": "A", "right": "D",
               "action1": "J", "action2": "K", "start": "ENTER" } },
    { "map": { "up": "UP", "down": "DOWN", "left": "LEFT", "right": "RIGHT",
               "action1": "1", "action2": "2" } }
  ],
  "pointer": { "move": "rightStick", "clickA": "mouse1", "clickB": "mouse2" },
  "notes": "两人共用同一键盘：1P=WASD+J/K，2P=方向键+1/2"
}
```

取值是**键名**（`W`/`UP`/`SPACE`/`ENTER`/`Z`…）或鼠标动作（`mouse1`/`mouse2`），
不是平台相关码——发布者照抄游戏说明里的键位即可。

**优先级**（App 合并时）：用户本地覆盖 > feed 里的 `input` > 按 `mode` 的内置默认。

三种 `mode` 的含义：

| mode | 手柄怎么用 |
|---|---|
| `keyboard` | 手柄按钮/摇杆 → 键盘按键（单人 WASD 派 / 双人 WASD+方向键派） |
| `pointer` | 右摇杆移动虚拟光标，A=左键，B=右键（黄金矿工这类点击游戏） |
| `hybrid` | 左摇杆当方向键、右摇杆当鼠标、A 既是左键也发 action1 |

内置默认（没有 `input` 字段时）：
* `keyboard` → P1: `WASD` + `J/K`；P2: `↑↓←→` + `1/2`
* `pointer` → 右摇杆 + `A/B`

> 这套字段的意义：**"每个游戏键位都不一样"从代码问题变成数据问题**。
> 社区补一条 `input` 就多一个能用手柄玩的游戏，App 和宿主都不用动。

### 4.3 两层哈希（别混）

| 层级 | 字段 | 用途 |
|---|---|---|
| 文件级 | `files[].crc32` | **传输校验**：边下边算，不符就删掉换下一个 URL |
| dump 级 | `dump.crc32` | **身份校验**：解压后比对，确认是"那一盘卡带"，与内核期望值可比 |

## 5. `collections`（可选，但让 feed 更丰富）

```json
{ "id": "retail",  "title": "正版零售", "filter": { "quality": ["official"] } },
{ "id": "1g1r",    "title": "精选（每游戏一个地区版本）" },
{ "id": "fbneo",   "title": "FBNeo 街机集" }
```

App 可以把它们渲染成"分类标签"，**而不用改代码**——这是把"分类"从代码挪进数据的意义。

## 6. 订阅语义（App 该怎么做）

1. 用户填 URL（可多个 feed 并存）。
2. `GET` 带 `If-None-Match` / `If-Modified-Since`；304 就直接用缓存。
3. 校验 `feed.schema` 与 `count`；`count` 与 `games.length` 不一致视为损坏。
4. 落盘：`<data>/feeds/<feed.id>.json`（解压后明文，便于直接读）。
5. 多 feed **合并**：按 `(platform, name)` 归并条目，`files[].urls` 取并集（不同发布者互为镜像）；
   `quality` 冲突时保留更"干净"的那个（rank：official > unlicensed > aftermarket > beta/proto/demo > pirate > hack）。
6. 离线：缓存即目录；断网仍可浏览/玩已有的，只是不能下新文件。

## 7. 体积预算（实测，2026-11-30）

| 平台 | 条目 | 未压缩 | gzip |
|---|---|---|---|
| FC | 6489 | ~2.7 MB | ~214 KB |
| SFC | 5440 | ~2.0 MB | ~170 KB |
| MD | 3574 | ~1.3 MB | ~102 KB |
| ARCADE | 2309 | ~0.6 MB | ~60 KB |
| **合计** | **17812** | **~6.6 MB** | **~0.55 MB** |

一个 JSON 完全放得下；静态托管通常还会再压一次。
若将来突破 20 MB，再把 `encoding.lineDelimited` 打开、按 `platform` 分片——**那是 v2 的事**。

## 8. 发布者最小工作流

```
1. 采集：源清单（docs/sources.json）里挑 item → 分页读 /metadata/<id>/files
2. 归一：命名解析出 title/region/quality；按 (name, crc32) 合并成镜像
3. 组装：套上 §2/§3/§4 的字段
4. 校验：count == games.length；每条至少 1 个 url；crc32 覆盖率打日志
5. 上传：任意静态托管；把 URL 贴到 App 的"添加订阅源"
```

## 9. 取代关系

本规范**取代**以下临时方案（可以删）：

* `assets/index/<platform>.tsv.gz`、`assets/catalog/<platform>.json.gz`（按平台切片）
* `docs/catalog-schema.v1.md`、`docs/feed-spec.v1.md`（拆片版规范）
* `tools/gen-index.py`

保留：

* `docs/sources.json` —— **发布者内部**用的源清单（不对外，不属于 feed 格式）
* `docs/source-survey.md` —— 源调研结论（哪些 item 合格、为什么）
