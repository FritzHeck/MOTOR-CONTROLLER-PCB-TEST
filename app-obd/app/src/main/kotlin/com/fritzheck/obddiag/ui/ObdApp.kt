package com.fritzheck.obddiag.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fritzheck.obddiag.ui.screens.ConnectionScreen
import com.fritzheck.obddiag.ui.screens.DashboardScreen
import com.fritzheck.obddiag.ui.screens.FaultsScreen
import com.fritzheck.obddiag.ui.screens.LiveDataScreen
import com.fritzheck.obddiag.ui.screens.VehicleScreen
import com.fritzheck.obddiag.ui.theme.AccentBlue
import com.fritzheck.obddiag.ui.theme.AccentGreen
import com.fritzheck.obddiag.ui.theme.AccentRed
import com.fritzheck.obddiag.ui.theme.TextMuted
import com.fritzheck.obddiag.ui.components.StatusChip
import com.fritzheck.obddiag.viewmodel.ConnectionState
import com.fritzheck.obddiag.viewmodel.ObdViewModel

enum class AppTab(val label: String, val icon: ImageVector) {
    Panel("Panel", Icons.Filled.Home),
    Datos("Datos", Icons.Filled.List),
    Fallas("Fallas", Icons.Filled.Warning),
    Vehiculo("Vehículo", Icons.Filled.Info),
    Conexion("Conexión", Icons.Filled.Settings),
}

@Composable
fun ObdApp(vm: ObdViewModel = viewModel()) {
    val connection by vm.connection.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(AppTab.Panel) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(tab) { vm.setActiveScreen(dashboard = tab == AppTab.Panel) }
    LaunchedEffect(notice) {
        val message = notice
        if (message != null) {
            snackbar.showSnackbar(message)
            vm.consumeNotice()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { Header(connection) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                AppTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                AppTab.Panel -> DashboardScreen(vm, onOpenConnection = { tab = AppTab.Conexion })
                AppTab.Datos -> LiveDataScreen(vm)
                AppTab.Fallas -> FaultsScreen(vm)
                AppTab.Vehiculo -> VehicleScreen(vm, onOpenConnection = { tab = AppTab.Conexion })
                AppTab.Conexion -> ConnectionScreen(vm)
            }
        }
    }
}

@Composable
private fun Header(connection: ConnectionState) {
    val (label, color) = when (connection) {
        is ConnectionState.Connected -> (if (connection.simulated) "Simulador" else "Conectado") to AccentGreen
        is ConnectionState.Connecting -> "Conectando…" to AccentBlue
        is ConnectionState.Failed -> "Sin conexión" to AccentRed
        ConnectionState.Disconnected -> "Desconectado" to TextMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("OBD Diag", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Diagnóstico del vehículo",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        StatusChip(label, color)
    }
}
