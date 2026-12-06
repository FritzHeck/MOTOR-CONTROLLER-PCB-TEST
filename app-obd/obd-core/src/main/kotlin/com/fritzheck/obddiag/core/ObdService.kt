package com.fritzheck.obddiag.core

data class AdapterInfo(
    val id: String,
    val voltage: Double?,
    val protocolName: String,
)

data class Dtc(val code: String, val description: String)

/** Datos congelados en el momento en que se guardó el último código (modo 02). */
data class FreezeFrame(val dtc: Dtc?, val values: Map<Int, Double>)

data class MonitorStatus(val name: String, val supported: Boolean, val complete: Boolean)

/** Estado de preparación para inspección (modo 01 PID 01). */
data class Readiness(val milOn: Boolean, val dtcCount: Int, val monitors: List<MonitorStatus>) {
    val allComplete: Boolean get() = monitors.filter { it.supported }.all { it.complete }
}

/**
 * Operaciones de diagnóstico de alto nivel sobre un [Elm327Client]: configuración del adaptador,
 * datos en vivo, códigos de falla, datos congelados, preparación I/M e información del vehículo.
 * Todas las funciones bloquean hasta recibir respuesta: llamarlas desde un hilo de E/S.
 */
class ObdService(private val client: Elm327Client) {

    /** Configura el adaptador (ELM327) para hablar con cualquier protocolo del vehículo. */
    fun initialize(): AdapterInfo {
        val reset = client.send("ATZ", timeoutMs = 4000)
        if (reset.lines.isEmpty()) {
            throw ObdException("El adaptador no responde. Revisa que esté encendido y conectado.")
        }
        // Sin eco, sin saltos de línea extra, sin espacios, sin cabeceras, protocolo automático.
        listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { client.send(it) }
        val id = client.send("ATI").lines.firstOrNull() ?: reset.lines.first()
        val protocolCode = client.send("ATDPN").lines.firstOrNull()?.removePrefix("A")?.trim().orEmpty()
        return AdapterInfo(
            id = id,
            voltage = batteryVoltage(),
            protocolName = PROTOCOLS[protocolCode] ?: "Desconocido ($protocolCode)",
        )
    }

    /** Voltaje de la alimentación del adaptador (ATRV), que suele ser la batería. */
    fun batteryVoltage(): Double? = client.send("ATRV").lines.firstOrNull()
        ?.let { Regex("""\d+(\.\d+)?""").find(it)?.value?.toDoubleOrNull() }

    /** PIDs del modo 01 que la ECU declara soportados (consulta 00, 20, 40 y 60). */
    fun supportedPids(): Set<Int> {
        val result = mutableSetOf<Int>()
        var base = 0x00
        while (base <= 0x60) {
            val payload = ObdParser.findPayload(client.send("01%02X".format(base)).lines, 0x41, base) ?: break
            val found = ObdParser.supportedFromMask(payload, base)
            result += found
            if ((base + 0x20) !in found) break // el último bit indica si existe el siguiente bloque
            base += 0x20
        }
        return result
    }

    /** Lee un parámetro del modo 01 y lo convierte a su unidad. Null si la ECU no responde. */
    fun readPid(def: PidDef): Double? {
        val payload = readPidRaw(def.pid) ?: return null
        return runCatching { def.decode(payload) }.getOrNull()
    }

    /** Bytes de datos crudos de un PID del modo 01. */
    fun readPidRaw(pid: Int): ByteArray? {
        val response = client.send("01%02X".format(pid))
        return ObdParser.findPayload(response.lines, 0x41, pid)
    }

    fun readStoredDtcs(): List<Dtc> = readDtcs(0x03)

    fun readPendingDtcs(): List<Dtc> = readDtcs(0x07)

    fun readPermanentDtcs(): List<Dtc> = readDtcs(0x0A)

    private fun readDtcs(service: Int): List<Dtc> {
        val response = client.send("%02X".format(service), timeoutMs = 5000)
        return ObdParser.parseDtcs(response.lines, service + 0x40).map { Dtc(it, DtcCatalog.describe(it)) }
    }

    /** Borra los códigos y el estado de MIL (modo 04). True si la ECU confirma el borrado. */
    fun clearDtcs(): Boolean {
        val response = client.send("04", timeoutMs = 5000)
        return response.lines.any { it.startsWith("44") }
    }

    /**
     * Datos congelados del primer código guardado (modo 02, cuadro 00).
     * Null si el vehículo no tiene datos congelados.
     */
    fun readFreezeFrame(): FreezeFrame? {
        val dtcPayload = ObdParser.findPayload(client.send("020200").lines, 0x42, 0x02) ?: return null
        val dtcBytes = dtcPayload.copyOfRange(minOf(1, dtcPayload.size), dtcPayload.size) // quita nº de cuadro
        val dtc = if (dtcBytes.size >= 2 && (dtcBytes.u(0) != 0 || dtcBytes.u(1) != 0)) {
            val code = ObdParser.decodeDtc(dtcBytes.u(0), dtcBytes.u(1))
            Dtc(code, DtcCatalog.describe(code))
        } else {
            null
        }

        val values = linkedMapOf<Int, Double>()
        for (def in FREEZE_PIDS) {
            val payload = ObdParser.findPayload(client.send("02%02X00".format(def.pid)).lines, 0x42, def.pid)
                ?: continue
            val frameData = payload.copyOfRange(minOf(1, payload.size), payload.size)
            runCatching { def.decode(frameData) }.getOrNull()?.let { values[def.pid] = it }
        }
        return FreezeFrame(dtc, values)
    }

    /** Estado de MIL y de las pruebas de preparación (modo 01 PID 01), según SAE J1979 (gasolina). */
    fun readReadiness(): Readiness? {
        val p = ObdParser.findPayload(client.send("0101").lines, 0x41, 0x01) ?: return null
        if (p.size < 4) return null
        val a = p.u(0)
        val b = p.u(1)
        val c = p.u(2)
        val d = p.u(3)

        val monitors = mutableListOf<MonitorStatus>()
        // Byte B: bits 0-2 = disponible; bits 4-6 = 1 si la prueba aún no está completa.
        CONTINUOUS_MONITORS.forEachIndexed { i, name ->
            monitors += MonitorStatus(
                name = name,
                supported = (b and (1 shl i)) != 0,
                complete = (b and (1 shl (i + 4))) == 0,
            )
        }
        // Byte C: disponible; byte D: 1 = prueba incompleta.
        NON_CONTINUOUS_MONITORS.forEachIndexed { i, name ->
            monitors += MonitorStatus(
                name = name,
                supported = (c and (1 shl i)) != 0,
                complete = (d and (1 shl i)) == 0,
            )
        }
        return Readiness(milOn = (a and 0x80) != 0, dtcCount = a and 0x7F, monitors = monitors)
    }

    fun readVin(): String? = readInfo(0x02)?.take(17)

    fun readCalibrationId(): String? = readInfo(0x04)

    private fun readInfo(pid: Int): String? {
        val response = client.send("09%02X".format(pid), timeoutMs = 4000)
        val payload = ObdParser.findPayload(response.lines, 0x49, pid) ?: return null
        return ObdParser.parseAscii(payload).ifBlank { null }
    }

    /** Envía un comando tal cual (terminal avanzada) y devuelve sus líneas. */
    fun raw(command: String): List<String> = client.send(command, timeoutMs = 4000).lines

    companion object {
        val PROTOCOLS: Map<String, String> = mapOf(
            "0" to "Automático",
            "1" to "SAE J1850 PWM",
            "2" to "SAE J1850 VPW",
            "3" to "ISO 9141-2",
            "4" to "ISO 14230-4 KWP (5 baudios)",
            "5" to "ISO 14230-4 KWP (rápido)",
            "6" to "ISO 15765-4 CAN (11 bit, 500 kbps)",
            "7" to "ISO 15765-4 CAN (29 bit, 500 kbps)",
            "8" to "ISO 15765-4 CAN (11 bit, 250 kbps)",
            "9" to "ISO 15765-4 CAN (29 bit, 250 kbps)",
        )

        private val CONTINUOUS_MONITORS = listOf("Fallo de encendido", "Sistema de combustible", "Componentes")

        private val NON_CONTINUOUS_MONITORS = listOf(
            "Catalizador", "Catalizador calentado", "Evaporativo (EVAP)", "Aire secundario",
            "Refrigerante A/C", "Sensor de O2", "Calefactor del sensor O2", "EGR / VVT",
        )

        private val FREEZE_PIDS: List<PidDef> = Pids.all.filter { it.pid in setOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F) }
    }
}
