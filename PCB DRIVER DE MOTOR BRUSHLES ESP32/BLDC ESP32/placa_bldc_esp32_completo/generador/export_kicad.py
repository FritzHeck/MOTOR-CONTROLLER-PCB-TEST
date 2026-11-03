"""Exporta un .kicad_pcb (formato KiCad 7, abre en 7/8/9): huellas colocadas, nets asignadas, contorno
Edge.Cuts y agujeros M3. Sin pistas: KiCad muestra la ratsnest y puedes rutear a mano o con Freerouting."""
import importlib
import os
import uuid

B = importlib.import_module(os.environ.get("PCB_MODULE", "bldc_board"))  # modulo de la placa a exportar
FP_LIB = getattr(B, "FP_LIB", "BLDC_ESP32")

OX, OY = 60.0, 40.0   # desplazamiento de la placa dentro de la hoja A4 de KiCad

LAYERS = """(layers
    (0 "F.Cu" signal) (31 "B.Cu" signal)
    (32 "B.Adhes" user "B.Adhesive") (33 "F.Adhes" user "F.Adhesive")
    (34 "B.Paste" user) (35 "F.Paste" user)
    (36 "B.SilkS" user "B.Silkscreen") (37 "F.SilkS" user "F.Silkscreen")
    (38 "B.Mask" user) (39 "F.Mask" user)
    (40 "Dwgs.User" user "User.Drawings") (41 "Cmts.User" user "User.Comments")
    (42 "Eco1.User" user "User.Eco1") (43 "Eco2.User" user "User.Eco2")
    (44 "Edge.Cuts" user) (45 "Margin" user)
    (46 "B.CrtYd" user "B.Courtyard") (47 "F.CrtYd" user "F.Courtyard")
    (48 "B.Fab" user) (49 "F.Fab" user)
  )"""


def _k(x, y):
    return (round(x + OX, 4), round(B.BOARD_H - y + OY, 4))


def _line(a, b, layer, w):
    return (f'(fp_line (start {a[0]:.4f} {a[1]:.4f}) (end {b[0]:.4f} {b[1]:.4f}) '
            f'(stroke (width {w}) (type solid)) (layer "{layer}"))')


def _rect_lines(x0, y0, x1, y1, layer, w):
    pts = [(x0, y0), (x1, y0), (x1, y1), (x0, y1)]
    return [_line(pts[i], pts[(i + 1) % 4], layer, w) for i in range(4)]


def export_kicad(path, res=None, gnd_clearance=0.4):
    nets = sorted({pad["net"] for p in B.PARTS for pad in p.pads() if pad["net"]})
    nid = {n: i + 1 for i, n in enumerate(nets)}
    o = ['(kicad_pcb (version 20221018) (generator pcbnew)', '  (general (thickness 1.6))',
         '  (paper "A4")', "  " + LAYERS, '  (setup (pad_to_mask_clearance 0))', '  (net 0 "")']
    o += [f'  (net {nid[n]} "{n}")' for n in nets]
    for p in B.PARTS:
        cx, cy = _k(p.x, p.y)
        x0, y0, x1, y1 = p.court()
        # caja local (relativa al centro, y invertida porque KiCad tiene y hacia abajo)
        lx0, lx1 = x0 - p.x, x1 - p.x
        ly0, ly1 = -(y1 - p.y), -(y0 - p.y)
        fp = [f'  (footprint "{FP_LIB}:{p.fp}" (layer "F.Cu") (tstamp {uuid.uuid4()})',
              f'    (at {cx:.4f} {cy:.4f})', '    (attr through_hole)',
              f'    (fp_text reference "{p.ref}" (at 0 {ly0 - 1.2:.3f}) (layer "F.SilkS") '
              f'(effects (font (size 1 1) (thickness 0.15))))',
              f'    (fp_text value "{p.value}" (at 0 {ly1 + 1.2:.3f}) (layer "F.Fab") '
              f'(effects (font (size 1 1) (thickness 0.15))))']
        fp += ["    " + s for s in _rect_lines(lx0, ly0, lx1, ly1, "F.CrtYd", 0.05)]
        bb = p.body()
        if p.kind == "ESP":
            fp += ["    " + s for s in _rect_lines(lx0, ly0, lx1, ly1, "F.SilkS", 0.15)]
        elif bb:
            bx0, by0, bx1, by1 = bb[0] - p.x, -(bb[3] - p.y), bb[2] - p.x, -(bb[1] - p.y)
            fp += ["    " + s for s in _rect_lines(bx0, by0, bx1, by1, "F.SilkS", 0.15)]
            tab = p.tab_line()
            if tab:
                a = (tab[0][0] - p.x, -(tab[0][1] - p.y))
                b = (tab[1][0] - p.x, -(tab[1][1] - p.y))
                fp.append("    " + _line(a, b, "F.SilkS", 0.6))
        for pad in p.pads():
            px, py = pad["x"] - p.x, -(pad["y"] - p.y)
            if pad["shape"] == "np":
                fp.append(f'    (pad "{pad["name"]}" np_thru_hole circle (at {px:.4f} {py:.4f}) '
                          f'(size {pad["d"]} {pad["d"]}) (drill {pad["drill"]}) (layers "*.Cu" "*.Mask"))')
                continue
            net = f' (net {nid[pad["net"]]} "{pad["net"]}")' if pad["net"] else ""
            fp.append(f'    (pad "{pad["name"]}" thru_hole {pad["shape"]} (at {px:.4f} {py:.4f}) '
                      f'(size {pad["d"]} {pad["d"]}) (drill {pad["drill"]}) (layers "*.Cu" "*.Mask"){net})')
        fp.append("  )")
        o += fp
    for title, (kx0, ky0, kx1, ky1) in getattr(B, "KEEPOUTS", []):
        pts = [_k(kx0, ky0), _k(kx1, ky0), _k(kx1, ky1), _k(kx0, ky1)]
        for i in range(4):
            a, b = pts[i], pts[(i + 1) % 4]
            o.append(f'  (gr_line (start {a[0]:.4f} {a[1]:.4f}) (end {b[0]:.4f} {b[1]:.4f}) '
                     f'(stroke (width 0.15) (type default)) (layer "Dwgs.User") (tstamp {uuid.uuid4()}))')
        tx, ty = _k((kx0 + kx1) / 2, (ky0 + ky1) / 2)
        o.append(f'  (gr_text "{title}" (at {tx:.4f} {ty:.4f}) (layer "Dwgs.User") (tstamp {uuid.uuid4()}) '
                 f'(effects (font (size 1 1) (thickness 0.15))))')
    c = [_k(0, 0), _k(B.BOARD_W, 0), _k(B.BOARD_W, B.BOARD_H), _k(0, B.BOARD_H)]
    for i in range(4):
        a, b = c[i], c[(i + 1) % 4]
        o.append(f'  (gr_line (start {a[0]:.4f} {a[1]:.4f}) (end {b[0]:.4f} {b[1]:.4f}) '
                 f'(stroke (width 0.1) (type default)) (layer "Edge.Cuts") (tstamp {uuid.uuid4()}))')
    if res is not None:
        for (net, l, x1, y1, x2, y2, w) in res.segments:
            n = net.split("#")[0]
            a, b = _k(x1, y1), _k(x2, y2)
            o.append(f'  (segment (start {a[0]:.4f} {a[1]:.4f}) (end {b[0]:.4f} {b[1]:.4f}) (width {w}) '
                     f'(layer "{"F.Cu" if l == 0 else "B.Cu"}") (net {nid[n]}) (tstamp {uuid.uuid4()}))')
        for (net, x, y) in res.vias:
            n = net.split("#")[0]
            a = _k(x, y)
            o.append(f'  (via (at {a[0]:.4f} {a[1]:.4f}) (size {res.via_d}) (drill {res.via_drill}) '
                     f'(layers "F.Cu" "B.Cu") (net {nid[n]}) (tstamp {uuid.uuid4()}))')
        if "GND" in nid:
            e = 0.5                                         # el relleno queda a 0.5 mm del borde
            outline = [_k(e, e), _k(B.BOARD_W - e, e), _k(B.BOARD_W - e, B.BOARD_H - e), _k(e, B.BOARD_H - e)]
            pts = " ".join(f"(xy {p[0]:.4f} {p[1]:.4f})" for p in outline)
            for layer in ("F.Cu", "B.Cu"):
                o.append(f'  (zone (net {nid["GND"]}) (net_name "GND") (layer "{layer}") (tstamp {uuid.uuid4()}) '
                         f'(hatch edge 0.5) (connect_pads (clearance {gnd_clearance})) (min_thickness 0.25) '
                         f'(fill (thermal_gap 0.4) (thermal_bridge_width 0.7)) (polygon (pts {pts})))')
            for title, (kx0, ky0, kx1, ky1) in getattr(B, "KEEPOUTS", []):      # sin relleno superior bajo el disipador
                kp = " ".join(f"(xy {p[0]:.4f} {p[1]:.4f})" for p in
                              [_k(kx0 - 0.3, ky0 - 0.3), _k(kx1 + 0.3, ky0 - 0.3), _k(kx1 + 0.3, ky1 + 0.3), _k(kx0 - 0.3, ky1 + 0.3)])
                o.append(f'  (zone (net 0) (net_name "") (layer "F.Cu") (tstamp {uuid.uuid4()}) (name "{title}") '
                         f'(hatch edge 0.5) (connect_pads (clearance 0)) (min_thickness 0.25) '
                         f'(keepout (tracks allowed) (vias allowed) (pads allowed) (copperpour not_allowed) (footprints allowed)) '
                         f'(fill (thermal_gap 0.5) (thermal_bridge_width 0.5)) (polygon (pts {kp})))')
    o.append(")")
    with open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(o) + "\n")
