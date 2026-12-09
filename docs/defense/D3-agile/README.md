# D3 · 敏捷过程证据包

> 对应模板：答辩资料模板**模板 C**
> 取数日期：2026-12-07　|　数据源：`origin/develop`

## 零、与仓库既有 D3 材料的关系（先读）

develop 上已存在另一套 D3 材料，本目录是**补充，不替换**它们：

| 既有文件（保留不动） | 本目录对应物 | 关系 |
| --- | --- | --- |
| `docs/defense/D3-burndown-data.csv`、`D3-burndown.png`、`D3-burndown-gen.py`、`D3-burndown-说明.md` | `burndown/burndown-commits.csv`、`burndown/generate-burndown.{ps1,py}`、`burndown/README.md` | 既有版本按 **Issue 关闭数** 画燃尽；本目录按 **提交数** 另出序列，用于交叉验证节奏。**口径不同，不可互相替代。** |
| `docs/defense/D3-agile-evidence-checklist.md` | `evidence-inventory.md` | 既有版是清单式；本目录是**逐日可补性判定表**，并给出「缺哪几周」的具体分布。 |
| （无） | `standup-records.md` | **新增**：25 条站会补记，六项格式，每条挂真实提交哈希。 |

**最终以哪套为准，由 PO 孔志敏决定。** 在决定前，两套并行存在，答辩引用时须说明取的是哪一份，避免同一指标出现两个数。

## 目录

| 文件 | 内容 | 说明 |
| --- | --- | --- |
| `product-backlog.md` | 产品待办列表 | 指向 `docs/02-需求/Product-Backlog.md`，含用户故事地图 |
| `sprint-1.md` ~ `sprint-4.md` | 各 Sprint 记录 | 本目录内提供索引，原文在 `docs/scrum/sprint-{1..4}.md` |
| `standup-records.md` | **站会记录（据仓库记录补记）** | 六项格式；只写有依据的日期 |
| `evidence-inventory.md` | **材料盘点 + 可补性判定表** | 逐日判定，标明缺哪几周 |
| `burndown/` | **燃尽图数据与生成脚本** | CSV + PowerShell/Python 脚本 + 口径说明 |

## 一、Sprint 与燃尽

五个 Sprint 的完整记录（目标、计划、实际完成、评审、回顾、燃尽表、行动项）在：

- [`docs/scrum/sprint-0.md`](../../scrum/sprint-0.md)
- [`docs/scrum/sprint-1.md`](../../scrum/sprint-1.md)
- [`docs/scrum/sprint-2.md`](../../scrum/sprint-2.md)
- [`docs/scrum/sprint-3.md`](../../scrum/sprint-3.md)
- [`docs/scrum/sprint-4.md`](../../scrum/sprint-4.md)
- 索引与取数口径：[`docs/scrum/README.md`](../../scrum/README.md)

**周期总览**

| Sprint | 周期 | 对应 Lab | 版本 |
| --- | --- | --- | --- |
| S0 | 10-27 ~ 10-28 | Lab1 启动与基础设施 | `v0.1.0-starter` |
| S1 | 10-29 ~ 11-01 | Lab2 需求建模、Lab3 DDD | — |
| S2 | 11-02 ~ 11-05 | Lab4 骨架、Lab5 前端 | — |
| S3 | 11-06 ~ 11-09 | Lab6 核心链路 | `v0.3.0` |
| S4 | 11-10 起 | Lab7 质量门禁、Lab8 部署 | `v0.9.0` → `v1.0.0` |

## 二、燃尽图

**仓库内没有独立的燃尽 CSV / 图片 / 脚本**，五个 Sprint 的燃尽数据以 Markdown 表格内联在各自文档中。

本目录补齐两件事：

1. `burndown/README.md`：说明既有燃尽表的原始口径、当前不可复核的原因，以及 **Sprint 4 燃尽表未续到实际结束日** 这一缺口。
2. `burndown/generate-burndown.ps1` / `.py`：按提交数生成逐日序列的可复算脚本，已实跑并产出 `burndown-commits.csv`。

> 口径提醒：Sprint 文档燃尽表统计 **Issue 关闭数**（需求侧），脚本统计 **提交数**（实现侧）。两者不可互相替代，脚本产物仅供交叉验证节奏。

## 三、站会与出勤

| 项 | 现状 |
| --- | --- |
| 原始纪要 | 4 份，见 `docs/01-团队/会议纪要/` |
| 含站会内容 | 1 份（`2026-10-25-S0计划会与首次站会.md`） |
| 补记 | `standup-records.md`，覆盖 **25 个有据日期**（有提交的 26 天中，10-25 已有原始纪要故不重复补记） |
| 无法举据 | **18 天**，分布在 W43/W44/W45/W47/W48/W49 六周 |
| 独立出勤表 | **无**（参会人按当日有提交的成员推断，已在补记中说明口径） |

## 四、可补性判定原则

三条依据任一可核对即为「有据」：

| 依据 | 本机可用性 | 结论 |
| --- | --- | --- |
| 群聊记录 | 仓库内无任何群聊导出 | 全部「无留存」，不作依据 |
| 提交记录 | `git log` 可复算 | **本次补记的唯一依据** |
| CI 运行 | `api.github.com` 被解析到 `127.0.0.1`，API 不可达；本地无 CI 记录留存 | 全部「不可核验」，不作依据 |

详见 `evidence-inventory.md`。

## 五、如实说明

1. **站会补记不是当时的原始纪要。** 依据是提交记录，故只陈述「当日仓库发生了什么」，不虚构发言、情绪或未记录的决议。
2. **无法举据的日期一律留空**，未做任何推测性填充。
3. **Sprint 4 燃尽表存在缺口**（停在 11-10，其后仍有 93 条非合并提交），已如实标注，未补造数据。
4. 原始纪要中的「38 个 TODO 测试失败是 S0 预期基线」等判断，本证据包未做任何改动或重新解释。
