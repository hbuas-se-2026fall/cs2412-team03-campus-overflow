# Lab8 交付证据（易子恒）

> 对应教学方案 Lab8：URL、CI/CD、Grafana、运维手册、compose。
> 本文件只列**可复核的证据**；没有常驻环境的部分如实标注「非常驻 / 未提供」，不做夸大。

## 1. 部署单元

| 项 | 位置 |
|---|---|
| 编排文件（唯一入口） | [`deploy/docker-compose.yml`](../../../deploy/docker-compose.yml) |
| 后端镜像 | [`deploy/backend.Dockerfile`](../../../deploy/backend.Dockerfile)（多阶段构建、非 root 运行） |
| 前端镜像 | [`deploy/frontend.Dockerfile`](../../../deploy/frontend.Dockerfile) + [`deploy/nginx.conf`](../../../deploy/nginx.conf)（Nginx 反代 `/api`） |
| 运维手册 | [`docs/ops/runbook.md`](../../ops/runbook.md) |

服务组成：`mysql`(8.0.39)、`redis`(7-alpine)、`backend`、`web`(Nginx)；
`observability` profile 追加 `prometheus`、`grafana`(11.2.0)、`sonarqube`。

**关于根目录 compose**：仓库统一以 `deploy/docker-compose.yml` 为入口，根目录不重复放置一份，
避免两份编排文件长期漂移（等价说明，符合 Lab8「compose 可用」的验收意图）。

一键启动：

```bash
cd deploy
docker compose up -d --build                     # 应用四件套
docker compose --profile observability up -d     # 追加监控栈
```

## 2. 本地实跑证据（2026-12-07）

```text
$ docker ps
co-backend   Up (healthy)   campus-overflow-backend:local
co-web       Up             campus-overflow-web:local
co-redis     Up (healthy)   redis:7-alpine
co-mysql     Up (healthy)   mysql:8.0.39

$ curl -s http://localhost:8080/actuator/health/readiness
{"status":"UP"}

$ curl -s http://localhost:8080/actuator/health
{"status":"UP","groups":["liveness","readiness"]}

$ curl -s -o /dev/null -w "%{http_code}" http://localhost/
200
```

## 3. CI 证据

| 工作流 | 结论 | 链接 |
|---|---|---|
| Compose Smoke（Lab8 #37，每周一 02:00 定时） | ✅ success | https://github.com/hbuas-se-2026fall/cs2412-team03-campus-overflow/actions/runs/47707469083 |
| Publish Images（PR 镜像构建与校验） | ✅ success（PR #185 head `24d7fac`） | https://github.com/hbuas-se-2026fall/cs2412-team03-campus-overflow/actions/runs/47807444047 |

截图（含仓库名与运行时间，可按需放大核对）：

- `screenshots/ci/compose-smoke-run-20261206.png`
- `screenshots/ci/publish-images-24d7fac.png`

## 4. 公网访问

- 2026-11-19 通过 cloudflared 临时隧道验证首页/登录/搜索/详情四页可访问，
  **隧道已关闭、非常驻上线**；记录与截图见
  [`临时公网验证记录.md`](临时公网验证记录.md) 与 `screenshots/*.png`。
- 没有可长期占用的主机资源，因此不提供常驻公网 URL —— 如实标注，不用临时地址冒充上线地址。

## 5. 监控（Grafana / Prometheus）

- 仓库内已提供 provisioning 与 dashboard：`deploy/grafana/provisioning/`、`deploy/grafana/dashboards/`；
- 启动方式：`docker compose --profile observability up -d prometheus grafana`，Grafana 默认 `http://localhost:3000`（admin/admin，可用 `GRAFANA_PASSWORD` 覆盖）；
- 后端暴露 `/actuator/prometheus`，Prometheus 按 `deploy/prometheus.yml` 抓取，告警规则在 `deploy/prometheus/rules.yml`。

> 结论口径：**监控栈可一键启动，但未部署到公网常驻环境**，因此不宣称「线上 Grafana 在跑」。
> 本次收口时尝试本地拉起 Grafana（11.2.0）截图，镜像拉取在网络侧长时间无进展而终止，
> 未产出截图；此处如实标注，不使用示意图代替真实截图。

## 6. 未完成 / 说明

| 项 | 状态 | 原因与下一步 |
|---|---|---|
| 公网常驻 URL | 未完成 | 无长期主机；以 compose + 临时隧道验证替代，答辩时可现场 `compose up` 演示 |
| 线上 Grafana 截图 | 未提供 | 同上；本地启动路径已写入本文第 5 节 |
| 根目录 compose | 不提供（等价说明） | 统一入口 `deploy/docker-compose.yml`，避免双份维护 |
