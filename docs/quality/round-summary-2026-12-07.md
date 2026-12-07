# 本轮贡献汇总（2026-12-07）

网络：GitHub 443 端口间歇性不可达（8.8.8.8:53 正常，api.github.com 时通时断）。
以下分支均已本地提交并通过验证，**未推送成功的会在网络恢复后自动重试**。

## 已完成并验证的三项

### 1. `fix/leaderboard-short-board` — 负分用户把周期榜「挤短」

**缺陷**：`LeaderboardService.top()` 先向存储要 N 条、再过滤负分。
若前 N 名里混着被踩到负分的用户，过滤后不足 N 条，而后面明明还有正分用户没取出来。
用户看到「周榜只有 2 个人」，实际 4 人拿过正分。

**修复**：改为「先过滤、后截断」。向存储要整段候选（仍以 MAX_LIMIT=100 封顶，不做无界扫描），
过滤负分后再取前 N 条。

**同时修的测试替身缺陷**：`FakeStore.top()` 原本完全忽略 limit、直接返回全部条目，
比真实实现（`ZRANGE 0 limit-1`）宽松得多，正好把这个缺陷整个藏住了。
**替身比真实实现宽松，测试就永远测不出真实行为。**

**验证**：
- 有 bug 的实现 + 新测试 → 7 例中 2 失败（`Expected size: 3 but was: 2`）
- 修复后 → 49 例全绿
- 全后端 → 81 例全绿

### 2. `ci/coverage-gate-real-scope` — 覆盖率门禁的真实覆盖范围

**发现**：团队文档称「27 个模块全部纳入覆盖率门禁、无任何豁免」，
实测 **12 个模块因零测试不产生 jacoco.exec，被 JaCoCo 静默跳过**，
合计 **2,979 行生产代码从未被任何覆盖率断言检查过**。

CI 的守卫只硬编码断言了 3 个模块（co-shared-kernel / co-qa-domain / co-bootstrap），
其余 24 个一个都没验。

**修复**：
- 守卫改为遍历 backend 下所有有 `src/main/java` 的模块
- 新增 `docs/quality/coverage-debt.yaml` 显式登记已知欠账
- 新增 `docs/quality/coverage-gate-real-scope.md` 记录机制、复现命令、三种处置方案、答辩口径

**双向验证**：
- 已知的 11 个缺口（原 12 个，reputation-infrastructure 已清账）→ 识别为已登记，PASS
- 任意未登记的新缺口 → 识别为 UNREGISTERED，FAIL（能拦住）

### 3. `co-reputation-infrastructure` 补测与两个缺陷 — 已并入上面分支

该模块此前 **0 个测试**，两个缺陷一直没被发现：

**缺陷 A：TTL 每次加分都被重置（内存泄漏）**
`incr()` 无条件调用 `expire()`。只要该周期一直有人加分，
`lb:week:2026-W41` / `lb:month:2026-10` 这些键就永不过期，历史周期 ZSET 在 Redis 里无限堆积。
改为：只有 key 当前没有 TTL 时才设置。

**缺陷 B：`limit <= 0` 触发全量扫描**
`ZRANGE key 0 (limit-1)`，limit=0 时算出来是 `ZRANGE key 0 -1`，
Redis 里 `-1` 表示「最后一个元素」——等于把该周期全部用户取出来。
改为 limit<=0 提前返回空，根本不查 Redis。

**新增测试 29 例**：
- `RedisLeaderboardStoreTest`（9）：周期键命名、ZINCRBY 参数、TTL 不续期、
  非正 limit 不扫描、脏数据不炸、ALL 必须拒绝
- `ReputationPersistenceAdapterTest`（20）：四组仓储的领域↔实体转换，
  含页码 1-based→0-based、null 汇总兜底、新悬赏回填主键

**验证**：
- 有 bug 的实现 + 新测试 → 9 例中 2 失败
- 修复后 → 29 例全绿
- 模块门禁 → `All coverage checks have been met.`
- 逐模块门禁复验：4 个模块共 15 次检查通过，**0 次违规**

**正向副作用**：该模块从「零测试被静默跳过」变成「真正纳入 0.75 门禁」，
并从欠账清单中清账（12 → 11）。

## 此前已完成的（网络正常时推送成功）

- **#205** D5 协作报告 / D2 双 SM 说明 / D3 敏捷证据清单（已在远端）
- **#178** 复核通过并合并：变异测试证明断言有效
- **#185** 复核未通过：指出单元层强断言未落地（`CsrfComponentsTest` 仍只有 `isNotNull()`）
- **#194 / #187** 修复已推送，等评审

## 环境限制（如实记录）

- 全后端 `verify` 在 `co-bootstrap` 打包阶段失败：
  `spring-boot-buildpack-platform:3.4.5` 离线仓库缺失。**环境问题，非代码缺陷**。
  已用逐模块 `verify -pl <m> -am` 替代验证，覆盖率门禁结果可信。
- `python` 是应用商店占位符，不可用；YAML 校验改用结构检查。

## 一句话答辩材料

> 我们配了全后端 75% 覆盖率门禁，早期有 12 个模块因没有测试被 JaCoCo 静默跳过
> （JaCoCo 对没有 exec 的模块不报错、直接跳过，还照样打印「全部通过」）。
> 这个缺口被识别出来后，我们把它登记成显式欠账、把 CI 守卫从 3 个模块扩到全部 27 个，
> 并逐个补测清账——co-reputation-infrastructure 从 0 个测试补到 29 个，门禁通过。
