# OBD Diag — app Android para tu interfaz OBD

App de diagnóstico del vehículo con funciones parecidas a DiagZone, con interfaz rediseñada en Jetpack Compose.
Se conecta a tu interfaz OBD por **Bluetooth clásico (SPP)** o por **USB serie** (cable OTG) y habla el protocolo de texto **ELM327**.

## Qué hace

| Pantalla | Funciones |
|---|---|
| **Panel** | Medidores de arco: RPM, velocidad, refrigerante, carga, acelerador, combustible; tarjetas con voltaje de la ECU, flujo de aire, presión MAP, avance, aire de admisión y aceite. |
| **Datos** | Lista de parámetros del modo 01 con valor actual, mínimo, máximo y mini gráfica. Los PIDs que el vehículo no soporta aparecen marcados. Grabación a CSV y envío por compartir. |
| **Fallas** | Lectura de códigos almacenados, pendientes y permanentes; borrado con confirmación; datos congelados del primer código; estado de MIL y pruebas de preparación para inspección. |
| **Vehículo** | VIN, calibración, protocolo, lista de PIDs soportados y tabla de compatibilidad con los parámetros de la app. |
| **Conexión** | Selección de adaptador (Bluetooth emparejado, USB, simulador), estado, voltaje del adaptador y terminal para enviar comandos AT u OBD en hexadecimal. |

Descripciones de códigos de falla en español para los códigos genéricos más comunes (P0xxx, C, B y U); los demás se muestran con una descripción genérica por tipo.

## Obtener el APK

1. Cada cambio en `app-obd/` dispara el workflow **APK OBD Diag** (pestaña *Actions* de GitHub).
2. Al terminar, abre la ejecución y descarga el artefacto **`obd-diag-debug-apk`**. Dentro está el `.apk`.
3. Copia el `.apk` al teléfono, ábrelo y permite **instalar apps de orígenes desconocidos** cuando Android lo pida.

Para ejecutar el workflow a mano: *Actions → APK OBD Diag → Run workflow*.

También puedes compilarlo tú con Android Studio: abre la carpeta `app-obd/`, espera la sincronización de Gradle y usa *Build → Build APK(s)*.

## Conectar la interfaz

- **Bluetooth (ELM327 Bluetooth o módulo ESP32 con SPP):** empareja el adaptador desde los ajustes Bluetooth del teléfono (PIN habitual `1234` o `0000`). En la app, pestaña *Conexión → Bluetooth* y toca el dispositivo. La app usa el canal SPP estándar y, si falla, el canal RFCOMM 1 que usan muchos clones.
- **USB:** conecta el adaptador con cable OTG. Son compatibles los chips **Silicon Labs CP210x** (habituales en ESP32 DevKit) y los dispositivos **CDC-ACM** (ESP32-S2/S3 o Arduino con USB nativo). Acepta el permiso USB cuando la app lo pida.
- **Sin adaptador:** *Conexión → Iniciar simulador* muestra un motor simulado con códigos de ejemplo.

Velocidad fija: 115200 baudios en USB y el protocolo se negocia solo con el vehículo (`ATSP0`).

## Protocolo y dónde adaptarlo

La comunicación está separada en tres capas dentro de `obd-core/`:

1. `ByteLink` — canal de bytes (Bluetooth, USB o simulador).
2. `Elm327Client` — envía un comando terminado en `\r` y espera el prompt `>`.
3. `ObdService` — operaciones de diagnóstico (`0100`, `0101`, `03`, `04`, `0902`, `020200`…).

Si tu interfaz habla ELM327 (la mayoría de los adaptadores OBD del mercado), no hay que tocar nada. Si tu firmware usa otro formato, implementa tu propio `ByteLink` o adapta `ObdService` a tus comandos: el resto de la app no cambia.

## Compilar y probar sin Android

El núcleo OBD es Kotlin puro y tiene tests unitarios y de extremo a extremo contra el vehículo simulado:

```bash
cd app-obd
./gradlew :obd-core:test
```

Los 18 tests cubren el parser de respuestas, la decodificación de DTC y PIDs, el cliente ELM327 (eco, prompt, timeouts) y el servicio completo sobre el simulador.

## Estructura

```
app-obd/
├── obd-core/                       Kotlin puro: protocolo ELM327, PIDs, DTC, simulador y tests
│   └── src/main/kotlin/.../core/
│       ├── ByteLink.kt             Canal de bytes (interfaz)
│       ├── Elm327Client.kt         Comandos y prompt ">"
│       ├── ObdParser.kt            Hex, mensajes multitrama, DTC, VIN, máscaras de PIDs
│       ├── Pids.kt                 Fórmulas SAE J1979 de los parámetros en vivo
│       ├── DtcCatalog.kt           Descripciones de códigos de falla
│       ├── ObdService.kt           Operaciones de diagnóstico
│       └── SimulatedLink.kt        Vehículo simulado
└── app/                            Android (Compose + Material 3)
    └── src/main/kotlin/.../
        ├── transport/              Bluetooth SPP, USB serie (CDC-ACM y CP210x)
        ├── viewmodel/ObdViewModel  Estado, sondeo de PIDs, grabación y acciones
        └── ui/                     Tema, componentes, pantallas
```

## Limitaciones (importante)

- **Probado en unitarios y con el simulador. Aún no probado con tu hardware real.** Las rutinas Bluetooth y USB requieren el teléfono y el adaptador; si algo no conecta, la pantalla *Conexión* muestra el error y el terminal sirve para diagnosticarlo con `ATI`, `ATRV` o `ATDP`.
- Las descripciones de DTC son genéricas: un fabricante puede usar otro texto para el mismo código.
- La preparación I/M usa la interpretación SAE J1979 para motores de gasolina. En diésel los bits se interpretan distinto y no está implementado.
- Sin funciones de actuadores, codificación ni protocolos específicos de fabricante (UDS / ISO 14229).
- Los datos congelados se leen solo del primer código (cuadro 00).
- Para instalar en tu teléfono se usa el APK de depuración (firmado con la clave de depuración). Para publicarlo en Play Store hace falta una clave de firma propia.
