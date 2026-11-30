package com.adaptivebypass

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.io.File

data class Reading(val value: String?, val source: String) {
    fun display() = value ?: "Unavailable"
}

object Diagnostics {
    private val powerSupplyRoots = listOf("/sys/class/power_supply", "/sys/class/sec")
    private val candidateNames = listOf("battery", "usb", "ac", "wireless", "pd", "charger", "s2m", "sm5705", "max77705")
    private val candidateFiles = listOf("type", "status", "present", "online", "voltage_now", "current_now", "temp", "capacity", "usb_type", "real_type", "charge_type", "input_voltage", "input_current_limit", "charging_enabled", "bypass", "direct_charging")

    fun report(context: Context): String {
        val bm = context.getSystemService(BatteryManager::class.java)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temperature = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)?.takeIf { it >= 0 }?.let { "${it / 10f} °C" } ?: "Unavailable"
        val level = battery?.let { intent ->
            val l = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (l >= 0 && s > 0) "${l * 100 / s}%" else "Unavailable"
        } ?: "Unavailable"
        val current = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }.getOrNull()?.takeIf { it != Int.MIN_VALUE }?.let { "${it / 1000} mA (Android API; sign is device-dependent)" } ?: "Unavailable"
        val voltage = battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }?.let { "${it} mV" } ?: "Unavailable"
        val chargingStatus = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)?.let(::statusName) ?: "Unavailable"
        val out = StringBuilder()
        out.appendLine("Adaptive Bypass diagnostic report")
        out.appendLine("Generated: ${java.time.Instant.now()}")
        out.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        out.appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        out.appendLine("Kernel: ${runCatching { File("/proc/version").readText().trim() }.getOrDefault("Unavailable")}")
        out.appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
        out.appendLine("Root (id -u): ${probeRoot()}")
        out.appendLine("Battery percentage: $level")
        out.appendLine("Battery temperature: $temperature")
        out.appendLine("Battery voltage: $voltage")
        out.appendLine("Battery current: $current")
        out.appendLine("Charging state: $chargingStatus")
        out.appendLine("USB-PD/PPS: Public Android APIs do not reliably expose negotiated PDO/PPS status; inspect root-readable driver values below")
        out.appendLine("USB connections: ${runReadOnlyRoot("dumpsys usb", 12000)}")
        out.appendLine("Battery service: ${runReadOnlyRoot("dumpsys battery", 12000)}")
        out.appendLine("Relevant Samsung properties: ${runReadOnlyRoot("getprop", 30000).lineSequence().filter { it.contains("usb", true) || it.contains("battery", true) || it.contains("pd", true) || it.contains("charger", true) || it.contains("gamed", true) }.take(100).joinToString("\n").ifBlank { "Unavailable" }}")
        out.appendLine("CPU policies: ${cpuFrequencies()}")
        out.appendLine("GPU-related paths: ${runReadOnlyRoot("find /sys/devices/platform /sys/class/devfreq /sys/class/kgsl /sys/kernel -maxdepth 5 \\( -iname '*gpu*' -o -iname '*mali*' -o -iname '*exynos*' \\) -print 2>/dev/null", 30000)}")
        out.appendLine("Thermal zones: ${thermalSummary()}")
        out.appendLine("\nReadable charging-related interfaces:")
        var found = false
        for (root in powerSupplyRoots) {
            val directories = runCatching { File(root).listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
            directories.filter { dir -> candidateNames.any { dir.name.contains(it, true) } }.forEach { dir ->
                for (name in candidateFiles) {
                    val f = File(dir, name)
                    if (f.isFile) {
                        val value = runCatching { f.readText().trim().take(300) }.getOrNull()
                        if (value != null) { found = true; out.appendLine("${f.path} = $value") }
                        else out.appendLine("${f.path} = present, unreadable")
                    }
                }
            }
        }
        val privilegedInventory = runReadOnlyRoot(
            "find /sys/class/power_supply /sys/class/sec /sys/devices/platform -maxdepth 6 -type f \\( -iname '*usb*' -o -iname '*pd*' -o -iname '*pps*' -o -iname '*charge*' -o -iname '*battery*' -o -iname '*direct*' -o -iname '*bypass*' -o -iname '*current*' -o -iname '*voltage*' -o -iname '*online*' -o -iname '*thermal*' \\) -print 2>/dev/null | head -n 120",
            30000
        )
        if (privilegedInventory.isNotBlank()) {
            found = true
            out.appendLine("\nRoot-readable candidate controls and measurements (paths only; no writes):\n$privilegedInventory")
            val safeNodes = privilegedInventory.lineSequence().filter { path ->
                path.startsWith("/sys/") && path.matches(Regex("/sys/[A-Za-z0-9_./-]+")) &&
                    listOf("type", "status", "present", "online", "voltage", "current", "temp", "capacity", "usb_type", "real_type", "charge", "pd", "pps", "enable", "bypass", "direct").any { path.substringAfterLast('/').contains(it, true) }
            }.take(100).toList()
            if (safeNodes.isNotEmpty()) {
                out.appendLine("\nRoot-readable candidate node values (read-only):")
                val readCommand = safeNodes.joinToString("; ") { path -> "printf '%s = ' '$path'; cat '$path' 2>/dev/null | head -c 300; echo" }
                out.appendLine(runReadOnlyRoot(readCommand, 30000))
            }
        }
        if (!found) out.appendLine("No candidate values readable without elevated privileges")
        out.appendLine("\nSamsung thermal service: ${runReadOnlyRoot("dumpsys thermalservice", 12000)}")
        out.appendLine("\nBypass verification: NOT VERIFIED. Android charging state or a charging_enabled flag alone does not prove power-path bypass.")
        out.appendLine("Bypass controls written: none")
        return out.toString()
    }

    private fun probeRoot(): String {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u"))
            val done = p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            if (!done) {
                p.destroyForcibly()
                "Unavailable (root prompt timed out)"
            } else {
                val value = p.inputStream.bufferedReader().readLine()
                if (p.exitValue() == 0 && value == "0") "Available (temporary root)" else "Unavailable or not granted"
            }
        } catch (_: Exception) { "Unavailable or not granted" }
    }

    private fun runReadOnlyRoot(command: String, timeoutMs: Long): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        if (!p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) { p.destroyForcibly(); "Timed out" }
        else if (p.exitValue() == 0) p.inputStream.bufferedReader().use { it.readText().trim().take(20000) }
        else "Unavailable (exit ${p.exitValue()})"
    } catch (_: Exception) { "Unavailable (root not granted or command failed)" }

    private fun cpuFrequencies(): String {
        val policies = runCatching { File("/sys/devices/system/cpu/cpufreq").listFiles()?.filter { it.name.startsWith("policy") }.orEmpty() }.getOrDefault(emptyList())
        if (policies.isEmpty()) return "Unavailable"
        return policies.joinToString("; ") { policy ->
            val related = runCatching { File(policy, "related_cpus").readText().trim() }.getOrDefault("?")
            val current = runCatching { File(policy, "scaling_cur_freq").readText().trim() }.getOrNull()
            val min = runCatching { File(policy, "scaling_min_freq").readText().trim() }.getOrNull()
            val max = runCatching { File(policy, "scaling_max_freq").readText().trim() }.getOrNull()
            "${policy.name}(cpus=$related,current=${current ?: "Unavailable"},min=${min ?: "Unavailable"},max=${max ?: "Unavailable"})"
        }
    }

    private fun thermalSummary(): String {
        val zones = runCatching { File("/sys/class/thermal").listFiles()?.filter { it.name.startsWith("thermal_zone") }.orEmpty() }.getOrDefault(emptyList())
        if (zones.isEmpty()) return "Unavailable"
        return zones.take(32).joinToString("; ") { z ->
            val type = runCatching { File(z, "type").readText().trim() }.getOrDefault("unknown")
            val raw = runCatching { File(z, "temp").readText().trim().toFloat() }.getOrNull()
            val c = raw?.let { if (it > 1000) it / 1000f else it }
            "$type=${c?.let { "%.1f°C".format(it) } ?: "Unavailable"}"
        }
    }

    private fun statusName(value: Int) = when(value) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
        BatteryManager.BATTERY_STATUS_UNKNOWN -> "Unknown"
        else -> "Unavailable"
    }
}
