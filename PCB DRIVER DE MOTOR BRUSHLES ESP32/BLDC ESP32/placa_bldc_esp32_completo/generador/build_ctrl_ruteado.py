"""Genera la placa de CONTROL RUTEADA: ruteo -> plano GND + vias de union -> verificaciones -> DXF / KiCad / PNG / listas.
Uso:  python3 build_ctrl_ruteado.py   (desde esta carpeta)"""
import os, math
os.environ["PCB_MODULE"] = "bldc_board"
import bldc_board as B
import route_ctrl as R
import drc
from export_dxf import export_dxf
from export_kicad import export_kicad
from export_extra import export_bom, export_nets
import route_export as X

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")


def main():
    problemas = B.check()
    if problemas:
        raise SystemExit("Hay problemas en la colocacion:\n" + "\n".join(problemas))
    r, res = R.build(log=print)
    if res.failed:
        raise SystemExit(f"Conexiones sin rutear: {res.failed}")
    pour = drc.pour(B, res)
    for v in pour["vias"]:
        res.vias.append(v)
    print(f"Plano GND: {len(pour['vias'])} vias de union, pads GND aislados: {pour['isolated'] or 'ninguno'}")
    viol = drc.check_clearance(B, res, min_gap=0.25)
    print("Violaciones de distancia (<0.25 mm):", len(viol))
    for v in viol[:20]:
        print("  ", v)
    con = drc.check_connectivity(B, res)
    print("Redes con pads sin unir:", len(con))
    for c in con[:10]:
        print("  ", c)
    if viol or con or pour["isolated"]:
        raise SystemExit("El ruteo no pasa las verificaciones")
    L = {0: 0.0, 1: 0.0}
    widths = {}
    for (net, l, x1, y1, x2, y2, w) in res.segments:
        L[l] += math.hypot(x2 - x1, y2 - y1)
        widths[w] = widths.get(w, 0) + math.hypot(x2 - x1, y2 - y1)
    near = drc.check_clearance(B, res, min_gap=1.0)
    mingap = min((v[0] for v in near if v[4] != "borde"), default=1.0)
    print(f"Pistas: superior {L[0]:.0f} mm, inferior {L[1]:.0f} mm, vias {len(res.vias)}, distancia minima real {mingap} mm")
    print("Anchos usados (mm: longitud total):", {k: round(v) for k, v in sorted(widths.items())})
    export_dxf(os.path.join(OUT, "placa_bldc_esp32.dxf"), res)
    export_kicad(os.path.join(OUT, "placa_bldc_esp32.kicad_pcb"), res)
    export_bom(os.path.join(OUT, "lista_materiales.csv"))
    export_nets(os.path.join(OUT, "lista_conexiones.csv"))
    X.render_png(os.path.join(OUT, "vista_previa.png"), res, pour=pour, figw=14.0,
                 title=f"Placa de control BLDC (ESP32) {B.BOARD_W:.0f} x {B.BOARD_H:.0f} mm - RUTEADA | {len(res.vias)} vias, 2 capas, plano GND en ambas caras")
    print("Listo.")
    return res, pour


if __name__ == "__main__":
    main()
