"""Exporta la placa a DXF (R12, ASCII, unidades mm). Abre directo en FreeCAD, LibreCAD, Fusion, AutoCAD."""
import importlib
import math
import os

B = importlib.import_module(os.environ.get("PCB_MODULE", "bldc_board"))  # modulo de la placa a exportar

LAYERS = {  # nombre: color ACI
    "BORDE_PLACA": 7, "AGUJEROS_M3": 7, "ESP32_CUERPO": 3, "COURTYARD": 8,
    "PADS": 1, "TALADROS": 5, "REFERENCIAS": 2, "PINES_ESP32": 6, "RATSNEST": 4, "BLOQUES": 9,
    "CUERPO_PIEZA": 3, "LADO_DISIPADOR": 30, "DISIPADOR_KEEPOUT": 30,
    "PISTAS_SUPERIOR": 1, "PISTAS_INFERIOR": 5, "VIAS": 2, "VIAS_TALADRO": 5, "PLANO_GND_NOTA": 8,
}


def ratsnest(nets):
    """Arbol de expansion minima por net: lista de (net, (x1,y1), (x2,y2))."""
    segs = []
    for net, pins in nets.items():
        pts = [(x, y) for _, _, x, y in pins]
        if len(pts) < 2:
            continue
        done = {0}
        while len(done) < len(pts):
            best = None
            for i in done:
                for j in range(len(pts)):
                    if j not in done:
                        d = math.dist(pts[i], pts[j])
                        if best is None or d < best[0]:
                            best = (d, i, j)
            done.add(best[2])
            segs.append((net, pts[best[1]], pts[best[2]]))
    return segs


class Dxf:
    def __init__(self):
        self.e = []

    def line(self, layer, a, b):
        self.e += ["0", "LINE", "8", layer, "10", f"{a[0]:.4f}", "20", f"{a[1]:.4f}", "30", "0.0",
                   "11", f"{b[0]:.4f}", "21", f"{b[1]:.4f}", "31", "0.0"]

    def circle(self, layer, c, r):
        self.e += ["0", "CIRCLE", "8", layer, "10", f"{c[0]:.4f}", "20", f"{c[1]:.4f}", "30", "0.0",
                   "40", f"{r:.4f}"]

    def arc(self, layer, c, r, a0, a1):
        self.e += ["0", "ARC", "8", layer, "10", f"{c[0]:.4f}", "20", f"{c[1]:.4f}", "30", "0.0",
                   "40", f"{r:.4f}", "50", f"{a0 % 360:.3f}", "51", f"{a1 % 360:.3f}"]

    def track(self, layer, x1, y1, x2, y2, w):
        """Pista como contorno (dos lineas paralelas + dos arcos en las puntas)."""
        r = w / 2
        if math.hypot(x2 - x1, y2 - y1) < 1e-6:
            self.circle(layer, (x1, y1), r)
            return
        a = math.atan2(y2 - y1, x2 - x1)
        nx, ny = -math.sin(a) * r, math.cos(a) * r
        self.line(layer, (x1 + nx, y1 + ny), (x2 + nx, y2 + ny))
        self.line(layer, (x1 - nx, y1 - ny), (x2 - nx, y2 - ny))
        da = math.degrees(a)
        self.arc(layer, (x2, y2), r, da - 90, da + 90)
        self.arc(layer, (x1, y1), r, da + 90, da + 270)

    def text(self, layer, p, h, s, ang=0):
        self.e += ["0", "TEXT", "8", layer, "10", f"{p[0]:.4f}", "20", f"{p[1]:.4f}", "30", "0.0",
                   "40", f"{h:.3f}", "1", s, "50", f"{ang:.1f}"]

    def rect(self, layer, x0, y0, x1, y1):
        pts = [(x0, y0), (x1, y0), (x1, y1), (x0, y1)]
        for i in range(4):
            self.line(layer, pts[i], pts[(i + 1) % 4])

    def save(self, path):
        out = ["0", "SECTION", "2", "HEADER", "9", "$ACADVER", "1", "AC1009", "0", "ENDSEC",
               "0", "SECTION", "2", "TABLES",
               "0", "TABLE", "2", "LTYPE", "70", "1", "0", "LTYPE", "2", "CONTINUOUS", "70", "0",
               "3", "Solid line", "72", "65", "73", "0", "40", "0.0", "0", "ENDTAB",
               "0", "TABLE", "2", "LAYER", "70", str(len(LAYERS))]
        for name, col in LAYERS.items():
            out += ["0", "LAYER", "2", name, "70", "0", "62", str(col), "6", "CONTINUOUS"]
        out += ["0", "ENDTAB", "0", "ENDSEC", "0", "SECTION", "2", "ENTITIES"] + self.e + \
               ["0", "ENDSEC", "0", "EOF"]
        with open(path, "w", encoding="ascii", newline="\n") as f:
            f.write("\n".join(out) + "\n")


def export_dxf(path, res=None):
    d = Dxf()
    d.rect("BORDE_PLACA", 0, 0, B.BOARD_W, B.BOARD_H)
    for title, (bx0, by0, bx1, by1), side in B.BLOCKS:
        d.rect("BLOQUES", bx0, by0, bx1, by1)
        d.text("BLOQUES", (bx0, B.BOARD_H + 1.2 if side == "top" else -2.8), 1.6, title)
    for p in B.PARTS:
        if p.kind == "MH":
            d.circle("AGUJEROS_M3", (p.x, p.y), 1.6)
            d.circle("COURTYARD", (p.x, p.y), 3.2)
            d.text("REFERENCIAS", (p.x - 1.2, p.y - 0.5), 1.0, p.ref)
            continue
        x0, y0, x1, y1 = p.court()
        bb = p.body()
        if bb and p.kind == "ESP":
            d.rect("ESP32_CUERPO", *bb)
            d.text("REFERENCIAS", ((bb[0] + bb[2]) / 2 - 12, (bb[1] + bb[3]) / 2), 1.6, f"{p.ref} {p.value}")
            d.text("REFERENCIAS", ((bb[0] + bb[2]) / 2 - 8, bb[1] + 2), 1.2, "USB (borde inferior)")
        else:
            if bb:
                d.rect("CUERPO_PIEZA", *bb)
                tab = p.tab_line()
                if tab:
                    d.line("LADO_DISIPADOR", *tab)
            d.rect("COURTYARD", x0, y0, x1, y1)
            d.text("REFERENCIAS", (x0, y1 + 0.4), 1.0, f"{p.ref} {p.value}")
        for pad in p.pads():
            r = pad["d"] / 2
            c = (pad["x"], pad["y"])
            if pad["shape"] == "rect":
                d.rect("PADS", c[0] - r, c[1] - r, c[0] + r, c[1] + r)
            else:
                d.circle("PADS", c, r)
            d.circle("TALADROS", c, pad["drill"] / 2)
            if p.kind == "ESP" and pad["net"]:
                names = B.J2 if pad["name"].startswith("J2") else B.J3
                nm = names[int(pad["name"].split("-")[1]) - 1]
                left = pad["name"].startswith("J2")
                d.text("PINES_ESP32", (c[0] + 1.6 if left else c[0] - 1.6 - 0.45 * len(nm), c[1] - 0.3), 0.7, nm)
    for title, (kx0, ky0, kx1, ky1) in getattr(B, "KEEPOUTS", []):
        d.rect("DISIPADOR_KEEPOUT", kx0, ky0, kx1, ky1)
        d.text("DISIPADOR_KEEPOUT", (kx0, ky1 + 0.4), 1.0, title)
    if res is None:
        for net, a, b in ratsnest(B.nets_dict()):
            d.line("RATSNEST", a, b)
    else:
        for (net, l, x1, y1, x2, y2, w) in res.segments:
            d.track("PISTAS_SUPERIOR" if l == 0 else "PISTAS_INFERIOR", x1, y1, x2, y2, w)
        for (net, x, y) in res.vias:
            d.circle("VIAS", (x, y), res.via_d / 2)
            d.circle("VIAS_TALADRO", (x, y), res.via_drill / 2)
        d.text("PLANO_GND_NOTA", (1.0, -5.0), 1.2, "Plano de GND en F.Cu y B.Cu: se rellena en KiCad (zonas). No esta dibujado en este DXF")
    d.save(path)
