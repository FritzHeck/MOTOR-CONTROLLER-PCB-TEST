package com.fritzheck.obddiag.core

/**
 * Canal de bytes bidireccional sobre el que habla el protocolo ELM327.
 * Implementaciones: Bluetooth SPP, USB serie (en la app) y [SimulatedLink] (pruebas).
 */
interface ByteLink : AutoCloseable {
    /** Envía bytes tal cual al adaptador. */
    fun write(data: ByteArray)

    /** Devuelve el siguiente byte recibido, o -1 si vence [timeoutMs] sin datos. */
    fun readByte(timeoutMs: Long): Int
}
