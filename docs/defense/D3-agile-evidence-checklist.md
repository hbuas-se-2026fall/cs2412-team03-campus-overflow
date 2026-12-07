# D3 · 敏捷过程证据清单

> 用途：答辩时应对「你们怎么跑 Scrum 的」「过程证据在哪」这类追问
> 编写时间：2026-12-07 ｜ 由 SM 刘浩然整理

---

## 一、结论

**四项核心证据中，三项齐备、一项有真实缺口。**

| 证据 | 状态 | 位置 |
|---|:---:|---|
| Product Backlog | ✅ 齐备 | `docs/02-需求/Product-Backlog.md`、`docs/product/story-map-backlog.md` |
| Sprint Backlog / 计划 | ✅ 齐备 | `docs/sprint-plan.md`、`docs/04-计划/Sprint1-Backlog.png` |
| 燃尽图 / 进度 | ✅ 齐备 | `docs/scrum/sprint-0.md` ~ `sprint-4.md`（每份含逐日 Issue 关闭统计） |
| 站会 / 会议纪要 | ⚠️ **不完整** | `docs/01-团队/会议纪要/` 仅 3 份 |

---

## 二、逐项说明

### 2.1 Product Backlog ✅

- `docs/02-需求/Product-Backlog.md`：PBI 条目与优先级。
- `docs/product/story-map-backlog.md`：用户故事地图，按「课程发现 → 提问 → 回答 → 声誉」的旅程切成纵向切片。
- GitHub Issues 是 Backlog 的**操作载体**，`docs/scrum/README.md` 载明起点是 **48 条 PBI**。

**答辩可指认**：任意一条开发出来的功能，都能在 Backlog 里找到对应 PBI，再追到 Issue 号和 PR 号。

### 2.2 Sprint 计划 ✅

- `docs/sprint-plan.md`：8 周 → 5 个 Sprint + 答辩的排期映射，含每个 Sprint 的主题与版本标签。
- `docs/04-计划/Sprint1-Backlog.png`：Sprint 1 的计划看板截图（真实文件，117 KB）。
- 各 `docs/scrum/sprint-N.md` 内含「计划」表格，逐条列出 `S4-A`…`S4-J` 这类任务及其主责人。

### 2.3 燃尽图 / 进度 ✅

`docs/scrum/README.md` 明确了三条**可验证的数据来源**：

1. **Issue 关闭时间**——燃尽图按 GitHub Issue 的 `closed_at` 逐日统计，起点 48 条 PBI。
2. **PR 合并记录**——「实际完成」里引用的 commit sha 都在 `develop` 上真实存在。
3. **会议纪要**——仅作补充。

这一点很关键：**燃尽图不是手画的，是从 Issue 真实关闭时间推出来的**，评委想看可以现场重算。

此外 `docs/scrum/README.md` 还主动披露了两处「没做到但 Issue 已关闭」的情况（`v0.1.0` 标签名、`http/auth.http` 脚本），写在对应文档的「回顾 → Drop」里。**这是加分项**——说明回顾不是走过场。

### 2.4 站会 / 会议纪要 ⚠️ 真实缺口

**现有 3 份**：

| 文件 | 日期 |
|---|---|
| `2026-10-25-S0计划会与首次站会.md` | 2026-10-25 |
| `2026-W43-Sprint0计划会.md` | 2026-W43 |
| `2026-W46-Sprint3评审与回顾会.md` | 2026-W46 |

**缺口**：46 天、5 个 Sprint，理论上应有约 30+ 次日常站会与 5 次评审/回顾会，**只留了 3 份书面记录**。

`docs/scrum/README.md` 已经如实写明处理原则：

> 没有留存会议记录的 Sprint，按仓库实际合并记录和 Issue 状态整理，**不补写没发生过的会**。

---

## 三、答辩口径建议（被问到缺口时怎么答）

**不要**临时补造纪要。补造的纪要日期、参会人、讨论内容一旦被追问细节就会穿帮，代价远大于承认缺口。

**推荐这样答**：

> 我们的站会和会议纪要留存不完整，46 天只留了 3 份书面记录。当时判断标准是「有决策才写纪要，日常同步不写」，结果是把过程证据丢掉了——这是我们流程执行上的失误。
>
> 现在能拿出来的是可重算的硬证据：48 条 PBI 的 Issue 关闭时间推出来的燃尽图、覆盖全部合并动作的 commit 历史、以及每张 PR 的评审记录。这些不是我们事后描述的，是仓库里现成的。
>
> 如果重来，我会要求每个 Sprint 至少留一份站会记录和一份回顾记录，哪怕只有三行。

**加分补充**：可以说清楚「为什么当时没写」——日常站会 5 人线上同步，觉得没必要留痕。这是真实原因，比编造一个理由可信。

---

## 四、其他可支撑「敏捷过程」的硬证据

| 证据 | 位置 | 说明 |
|---|---|---|
| 5 个 Sprint 的版本标签 | `git tag` | `v0.1.0-starter` → `v0.3.0` → `v0.9.0` → `v1.0.0` |
| 角色轮换机制 | `charter-v1.0.md` | 承诺每 Sprint 投票轮换角色 |
| Definition of Done | `docs/01-团队/完成的定义DoD.md` | 有独立 DoD 文档 |
| Review Checklist | `docs/team/review-checklist.md` | 评审有清单，不是凭感觉 |
| 分支保护约束 | `charter-v1.0.md` | `develop` 1 名非作者 Approve；`main` 2 名含 SM/PO + Code Owner |
| 实际评审记录 | GitHub PR | #194 两位评审同时 `CHANGES_REQUESTED`，PR 原地停住直至修改 |
| 回顾里的 Drop 项 | `docs/scrum/sprint-0/2.md` | 坦白了「没做到但已关闭」的 Issue |

---

## 五、待办（若时间允许）

- [ ] 补一份 **Sprint 4 回顾会纪要**（仅在确实开过会的前提下补；没开就不补）
- [ ] 在 `docs/scrum/README.md` 补一行「会议纪要留存率」的自我说明，把缺口写在明处，而不是等评委发现
- [ ] 答辩前重跑燃尽图统计命令，确认数字与当前 `develop` 一致
