# D3 · 敏捷过程证据包

> 对应答辩模板 C。整理日期：2026-12-13。
> 本目录只整理仓库中已有的记录，**没有补造任何会议或数据**。

## 证据总览

| 证据 | 状态 | 位置 |
|---|:---:|---|
| C1 产品待办列表 | 齐备 | [`product-backlog.md`](product-backlog.md)（源：`docs/02-需求/Product-Backlog.md`） |
| C2 Sprint 记录 | 齐备 | [`sprint-0.md`](sprint-0.md) ~ [`sprint-4.md`](sprint-4.md)（源：`docs/scrum/sprint-N.md`） |
| C3 站会 / 会议纪要 | **不完整** | [`standups/README.md`](standups/README.md)：仅 3 份 |
| C4 证据规则 | 部分满足 | PR 用 `Closes #`、看板截图、会议当天入库；缺失周次如实标注 |

## C1 · 产品待办

- 48 条 PBI，含 ID、类型、优先级（MoSCoW）、Story Point、验收标准、Sprint、状态。
- GitHub Issues 是 Backlog 的操作载体；Epic 不直接领取，拆成 `T-Sx-xx` 开发任务 Issue 后执行。
- 原始文件：`docs/02-需求/Product-Backlog.md`。

## C2 · Sprint 记录

每份 Sprint 记录保留原有五部分：基本信息 / 目标 / 计划 / 实际完成 / 评审 / 回顾 / 燃尽 / 行动项，并在末尾附「D3 证据索引」（Issue、PR、commit、CI、燃尽数据）。

| Sprint | 周期 | 版本 |
|---|---|---|
| Sprint 0 | 2026-10-27 ~ 10-28 | `v0.1.0-starter` |
| Sprint 1 | 2026-10-29 ~ 11-01 | 未单独打标签 |
| Sprint 2 | 2026-11-02 ~ 11-05 | 未单独打标签 |
| Sprint 3 | 2026-11-06 ~ 11-09 | `v0.3.0` |
| Sprint 4 | 2026-11-10 ~ 11-13 | `v0.9.0` → `v1.0.0` |

> 故事点口径：Sprint 1 明确记录「22SP 承诺、18 个 Task 分到人」；其余 Sprint 未单独记录计划/完成故事点，燃尽图以 Issue 关闭数计。这里如实保留，不用估算值补齐。

## C3 · 站会 / 会议纪要

- 现有 3 份：2026-10-25 S0 计划会与首次站会、2026-W43 Sprint0 计划会、2026-W46 Sprint3 评审与回顾会。
- 46 天、5 个 Sprint，理论上应有 30+ 次日常站会与 5 次评审/回顾会，**书面记录只有 3 份**。
- 这是真实缺口，不补造；答辩口径见 [`standups/README.md`](standups/README.md)。

## C4 · 证据要求

- PR 描述用 `Closes #编号` 关联 Issue；Issue、代码、测试可互相追溯。
- 看板截图须带日期，每个 Sprint 结束时至少一张。
- 会议记录当天提交，提交时间即记录时间；事后补写只能作说明材料，不声称满足 C4。

## 答辩口径（缺口被问到时）

> 我们的站会和会议纪要留存不完整，46 天只留了 3 份书面记录。当时判断标准是「有决策才写纪要，日常同步不写」，结果把过程证据丢掉了——这是流程执行上的失误。
> 现在能拿出来的是可重算的硬证据：48 条 PBI 的 Issue 关闭时间推出来的燃尽图、覆盖全部合并动作的 commit 历史、以及每张 PR 的评审记录。
> 如果重来，我会要求每个 Sprint 至少留一份站会记录和一份回顾记录，哪怕只有三行。

## 相关文件

- D3 自查：`docs/defense/D3-agile-evidence-checklist.md`
- 燃尽数据：`burndown/D3-burndown-data.csv`、`burndown/D3-burndown.png`
- 燃尽脚本：`burndown/D3-burndown-gen.py`
- 燃尽说明：`burndown/D3-burndown-说明.md`
