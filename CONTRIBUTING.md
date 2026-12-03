# 参与开发

这个项目面向 Android 4.4 电视盒子（`minSdk 19`、`armeabi-v7a`），
构建不依赖 Gradle —— 工具链全在 `mise.toml` / `mise.lock` 里。

## 环境

```bash
mise install        # JDK 27、Android SDK 23.0、zig、PMD
mise run build      # -> gamebox.apk
mise run check      # javac -Xlint -Werror + PMD
```

装到设备：把序列号写进被 gitignore 的 `mise.local.toml`，然后 `mise run install`。

```toml
[env]
DEV = "10.0.0.210:5555"
```

## 代码风格

**排版交给格式化器。** 用的是
[Google Java Style](https://google.github.io/styleguide/javaguide.html) 的 AOSP 变体
（4 空格缩进、100 列、import 分组排序、大括号 always）：

```bash
mise run format     # 重排 src/ 下所有 .java
```

`mise run check` 会用 `--dry-run` 比对，改完不格式化就直接失败。别在 PR 里手工争论排版。

其他约定（formatter 管不到的部分）：

1. **不写通配 import**（`import android.view.*`）。
2. **注释写「为什么」，不写「是什么」**：`// 系统 OpenSSL 没有 GCM，握手会 double-free`
   比 `// 调用 SSL_connect` 有用。注释用中文，与既有代码一致。
3. **不留死代码**：`mise run check` 用 PMD 查未使用的字段/方法/变量/import。
4. 第三方二进制（`jniLibs/*.so`、`assets/bios/*.zip`）已在仓库里，不要重新上传。

## 文案与日志

界面上的字和给开发者看的信息分开写，别混：

| 内容 | 语言 | 放哪 |
|---|---|---|
| 界面文案 | 跟随设备语言 | `res/values/strings.xml`（英文默认）+ `values-zh-rCN`，代码里 `getString(R.string.…)` |
| 日志（`Log.*`） | 固定英文 | 直接写，不进资源；允许带技术细节 |
| 异常消息 | 固定英文短语 | 只给日志用，**不要拼进界面提示** |

三条具体要求：

1. 界面提示不接 `e.getMessage()`。捕获异常后，用资源里的一句话告诉用户，细节写日志：

   ```java
   catch (Exception e) {
       Log.w(TAG, "download failed: " + e);        // 开发者
       status(getString(R.string.download_fail));  // 用户
   }
   ```

2. 需要区分失败原因时，别让用户读异常串：抛带分类的异常（`Fail.Kind.NETWORK` / `NOT_FOUND`…），
   界面按分类取对应文案。

3. 带参数的文案用位置索引（`%1$d` / `%1$s`），不要用 `+` 拼 —— 拼了译文就没法调整语序。

## 提交

信息格式与历史一致：`<type>: <中文摘要>`

| type | 用途 |
|---|---|
| `feed` | 内容源、目录、分片 |
| `flash` | Flash 运行时与插件 |
| `net` | TLS / HTTP / 下载 |
| `input` | 手柄、键位、遥控器 |
| `ui` | 界面与交互 |
| `build` | 构建脚本、工具链 |
| `docs` | 文档 |
| `refactor` | 不改行为 |

正文写清「为什么改」，一行一个要点。一个提交只做一件事。

## 文案与日志

界面上的字和给开发者看的信息分开写，别混：

| 内容 | 语言 | 放哪 |
|---|---|---|
| 界面文案 | 跟随设备语言 | `res/values/strings.xml`（英文默认）+ `values-zh-rCN`，代码里 `getString(R.string.…)` |
| 日志（`Log.*`） | 固定英文 | 直接写，不进资源；允许带技术细节 |
| 异常消息 | 固定英文短语 | 只给日志用，**不要拼进界面提示** |

三条具体要求：

1. 界面提示不接 `e.getMessage()`。捕获异常后，用资源里的一句话告诉用户，细节写日志：

   ```java
   catch (Exception e) {
       Log.w(TAG, "download failed: " + e);        // 开发者
       status(getString(R.string.download_fail));  // 用户
   }
   ```

2. 需要区分失败原因时，别让用户读异常串：抛带分类的异常（`Fail.Kind.NETWORK` / `NOT_FOUND`…），
   界面按分类取对应文案。

3. 带参数的文案用位置索引（`%1$d` / `%1$s`），不要用 `+` 拼 —— 拼了译文就没法调整语序。

## 提交 PR 之前

- [ ] `mise run format` 跑过（或 `mise run check` 通过）
- [ ] `mise run build` 能出包
- [ ] 涉及界面/输入/播放的改动，在真机（Android 4.4）上过一遍
- [ ] 没有带入 `build/`、`.cache/`、`.apk`、keystore

---

English summary: `mise install && mise run check && mise run build`. Keep 4-space indentation,
always use braces, no wildcard imports, Chinese comments explaining *why*, and no dead code
(`mise run check` enforces it).
