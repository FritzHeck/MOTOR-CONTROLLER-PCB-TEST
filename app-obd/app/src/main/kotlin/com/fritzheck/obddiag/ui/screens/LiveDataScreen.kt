package com.fritzheck.obddiag.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fritzheck.obddiag.core.PidDef
import com.fritzheck.obddiag.core.Pids
import com.fritzheck.obddiag.ui.components.Sparkline
import com.fritzheck.obddiag.ui.components.StatusChip
import com.fritzheck.obddiag.ui.components.SurfaceCard
import com.fritzheck.obddiag.ui.theme.Accent
import com.fritzheck.obddiag.ui.theme.AccentAmber
import com.fritzheck.obddiag.ui.theme.AccentRed
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.LiveReading
import com.fritzheck.obddiag.viewmodel.ObdViewModel
import java.io.File

/** Lista de parámetros en vivo con mínimo, máximo, mini gráfica y grabación a CSV. */
@Composable
fun LiveDataScreen(vm: ObdViewModel) {
    val context = LocalContext.current
    val connection by vm.connection.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val selected by vm.selectedPids.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val vehicle by vm.vehicle.collectAsStateWithLifecycle()
    val connected = connection is ConnectionState.Connected
    val supported = vehicle.supported

    // Primero los PIDs que el vehículo soporta; si aún no se leyó la lista, se muestran todos.
    val rows = Pids.all.sortedWith(
        compareBy<PidDef> { supported.isNotEmpty() && it.pid !in supported }.thenBy { it.pid },
    )

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SurfaceCard {
            Text("Registro", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Marca los parámetros que quieres ver y graba su evolución en un archivo CSV.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        if (recording) {
                            vm.stopRecording { file -> file?.let { shareCsv(context, it) } }
                        } else {
                            vm.startRecording()
                        }
                    },
                    enabled = connected,
                ) {
                    Icon(
                        imageVector = if (recording) Icons.Filled.Close else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (recording) "Detener y compartir" else "Grabar")
                }
                Spacer(Modifier.width(12.dp))
                if (recording) StatusChip("● REC", AccentRed)
            }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(rows, key = { it.pid }) { def ->
                val isSupported = if (supported.isEmpty()) null else def.pid in supported
                PidRow(
                    def = def,
                    selected = def.pid in selected,
                    supported = isSupported,
                    reading = live[def.pid],
                    onToggle = { vm.togglePid(def.pid) },
                )
            }
        }
    }
}

@Composable
private fun PidRow(
    def: PidDef,
    selected: Boolean,
    supported: Boolean?,
    reading: LiveReading?,
    onToggle: () -> Unit,
) {
    SurfaceCard(modifier = Modifier.clickable(onClick = onToggle)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = def.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (supported == false) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = "PID ${def.code} · ${def.unit}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = reading?.let { format(it.value, def.decimals) } ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                )
                if (reading != null) {
                    Text(
                        text = "mín ${format(reading.min, def.decimals)} · máx ${format(reading.max, def.decimals)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (supported == false) {
            Spacer(Modifier.height(6.dp))
            StatusChip("No soportado por el vehículo", AccentAmber)
        }
        if (reading != null && reading.history.size > 1) {
            Spacer(Modifier.height(8.dp))
            Sparkline(
                values = reading.history,
                color = Accent,
                modifier = Modifier.fillMaxWidth().height(32.dp),
            )
        }
    }
}

private fun format(value: Double, decimals: Int): String = "%.${decimals}f".format(value)

private fun shareCsv(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/csv")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Compartir registro"))
}
