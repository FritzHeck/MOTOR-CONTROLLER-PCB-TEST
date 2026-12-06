package com.fritzheck.obddiag.core

/**
 * Parámetro del modo 01 (datos en vivo). [decode] convierte los bytes de datos a la unidad [unit]
 * según las fórmulas de SAE J1979.
 */
class PidDef(
    val pid: Int,
    val name: String,
    val unit: String,
    val decimals: Int,
    val min: Double,
    val max: Double,
    val decode: (ByteArray) -> Double,
) {
    /** Código hexadecimal de dos dígitos, ej. "0C". */
    val code: String get() = "%02X".format(pid)
}

object Pids {
    val all: List<PidDef> = listOf(
        PidDef(0x04, "Carga del motor", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x05, "Temperatura del refrigerante", "°C", 0, -40.0, 150.0) { it.u(0) - 40.0 },
        PidDef(0x06, "Ajuste corto plazo de combustible B1", "%", 1, -100.0, 99.2) { (it.u(0) - 128) * 100.0 / 128.0 },
        PidDef(0x07, "Ajuste largo plazo de combustible B1", "%", 1, -100.0, 99.2) { (it.u(0) - 128) * 100.0 / 128.0 },
        PidDef(0x0A, "Presión del riel de combustible", "kPa", 0, 0.0, 765.0) { it.u(0) * 3.0 },
        PidDef(0x0B, "Presión absoluta en admisión (MAP)", "kPa", 0, 0.0, 255.0) { it.u(0).toDouble() },
        PidDef(0x0C, "Revoluciones del motor", "rpm", 0, 0.0, 8000.0) { it.word(0) / 4.0 },
        PidDef(0x0D, "Velocidad del vehículo", "km/h", 0, 0.0, 255.0) { it.u(0).toDouble() },
        PidDef(0x0E, "Avance de encendido", "°", 1, -64.0, 63.5) { it.u(0) / 2.0 - 64.0 },
        PidDef(0x0F, "Temperatura del aire de admisión", "°C", 0, -40.0, 215.0) { it.u(0) - 40.0 },
        PidDef(0x10, "Flujo de aire (MAF)", "g/s", 2, 0.0, 655.35) { it.word(0) / 100.0 },
        PidDef(0x11, "Posición del acelerador", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x14, "Sonda O2 B1 S1 (voltaje)", "V", 3, 0.0, 1.275) { it.u(0) / 200.0 },
        PidDef(0x1F, "Tiempo desde el arranque", "s", 0, 0.0, 65535.0) { it.word(0).toDouble() },
        PidDef(0x21, "Distancia con MIL encendida", "km", 0, 0.0, 65535.0) { it.word(0).toDouble() },
        PidDef(0x2C, "EGR comandado", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x2D, "Error de EGR", "%", 1, -100.0, 99.2) { (it.u(0) - 128) * 100.0 / 128.0 },
        PidDef(0x2E, "Purga EVAP comandada", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x2F, "Nivel de combustible", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x31, "Distancia desde el último borrado", "km", 0, 0.0, 65535.0) { it.word(0).toDouble() },
        PidDef(0x33, "Presión barométrica", "kPa", 0, 0.0, 255.0) { it.u(0).toDouble() },
        PidDef(0x42, "Voltaje de la ECU", "V", 2, 0.0, 65.535) { it.word(0) / 1000.0 },
        PidDef(0x45, "Posición relativa del acelerador", "%", 1, 0.0, 100.0) { it.u(0) * 100.0 / 255.0 },
        PidDef(0x46, "Temperatura ambiente", "°C", 0, -40.0, 215.0) { it.u(0) - 40.0 },
        PidDef(0x5C, "Temperatura del aceite", "°C", 0, -40.0, 210.0) { it.u(0) - 40.0 },
        PidDef(0x5E, "Consumo de combustible", "L/h", 2, 0.0, 3276.75) { it.word(0) / 20.0 },
    )

    private val byPid: Map<Int, PidDef> = all.associateBy { it.pid }

    fun find(pid: Int): PidDef? = byPid[pid]
}
