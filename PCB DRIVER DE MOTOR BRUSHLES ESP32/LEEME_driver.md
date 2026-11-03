# Driver de motor BLDC 24V / 250W — placa ruteada (etapa de potencia trifásica)

Placa de **118 x 100 mm, 2 capas, todo through-hole**. Convierte las 6 señales PWM del ESP32 en corriente para las 3 fases del motor
(puente trifásico de 6 MOSFET TO-220 con drivers IR2183), mide la corriente, corta por sobrecorriente y acondiciona los 3 Hall.
Es el lado de potencia; el cerebro (ESP32, acelerador, switch de sentido) va en la otra placa.

Esta versión **ya tiene las pistas**: distribución nueva en columnas idénticas por fase y ruteo ordenado (solo 0° / 45° / 90°).

## Archivos
| Archivo | Para qué |
|---|---|
| `vista_previa_driver.png` | Vista completa ruteada. Rojo = capa superior, azul = capa inferior, círculos blancos = vías, fondo gris-azul = plano de GND |
| `detalle_etapa_potencia.png`, `detalle_sensado_control.png` | Acercamientos a las dos mitades de la placa |
| `driver_bldc_24v.kicad_pcb` | KiCad 7/8/9: huellas, redes, **637 pistas, 74 vías, zonas de GND en ambas capas** y zonas de disipador |
| `driver_bldc_24v.dxf` | FreeCAD / LibreCAD / Fusion (mm). Capas: `PISTAS_SUPERIOR`, `PISTAS_INFERIOR`, `VIAS`, pads, taladros, cuerpos, disipador. Cada pista es un contorno; el plano GND **no** está dibujado (se rellena en KiCad) |
| `lista_materiales_driver.csv`, `lista_conexiones_driver.csv` | Piezas y qué pin va con qué pin (53 redes) |
| `generador/` | Código. Cambia posiciones en `driver_board.py` y ejecuta `python3 build_driver_ruteado.py` (rutea, verifica y regenera todo) |

## Cómo está organizada
- **Izquierda**: entrada 24V (T1), TVS, 2 x 470uF, L7812 (12V compuertas), L7805 (5V Hall), divisor de batería.
- **Arriba a la derecha**: **3 columnas idénticas, una por fase** (U, V, W). Cada columna: MOSFET alto arriba, MOSFET bajo abajo, **un disipador en medio**, y a su izquierda el IR2183 con su bootstrap, resistencias de compuerta y de entrada.
- **Abajo**: un borne individual por fase justo debajo de su columna, conector de Hall, conector de control al ESP32, shunt, amplificador y comparador de sobrecorriente.

## Convenciones de ruteo (lo que da el aspecto "industrial")
| Qué | Dónde | Ancho |
|---|---|---|
| **+24V**: bus horizontal arriba + ramal recto a cada drenaje alto | capa superior | 3.0 mm bus, 2.0 mm ramales |
| **Fases U/V/W**: barra recta vertical del MOSFET bajo hasta su borne | capa superior | 3.0 mm (2.0 mm junto a los MOSFET) |
| **Fases**: enlace de la fuente del MOSFET alto al drenaje del bajo (pasa por debajo del disipador) | capa inferior | 1.8 mm |
| **SRC** (fuentes de los MOSFET bajos al shunt): bus horizontal + bajada recta | capa inferior | 2.5 mm |
| Compuertas (GH, GL) | ambas | 0.8 mm |
| +12V, +5V | ambas | 0.8 mm |
| Resto de señales | ambas | 0.4–0.6 mm |

- Pistas solo a 0°, 45° y 90°; la capa superior prefiere horizontales y la inferior verticales. Las diagonales largas están penalizadas: solo se usan como chaflán en esquinas.
- **Plano de GND en las dos capas** (relleno a 0.4 mm de cualquier otra red), unido con 9 vías de costura. Todos los pads de GND (51) quedan en un solo grupo.
- Lectura del shunt en **Kelvin** (lado alto): las resistencias de filtro del amplificador y del comparador toman la señal directo del pad del shunt, no de la barra de potencia.
- Lazo de compuerta corto: HO 4 mm, GH 16 mm, GL 10 mm, LO 13 mm por fase (las tres fases son idénticas).

## Lo que verifiqué (con mis propias comprobaciones, en Python)
- **0 conexiones sin rutear** y **0 violaciones de distancia**: separación mínima real entre cobre de redes distintas 0.25 mm (pads, pistas, vías, borde de placa 0.3 mm).
- **Conectividad**: en las 52 redes distintas de GND, todos los pads quedan unidos; y se comprobó que el verificador detecta una falla inyectada a propósito.
- **GND**: un solo grupo, ningún pad aislado.
- Archivos: el `.kicad_pcb` tiene paréntesis balanceados, todas las redes declaradas y 105 huellas; el DXF tiene 2154 líneas, 1274 arcos y 565 círculos.

## Lo que NO pude hacer / limitaciones
- **No abrí los archivos en KiCad** (no está disponible aquí). Al abrirlo: **pulsa B para rellenar las zonas** de GND, y corre el DRC. Es normal que avise de huellas/silk genéricos.
- **Corriente de las pistas de potencia**: 3 mm en cobre de 1 oz soportan ~8 A continuos con 10 °C de subida; los tramos de 1.8–2.0 mm junto a los MOSFET menos. Para 10 A continuos y picos de 30 A: **pide cobre de 2 oz**, y **refuerza las barras con estaño grueso o alambre soldado** (no les puse apertura de máscara; en KiCad se hace en la capa F.Mask / B.Mask).
- **Referencia de masa del amplificador**: el Kelvin es solo en el lado alto del shunt. La masa del amplificador y del comparador sale del plano, así que la corriente de retorno de 30 A puede meter ~10–15 mV de error (aprox. 2–3 A). Sirve para ver carga y proteger, no para medir con precisión. Para más precisión, conecta GND de MCP6002/LM393 directo al pad GND del shunt (RS pin 2) con pista fina.
- La vista previa del plano GND es una aproximación; KiCad lo rellenará con sus reglas (relieve térmico) y puede variar un poco.
- Las huellas son genéricas. **Contrasta cada una con la hoja de datos** de lo que compres: borne 7.62mm, shunt 5 mΩ (paso 12.7 mm es un supuesto), zócalos, condensadores de 12.5 mm.

## Conectores
**T1** (7.62mm): +24V después del fusible general (25A) y el interruptor, y GND.
**T_U, T_V, T_W** (7.62mm, uno por fase): cables gruesos del motor. El orden se ajusta por software o intercambiando dos cables.
**J_HALL** (1x5): +5V, Hall A, Hall B, Hall C, GND (verifica colores con multímetro).
**J_CTL** (2x8, hacia el ESP32):

| Pin | Señal | Pin | Señal |
|---|---|---|---|
| 1 | 3V3 (viene del ESP32) | 2 | GND |
| 3 | HIN_U | 4 | LIN_U |
| 5 | HIN_V | 6 | LIN_V |
| 7 | HIN_W | 8 | LIN_W |
| 9 | Hall A (3.3V) | 10 | Hall B (3.3V) |
| 11 | Hall C (3.3V) | 12 | GND |
| 13 | I_SENSE (0-3.3V) | 14 | VBUS_SENSE (batería / 11) |
| 15 | FAULT_N (0 = sobrecorriente) | 16 | GND |

## Decisiones de diseño
- **IR2183 en vez de IR2104**: sin pin SD ambiguo; HIN/LIN separados y tiempo muerto interno (400 ns). Pinout: 1 HIN, 2 LIN, 3 COM, 4 LO, 5 VCC, 6 VS, 7 HO, 8 VB. **No es el mismo que el IR2104**.
- **MOSFET IRFB3206** (60V, 3 mΩ). El IRF3205 (55V) funciona y es más barato.
- **MOSFET apagados al arrancar**: 47k a GND en cada HIN/LIN y 10k compuerta-fuente.
- **Protección por sobrecorriente por hardware**: shunt 5 mΩ → LM393 → 6 diodos Schottky que fuerzan HIN/LIN a 0; condensador mantiene el corte ~0.5 ms. Umbral con RV1 (0–250 mV = 0–50 A; arranca ~175 mV = 35 A). FAULT_N avisa al ESP32.
- **Medida de corriente**: MCP6002 ganancia 22 a 3.3V; plena escala ~30 A.
- **Hall** supuestos colector abierto: pull-up a 5V y divisor 10k/20k a 3.3V.

## Muy importante al armar
1. **Aísla las 6 aletas del disipador** (mica/silpad + arandela): la del MOSFET alto está a +24V y la del bajo a la fase.
2. Primera prueba: fuente con límite 0.5A, **sin motor**; revisa 12V y 5V **antes** de insertar los IR2183.
3. El L7812 disipa ~1W; si se calienta mucho, disipador chico.
4. Poner el punto de GND (lado frío del shunt) cerca de T1; el plano ya lo hace.

## Firmware del ESP32
- **Nunca activar HIN y LIN de la misma fase a la vez.**
- Alto y bajo de la fase activa en PWM complementario; duty máx. ~95% (el bootstrap necesita que el bajo conduzca un instante).
- Leer los 3 Hall → 6 pasos de conmutación (la tabla depende de tu motor), rampa, zona muerta, bloqueo de cambio de sentido en marcha.
- Vigilar FAULT_N, I_SENSE y VBUS_SENSE.

## Compatibilidad
Esta placa **no es compatible** con la placa de control anterior (que entrega VR/Z-F/STOP para un driver comercial). Hace falta una versión nueva de la placa de control con un conector 2x8 que coincida con J_CTL.
