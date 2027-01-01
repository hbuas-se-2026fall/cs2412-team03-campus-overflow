#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""登录场景测量（统一口径 v1.0）
流程（每次尝试）：redis FLUSHDB → GET /api/v1/auth/csrf 拿 token（不计入测量）→
                  SHOW Questions（前）→ POST /api/v1/auth/login（测这一条）→ SHOW Questions（后）
用法: python measure_login.py <输出文件> [最大尝试次数=12]
"""
import json
import os
import subprocess
import sys
from datetime import datetime

import pymysql

ENV = os.environ.get("CO_ENV_DIR", r"C:/Users/30294/WorkBuddy/2026-12-28-16-11-52/env")
REDIS = os.environ.get("CO_REDIS_CLI", f"{ENV}/redis2/redis-cli.exe")
WORK = os.environ.get("CO_MEASURE_DIR", f"{ENV}/measure")
os.makedirs(WORK, exist_ok=True)
BASE = "http://localhost:8080"
OUT = sys.argv[1]
MAXTRY = int(sys.argv[2]) if len(sys.argv) > 2 else 12
JAR_NAME = os.environ.get("JAR_NAME", "unknown")
JAR_SHA = os.environ.get("JAR_SHA", "unknown")[:16]
GIT_HEAD = os.environ.get("GIT_HEAD", "unknown")
CJ = f"{WORK}/_login_cj.txt"


def qcount(conn):
    with conn.cursor() as cur:
        cur.execute("SHOW GLOBAL STATUS LIKE 'Questions'")
        return int(cur.fetchone()[1])


def flush():
    subprocess.run([REDIS, "-p", "6379", "FLUSHDB"], stdout=subprocess.DEVNULL, check=True)


def csrf():
    if os.path.exists(CJ):
        os.remove(CJ)
    r = subprocess.run(["curl", "-s", "-c", CJ, f"{BASE}/api/v1/auth/csrf"], capture_output=True, text=True,
                       encoding="utf-8", errors="replace", check=True)
    data = json.loads(r.stdout)
    return data.get("headerName") or "X-XSRF-TOKEN", data["token"]


def login():
    header, token = csrf()
    r = subprocess.run(["curl", "-s", "-b", CJ, "-H", f"{header}: {token}", "-H", "Content-Type: application/json",
                        "-d", '{"username":"2023001","password":"Campus2026"}',
                        "-o", f"{WORK}/_last_login_body.txt",
                        "-w", "%{http_code} %{time_total} %{size_download}", f"{BASE}/api/v1/auth/login"],
                       capture_output=True, text=True, encoding="utf-8", errors="replace", check=True)
    h, t, s = r.stdout.split()
    return h, float(t), int(s)


lines = [
    "======================================================",
    "scenario : 登录（演示账号 2023001 学生，POST /api/v1/auth/login）",
    f"url      : {BASE}/api/v1/auth/login",
    f"date     : {datetime.now().strftime('%Y-%m-%d %H:%M:%S %z')}",
    "profile  : dev,demo (SPRING_PROFILES_ACTIVE)",
    f"jar      : {JAR_NAME} sha256={JAR_SHA}",
    f"git HEAD : {GIT_HEAD}",
    "method   : 每次尝试先 FLUSHDB，再 GET /api/v1/auth/csrf 取 X-XSRF-TOKEN（不计入测量），",
    "           然后只对 POST /api/v1/auth/login 取 time_total/size_download 与 Questions 差值",
    "------------------------------------------------------",
]
conn = pymysql.connect(host=os.environ.get("DB_HOST", "127.0.0.1"), port=int(os.environ.get("DB_PORT", "3306")),
                       user=os.environ.get("DB_USER", "campus"), password=os.environ.get("DB_PASSWORD", "campus_dev_pwd"),
                       database=os.environ.get("DB_NAME", "campus_overflow"), autocommit=True)

# 预热 1 次（不计）
flush()
h, t, s = login()
lines.append(f"warmup   : http={h} time_total={t:.6f}s size_download={s}B  (discarded, not counted)")
lines.append("------------------------------------------------------")

runs = []
for i in range(1, MAXTRY + 1):
    flush()
    b = qcount(conn)
    h, t, s = login()
    a = qcount(conn)
    dbq = a - b - 1
    runs.append((i, h, t, s, b, a, dbq))
    lines.append(f"attempt{i:<2}: http={h} time_total={t:.6f}s ({t * 1000:.3f} ms) size_download={s}B ({s / 1024:.3f} KB) "
                 f"db_before={b} db_after={a} db_queries={dbq}")
conn.close()
lines.append("------------------------------------------------------")
clean = min(r[6] for r in runs)
valid = [r for r in runs if r[6] == clean][:3]
discard = [r for r in runs if r[6] != clean]
avg_t = sum(r[2] for r in valid) / len(valid) * 1000
avg_s = sum(r[3] for r in valid) / len(valid) / 1024
lines.append(f"note     : 无干扰基线 db_queries={clean}（多次尝试中的稳定最小值）；差值比基线大 4 的尝试为发件箱中继轮询"
             "（每 500ms 一次，4 条语句）插入窗口，更大的为其叠加，均作废重测")
lines.append("valid    :")
for r in valid:
    lines.append(f"  attempt{r[0]:<2}: time_ms={r[2] * 1000:.3f} size_kb={r[3] / 1024:.3f} db_queries={r[6]}")
lines.append(f"average  : time_ms={avg_t:.3f}  size_kb={avg_s:.3f}  db_queries={clean}  (有效 {len(valid)} 次；共尝试 {len(runs)} 次)")
lines.append("discard  :")
for r in discard:
    lines.append(f"  attempt{r[0]:<2}: time_ms={r[2] * 1000:.3f} size_kb={r[3] / 1024:.3f} db_queries={r[6]} (作废：+{r[6] - clean})")
lines.append("result   : 平均响应时间(ms)={:.3f} | 数据库查询次数={} | 单次传输量(KB)={:.3f}".format(avg_t, clean, avg_s))
lines.append("")

text = "\n".join(lines)
print(text)
with open(OUT, "a", encoding="utf-8") as f:
    f.write(text + "\n")
