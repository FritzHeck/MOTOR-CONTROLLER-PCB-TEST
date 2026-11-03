"""Autorruteador de pistas para las placas de este proyecto (2 capas, through-hole).
Estilo 'industrial': pistas solo a 0/45/90 grados, capa superior preferentemente horizontal, capa inferior
preferentemente vertical, pocas curvas, anchos por clase de red (potencia ancha, senales finas), reutilizacion
del cobre propio para formar troncos con ramas, y plano de GND en la capa inferior (no se rutea GND con pistas).
Nucleo A* en C (astar.c) llamado con ctypes."""
import ctypes
import math
import os
import subprocess
from collections import defaultdict

import numpy as np

G = 0.25                      # paso de la rejilla (mm)
HERE = os.path.dirname(os.path.abspath(__file__))
_LIB = None


def _lib():
    global _LIB
    if _LIB is None:
        so = os.path.join(HERE, "libastar.so")
        src = os.path.join(HERE, "astar.c")
        if not os.path.exists(so) or os.path.getmtime(so) < os.path.getmtime(src):
            subprocess.check_call(["gcc", "-O2", "-shared", "-fPIC", "-o", so, src, "-lm"])
        _LIB = ctypes.CDLL(so)
        _LIB.route.restype = ctypes.c_int
    return _LIB


def _ptr(a, t):
    return a.ctypes.data_as(ctypes.POINTER(t))


class Rule:
    def __init__(self, w=0.4, neck=None, clr=0.3, prio=50):
        self.w, self.neck, self.clr, self.prio = w, (w if neck is None else neck), clr, prio


class Routing:
    """Resultado: segmentos [(net, capa, x1, y1, x2, y2, ancho)], vias [(net, x, y)], conexiones sin rutear."""
    def __init__(self):
        self.segments, self.vias, self.failed, self.rules = [], [], [], {}
        self.via_d, self.via_drill = 0.9, 0.45


class Router:
    def __init__(self, B, rules, default=Rule(), pour_nets=("GND",), esc_radius=3.0, edge_clr=1.0, alias=None):
        self.B, self.rules, self.default = B, rules, default
        self.alias = alias or {}              # (ref, pad) -> nombre de red de ruteo (p. ej. conexion Kelvin "SRC#K")
        self.fixed = defaultdict(list)        # red -> [(capa, x1, y1, x2, y2, ancho)]  cobre fijo (troncos)
        self.fcells = defaultdict(set)        # red -> {(capa, iy, ix)} celdas cubiertas por cobre fijo
        self.pour_nets, self.esc_radius, self.edge_clr = set(pour_nets), esc_radius, edge_clr
        self.NX = int(round(B.BOARD_W / G)) + 1
        self.NY = int(round(B.BOARD_H / G)) + 1
        self.F = {}                     # clave -> dict(c=clearance, arr=(2,NY,NX) hueco al cobre)
        self.pads = defaultdict(list)   # red -> [(ref, nombre, x, y, d, shape)]
        self.cells, self.edges, self.viaset, self.terms = {}, {}, {}, {}
        self.own = {}
        self.result = Routing()
        self.via_d, self.via_drill = 0.9, 0.45
        xs = np.arange(self.NX) * G
        ys = np.arange(self.NY) * G
        self.XX, self.YY = np.meshgrid(xs, ys)
        self.edge_d = np.minimum(np.minimum(self.XX, B.BOARD_W - self.XX), np.minimum(self.YY, B.BOARD_H - self.YY))
        self._init_fixed()

    # ------------------------------------------------------------------ campos de hueco
    def rule(self, net):
        for key, r in self.rules.items():
            if key == net or (key.endswith("*") and net.startswith(key[:-1])):
                return r
        return self.default

    def _arr(self, key, clr):
        if key not in self.F:
            self.F[key] = dict(c=clr, arr=np.full((2, self.NY, self.NX), np.inf, np.float32))
        return self.F[key]["arr"]

    def _upd(self, arr2d, shape, M=3.2):
        kind = shape[0]
        if kind == "disc":
            _, x, y, r = shape
            bx0, bx1, by0, by1 = x - r - M, x + r + M, y - r - M, y + r + M
        elif kind == "rect":
            _, x0, y0, x1, y1 = shape
            bx0, bx1, by0, by1 = x0 - M, x1 + M, y0 - M, y1 + M
        else:
            _, x1, y1, x2, y2, hw = shape
            bx0, bx1 = min(x1, x2) - hw - M, max(x1, x2) + hw + M
            by0, by1 = min(y1, y2) - hw - M, max(y1, y2) + hw + M
        ix0, ix1 = max(0, int(math.floor(bx0 / G))), min(self.NX - 1, int(math.ceil(bx1 / G)))
        iy0, iy1 = max(0, int(math.floor(by0 / G))), min(self.NY - 1, int(math.ceil(by1 / G)))
        if ix1 < ix0 or iy1 < iy0:
            return
        X, Y = self.XX[iy0:iy1 + 1, ix0:ix1 + 1], self.YY[iy0:iy1 + 1, ix0:ix1 + 1]
        if kind == "disc":
            gap = np.hypot(X - x, Y - y) - r
        elif kind == "rect":
            gap = np.hypot(np.maximum(np.maximum(x0 - X, X - x1), 0), np.maximum(np.maximum(y0 - Y, Y - y1), 0))
        else:
            dx, dy = x2 - x1, y2 - y1
            L2 = dx * dx + dy * dy
            t = np.clip(((X - x1) * dx + (Y - y1) * dy) / L2, 0, 1) if L2 > 0 else 0 * X
            gap = np.hypot(X - (x1 + t * dx), Y - (y1 + t * dy)) - hw
        sub = arr2d[iy0:iy1 + 1, ix0:ix1 + 1]
        np.minimum(sub, gap.astype(np.float32), out=sub)

    def _pad_shape(self, x, y, d, shape):
        return ("rect", x - d / 2, y - d / 2, x + d / 2, y + d / 2) if shape == "rect" else ("disc", x, y, d / 2)

    def _init_fixed(self):
        B = self.B
        for p in B.PARTS:
            for pad in p.pads():
                if pad["shape"] == "np":
                    arr = self._arr(f"_MH_{p.ref}", 0.3)
                    for l in (0, 1):
                        self._upd(arr[l], ("disc", pad["x"], pad["y"], 3.2))
                    continue
                rn = self.alias.get((p.ref, pad["name"]), pad["net"])
                net = rn or f"_NC_{p.ref}.{pad['name']}"
                if rn:
                    self.pads[net].append((p.ref, pad["name"], pad["x"], pad["y"], pad["d"], pad["shape"]))
                arr = self._arr(net, self.rule(rn).clr if rn else 0.3)
                for l in (0, 1):
                    self._upd(arr[l], self._pad_shape(pad["x"], pad["y"], pad["d"], pad["shape"]))
        for i, (title, (x0, y0, x1, y1)) in enumerate(getattr(B, "KEEPOUTS", [])):
            arr = self._arr(f"_HS_{i}", 0.3)
            self._upd(arr[0], ("rect", x0, y0, x1, y1))

    def _foreign(self, net):
        out = {}
        for key, f in self.F.items():
            if key == net:
                continue
            c = f["c"]
            if c in out:
                np.minimum(out[c], f["arr"], out=out[c])
            else:
                out[c] = f["arr"].copy()
        return out

    # ------------------------------------------------------------------ cobre fijo (troncos)
    def add_fixed(self, net, layer, pts, w):
        """Polilinea de cobre fija (troncos de potencia). Se registra para que el resto de las redes la respeten
        y para que las ramas de la misma red nazcan de ella."""
        rule = self.rule(net)
        arr = self._arr(net, rule.clr)
        for (xa, ya), (xb, yb) in zip(pts[:-1], pts[1:]):
            self.fixed[net].append((layer, xa, ya, xb, yb, w))
            self.result.segments.append((net, layer, xa, ya, xb, yb, w))
            self._upd(arr[layer], ("cap", xa, ya, xb, yb, w / 2))
            bx0, bx1 = min(xa, xb) - w / 2 - G, max(xa, xb) + w / 2 + G
            by0, by1 = min(ya, yb) - w / 2 - G, max(ya, yb) + w / 2 + G
            ix0, ix1 = max(0, int(bx0 / G)), min(self.NX - 1, int(bx1 / G) + 1)
            iy0, iy1 = max(0, int(by0 / G)), min(self.NY - 1, int(by1 / G) + 1)
            X, Y = self.XX[iy0:iy1 + 1, ix0:ix1 + 1], self.YY[iy0:iy1 + 1, ix0:ix1 + 1]
            dx, dy = xb - xa, yb - ya
            L2 = dx * dx + dy * dy
            t = np.clip(((X - xa) * dx + (Y - ya) * dy) / L2, 0, 1) if L2 > 0 else 0 * X
            inside = np.hypot(X - (xa + t * dx), Y - (ya + t * dy)) <= w / 2 - 0.02
            for iy, ix in zip(*np.nonzero(inside)):
                self.fcells[net].add((layer, iy0 + int(iy), ix0 + int(ix)))

    def _seg_cells(self, sg):
        layer, xa, ya, xb, yb, w = sg
        out = []
        bx0, bx1 = min(xa, xb) - w / 2 - G, max(xa, xb) + w / 2 + G
        by0, by1 = min(ya, yb) - w / 2 - G, max(ya, yb) + w / 2 + G
        ix0, ix1 = max(0, int(bx0 / G)), min(self.NX - 1, int(bx1 / G) + 1)
        iy0, iy1 = max(0, int(by0 / G)), min(self.NY - 1, int(by1 / G) + 1)
        X, Y = self.XX[iy0:iy1 + 1, ix0:ix1 + 1], self.YY[iy0:iy1 + 1, ix0:ix1 + 1]
        dx, dy = xb - xa, yb - ya
        L2 = dx * dx + dy * dy
        t = np.clip(((X - xa) * dx + (Y - ya) * dy) / L2, 0, 1) if L2 > 0 else 0 * X
        inside = np.hypot(X - (xa + t * dx), Y - (ya + t * dy)) <= w / 2 - 0.02
        for iy, ix in zip(*np.nonzero(inside)):
            out.append((layer, iy0 + int(iy), ix0 + int(ix)))
        return out

    def add_fixed_via(self, net, x, y):
        self.result.vias.append((net, x, y))
        arr = self._arr(net, self.rule(net).clr)
        for l in (0, 1):
            self._upd(arr[l], ("disc", x, y, self.via_d / 2))

    @staticmethod
    def _pt_seg(px, py, xa, ya, xb, yb):
        dx, dy = xb - xa, yb - ya
        L2 = dx * dx + dy * dy
        t = 0.0 if L2 == 0 else max(0.0, min(1.0, ((px - xa) * dx + (py - ya) * dy) / L2))
        return math.hypot(px - (xa + t * dx), py - (ya + t * dy))

    @classmethod
    def _seg_seg(cls, a, b):
        _, xa, ya, xb, yb, _ = a
        _, xc, yc, xd, yd, _ = b
        d1 = (xb - xa) * (yc - ya) - (yb - ya) * (xc - xa)
        d2 = (xb - xa) * (yd - ya) - (yb - ya) * (xd - xa)
        d3 = (xd - xc) * (ya - yc) - (yd - yc) * (xa - xc)
        d4 = (xd - xc) * (yb - yc) - (yd - yc) * (xb - xc)
        if d1 * d2 < 0 and d3 * d4 < 0:
            return 0.0
        return min(cls._pt_seg(xa, ya, xc, yc, xd, yd), cls._pt_seg(xb, yb, xc, yc, xd, yd),
                   cls._pt_seg(xc, yc, xa, ya, xb, yb), cls._pt_seg(xd, yd, xa, ya, xb, yb))

    def _components(self, net):
        """Agrupa pads y cobre fijo de la red que ya estan unidos entre si. Devuelve (comp_de_pad, segs_por_comp)."""
        pads, segs = self.pads[net], self.fixed[net]
        n, m = len(pads), len(segs)
        par = list(range(n + m))

        def find(i):
            while par[i] != i:
                par[i] = par[par[i]]
                i = par[i]
            return i

        def uni(i, j):
            par[find(i)] = find(j)

        for i, (_, _, x, y, d, sh) in enumerate(pads):
            for k, sg in enumerate(segs):
                if self._pt_seg(x, y, sg[1], sg[2], sg[3], sg[4]) <= sg[5] / 2 + 0.05:
                    uni(i, n + k)
        for k in range(m):
            for j in range(k + 1, m):
                if segs[k][0] == segs[j][0] and self._seg_seg(segs[k], segs[j]) <= 0.05:
                    uni(n + k, n + j)
        comp = [find(i) for i in range(n)]
        sc = defaultdict(list)
        for k in range(m):
            sc[find(n + k)].append(k)
        return comp, sc

    # ------------------------------------------------------------------ mascaras de transito
    def _disc_mask(self, x, y, r):
        ix0, ix1 = max(0, int(math.floor((x - r) / G))), min(self.NX - 1, int(math.ceil((x + r) / G)))
        iy0, iy1 = max(0, int(math.floor((y - r) / G))), min(self.NY - 1, int(math.ceil((y + r) / G)))
        return iy0, iy1, ix0, ix1

    def _build(self, net, rule):
        w, wn, c = rule.w, rule.neck, rule.clr
        fm = self._foreign(net)
        bw = np.zeros((2, self.NY, self.NX), bool)
        bn = np.zeros_like(bw)
        bv = np.zeros_like(bw)
        for cc, arr in fm.items():
            req = max(c, cc)
            bw |= arr < req + w / 2
            bn |= arr < req + wn / 2
            bv |= arr < req + self.via_d / 2
        e = self.edge_d
        bw |= (e < self.edge_clr + w / 2)[None]
        bn |= (e < self.edge_clr + wn / 2)[None]
        bv |= (e < self.edge_clr + self.via_d / 2)[None]
        zone = np.zeros((self.NY, self.NX), bool)
        for (_, _, x, y, d, sh) in self.pads[net]:
            iy0, iy1, ix0, ix1 = self._disc_mask(x, y, self.esc_radius)
            zone[iy0:iy1 + 1, ix0:ix1 + 1] |= np.hypot(self.XX[iy0:iy1 + 1, ix0:ix1 + 1] - x,
                                                       self.YY[iy0:iy1 + 1, ix0:ix1 + 1] - y) <= self.esc_radius
        allow = np.zeros((2, self.NY, self.NX), np.uint8)
        allow[~bw] = 2
        if wn < w:
            allow[(bw & ~bn & zone[None])] = 1
        # pads propios: celdas internas siempre transitables (la pista nace dentro del pad)
        padgap = np.full((self.NY, self.NX), np.inf, np.float32)
        for (_, _, x, y, d, sh) in self.pads[net]:
            self._upd(padgap, self._pad_shape(x, y, d, sh))
            iy0, iy1, ix0, ix1 = self._disc_mask(x, y, d / 2)
            sub_x = self.XX[iy0:iy1 + 1, ix0:ix1 + 1]
            sub_y = self.YY[iy0:iy1 + 1, ix0:ix1 + 1]
            inner = (np.abs(sub_x - x) <= d / 2 - 0.2) & (np.abs(sub_y - y) <= d / 2 - 0.2) if sh == "rect" else \
                    (np.hypot(sub_x - x, sub_y - y) <= d / 2 - 0.2)
            for l in (0, 1):
                a = allow[l, iy0:iy1 + 1, ix0:ix1 + 1]
                a[inner & (a == 0)] = 1
        viaok = ~(bv[0] | bv[1]) & (allow[0] > 0) & (allow[1] > 0) & (padgap > 0.3 + self.via_d / 2 + 0.2)
        return allow, viaok.astype(np.uint8)

    # ------------------------------------------------------------------ ruteo de una red
    def _node(self, x, y):
        return int(round(y / G)), int(round(x / G))

    def _astar(self, allow, viaok, own, starts, goal_cells, gxy, bbox, par):
        NX, NY = self.NX, self.NY
        goal = np.zeros((2, NY, NX), np.uint8)
        for (l, iy, ix) in goal_cells:
            goal[l, iy, ix] = 1
        st = np.array(starts, np.int32)
        maxout = 400000
        out = np.zeros(maxout, np.int32)
        n = _lib().route(NX, NY, bbox[0], bbox[1], bbox[2], bbox[3], _ptr(allow, ctypes.c_uint8),
                         _ptr(viaok, ctypes.c_uint8), _ptr(own, ctypes.c_uint8), _ptr(st, ctypes.c_int),
                         len(st), _ptr(goal, ctypes.c_uint8), gxy[0], gxy[1], _ptr(par, ctypes.c_float),
                         _ptr(out, ctypes.c_int), maxout)
        if n <= 0:
            return None
        res = []
        HW = NX * NY
        for c in out[:n]:
            l, rem = divmod(int(c), HW)
            iy, ix = divmod(rem, NX)
            res.append((l, iy, ix))
        return res

    PAR = np.array([1.0, 2.0, 2.9,       # capa superior: horizontal, vertical, diagonal (la diagonal solo para chaflanes)
                    2.0, 1.0, 2.9,       # capa inferior
                    3.0, 6.0, 24.0,      # giro 45, giro 90, via
                    0.45, 1.0, 1.0], np.float32)

    def route_net(self, net):
        rule = self.rule(net)
        pads = self.pads[net]
        if len(pads) < 2:
            return True
        allow, viaok = self._build(net, rule)
        own = np.zeros((2, self.NY, self.NX), np.uint8)
        cells = {}                       # (l,iy,ix) -> ancho
        edges = set()
        viaset = set()
        terms = set()
        pad_nodes = []
        for (_, _, x, y, d, sh) in pads:
            iy, ix = self._node(x, y)
            pad_nodes.append((iy, ix))
            for l in (0, 1):
                allow[l, iy, ix] = max(allow[l, iy, ix], 1)
        comp, sc = self._components(net)
        for (l, iy, ix) in self.fcells[net]:
            own[l, iy, ix] = 1
            allow[l, iy, ix] = max(allow[l, iy, ix], 1)
        connected = [i for i in range(len(pads)) if comp[i] == comp[0]]
        todo = set(range(len(pads))) - set(connected)
        if not todo:
            return True
        ok = True
        while todo:
            best = None
            for i in todo:
                for j in connected:
                    dd = math.dist(pads[i][2:4], pads[j][2:4])
                    if best is None or dd < best[0]:
                        best = (dd, i, j)
            _, gi, gj = best
            gy_, gx_ = pad_nodes[gi]
            starts = []
            for j in connected:
                iy, ix = pad_nodes[j]
                starts += [0 * self.NY * self.NX + iy * self.NX + ix, self.NY * self.NX + iy * self.NX + ix]
            for (l, iy, ix) in cells:
                starts.append((l * self.NY + iy) * self.NX + ix)
            for root in {comp[j] for j in connected}:
                for k in sc.get(root, []):
                    sg = self.fixed[net][k]
                    for (l, iy, ix) in self._seg_cells(sg):
                        starts.append((l * self.NY + iy) * self.NX + ix)
            path = None
            for margin in (12.0, 30.0, 1e9):
                mx = int(margin / G)
                xs = [pad_nodes[gi][1]] + [pad_nodes[j][1] for j in connected]
                ys = [pad_nodes[gi][0]] + [pad_nodes[j][0] for j in connected]
                bb = (max(0, min(xs) - mx), max(0, min(ys) - mx), min(self.NX - 1, max(xs) + mx),
                      min(self.NY - 1, max(ys) + mx))
                path = self._astar(allow, viaok, own, starts, [(0, gy_, gx_), (1, gy_, gx_)], (gx_, gy_), bb, self.PAR)
                if path:
                    break
            if not path:
                self.result.failed.append((net, f"{pads[gi][0]}.{pads[gi][1]}"))
                ok = False
                todo.discard(gi)
                continue
            fc = self.fcells[net]
            last = 0
            for k, c in enumerate(path):
                if c in fc:
                    last = k
            path = path[last:]
            for k, (l, iy, ix) in enumerate(path):
                a = allow[l, iy, ix]
                wcell = rule.w if a == 2 else rule.neck
                cells[(l, iy, ix)] = min(cells.get((l, iy, ix), 9e9), wcell)
                own[l, iy, ix] = 1
                if k:
                    pl, piy, pix = path[k - 1]
                    if pl == l:
                        edges.add(((pl, piy, pix), (l, iy, ix)))
                    else:
                        viaset.add((iy, ix))
            terms.add(pad_nodes[gi])
            for j in range(len(pads)):
                if comp[j] == comp[gi] and j not in connected:
                    connected.append(j)
                    todo.discard(j)
            if gi not in connected:
                connected.append(gi)
            todo.discard(gi)
        terms.update(pad_nodes[j] for j in connected)
        self.cells[net], self.edges[net], self.viaset[net], self.terms[net] = cells, edges, viaset, terms
        self._vectorize(net, rule)
        return ok

    # ------------------------------------------------------------------ vectorizacion y registro del cobre
    def _vectorize(self, net, rule):
        cells, edges, viaset, terms = self.cells[net], self.edges[net], self.viaset[net], self.terms[net]
        adj = defaultdict(set)
        for a, b in edges:
            adj[a].add(b)
            adj[b].add(a)

        def ew(a, b):
            return min(cells[a], cells[b])

        V = set()
        for c, nb in adj.items():
            if (c[1], c[2]) in terms or (c[1], c[2]) in viaset or len(nb) != 2:
                V.add(c)
                continue
            n1, n2 = tuple(nb)
            d1 = (n1[1] - c[1], n1[2] - c[2])
            d2 = (c[1] - n2[1], c[2] - n2[2])
            if d1 != d2 or ew(c, n1) != ew(c, n2):
                V.add(c)
        segs, seen = [], set()
        for v in V:
            for n in adj[v]:
                prev, cur = v, n
                w = ew(v, n)
                while cur not in V:
                    nxt = [m for m in adj[cur] if m != prev][0]
                    prev, cur = cur, nxt
                key = (v, cur) if v < cur else (cur, v)
                if key in seen:
                    continue
                seen.add(key)
                segs.append((v, cur, w))
        out = self.result
        for (a, b, w) in segs:
            seg = (net, a[0], a[2] * G, a[1] * G, b[2] * G, b[1] * G, round(w, 3))
            out.segments.append(seg)
        # trazos cortos del centro del pad al nodo de rejilla
        for (_, _, x, y, d, sh) in self.pads[net]:
            iy, ix = self._node(x, y)
            nx_, ny_ = ix * G, iy * G
            if math.hypot(nx_ - x, ny_ - y) > 1e-6:
                ls = {c[0] for c in cells if (c[1], c[2]) == (iy, ix)}
                if ls:
                    l = min(ls)
                    out.segments.append((net, l, x, y, nx_, ny_, round(min(rule.neck, 0.6 * d), 3)))
        for (iy, ix) in viaset:
            out.vias.append((net, ix * G, iy * G))
        # registrar el cobre para que lo respeten las redes siguientes
        arr = self._arr(net, rule.clr)
        for s in out.segments:
            if s[0] == net:
                self._upd(arr[s[1]], ("cap", s[2], s[3], s[4], s[5], s[6] / 2))
        for v in out.vias:
            if v[0] == net:
                for l in (0, 1):
                    self._upd(arr[l], ("disc", v[1], v[2], self.via_d / 2))

    # ------------------------------------------------------------------ todo
    def route_all(self, order, log=print):
        self.result.rules = self.rules
        for net in order:
            if net in self.pour_nets:
                continue
            n0 = len(self.result.segments)
            ok = self.route_net(net)
            if log:
                length = sum(math.hypot(s[4] - s[2], s[5] - s[3]) for s in self.result.segments[n0:])
                nv = sum(1 for v in self.result.vias if v[0] == net)
                log(f"  {net:12s} {'OK ' if ok else 'FALLA'} pads={len(self.pads[net]):2d} largo={length:6.1f} mm vias={nv}")
        return self.result
