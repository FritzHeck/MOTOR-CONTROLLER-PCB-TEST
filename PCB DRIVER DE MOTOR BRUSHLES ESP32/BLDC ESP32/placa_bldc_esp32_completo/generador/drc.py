"""Verificaciones del ruteo (propias, sin dependencias externas):
  1. DRC-lite: distancia minima entre cobre de redes distintas (pads, pistas, vias) y al borde de la placa.
  2. Conectividad: todos los pads de cada red quedan unidos por pistas/vias/plano (comparado con la lista de conexiones).
  3. Plano de GND inferior: relleno por rejilla y comprobacion de que todos los pads GND caen en UNA sola isla."""
import math
from collections import defaultdict

import numpy as np
from scipy import ndimage

VIA_D = 0.9


def base(n):
    return n.split("#")[0] if n else n


# ------------------------------------------------------------------ geometria
def _pt_seg(px, py, ax, ay, bx, by):
    dx, dy = bx - ax, by - ay
    L2 = dx * dx + dy * dy
    t = 0.0 if L2 == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / L2))
    return math.hypot(px - (ax + t * dx), py - (ay + t * dy))


def _seg_seg(a, b):
    ax, ay, bx, by = a
    cx, cy, dx, dy = b
    d1 = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
    d2 = (bx - ax) * (dy - ay) - (by - ay) * (dx - ax)
    d3 = (dx - cx) * (ay - cy) - (dy - cy) * (ax - cx)
    d4 = (dx - cx) * (by - cy) - (dy - cy) * (bx - cx)
    if d1 * d2 < 0 and d3 * d4 < 0:
        return 0.0
    return min(_pt_seg(ax, ay, cx, cy, dx, dy), _pt_seg(bx, by, cx, cy, dx, dy),
               _pt_seg(cx, cy, ax, ay, bx, by), _pt_seg(dx, dy, ax, ay, bx, by))


def _pt_rect(px, py, r):
    x0, y0, x1, y1 = r
    return math.hypot(max(x0 - px, 0, px - x1), max(y0 - py, 0, py - y1))


def _seg_rect(s, r):
    ax, ay, bx, by = s
    x0, y0, x1, y1 = r
    # Liang-Barsky: el segmento cruza el rectangulo?
    t0, t1, dx, dy = 0.0, 1.0, bx - ax, by - ay
    for p, q in ((-dx, ax - x0), (dx, x1 - ax), (-dy, ay - y0), (dy, y1 - ay)):
        if p == 0:
            if q < 0:
                break
        else:
            t = q / p
            if p < 0:
                t0 = max(t0, t)
            else:
                t1 = min(t1, t)
    else:
        if t0 <= t1:
            return 0.0
    cs = [(x0, y0), (x1, y0), (x1, y1), (x0, y1)]
    return min(_pt_rect(ax, ay, r), _pt_rect(bx, by, r), *(_pt_seg(cx, cy, ax, ay, bx, by) for cx, cy in cs))


def gap(a, b):
    """Distancia libre entre dos formas ('disc',x,y,r) | ('rect',x0,y0,x1,y1) | ('cap',x1,y1,x2,y2,hw)."""
    ka, kb = a[0], b[0]
    if ka > kb:
        a, b, ka, kb = b, a, kb, ka
    # orden alfabetico: cap < disc < rect
    if ka == "cap" and kb == "cap":
        return _seg_seg(a[1:5], b[1:5]) - a[5] - b[5]
    if ka == "cap" and kb == "disc":
        return _pt_seg(b[1], b[2], *a[1:5]) - a[5] - b[3]
    if ka == "cap" and kb == "rect":
        return _seg_rect(a[1:5], b[1:5]) - a[5]
    if ka == "disc" and kb == "disc":
        return math.hypot(a[1] - b[1], a[2] - b[2]) - a[3] - b[3]
    if ka == "disc" and kb == "rect":
        return _pt_rect(a[1], a[2], b[1:5]) - a[3]
    # rect-rect
    dx = max(a[1] - b[3], b[1] - a[3], 0)
    dy = max(a[2] - b[4], b[2] - a[4], 0)
    return math.hypot(dx, dy)


def bbox(s):
    if s[0] == "disc":
        return (s[1] - s[3], s[2] - s[3], s[1] + s[3], s[2] + s[3])
    if s[0] == "rect":
        return s[1:5]
    return (min(s[1], s[3]) - s[5], min(s[2], s[4]) - s[5], max(s[1], s[3]) + s[5], max(s[2], s[4]) + s[5])


# ------------------------------------------------------------------ elementos de cobre
def elements(B, res):
    """Lista de (red, capa|'both', forma, etiqueta)."""
    out = []
    for p in B.PARTS:
        for pad in p.pads():
            if pad["shape"] == "np":
                continue
            net = pad["net"] or f"_NC_{p.ref}.{pad['name']}"
            if pad["shape"] == "rect":
                h = pad["d"] / 2
                sh = ("rect", pad["x"] - h, pad["y"] - h, pad["x"] + h, pad["y"] + h)
            else:
                sh = ("disc", pad["x"], pad["y"], pad["d"] / 2)
            out.append((net, "both", sh, f"{p.ref}.{pad['name']}"))
    for (net, l, x1, y1, x2, y2, w) in res.segments:
        out.append((base(net), l, ("cap", x1, y1, x2, y2, w / 2), f"pista {base(net)}"))
    for (net, x, y) in res.vias:
        out.append((base(net), "both", ("disc", x, y, res.via_d / 2), f"via {base(net)}"))
    return out


def check_clearance(B, res, min_gap=0.25, edge_min=0.3, log=print):
    els = elements(B, res)
    viol = []
    for layer in (0, 1):
        L = [e for e in els if e[1] in (layer, "both")]
        L.sort(key=lambda e: bbox(e[2])[0])
        bbs = [bbox(e[2]) for e in L]
        for i in range(len(L)):
            xi1 = bbs[i][2] + min_gap
            for j in range(i + 1, len(L)):
                if bbs[j][0] > xi1:
                    break
                if L[i][0] == L[j][0]:
                    continue
                if bbs[j][1] > bbs[i][3] + min_gap or bbs[j][3] < bbs[i][1] - min_gap:
                    continue
                g = gap(L[i][2], L[j][2])
                if g < min_gap - 1e-6:
                    viol.append((round(g, 3), layer, L[i][0], L[i][3], L[j][0], L[j][3],
                                 tuple(round(v, 1) for v in bbs[i][:2])))
    for (net, lay, sh, lab) in els:
        x0, y0, x1, y1 = bbox(sh)
        d = min(x0, y0, B.BOARD_W - x1, B.BOARD_H - y1)
        if d < edge_min - 1e-6:
            viol.append((round(d, 3), lay, net, lab, "borde", "", (round(x0, 1), round(y0, 1))))
    viol.sort()
    return viol


# ------------------------------------------------------------------ conectividad
def check_connectivity(B, res, tol=0.02):
    """Une elementos de la misma red que se tocan y comprueba que cada red queda en un solo grupo.
    GND se omite aqui (la une el plano; se verifica en check_pour)."""
    els = elements(B, res)
    bynet = defaultdict(list)
    for e in els:
        bynet[e[0]].append(e)
    problems = []
    for net, E in bynet.items():
        if net == "GND" or net.startswith("_NC_"):
            continue
        n = len(E)
        par = list(range(2 * n))                  # nodo 2k = capa 0, 2k+1 = capa 1

        def find(i):
            while par[i] != i:
                par[i] = par[par[i]]
                i = par[i]
            return i

        for k, e in enumerate(E):
            if e[1] == "both":
                par[find(2 * k)] = find(2 * k + 1)
        bbs = [bbox(e[2]) for e in E]
        for i in range(n):
            for j in range(i + 1, n):
                if bbs[i][0] > bbs[j][2] + tol or bbs[j][0] > bbs[i][2] + tol or bbs[i][1] > bbs[j][3] + tol or bbs[j][1] > bbs[i][3] + tol:
                    continue
                if gap(E[i][2], E[j][2]) <= tol:
                    for l in (0, 1):
                        if E[i][1] in (l, "both") and E[j][1] in (l, "both"):
                            par[find(2 * i + l)] = find(2 * j + l)
        pads = [k for k, e in enumerate(E) if "." in e[3] and not e[3].startswith(("pista", "via"))]
        roots = {find(2 * k) for k in pads}
        if len(roots) > 1:
            groups = defaultdict(list)
            for k in pads:
                groups[find(2 * k)].append(E[k][3])
            problems.append((net, sorted(groups.values(), key=len)))
    return problems


# ------------------------------------------------------------------ planos de GND (ambas capas) + vias de union
def _shape_dist(sh, X, Y):
    if sh[0] == "disc":
        return np.hypot(X - sh[1], Y - sh[2]) - sh[3]
    if sh[0] == "rect":
        return np.hypot(np.maximum(np.maximum(sh[1] - X, X - sh[3]), 0), np.maximum(np.maximum(sh[2] - Y, Y - sh[4]), 0))
    dx, dy = sh[3] - sh[1], sh[4] - sh[2]
    L2 = dx * dx + dy * dy
    t = np.clip(((X - sh[1]) * dx + (Y - sh[2]) * dy) / L2, 0, 1) if L2 > 0 else 0 * X
    return np.hypot(X - (sh[1] + t * dx), Y - (sh[2] + t * dy)) - sh[5]


def pour(B, res, pitch=0.1, clr=0.4, edge=0.5, hole_clr=0.6, stitch_pitch=1.5, net="GND", via_d=0.9):
    """Rellena GND en F.Cu y B.Cu (cobre salvo a `clr` de otras redes) y coloca las vias de union minimas para que
    todos los pads GND queden en un solo grupo. Devuelve dict con mascaras, vias nuevas y pads aislados."""
    NX, NY = int(B.BOARD_W / pitch) + 1, int(B.BOARD_H / pitch) + 1
    XX, YY = np.meshgrid(np.arange(NX) * pitch, np.arange(NY) * pitch)
    els = elements(B, res)
    free, labs, ncomp, gnd_pads = [], [], [], []
    for layer in (0, 1):
        f = (XX >= edge) & (XX <= B.BOARD_W - edge) & (YY >= edge) & (YY <= B.BOARD_H - edge)
        for (n, lay, sh, lab) in els:
            if lay not in (layer, "both"):
                continue
            if n == net:
                if layer == 0 and "." in lab and not lab.startswith(("pista", "via")):
                    gnd_pads.append((lab, sh))
                continue
            x0, y0, x1, y1 = bbox(sh)
            ix0, ix1 = max(0, int((x0 - clr) / pitch) - 1), min(NX - 1, int((x1 + clr) / pitch) + 1)
            iy0, iy1 = max(0, int((y0 - clr) / pitch) - 1), min(NY - 1, int((y1 + clr) / pitch) + 1)
            g = _shape_dist(sh, XX[iy0:iy1 + 1, ix0:ix1 + 1], YY[iy0:iy1 + 1, ix0:ix1 + 1])
            f[iy0:iy1 + 1, ix0:ix1 + 1] &= ~(g < clr)
        for p in B.PARTS:                                  # agujeros de montaje
            for pad in p.pads():
                if pad["shape"] == "np":
                    sh = ("disc", pad["x"], pad["y"], pad["d"] / 2)
                    x0, y0, x1, y1 = bbox(sh)
                    ix0, ix1 = max(0, int((x0 - hole_clr) / pitch) - 1), min(NX - 1, int((x1 + hole_clr) / pitch) + 1)
                    iy0, iy1 = max(0, int((y0 - hole_clr) / pitch) - 1), min(NY - 1, int((y1 + hole_clr) / pitch) + 1)
                    g = _shape_dist(sh, XX[iy0:iy1 + 1, ix0:ix1 + 1], YY[iy0:iy1 + 1, ix0:ix1 + 1])
                    f[iy0:iy1 + 1, ix0:ix1 + 1] &= ~(g < hole_clr)
        if layer == 0:                                     # bajo el disipador no hay cobre superior
            for (_, (kx0, ky0, kx1, ky1)) in getattr(B, "KEEPOUTS", []):
                f &= ~((XX > kx0 - 0.3) & (XX < kx1 + 0.3) & (YY > ky0 - 0.3) & (YY < ky1 + 0.3))
        lab, n = ndimage.label(f)
        free.append(f)
        labs.append(lab)
        ncomp.append(n)
    n0 = ncomp[0]
    par = list(range(n0 + ncomp[1] + 1))

    def find(i):
        while par[i] != i:
            par[i] = par[par[i]]
            i = par[i]
        return i

    def uni(a, b):
        par[find(a)] = find(b)

    def node(layer, v):
        return v if layer == 0 else n0 + v

    haspad = defaultdict(int)
    pad_nodes = {}
    for (name, sh) in gnd_pads:
        x0, y0, x1, y1 = bbox(sh)
        ix0, ix1 = max(0, int((x0 - 1) / pitch)), min(NX - 1, int((x1 + 1) / pitch) + 1)
        iy0, iy1 = max(0, int((y0 - 1) / pitch)), min(NY - 1, int((y1 + 1) / pitch) + 1)
        g = _shape_dist(sh, XX[iy0:iy1 + 1, ix0:ix1 + 1], YY[iy0:iy1 + 1, ix0:ix1 + 1])
        near = (g < 0.45) & (g > -0.05)
        ids = []
        for layer in (0, 1):
            sub = labs[layer][iy0:iy1 + 1, ix0:ix1 + 1]
            ids += [node(layer, int(v)) for v in np.unique(sub[near & (sub > 0)])]
        pad_nodes[name] = ids
        for a in ids[1:]:
            uni(ids[0], a)
    for name, ids in pad_nodes.items():
        if ids:
            haspad[find(ids[0])] += 1
    # vias de union
    vok = []
    for layer in (0, 1):
        vok.append(ndimage.distance_transform_edt(free[layer]) * pitch >= via_d / 2 + 0.05)
    padzone = np.zeros_like(vok[0])
    for (name, sh) in gnd_pads:
        x0, y0, x1, y1 = bbox(sh)
        ix0, ix1 = max(0, int((x0 - 1.2) / pitch)), min(NX - 1, int((x1 + 1.2) / pitch) + 1)
        iy0, iy1 = max(0, int((y0 - 1.2) / pitch)), min(NY - 1, int((y1 + 1.2) / pitch) + 1)
        g = _shape_dist(sh, XX[iy0:iy1 + 1, ix0:ix1 + 1], YY[iy0:iy1 + 1, ix0:ix1 + 1])
        padzone[iy0:iy1 + 1, ix0:ix1 + 1] |= g < 0.8
    cand = vok[0] & vok[1] & ~padzone & (labs[0] > 0) & (labs[1] > 0)
    step = max(1, int(round(stitch_pitch / pitch)))
    new_vias = []
    for _ in range(3):
        changed = False
        for iy in range(0, NY, step):
            row = cand[iy]
            for ix in np.nonzero(row[::step])[0] * step:
                a, b = node(0, int(labs[0][iy, ix])), node(1, int(labs[1][iy, ix]))
                ra, rb = find(a), find(b)
                if ra != rb:
                    hp = haspad[ra] + haspad[rb]
                    # solo se une si alguno de los dos grupos tiene pads GND (no se crean islas sin pads)
                    if hp > 0:
                        new_vias.append((net, round(float(XX[iy, ix]), 2), round(float(YY[iy, ix]), 2)))
                        haspad[rb] = haspad[ra] + haspad[rb]
                        par[ra] = rb
                        changed = True
        if not changed:
            break
    roots = defaultdict(list)
    for name, ids in pad_nodes.items():
        roots[find(ids[0]) if ids else -1].append(name)
    main = max(roots, key=lambda r: len(roots[r]))
    isolated = [n for r, names in roots.items() if r != main for n in names]
    keep = []
    for layer in (0, 1):
        lab = labs[layer]
        ids = np.array([find(node(layer, v)) == main for v in range(ncomp[layer] + 1)])
        ids[0] = False
        keep.append(ids[lab])
    return dict(pitch=pitch, top=keep[0], bot=keep[1], vias=new_vias, isolated=isolated,
                n_groups=len(roots), pads=len(gnd_pads),
                X=XX[::5, ::5], Y=YY[::5, ::5], mask_top=keep[0][::5, ::5], mask_bot=keep[1][::5, ::5],
                area_top=float(keep[0].sum()) * pitch * pitch, area_bot=float(keep[1].sum()) * pitch * pitch)
