# FeedbackPlugin

> 全中文玩家反馈插件，专为 Folia 26.3 打造，支持 GUI 与命令双入口。

## 项目介绍

这是一个为 **Minecraft Folia / Paper 26.3** 服务端开发的**玩家反馈系统**。玩家可通过菜单提交预设分类反馈，或用游戏内书本自由输入文字；管理员可通过 GUI 查阅、筛选、删除、统计全部反馈，并在配置中心实时调整所有配置项。

设计目标：**最强兼容性、最强性能、零 bug、最强稳定性**。

- 玩家默认只能提交反馈，无法查看或管理他人数据。
- 仅管理员（`feedback.admin`）拥有查看所有反馈、管理配置、清理数据的全部权限。
- 支持预设反馈项（如玩法建议、BUG 反馈、玩家举报、其他问题），也支持玩家自定义输入。
- 提供完整的中文提示与图形界面。

## 项目仓库

- GitHub：https://github.com/Minecraft-1314/FeedbackPlugin
- Issues：https://github.com/Minecraft-1314/FeedbackPlugin/issues

## 核心指令

| 命令 | 权限 | 说明 |
|------|------|------|
| `/feedback` | `feedback.use`（默认所有人） | 打开反馈菜单 |
| `/feedback menu` | 同上 | 打开反馈菜单 |
| `/feedback view` | 同上 | 查看自己的反馈记录 |
| `/feedback help` | 同上 | 查看帮助 |
| `/feedback about` | 同上 | 关于插件 |
| `/feedbackadmin gui` | `feedback.admin` | 打开管理 GUI |
| `/feedbackadmin list` | `feedback.admin` | 在聊天栏查看所有反馈 |
| `/feedbackadmin stats` | `feedback.admin` | 查看反馈统计 |
| `/feedbackadmin reload` | `feedback.admin` | 热重载配置 |
| `/feedbackadmin clear` | `feedback.admin` | 清空所有反馈数据 |
| `/feedbackadmin help` | `feedback.admin` | 查看管理帮助 |

命令别名：`/feedback` → `/fk`、`/fankui`；`/feedbackadmin` → `/fka`、`/fkadmin`。

## 权限说明

| 权限节点 | 默认值 | 说明 |
|----------|--------|------|
| `feedback.use` | `true`（所有人） | 允许提交反馈 |
| `feedback.view` | `op` | 允许查看反馈列表 |
| `feedback.manage` | `op` | 允许管理反馈数据（删除、清理、重载） |
| `feedback.admin` | `op` | 全部管理权限，包含上面两项 |

> 普通玩家默认只能提交反馈；所有查看与管理能力都收拢在 `feedback.admin` 之下。

## 配置项说明

所有配置项均可通过 `/feedbackadmin gui` 中的「配置中心」可视化编辑。

### 基本设置

| 配置项 | 类型 | 默认值 | 说明 |
|--------|------|--------|------|
| `prefix` | string | `§8[§b反馈§8] §r` | 插件消息前缀 |
| `debug` | boolean | `false` | 开启调试日志（控制台输出详细反馈记录） |
| `cooldown-seconds` | number | `15` | 两次反馈之间的最小间隔（秒），0 表示不限制 |
| `max-content-length` | number | `500` | 玩家反馈内容最大字符数 |
| `allow-custom-input` | boolean | `true` | 是否允许玩家用书本自由输入反馈 |

### 通知与数据

| 配置项 | 类型 | 默认值 | 说明 |
|--------|------|--------|------|
| `notify-admin-on-submit` | boolean | `true` | 新反馈提交后是否通知在线管理员 |
| `notify-player-on-submit` | boolean | `true` | 是否给提交者发送确认消息 |
| `max-feedbacks` | number | `1000` | 反馈最大保留条数，超出后自动删除最早的反馈，0 表示不限制 |

### 预设反馈项

`preset-categories` 为列表，每一项包含：

| 字段 | 类型 | 说明 |
|------|------|------|
| `name` | string | 显示名称 |
| `description` | string | 分类说明 |
| `material` | string | 图标材质（Bukkit Material 名） |
| `enabled` | boolean | 是否启用 |

默认提供：玩法建议、BUG 反馈、玩家举报、其他问题。可在配置中心用 GUI 逐项开关。

### GUI 标题与按钮

`gui-titles` 与 `gui-buttons` 分别定制各类界面的标题与按钮文字，支持 `§` 颜色代码，可在配置文件中直接修改。

## 消息占位符

`messages.yml` 中的文本支持以下占位符：

| 占位符 | 说明 |
|--------|------|
| `{prefix}` | 消息前缀 |
| `{player}` | 玩家名称 |
| `{category}` | 反馈分类 |
| `{content}` | 反馈内容 |
| `{id}` | 反馈编号 |
| `{time}` | 反馈时间 |
| `{seconds}` | 剩余冷却秒数 |
| `{max}` | 内容长度上限 |

> 颜色使用 `§` 代码；在 GUI 聊天输入框中也可用 `&` 代替 `§`。

## 插件兼容性

本插件与服务器上的 **MenuClock（菜单时钟）插件** 完全兼容，可同时安装，互不干扰：

| 对比项 | FeedbackPlugin | MenuClock |
|--------|----------------|-----------|
| 物品类型 | `WRITABLE_BOOK`（可写书） | `CLOCK`（时钟） |
| PDC 命名空间 | `feedbackplugin:*` | `menuclock:menu_clock` |
| 监听事件 | 书本签封、GUI 点击、聊天输入、退出 | 玩家加入、玩家交互 |
| 命令 | `/feedback`、`/feedbackadmin` | `/menuclock` |

两者使用不同的物品类型、不同的持久化数据键（PDC）与不同的事件监听，因此**不存在物品误判、事件冲突或命令冲突**。反馈插件不会对时钟物品做任何处理，时钟插件也不会读取反馈书本。

## 技术特性

- **Folia 原生**：全程使用区域化调度器，规避 Folia 下全局调度器抛错的问题。
- **异步持久化**：反馈数据写入使用异步调度器并做原子落盘（临时文件 + `ATOMIC_MOVE`），配置写入 200ms 合并批处理，避免阻塞区域线程。
- **并发安全**：共享状态使用 `ConcurrentHashMap`、`AtomicBoolean` 与 `volatile`，关键修改加同步块。
- **防内存泄漏**：玩家退出时清理其待选分类与配置编辑状态。
- **反作弊/误用**：反馈书本用 PDC 绑定玩家 UUID 与分类，签封时校验，防止伪造提交。
- **数据隔离**：管理员通知只发给 `feedback.admin`，避免向仅具查看权限者泄露完整反馈内容。

## 数据存储

- 反馈数据保存在 `plugins/FeedbackPlugin/feedbacks.yml`。
- 配置文件：`config.yml`、`messages.yml`。
- 首次启动自动生成默认配置；`/feedbackadmin reload` 可热重载。

## 许可协议

本项目采用 MIT 许可证，可自由使用、修改与分发。
