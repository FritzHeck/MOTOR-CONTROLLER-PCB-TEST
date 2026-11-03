"""Vista previa PNG, lista de materiales (BOM) y lista de conexiones."""
import csv
import importlib
import os
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Rectangle, Circle
B = importlib.import_module(os.environ.get("PCB_MODULE", "bldc_board"))  # modulo de la placa a exportar
from export_dxf import ratsnest


def export_png(path):
    fig_w = 14.0
    fig, ax = plt.subplots(figsize=(fig_w, fig_w * (B.BOARD_H + 12) / (B.BOARD_W + 6) + 0.9))
    ax.set_aspect("equal")
    ax.add_patch(Rectangle((0, 0), B.BOARD_W, B.BOARD_H, fc="#14532d", ec="#e5e7eb", lw=2))
    nets = B.nets_dict()
    for title, (bx0, by0, bx1, by1), side in B.BLOCKS:
        ax.add_patch(Rectangle((bx0, by0), bx1 - bx0, by1 - by0, fc="none", ec="#86efac", lw=1.0, ls=(0, (6, 3)), zorder=1))
        ax.text(bx0, B.BOARD_H + 0.8 if side == "top" else -0.8, title, color="#15803d", fontsize=9,
                fontweight="bold", va="bottom" if side == "top" else "top", zorder=6)
    net_colors = getattr(B, "NET_COLORS", {})
    for net, a, b in ratsnest(nets):
        col = net_colors.get(net, "#9ca3af" if net == "GND" else "#fde047")
        lw = 1.1 if net in net_colors else 0.6
        ax.plot([a[0], b[0]], [a[1], b[1]], color=col, lw=lw, alpha=0.85, zorder=2)
    for title, (kx0, ky0, kx1, ky1) in getattr(B, "KEEPOUTS", []):
        ax.add_patch(Rectangle((kx0, ky0), kx1 - kx0, ky1 - ky0, fc="#f59e0b", ec="#fbbf24", lw=1.0, alpha=0.30, zorder=1))
        ax.text((kx0 + kx1) / 2, (ky0 + ky1) / 2, title, color="#fde68a", fontsize=5.5, ha="center", va="center", zorder=5)
    for p in B.PARTS:
        x0, y0, x1, y1 = p.court()
        if p.kind == "ESP":
            ax.add_patch(Rectangle((x0, y0), x1 - x0, y1 - y0, fc="#1e3a8a", ec="#93c5fd", lw=1.2, alpha=0.45, zorder=1))
            ax.text((x0 + x1) / 2, (y0 + y1) / 2, "ESP32-DevKitC (38 pines)\nvista desde arriba\nUSB en el borde inferior",
                    color="white", ha="center", va="center", fontsize=9, zorder=5)
        elif p.kind == "MH":
            ax.add_patch(Circle((p.x, p.y), 3.2, fc="none", ec="#d1d5db", lw=0.6, ls="--", zorder=1))
        else:
            ax.add_patch(Rectangle((x0, y0), x1 - x0, y1 - y0, fc="none", ec="#d1d5db", lw=0.6, ls="--", zorder=1))
            bb = p.body()
            if bb:
                ax.add_patch(Rectangle((bb[0], bb[1]), bb[2] - bb[0], bb[3] - bb[1], fc="#9ca3af", ec="#e5e7eb",
                                       lw=0.8, alpha=0.55, zorder=2))
                tab = p.tab_line()
                if tab:
                    ax.plot([tab[0][0], tab[1][0]], [tab[0][1], tab[1][1]], color="#f59e0b", lw=2.2, zorder=4)
            ax.text((x0 + x1) / 2, y1 + 0.4, f"{p.ref}\n{p.value}", color="white", ha="center", va="bottom",
                    fontsize=getattr(B, "LABEL_FS", 6.5), zorder=5)
        for pad in p.pads():
            r = pad["d"] / 2
            if pad["shape"] == "np":
                ax.add_patch(Circle((pad["x"], pad["y"]), pad["drill"] / 2, fc="black", ec="#d1d5db", zorder=3))
                continue
            if pad["shape"] == "rect":
                ax.add_patch(Rectangle((pad["x"] - r, pad["y"] - r), pad["d"], pad["d"], fc="#d4a017", ec="none", zorder=3))
            else:
                ax.add_patch(Circle((pad["x"], pad["y"]), r, fc="#d4a017", ec="none", zorder=3))
            ax.add_patch(Circle((pad["x"], pad["y"]), pad["drill"] / 2, fc="#14532d", ec="none", zorder=4))
            if p.kind == "ESP" and pad["net"]:
                names = B.J2 if pad["name"].startswith("J2") else B.J3
                nm = names[int(pad["name"].split("-")[1]) - 1]
                left = pad["name"].startswith("J2")
                ax.text(pad["x"] + (1.6 if left else -1.6), pad["y"], nm, color="#fef08a", fontsize=6.5,
                        ha="left" if left else "right", va="center", zorder=6)
    ax.set_xlim(-3, B.BOARD_W + 3)
    ax.set_ylim(-5, B.BOARD_H + 5)
    ax.set_title(getattr(B, "TITLE", "Placa de control BLDC 24V con ESP32") +
                 f" - {B.BOARD_W:.0f} x {B.BOARD_H:.0f} mm (lineas = conexiones por rutear)", fontsize=10)
    ax.set_xlabel("mm")
    ax.grid(True, color="#ffffff", alpha=0.08, lw=0.4)
    fig.tight_layout()
    fig.savefig(path, dpi=170)
    plt.close(fig)


def export_bom(path):
    groups = {}
    for p in B.PARTS:
        if p.kind == "MH":
            continue
        groups.setdefault((p.value, p.fp), []).append(p)
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f)
        w.writerow(["Referencias", "Cantidad", "Valor", "Huella", "Notas"])
        for (val, fp), ps in sorted(groups.items(), key=lambda kv: kv[1][0].ref):
            notes = "; ".join(sorted({p.note for p in ps if p.note}))
            w.writerow([" ".join(p.ref for p in ps), len(ps), val, fp, notes])
        mh = [p.ref for p in B.PARTS if p.kind == "MH"]
        if mh:
            w.writerow([" ".join(mh), len(mh), "M3", "MountingHole_3.2mm_M3", "Agujeros de montaje"])


def export_nets(path):
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f)
        w.writerow(["Net", "Pines conectados"])
        for net, pins in sorted(B.nets_dict().items()):
            w.writerow([net, " ".join(f"{r}.{n}" for r, n, _, _ in pins)])
