package com.fritzheck.obddiag.ui.screens

import android.Manifest
import android.hardware.usb.UsbDevice
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.item
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fritzheck.obddiag.transport.BluetoothTransport
import com.fritzheck.obddiag.ui.components.InfoRow
import com.fritzheck.obddiag.ui.components.StatusChip
import com.fritzheck.obddiag.ui.components.SurfaceCard
import com.fritzheck.obddiag.ui.theme.AccentBlue
import com.fritzheck.obddiag.ui.theme.AccentGreen
import com.fritzheck.obddiag.ui.theme.AccentRed
import com.fritzheck.obddiag.ui.theme.TextMuted
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.ObdViewModel

/** Elegir el adaptador (Bluetooth, USB o simulador) y ver/enviar comandos a mano. */
@Composable
fun ConnectionScreen(vm: ObdViewModel) {
    val context = LocalContext.current
    val connection by vm.connection.collectAsStateWithLifecycle()
    val bluetooth by vm.bluetoothDevices.collectAsStateWithLifecycle()
    val usb by vm.usbDevices.collectAsStateWithLifecycle()
    val terminal by vm.terminal.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var command by rememberSaveable { mutableStateOf("") }
    val connected = connection is ConnectionState.Connected
    val busyConnecting = connection is ConnectionState.Connecting

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        vm.refreshDevices()
    }

    LaunchedEffect(Unit) {
        if (BluetoothTransport.hasConnectPermission(context)) {
            vm.refreshDevices()
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(connection = connection, onDisconnect = { vm.disconnect() }) }

        item {
            SurfaceCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Bluetooth",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { vm.refreshDevices() }) { Text("Actualizar") }
                }
                Text(
                    "Empareja el adaptador desde los ajustes Bluetooth del teléfono. Aquí aparecerá cuando esté emparejado.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!BluetoothTransport.hasConnectPermission(context)) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
                    }) { Text("Conceder permiso de Bluetooth") }
                }
                Spacer(Modifier.height(6.dp))
                if (bluetooth.isEmpty()) {
                    Text(
                        "No hay dispositivos emparejados.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                bluetooth.forEach { device ->
                    DeviceRow(
                        title = device.name,
                        subtitle = device.address,
                        enabled = !busyConnecting,
                        onClick = { vm.connectBluetooth(device) },
                    )
                }
            }
        }

        item {
            SurfaceCard {
                Text(
                    "USB serie",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Conecta el adaptador con cable OTG. Compatible con chips CP210x y puertos CDC-ACM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (usb.isEmpty()) {
                    Text(
                        "No se detecta ningún adaptador USB compatible.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                usb.forEach { device: UsbDevice ->
                    DeviceRow(
                        title = device.productName ?: "Dispositivo USB",
                        subtitle = "VID %04X · PID %04X".format(device.vendorId, device.productId),
                        enabled = !busyConnecting,
                        onClick = { vm.connectUsb(device) },
                    )
                }
            }
        }

        item {
            SurfaceCard {
                Text(
                    "Simulador",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Motor simulado en ralentí con códigos de ejemplo. Sirve para probar la app sin adaptador.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.connectSimulator() }, enabled = !busyConnecting) {
                    Text("Iniciar simulador")
                }
            }
        }

        item {
            SurfaceCard {
                Text("Terminal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Comandos AT (ATI, ATRV…) o hexadecimal OBD (0105, 03, 04…).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("ATI", "ATRV", "0100", "03", "07", "0902", "04").forEach { quick ->
                        OutlinedButton(
                            onClick = { vm.sendTerminal(quick) },
                            enabled = connected && busy == null,
                        ) {
                            Text(quick, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        enabled = connected,
                        label = { Text("Comando") },
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            vm.sendTerminal(command)
                            command = ""
                        },
                        enabled = connected && command.isNotBlank(),
                    ) { Text("Enviar") }
                }
                Spacer(Modifier.height(8.dp))
                terminal.takeLast(30).forEach { line ->
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (line.startsWith(">")) AccentBlue else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (terminal.isNotEmpty()) {
                    TextButton(onClick = { vm.clearTerminal() }) { Text("Limpiar") }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(connection: ConnectionState, onDisconnect: () -> Unit) {
    val (chip, color, detail) = when (connection) {
        ConnectionState.Disconnected -> Triple(
            "Desconectado",
            TextMuted,
            "Elige un adaptador o el simulador para empezar.",
        )
        is ConnectionState.Connecting -> Triple("Conectando…", AccentBlue, connection.target)
        is ConnectionState.Failed -> Triple("Error", AccentRed, connection.message)
        is ConnectionState.Connected -> Triple(
            if (connection.simulated) "Simulador activo" else "Conectado",
            AccentGreen,
            connection.info.id,
        )
    }

    SurfaceCard {
        StatusChip(chip, color)
        Spacer(Modifier.height(8.dp))
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (connection is ConnectionState.Connecting) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (connection is ConnectionState.Connected) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            InfoRow("Protocolo", connection.info.protocolName)
            InfoRow("Voltaje del adaptador", connection.info.voltage?.let { "%.1f V".format(it) } ?: "—")
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onDisconnect) { Text("Desconectar") }
        }
    }
}

@Composable
private fun DeviceRow(title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("Conectar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
