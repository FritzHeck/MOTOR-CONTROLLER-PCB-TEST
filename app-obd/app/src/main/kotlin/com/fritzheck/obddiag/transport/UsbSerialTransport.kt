package com.fritzheck.obddiag.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.fritzheck.obddiag.core.ByteLink
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Puerto serie por USB OTG, sin librerías externas. Soporta:
 *  - CDC-ACM (ESP32-S2/S3 con USB nativo, Arduino con USB nativo).
 *  - Silicon Labs CP210x (la mayoría de los ESP32 DevKit y adaptadores USB-UART con este chip).
 */
object UsbSerialTransport {

    private const val ACTION_USB_PERMISSION = "com.fritzheck.obddiag.USB_PERMISSION"
    private const val CP210X_VENDOR_ID = 0x10C4
    private const val CDC_DATA_CLASS = 0x0A
    private const val CDC_CONTROL_CLASS = 0x02

    // Peticiones CP210x (Silicon Labs AN571).
    private const val CP210X_REQ_TYPE = 0x41
    private const val CP210X_IFC_ENABLE = 0x00
    private const val CP210X_SET_LINE_CTL = 0x03
    private const val CP210X_SET_MHS = 0x07
    private const val CP210X_SET_BAUDRATE = 0x1E

    // Peticiones CDC-ACM (USB CDC 1.2).
    private const val CDC_REQ_TYPE = 0x21
    private const val CDC_SET_LINE_CODING = 0x20
    private const val CDC_SET_CONTROL_LINE_STATE = 0x22

    private const val CONTROL_TIMEOUT_MS = 1000
    private const val READ_POLL_MS = 100

    fun supportedDevices(context: Context): List<UsbDevice> {
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        return usb.deviceList.values.filter { findPort(it) != null }
    }

    /**
     * Abre el puerto y lo configura a [baud] baudios, 8N1. Pide permiso al usuario si hace falta.
     * Lanza [IOException] si el dispositivo no tiene un puerto compatible.
     */
    suspend fun open(context: Context, device: UsbDevice, baud: Int = 115200): ByteLink {
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val port = findPort(device) ?: throw IOException("Dispositivo USB sin puerto serie compatible")
        if (!usb.hasPermission(device) && !requestPermission(context, usb, device)) {
            throw IOException("Permiso USB denegado")
        }
        val connection = usb.openDevice(device) ?: throw IOException("No se pudo abrir el dispositivo USB")
        if (!connection.claimInterface(port.dataInterface, true)) {
            connection.close()
            throw IOException("No se pudo reclamar la interfaz USB")
        }

        if (port.cp210x) {
            connection.controlTransfer(CP210X_REQ_TYPE, CP210X_IFC_ENABLE, 0x0001, 0, null, 0, CONTROL_TIMEOUT_MS)
            connection.controlTransfer(CP210X_REQ_TYPE, CP210X_SET_BAUDRATE, 0, 0, littleEndian32(baud), 4, CONTROL_TIMEOUT_MS)
            connection.controlTransfer(CP210X_REQ_TYPE, CP210X_SET_LINE_CTL, 0x0800, 0, null, 0, CONTROL_TIMEOUT_MS)
            connection.controlTransfer(CP210X_REQ_TYPE, CP210X_SET_MHS, 0x0303, 0, null, 0, CONTROL_TIMEOUT_MS)
        } else {
            val lineCoding = littleEndian32(baud) + byteArrayOf(0, 0, 8) // 1 stop, sin paridad, 8 bits
            connection.controlTransfer(
                CDC_REQ_TYPE, CDC_SET_LINE_CODING, 0, port.controlIndex, lineCoding, 7, CONTROL_TIMEOUT_MS,
            )
            connection.controlTransfer(
                CDC_REQ_TYPE, CDC_SET_CONTROL_LINE_STATE, 0x03, port.controlIndex, null, 0, CONTROL_TIMEOUT_MS,
            )
        }
        return UsbLink(connection, port.dataInterface, port.inEndpoint, port.outEndpoint)
    }

    private class Port(
        val dataInterface: UsbInterface,
        val inEndpoint: UsbEndpoint,
        val outEndpoint: UsbEndpoint,
        val controlIndex: Int,
        val cp210x: Boolean,
    )

    private fun findPort(device: UsbDevice): Port? {
        if (device.vendorId == CP210X_VENDOR_ID && device.interfaceCount > 0) {
            val iface = device.getInterface(0)
            val (inEp, outEp) = bulkEndpoints(iface) ?: return null
            return Port(iface, inEp, outEp, controlIndex = 0, cp210x = true)
        }
        val controlIndex = (0 until device.interfaceCount)
            .firstOrNull { device.getInterface(it).interfaceClass == CDC_CONTROL_CLASS } ?: 0
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass != CDC_DATA_CLASS) continue
            val (inEp, outEp) = bulkEndpoints(iface) ?: continue
            return Port(iface, inEp, outEp, controlIndex = controlIndex, cp210x = false)
        }
        return null
    }

    private fun bulkEndpoints(iface: UsbInterface): Pair<UsbEndpoint, UsbEndpoint>? {
        val endpoints = (0 until iface.endpointCount).map { iface.getEndpoint(it) }
        val bulk = endpoints.filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val inEp = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: return null
        val outEp = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: return null
        return inEp to outEp
    }

    private suspend fun requestPermission(context: Context, usb: UsbManager, device: UsbDevice): Boolean =
        suspendCancellableCoroutine { continuation ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    runCatching { ctx.unregisterReceiver(this) }
                    if (continuation.isActive) {
                        continuation.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                    }
                }
            }
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(ACTION_USB_PERMISSION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            usb.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
            continuation.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
        }

    private fun littleEndian32(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )

    /** Enlace USB: un hilo lee con sondeo corto; la escritura es síncrona. */
    private class UsbLink(
        private val connection: UsbDeviceConnection,
        private val iface: UsbInterface,
        private val inEp: UsbEndpoint,
        private val outEp: UsbEndpoint,
    ) : ByteLink {
        private val queue = LinkedBlockingQueue<Int>()

        @Volatile
        private var running = true

        private val reader = Thread {
            val buffer = ByteArray(256)
            while (running) {
                // bulkTransfer devuelve negativo también al vencer el tiempo: se ignora y se reintenta.
                val n = connection.bulkTransfer(inEp, buffer, buffer.size, READ_POLL_MS)
                for (i in 0 until maxOf(n, 0)) queue.put(buffer[i].toInt() and 0xFF)
            }
        }.apply {
            isDaemon = true
            name = "obd-usb-reader"
            start()
        }

        override fun write(data: ByteArray) {
            var offset = 0
            while (offset < data.size) {
                val chunk = data.copyOfRange(offset, data.size)
                val sent = connection.bulkTransfer(outEp, chunk, chunk.size, CONTROL_TIMEOUT_MS)
                if (sent <= 0) throw IOException("Fallo al enviar por USB (¿se desconectó el adaptador?)")
                offset += sent
            }
        }

        override fun readByte(timeoutMs: Long): Int = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: -1

        override fun close() {
            running = false
            runCatching { connection.releaseInterface(iface) }
            runCatching { connection.close() }
        }
    }
}
