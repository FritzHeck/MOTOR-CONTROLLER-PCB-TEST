package com.fritzheck.obddiag.core

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ObdParserTest {

    @Test
    fun `convierte hexadecimal con o sin espacios`() {
        assertArrayEquals(byteArrayOf(0x1A, 0xF8.toByte()), ObdParser.hexToBytes("1A F8"))
        assertArrayEquals(byteArrayOf(0x1A, 0xF8.toByte()), ObdParser.hexToBytes("1af8"))
        assertNull(ObdParser.hexToBytes("1AF"))
        assertNull(ObdParser.hexToBytes("NO DATA"))
    }

    @Test
    fun `decodifica codigos DTC segun SAE J2012`() {
        assertEquals("P0133", ObdParser.decodeDtc(0x01, 0x33))
        assertEquals("C0312", ObdParser.decodeDtc(0x43, 0x12))
        assertEquals("U1000", ObdParser.decodeDtc(0xD0, 0x00))
        assertEquals("B1A2B", ObdParser.decodeDtc(0x9A, 0x2B))
    }

    @Test
    fun `extrae datos de un PID ignorando basura del adaptador`() {
        val lines = listOf("SEARCHING...", "41 0C 1A F8", "BUS INIT: ...OK", ">")
        assertArrayEquals(byteArrayOf(0x1A, 0xF8.toByte()), ObdParser.findPayload(lines, 0x41, 0x0C))
        assertNull(ObdParser.findPayload(listOf("NO DATA"), 0x41, 0x0C))
    }

    @Test
    fun `lee codigos de falla y omite relleno 0000`() {
        assertEquals(listOf("P0133", "P0301"), ObdParser.parseDtcs(listOf("43013303010000"), 0x43))
        assertEquals(emptyList<String>(), ObdParser.parseDtcs(listOf("NO DATA"), 0x43))
        assertEquals(emptyList<String>(), ObdParser.parseDtcs(listOf("4300000000"), 0x43))
    }

    @Test
    fun `reconstruye el VIN de una respuesta multitrama`() {
        val vin = "WVWZZZ1JZXW000001"
        val hex = vin.map { "%02X".format(it.code) }.joinToString("")
        val lines = listOf("0:490201" + hex.substring(0, 8), "1:" + hex.substring(8, 22), "2:" + hex.substring(22))
        val payload = ObdParser.findPayload(lines, 0x49, 0x02)
        assertEquals(vin, ObdParser.parseAscii(payload!!))
    }

    @Test
    fun `decodifica la mascara de PIDs soportados`() {
        val payload = ObdParser.hexToBytes("BE3FA813")!!
        val expected = setOf(1, 3, 4, 5, 6, 7, 11, 12, 13, 14, 15, 16, 17, 19, 21, 28, 31, 32)
        assertEquals(expected, ObdParser.supportedFromMask(payload, 0x00))
    }
}
