# 词汇表

这个项目里几个反复出现的词，各指一个具体的东西。写代码、写文档、讨论时用这里的词，
不要再造同义词 —— 之前「目录 / 索引 / catalog / index / 数据源」五个词指同一件事，
读代码的人每次都要重新猜。

## 内容

**feed** —— 一份目录，`docs/feed.md` 定义的结构。只有身份、名字、下载方式。
发布形态是「一个清单 + 每个平台两份」（`manifest.json.gz` +
`feed/<平台>.{i18n,games}.json.gz`），切分只为按需读，语义是同一份。已从主仓库拆分至独立的 `GameboxTV/gamebox-feed` 仓库托管。

**默认内容源（default source）** —— 随默认配置指向的官方 feed 仓库
（`https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/`，id `gamebox-official`）。
可以被自定义 URL 源顶掉，也可以恢复默认。

**内容源（source）** —— 一份 feed 的**根** URL（默认官方源或自定义订阅地址）。
在电视上「设置 → 内容源」那一屏改：那屏会开一个局域网网页（`ui/SourceServer`），
手机扫码打开、填地址 —— 电视上不填字。
清单里所有路径都是相对的，所以「换订阅」就是换个根字符串（ADR-0010）。
列表里可以有多条，**同时生效只有一条（当前源）**；单份、整份重下、不合并。

**规范名（canonical name）** —— No-Intro / FBNeo 的原始命名，含地区/版本标签，
不含扩展名：`Snow Bros. (Japan)`、`mslug`。**它就是身份的第二半**，不剥标签、不改写。

**平台（platform）** —— `FC` / `SFC` / `MD` / `ARCADE` / `FLASH`。见 `Platform.java`，这是平台表的
唯一真相来源：内核 .so、ROM 后缀、BIOS 名单、界面短名全在那里。feed 只写平台 id。

**容器（container）** —— 下载到的那个文件，通常是 zip。校验值是 `files[].crc32`。

**rom（包内 ROM）** —— 容器**里面**的那个 ROM（`.nes` / `.sfc` / MAME rom），
字段是条目的 `rom`，校验值 `rom.crc32`，「是不是那一盘卡带」看它。
和容器的 `files[].crc32` 不是一回事，别混。

**cover** —— 封面图的绝对地址，生成期算好的（盒图 → 标题画面 → 截图）。
`null` = 明确没有封面。运行时只下不猜。

**i18n 分片** —— 每个平台一份 `feed/<平台>.i18n.json.gz`，形状是
`语言 → 身份 → {name, …}`。**人类可读的东西只在这里**：条目里不带任何人类可读的字段，
加一种语言只是加一个键，加一个新字段（简介、操作说明）只是往那个对象里加一项，
不新增分片、不新增清单字段。取名字的顺序是「当前界面语言 → `en` → 规范名」。
界面文字不进 feed。

**正版（official）** —— 不是 Beta/Proto/Demo/Pirate/Unl/Aftermarket、不是坏 dump、不是合卡。
生成期唯一的过滤条件。

**1G1R** —— 「One Game One ROM」：每个游戏只留一个地区版。**本项目不做**（ADR-0006），
Retool 的 1G1R DAT 只用来取 `rom.crc32`。

## 外部托管（不在 APK 里）

**feed 仓库（`GameboxTV/gamebox-feed`）** —— 托管静态目录产物的独立仓库，
默认内容源拉取 `https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/`。

**缓存（`.cache/`）** —— 本地构建期拉取的源码缓存（如 mbedTLS 源码包）。不进 git、不进 APK、可随时删。

## 代码

**RomSource** —— 「一个 ROM 来源：能列目录、能搜、能下」的 seam。现在只有
`FeedRomSource` 一个实现，读本地 `filesDir/feeddata/` 缓存的 feed。

**CoverSource** —— 封面来源的 seam。现在的实现是 `FeedCoverSource`：
地址来自 feed 的 `cover`，它只负责下载和缓存（镜像、缓存目录、解码尺寸归软件）。

**Library** —— 本地游戏的唯一入口：读、改名、删、刷封面、启动。`GameDb` 在它后面。

**内核（core）** —— 跑 ROM 的 `.so`，随 APK 打包。`nesmain` / `snesmain` / `mdmain`，
街机走 `libarcadebridge.so` + `libfba.so`。feed 说了也不算（ADR-0005）。
