# -*- coding: utf-8 -*-
"""
论文第 5 章配图生成脚本。

数据来源：
  1) eval_batch_result.json —— 由 POST /api/eval/batch 真实跑出来的实验结果
  2) 测试集构成图使用 EvalController 内置测试集（12 题，6 种作物）
若 eval_batch_result.json 不存在或 code != 200，只生成方案图与测试集图。

用法：
  python make_figures.py
输出：同目录下 fig5-*.png（300dpi）
"""
import json
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import FancyBboxPatch, FancyArrowPatch

# ==================== 全局风格 ====================
plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
plt.rcParams["axes.unicode_minus"] = False
plt.rcParams["figure.dpi"] = 120
plt.rcParams["savefig.dpi"] = 300

GREEN = "#2E7D4F"
LIGHT_GREEN = "#8CC9A5"
GRAY = "#8A939C"
BLUE = "#3D6E9E"
ORANGE = "#C98A2E"
INK = "#243027"
LINE = "#D7E3DB"
BG = "#F5FAF7"

HERE = os.path.dirname(os.path.abspath(__file__))
DATA_FILE = os.path.join(HERE, "eval_batch_result.json")

# 内置测试集（与 EvalController.TEST_SET 一致）
TEST_SET = [
    ("玉米", "大斑病"), ("玉米", "南方锈病"), ("玉米", "纹枯病"),
    ("小麦", "条锈病"), ("小麦", "赤霉病"),
    ("苹果", "苹果树腐烂病"), ("苹果", "褐斑病"),
    ("梨", "梨锈病"),
    ("马铃薯", "晚疫病"), ("马铃薯", "环腐病"),
    ("番茄", "灰霉病"), ("番茄", "叶霉病"),
]


def box(ax, x, y, w, h, text, face=BG, edge=GREEN, size=10, bold=False):
    """画一个圆角流程框"""
    patch = FancyBboxPatch(
        (x, y), w, h,
        boxstyle="round,pad=0.012,rounding_size=0.03",
        linewidth=1.2, edgecolor=edge, facecolor=face, zorder=2,
    )
    ax.add_patch(patch)
    ax.text(x + w / 2, y + h / 2, text, ha="center", va="center",
            fontsize=size, color=INK, zorder=3,
            fontweight="bold" if bold else "normal", linespacing=1.5)


def arrow(ax, x1, y1, x2, y2, color=GREEN, connectionstyle=None):
    ax.add_patch(FancyArrowPatch(
        (x1, y1), (x2, y2),
        arrowstyle="-|>", mutation_scale=12,
        linewidth=1.2, color=color, zorder=1,
        connectionstyle=connectionstyle,
    ))


def fig_experiment_flow():
    """图 5-1 对比实验总体流程"""
    fig, ax = plt.subplots(figsize=(8.8, 5.0))
    ax.set_xlim(0, 10)
    ax.set_ylim(0, 6)
    ax.axis("off")

    box(ax, 0.3, 4.55, 1.8, 0.85, "测试集\n12 题 / 6 种作物", face="#E9F5EE", bold=True)
    box(ax, 2.6, 4.55, 1.7, 0.85, "同一道题\n（只描述症状）")
    arrow(ax, 2.1, 4.97, 2.6, 4.97)

    # 两组分支
    box(ax, 4.4, 5.15, 2.5, 0.8, "对照组：纯大模型\n无检索、无记忆", face="#F1F3F5", edge=GRAY)
    box(ax, 4.4, 3.95, 2.5, 0.8, "实验组：大模型 + RAG\n检索 top-k 片段后作答",
        face="#E9F5EE", edge=GREEN)
    arrow(ax, 4.3, 4.97, 4.4, 5.5, color=GRAY)
    arrow(ax, 4.3, 4.9, 4.4, 4.35)

    box(ax, 7.2, 5.15, 1.9, 0.8, "回答 A\n（参数化知识）", face="#F1F3F5", edge=GRAY)
    box(ax, 7.2, 3.95, 1.9, 0.8, "回答 B\n（知识库依据）", face="#E9F5EE")
    arrow(ax, 6.9, 5.55, 7.2, 5.55, color=GRAY)
    arrow(ax, 6.9, 4.35, 7.2, 4.35)

    # 判分框放在两版回答正下方；回答 A 的箭头从右侧绕开回答 B，避免穿框
    box(ax, 6.3, 1.35, 3.6, 1.5,
        "自动判分\n① 回答是否出现标准病害名\n② 检索片段是否命中标准病害名\n③ 两组答题耗时（ms）",
        face="#FFFFFF", edge=BLUE, size=9)
    arrow(ax, 9.1, 5.55, 9.6, 2.85, color=GRAY,
          connectionstyle="angle,angleA=0,angleB=90,rad=0")
    arrow(ax, 8.25, 3.95, 8.25, 2.85)

    # 汇总框放左下，判分结果向左汇总
    box(ax, 0.4, 1.5, 5.4, 1.15,
        "汇总指标\n纯 LLM 命中率 / RAG 命中率 / 检索命中率 / 平均耗时",
        face="#FFF8EA", edge=ORANGE, size=10)
    arrow(ax, 6.3, 2.1, 5.8, 2.1, color=ORANGE)

    ax.text(0.3, 0.45, "唯一变量：是否挂载 RAG 检索；两组使用同一模型与相同 temperature",
            fontsize=9, color=GRAY)
    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-1-experiment-flow.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def fig_rag_pipeline():
    """图 5-2 RAG 问答链路"""
    fig, ax = plt.subplots(figsize=(8.8, 5.6))
    ax.set_xlim(0, 10)
    ax.set_ylim(0, 6.9)
    ax.axis("off")

    # 第一行：提问 → 改写 → 检索 → 过滤
    box(ax, 0.3, 4.9, 1.8, 0.85, "用户提问\n（症状描述）", face="#E9F5EE", bold=True)
    box(ax, 2.4, 4.9, 2.0, 0.85, "多查询改写\nMultiQueryExpander")
    box(ax, 4.7, 4.9, 2.0, 0.85, "向量检索\nMilvus / pest_kb", face="#E9F5EE")
    box(ax, 7.1, 4.9, 2.3, 0.85, "相似度过滤\ntop-6，阈值 0.3")

    # 知识库文件在检索框正上方，箭头垂直向下，不与任何框重叠
    box(ax, 4.45, 6.05, 2.2, 0.5, "知识库 resources/kb/ 目录",
        face="#FFF8EA", edge=ORANGE, size=9)

    # 第二行：上下文拼接 ← 过滤；提示词 ← 上下文；大模型 ← 提示词；回答 ← 大模型
    box(ax, 7.1, 3.3, 2.3, 0.85, "上下文拼接\n【上下文资料】")
    box(ax, 4.4, 3.3, 2.2, 0.85, "系统提示词 pest\n（约束只依据资料）", face="#FFFFFF", edge=BLUE)
    box(ax, 4.4, 1.7, 2.2, 0.9, "大模型生成\nqwen3-vl-plus", face="#E9F5EE", bold=True)
    box(ax, 7.1, 1.7, 2.3, 0.9, "带出处的回答\n症状 / 规律 / 防治【资料n】")

    arrow(ax, 2.1, 5.32, 2.4, 5.32)
    arrow(ax, 4.4, 5.32, 4.7, 5.32)
    arrow(ax, 6.7, 5.32, 7.1, 5.32)
    arrow(ax, 5.55, 6.05, 5.55, 5.75, color=ORANGE)
    arrow(ax, 8.25, 4.9, 8.25, 4.15)
    arrow(ax, 7.1, 3.72, 6.6, 3.72, color=BLUE)
    arrow(ax, 5.5, 3.3, 5.5, 2.6)
    arrow(ax, 6.6, 2.15, 7.1, 2.15)

    ax.text(0.3, 0.95, "检索增强的核心：先找资料，再让模型基于资料作答，从源头抑制无依据的编造。",
            fontsize=10, color=INK)
    ax.text(0.3, 0.5, "回答中的【资料n】与检索片段一一对应，可回溯到知识库原文。",
            fontsize=9, color=GRAY)
    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-2-rag-pipeline.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def fig_testset_distribution():
    """图 5-3 测试集作物构成"""
    crops = [c for c, _ in TEST_SET]
    order = ["玉米", "小麦", "苹果", "梨", "马铃薯", "番茄"]
    counts = [crops.count(c) for c in order]

    fig, ax = plt.subplots(figsize=(7.2, 3.8))
    bars = ax.bar(order, counts, width=0.55, color=GREEN, edgecolor="white")
    for b, v in zip(bars, counts):
        ax.text(b.get_x() + b.get_width() / 2, v + 0.06, str(v),
                ha="center", va="bottom", fontsize=11, color=INK)
    ax.set_ylabel("测试题数量", fontsize=11)
    ax.set_ylim(0, max(counts) + 0.9)
    ax.set_title("实验测试集的作物构成（共 12 题）", fontsize=12, color=INK, pad=10)
    ax.spines[["top", "right"]].set_visible(False)
    ax.grid(axis="y", linestyle="--", linewidth=0.6, color=LINE)
    ax.set_axisbelow(True)
    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-3-testset-distribution.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def load_data():
    if not os.path.exists(DATA_FILE):
        return None
    with open(DATA_FILE, "r", encoding="utf-8-sig") as f:
        payload = json.load(f)
    if payload.get("code") != 200 or not payload.get("data"):
        return None
    data = payload["data"]
    if not data.get("rows"):
        return None
    return data


def fig_hit_rate(summary):
    """图 5-4 命中率对比"""
    labels = ["纯大模型", "大模型 + RAG", "检索环节"]
    values = [summary["pureKeywordHitRate"], summary["ragKeywordHitRate"],
              summary["retrievalHitRate"]]
    colors = [GRAY, GREEN, BLUE]

    fig, ax = plt.subplots(figsize=(6.6, 4.2))
    bars = ax.bar(labels, values, width=0.5, color=colors, edgecolor="white")
    for b, v in zip(bars, values):
        ax.text(b.get_x() + b.get_width() / 2, v + 1.5, f"{v:.1f}%",
                ha="center", va="bottom", fontsize=12, fontweight="bold", color=INK)
    ax.set_ylim(0, 110)
    ax.set_ylabel("命中率（%）", fontsize=11)
    ax.set_title(f"两组回答命中率与检索命中率对比（{summary['total']} 题）",
                 fontsize=12, color=INK, pad=10)
    ax.spines[["top", "right"]].set_visible(False)
    ax.grid(axis="y", linestyle="--", linewidth=0.6, color=LINE)
    ax.set_axisbelow(True)
    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-4-hit-rate.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def fig_latency(summary, rows):
    """图 5-5 平均耗时与逐题耗时"""
    fig, axes = plt.subplots(1, 2, figsize=(10.4, 4.2),
                             gridspec_kw={"width_ratios": [1, 1.9]})

    ax = axes[0]
    labels = ["纯大模型", "大模型 + RAG"]
    values = [summary["avgPureMs"], summary["avgRagMs"]]
    bars = ax.bar(labels, values, width=0.45, color=[GRAY, GREEN], edgecolor="white")
    for b, v in zip(bars, values):
        ax.text(b.get_x() + b.get_width() / 2, v + max(values) * 0.02, f"{v}ms",
                ha="center", va="bottom", fontsize=11, color=INK)
    ax.set_ylim(0, max(values) * 1.22)
    ax.set_ylabel("平均耗时（ms）", fontsize=11)
    ax.set_title("平均响应耗时", fontsize=11.5, color=INK)
    ax.spines[["top", "right"]].set_visible(False)
    ax.grid(axis="y", linestyle="--", linewidth=0.6, color=LINE)
    ax.set_axisbelow(True)

    ax = axes[1]
    idx = [r["index"] for r in rows]
    pure = [r["pureLlm"]["ms"] for r in rows]
    rag = [r["rag"]["ms"] for r in rows]
    ax.plot(idx, pure, marker="o", markersize=4, linewidth=1.5, color=GRAY, label="纯大模型")
    ax.plot(idx, rag, marker="s", markersize=4, linewidth=1.5, color=GREEN, label="大模型 + RAG")
    ax.set_xlabel("测试题序号", fontsize=11)
    ax.set_ylabel("耗时（ms）", fontsize=11)
    ax.set_title("逐题响应耗时", fontsize=11.5, color=INK)
    ax.set_xticks(idx)
    ax.spines[["top", "right"]].set_visible(False)
    ax.grid(axis="y", linestyle="--", linewidth=0.6, color=LINE)
    ax.set_axisbelow(True)
    ax.legend(frameon=False, fontsize=9)

    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-5-latency.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def fig_per_question(rows):
    """图 5-6 逐题命中情况矩阵"""
    metrics = ["纯大模型命中", "RAG 命中", "检索命中"]
    matrix = []
    for r in rows:
        matrix.append([
            1 if r["pureLlm"]["keywordHit"] else 0,
            1 if r["rag"]["keywordHit"] else 0,
            1 if r["rag"]["retrievalHit"] else 0,
        ])
    # 矩阵转置，让每行是一个指标、每列是一道题
    data = [[matrix[i][j] for i in range(len(matrix))] for j in range(3)]

    fig, ax = plt.subplots(figsize=(9.6, 3.4))
    ax.imshow(data, cmap=matplotlib.colors.ListedColormap(["#F1F3F5", GREEN]),
              aspect="auto", vmin=0, vmax=1)
    ax.set_yticks(range(3))
    ax.set_yticklabels(metrics, fontsize=10.5)
    ax.set_xticks(range(len(rows)))
    ax.set_xticklabels([f"{r['index']}\n{r['crop']}" for r in rows], fontsize=8.5)
    for j in range(3):
        for i in range(len(rows)):
            ax.text(i, j, "1" if data[j][i] else "0",
                    ha="center", va="center", fontsize=12,
                    color="white" if data[j][i] else GRAY)
    ax.set_title("逐题判分结果（1 命中 / 0 未命中）", fontsize=12, color=INK, pad=10)
    ax.set_xticks([x - 0.5 for x in range(1, len(rows))], minor=True)
    ax.set_yticks([y - 0.5 for y in range(1, 3)], minor=True)
    ax.grid(which="minor", color="white", linewidth=2)
    ax.tick_params(which="minor", length=0)
    fig.tight_layout()
    fig.savefig(os.path.join(HERE, "fig5-6-per-question.png"),
                bbox_inches="tight", facecolor="white")
    plt.close(fig)


def main():
    fig_experiment_flow()
    fig_rag_pipeline()
    fig_testset_distribution()

    data = load_data()
    if not data:
        print("未找到有效实验数据，只生成图 5-1 ~ 5-3；跑完 /api/eval/batch 后重试可生成数据图。")
        return

    summary = data["summary"]
    rows = data["rows"]
    fig_hit_rate(summary)
    fig_latency(summary, rows)
    fig_per_question(rows)
    print("已生成 6 张图：")
    for name in sorted(f for f in os.listdir(HERE) if f.startswith("fig5-")):
        print("  " + name)
    print("summary =", json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    main()
