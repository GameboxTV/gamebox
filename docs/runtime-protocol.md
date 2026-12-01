# Game Box ↔ 运行时 协议 v1

适用对象：**宿主 App**（`org.local.gamebox`）与**外部运行时**（`com.gamebox.runtime.flash`）。
宿主不加载任何运行时内核；运行时不懂任何游戏知识。两者只通过本协议通信。

设计原则：**字段只增不改、未知字段忽略、一次启动 = 一个会话**。

---

## 0. 命名与类型约定

| 约定 | 值 |
|---|---|
| extra 前缀 | `gb.`（避免与浏览器/系统自带的 extra 撞） |
| 协议版本 | `gb.schema`，整数，当前 `1` |
| 游戏源 | **Intent 的 data**（`file://…/xxx.swf`），不重复放进 extra |
| 键位 | `int[]`，**三元组** `[player, src, dst, …]`，元素都是 **Android keycode**（`src`=我们的设备键，`dst`=游戏认的键盘键） |
| 键码 | 一律 Android keycode 数字（`KeyEvent.KEYCODE_*`），不写名字 |
| 颜色 | `#RRGGBB` |
| 时间 | 毫秒，`long` |

---

## 1. 启动（宿主 → 运行时）

`startActivity`，显式 component（`com.gamebox.runtime.flash.App`），action `Intent.ACTION_VIEW` + SWF `Uri`。

| 字段 | 类型 | 必填 | 语义 |
|---|---|---|---|
| `gb.schema` | int | ✅ | 协议版本 |
| `gb.session` | String | ✅ | 本次会话 id（宿主生成，用于把结果/事件对回请求） |
| `gb.gameid` | String | ✅ | `<平台>/<romBase>`，如 `FLASH/goldminer` |
| *(data)* | Uri | ✅ | 要跑的 `.swf` 绝对路径 |
| `gb.keymap` | int[] | 可选 | **三元组** `[player, src, dst, …]`（player 0=1P/1=2P，src=手柄键，dst=游戏键）；缺省 = 全部透传 |
| `gb.theme` | String | 可选 | 主题 primary，光标等自绘元素用它 |

> 只传"这次要跑什么、怎么操作"。运行时的行为参数（帧率、缓存…）不进协议。

---

## 2. 结果（运行时 → 宿主）

退出时 `setResult(RESULT_OK, data)`，**一次会话只投一次**，投完再 `finish()`。

| 字段 | 类型 | 必填 | 语义 |
|---|---|---|---|
| `gb.schema` | int | ✅ | 协议版本 |
| `gb.session` | String | ✅ | 原样回传，宿主据此匹配请求 |
| `gb.outcome` | String | ✅ | `ok` / `error` |
| `gb.playedMs` | long | ✅ | 本局时长（`ok` 时给） |
| `gb.mode` | String | 可选 | 退出时的输入模式（鼠标模式是运行时常驻能力，SELECT 切换） |
| `gb.error` | String | 可选 | `outcome=error` 时的原因 |

> 没有 `exitReason`：`outcome` 已经把"正常结束 / 出错"分开了，进程被杀这种事件宿主本来就收不到。

---

## 3. 事件（运行时 → 宿主，会话进行中）

定向广播：action `org.local.gamebox.action.RUNTIME_EVENT`，`intent.setPackage("org.local.gamebox")`。

公共字段：`gb.schema`、`gb.session`、`gb.event`。每种**恰好一个** payload：

| `gb.event` | payload | 触发时机 |
|---|---|---|
| `mode` | `gb.mode` | 输入模式切换（按键 ⇄ 鼠标） |
| `pad` | `gb.pad` | 手柄热插拔状态变更（如 `1P 手柄已连接` / `2P 手柄已断开`） |
| `error` | `gb.error` | 播放器/插件起不来、SWF 打不开 |
| `ready` | — | 首帧已出（宿主据此收起"正在启动"） |

命令（宿主 → 运行时，`org.local.gamebox.action.RUNTIME_COMMAND`，`setPackage` 到运行时）：

| `gb.cmd` | payload | 说明 |
|---|---|---|
| `mode` | — | 切换输入模式 |
| `keymap` | `gb.keymap`（三元组） | 玩家刚在「学习键位」里改完，立即生效，不重开游戏 |
| `exit` | — | 退出：`finish` + 结束进程 |

一次事件一个 payload，不合并、不预留 —— 加新事件时再加一行。

---

## 5. 兼容规则

1. **不认识的 extra / result 字段 / `gb.event` 一律忽略**，不报错、不中断会话。
2. `gb.schema` 只增不改；宿主传 `2`、运行时只认 `1` 时，运行时忽略超出部分**继续跑**（不拒绝启动）。
3. `gb.session` 不匹配的结果/事件，宿主直接丢弃（防止上一局的迟到消息污染当前 UI）。
4. 运行时的版本判定用 `PackageManager`（`package` + `versionCode`），**不靠协议字段**；协议只描述"说什么"，不描述"是谁"。

---

## 6. 会话与进程

| 阶段 | 谁负责 | 动作 |
|---|---|---|
| 启动前 | 宿主 | 查 `plugins[]` / 已装版本；必要时下载 + 起安装框；生成 `gb.session` |
| 运行中 | 运行时 | 只跑这一个游戏；**不新开 tab**；切模式/学键位时发事件 |
| 退出 | 运行时 | `setResult(...)` → `finish()` → 结束进程 |
| 收尾 | 宿主 | `onActivityResult` 按 `gb.session` 匹配；落库 `playedMs` / 学到的键位 → 回到 IDLE |

宿主要保证**同一时刻只有一个会话**。运行时要保证**一次启动只服务一次 data**。

---

## 7. 与 feed、软件的分工

| 内容 | 归属 |
|---|---|
| 游戏身份、下载地址、`controls` 默认键位 | feed（ADR-0001 / ADR-0011） |
| 组件（运行时 APK）的 `package` / `version` / `urls` | feed 的 `plugins[]` |
| 玩家学出来的键位（`remap` 的右值）、`playedMs` | 宿主本地库（运行时不持久化） |
| 平台表、文案、主题 | 宿主软件 |
| 只跑游戏 + 光标 + 提示 | 运行时 |
