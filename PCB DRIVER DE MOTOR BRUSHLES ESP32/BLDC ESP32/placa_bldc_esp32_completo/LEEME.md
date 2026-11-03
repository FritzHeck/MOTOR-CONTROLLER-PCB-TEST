# Placa de control BLDC 24V con ESP32 (acelerador + cambio de giro) — RUTEADA

Placa de 97 × 60 mm, 2 capas, todo en through-hole, organizada por bloques: entradas (acelerador y switch) a la izquierda, ESP32 en vertical al centro con el USB hacia el borde inferior, alimentación abajo a la izquierda y salidas al driver a la derecha. Es la **placa de control**: lee el acelerador y el switch
de sentido, y entrega al driver de motor una señal de velocidad de 0–5V, el sentido y el stop.
La potencia del motor NO pasa por esta placa: batería → fusible → driver → motor.

> **Ojo:** esta placa entrega VR / Z-F / STOP para un driver *comercial*. **No es compatible** con la placa `driver_bldc_24v` (la que lleva los MOSFET e IR2183), que se controla con 6 señales HIN/LIN desde un conector 2x8. Para usar las dos juntas hace falta una versión nueva de esta placa.

## Archivos
| Archivo | Para qué |
|---|---|
| `vista_previa.png` | Vista ruteada. Rojo = capa superior, azul = capa inferior, círculos blancos = vías, fondo gris-azul = plano de GND |
| `placa_bldc_esp32.kicad_pcb` | KiCad 7/8/9: huellas, redes, **pistas, vías y zonas de GND en ambas capas**, contorno y agujeros M3 |
| `placa_bldc_esp32.dxf` | FreeCAD (Archivo → Importar), LibreCAD, Fusion. mm. Capas `PISTAS_SUPERIOR`, `PISTAS_INFERIOR`, `VIAS`, pads, taladros... (el plano GND no está dibujado, se rellena en KiCad) |
| `lista_materiales.csv`, `lista_conexiones.csv` | Piezas y qué pin va con qué pin |
| `generador/` | Scripts Python. Cambia posiciones en `bldc_board.py` y ejecuta `python3 build_ctrl_ruteado.py` (rutea, verifica y regenera todo) |

## Ruteo
- Pistas solo a 0°, 45° y 90°; la capa superior prefiere horizontales y la inferior verticales; diagonales solo como chaflán de esquina.
- **Anchos**: señales 0.4 mm; +5V 0.8 mm; +24V (entrada, fusible, protecciones) 1.0 mm. Esta placa solo mueve unos 100 mA, no necesita más.
- **Plano de GND en las dos capas** (a 0.4 mm de cualquier otra red). Los tres pines de masa del ESP32 (J2-14, J3-1, J3-7) van a GND, lo que da un retorno mucho mejor que el original (solo uno).
- 6 vías en total. El +5V para el lado derecho (amplificador y LED) corre en línea recta por el borde inferior, bajo el módulo.

### Lo que verifiqué (con mis propias comprobaciones en Python)
- 0 conexiones sin rutear y 0 violaciones de distancia: separación mínima real 0.3 mm entre cobre de redes distintas.
- Todas las redes quedan unidas; todos los pads GND caen en un solo grupo del plano.
- El `.kicad_pcb` tiene paréntesis balanceados y todas las redes declaradas.

## Mapa de pines del ESP32
| Función | GPIO | Notas |
|---|---|---|
| Acelerador (ADC) | 36 | Solo entrada, ADC1. Divisor 10k/20k: 4,2V → 2,8V. Si el cable se corta, lee ~0 V |
| Switch de sentido | 25 | Entre el pin y GND, con `INPUT_PULLUP` |
| PWM de velocidad | 22 | Filtro RC doble + amplificador ×1,5 → 0–5V hacia VR del driver |
| Sentido (salida) | 21 | Transistor open-collector hacia Z/F |
| Stop/freno (salida) | 18 | Transistor open-collector hacia STOP/BRAKE |
| LED de falla | 19 | Con resistencia de 330 Ω |

## Conexión
- **T1**: 24V tomados de la batería después del fusible general y el interruptor, y GND.
- **T2**: acelerador (+5V, señal, GND). Verifica los colores con el multímetro.
- **T3**: switch de sentido entre pin 1 y GND.
- **T4** (borne inferior derecho): al driver. De derecha a izquierda: GND, VR (velocidad), Z/F (sentido), STOP/BRAKE.

## Verifica antes de fabricar
1. **Medidas del ESP32**: asumí DevKitC de 38 pines con 25,4 mm entre filas y pines según el diagrama de Espressif. Los clones varían; mide la tuya con calibre. Los valores están al inicio de `bldc_board.py`.
2. **Pinout del BC547**: la huella asume C-B-E mirando la cara plana. Otros transistores TO-92 (2N2222, 2N3904) tienen otro orden.
3. **TSR 1-2450**: confirma en su hoja de datos el rango de entrada y la corriente.
4. **Entrada VR del driver**: revisa cómo habilita tu driver la velocidad externa (algunos tienen potenciómetro o puente que hay que desactivar) y qué nivel lógico usan Z/F y STOP.
5. El diodo D1 y el TVS D5 protegen solo esta placa, no al driver.
6. Todas las huellas son genéricas: contrástalas con las hojas de datos de lo que compres.

## Lo que NO incluye
- Modelos 3D de los componentes.
- Firmware del ESP32 (rampa de aceleración, zona muerta, bloqueo de reversa con el motor en marcha).
- **No pude abrir el archivo en KiCad aquí.** Al abrirlo, **pulsa B para rellenar las zonas de GND** y corre el DRC. La vista previa del plano es una aproximación; KiCad lo rellenará con sus reglas (relieve térmico).
