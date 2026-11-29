# ADR-0002：身份是 `(platform, 规范名)`，不再有 id

状态：已采纳（2026-11-30）

## 背景

草稿里每条游戏有 `id`，推荐形如 `"fc:crc:88e02440"`。同时 `name` 想「剥掉地区/版本标签」
做显示用。

## 决定

* 身份 = **`(platform, name)`**，`name` 是 No-Intro / FBNeo **规范名原文**，**不剥标签**。
* feed 里**没有 `id` 字段**。
* 没有 `title` / `region` / `revision` / `quality`：都能从 `name` 的标签派生，派生规则归消费方。

## 理由

1. crc 当 id 会**换容器就变**：同一个游戏从别的镜像重打包，crc 就变了，
   身份跟着飘。crc 是校验值，不是身份。
2. 规范名是社区通用键：Retool 的 DAT 用它、libretro-thumbnails 的封面文件用它
   （本机实测 `Snow Bros. (Japan)` 能取到封面）。
3. 剥标签会把 `Snow Bros. (Japan)` 和 `Snow Bros. (USA)` 合成一个 —— 而它们不是同一个东西：
   日版标题画面一键进 Time Mode，美版要输 20 个键（TCRF 有记录）。

## 后果

* 去重、搜索、封面、元数据全都活在同一个键上，不需要第二套映射。
* 街机是唯一推不出来的例外：`mslug` 是驱动名，标题只能靠 `i18n` 补（ADR-0007）。
* 当前生成的 feed 里确实没有 `id` 字段。

## 被否掉的

`id`（任何形式）、`title`/`region`/`quality` 字段、「剥标签做身份」。
