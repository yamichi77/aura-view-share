package io.github.yamichi77.auraviewshare

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketException
import java.util.Collections

internal data class Ipv4Address(val interfaceName: String, val address: String)

internal fun ipv4Addresses(): List<Ipv4Address> = try {
    NetworkInterface.getNetworkInterfaces().let { interfaces ->
        Collections.list(interfaces).flatMap { network ->
            Collections.list(network.inetAddresses).filterIsInstance<Inet4Address>()
                .filterNot { it.isLoopbackAddress }
                .mapNotNull { ip -> ip.hostAddress?.let { Ipv4Address(network.name, it) } }
        }
    }.sortedWith(compareBy<Ipv4Address> { it.interfaceName != "wlan0" }.thenBy { it.address })
        .distinctBy { it.address }
} catch (_: SocketException) {
    emptyList()
}

internal class DeviceSampler(private val context: Context, private val metrics: ProbeMetrics) {
    private val ticksPerSecond = Os.sysconf(OsConstants._SC_CLK_TCK)
    private val power = context.getSystemService(PowerManager::class.java)
    private val cpuFrequencies = File("/sys/devices/system/cpu")
        .listFiles { file -> file.name.matches(Regex("cpu[0-9]+")) }
        .orEmpty()
        .map { File(it, "cpufreq/scaling_cur_freq") }
    private var lastAt = SystemClock.elapsedRealtimeNanos()
    private var lastCpu = readCpu()

    fun sample(): ProbeStats {
        val now = SystemClock.elapsedRealtimeNanos()
        val seconds = (now - lastAt) / 1e9
        val currentCpu = readCpu()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temperature = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeUnless { it == Int.MIN_VALUE }?.div(10.0)
        val stats = metrics.sample(seconds).copy(
            cpuPercent = cpuPercent(lastCpu, currentCpu, ticksPerSecond, seconds),
            cpuFrequencyMhz = cpuFrequencies.mapNotNull(::readFrequencyKhz)
                .takeIf { it.isNotEmpty() }?.average()?.div(1_000),
            thermalStatus = power.currentThermalStatus,
            thermalHeadroom = power.getThermalHeadroom(10).toDouble().takeIf { it.isFinite() },
            batteryTempC = temperature,
        )
        lastAt = now
        lastCpu = currentCpu
        return stats
    }

    private fun readCpu(): Long? = try {
        processCpuTicks(File("/proc/self/stat").readText())
    } catch (_: IOException) {
        null
    }

    private fun readFrequencyKhz(file: File): Long? = try {
        file.readText().trim().toLongOrNull()?.takeIf { it > 0 }
    } catch (_: IOException) {
        null
    }
}
