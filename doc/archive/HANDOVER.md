# HANDOVER.md —— 用 DeepSeek Harness 的经验，优化一个 AI 陪伴 App

> 这份文档写给**要接手陪伴Ta（`ai-companion`）的人**。
> 它不是功能说明书（那是 `README.md`），也不是施工规则（那是 `AGENTS.md`）。
> 它回答两个问题：
> **1. 这个项目现在是什么状态、坑在哪；2. 用 DSH（DeepSeek Harness）那套做法，接下来该怎么改进。**
>
> 依据：DSH v0.2.3-alpha.3 源码文档（`G:\deepseek-harness-dsh-v0.2.3-alpha.3.zip`）+ 本项目实测（2026-12-05）。

---

## 0. 三十秒版本

陪伴Ta 是一个 Kotlin + XML 的 Android AI 伴侣 App，**90 个 Kotlin 文件 / 15,867 行**，11 张 Room 表（schema 6），**224 个单测**。一天之内发了 16 个版本（v1.0.0 → v1.2.1）。

做对了的：领域逻辑抽成纯 Kotlin 内核（`core/group`、`core/relation`），单测覆盖到 224 个，踩过的坑都写进了 `AGENTS.md`。

做得不够的，也正是这份文档的重点：

| 问题 | 证据 |
|:---|:---|
| **费用不可见** | 一天 ¥101，其中 ¥75 是用户不知道的一小时自动化调用；凌晨 4 点还有 34 次调用无人能解释 |
| **文档与实测脱节** | `AGENTS.md` 写「约 9600 行 / 71 个 Kotlin 文件 / 219 个用例」，实测是 15,867 / 90 / 224 |
| **没有决策记录** | 为什么关系档案放进 `personalityJson` 而不是建表？只有注释里一句话，半年后没人知道该不该翻案 |
| **验证靠人工** | 界面问题只能靠真机截图 + `uiautomator dump` 肉眼比对 |

DSH 恰好有一套成熟的解法。下面按「先看它怎么做 → 再转录到本项目」组织。

---

## 1. 项目现状（实测，非估算）

### 1.1 规模

| 指标 | 实测值 |
|:---|:---|
| Kotlin 文件 / 行数 | **90 / 15,867**（非空行 14,290） |
| 布局文件 | 31 |
| 测试文件 / 用例 | **22 / 224** |
| Room schema | **6**（11 张表，5 条 Migration，链式 1→6 无断档） |
| 版本 | v1.2.1 / versionCode 19 |
| 提交 | 21 条，全部在 2026-12-03 一天内 |
| 发行版 | **16 个 tag**（远端齐全；本地只 fetch 到 v1.0.0、v1.0.1——`git fetch --tags` 即可补齐） |

### 1.2 三个正确的架构决策（别推翻）

**① 领域内核与 Android 无关。**
`core/group/GroupOrchestrator.kt`、`core/relation/*`、`core/group/GroupBudget.kt` 都是纯 Kotlin，能在 JVM 里跑单测。224 个用例里绝大多数靠这一点才写得出来。

**② 单一 prompt 组装入口。**
`core/prompt/PromptAssembler.kt` 的 `buildMessages()` 是唯一入口，`ChatViewModel` 和 `ProactiveWorker` 都走它。群聊另起 `GroupPromptAssembler` 但内部复用同一套稳定/可变区拆分。
→ **这条必须守住**。一旦有第二个地方拼 prompt，缓存前缀优化立刻失效。

**③ 关系档案寄存在 `personalityJson` 里。**
不建表、不迁移，好处是分享/备份/编辑器复用同一条路径。代价是弱类型——全靠 `RelationCodec.read/write` 保底，**绕过它直接改 JSON 会丢字段**。

### 1.3 关键文件地图

| 关注点 | 文件 |
|:---|:---|
| 单聊 prompt 唯一入口 | `core/prompt/PromptAssembler.kt` |
| 群聊编排内核 | `core/group/GroupOrchestrator.kt`（452 行） |
| 群聊 prompt | `core/group/GroupPromptAssembler.kt` |
| 群聊花钱预估 | `core/group/GroupBudget.kt` |
| 关系系统 | `core/relation/` 四文件 |
| 数据层 | `core/data/db/`（Entities / Daos / AppDatabase） |
| 后台调用 | `platform/ProactiveWorker.kt`、`platform/GroupProactiveWorker.kt` |

---

## 2. 已修复与未解决

### 2.1 已解决的真实问题

| 问题 | 根因 | 修法 |
|:---|:---|:---|
| 手机上一聊就「SSE 解析失败」 | 任意一个 data 行解析失败就抛异常，整条流中断 | 坏分片跳过，只有「一片都没成功」才报错 |
| 点关系类型把好感度重置成预设值 | 老角色档案是 `legacyStageFrom()` **推导**出来的，写回时把推导值当真值存了 | 重读库里的真实档案，只 `copy(kind = ...)` |
| 从聊天页进记忆/画像退不回聊天 | 三个原因叠加：`CLEAR_TOP` 销毁了聊天页 + `navigate()` 会压栈 + 来源标记在 `removeExtra` 之后才读 | `REORDER_TO_FRONT` + `isOpenedFromOutside`（先读再删） |
| 缓存前缀每轮被打穿 | 好感度排在 system prompt 第 2 段，AI 一改分后面全失效 | 会变的挪到最后：未命中 3,798 → 1,327 次（↓65%） |

### 2.2 未解决的问题（按严重度排序）

**🔴 严重：花钱不可见**

实测一天 ¥101.36，其中 21:00 一小时的自动化验收调用 ¥75（占 74%），凌晨 04:00 还有 34 次调用、每次 50 万 tokens，**至今没有解释清楚**。用户是导出 CSV 才发现的总账。

已做的补丁只是零碎的：群聊发送前弹一次预算提示，用 SharedPreferences 记「不再提示」。

**🔴 严重：群聊内容质量**

机制层达标（一轮走满 9 条、三人严格轮流、会互相拆台），但**内容层不行**：三个人会围着「算不算出门」抠三轮。这不是排版问题，是立场卡太软 + 缺「开新话头」指令。

**🟡 中等：`AGENTS.md` 数字过时**

已实测出三处（见 §0 表格）。这类文档腐化会直接误导接手的人。

**🟡 中等：没有决策记录**

`AGENTS.md` 里的「踩过的坑」记录了**现象和修法**，但没记录**为什么当时选这条路、放弃的了什么、什么条件下才准翻案**。第 2.1 节第三条（返回问题）我改了三次才对，前两次的错判没有独立的记录可追溯。

---

## 3. DSH 的文档体系（值得借的部分）

DSH 有 4,380 份文档，覆盖上万文件的 monorepo。它的核心不是「文档多」，而是 **`docs/AGENTS.md` 里那张 tier 表：每个事实只有一个家**。

### 3.1 层级表（精简版）

| 层 | 职责 | **明确不属于它** |
|:---|:---|:---|
| 根 `AGENTS.md` | 每次会话都要进上下文的常设规则，1–3 行 + 链接 | 故事、示例、流程、任何可从链接处复述的内容 |
| `architecture.md` | 改动前必读的地图 | 类型定义、单模块细节、决策理由 |
| `subsystems/` | 每模块一页：类型与语义 | 行为叙述 |
| **决策笔记（Agent Note）** | 为什么这么定、放弃了什么、怎么验证 | 迁移计划、验收清单、规格腔 |
| `defensive-patterns/` | 评审必须执行的规则 + 它防的缺陷 | 类型定义、决策理由 |
| `cookbook/` | 分步 how-to，带编号验证 | 设计理由 |
| `postmortem/` | **唯一允许故事体的层**：时间线、根因、护栏 | — |

那张表的最后一列——**「什么不属于它」——才是分层真正生效的原因**。

### 3.2 决策笔记：DSH 的 ADR

文件放在 `.agents/notes/{proposed,implemented,rejected,archived}/`，命名 `YYYY-MM-DD-动作短语.md`。

骨架是**强制的**，`implemented/` 状态只有四节：

```markdown
# Agent Note: <标题>

Status: implemented — <一句话结论>

## Problem
## Decision        ← 用现在时描述已上线的事实
## Alternatives considered   ← 强制！不可省
## Consequences
```

DSH 对 `Alternatives` 的解释值得抄下来：

> A decision recorded without what it beat invites re-litigation — the failure Agent Notes exist to prevent.
> （不记录「打败了谁」的决策，会招来反复重开争论——这正是决策记录要防的失败。）

`rejected/` 目录同样保留，里面是 16 篇「看起来该做但被否决」的记录，每条都要写出证据。原话：

> A future proposal for any item must beat its recorded reason, not just re-cite the policy.
> （将来想翻案，必须打败当初记录的理由，光是重申「我们有过这个政策」不算。）

### 3.3 「不要做的事」的写法

DSH **没有**集中的 Don't 清单，反面约束分散在四处，但每条都带**判定条件**。摘一个真实的：

> 规则：新增 `resolve` hook 一律拒绝。
> **判定条件**：这次改动是否新增了 `resolve` hook，包括包在已有 hook 外面、重写同一批 specifier 的包装？
> **边界**：真有需要的，两个前提必须同时满足……作者自认「这次特殊」不算确认。

组合另一个模式 `## Reintroduction conditions`——把「删了 X」改写成「**什么条件下才准加回来**」。

---

## 4. 转录到本项目：五步

DSH 那套体系是「用机器门禁替代人的记忆」，代价是脚本和目录的真实维护成本。小项目**抄思想，砍规模**。

### 4.1 第一步：修掉文档腐化（半天）

在 `AGENTS.md` 里改三处：

| 行 | 现在写的 | 改成 |
|:---|:---|:---|
| §1 体量 | 约 9600 行 / 71 个 .kt / 29 个布局 | **15,867 行 / 90 个 .kt / 31 个布局** |
| §10 测试 | 20 个文件 219 个用例 | **22 个文件 224 个用例** |
| §14/头部 | 已发布 v1.0.0 ~ v1.2.1 | 保持（远端 16 个 tag 齐全），但补一句「本地需 `git fetch --tags`」 |

顺手做：把「踩过的坑」里**已经不会被重犯的条目**（比如 `textIsSelectable` 那种改一次就完的）压缩成一行，腾出的篇幅留给下面要加的决策记录。

### 4.2 第二步：引入决策记录（核心动作）

**目录**：`docs/decisions/`（平铺，不分生命周期子目录——小项目不需要 DSH 那 6×6 的盒子）。

**骨架**（照抄 DSH 四节，中文）：

```markdown
# 决策：<标题>

Status: implemented — <一句话结论>

## 问题
## 决定              ← 现在时，描述已上线的事实
## 放弃的方案        ← 强制，不可省
## 后果              ← 含「什么条件下才准翻案」
```

**触发条件**（写进 `AGENTS.md`，避免滥写）：

- 要写：代码和注释解释不了的持久理由；推翻过至少一次的方向；影响花钱/安全/数据格式的选择。
- 不写：UI 微调、机械重构、改个变量名。

**首批应该补的五篇**（都是今天真实纠结过、但只留下结论没留下理由的）：

| 文件名 | Problem | 放弃的方案 |
|:---|:---|:---|
| `2026-12-03-relation-in-personality-json.md` | 关系档案（类型+好感度+扮演资料）往哪存 | 建独立表（要写 Migration，且分享/备份要另开一条路径） |
| `2026-12-03-prompt-cache-prefix-order.md` | system prompt 段序怎么排 | 按「重要性」排（读起来更顺，但好感度每轮变，会打穿缓存） |
| `2026-12-03-group-affinity-is-readonly.md` | 群聊要不要推进关系 | 让群聊也改好感度（3 个成员 × 每轮都改，分数会乱跳） |
| `2026-12-03-history-window-40-and-30.md` | 单聊历史/记忆要不要限流 | 全量塞（聊 200 轮后每句都在为早期对话付费） |
| `2026-12-03-reorder-to-front-not-clear-top.md` | 从聊天页跳主页用哪个 flag | `CLEAR_TOP`（语义就是销毁上层，但会把聊天页干掉，用户退不回去） |

**为什么这五篇值得写**：每一篇的「放弃的方案」都曾经被当成合理选择，甚至被实现过、又推翻过。不写下来，下一个人会重新走一遍。

### 4.3 第三步：给「不要做的事」配判定条件

`AGENTS.md` §11.13 已经有群聊的反面清单，但多数只是祈使句。挑最容易翻车的 5 条加判定条件：

| 现有规则 | 补上的判定条件 |
|:---|:---|
| ❌ 不要给机器人做 `@名字` 的文本解析 | **判定**：这次改动是否在任何地方对模型输出的正文做 `@xxx` 的正则替换？<br>**边界**：只有「渲染历史消息时高亮 @」可以例外，因为那是在显示层，不改变落库内容 |
| ❌ 不要开多个并发流式气泡 | **判定**：`GroupEvent.Delta` 的处理里，是否会同时有两个 `streamingId` 非 0？ |
| ❌ 不要让群聊推进关系阶段 | **判定**：群聊链路是否调用了 `RelationRules.apply()`？ |
| ❌ 不要在群聊里复用 `ChatViewModel.send()` | **判定**：新增的群聊代码是否 import 了 `ChatViewModel`？ |
| ❌ 不要把 `maxRounds` 默认值设成 50 | **判定**：`conversations.maxRounds` 的建表默认值和群设置页的初始值是否 ≤ 12？ |

格式照 DSH：**规则一句 + 判定条件一句 + 边界一句**。别写四件套里的「谁来批准例外」——单人项目不需要审批人。

### 4.4 第四步：把花钱变成一等公民

这是本项目**最该补的一块**，DSH 没有直接对应（它不用 token 计费模型），但它的 `defensive-patterns` 思路可以直接搬。

**要做的三件事**：

**① 所有模型调用经过一个统一出口**

现在请求路径分散：`ProactiveWorker.kt:95` 直接 `new` 了 `OpenAiCompatibleClient`，单聊/群聊则经 `AiServiceResolver` 解析端点。多条路径意味着**没有任何一处能保证「先检查额度再发请求」**。改成一个 `ModelCallGateway`：

```
每次调用前：检查（每日预算 / 是否免打扰 / 是否用户主动触发）
每次调用后：记账（服务商、模型、上/下文 tokens、是否后台触发）
```

**② 每日预算硬拦截**

`GroupBudget.Usage` 已经有累计逻辑，但它只管单群、只管群聊。扩展成全局：

- 默认每日上限（按 DSH 的「护栏而非目标」思路设一个偏保守的值）
- 超过就**直接拒绝调用**并告诉用户，而不是静默省钱
- 后台 Worker 走单独的更小额度，耗尽即停

**③ 后台调用默认关闭**

`MainActivity.kt` 现在是 `ProactiveWorker.schedule(this, enabled = true)`——**硬编码开启**。这就是 04:00 那 34 次调用（每次 50 万 tokens）最可能的来源。做法：

- 两个 Worker 默认 **关**，开关文案明确写「会在后台消耗额度」
- 开关打开时显示预估：「按当前设置，每天最多约 N 次调用、约 ¥X」
- 每次后台调用写一条本地日志，用户能在设置页看到「昨天后台调用了 12 次，¥0.15」

**判定条件**（写进反面清单）：**新增任何会在用户没有点击的情况下发起的模型调用，必须同时提供额度上限和可见的开关。**

### 4.5 第五步：把可脚本化的规则变成事实

DSH 的 `core-guidelines` G.3 说：「加一条规则的同时加一道门禁」，且用**只减不增的基线**——新违规立刻失败，存量进基线，基线只能删不能加。

本项目的等价做法（不需要引入重工具，一个 Kotlin 脚本或 Gradle task 就够）：

| 规则 | 检查方式 | 为什么值得 |
|:---|:---|:---|
| prompt 组装只有一处 | grep 检出 `"system"` 字面量出现次数 == 1（实测当前就是 1） | 防止出现第二条拼 prompt 的路，直接毁掉缓存优化 |
| 模型调用必须走 Gateway | grep 检出 `OpenAiCompatibleClient(` 直接实例化的位置 == 白名单 | 同上，防绕过记账 |
| Room 改表必须配 Migration | 比对 `AppDatabase.version` 与 Migration 数量 | 现在靠人记，漏写就是线上崩溃 |
| 中文文案不进 Kotlin 字面量 | 扫 `"[\u4e00-\u9fa5]"`（UI 层除外） | 现在大量硬编码中文，将来要做多语言会是大工程 |

**先只加这一条**：prompt 组装唯一性。它是今天所有省钱优化（↓65% 未命中）的前提，最值得守住。

### 4.7 三件「成本可见」的具体实现点

§4.4 讲的是方向，这里给可落地的位置。**这三条对应一个已经发生过的现实场景**：用户改用「一次只充 ¥5」来手动控制花费——本质上是用人工手段补这个产品本该自己做的成本控制。产品自己不知道余额，用户就得自己盯着。

**A. 后台调用默认关闭**

现状（已核实）：`MainActivity.kt:49` 是 `ProactiveWorker.schedule(this, enabled = true)`——**硬编码 true**，跟设置页开关无关。这是凌晨 04:00 那 34 次调用最可能的来源。

改法：

| 位置 | 改动 |
|:---|:---|
| `platform/ProactiveWorker.kt` | 已有内部判断 `settings.getBool("proactive_enabled", false)`，说明 Worker 自己是尊重开关的；问题只在调度层 |
| `MainActivity.kt:49` | `schedule(this, enabled = true)` → `ProactiveWorker.syncFromSettings(this)`（新增的无参版本，读 SharedPreferences） |
| 设置页 | 开关文案补一句「打开后会每 15 分钟检查一次，可能产生模型调用费用」 |

**判定条件**：新增任何在用户未点击时发起的模型调用，必须同时提供（a）额度上限（b）可见且默认关闭的开关。两者缺一，评审不过。

**B. 余额耗尽要优雅降级，不能静默失败**

现状（已核实）：`core/ai/AiException.kt` 的 `classifyHttpError()` 没有识别 **402**，会落到 `in 400..499 -> BadRequest`，于是余额耗尽时用户看到的是「请求错误(402)：{原始 JSON}」——**看不出是没钱了**。

改法：

```kotlin
// AiException.kt
/** 402：余额不足 / 额度耗尽，不应重试。 */
class InsufficientBalance(message: String) : AiException(message)

// classifyHttpError
402 -> AiException.InsufficientBalance("额度用完了：请到服务商控制台充值后继续")
```

再看两处展示层：

- `ChatViewModel.kt` L229-233：catch 到 `AiException` 后只写 `GenerationState(error = e.message)`。要加一个分支——`InsufficientBalance` 时设一个 `budgetExhausted` 标记，让 UI 显示「去充值」按钮而不是「重试」。
- `GroupChatViewModel`：群聊一轮最多 5 次调用，余额不足时会**连续失败 5 次**。要在一轮开始前判断，或者第一次 `InsufficientBalance` 就整轮收线（`StopReason` 加一个 `INSUFFICIENT_BALANCE`）。

**判定条件**：余额不足时的界面文案必须包含「充值」字样，且不得显示「重试」按钮（重试一百次也是 402）。

**C. 余额预警**

在没有查询余额 API 的前提下，能做的是**基于本地记账的估算**：

- 每轮调用后累计 tokens（`OpenAiCompatibleClient` 已经有 usage 数据可用）
- 换算成人民币，存进 `app_settings`
- 用户可以在设置页填入「本次充值金额」，App 显示「已用约 ¥3.2 / ¥5」
- 用到 80% 时在聊天页顶部显示一条黄色提示条

这不是精确余额（服务商侧的赠送额度、缓存折扣都会影响），但能解决「无声无息花光」这个真问题。

**判定条件**：任何展示给用户的花费数字，必须同时标注「估算」二字——不能让用户以为是账单。

### 4.6 不建议照搬的（写明，免得后人误抄）

| DSH 做法 | 为什么不适合 |
|:---|:---|
| 中英双语文档三元组 + 对齐 gate | 不出海就没收益，每个改动变三倍工作量 |
| 四状态目录 + 归档冻结 + 哈希清单 | 为几百条、多人、需审计准备的。小项目平铺 `docs/decisions/` + `Status:` 一行就够 |
| 字数预算 + `verify-doc-budgets` | 20 个文档靠 review 足够 |
| `subsystems/` 74 页、`upgrade-guide/` 231 篇 | 页数绑模块数，小项目会变成一堆空壳。收敛到 4–6 页 |
| `core-guidelines` 稳定编号（G.1、G.2…） | 收益来自规则多且常被援引；十来条直接列在 `AGENTS.md` 更快 |
| PR 栈、`gh stack merge`、label taxonomy | 团队流程，单人跳过 |

---

## 5. 建议的执行顺序

| 顺序 | 事项 | 工作量 | 为什么排这个位置 |
|:--:|:---|:---|:---|
| 1 | 修 `AGENTS.md` 三处过时数字 | 10 分钟 | 代价最低，且这是接手人第一眼看到的东西 |
| 2 | **后台默认关 + 402 优雅降级**（§4.7 A、B） | 2 小时 | 改动小、风险低，且直接止住最大的漏钱口 |
| 3 | 引入 `docs/decisions/`，补齐首批 5 篇 | 半天 | 今天的纠结还在记忆里，趁热写；越晚写越写不出来 |
| 4 | 给 §11.13 反面清单补判定条件 | 1 小时 | 防翻车，且格式改一次就长期受益 |
| 5 | 余额预警（本地记账估算，§4.7 C） | 半天 | 解决「无声无息花光」，但依赖前两项先到位 |
| 6 | `ModelCallGateway` 统一出口 | 1 天 | 结构性改动，前面几项做完后再做才安全 |
| 7 | prompt 唯一性的门禁脚本 | 2 小时 | 守住已到手的 65% 优化 |
| 8 | 群聊内容质量（立场卡具体化 + 允许开新话头） | 半天 + 真实跑测 | 内容问题需要反复试，放最后 |

**第 1、2 项做完之前，不要加任何新功能。**

理由：用户当前的应对方式是「一次只充 ¥5」，这是人工版的预算上限。在他自己找到这个办法之前，后台硬编码开启的 Worker 和看不出原因的 402 已经吃掉了一部分体验。先把这两处补上，成本会立刻变得可控，后面所有优化才有意义。

---

## 6. 交接清单

接手时请先确认：

- [ ] `cd D:\Desktop\Workspace\ai-companion && git fetch --tags`，确认 16 个 tag 齐全
- [ ] `export JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"` 和 `GRADLE_USER_HOME="C:\gradle-8.10.2\bin"`（本机 `JAVA_HOME` 与 `GRADLE_USER_HOME` 都是坏设置，详见 `AGENTS.md` §7）
- [ ] `./gradlew :app:testDebugUnitTest --tests "com.rabbitc.aicompanion.*"` 跑一遍，确认 **224 个用例通过**
- [ ] 真机（或模拟器）装一次 `app-debug.apk`，确认「从聊天页进记忆 → 返回」能回到聊天（这是修复过三次的问题，值得回归）
- [ ] 读 `AGENTS.md` §4 和 §11.13，那是口径与反面清单

## 7. 一句话

这个项目最大的价值不是它做成了什么，而是**它把「一个 AI 伴侣产品到底会不会因为按 token 计费而崩溃」这个假设真实地跑了一遍**。

结论是：会。一天 ¥101，其中 74% 花在用户不知情的地方。

DSH 那套工程实践真正的用处，不是让文档更漂亮，而是**让「不该花的钱」在发生之前就被拦住**。
