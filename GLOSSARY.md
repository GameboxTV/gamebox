# 词汇表

这个项目里几个反复出现的词，各指一个具体的东西。写代码、写文档、讨论时用这里的词，
不要再造同义词 —— 之前「目录 / 索引 / catalog / index / 数据源」五个词指同一件事，
读代码的人每次都要重新猜。

## 内容

**feed** —— 一份目录文件，`docs/feed.md` 定义的 JSON。只有身份和下载方式。
运行时的内置 feed 是 `assets/gamebox-feed.json.gz`。

**内置 feed（bundled feed）** —— 随 APK 打包的那一份，id `gamebox-official`。
当前是 App 唯一读的 feed；订阅（多份 feed）还没做。

**规范名（canonical name）** —— No-Intro / FBNeo 的原始命名，含地区/版本标签，
不含扩展名：`Snow Bros. (Japan)`、`mslug`。**它就是身份的第二半**，不剥标签、不改写。

**平台（platform）** —— `FC` / `SFC` / `MD` / `ARCADE`。见 `Platform.java`，这是平台表的
唯一真相来源：内核 .so、ROM 后缀、BIOS 名单、界面短名全在那里。feed 只写平台 id。

**容器（container）** —— 下载到的那个文件，通常是 zip。校验值是 `files[].crc32`。

**dump** —— 容器**里面**的那个 ROM（`.nes` / `.sfc` …）。校验值是 `dump.crc32`，
「是不是那一盘卡带」看它。两者不是一回事，别混。

**i18n 段** —— feed 里 `(platform, 规范名) → 本地化名` 的映射，语言 tag 用 BCP 47。
只放游戏名；界面文字不进 feed。

**正版（official）** —— 不是 Beta/Proto/Demo/Pirate/Unl/Aftermarket、不是坏 dump、不是合卡。
生成期唯一的过滤条件。

**1G1R** —— 「One Game One ROM」：每个游戏只留一个地区版。**本项目不做**（ADR-0006），
Retool 的 1G1R DAT 只用来取 `dump.crc32`。

## 生成期（不在 APK 里）

**采集（catalog）** —— 从 archive.org item 读文件列表，产出容器 crc/size/url。
这条知识在 `tools/gen-catalog.py`，是**唯一**知道 archive.org item 布局的地方。

**生成器（generator）** —— `tools/gen-feed.py`：采集结果 + DAT + 中文名 → 一份 feed。

**缓存（`.cache/feed/`）** —— 生成期的原料与中间物。不进 git、不进 APK、可随时删。

## 代码

**RomSource** —— 「一个 ROM 来源：能列目录、能搜、能下」的 seam。现在只有
`FeedRomSource` 一个实现，读内置 feed。

**CoverSource** —— 封面来源的 seam（libretro-thumbnails + jsdelivr 镜像）。
封面仓库名归这里，不归 feed。

**Library** —— 本地游戏的唯一入口：读、改名、删、刷封面、启动。`GameDb` 在它后面。

**内核（core）** —— 跑 ROM 的 `.so`，随 APK 打包。`nesmain` / `snesmain` / `mdmain`，
街机走 `libarcadebridge.so` + `libfba.so`。feed 说了也不算（ADR-0005）。
