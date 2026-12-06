package com.fritzheck.obddiag.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.item
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fritzheck.obddiag.core.Pids
import com.fritzheck.obddiag.ui.components.EmptyState
import com.fritzheck.obddiag.ui.components.InfoRow
import com.fritzheck.obddiag.ui.components.SurfaceCard
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.ObdViewModel

/** Identificación del vehículo y compatibilidad de parámetros. */
@Composable
fun VehicleScreen(vm: ObdViewModel, onOpenConnection: () -> Unit) {
    val connection by vm.connection.collectAsStateWithLifecycle()
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    val connected = connection is ConnectionState.Connected
    if (!connected) {
        EmptyState(
            title = "Sin vehículo conectado",
            text = "Conecta el adaptador para leer el VIN, la calibración y los parámetros que soporta el vehículo.",
            action = "Ir a conexión",
            onAction = onOpenConnection,
        )
        return
    }
    val info = (connection as ConnectionState.Connected).info

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SurfaceCard {
                Text("Identificación", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                InfoRow("VIN", vehicle.vin ?: "—")
                InfoRow("Calibración", vehicle.calibrationId ?: "—")
                InfoRow("Protocolo", info.protocolName)
                InfoRow("Adaptador", info.id)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { vm.readVehicleInfo() },
                    enabled = busy == null,
                ) {
                    Text("Leer VIN y calibración")
                }
            }
        }

        item {
            SurfaceCard {
                Text(
                    "Parámetros soportados (${vehicle.supported.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (vehicle.supported.isEmpty()) {
                        "No se pudo leer la lista de la ECU."
                    } else {
                        vehicle.supported.sorted().joinToString("  ") { "%02X".format(it) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SurfaceCard {
                Text(
                    "Compatibilidad con la app",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Pids.all.forEach { def ->
                    InfoRow(
                        label = "${def.name} (${def.code})",
                        value = when {
                            vehicle.supported.isEmpty() -> "—"
                            def.pid in vehicle.supported -> "Sí"
                            else -> "No"
                        },
                    )
                }
            }
        }
    }
}
