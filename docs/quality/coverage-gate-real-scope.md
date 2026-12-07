# 覆盖率门禁的真实覆盖范围：27 个模块里只有 15 个真正被检查

> 一页结论：团队文档写「27 个模块全部纳入覆盖率门禁、无任何豁免」，
> **实测有 12 个模块因「零测试 → 无 jacoco.exec」被 JaCoCo 静默跳过**，
> 合计 **2,979 行生产代码**从未被任何覆盖率断言检查过。
> 这不是配置写错，是 JaCoCo 的设计行为加上门禁只为 3 个模块做了存在性断言。

---

## 1. 结论先行

| 项 | 数字 |
|---|---|
| 后端模块总数（有生产代码） | 27 |
| **真正产生 jacoco.exec、被 0.75 门槛检查** | **15** |
| **零测试 → 无 exec → 静默跳过** | **12** |
| 被跳过模块的生产代码行数 | **2,979 行** |
| CI 对 exec 存在性做断言的模块 | **3 个**（co-shared-kernel / co-qa-domain / co-bootstrap） |

被跳过的 12 个模块及其生产代码量：

| 模块 | main 代码行数 |
|---|---|
| co-reputation/co-reputation-infrastructure | 470 |
| co-identity/co-identity-infrastructure | 542 |
| co-qa/co-qa-infrastructure | 735 |
| co-discovery/co-discovery-infrastructure | 359 |
| co-identity/co-identity-interfaces | 259 |
| co-qa/co-qa-interfaces | 242 |
| co-reputation/co-reputation-interfaces | 129 |
| co-discovery/co-discovery-interfaces | 94 |
| co-qa/co-qa-api | 69 |
| co-reputation/co-reputation-api | 42 |
| co-identity/co-identity-api | 33 |
| co-discovery/co-discovery-api | 5 |
| **合计** | **2,979** |

---

## 2. 为什么会这样（机制，不是猜测）

根 POM 里 `jacoco:check` 配的是 `haltOnFailure=true` + `minimum 0.75`，
但它**只对存在 `jacoco.exec` 的模块生效**。JaCoCo 官方行为：没有 exec 文件就跳过这个模块，
并照样打印 `All coverage checks have been met.`——也就是**门禁说"通过了"，其实根本没检查**。

根 POM 的注释其实已经预警了这一点：

```xml
<!-- 没有 jacoco.exec 的模块 JaCoCo 会静默跳过，CI 阶段 2b 用 exec 存在性
     断言守住这个风险；无法达标的模块用 jacoco.check.skip 显式登记。 -->
```

问题在于：`ci.yml` 阶段 2b 的守卫只验了 **3 个模块**：

```yaml
for module in co-shared-kernel co-qa/co-qa-domain co-bootstrap; do
  test -s "backend/$module/target/jacoco.exec" || { ... exit 1; }
done
```

剩下 24 个模块一个都没验。于是"零测试"和"测试达标"在 CI 看来完全一样。

---

## 3. 复现方式（任何人可重跑）

```bash
cd backend
mvn -o -B -ntp test -DskipITs=true          # 只跑单测，全部模块
# 列出有 main 代码却没有 exec 的模块
for d in $(find . -name "src" -maxdepth 3 -type d -path "*/src" | sed 's|/src||'); do
  [ -d "$d/src/main/java" ] || continue
  [ -s "$d/target/jacoco.exec" ] || echo "NO-EXEC: $d"
done
```

实测输出（2026-12-07，commit `c0b4998`）正好是上表那 12 个。
同一批命令下 `mvn verify` 会打印 `All coverage checks have been met.` / `BUILD SUCCESS`。

---

## 4. 与 #194 的关系（同一个根因，两种表现）

#194 里我先是在 `co-qa-infrastructure` 加了 `jacoco.check.skip=true`，被评审否掉——
理由是"团队宣称 27 个模块全部纳入门禁、无任何豁免"。评审是对的：**豁免和静默跳过是同一个结果**。
#194 后来补了 41 个测试，模块覆盖率从 7% 提到 77.3%，那一处修好了。

但本文说的是**更大的一圈**：还有 11 个模块和当初的 `co-qa-infrastructure` 一样——
有生产代码、没测试、没 exec、门禁不检查。`co-qa-infrastructure` 只是被撞见的那一个。

---

## 5. 建议（按成本从低到高，任选其一即可堵住）

**方案 A：让守卫覆盖全部模块（改动最小，推荐先做）**
把 `ci.yml` 阶段 2b 的循环改成遍历所有模块，而不是硬编码 3 个：

```yaml
- name: 全后端覆盖率门禁
  run: |
    mvn -B -f backend/pom.xml verify -DskipITs=true
    fail=0
    while IFS= read -r dir; do
      [ -d "$dir/src/main/java" ] || continue
      if [ ! -s "$dir/target/jacoco.exec" ]; then
        echo "::error::$dir 有生产代码但没有 jacoco.exec：该模块完全在覆盖率门禁之外"
        fail=1
      fi
    done < <(find backend -name pom.xml -not -path "*/target/*" -printf '%h\n')
    exit $fail
```

代价：一上来会有 12 个模块变红。所以要配合方案 B 或先登记白名单。

**方案 B：显式登记技术债（诚实版本）**
和 #194 的评审意见一致——不假装达标，而是把未覆盖模块写进一份清单文件
（例如 `docs/quality/coverage-debt.yaml`），CI 断言"清单里的模块才允许没有 exec"，
新增模块若没测试就直接红。这样门禁范围从"3 个模块"变成"全部 27 个，其中 12 个有据可查地欠着"。

**方案 C：逐个补测试**
从风险最高的开始：`co-identity-infrastructure`（542 行，含登录限流）、
`co-reputation-infrastructure`（470 行，含 Redis 排行榜）、`co-qa-infrastructure`（735 行，#194 已补）。
这是纯增量工作量，可以按周分批。

---

## 6. 答辩口径建议

被问「你们覆盖率多少 / 门禁怎么做的」时，**不要**答「27 个模块全部 75%」。
准确说法：

> 我们配了全后端 75% 的覆盖率门禁，但有 12 个模块当时还没有测试，
> JaCoCo 对没有 exec 的模块会静默跳过，所以实际被检查的是 15 个模块。
> 这个缺口我们后来识别出来了，处置方式见 `docs/quality/`（方案 A/B）。
> 已经补齐的是 co-qa-infrastructure（7% → 77.3%）和 co-bootstrap。

主动说出边界，比被追问后支吾要好得多。

---

## 7. 附：本次同时发现并已修复的另一个缺陷

`LeaderboardService.top()` 先向存储要 N 条、再过滤负分，导致**负分用户把榜单挤短**
（请求 3 条只返回 2 条，而第 4 名明明是正分）。
已按「先过滤、后截断」修复并补红绿测试，见 PR `fix/leaderboard-short-board`。
