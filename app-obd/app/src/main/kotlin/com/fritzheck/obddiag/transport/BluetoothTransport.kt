package com.fritzheck.obddiag.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.fritzheck.obddiag.core.ByteLink
import java.io.IOException
import java.util.UUID

data class BtDeviceItem(val name: String, val address: String)

/** Adaptadores Bluetooth clásico (SPP): ELM327 Bluetooth y módulos ESP32 con BluetoothSerial. */
object BluetoothTransport {

    /** UUID estándar del perfil Serial Port (SPP). */
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    fun adapter(context: Context): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    fun hasConnectPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    /** Dispositivos ya emparejados. No busca nuevos, así no hace falta permiso de ubicación. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(context: Context): List<BtDeviceItem> {
        if (!hasConnectPermission(context)) return emptyList()
        return try {
            val bonded: Set<BluetoothDevice> = adapter(context)?.bondedDevices ?: emptySet()
            bonded.map { BtDeviceItem(it.name ?: "Sin nombre", it.address) }.sortedBy { it.name }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /** Abre el canal SPP con [address]. Bloqueante: llamar desde un hilo de E/S. */
    @SuppressLint("MissingPermission")
    fun open(context: Context, address: String): ByteLink {
        val bt = adapter(context) ?: throw IOException("Este teléfono no tiene Bluetooth")
        if (!bt.isEnabled) throw IOException("Activa el Bluetooth del teléfono")
        val socket = connectSocket(bt.getRemoteDevice(address))
        return StreamLink(socket.inputStream, socket.outputStream) {
            runCatching { socket.close() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectSocket(device: BluetoothDevice): BluetoothSocket {
        val first = device.createRfcommSocketToServiceRecord(SPP_UUID)
        try {
            first.connect()
            return first
        } catch (e: IOException) {
            runCatching { first.close() }
        }
        // Muchos clones de ELM327 solo aceptan conexión en el canal RFCOMM 1 (sin consulta SDP).
        val fallback = device.javaClass
            .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            .invoke(device, 1) as BluetoothSocket
        fallback.connect()
        return fallback
    }
}
