"""Definicion de la placa de control BLDC (ESP32). Unidades: mm.
Marco de coordenadas: y hacia ARRIBA, origen en la esquina inferior izquierda de la placa.
Todo se define aqui; los exportadores (DXF, KiCad, PNG, BOM) solo leen estos datos."""
import math

BOARD_W, BOARD_H = 97.0, 60.0

# --- Modulo ESP32 (VERIFICA estas medidas con tu placa) ---
ESP_ROW_SPACING = 25.4        # distancia entre las dos filas de pines
ESP_PITCH = 2.54
ESP_N = 19                    # pines por fila (DevKitC de 38 pines)
ESP_BODY = (54.4, 27.9)       # largo x ancho del modulo
ESP_CENTER = (49.0, 28.7)     # centro del bloque de pines; con giro 270 el modulo queda vertical y el USB abajo

J2 = ["3V3", "EN", "IO36", "IO39", "IO34", "IO35", "IO32", "IO33", "IO25", "IO26",
      "IO27", "IO14", "IO12", "GND", "IO13", "SD2", "SD3", "CMD", "5V"]
J3 = ["GND", "IO23", "IO22", "TXD0", "RXD0", "IO21", "GND", "IO19", "IO18", "IO5",
      "IO17", "IO16", "IO4", "IO0", "IO2", "IO15", "SD1", "SD0", "CLK"]


def rot(x, y, deg):
    a = math.radians(deg)
    c, s = round(math.cos(a)), round(math.sin(a))
    return (x * c - y * s, x * s + y * c)


def _esp_pads():
    pads = []
    for row, names, sign in (("J2", J2, -1), ("J3", J3, +1)):
        for i, _ in enumerate(names):
            x = -(ESP_N - 1) / 2 * ESP_PITCH + i * ESP_PITCH
            pads.append((f"{row}-{i + 1}", x, sign * ESP_ROW_SPACING / 2, 1.7, 1.0,
                         "rect" if i == 0 else "circle"))
    return pads


def _term(n):
    pads = [(str(k + 1), (k - (n - 1) / 2) * 5.08, 0.0, 2.4, 1.3, "rect" if k == 0 else "circle")
            for k in range(n)]
    hw = n * 2.54 + 0.5
    return dict(fp=f"TerminalBlock_5.08mm_1x{n:02d}", pads=pads, court=(-hw, -5.2, hw, 5.0))


def _two(a, b, d, dr, court, fp):
    return dict(fp=fp, pads=[("1", a[0], a[1], d, dr, "rect"), ("2", b[0], b[1], d, dr, "circle")],
                court=court)


KINDS = {
    "ESP": dict(fp="ESP32_DevKitC_38P_2x19_P2.54", pads=_esp_pads(),
                court=(-ESP_BODY[0] / 2, -ESP_BODY[1] / 2, ESP_BODY[0] / 2, ESP_BODY[1] / 2),
                body=(-ESP_BODY[0] / 2, -ESP_BODY[1] / 2, ESP_BODY[0] / 2, ESP_BODY[1] / 2)),
    "T2": _term(2), "T3": _term(3), "T4": _term(4),
    "R": _two((0, -1.27), (0, 1.27), 1.6, 0.8, (-1.8, -2.6, 1.8, 2.6), "R_Axial_DIN0207_P2.54mm_Vertical"),
    "CD": _two((-1.27, 0), (1.27, 0), 1.6, 0.8, (-3, -2, 3, 2), "C_Disc_P2.54mm"),
    "CF": _two((-2.54, 0), (2.54, 0), 1.8, 0.9, (-4.2, -2.2, 4.2, 2.2), "C_Rect_P5.08mm"),
    "CP63": _two((-1.25, 0), (1.25, 0), 1.8, 0.9, (-3.6, -3.6, 3.6, 3.6), "CP_Radial_D6.3mm_P2.50mm"),
    "CP5": _two((-1.0, 0), (1.0, 0), 1.6, 0.8, (-3, -3, 3, 3), "CP_Radial_D5.0mm_P2.00mm"),
    "D41": _two((-5.08, 0), (5.08, 0), 2.0, 1.0, (-6.2, -1.8, 6.2, 1.8), "D_DO-41_P10.16mm_Horizontal"),
    "D15": _two((-5.08, 0), (5.08, 0), 2.0, 1.0, (-6.2, -2.4, 6.2, 2.4), "D_DO-15_P10.16mm_Horizontal"),
    "LED": _two((-1.27, 0), (1.27, 0), 1.8, 0.9, (-3.2, -3.2, 3.2, 3.2), "LED_D5.0mm"),
    "PTC": _two((-2.54, 0), (2.54, 0), 2.0, 1.0, (-5, -2.5, 5, 2.5), "Fuse_Radial_P5.08mm"),
    "TO92": dict(fp="TO-92_Inline", court=(-3.5, -3.2, 3.5, 3.2),
                 pads=[("1", -2.54, 0, 1.5, 0.8, "rect"), ("2", 0, 0, 1.5, 0.8, "circle"),
                       ("3", 2.54, 0, 1.5, 0.8, "circle")]),
    "SIP3": dict(fp="SIP-3_P2.54mm_TSR1-2450", court=(-6.2, -4.5, 6.2, 4.5),
                 pads=[("1", -2.54, 0, 2.0, 1.1, "rect"), ("2", 0, 0, 2.0, 1.1, "circle"),
                       ("3", 2.54, 0, 2.0, 1.1, "circle")]),
    "DIP8": dict(fp="DIP-8_W7.62mm_Socket", court=(-5.2, -5.4, 5.2, 5.4),
                 pads=[(str(i + 1), -3.81, 3.81 - 2.54 * i, 1.6, 0.9, "rect" if i == 0 else "circle") for i in range(4)] +
                      [(str(i + 5), 3.81, -3.81 + 2.54 * i, 1.6, 0.9, "circle") for i in range(4)]),
    "MH": dict(fp="MountingHole_3.2mm_M3", court=(-3.2, -3.2, 3.2, 3.2),
               pads=[("1", 0, 0, 3.2, 3.2, "np")]),
}


class Part:
    def __init__(self, ref, kind, value, x, y, rot_deg=0, nets=None, note=""):
        self.ref, self.kind, self.value = ref, kind, value
        self.x, self.y, self.rot = x, y, rot_deg
        self.nets, self.note = nets or {}, note

    @property
    def fp(self):
        return KINDS[self.kind]["fp"]

    def pads(self):
        out = []
        for n, lx, ly, d, dr, sh in KINDS[self.kind]["pads"]:
            rx, ry = rot(lx, ly, self.rot)
            out.append(dict(name=n, x=self.x + rx, y=self.y + ry, d=d, drill=dr, shape=sh,
                            net=self.nets.get(n)))
        return out

    def _box(self, key):
        x0, y0, x1, y1 = KINDS[self.kind][key]
        (ax, ay), (bx, by) = rot(x0, y0, self.rot), rot(x1, y1, self.rot)
        return (self.x + min(ax, bx), self.y + min(ay, by), self.x + max(ax, bx), self.y + max(ay, by))

    def court(self):
        return self._box("court")

    def body(self):
        return self._box("body") if "body" in KINDS[self.kind] else None

    def tab_line(self):
        return None


PARTS = []


def add(*a, **k):
    PARTS.append(Part(*a, **k))


# ======================= LAYOUT POR BLOQUES =======================
#   IZQUIERDA arriba : ENTRADAS (acelerador y switch de sentido)
#   IZQUIERDA abajo  : ALIMENTACION (24V -> 5V)
#   CENTRO           : ESP32 en vertical, USB hacia el borde inferior
#   DERECHA          : SALIDAS al driver (velocidad, sentido, stop), flujo de arriba hacia abajo
BLOCKS = [("ALIMENTACION", (1, 1, 34, 26), "bottom"), ("ENTRADAS", (1, 27, 34, 59), "top"),
          ("SALIDAS AL DRIVER", (64, 1, 96, 59), "top")]

# ---------------- Modulo ESP32 (vertical, USB abajo: giro 270) ----------------
add("U1", "ESP", "ESP32-DevKitC 38 pines", *ESP_CENTER, 270, nets={
    "J2-3": "THR_ADC", "J2-9": "DIR_SW", "J2-14": "GND", "J2-19": "+5V_ESP", "J3-1": "GND", "J3-7": "GND",
    "J3-3": "PWM_OUT", "J3-6": "DIR_OUT", "J3-9": "STOP_OUT", "J3-8": "LED_FAULT"},
    note="Socket hembra 2x 1x19. GPIO36=acelerador, 25=switch, 22=PWM velocidad, 21=sentido, 18=stop, 19=LED falla")

# ---------------- ENTRADAS: acelerador (carril superior) ----------------
add("T2", "T3", "Acelerador", 5.5, 46.48, 90, nets={"1": "+5V", "2": "THR_SIG", "3": "GND"}, note="Rojo +5V, verde/blanco senal, negro GND")
add("R1", "R", "10k", 14.5, 46.48, 90, nets={"1": "THR_SIG", "2": "THR_ADC"})
add("R2", "R", "20k", 22, 43, 0, nets={"1": "THR_ADC", "2": "GND"})
add("C1", "CD", "100nF", 27, 43, 90, nets={"1": "THR_ADC", "2": "GND"})
# ---------------- ENTRADAS: switch de sentido (carril inferior) ----------------
add("T3", "T2", "Switch sentido", 5.5, 31.24, 90, nets={"1": "DIR_SW_RAW", "2": "GND"}, note="Switch entre pin1 y GND")
add("R3", "R", "1k", 14.5, 28.7, 90, nets={"1": "DIR_SW_RAW", "2": "DIR_SW"})
add("C8", "CD", "100nF", 22, 28, 90, nets={"1": "DIR_SW", "2": "GND"})

# ---------------- ALIMENTACION (fila 1: entrada y fusible; fila 2: diodos; fila 3: regulador) ----------------
add("T1", "T2", "Entrada 24V", 12.5, 5.5, 180, nets={"1": "+24V_IN", "2": "GND"}, note="Borne 5.08mm: +24V (tras fusible general), GND")
add("F1", "PTC", "PTC 0.5A 60V", 24, 5.5, 0, nets={"1": "+24V_IN", "2": "+24V_P"})
add("D1", "D41", "1N5819", 9.5, 13, 0, nets={"1": "+24V_F", "2": "+24V_P"}, note="Proteccion polaridad inversa")
add("D5", "D15", "P6KE33A", 22.5, 13.5, 0, nets={"1": "+24V_F", "2": "GND"}, note="TVS 33V")
add("U2", "SIP3", "TSR 1-2450", 10.5, 20.5, 0, nets={"1": "+24V_F", "2": "GND", "3": "+5V"}, note="Reemplazo pin a pin del 7805, 24V->5V")
add("C5", "CP63", "10uF 50V", 22.5, 20.5, 0, nets={"1": "+24V_F", "2": "GND"})
add("C6", "CP5", "22uF 16V", 30, 20.5, 0, nets={"1": "+5V", "2": "GND"})
add("D2", "D41", "1N5819", 31.5, 8.5, 90, nets={"1": "+5V_ESP", "2": "+5V"}, note="Evita retroalimentar USB")

# ---------------- SALIDAS: carril PWM de velocidad (arriba) ----------------
add("R4", "R", "2.2k", 66.5, 46.48, 90, nets={"1": "PWM_OUT", "2": "PWM_F1"})
add("C2", "CF", "1uF", 72, 51.5, 90, nets={"1": "PWM_F1", "2": "GND"})
add("R5", "R", "2.2k", 77, 46.48, 90, nets={"1": "PWM_F1", "2": "PWM_F2"})
add("C3", "CF", "1uF", 83, 51.5, 90, nets={"1": "PWM_F2", "2": "GND"})
add("U3", "DIP8", "MCP6002", 91, 46.5, 0, nets={"1": "AMP_OUT", "2": "AMP_FB", "3": "PWM_F2", "4": "GND",
                                               "5": "GND", "6": "UB_FB", "7": "UB_FB", "8": "+5V"},
    note="Opamp rail-to-rail. A: ganancia 1.5. B: seguidor sin uso")
add("R6", "R", "10k", 88, 37, 90, nets={"1": "AMP_OUT", "2": "AMP_FB"})
add("R7", "R", "20k", 94, 37, 90, nets={"1": "AMP_FB", "2": "GND"})
add("C4", "CD", "100nF", 92, 32, 0, nets={"1": "+5V", "2": "GND"})
add("R8", "R", "100", 85.5, 31.5, 90, nets={"1": "AMP_OUT", "2": "SPEED_VR"})
# ---------------- SALIDAS: sentido y stop (open-collector) ----------------
add("R9", "R", "1k", 67, 38.86, 90, nets={"1": "DIR_OUT", "2": "Q1_B"})
add("Q1", "TO92", "BC547", 75, 38.86, 0, nets={"1": "ZF_DRV", "2": "Q1_B", "3": "GND"}, note="Pines C-B-E (cara plana al frente)")
add("R10", "R", "1k", 67, 31.24, 90, nets={"1": "STOP_OUT", "2": "Q2_B"})
add("Q2", "TO92", "BC547", 75, 31.24, 0, nets={"1": "STOP_DRV", "2": "Q2_B", "3": "GND"})
# ---------------- SALIDAS: bornes al driver (borde inferior) y LEDs ----------------
add("T4", "T4", "Salida a driver", 78, 5.5, 180, nets={"1": "GND", "2": "SPEED_VR", "3": "ZF_DRV", "4": "STOP_DRV"},
    note="GND, VR(0-5V), Z/F(sentido), STOP/BRAKE")
add("R11", "R", "330", 66.5, 22, 90, nets={"1": "LED_FAULT", "2": "LED_A"})
add("D3", "LED", "LED rojo", 73, 22, 180, nets={"1": "GND", "2": "LED_A"})
add("R12", "R", "1k", 80, 22, 90, nets={"1": "LED_PA", "2": "+5V"})
add("D4", "LED", "LED verde", 86, 22, 180, nets={"1": "GND", "2": "LED_PA"})

# ---------------- Agujeros de montaje M3 ----------------
for i, (x, y) in enumerate([(14, 56.5), (3.5, 3.5), (93.5, 3.5), (93.5, 56.5)], 1):
    add(f"H{i}", "MH", "M3", x, y, 0, nets={})


def nets_dict():
    d = {}
    for p in PARTS:
        for pad in p.pads():
            if pad["net"]:
                d.setdefault(pad["net"], []).append((p.ref, pad["name"], pad["x"], pad["y"]))
    return d


def check():
    """Devuelve lista de problemas: choques de courtyard y piezas fuera de la placa."""
    issues = []
    for i, a in enumerate(PARTS):
        ax0, ay0, ax1, ay1 = a.court()
        if ax0 < -1e-6 or ay0 < -1e-6 or ax1 > BOARD_W + 1e-6 or ay1 > BOARD_H + 1e-6:
            issues.append(f"{a.ref} se sale de la placa {tuple(round(v, 1) for v in a.court())}")
        for b in PARTS[i + 1:]:
            bx0, by0, bx1, by1 = b.court()
            if ax0 < bx1 and bx0 < ax1 and ay0 < by1 and by0 < ay1:
                issues.append(f"choque {a.ref} / {b.ref}")
    return issues
