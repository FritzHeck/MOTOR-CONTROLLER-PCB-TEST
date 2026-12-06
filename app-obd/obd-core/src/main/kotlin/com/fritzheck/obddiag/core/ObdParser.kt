package com.fritzheck.obddiag.core

internal fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

internal fun ByteArray.word(index: Int): Int = (u(index) shl 8) or u(index + 1)

/**
 * Convierte las líneas de texto del ELM327 en datos OBD.
 * Soporta respuestas con espacios o sin espacios, con cabeceras CAN (N: al inicio de cada
 * fotograma) y líneas basura como "SEARCHING...", "NO DATA" o "BUS INIT: ...".
 */
object ObdParser {
    private val HEX = Regex("^[0-9A-F]+$")
    private val FRAME = Regex("^([0-9A-F]):(.*)$")

    /** "0C 1A F8" o "0C1AF8" → bytes. Devuelve null si no es hexadecimal válido. */
    fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.replace(" ", "").uppercase()
        if (clean.isEmpty() || clean.length % 2 != 0 || !HEX.matches(clean)) return null
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /**
     * Agrupa las líneas en mensajes completos. Una línea "N:datos" es un fotograma de un
     * mensaje multitrama: el fotograma "0:" inicia un mensaje y los "1:", "2:"... se concatenan.
     * Las líneas que no son hexadecimal (mensajes del adaptador) se descartan.
     */
    fun groupMessages(lines: List<String>): List<String> {
        val messages = mutableListOf<StringBuilder>()
        for (raw in lines) {
            val line = raw.trim().uppercase().replace(" ", "")
            val frame = FRAME.matchEntire(line)
            if (frame != null) {
                val hex = frame.groupValues[2]
                if (!HEX.matches(hex)) continue
                if (frame.groupValues[1] == "0" || messages.isEmpty()) {
                    messages += StringBuilder(hex)
                } else {
                    messages.last().append(hex)
                }
            } else {
                if (line.length % 2 != 0 || !HEX.matches(line)) continue
                messages += StringBuilder(line)
            }
        }
        return messages.map { it.toString() }
    }

    /**
     * Busca la respuesta a un modo/PID y devuelve sus bytes de datos (sin la cabecera).
     * Ej.: findPayload(["410C1AF8"], 0x41, 0x0C) → [0x1A, 0xF8].
     */
    fun findPayload(lines: List<String>, responseMode: Int, pid: Int? = null): ByteArray? {
        val header = if (pid == null) "%02X".format(responseMode) else "%02X%02X".format(responseMode, pid)
        for (message in groupMessages(lines)) {
            if (message.startsWith(header)) {
                return hexToBytes(message.substring(header.length)) ?: ByteArray(0)
            }
        }
        return null
    }

    /** Lee los códigos de falla de una respuesta de modo 03, 07 o 0A (pares de bytes). */
    fun parseDtcs(lines: List<String>, responseMode: Int): List<String> {
        val header = "%02X".format(responseMode)
        val codes = linkedSetOf<String>()
        for (message in groupMessages(lines)) {
            if (!message.startsWith(header)) continue
            val data = hexToBytes(message.substring(header.length)) ?: continue
            var i = 0
            while (i + 1 < data.size) {
                val a = data.u(i)
                val b = data.u(i + 1)
                if (a != 0 || b != 0) codes += decodeDtc(a, b) // 0000 es relleno
                i += 2
            }
        }
        return codes.toList()
    }

    /**
     * Decodifica dos bytes de DTC según SAE J2012:
     * bits 7-6 = tipo (P, C, B, U), bits 5-4 = primer dígito, resto = 3 dígitos hexadecimales.
     * Ej.: 0x01 0x33 → "P0133"; 0x43 0x12 → "C0312".
     */
    fun decodeDtc(a: Int, b: Int): String {
        val type = when ((a shr 6) and 0x03) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val digit1 = (a shr 4) and 0x03
        return "%c%d%X%02X".format(type, digit1, a and 0x0F, b)
    }

    /**
     * Texto ASCII de una respuesta del modo 09 (VIN, calibración). El primer byte de los
     * datos es el número de elementos y se descarta.
     */
    fun parseAscii(payload: ByteArray): String = buildString {
        for (i in 1 until payload.size) {
            val c = payload.u(i)
            if (c in 0x21..0x7E) append(c.toChar())
        }
    }

    /**
     * Decodifica la máscara de PIDs soportados del PID 00/20/40/60 (4 bytes).
     * El bit más significativo del primer byte corresponde a base+1.
     */
    fun supportedFromMask(payload: ByteArray, base: Int): Set<Int> {
        val out = mutableSetOf<Int>()
        for (i in 0 until minOf(4, payload.size)) {
            val byte = payload.u(i)
            for (bit in 0 until 8) {
                if ((byte and (0x80 shr bit)) != 0) out += base + i * 8 + bit + 1
            }
        }
        return out
    }
}
