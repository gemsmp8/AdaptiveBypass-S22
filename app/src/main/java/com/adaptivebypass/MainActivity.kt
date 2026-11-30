package com.adaptivebypass

import android.content.Intent
import android.os.BatteryManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { Dashboard() } }
}

@Composable private fun Dashboard() {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(ChargingMode.AUTOMATIC) }
    var status by remember { mutableStateOf("Waiting for measurements") }
    var batteryPct by remember { mutableStateOf<Int?>(null) }
    var batteryTemp by remember { mutableStateOf<Float?>(null) }
    var batteryCurrent by remember { mutableStateOf<Int?>(null) }
    val createReport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(Diagnostics.report(context)) } }
            .onSuccess { status = "Diagnostic report exported" }.onFailure { status = "Export failed: ${it.message}" }
    }
    LaunchedEffect(Unit) {
        val bm = context.getSystemService(BatteryManager::class.java)
        while (true) {
            val intent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryPct = intent?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) }
            batteryTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it >= 0 }?.div(10f)
            batteryCurrent = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000 }.getOrNull()?.takeIf { it != Int.MIN_VALUE }
            delay(3000)
        }
    }
    MaterialTheme(colorScheme = if (androidx.compose.foundation.isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Scaffold { padding -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Adaptive Bypass", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Galaxy S22 • workload-aware charging", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(Modifier.fillMaxWidth().animateContentSize()) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BYPASS UNVERIFIED", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                Text("No S22 Exynos power-path control has been verified yet. The app will not write to undocumented kernel interfaces or claim that charge inhibition is bypass.")
                Text("Charging mode: ${when(mode) { ChargingMode.AUTOMATIC -> "Automatic (monitoring only)"; ChargingMode.FORCE_BYPASS -> "Force bypass requested, unavailable"; ChargingMode.NORMAL -> "Normal charging" }}")
                Text("Root: ${if (rootGranted()) "Available" else "Not granted"}")
            } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { mode = ChargingMode.AUTOMATIC; status = "Automatic monitoring selected" }) { Text("Automatic") }
                OutlinedButton(onClick = { mode = ChargingMode.FORCE_BYPASS; status = "Refused: bypass interface unverified" }) { Text("Force bypass") }
                OutlinedButton(onClick = { mode = ChargingMode.NORMAL; status = "Normal charging selected" }) { Text("Normal") }
            }
            Text("Live measurements", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("Battery", batteryPct?.let { "$it%" } ?: "Unavailable", Modifier.weight(1f))
                Metric("Temperature", batteryTemp?.let { "%.1f °C".format(it) } ?: "Unavailable", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("Battery current", batteryCurrent?.let { "$it mA" } ?: "Unavailable", Modifier.weight(1f))
                Metric("Battery power", "Unavailable", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric("USB input", "Unavailable", Modifier.weight(1f))
                Metric("CPU / GPU", "Unavailable", Modifier.weight(1f))
            }
            Metric("Foreground app", "Unavailable • usage access required", Modifier.fillMaxWidth())
            Metric("Charger", "Compatibility unavailable", Modifier.fillMaxWidth())
            Text("Compatibility is not inferred from charging status. USB-PD/PPS and power-path telemetry require device diagnostics.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { createReport.launch("adaptive-bypass-diagnostics.txt") }, modifier = Modifier.fillMaxWidth()) { Text("Export diagnostic report") }
            OutlinedButton(onClick = {
                runCatching { context.startForegroundService(Intent(context, MonitorService::class.java)) }
                    .onSuccess { status = "Monitoring service started" }.onFailure { status = "Service unavailable: ${it.message}" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Start monitoring notification") }
            Text(status, style = MaterialTheme.typography.bodySmall)
            Text("Read-only mode: no charging control, thermal protection changes, or persistent kernel settings are made.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

@Composable private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) { Column(Modifier.padding(14.dp)) { Text(label, style = MaterialTheme.typography.labelMedium); Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) } }
}

private fun rootGranted(): Boolean = try {
    val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u")); val value = p.inputStream.bufferedReader().readLine(); p.waitFor() == 0 && value == "0"
} catch (_: Exception) { false }
