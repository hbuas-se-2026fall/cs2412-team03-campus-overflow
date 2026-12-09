#!/usr/bin/env python3
"""从 git 历史生成逐日提交序列，用于燃尽图取数复算。

与 generate-burndown.ps1 输出等价，供非 Windows 环境使用。

注意口径差异：本脚本统计「提交数」，Sprint 文档燃尽表统计「Issue 关闭数」。
两者不能互相替代，只用于交叉验证进度节奏。

用法:
    python generate-burndown.py                    # 默认 origin/develop
    python generate-burndown.py --branch HEAD --out x.csv
"""
import argparse
import csv
import subprocess
import sys
from datetime import datetime, timedelta
from pathlib import Path


def find_repo_root() -> Path:
    p = Path(__file__).resolve().parent
    for candidate in [p, *p.parents]:
        if (candidate / ".git").exists():
            return candidate
    sys.exit("未找到 .git，无法定位仓库根目录。")


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--branch", default="origin/develop")
    ap.add_argument("--out", default="burndown-commits.csv")
    ap.add_argument("--from", dest="since", default="")
    ap.add_argument("--to", dest="until", default="")
    args = ap.parse_args()

    root = find_repo_root()

    cmd = ["git", "log", "--no-merges", "--date=short", "--pretty=format:%ad", args.branch]
    if args.since:
        cmd.append(f"--since={args.since}")
    if args.until:
        cmd.append(f"--until={args.until}")

    res = subprocess.run(cmd, cwd=root, capture_output=True, text=True)
    if res.returncode != 0:
        sys.exit(f"git log 失败：{res.stderr.strip()}")

    counts: dict[str, int] = {}
    for d in res.stdout.splitlines():
        d = d.strip()
        if d:
            counts[d] = counts.get(d, 0) + 1

    if not counts:
        sys.exit("没有取到任何提交。")

    start = datetime.strptime(min(counts), "%Y-%m-%d")
    end = datetime.strptime(max(counts), "%Y-%m-%d")

    rows, total, cur = [], 0, start
    while cur <= end:
        key = cur.strftime("%Y-%m-%d")
        n = counts.get(key, 0)
        total += n
        rows.append({"date": key, "commits": n, "cumulative": total})
        cur += timedelta(days=1)

    out = root / args.out
    with open(out, "w", newline="", encoding="utf-8-sig") as fh:
        w = csv.DictWriter(fh, fieldnames=["date", "commits", "cumulative"])
        w.writeheader()
        w.writerows(rows)

    print()
    print(f"分支        : {args.branch}")
    print(f"日期范围    : {start:%Y-%m-%d} ~ {end:%Y-%m-%d}")
    print(f"非合并提交  : {total}")
    print(f"有提交的天数: {len(counts)} / {len(rows)}")
    print(f"输出文件    : {out}")
    print()

    gaps, run_start = [], None
    for r in rows:
        if r["commits"] == 0:
            if run_start is None:
                run_start = r["date"]
        elif run_start is not None:
            prev = (datetime.strptime(r["date"], "%Y-%m-%d") - timedelta(days=1))
            gaps.append(f"{run_start} ~ {prev:%Y-%m-%d}")
            run_start = None
    if run_start is not None:
        gaps.append(f"{run_start} ~ {end:%Y-%m-%d}")

    if gaps:
        print("空档段（连续无提交）：")
        for g in gaps:
            print(f"  - {g}")
    else:
        print("无空档段。")


if __name__ == "__main__":
    main()
