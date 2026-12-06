package com.fritzheck.obddiag.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Enlace de prueba: responde a cada comando con lo que devuelve [reply]. */
private class ScriptedLink(private val reply: (String) -> String) : ByteLink {
    private val inbox = ArrayDeque<Int>()
    private val buffer = StringBuilder()
    val sent = mutableListOf<String>()

    override fun write(data: ByteArray) {
        for (b in data) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c == '\r') {
                val command = buffer.toString()
                buffer.setLength(0)
                sent += command
                reply(command).forEach { inbox.addLast(it.code) }
            } else {
                buffer.append(c)
            }
        }
    }

    override fun readByte(timeoutMs: Long): Int = inbox.removeFirstOrNull() ?: -1

    override fun close() {}
}

class Elm327ClientTest {

    @Test
    fun `quita el eco y el prompt de la respuesta`() {
        val link = ScriptedLink { "010C\r41 0C 1A F8\r\r>" }
        val response = Elm327Client(link).send("010C")
        assertEquals(listOf("41 0C 1A F8"), response.lines)
        assertFalse(response.timedOut)
        assertEquals(listOf("010C"), link.sent)
    }

    @Test
    fun `reconoce NO DATA y comandos desconocidos`() {
        val client = Elm327Client(ScriptedLink { "NO DATA\r\r>" })
        assertTrue(client.send("0907").noData)

        val unknown = Elm327Client(ScriptedLink { "?\r\r>" }).send("XYZ")
        assertTrue(unknown.unknownCommand)
    }

    @Test
    fun `marca timeout cuando el adaptador no envia el prompt`() {
        val response = Elm327Client(ScriptedLink { "41 0C" }).send("010C", timeoutMs = 50)
        assertTrue(response.timedOut)
    }
}
