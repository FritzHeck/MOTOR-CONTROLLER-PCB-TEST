package com.fritzheck.obddiag.viewmodel

import android.app.Application
import android.hardware.usb.UsbDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fritzheck.obddiag.core.AdapterInfo
import com.fritzheck.obddiag.core.ByteLink
import com.fritzheck.obddiag.core.Dtc
import com.fritzheck.obddiag.core.Elm327Client
import com.fritzheck.obddiag.core.FreezeFrame
import com.fritzheck.obddiag.core.ObdService
import com.fritzheck.obddiag.core.Pids
import com.fritzheck.obddiag.core.Readiness
import com.fritzheck.obddiag.core.SimulatedLink
import com.fritzheck.obddiag.transport.BluetoothTransport
import com.fritzheck.obddiag.transport.BtDeviceItem
import com.fritzheck.obddiag.transport.UsbSerialTransport
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val target: String) : ConnectionState
    data class Connected(val info: AdapterInfo, val simulated: Boolean) : ConnectionState
    data class Failed(val message: String) : ConnectionState
}

/** Última lectura de un PID con mínimo, máximo y un historial corto para la gráfica. */
data class LiveReading(
    val value: Double,
    val min: Double,
    val max: Double,
    val history: List<Double>,
)

data class FaultsState(
    val stored: List<Dtc>? = null,
    val pending: List<Dtc>? = null,
    val permanent: List<Dtc>? = null,
    val freezeFrame: FreezeFrame? = null,
    val readiness: Readiness? = null,
    val loaded: Boolean = false,
    val message: String? = null,
)

data class VehicleState(
    val vin: String? = null,
    val calibrationId: String? = null,
    val supported: Set<Int> = emptySet(),
)

/**
 * Estado de la app y acciones de diagnóstico. Todas las llamadas al adaptador se hacen en
 * Dispatchers.IO; [Elm327Client] garantiza que cada comando recibe su propia respuesta.
 */
class ObdViewModel(application: Application) : AndroidViewModel(application) {

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _live = MutableStateFlow<Map<Int, LiveReading>>(emptyMap())
    val live: StateFlow<Map<Int, LiveReading>> = _live.asStateFlow()

    private val _selectedPids = MutableStateFlow(DEFAULT_LIVE_PIDS)
    val selectedPids: StateFlow<Set<Int>> = _selectedPids.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    private val _faults = MutableStateFlow(FaultsState())
    val faults: StateFlow<FaultsState> = _faults.asStateFlow()

    private val _vehicle = MutableStateFlow(VehicleState())
    val vehicle: StateFlow<VehicleState> = _vehicle.asStateFlow()

    private val _terminal = MutableStateFlow<List<String>>(emptyList())
    val terminal: StateFlow<List<String>> = _terminal.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _bluetoothDevices = MutableStateFlow<List<BtDeviceItem>>(emptyList())
    val bluetoothDevices: StateFlow<List<BtDeviceItem>> = _bluetoothDevices.asStateFlow()

    private val _usbDevices = MutableStateFlow<List<UsbDevice>>(emptyList())
    val usbDevices: StateFlow<List<UsbDevice>> = _usbDevices.asStateFlow()

    @Volatile
    private var link: ByteLink? = null

    @Volatile
    private var service: ObdService? = null

    @Volatile
    private var pollJob: Job? = null

    /** true mientras la pantalla visible es el panel: se sondean los PIDs del panel. */
    @Volatile
    private var showingDashboard = true

    private val recordLock = Any()
    private val recordRows = mutableListOf<String>()
    private var recordStartMs = 0L
    private var recordPids: List<Int> = emptyList()

    // ---------- Dispositivos ----------

    fun refreshDevices() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            _bluetoothDevices.value = BluetoothTransport.pairedDevices(app)
            _usbDevices.value = UsbSerialTransport.supportedDevices(app)
        }
    }

    fun connectBluetooth(item: BtDeviceItem) = connect("Bluetooth · ${item.name}", simulated = false) {
        BluetoothTransport.open(getApplication<Application>(), item.address)
    }

    fun connectUsb(device: UsbDevice) = connect("USB · ${device.productName ?: "adaptador serie"}", simulated = false) {
        UsbSerialTransport.open(getApplication<Application>(), device)
    }

    fun connectSimulator() = connect("Simulador", simulated = true) { SimulatedLink() }

    fun disconnect() {
        viewModelScope.launch(Dispatchers.IO) {
            closeSession()
            _connection.value = ConnectionState.Disconnected
        }
    }

    /** Indica a la capa de sondeo qué pantalla está visible para pedir solo los datos necesarios. */
    fun setActiveScreen(dashboard: Boolean) {
        showingDashboard = dashboard
    }

    private fun connect(label: String, simulated: Boolean, open: suspend () -> ByteLink) {
        viewModelScope.launch(Dispatchers.IO) {
            closeSession()
            _connection.value = ConnectionState.Connecting(label)
            var opened: ByteLink? = null
            try {
                val newLink = open()
                opened = newLink
                val svc = ObdService(Elm327Client(newLink))
                val info = svc.initialize()
                val supported = runCatching { svc.supportedPids() }.getOrDefault(emptySet())
                link = newLink
                service = svc
                _vehicle.value = VehicleState(supported = supported)
                _connection.value = ConnectionState.Connected(info, simulated)
                startPolling(svc)
            } catch (e: Exception) {
                runCatching { opened?.close() }
                _connection.value = ConnectionState.Failed(e.message ?: "No se pudo conectar")
            }
        }
    }

    private fun closeSession() {
        pollJob?.cancel()
        pollJob = null
        runCatching { link?.close() }
        link = null
        service = null
        _live.value = emptyMap()
        _recording.value = false
    }

    // ---------- Datos en vivo ----------

    private fun startPolling(svc: ObdService) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch(Dispatchers.IO) {
            var failedInRow = 0
            while (isActive) {
                val pids = buildSet {
                    if (showingDashboard) addAll(DASHBOARD_PIDS)
                    if (!showingDashboard || _recording.value) addAll(_selectedPids.value)
                }
                for (pid in pids) {
                    if (!isActive) return@launch
                    val def = Pids.find(pid) ?: continue
                    try {
                        val value = svc.readPid(def)
                        failedInRow = 0
                        if (value != null) pushReading(pid, value)
                    } catch (e: Exception) {
                        failedInRow++
                    }
                    if (failedInRow >= MAX_FAILURES) {
                        loseLink()
                        return@launch
                    }
                }
                if (_recording.value) recordRow()
                delay(POLL_DELAY_MS)
            }
        }
    }

    private fun loseLink() {
        viewModelScope.launch(Dispatchers.IO) {
            closeSession()
            _connection.value = ConnectionState.Failed("Se perdió la comunicación con el adaptador")
        }
    }

    private fun pushReading(pid: Int, value: Double) {
        _live.update { current ->
            val previous = current[pid]
            val history = ((previous?.history ?: emptyList()) + value).takeLast(HISTORY_SIZE)
            current + (pid to LiveReading(
                value = value,
                min = if (previous == null) value else minOf(previous.min, value),
                max = if (previous == null) value else maxOf(previous.max, value),
                history = history,
            ))
        }
    }

    fun togglePid(pid: Int) {
        _selectedPids.update { if (pid in it) it - pid else it + pid }
    }

    fun startRecording() {
        if (service == null) {
            _notice.value = "Conecta un adaptador para grabar"
            return
        }
        recordPids = _selectedPids.value.toList().sorted()
        synchronized(recordLock) {
            recordRows.clear()
            recordRows += (listOf("tiempo_s") + recordPids.map { csvName(it) }).joinToString(",")
        }
        recordStartMs = System.currentTimeMillis()
        _recording.value = true
    }

    /** Detiene la grabación y entrega el CSV generado (o null si no hay filas). */
    fun stopRecording(onExported: (File?) -> Unit) {
        _recording.value = false
        viewModelScope.launch(Dispatchers.IO) {
            val lines = synchronized(recordLock) { recordRows.toList() }
            val file = if (lines.size <= 1) {
                null
            } else {
                runCatching {
                    val dir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    File(dir, "obd_$stamp.csv").apply { writeText(lines.joinToString("\n")) }
                }.getOrNull()
            }
            withContext(Dispatchers.Main) { onExported(file) }
        }
    }

    private fun recordRow() {
        val snapshot = _live.value
        val t = (System.currentTimeMillis() - recordStartMs) / 1000.0
        val values = recordPids.joinToString(",") { pid ->
            val value = snapshot[pid]?.value
            if (value == null) "" else "%.3f".format(Locale.US, value)
        }
        synchronized(recordLock) { recordRows += "%.1f,%s".format(Locale.US, t, values) }
    }

    private fun csvName(pid: Int): String = Pids.find(pid)?.name?.replace(',', ';') ?: "%02X".format(pid)

    // ---------- Códigos de falla y datos congelados ----------

    fun readFaults() = runOnAdapter("Leyendo códigos…") { svc ->
        _faults.value = svc.snapshotFaults(message = "Lectura completada")
    }

    fun clearFaults() = runOnAdapter("Borrando códigos…") { svc ->
        val cleared = svc.clearDtcs()
        val message = if (cleared) {
            "Códigos borrados. Se vuelve a leer para confirmarlo."
        } else {
            "El vehículo no confirmó el borrado."
        }
        _faults.value = svc.snapshotFaults(message = message)
    }

    private fun ObdService.snapshotFaults(message: String?) = FaultsState(
        stored = readStoredDtcs(),
        pending = readPendingDtcs(),
        permanent = readPermanentDtcs(),
        freezeFrame = readFreezeFrame(),
        readiness = readReadiness(),
        loaded = true,
        message = message,
    )

    // ---------- Información del vehículo y terminal ----------

    fun readVehicleInfo() = runOnAdapter("Leyendo VIN y calibración…") { svc ->
        val vin = svc.readVin()
        val calibration = svc.readCalibrationId()
        _vehicle.update { it.copy(vin = vin, calibrationId = calibration) }
        if (vin == null) _notice.value = "El vehículo no entregó el VIN"
    }

    fun sendTerminal(text: String) {
        val command = text.trim()
        if (command.isEmpty()) return
        val svc = service
        if (svc == null) {
            _notice.value = "Conecta un adaptador primero"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _terminal.update { (it + "> $command").takeLast(MAX_TERMINAL_LINES) }
            val lines = try {
                svc.raw(command)
            } catch (e: Exception) {
                listOf("Error: ${e.message ?: "sin detalle"}")
            }
            _terminal.update { (it + lines.ifEmpty { listOf("(sin respuesta)") }).takeLast(MAX_TERMINAL_LINES) }
        }
    }

    fun clearTerminal() {
        _terminal.value = emptyList()
    }

    private fun runOnAdapter(label: String, block: (ObdService) -> Unit) {
        val svc = service
        if (svc == null) {
            _notice.value = "Conecta un adaptador primero"
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _busy.value = label
            try {
                block(svc)
            } catch (e: Exception) {
                _notice.value = "Error de comunicación: ${e.message ?: "desconocido"}"
            } finally {
                _busy.value = null
            }
        }
    }

    fun consumeNotice() {
        _notice.value = null
    }

    override fun onCleared() {
        pollJob?.cancel()
        runCatching { link?.close() }
    }

    companion object {
        /** PIDs que alimentan el panel de medidores. */
        val DASHBOARD_PIDS: List<Int> = listOf(0x0C, 0x0D, 0x05, 0x04, 0x11, 0x2F, 0x42, 0x0B, 0x0E, 0x10, 0x0F)

        private val DEFAULT_LIVE_PIDS: Set<Int> = setOf(0x5C, 0x0F, 0x10)
        private const val POLL_DELAY_MS = 80L
        private const val MAX_FAILURES = 3
        private const val HISTORY_SIZE = 60
        private const val MAX_TERMINAL_LINES = 200
    }
}
