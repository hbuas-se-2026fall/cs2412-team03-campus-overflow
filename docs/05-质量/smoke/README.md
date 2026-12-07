# 冒烟脚本目录说明

本目录是 Issue #3 要求的 `http/auth.http` 与 Issue #20 要求的 `http/qa.http` 的新位置。

| 原要求路径 | 当前文件 | 覆盖内容 |
| --- | --- | --- |
| `http/auth.http` | `docs/05-质量/smoke/auth.http` | 认证链路：注册 / 登录 / 登出 / 错误密码 / CSRF |
| `http/qa.http` | `docs/05-质量/smoke/qa-flow.http` | 业务链路 22 步：课程 → 提问 → 回答 → 投票 → 改投 → 采纳 → 声誉 → 流水 → 排行榜 → 搜索 → 推荐 → 通知 → 登出 |

## 为什么不放根目录

质量相关的冒烟脚本统一归到 `docs/05-质量/` 下，跟测试报告、覆盖率说明、评审清单一处维护。根目录 `http/` 历史上只出现过 `auth.http`（`git log --all -- 'http/*'` 可查），`qa.http` 从未存在过；PR #102 删除了根目录那份重复且缺 `Cookie: XSRF-TOKEN` 的脚本，路径收敛到本目录（见 `docs/scrum/sprint-0.md` 末尾的「后续校正」与 #110 背景）。
## 运行状态（2026-12-06 已签收）

- qa-flow 22 步已逐条跑通签收：2026-12-06 晚 GitHub Codespaces（4-core）+ docker compose（prod,demo）起后端（health UP），运行 node scripts/qa-flow-regression.mjs，结果 **22/22 PASS、0 FAIL、0 SKIP**，退出码 0（runId=mxc0drvw，questionId=4）。
- qa-flow.http 末尾验收行「22 步全部 200/201/204」口径与本次实测一致（自投拒绝步为预期 422 QA-1015、登出后 /me 为预期 401 AUTH-401）；.http 的 @courseId 默认值 1 在 demo 种子环境与实际选用课程一致（CS2001 数据结构），脚本则自动选课、不依赖硬编码，两处口径统一以本次实测为准。

### 历史记账（2026-11-13）

- 2026-11-13 时本节记账为「本机无 Docker、未签收」，属历史状态，已由 2026-12-06 本次实跑结清，不再欠账。

## 自动化回归脚本（2026-12-06 新增，已实跑签收）

`qa-flow.http` 的 22 步已脚本化为仓库根目录的 `scripts/qa-flow-regression.mjs`（零依赖 Node ≥ 18，原生 fetch），逐步打印 PASS/FAIL/SKIP + 状态码 + 关键字段并汇总退出码（全过 0、有 FAIL 1、后端连不上 2）：

```bash
# 先起后端（demo profile，种子账号见 auth.http 头部）
docker compose -f deploy/docker-compose.yml up -d --build mysql redis backend
node scripts/qa-flow-regression.mjs
# 可选：QA_FLOW_BASE_URL=http://localhost:8080 QA_FLOW_PASSWORD=<demo 统一密码> node scripts/qa-flow-regression.mjs
```

与手工版的两处差异：提问者（2023001）与回答者（2023002）双账号——单账号自问自答时采纳声誉增量为 0，第 15 步「流水 +15」与通知断言无法成立；提问标题带运行戳，每次新建问题，断言以本次增量为准，可重复运行。声誉/排行榜/搜索/通知等异步投影步骤带轮询重试。

**签收状态：已签收。** 2026-12-06 晚 Codespaces 实跑 22/22 PASS（见上「运行状态」），每步状态码与关键字段见脚本输出口径（登录/课程/提问 201/回答 201/投票 200/自投拒绝 422/采纳 200/声誉 +15/排行榜/搜索/通知/登出 204/登出后 /me 401）；上文「运行状态」与 qa-flow.http 末尾验收行口径已统一。
