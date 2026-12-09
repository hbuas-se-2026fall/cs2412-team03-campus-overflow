# 产品待办列表（Product Backlog）

> 模板 C 要求 D3 含「产品待办列表」。本仓库的正式 Backlog 不在本目录维护，此处仅作**入口与口径说明**，避免出现两份会互相矛盾的 Backlog。

## 一、正式来源

| 材料 | 位置 |
| --- | --- |
| 产品待办列表 | [`docs/02-需求/Product-Backlog.md`](../../02-需求/Product-Backlog.md) |
| 用户故事地图 | [`docs/product/story-map-backlog.md`](../../product/story-map-backlog.md) |
| Sprint 1 Backlog 图 | [`docs/04-计划/Sprint1-Backlog.png`](../../04-计划/Sprint1-Backlog.png) |
| 任务拆解 | `docs/07-任务/` |

## 二、口径

- **起点**：48 条 PBI（见 `docs/scrum/README.md`）。
- **编号体系**：S0/S1 为基础设施与需求建模，S2 起为 `S2-xxx`、`S3-xxx` 形式的功能故事。
- **验收标准**：采用 Gherkin（Given-When-Then），见 `docs/02-需求/` 下各故事的 AC 部分。
- **燃尽统计**：按 GitHub Issue 的 `closed_at` 逐日统计。

## 三、已知缺口（如实标注）

模板 C 要求 Backlog「含 Issue 编号与负责人」。翻查后：

| 项 | 状态 |
| --- | --- |
| 用户故事与验收标准 | 齐全 |
| Issue 编号关联 | 部分故事有关联，见各 Sprint 文档「实际完成 → 关联 Issue」列 |
| 负责人列 | **不完整**：Sprint 计划表有主责人，但 Backlog 本身未逐条标注负责人 |
| 故事点 | **未统一估点**：Sprint 文档记录了完成项，但未按用户故事逐条给出故事点 |

以上两项缺口**未补造**。若答辩被问到 Sprint 速度（velocity），应如实说明「本项目按 Issue 条数与完成率衡量，未采用统一故事点估算」，不要临时编造故事点。

## 四、为什么不在 D3 复制一份 Backlog

两份 Backlog 必然出现版本漂移：改了一份忘改另一份，答辩时被指出不一致比「只有一份」更糟。因此本文件只做入口与口径说明。
