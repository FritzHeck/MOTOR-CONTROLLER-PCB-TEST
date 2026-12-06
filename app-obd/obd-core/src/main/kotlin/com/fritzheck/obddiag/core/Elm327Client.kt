package com.fritzheck.obddiag.core

/** Error de comunicación con el adaptador o con el vehículo. */
class ObdException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Respuesta de un comando ELM327 ya separada en líneas útiles (sin eco ni prompt).
 * [timedOut] indica que el adaptador no terminó con ">" dentro del tiempo límite.
 */
data class ObdResponse(
    val command: String,
    val lines: List<String>,
    val timedOut: Boolean,
) {
    /** El adaptador no reconoce el comando. */
    val unknownCommand: Boolean get() = lines.any { it == "?" }

    /** La ECU no respondió a esa petición (normal si el vehículo no soporta el dato). */
    val noData: Boolean get() = lines.any { it == "NO DATA" }

    /** Fallo de bus o de conexión con la ECU. */
    val busError: Boolean get() = lines.any {
        it.startsWith("UNABLE TO CONNECT") || it.startsWith("BUS ERROR") ||
            it.startsWith("CAN ERROR") || it.startsWith("BUFFER FULL") || it.startsWith("DATA ERROR")
    }
}

/**
 * Cliente del protocolo de texto ELM327: comandos AT (configuración) y comandos OBD en hexadecimal.
 * Cada comando se envía terminado en "\r" y la respuesta acaba con el carácter ">".
 */
class Elm327Client(private val link: ByteLink) : AutoCloseable {

    /**
     * Envía [command] y espera hasta el prompt ">". Está sincronizado: solo una consulta
     * viaja por el canal a la vez, así las respuestas nunca se mezclan entre hilos.
     */
    @Synchronized
    fun send(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ObdResponse {
        val cmd = command.trim().uppercase()
        link.write((cmd + "\r").toByteArray(Charsets.US_ASCII))

        val raw = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        var timedOut = false
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) {
                timedOut = true
                break
            }
            val b = link.readByte(remaining)
            if (b < 0) {
                timedOut = true
                break
            }
            if (b == PROMPT) break
            raw.append(b.toChar())
        }

        val lines = raw.split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .let { if (it.isNotEmpty() && it.first().uppercase() == cmd) it.drop(1) else it } // eco
        return ObdResponse(cmd, lines, timedOut)
    }

    override fun close() = link.close()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2500L
        private const val PROMPT = '>'.code
    }
}
