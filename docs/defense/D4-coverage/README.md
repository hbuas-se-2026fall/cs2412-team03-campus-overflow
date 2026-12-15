# D4 覆盖率报告（JaCoCo HTML 归档）

本目录归档后端 JaCoCo HTML 覆盖率报告，共 10 个模块、502 个文件（HTML/CSS/JS/GIF）。每个模块的 `index.html` 可直接在浏览器中打开。

## 生成信息

- 生成日期：2026-12-07
- 生成环境：GitHub Codespace（develop 分支，`docs/jacoco-html-archive`），Maven 3.10.0，JaCoCo 0.8.12
- 生成命令（实跑）：

  ```bash
  export JAVA_HOME=/tmp/jdk21   # Temurin JDK 21.0.13.1，项目 java.version 为 21
  export PATH=/tmp/jdk21/bin:$PATH
  mvn -B -ntp -f backend/pom.xml clean test -DskipITs
  mvn -B -ntp -f backend/pom.xml jacoco:report -DskipITs=true
  ```

  说明：Codespace 本地 Maven 仓库为空、无预置 JaCoCo agent jar，因此未使用显式 `-javaagent` 命令；采用仓库常规方式，由根 POM 的 `jacoco-maven-plugin`（`prepare-agent`）自动注入 JaCoCo agent，在线下载依赖后实跑生成各模块 `target/site/jacoco`。

## 实跑结果

- 用例总数：519 个，全部通过（失败 0、错误 0、跳过 0），`mvn clean test` 返回 BUILD SUCCESS。
- 行覆盖率（按各模块 `jacoco.csv` 汇总）：**1776/1800 = 98.7%**。
- 备注：先用 Codespace 自带的 JDK 25 实跑时，`co-bootstrap` 的 32 个用例因 `Mockito cannot mock this class: org.springframework.jdbc.core.JdbcTemplate`（Java 25）出错；按项目 `java.version=21` 改用 JDK 21 重跑后全部通过，本归档即按 JDK 21 的实跑结果生成。

## 各模块覆盖率与报告入口

| 模块 | 行覆盖（已覆盖/总数） | 覆盖率 | 报告 |
| --- | --- | --- | --- |
| co-bootstrap | 250/257 | 97.3% | [co-bootstrap/index.html](co-bootstrap/index.html) |
| co-discovery-application | 141/142 | 99.3% | [co-discovery-application/index.html](co-discovery-application/index.html) |
| co-discovery-domain | 88/88 | 100.0% | [co-discovery-domain/index.html](co-discovery-domain/index.html) |
| co-identity-application | 155/155 | 100.0% | [co-identity-application/index.html](co-identity-application/index.html) |
| co-identity-domain | 127/136 | 93.4% | [co-identity-domain/index.html](co-identity-domain/index.html) |
| co-qa-application | 317/322 | 98.4% | [co-qa-application/index.html](co-qa-application/index.html) |
| co-qa-domain | 230/230 | 100.0% | [co-qa-domain/index.html](co-qa-domain/index.html) |
| co-reputation-application | 246/248 | 99.2% | [co-reputation-application/index.html](co-reputation-application/index.html) |
| co-reputation-domain | 160/160 | 100.0% | [co-reputation-domain/index.html](co-reputation-domain/index.html) |
| co-shared-kernel | 62/62 | 100.0% | [co-shared-kernel/index.html](co-shared-kernel/index.html) |
| **合计** | **1776/1800** | **98.7%** | — |

## 与 PR #203 的关系

队友 deadlie 的 PR #203 更新了 Lab7 证据清单，其中写「JaCoCo HTML 已归档到 `docs/defense/D4-coverage/`（10 模块、522 文件）」，但其正文同时说明这批 HTML（约 4.4M）未随 #203 提交、只在他本机，仓库里实际没有这个目录。本 PR 按相同口径在 Codespace 实跑生成并入仓这批 HTML 本体（10 模块、502 个文件；文件数与 #203 所写 522 的差异源于 develop 此后代码与用例的变化），使证据清单的说法与仓库实际一致。

## 归档范围说明

- 仅归档 HTML 报告本体（HTML/CSS/JS/GIF）与本索引；未提交 `target/` 下的 class、exec 等其他产物，也未提交 `jacoco.csv`/`jacoco.xml`。
- 纯文档/报告归档，不改任何代码。
