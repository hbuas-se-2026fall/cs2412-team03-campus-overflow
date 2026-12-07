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

---

## 第二批（同一轮内继续清账）

### 4. `co-identity-infrastructure` 补 50 例 — 542 行生产代码进入门禁

该模块此前 **0 个测试**，包含个人信息加密（`FieldEncryptor`）和登录限流
（`RedisLoginThrottle`）——风险最高的两个类，一直没有测试。

新增 5 个测试类，共 50 例：

| 测试类 | 例数 | 覆盖的关键契约 |
|---|---|---|
| `FieldEncryptorTest` | 14 | 加解密往返、随机 IV（50 次加密 50 个不同密文）、GCM 篡改检测、换密钥无法解密、密钥必须 32 字节、摘要确定性与大小写归一化 |
| `UserRepositoryAdapterTest` | 11 | **落库的必须不是明文邮箱**（用真实 FieldEncryptor 验，不 mock）、邮箱查重走摘要、分页 1-based→0-based |
| `CourseRepositoryAdapterTest` | 9 | 课程创建后字段不可变、成员改角色走「查到再改」避免撞唯一键 |
| `RedisLoginThrottleTest` | 8 | 阈值边界、只有 count==1 才起窗口、INCR 返回 null 不崩、按账号隔离 |
| `SecurityComponentsTest` | 8 | ROLE_ 前缀、eraseCredentials 清口令、真实 BCrypt 加盐验证、停用账号不可登录 |

验证：50 例全绿，`All coverage checks have been met.`，欠账清单 11 → 10。

**测试中如实锁定、但没有擅自改动的三处现状**（需要产品/安全决策）：
1. `FieldEncryptor.decrypt` 对截断密文/非法 Base64 抛 `IllegalArgumentException`，
   未包装成统一的 `IllegalStateException`（向调用方泄露实现细节）
2. `RedisLoginThrottle` 遇到计数器里是**非数字脏数据**时抛 `NumberFormatException`，
   会让登录接口 500。Redis 被手工改过、或换 key 前缀没清旧数据时就会发生
3. 全仓 **6 处**仓储适配器的 `orElseThrow()` 抛出的消息是 `"No value present"`，
   既没有表名也没有主键，生产日志无法定位

这三条都写成了「钉住现状」的测试，而不是偷偷改行为——改不改是要单独讨论的事。

### 关于 #194 的事实澄清

`co-qa-infrastructure` 在 develop 上**仍然完全没有测试目录**：
`git ls-tree origin/develop -- backend/co-qa/co-qa-infrastructure/src/test` 返回空。
#194 的 41 个测试和浏览计数修复**都还挂在未合并的分支** `fix/qa-view-counter-temp-key-leak` 上。

所以欠账清单里的这一条是准确的，不是过期信息。等 #194 合并后可一并清账，
在此之前不做重复补测（会与 #194 冲突）。

