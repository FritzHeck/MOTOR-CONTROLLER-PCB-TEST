package com.fritzheck.obddiag.core

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sin

/**
 * Adaptador ELM327 + vehículo simulados. Responde como un motor real en ralentí:
 * sirve para probar la app sin hardware y para las pruebas unitarias.
 */
class SimulatedLink(private val clock: () -> Long = System::currentTimeMillis) : ByteLink {
    private val inbox = LinkedBlockingQueue<Int>()
    private val input = StringBuilder()
    private val startedAt = clock()
    private var echo = true
    private val dtcs = mutableListOf("P0133", "P0301")
    private var milOn = true

    override fun write(data: ByteArray) {
        for (b in data) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c == '\r') {
                val command = input.toString().trim().uppercase()
                input.setLength(0)
                if (command.isNotEmpty()) respond(command)
            } else {
                input.append(c)
            }
        }
    }

    override fun readByte(timeoutMs: Long): Int = inbox.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: -1

    override fun close() {}

    private fun respond(command: String) {
        val body = if (command.startsWith("AT")) atAnswer(command) else obdAnswer(command)
        val text = (if (echo) command + "\r" else "") + body + "\r\r>"
        text.forEach { inbox.put(it.code) }
    }

    private fun atAnswer(cmd: String): String = when (cmd) {
        "ATZ" -> {
            echo = true
            "ELM327 v1.5"
        }
        "ATE0" -> {
            echo = false
            "OK"
        }
        "ATI" -> "ELM327 v1.5"
        "ATRV" -> "%.1fV".format(13.8 + 0.2 * sin(elapsed() / 5.0))
        "ATDPN" -> "A6"
        else -> "OK"
    }

    private fun obdAnswer(cmd: String): String {
        val t = elapsed()
        return when {
            cmd == "03" -> if (dtcs.isEmpty()) "NO DATA" else "43" + dtcs.joinToString("") { encodeDtc(it) }
            cmd == "07" || cmd == "0A" -> "NO DATA"
            cmd == "04" -> {
                dtcs.clear()
                milOn = false
                "44"
            }
            cmd == "0101" -> {
                val a = (if (milOn) 0x80 else 0) or dtcs.size
                "41" + "01" + hexOf(a, 0x07, 0x05, 0x04)
            }
            cmd == "020200" -> if (dtcs.isEmpty()) "NO DATA" else "420200" + encodeDtc(dtcs.first())
            Regex("02[0-9A-F]{2}00").matches(cmd) -> {
                val pid = cmd.substring(2, 4).toInt(16)
                val data = valueBytes(pid, t)
                if (data == null) "NO DATA" else "42%02X00".format(pid) + hexOf(*data)
            }
            cmd == "0902" -> vinFrames()
            cmd == "0904" -> "490401" + "CALSIM2026".map { "%02X".format(it.code) }.joinToString("")
            cmd in setOf("0100", "0120", "0140", "0160") -> {
                val base = cmd.substring(2, 4).toInt(16)
                "41%02X".format(base) + supportMask(base)
            }
            Regex("01[0-9A-F]{2}").matches(cmd) -> {
                val pid = cmd.substring(2, 4).toInt(16)
                val data = valueBytes(pid, t)
                if (data == null) "NO DATA" else "41%02X".format(pid) + hexOf(*data)
            }
            else -> "NO DATA"
        }
    }

    /** Bytes de datos del PID en el instante [t] (segundos desde que arrancó el simulador). */
    private fun valueBytes(pid: Int, t: Double): ByteArray? {
        fun one(v: Double) = byteArrayOf(v.toInt().coerceIn(0, 255).toByte())
        fun two(v: Int) = byteArrayOf((v shr 8).toByte(), (v and 0xFF).toByte())
        return when (pid) {
            0x04 -> one((0.30 + 0.08 * sin(t)) * 255)
            0x05 -> one(130.0)                                   // 90 °C
            0x06 -> one(130.0)
            0x07 -> one(124.0)
            0x0A -> one(100.0)                                   // 300 kPa
            0x0B -> one(35.0)
            0x0C -> two(((780 + 90 * sin(t / 2.3)) * 4).toInt())
            0x0D -> one(maxOf(0.0, 45 * (1 + sin(t / 9))))
            0x0E -> one(152.0)                                   // 12°
            0x0F -> one(70.0)                                    // 30 °C
            0x10 -> two(450)                                     // 4.5 g/s
            0x11 -> one(0.13 * 255)
            0x14 -> byteArrayOf(90, 128.toByte())                // 0.45 V, sin ajuste
            0x1F -> two(t.toInt())
            0x21 -> two(15234)
            0x2F -> one(0.62 * 255)
            0x31 -> two(120)
            0x33 -> one(101.0)
            0x42 -> two(14100)                                   // 14.1 V
            0x46 -> one(65.0)
            0x5C -> one(135.0)
            else -> null
        }
    }

    private fun supportMask(base: Int): String {
        var bits = 0L
        val continues = SUPPORTED.any { it > base + 0x20 }
        for (i in 0 until 32) {
            val pid = base + i + 1
            if (pid in SUPPORTED || (i == 31 && continues)) bits = bits or (1L shl (31 - i))
        }
        return "%08X".format(bits)
    }

    private fun vinFrames(): String {
        val bytes = byteArrayOf(0x49, 0x02, 0x01) + VIN.toByteArray(Charsets.US_ASCII)
        return bytes.toList().chunked(7)
            .mapIndexed { i, chunk -> "$i:" + chunk.joinToString("") { "%02X".format(it) } }
            .joinToString("\r")
    }

    private fun elapsed(): Double = (clock() - startedAt) / 1000.0

    private fun hexOf(vararg bytes: Int): String = bytes.joinToString("") { "%02X".format(it) }

    private fun hexOf(vararg bytes: Byte): String = bytes.joinToString("") { "%02X".format(it) }

    private fun encodeDtc(code: String): String {
        val type = when (code[0]) {
            'P' -> 0
            'C' -> 1
            'B' -> 2
            else -> 3
        }
        val a = (type shl 6) or (code[1].digitToInt() shl 4) or code[2].digitToInt(16)
        val b = code.substring(3, 5).toInt(16)
        return "%02X%02X".format(a, b)
    }

    companion object {
        const val VIN = "WVWZZZ1JZXW000001"

        private val SUPPORTED: Set<Int> = setOf(
            0x01, 0x04, 0x05, 0x06, 0x07, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x14,
            0x1F, 0x21, 0x2F, 0x31, 0x33, 0x42, 0x46, 0x5C,
        )
    }
}
