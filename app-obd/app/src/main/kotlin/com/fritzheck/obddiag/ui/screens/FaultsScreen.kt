package com.fritzheck.obddiag.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fritzheck.obddiag.core.Dtc
import com.fritzheck.obddiag.core.Pids
import com.fritzheck.obddiag.ui.components.DtcRow
import com.fritzheck.obddiag.ui.components.InfoRow
import com.fritzheck.obddiag.ui.components.StatusChip
import com.fritzheck.obddiag.ui.components.SurfaceCard
import com.fritzheck.obddiag.ui.theme.AccentAmber
import com.fritzheck.obddiag.ui.theme.AccentGreen
import com.fritzheck.obddiag.ui.theme.AccentRed
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.FaultsState
import com.fritzheck.obddiag.viewmodel.ObdViewModel

private val SECTIONS = listOf("Códigos", "Congelado", "Preparación")

/** Códigos de falla (almacenados, pendientes, permanentes), datos congelados y preparación I/M. */
@Composable
fun FaultsScreen(vm: ObdViewModel) {
    val connection by vm.connection.collectAsStateWithLifecycle()
    val faults by vm.faults.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val canUse = connection is ConnectionState.Connected && busy == null

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.readFaults() }, enabled = canUse) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Leer")
            }
            OutlinedButton(onClick = { confirmClear = true }, enabled = canUse) {
                Icon(Icons.Filled.Delete, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Borrar")
            }
        }

        busy?.let { label ->
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        faults.message?.let { message ->
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(8.dp))
        TabRow(selectedTabIndex = section, containerColor = MaterialTheme.colorScheme.background) {
            SECTIONS.forEachIndexed { index, title ->
                Tab(
                    selected = section == index,
                    onClick = { section = index },
                    text = { Text(title) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (section) {
                0 -> CodesSection(faults)
                1 -> FreezeSection(faults)
                else -> ReadinessSection(faults)
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Borrar los códigos de falla?") },
            text = {
                Text(
                    "Se borran los códigos, los datos congelados y el indicador MIL. " +
                        "Las pruebas de preparación vuelven a empezar.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearFaults()
                }) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancelar") }
            },
        )
    }
}

@Composable
private fun CodesSection(state: FaultsState) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item { CodeGroup("Almacenados", "Fallas confirmadas en la memoria de la ECU.", state.stored) }
        item { CodeGroup("Pendientes", "Fallas detectadas en el último ciclo de conducción.", state.pending) }
        item {
            CodeGroup(
                "Permanentes",
                "No se borran con el botón; solo cuando el sistema verifica que la falla ya no existe.",
                state.permanent,
            )
        }
    }
}

@Composable
private fun CodeGroup(title: String, hint: String, codes: List<Dtc>?) {
    SurfaceCard {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        when {
            codes == null -> Text(
                "Sin leer. Pulsa «Leer».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            codes.isEmpty() -> StatusChip("Sin códigos", AccentGreen)
            else -> codes.forEach { DtcRow(it.code, it.description) }
        }
    }
}

@Composable
private fun FreezeSection(state: FaultsState) {
    val frame = state.freezeFrame
    SurfaceCard {
        Text("Datos congelados", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Valores del motor en el instante en que se guardó el primer código.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        when {
            !state.loaded -> Text(
                "Aún no se han leído los datos. Pulsa «Leer».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            frame == null -> StatusChip("Sin datos congelados", AccentGreen)
            else -> {
                frame.dtc?.let { DtcRow(it.code, it.description) }
                frame.values.forEach { (pid, value) ->
                    val def = Pids.find(pid)
                    val unit = def?.unit ?: ""
                    val decimals = def?.decimals ?: 1
                    InfoRow(def?.name ?: "PID %02X".format(pid), "%.${decimals}f %s".format(value, unit))
                }
            }
        }
    }
}

@Composable
private fun ReadinessSection(state: FaultsState) {
    val readiness = state.readiness
    SurfaceCard {
        Text("Preparación para inspección", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Autodiagnóstico del sistema según SAE J1979 (motor de gasolina).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (readiness == null) {
            Text(
                "Sin datos. Pulsa «Leer».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                StatusChip(
                    text = if (readiness.milOn) "MIL encendida" else "MIL apagada",
                    color = if (readiness.milOn) AccentRed else AccentGreen,
                )
                Spacer(Modifier.width(8.dp))
                StatusChip("${readiness.dtcCount} código(s)", AccentAmber)
            }
            Spacer(Modifier.height(10.dp))
            readiness.monitors.forEach { monitor ->
                InfoRow(
                    label = monitor.name,
                    value = when {
                        !monitor.supported -> "No soportada"
                        monitor.complete -> "Completa"
                        else -> "Pendiente"
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            StatusChip(
                text = if (readiness.allComplete) "Lista para inspección" else "No lista: faltan pruebas",
                color = if (readiness.allComplete) AccentGreen else AccentAmber,
            )
        }
    }
}
