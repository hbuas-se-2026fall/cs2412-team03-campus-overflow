import csv
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

rows = list(csv.DictReader(open("docs/defense/D3-burndown-data.csv", encoding="utf-8")))
dates = [r["date"] for r in rows]
remaining = [int(r["remaining"]) for r in rows]

fig, ax = plt.subplots(figsize=(11, 4.6), dpi=160)
ax.plot(dates, remaining, marker="o", markersize=3, linewidth=1.6, color="#2563eb")
ax.plot([1, len(dates) - 1], [38, 0], linestyle="--", linewidth=1.2,
        color="#9ca3af", label="Ideal (linear, 38 -> 0)")
ax.legend(loc="upper right", fontsize=8)
ax.fill_between(range(len(dates)), remaining, alpha=0.12, color="#2563eb")
ax.set_title("Backlog Burndown - open issues remaining (2026-10-27 to 2026-12-07)")
ax.set_xlabel("Date (Asia/Shanghai)")
ax.set_ylabel("Open issues")
ax.set_xticks(range(0, len(dates), 4))
ax.set_xticklabels([dates[i] for i in range(0, len(dates), 4)], rotation=35, ha="left", fontsize=8)
ax.grid(True, axis="y", alpha=0.3)
ax.annotate("peak 38 (2026-10-28)", xy=(1, 38), xytext=(6, 36), fontsize=9,
            arrowprops=dict(arrowstyle="->", lw=0.8))
ax.annotate("6 remaining (2026-12-07)", xy=(len(dates) - 1, 6), xytext=(len(dates) - 12, 14), fontsize=9,
            arrowprops=dict(arrowstyle="->", lw=0.8))
fig.tight_layout()
fig.savefig("docs/defense/D3-burndown.png")
print("saved docs/defense/D3-burndown.png")
