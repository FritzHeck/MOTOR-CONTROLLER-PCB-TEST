"""Exporta el resultado del ruteo: vista previa PNG, DXF (pistas como contornos) y KiCad (segmentos, vias, zona GND)."""
import importlib, math, os, uuid
import numpy as np
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Polygon, Circle, Rectangle

B = importlib.import_module(os.environ.get("PCB_MODULE", "bldc_board"))
TOP, BOT = "#d64545", "#3b7dd8"


def _capsule_poly(x1, y1, x2, y2, w, n=6):
    """Contorno de una pista con puntas redondas (lista de puntos)."""
    a = math.atan2(y2 - y1, x2 - x1)
    r = w / 2
    pts = []
    for k in range(n + 1):
        t = a - math.pi / 2 + math.pi * k / n
        pts.append((x2 + r * math.cos(t), y2 + r * math.sin(t)))
    for k in range(n + 1):
        t = a + math.pi / 2 + math.pi * k / n
        pts.append((x1 + r * math.cos(t), y1 + r * math.sin(t)))
    return pts


def render_png(path, res, pour=None, title="", show_labels=True, figw=16.0, crop=None, dpi=150):
    cw, ch = (B.BOARD_W + 6, B.BOARD_H + 8) if crop is None else (crop[2] - crop[0], crop[3] - crop[1])
    fig, ax = plt.subplots(figsize=(figw, figw * ch / cw + 0.8))
    ax.set_aspect("equal")
    ax.add_patch(Rectangle((0, 0), B.BOARD_W, B.BOARD_H, fc="#0f3d22", ec="#e5e7eb", lw=2))
    if pour is not None:
        ax.contourf(pour["X"], pour["Y"], pour["mask_bot"].astype(float), levels=[0.5, 1.5], colors=[BOT], alpha=0.30, zorder=1)
        ax.contourf(pour["X"], pour["Y"], pour["mask_top"].astype(float), levels=[0.5, 1.5], colors=[TOP], alpha=0.16, zorder=3)
    for title_k, (x0, y0, x1, y1) in getattr(B, "KEEPOUTS", []):
        ax.add_patch(Rectangle((x0, y0), x1 - x0, y1 - y0, fc="#f59e0b", ec="#fbbf24", lw=0.8, alpha=0.22, zorder=1))
        ax.text((x0 + x1) / 2, (y0 + y1) / 2, title_k, color="#fde68a", fontsize=6, ha="center", va="center", zorder=2, clip_on=True)
    for layer, col, z in ((1, BOT, 2), (0, TOP, 4)):
        for s in res.segments:
            if s[1] != layer:
                continue
            _, _, x1, y1, x2, y2, w = s
            ax.add_patch(Polygon(_capsule_poly(x1, y1, x2, y2, w), closed=True, fc=col, ec="none", alpha=0.88, zorder=z))
    for p in B.PARTS:
        x0, y0, x1, y1 = p.court()
        if p.kind == "MH":
            ax.add_patch(Circle((p.x, p.y), 3.2, fc="none", ec="#d1d5db", lw=0.6, ls="--", zorder=5))
        else:
            ax.add_patch(Rectangle((x0, y0), x1 - x0, y1 - y0, fc="none", ec="#d1d5db", lw=0.4, ls="--", zorder=5, alpha=0.6))
            bb = p.body()
            if bb:
                tab = p.tab_line()
                if tab:
                    ax.plot([tab[0][0], tab[1][0]], [tab[0][1], tab[1][1]], color="#f59e0b", lw=2.0, zorder=6)
            if show_labels:
                ax.text((x0 + x1) / 2, (y0 + y1) / 2, p.ref, color="white", ha="center", va="center", fontsize=4.2, zorder=9, alpha=0.9, clip_on=True)
        for pad in p.pads():
            r = pad["d"] / 2
            if pad["shape"] == "np":
                ax.add_patch(Circle((pad["x"], pad["y"]), pad["drill"] / 2, fc="black", ec="#d1d5db", zorder=7))
                continue
            if pad["shape"] == "rect":
                ax.add_patch(Rectangle((pad["x"] - r, pad["y"] - r), pad["d"], pad["d"], fc="#d4a017", ec="none", zorder=6))
            else:
                ax.add_patch(Circle((pad["x"], pad["y"]), r, fc="#d4a017", ec="none", zorder=6))
            ax.add_patch(Circle((pad["x"], pad["y"]), pad["drill"] / 2, fc="#0f3d22", ec="none", zorder=7))
    for (net, x, y) in res.vias:
        ax.add_patch(Circle((x, y), res.via_d / 2, fc="#e5e7eb", ec="#6b7280", lw=0.4, zorder=8))
        ax.add_patch(Circle((x, y), res.via_drill / 2, fc="#0f3d22", ec="none", zorder=9))
    for net, a in res.failed_lines if hasattr(res, "failed_lines") else []:
        pass
    if crop is None:
        ax.set_xlim(-2, B.BOARD_W + 2)
        ax.set_ylim(-2, B.BOARD_H + 2)
    else:
        ax.set_xlim(crop[0], crop[2])
        ax.set_ylim(crop[1], crop[3])
    ax.set_title(title or getattr(B, "TITLE", ""), fontsize=10)
    ax.legend(handles=[Rectangle((0, 0), 1, 1, fc=TOP, label="Capa superior (F.Cu)"),
                       Rectangle((0, 0), 1, 1, fc=BOT, label="Capa inferior (B.Cu)"),
                       Rectangle((0, 0), 1, 1, fc=BOT, alpha=0.30, label="Plano GND inferior"),
                       Rectangle((0, 0), 1, 1, fc=TOP, alpha=0.20, label="Plano GND superior")],
              loc="lower center", ncol=4, fontsize=8, bbox_to_anchor=(0.5, -0.07), frameon=False)
    if crop is None:
        fig.tight_layout()
    else:
        fig.subplots_adjust(left=0.05, right=0.99, top=0.95, bottom=0.10)
    fig.savefig(path, dpi=dpi)
    plt.close(fig)
