# 游戏源调研（2026-11-29）

目的：把"从哪拿 ROM"这件事标准化，并列出**还能补什么**。
结论先给：**archive.org 上 `ef_*` 一族 + 若干 `no-intro_*` 扁平 item 已经足够，
判据不是"包大不大"，而是四条硬标准。街机源同样合格。**

---

## 1. 一个源"合格"的四条硬标准

| # | 标准 | 为什么 |
|---|---|---|
| 1 | **扁平结构**（一个游戏一个文件，而不是"一个大 zip 里装几千个"） | 只有扁平 item 的 metadata 才给**每个游戏文件**的哈希；大容器只给容器的哈希，成员拿不到 |
| 2 | **metadata 里有 `crc32`**（`/metadata/<id>/files`） | 这是唯一免 Key、可编程、逐文件权威的校验值；有了它下载才能"边下边校验" |
| 3 | **No-Intro（或同等 TOSEC）标准命名**，名字里带 dat 日期 | 名字即身份：搜索、封面、去重、质量标签全靠它 |
| 4 | **HTTP 直链可下载**（`/download/<id>/<path>`） | 不需要额外客户端；BT-only 的直接排除 |

两条软标准：**有镜像冗余**（同 crc32 的多份地址）、**有 dat 时间戳可判断新旧**。

## 2. 已实测的合格清单

全部实测：抽 200–300 个文件，`扁平=100%`、`crc32=100%`。

### 2.1 主机（与 App 现有平台一致）

| 平台 | item | 条目 | 体积 | 备注 |
|---|---|---|---|---|
| FC | `ef_nintendo_entertainment_-system_-no-intro_2024-04-23` | 6494 | 1.28 GB | 与 `No-Intro_NES`(5363) 内容一致，可互为镜像 |
| SFC | `no-intro_snes` | 5487 | 6.5 GB | **比 ef 版(4126) 多 1361 条**；有 `Aftermarket/` 等子目录（URL 带路径即可） |
| SFC（备） | `ef_nintendo_snes_no-intro_2024-04-20` | 4126 | 3.77 GB | ef 族，纯扁平 |
| MD | `no-intro_md` | 3689 | 2.7 GB | 比 ef 版(3268) 多 421；`Mega Drive/` 子目录 |
| MD（备） | `ef_mega_genesis_no-intro_2024-04-21` | 3268 | 2.52 GB | ef 族，纯扁平 |

### 2.2 街机

| item | 条目 | 结构 | crc32 |
|---|---|---|---|
| `fbneo-1g1r-non-merged-rom-set_202605` | 2309 | 扁平（`mslug.zip` 这种驱动名） | **300/300 抽样全带** |

即：街机现在**也满足四条硬标准**，之前"没 size 校验"的缺口现在可以用 crc32 补上。

### 2.3 同一族里可以加的其它平台（App 的平台表还没这些，属于"以后能补"）

| 平台 | item | 条目 | 体积 |
|---|---|---|---|
| GB | `ef_Nintendo_Gameboy_No-Intro_2024-04-23` | 2188 | 0.26 GB |
| GBC | `ef_GBC_No-Intro` | 2468 | 1.04 GB |
| GBA | `ef_gba_no-intro_2024-02-21` | 3559 | 14.5 GB |
| PCE | `ef_pce_No-Intro_2024` | 484 | — |
| N64 | `ef_nintendo_64_no-intro_2024-02-10` | 1220 | 15.5 GB |

光碟类（PS1/Saturn/Dreamcast/PSP）也在 `ef_*` 里，但属于另一次工程（多碟/CHD），不在本轮范围。

## 3. 明确排除的源

| 源 | 为什么不行 |
|---|---|
| 我们原先用的 `ef_no-intro_2024_backup`（195 个平台大 zip） | 大容器：metadata 只有容器哈希，成员拿不到 → 只能比大小 |
| 各类 `*_rompack`、`*-complete-collection` 单大包 | 同上 |
| MiNERVA / Myrient 后继 | 只有 `.torrent` / magnet，没有 HTTP 下载 |
| ScreenScraper / IGDB / TheGamesDB / Hasheous | 是**元数据**服务，不是 ROM 源（可用于封面/校验，不能当下载源） |
| TOSEC 全量混合集 | 命名体系与 No-Intro 不同，可做补充源但不适合当主源 |

## 4. 怎么继续发现新源（可复用的探测流程）

**第一步 搜候选**（advancedsearch，免 Key）：

```
https://archive.org/advancedsearch.php
  ?q=(title:("no-intro") OR identifier:(no-intro)) AND title:("<平台名>")
  &fl[]=identifier&fl[]=title&fl[]=files_count&fl[]=item_size&fl[]=date
  &sort[]=files_count desc&rows=20&output=json
```

也可按族扫：`q=identifier:ef_*`（1143 个 item，注意过滤掉非游戏的同名族，如 `EF_Education_First_*`）。

**第二步 验证是否合格**（对每个候选取一页 metadata）：

```
https://archive.org/metadata/<id>/files?start=0&count=300
→ 统计：.zip 数量 / 名称是否含 "/"（扁平度）/ 是否带 crc32 / 抽样名是否为 No-Intro 风格
```

判定：扁平率 100% 且 crc 覆盖率 100% → 合格；否则只当镜像或不采用。

**第三步 并入目录**：在生成器的平台源表里加一行 item id 即可，生成器会自动按
`(name, crc32)` 合并成"镜像 / 不同 dump"两层，App 不需要改。

## 5. 规范化上还差的三件事（按价值排序）

1. **街机下载补 crc32 校验**：源已合格（见 §2.2），只要把 `fbneo` item 的 metadata
   拉进目录文档，街机也能做到"边下边校验"，并顺带解决"下到不匹配版本"的老问题。
2. **SFC/MD 换成更大的扁平源**：`no-intro_snes` / `no-intro_md`，SFC +1361、MD +421。
   同时把 ef 版留作镜像（同 crc32 自动合并）。
3. **元数据（非下载）层再考虑 ScreenScraper**：中文名/简介/盒装图，需要 devid 审批，
   与下载链路解耦，属于"锦上添花"。

## 6. 礼貌与边界

* archive.org 的 `robots.txt` 允许检索用途；本方案只做**按需单文件下载**，不做批量镜像。
* 生成目录时对 metadata 分页读（`count=500`），一次全平台约 10–20 个请求。
* MiNERVA 的 `Content-Signal: search=yes, ai-train=no` —— 即便将来它恢复 HTTP 下载，
  也不应把它整站抓下来当本地副本。

---

## 7. 大范围扫描结果（同日补充）

方法：6 组检索式汇总出 **302 个候选 item**，按文件数排序抽样探测前 90 个，
逐页读 `/metadata/<id>/files`，判定"扁平 >95% 且 crc32 >95%"。

```
探测 90 个 → 合格 39 个（43%）
```

按平台族（分类用关键词近似，MD 因 "genesis" 含 "nes" 会被并进 NES，已人工校正）：

| 平台族 | 合格源数 | 条目合计 | 最大单源 | 备注 |
|---|---|---|---|---|
| ARCADE | 2+ | 35921 | `mame230_romset` 33809 / `mame-chds-roms-extras-complete` 60149 | MAME 版号敏感，与 FBA 0.2.97 不通用 |
| NES | 7 | 23866 | 6494 | 多为同一批 dump 的镜像 |
| NDS | 4 | 17465 | 7377 | 新平台候选 |
| SNES | 4 | 11626 | 5487(`no-intro_snes`) | ef/no-intro/1g1r 三种写法 |
| PS1 | 4 | 10828 | 3041 | 光碟类，需多碟工程 |
| AMIGA | 3 | 9488 | 3173 | — |
| GB | 2 | 4150 | 2188 | 新平台候选 |
| GBA | 1 | 3559 | 3559 | 新平台候选 |
| GBC | 1 | 2468 | 2468 | 新平台候选 |
| SATURN | 1 | 2378 | 2378 | 光碟类 |
| OTHER | 10 | 70098 | 23894 | `*-rom-pack-batocera-*`（Amstrad/Apple II 等） |

**结论（重要）**：对**已有平台**来说，"更多源"几乎等于**冗余镜像**，不是更多游戏——
同一批 No-Intro dump 被多人重复上传。真正的"更多游戏"来自**加平台**：
GB/GBC/GBA/NDS/PCE/N64 都有合格源在等着。

另外 `1G1R` 系集合（`1g1r_20260308`、`1g1rsnes`、`ds-1g1r-ntsc-pal-jp`）也合格，
特点是"每个游戏只留一个地区版本"，条目少但更整齐，适合当"精选源"。
