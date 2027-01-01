# 第3章 资源消耗测量脚本（统一口径 v1.1）

本目录是第 3 章「资源消耗测量与优化」的测量脚本，证据文件在 `../evidence/`。
口径见 `../第3章-黄振亚.md` 的 3.1 与 `统一测量口径` 通知：dev+demo 启动、demo 种子固定数据、
并发 1、每次请求前 `FLUSHDB`、预热 1 次不计、取 3 次**有效**结果取平均。

## 前置条件

| 组件 | 版本 / 要求 |
|---|---|
| JDK | 21（`java -version` 可用） |
| MySQL | 8.0.46，库 `campus_overflow`，账号 `campus / campus_dev_pwd`（默认值，可用环境变量覆盖） |
| Redis | 任意 5.0+ 版本，`127.0.0.1:6379`，无密码 |
| 后端 | `SPRING_PROFILES_ACTIVE=dev,demo java -jar backend/co-bootstrap/target/campus-overflow.jar`（或 `mvn spring-boot:run -pl co-bootstrap`），启动日志出现「演示数据初始化完成：20 个问题 / 5 个标签」 |
| Python | 3.8+，`pip install pymysql`；`curl` 在 PATH 中 |

> 优化前后对比时：优化前用 `develop`（483bb61）构建的 jar，优化后用 PR #237（`feat/detail-batch-author-lookup`，f814a14）构建的 jar；两次都重启进程、预热后再测。

## 环境变量（不设则用默认值）

| 变量 | 默认 | 说明 |
|---|---|---|
| `CO_ENV_DIR` | 脚本所在工作目录的上级 `env/` | 临时文件目录的父目录 |
| `CO_REDIS_CLI` | `$CO_ENV_DIR/redis2/redis-cli.exe` | redis-cli 可执行文件路径 |
| `CO_MEASURE_DIR` | `$CO_ENV_DIR/measure` | 临时请求体/输出目录 |
| `DB_HOST` / `DB_PORT` / `DB_USER` / `DB_PASSWORD` / `DB_NAME` | `127.0.0.1` / `3306` / `campus` / `campus_dev_pwd` / `campus_overflow` | 与后端相同的库 |
| `JAR_NAME` / `JAR_SHA` / `GIT_HEAD` | 仅写入证据文件头 | 便于追溯制品 |

## 用法

```bash
# 1) 热门问题列表（GET）
python measure.py "热门问题列表（优化前基线）" "http://localhost:8080/api/v1/questions?page=1&size=20" ../evidence/A-2-热门列表-黄振亚.txt 12

# 2) 关键词搜索（GET，中文 URL 编码；等价于 curl -G --data-urlencode "q=排序" -d page=1 -d size=20）
python measure.py "关键词搜索" "http://localhost:8080/api/v1/search/questions?q=%E6%8E%92%E5%BA%8F&page=1&size=20" ../evidence/A-3-关键词搜索-代测.txt 12

# 3) 问题详情页（GET，固定取种子里的 q1 红黑树：2 条回答、代码块、采纳+教师认证）
python measure.py "问题详情页" "http://localhost:8080/api/v1/questions/1" ../evidence/A-4-详情页-基线.txt 12

# 4) 登录（POST，脚本自动先取 CSRF）
python measure_login.py ../evidence/A-5-登录-代测.txt 12

# 5) 重复采样（稳健性检验，选做）：同一 URL 连测 30 次，按 db_queries 分组统计响应时间分布
python stats.py "问题详情页·优化前基线" "http://localhost:8080/api/v1/questions/1" 30 ../evidence/A-8-详情页-重复采样.txt
```

## 计数口径与干扰剔除（脚本已实现）

- 响应时间：`curl -w %{time_total}` × 1000（ms）；传输量：`%{size_download}` ÷ 1024（KB）。
- 数据库查询次数：**同一条连接**上，请求前后各执行 `SHOW GLOBAL STATUS LIKE 'Questions'`，差值 − 1（减掉后一次 SHOW 自己）。
- 干扰：`OutboxRelay` 每 500 ms 轮询发件箱一次，每次 4 条语句（`SET autocommit=0` / `SELECT outbox_event …` / `COMMIT` / `SET autocommit=1`）；
  其他定时任务（浏览量回写、声望任务）可能插入 1 条。落在测量窗口内会让差值 +4 或 +1，脚本会跑满 `最大尝试次数`，
  取 `db_queries` 的稳定最小值为无干扰基线，**前 3 次等于基线的尝试**为有效结果，其余标「作废」。
- 每个场景的原始输出含：环境头（jar sha、git HEAD、MySQL/Redis 版本、种子条数）、预热 1 次、全部尝试、有效 3 次、作废清单、结论行。
