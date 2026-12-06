package com.fritzheck.obddiag.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fritzheck.obddiag.ui.components.ArcGauge
import com.fritzheck.obddiag.ui.components.EmptyState
import com.fritzheck.obddiag.ui.components.SurfaceCard
import com.fritzheck.obddiag.ui.theme.Accent
import com.fritzheck.obddiag.ui.theme.AccentAmber
import com.fritzheck.obddiag.ui.theme.AccentBlue
import com.fritzheck.obddiag.ui.theme.AccentGreen
import com.fritzheck.obddiag.ui.theme.AccentRed
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.ObdViewModel

/** Panel principal: medidores de arco para lo esencial y tarjetas con el resto. */
@Composable
fun DashboardScreen(vm: ObdViewModel, onOpenConnection: () -> Unit) {
    val connection by vm.connection.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()

    if (connection !is ConnectionState.Connected) {
        EmptyState(
            title = "Sin adaptador conectado",
            text = "Conecta tu interfaz OBD por Bluetooth o USB, o prueba la app con el simulador.",
            action = "Ir a conexión",
            onAction = onOpenConnection,
        )
        return
    }

    fun reading(pid: Int): Double? = live[pid]?.value

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Revoluciones", reading(0x0C), "rpm", 0.0, 8000.0, 0, Accent)
            }
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Velocidad", reading(0x0D), "km/h", 0.0, 220.0, 0, AccentBlue)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val coolant = reading(0x05)
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Refrigerante", coolant, "°C", 40.0, 130.0, 0, coolantColor(coolant))
            }
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Carga del motor", reading(0x04), "%", 0.0, 100.0, 0, AccentAmber)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Acelerador", reading(0x11), "%", 0.0, 100.0, 0, AccentGreen)
            }
            GaugeTile(Modifier.weight(1f)) {
                ArcGauge("Combustible", reading(0x2F), "%", 0.0, 100.0, 0, AccentGreen)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Voltaje ECU", reading(0x42), "V", 2, Modifier.weight(1f))
            StatTile("Flujo de aire", reading(0x10), "g/s", 2, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Presión MAP", reading(0x0B), "kPa", 0, Modifier.weight(1f))
            StatTile("Avance", reading(0x0E), "°", 1, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Aire de admisión", reading(0x0F), "°C", 0, Modifier.weight(1f))
            StatTile("Aceite", reading(0x5C), "°C", 0, Modifier.weight(1f))
        }
    }
}

@Composable
private fun GaugeTile(modifier: Modifier, content: @Composable () -> Unit) {
    SurfaceCard(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun StatTile(label: String, value: Double?, unit: String, decimals: Int, modifier: Modifier) {
    SurfaceCard(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value?.let { "%.${decimals}f".format(it) } ?: "—",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Verde normal, ámbar por encima de 100 °C y rojo por encima de 110 °C. */
private fun coolantColor(celsius: Double?): Color = when {
    celsius == null -> AccentGreen
    celsius >= 110 -> AccentRed
    celsius >= 100 -> AccentAmber
    else -> AccentGreen
}
