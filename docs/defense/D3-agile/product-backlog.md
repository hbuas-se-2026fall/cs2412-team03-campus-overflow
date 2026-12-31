# C1 · 产品待办列表（D3 提交版）

> 源文件：`docs/02-需求/Product-Backlog.md`（原文保留，未改数据）。
> GitHub Issues 是操作载体；每条 PBI 可按 Sprint 标签与标题在 GitHub Issue/PR 中检索。
> Epic 不直接领取，拆成 `T-Sx-xx` 开发任务 Issue 后执行；Won't 项不进入排期。

---

## 原始表：Product Backlog

> 列固定：ID | 类型(Epic/Story) | 标题 | 作为角色 | 我想要 | 以便 | 优先级(MoSCoW) | Story Point | 验收标准 | Sprint | 状态
> 状态枚举：待细化 / 就绪 / 进行中 / 待评审 / 已完成。优先级：Must / Should / Could / Won't。

| ID | 类型 | 标题 | 作为 | 我想要 | 以便 | 优先级 | SP | 验收标准 | Sprint | 状态 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| S1-001 | Story | 发布问题 | 学生 | 发布带标题/正文/标签的问题 | 获得同学和助教的解答 | Must | 5 | [S1-001-发布问题.feature](../../02-需求/stories/S1-001-发布问题.feature) | S1 | 待细化 |
| S1-002 | Story | 浏览问题列表 | 访客 | 按课程和标签筛选问题 | 快速找到相关讨论 | Must | 3 | [S1-002-浏览问题列表.feature](../../02-需求/stories/S1-002-浏览问题列表.feature) | S1 | 待细化 |
| S1-003 | Story | 提交回答 | 学生 | 在问题下提交带代码块的回答 | 帮助提问者 | Must | 5 | [S1-003-提交回答.feature](../../02-需求/stories/S1-003-提交回答.feature) | S1 | 待细化 |
| S1-004 | Story | 投票赞成/反对 | 学生 | 对问题或回答投 +1/-1 | 表达认可或质疑 | Must | 3 | [S1-004-投票.feature](../../02-需求/stories/S1-004-投票.feature) | S1 | 待细化 |
| S1-005 | Story | 采纳回答 | 提问者 | 标记某个回答为已解决 | 关闭问题并让答案浮上来 | Must | 3 | [S1-005-采纳回答.feature](../../02-需求/stories/S1-005-采纳回答.feature) | S1 | 待细化 |
| S1-006 | Story | 编辑自己的问题 | 学生 | 修改标题/正文/标签 | 补充澄清而不重复提问 | Should | 2 | [S1-006-编辑问题.feature](../../02-需求/stories/S1-006-编辑问题.feature) | S1 | 待细化 |
| S1-007 | Story | 评论澄清 | 学生 | 对帖子发短评论 | 补充疑问而不抢回答 | Should | 2 | [S1-007-评论澄清.feature](../../02-需求/stories/S1-007-评论澄清.feature) | S1 | 待细化 |
| S1-008 | Story | 个人资料查看 | 学生 | 查看自己与他人的公开资料 | 了解回答者贡献 | Should | 2 | [S1-008-查看个人资料.feature](../../02-需求/stories/S1-008-查看个人资料.feature) | S1 | 待细化 |
| S1-009 | Story | 课程成员管理（增量） | 教师/助教 | 审批加入、管理成员 | 保证课程成员范围准确 | Must | 3 | [S1-009-课程成员管理.feature](../../02-需求/stories/S1-009-课程成员管理.feature) | S1 | 待细化 |
| S1-010 | Story | 个人资料编辑（增量） | 学生 | 修改昵称/简介 | 维护个人信息 | Could | 2 | [S1-010-编辑个人资料.feature](../../02-需求/stories/S1-010-编辑个人资料.feature) | S1 | 待细化 |
| S2-E1 | Epic | Q&A 领域规则完整实现 | Dev | 实现 Question/Answer/Vote/Comment 全部领域规则 | 支撑问答核心 | Must | — | T-S2-01～T-S2-06 | S2 | 待细化 |
| S2-E2 | Epic | Q&A 应用层用例 | Dev | 实现提问/回答/投票/评论编排与事件发布 | 领域规则可被接口调用 | Must | — | T-S2-07～T-S2-12 | S2 | 待细化 |
| S2-011 | Story | 改票（撤销/换边） | 学生 | 修改自己已投的票 | 纠正误投，按增量结算 | Must | 2 | [S2-011-改票.feature](../../02-需求/stories/S2-011-改票.feature) | S2 | 待细化 |
| S2-012 | Story | 热门标签聚合 | 访客 | 查看热门标签云 | 从标签进入讨论 | Should | 2 | [S2-012-热门标签聚合.feature](../../02-需求/stories/S2-012-热门标签聚合.feature) | S2 | 待细化 |
| S2-013 | Story | 助教背书回答 | 助教 | 对优质回答背书一次 | 标记权威答案 | Should | 2 | [S2-013-助教背书回答.feature](../../02-需求/stories/S2-013-助教背书回答.feature) | S2 | 待细化 |
| S3-E1 | Epic | Reputation 领域规则 | Dev | 实现规则簿/账本/徽章/悬赏 | 声誉激励可结算 | Must | — | T-S3-R01～T-S3-R05 | S3 | 待细化 |
| S3-E2 | Epic | Reputation 应用层 | Dev | 徽章/悬赏/排行榜/对账/事件处理 | 声誉事件自动结算 | Must | — | T-S3-R06～T-S3-R12 | S3 | 待细化 |
| S3-014 | Story | 声誉账本查看 | 用户 | 查看自己的加分/扣分流水 | 了解声誉来源 | Must | 2 | [S3-014-声誉账本查看.feature](../../02-需求/stories/S3-014-声誉账本查看.feature) | S3 | 待细化 |
| S3-015 | Story | 排行榜 | 访客 | 查看本课程贡献榜 | 识别优质回答者 | Should | 2 | [S3-015-排行榜.feature](../../02-需求/stories/S3-015-排行榜.feature) | S3 | 待细化 |
| S3-016 | Story | 悬赏发起与结算 | 学生 | 用声誉悬赏难题并在采纳后结算 | 提高难题关注度 | Should | 3 | [S3-016-悬赏发起与结算.feature](../../02-需求/stories/S3-016-悬赏发起与结算.feature) | S3 | 待细化 |
| S3-E3 | Epic | Discovery 领域规则 | Dev | 实现搜索词/相关策略/@解析/通知实体 | 支撑发现能力 | Must | — | T-S3-D01～T-S3-D04 | S3 | 待细化 |
| S3-E4 | Epic | Discovery 应用层 | Dev | 搜索/索引投影/通知服务 | 内容可检索、事件可通知 | Must | — | T-S3-D05～T-S3-D08 | S3 | 待细化 |
| S3-017 | Story | 中文全文搜索 | 用户 | 按关键词搜问题/回答 | 找到历史讨论 | Must | 3 | [S3-017-中文全文搜索.feature](../../02-需求/stories/S3-017-中文全文搜索.feature) | S3 | 待细化 |
| S3-018 | Story | 相关问题推荐 | 用户 | 阅读时看到相似问题 | 一次解决关联疑问 | Should | 2 | [S3-018-相关问题推荐.feature](../../02-需求/stories/S3-018-相关问题推荐.feature) | S3 | 待细化 |
| S3-019 | Story | 通知中心 | 用户 | 查看/标记已读通知 | 不遗漏回答与采纳 | Must | 2 | [S3-019-通知中心.feature](../../02-需求/stories/S3-019-通知中心.feature) | S3 | 待细化 |
| S4-020 | Story | 前端体验打磨 | Dev | 分页/骨架屏/Markdown 预览/移动端 | 提升使用体验 | Could | — | 课程前端增强任务 | S4 | 待细化 |
| X-01 | Story | 实时聊天 | — | — | — | Won't | — | 范围外，见产品愿景 | — | 待细化 |
| X-02 | Story | AI 自动回答 | — | — | — | Won't | — | 范围外，见产品愿景 | — | 待细化 |

## 备注

- S1 的 8-12 条 Story（S1-001～S1-010）需在 S1 启动会前补全验收标准并链接 `.feature` 文件；
  - 进度：S1-001～S1-010 已**全部**补齐并链接，另含 S2-011 改票（共 11 个 `.feature`、72 个 Scenario，索引见 [stories/README.md](../../02-需求/stories/README.md)）；
  - 结构自检：`node scripts/verify-gherkin.mjs`；
- Epic 不直接领取，拆成对应 T-Sx-xx 开发任务 Issue 后执行；
- 每周站会复核优先级，Won't 项不进入排期。
