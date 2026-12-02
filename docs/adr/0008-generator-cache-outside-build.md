# ADR-0008：生成器的下载缓存放 `.cache/feed/`

状态：已采纳（2026-11-30）；生成器已移出主仓（见文末注）

## 背景

`gen-feed.py` 要拉几 MB 原料（No-Intro 清单、Retool DAT、两个中文名表）。
原来缓存在 `build/feed-cache/`，而 `build.sh` 第一件事是 `rm -rf build`。

## 决定

生成期的一切中间物在 `.cache/feed/`（`.gitignore` 掉，可随时 `rm -rf`）：

```
.cache/feed/catalog-FC.json.gz      ← gen-catalog.py 采
.cache/feed/catalog-SFC.json.gz
.cache/feed/catalog-MD.json.gz
.cache/feed/arcade-files.json
.cache/feed/dat-{fc,sfc,md}.dat
.cache/feed/mame_cn.lst
.cache/feed/*.csv
```

运行时的唯一产物：`assets/gamebox-feed.json.gz`（进 git、进 APK）。

## 理由

`build/` 的语义是「一次编译的产物，随便删」。缓存放那儿，改一行代码重编一次
就要重新下载几 MB 原料，或者更糟 —— 在没网的时候生成器直接失败。

## 后果

* `rm -rf build` 不再伤到缓存；`rm -rf .cache` 明确表示「原料重新拉一遍」。
* `gen-catalog.py` 的默认 `--out` 也从 `assets/catalog` 改成 `.cache/feed`，
  它现在**只产出中间物**，不再碰 `assets/`。

## 注（2026-12）

采集与生成脚本已全部从主仓移除：它们是高度绑定当时数据源的一次性 ETL，
产物定版后保留在 `GameboxTV/gamebox-feed`（历史可回溯）。本 ADR 记录的
「中间物放 `.cache/`、不进 git 也不进 APK」这条约束仍然有效 ——
今天 `jni/build-tls.sh` 解压的 mbedTLS 源码包同样落在 `.cache/`。
