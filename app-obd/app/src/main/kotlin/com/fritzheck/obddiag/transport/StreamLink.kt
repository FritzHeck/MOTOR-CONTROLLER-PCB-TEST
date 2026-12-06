package com.fritzheck.obddiag.transport

import com.fritzheck.obddiag.core.ByteLink
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Enlace sobre streams bloqueantes (Bluetooth RFCOMM). Un hilo lector vuelca los bytes
 * recibidos en una cola para que [readByte] pueda esperar con tiempo límite.
 */
class StreamLink(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClose: () -> Unit,
) : ByteLink {

    private val queue = LinkedBlockingQueue<Int>()

    @Volatile
    private var running = true

    @Volatile
    private var peerClosed = false

    private val reader = Thread {
        try {
            while (running) {
                val b = input.read()
                if (b < 0) break
                queue.put(b)
            }
        } catch (e: IOException) {
            // El canal se cerró: write() lo notará en el siguiente envío.
        }
        peerClosed = true
    }.apply {
        isDaemon = true
        name = "obd-stream-reader"
        start()
    }

    override fun write(data: ByteArray) {
        if (peerClosed) throw IOException("La conexión Bluetooth se cerró")
        output.write(data)
        output.flush()
    }

    override fun readByte(timeoutMs: Long): Int = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: -1

    override fun close() {
        running = false
        onClose()
    }
}
