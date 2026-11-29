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

### ☐ 3. 内容层理干净（候选 5 + 候选 4）

这两个必须一起做，拆开做会重写两遍。

- 3a `Net` 深化：`getText(url)` / `getFile(url, dest, cb)`；null = 确认没有，抛 = 暂时失败；内部管 .part + rename + 校验
- 3b `ContentProvider` 按能力拆成 `RomSource` 和 `CoverSource`；封面缓存路径不再漏给界面
- 为什么在 Library 之前：第三步做完，Library 的「刷新封面」才有干净的接口可调
- 顺手修掉：设置页那个不发请求的「重新同步目录」；`attach()` 只在两个页调用的初始化地雷
- 验收：`LibretroThumbnailsProvider.cacheFile` 在界面层不再出现

### ☐ 4. 本地游戏只有一个入口（候选 2）

- 范围：`Library` 收下 `scan` / `rename` / `delete` / `refreshCover` / `play`
- 换掉：3 份改名、3 份删除、4 份封面刷新、4 份启动 Intent
- 为什么排在 3 之后：它要调封面那条新 seam
- 顺手修掉：断网刷一次封面就把游戏永久钉死成 missing
- 验收：Activity 里搜不到 `GameDb.` 和 `LibretroThumbnailsProvider.`

### ☐ 5. 内核 seam（候选 3）

- 范围：`CoreSession` 接口 + `ConsoleCore` / `ArcadeCore` 两个 adapter；收掉 12 处 `if (arcade)`
- 为什么排这么后：这是唯一可能把「现在能跑」弄坏的一步。前面四步都是纯收益，先把它们吃干净，再来碰这个
- 验收：`grep -c "if (arcade)" EmuActivity.java` 归零；合金弹头 60fps 还能跑

### ☐ 6. 界面收口（候选 6）

- 范围：`PosterGrid`（GridView + Selection 同步 + 空状态 + 上键去处）、`SearchField`（样式 + debounce + IME）
- 为什么放最后：纯外观，风险最低，任何时候插进来都行；放最后是因为前三步会把 Theme 和 Platform 理干净，这两个模块才好写
- 验收：Hall 和 Search 里那段四十行 GridView 配置消失

## 每一步怎么验收

没有测试，所以每步装到盒子上，手测这五条：

1. 冷启动进大厅，海报墙有图，第一张卡有焦点环
2. L1/R1 切四个平台不崩，空目录有提示文案
3. 按 X 进下载页，搜一个游戏，能下完，回大厅能看到封面
4. 按 A 进游戏，投币能玩，B 出菜单，退出不崩
5. 设置页切一次主题，清一次封面缓存

五条全过 → 提交。过不了 → 不进下一步。

## 现在的位置

第 2 步完成（已上机验证，已提交）。下一步：第 3 步「内容层理干净」。

### 开工前必须先对齐的一件事

仓库里有一条**别人正在跑的线**在并行改内容层：`tools/gen-catalog.py`、`assets/catalog/*.json.gz`、
`provider/CatalogDoc.java`、`provider/Text.java`（还有 `docs/catalog-schema.v1.md`）。
它要做的正是「App 不直连资源站，只读一份自带目录文档，里面带 crc32 和镜像」。
它已经在用 `Platform` 了。

**第 3 步跟这条线撞车。** 建议：第 3 步先等这条线落地（或与它合并做），
否则我会把功能一模一样的两条检索 / 下载路径拆两遍。
