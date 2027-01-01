#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""重复采样（稳健性检验）：对同一 URL 连测 N 次，剔除中继干扰（db_queries 异常值）后统计响应时间分布。
用法: python stats.py <标题> <URL> <N> <输出文件>"""
import os
import subprocess
import statistics
import sys
from datetime import datetime

import pymysql

ENV = os.environ.get("CO_ENV_DIR", r"C:/Users/30294/WorkBuddy/2026-12-28-16-11-52/env")
TAG, URL, N, OUT = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4]
JAR_NAME = os.environ.get("JAR_NAME", "unknown")
JAR_SHA = os.environ.get("JAR_SHA", "unknown")[:16]


def qcount(conn):
    with conn.cursor() as cur:
        cur.execute("SHOW GLOBAL STATUS LIKE 'Questions'")
        return int(cur.fetchone()[1])


def curl_once():
    r = subprocess.run(["curl", "-s", "-o", os.devnull, "-w", "%{http_code} %{time_total} %{size_download}", URL],
                       capture_output=True, text=True, encoding="utf-8", errors="replace", check=True)
    h, t, s = r.stdout.split()
    return h, float(t) * 1000, int(s)


conn = pymysql.connect(host=os.environ.get("DB_HOST", "127.0.0.1"), port=int(os.environ.get("DB_PORT", "3306")),
                       user=os.environ.get("DB_USER", "campus"), password=os.environ.get("DB_PASSWORD", "campus_dev_pwd"),
                       database=os.environ.get("DB_NAME", "campus_overflow"), autocommit=True)
# 预热
for _ in range(3):
    curl_once()
times = {}
sizes = set()
for i in range(N):
    b = qcount(conn)
    h, ms, sz = curl_once()
    a = qcount(conn)
    dbq = a - b - 1
    times.setdefault(dbq, []).append(ms)
    sizes.add(sz)
conn.close()

clean_key = min(times.keys())
clean = times[clean_key]
other = {k: v for k, v in times.items() if k != clean_key}
lines = [
    "======================================================",
    f"scenario : {TAG}（稳健性检验，重复采样）",
    f"url      : {URL}",
    f"date     : {datetime.now().strftime('%Y-%m-%d %H:%M:%S %z')}",
    f"jar      : {JAR_NAME} sha256={JAR_SHA}",
    "method   : 预热 3 次不计；随后连续 N 次，每次前后用同一连接读 SHOW GLOBAL STATUS LIKE 'Questions'，db_queries=后-前-1",
    f"N        : {N}",
    "------------------------------------------------------",
    f"采样分布 : 按 db_queries 分组 -> " + ", ".join(f"db_queries={k}: {len(v)} 次" for k, v in sorted(times.items())),
    f"有效样本 : db_queries={clean_key}（无定时任务插入） n={len(clean)}",
    f"  平均   : {statistics.mean(clean):.3f} ms",
    f"  中位数 : {statistics.median(clean):.3f} ms",
    f"  标准差 : {(statistics.stdev(clean) if len(clean) > 1 else 0):.3f} ms",
    f"  最小~最大 : {min(clean):.3f} ~ {max(clean):.3f} ms",
    f"  传输量 : {', '.join(str(s) for s in sizes)} B",
]
if other:
    lines.append("剔除样本 : " + "; ".join(f"db_queries={k}: {len(v)} 次（定时任务插入语句），均值 {statistics.mean(v):.3f} ms" for k, v in other.items()))
lines.append("")
text = "\n".join(lines)
print(text)
with open(OUT, "a", encoding="utf-8") as f:
    f.write(text + "\n")
