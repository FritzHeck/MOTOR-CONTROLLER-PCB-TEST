"""Rutea la placa de CONTROL (ESP32) con el mismo motor que el driver. Uso:  python3 route_ctrl.py"""
import os, time
os.environ["PCB_MODULE"] = "bldc_board"
import bldc_board as B
from autoroute import Router, Rule

RULES = {
    "+24V_IN": Rule(1.0, 0.8, 0.4), "+24V_P": Rule(1.0, 0.8, 0.4), "+24V_F": Rule(1.0, 0.8, 0.4),
    "+5V": Rule(0.8, 0.5, 0.35), "+5V_ESP": Rule(0.8, 0.5, 0.35),
}
DEFAULT = Rule(0.4, 0.4, 0.3)


def order(nets):
    first = ["+24V_IN", "+24V_P", "+24V_F", "+5V_ESP", "+5V"]
    rest = sorted(n for n in nets if n not in first and n != "GND")
    return [n for n in first if n in nets] + rest


def build(log=print, attempts=8):
    prio = []
    for k in range(attempts):
        r = Router(B, RULES, DEFAULT)
        nets = set(r.pads.keys())
        ordr = prio + [n for n in order(nets) if n not in prio]
        res = r.route_all(ordr, log=None)
        bad = []
        for net, _ in res.failed:
            if net not in bad:
                bad.append(net)
        if log:
            log(f"intento {k + 1}: {len(res.failed)} conexiones sin rutear {bad}")
        if not bad:
            break
        prio = bad + [n for n in prio if n not in bad]
    return r, res


if __name__ == "__main__":
    t0 = time.time()
    r, res = build()
    print("segmentos", len(res.segments), "vias", len(res.vias), "fallas", res.failed, "t=%.1fs" % (time.time() - t0))
    import route_export as X
    X.render_png(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "ruteo_ctrl_prueba.png"), res, figw=14.0)
