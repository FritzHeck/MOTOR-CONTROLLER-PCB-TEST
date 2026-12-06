package com.fritzheck.obddiag.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Pruebas de extremo a extremo: servicio OBD → cliente ELM327 → vehículo simulado. */
class ObdServiceTest {
    private lateinit var service: ObdService

    @BeforeEach
    fun setUp() {
        service = ObdService(Elm327Client(SimulatedLink()))
    }

    @Test
    fun `inicializa el adaptador e identifica el protocolo`() {
        val info = service.initialize()
        assertEquals("ELM327 v1.5", info.id)
        assertEquals("ISO 15765-4 CAN (11 bit, 500 kbps)", info.protocolName)
        assertNotNull(info.voltage)
        assertTrue(info.voltage!! in 13.0..15.0)
    }

    @Test
    fun `lee las RPM y la temperatura del refrigerante con su unidad`() {
        service.initialize()
        val rpm = service.readPid(Pids.find(0x0C)!!)
        assertNotNull(rpm)
        assertTrue(rpm!! in 600.0..1000.0)
        assertEquals(90.0, service.readPid(Pids.find(0x05)!!))
    }

    @Test
    fun `reporta los PIDs soportados en varios bloques`() {
        val supported = service.supportedPids()
        assertTrue(0x0C in supported)
        assertTrue(0x42 in supported)
        assertFalse(0x30 in supported)
    }

    @Test
    fun `lee y borra codigos de falla`() {
        service.initialize()
        assertEquals(listOf("P0133", "P0301"), service.readStoredDtcs().map { it.code })
        assertEquals("Sensor O2 B1 S1: respuesta lenta", service.readStoredDtcs().first().description)
        assertTrue(service.readPendingDtcs().isEmpty())

        assertTrue(service.clearDtcs())
        assertTrue(service.readStoredDtcs().isEmpty())
    }

    @Test
    fun `lee datos congelados del codigo guardado`() {
        service.initialize()
        val frame = service.readFreezeFrame()
        assertNotNull(frame)
        assertEquals("P0133", frame!!.dtc?.code)
        assertEquals(90.0, frame.values[0x05])
    }

    @Test
    fun `interpreta el estado de preparacion y la MIL`() {
        service.initialize()
        val readiness = service.readReadiness()
        assertNotNull(readiness)
        assertTrue(readiness!!.milOn)
        assertEquals(2, readiness.dtcCount)
        val evap = readiness.monitors.first { it.name == "Evaporativo (EVAP)" }
        assertTrue(evap.supported)
        assertFalse(evap.complete)
        assertFalse(readiness.allComplete)
    }

    @Test
    fun `lee VIN y calibracion`() {
        service.initialize()
        assertEquals(SimulatedLink.VIN, service.readVin())
        assertEquals("CALSIM2026", service.readCalibrationId())
    }

    @Test
    fun `devuelve null para un PID que el vehiculo no soporta`() {
        service.initialize()
        assertNull(service.readPidRaw(0x30))
    }

    @Test
    fun `la terminal devuelve las lineas tal cual`() {
        service.initialize()
        assertEquals(listOf("ELM327 v1.5"), service.raw("ATI"))
    }
}
