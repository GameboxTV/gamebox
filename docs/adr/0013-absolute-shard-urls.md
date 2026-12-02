# ADR-0013：清单里的分片地址用绝对 URL

状态：已采纳（2026-12-02）

## 背景

分片（`feed/<平台>.{i18n,games}.json.gz`）的地址原来写成相对路径：

```json
{ "id": "FC", "games": "feed/FC.games.json.gz" }
```

客户端于是必须维护一个「根」的概念：拿到 `https://…/main/`，再拼出每个分片的 URL。
这层拼接在实现里表现为「先 normalize 成一个以 `/` 结尾的根，再 `根 + rel`」，
而条目（`files[].urls`、`cover`）本来就是绝对地址 —— 同一份清单里两种写法，读的人要分。

## 决定

**清单里所有地址都是绝对的**，包括分片：

```json
{ "id": "FC",
  "games": "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/feed/FC.games.json.gz",
  "i18n":  "https://raw.githubusercontent.com/GameboxTV/gamebox-feed/main/feed/FC.i18n.json.gz" }
```

一条内容源的地址就是它的清单地址（`…/manifest.json.gz`）；客户端拿到清单后逐个下载，
不做任何路径拼接。本地落盘的相对路径（`feed/<平台>.games.json.gz`）只由平台 id 推导，
是缓存布局，跟清单无关。

## 理由

* 清单变成自包含的：地址只有一种写法，客户端没有「根」这个中间概念，
  也就没有「根末尾有没有斜杠」「相对还是绝对」这类拼接错误。
* 条目早就是绝对的，现在整份清单一致。

## 后果

* **清单不可移植**：改托管地址（镜像、局域网自建源、Pages 与 Raw 互换）必须生成一份
  写着自己地址的清单。这条只影响「原样拷一份就多一个源」的用法 —— 发布者本来是
  自己出清单的。
* 老数据迁移：本地存的是「根」（`…/main/`），读取时补成 `…/main/manifest.json.gz`。
* `docs/feed.md` §12 的「一条源 = 一个清单地址」取代原来的「根路径」表述。
