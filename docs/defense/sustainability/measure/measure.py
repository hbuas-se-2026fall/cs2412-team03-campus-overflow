#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""场景测量脚本（统一口径 v1.0，单连接精确计数版）

用法: python measure.py <场景名> <URL> <输出文件> [最大尝试次数=12]

口径：
  * 预热 1 次（不计）→ 正式 3 次有效结果
  * 每次请求（含预热）前 redis FLUSHDB
  * 响应时间 = curl %{time_total} × 1000 (ms)
  * 单次传输量 = curl %{size_download} / 1024 (KB)
  * 数据库查询次数 = 同一连接上 SHOW GLOBAL STATUS LIKE 'Questions' 前后差值 − 1（减掉后一次 SHOW 自己）
  * 干扰剔除：OutboxRelay 每 500ms 轮询一次发件箱（SET autocommit=0 / SELECT outbox_event / COMMIT / SET autocommit=1，共 4 条），
    恰好落在测量窗口内会让差值 +4；取多次尝试中的稳定最小值作为无干扰值，前 3 次等于该值的尝试为有效结果。
"""
import os
import subprocess
import sys
import time
from datetime import datetime

import pymysql

ENV = os.environ.get("CO_ENV_DIR", r"C:/Users/30294/WorkBuddy/2026-12-28-16-11-52/env")
REDIS = os.environ.get("CO_REDIS_CLI", f"{ENV}/redis2/redis-cli.exe")
CURL = "curl"
OUT_DIR = os.environ.get("CO_MEASURE_DIR", f"{ENV}/measure")
os.makedirs(OUT_DIR, exist_ok=True)

TAG = sys.argv[1]
URL = sys.argv[2]
OUT = sys.argv[3]
MAXTRY = int(sys.argv[4]) if len(sys.argv) > 4 else 12

JAR_NAME = os.environ.get("JAR_NAME", "unknown")
JAR_SHA = os.environ.get("JAR_SHA", "unknown")[:16]
GIT_HEAD = os.environ.get("GIT_HEAD", "unknown")


def qcount(conn):
    with conn.cursor() as cur:
        cur.execute("SHOW GLOBAL STATUS LIKE 'Questions'")
        return int(cur.fetchone()[1])


def flush(conn_redis):
    subprocess.run([REDIS, "-p", "6379", "FLUSHDB"], stdout=subprocess.DEVNULL, check=True)


def request():
    body = f"{OUT_DIR}/_last_body.txt"
    r = subprocess.run(
        [CURL, "-s", "-o", body, "-w", "%{http_code} %{time_total} %{size_download}", URL],
        capture_output=True, text=True, encoding="utf-8", errors="replace", check=True)
    http, tt, sz = r.stdout.split()
    return http, float(tt), int(sz)


def main():
    lines = []
    lines.append("======================================================")
    lines.append(f"scenario : {TAG}")
    lines.append(f"url      : {URL}")
    lines.append(f"date     : {datetime.now().strftime('%Y-%m-%d %H:%M:%S %z')}")
    lines.append("profile  : dev,demo (SPRING_PROFILES_ACTIVE)")
    lines.append(f"jar      : {JAR_NAME} sha256={JAR_SHA}")
    lines.append(f"git HEAD : {GIT_HEAD}")
    lines.append("jdk      : " + subprocess.run(["java", "-version"], capture_output=True, text=True, encoding="utf-8", errors="replace").stderr.splitlines()[0])
    lines.append("host     : AMD Ryzen 9 7845HX (12C/24T) / 16 GB / 1 TB NVMe / Windows 11")
    lines.append("------------------------------------------------------")

    conn = pymysql.connect(host=os.environ.get("DB_HOST", "127.0.0.1"), port=int(os.environ.get("DB_PORT", "3306")),
                           user=os.environ.get("DB_USER", "campus"), password=os.environ.get("DB_PASSWORD", "campus_dev_pwd"),
                           database=os.environ.get("DB_NAME", "campus_overflow"), autocommit=True)
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT VERSION()")
            ver = cur.fetchone()[0]
            cur.execute("SELECT COUNT(*) FROM id_user")
            users = cur.fetchone()[0]
            cur.execute("SELECT COUNT(*) FROM qa_question")
            qs = cur.fetchone()[0]
            cur.execute("SELECT COUNT(*) FROM qa_answer")
            ans = cur.fetchone()[0]
        redis_ver = subprocess.run([REDIS, "-p", "6379", "INFO", "server"], capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
        redis_ver = next((x.strip() for x in redis_ver.splitlines() if x.startswith("redis_version")), "?")
        lines.append(f"mysql    : {ver} (users={users}, questions={qs}, answers={ans})")
        lines.append(f"redis    : {redis_ver}")
        lines.append("------------------------------------------------------")

        # 预热 1 次（不计）
        flush(conn)
        http, tt, sz = request()
        lines.append(f"warmup   : http={http} time_total={tt:.6f}s size_download={sz}B  (discarded, not counted)")
        lines.append("------------------------------------------------------")

        runs = []
        for i in range(1, MAXTRY + 1):
            flush(conn)
            b = qcount(conn)
            http, tt, sz = request()
            a = qcount(conn)
            dbq = a - b - 1
            runs.append((i, http, tt, sz, b, a, dbq))
            lines.append(
                f"attempt{i:<2}: http={http} time_total={tt:.6f}s ({tt * 1000:.3f} ms) "
                f"size_download={sz}B ({sz / 1024:.3f} KB) db_before={b} db_after={a} db_queries={dbq}")
        lines.append("------------------------------------------------------")

        clean = min(r[6] for r in runs)
        valid = [r for r in runs if r[6] == clean][:3]
        if len(valid) < 3:
            lines.append(f"!! 有效结果不足 3 次（仅有 {len(valid)} 次 db_queries={clean}），请加大尝试次数重测")
        discard = [r for r in runs if r[6] != clean]
        avg_t = sum(r[2] for r in valid) / len(valid) * 1000
        avg_s = sum(r[3] for r in valid) / len(valid) / 1024
        lines.append(f"note     : 无干扰基线 db_queries={clean}（多次尝试中的稳定最小值）；"
                     f"比它多 4 的尝试判定为发件箱中继（每 500ms 一次，4 条语句）插入窗口，作废重测")
        lines.append("valid    :")
        for r in valid:
            lines.append(f"  attempt{r[0]:<2}: time_ms={r[2] * 1000:.3f} size_kb={r[3] / 1024:.3f} db_queries={r[6]}")
        lines.append(f"average  : time_ms={avg_t:.3f}  size_kb={avg_s:.3f}  db_queries={clean}  "
                     f"(有效 {len(valid)} 次；共尝试 {len(runs)} 次)")
        lines.append("discard  :")
        for r in discard:
            lines.append(f"  attempt{r[0]:<2}: time_ms={r[2] * 1000:.3f} size_kb={r[3] / 1024:.3f} db_queries={r[6]} (作废：+{r[6] - clean})")
        lines.append("result   : 平均响应时间(ms)={:.3f} | 数据库查询次数={} | 单次传输量(KB)={:.3f}".format(avg_t, clean, avg_s))
        lines.append("")
    finally:
        conn.close()

    text = "\n".join(lines)
    print(text)
    with open(OUT, "a", encoding="utf-8") as f:
        f.write(text + "\n")


if __name__ == "__main__":
    main()
