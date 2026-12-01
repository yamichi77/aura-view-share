package io.github.yamichi77.auraviewshare

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("probe", MODE_PRIVATE) }
    private var settings by mutableStateOf(CaptureSettings())
    private var waitingForReply by mutableStateOf(false)
    private var cancelled = false
    private var addresses by mutableStateOf(emptyList<Ipv4Address>())
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            addresses = ipv4Addresses()
        }

        override fun onLost(network: Network) {
            addresses = ipv4Addresses()
        }
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ProbeLog.write(this, "notification permission granted=$granted")
        if (cancelled) {
            waitingForReply = false
        } else {
            requestProjection()
        }
    }

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        waitingForReply = false
        val consent = result.data
        val granted = result.resultCode == Activity.RESULT_OK && consent != null
        ProbeLog.write(this, "projection permission granted=$granted resultCode=${result.resultCode} cancelled=$cancelled")
        if (cancelled) return@registerForActivityResult
        if (!granted) {
            ProbeUi.idle("画面共有のダイアログが閉じました。もう一度『配信開始』を押してください")
            return@registerForActivityResult
        }
        try {
            ProbeUi.phase = ProbePhase.STARTING
            startForegroundService(CaptureService.startIntent(this, consent, settings))
        } catch (error: RuntimeException) {
            startFailed(error)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = CaptureSettings.load(preferences)
        waitingForReply = savedInstanceState?.getBoolean("waitingForReply") == true
        cancelled = savedInstanceState?.getBoolean("cancelled") == true
        if (waitingForReply && !cancelled && ProbeUi.phase == ProbePhase.IDLE) {
            ProbeUi.phase = ProbePhase.PERMISSION
        }
        ProbeLog.write(this, "activity created")
        ProbeLog.prepareFrames(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) { ProbeScreen() }
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("waitingForReply", waitingForReply)
        outState.putBoolean("cancelled", cancelled)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().clearCapabilities().build(), networkCallback, Handler(Looper.getMainLooper()),
        )
        addresses = ipv4Addresses()
    }

    override fun onStop() {
        connectivity.unregisterNetworkCallback(networkCallback)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        updateSettings(settings.fromIntent(intent))
        if (intent.getBooleanExtra("stop", false)) {
            stop()
        } else if (intent.getBooleanExtra("autostart", false)) {
            window.decorView.post { if (!isDestroyed) start() }
        }
    }

    private fun updateSettings(newSettings: CaptureSettings) {
        if (newSettings == settings) return
        settings = newSettings
        settings.save(preferences)
        ProbeLog.write(this, "settings size=${settings.size.argument} fps=${settings.fps} quality=${settings.quality}")
    }

    private fun start() {
        if (ProbeUi.phase != ProbePhase.IDLE || waitingForReply) return
        ProbeUi.phase = ProbePhase.PERMISSION
        waitingForReply = true
        cancelled = false
        try {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !preferences.getBoolean("askedForNotifications", false)
            ) {
                preferences.edit().putBoolean("askedForNotifications", true).apply()
                ProbeLog.write(this, "requesting notification permission")
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                requestProjection()
            }
        } catch (error: RuntimeException) {
            startFailed(error)
        }
    }

    private fun requestProjection() {
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val intent = manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            projection.launch(intent)
            ProbeLog.write(this, "projection permission requested for default display")
        } catch (error: RuntimeException) {
            startFailed(error)
        }
    }

    private fun startFailed(error: RuntimeException) {
        waitingForReply = false
        ProbeUi.idle("配信を開始できませんでした（${error.javaClass.simpleName}）")
        ProbeLog.write(this, "start error ${error.javaClass.simpleName}: ${error.message}")
    }

    private fun stop() {
        when (ProbeUi.phase) {
            ProbePhase.PERMISSION -> {
                cancelled = true
                ProbeUi.idle("許可待ちを取り消しました")
                ProbeLog.write(this, "permission wait cancelled")
            }
            ProbePhase.STARTING, ProbePhase.STREAMING -> startService(CaptureService.stopIntent(this))
            ProbePhase.IDLE -> Unit
        }
    }

    private data class ScreenSnapshot(
        val phase: ProbePhase = ProbePhase.IDLE,
        val stopReason: String? = null,
        val stats: ProbeStats = ProbeStats(),
        val viewers: Int = 0,
        val recent: List<String> = emptyList(),
    )

    @Composable
    private fun ProbeScreen() {
        val snapshot by produceState(ScreenSnapshot()) {
            while (true) {
                value = ScreenSnapshot(
                    ProbeUi.phase, ProbeUi.stopReason, ProbeUi.stats,
                    ProbeUi.metrics?.viewers?.value ?: 0, ProbeLog.recent.value,
                )
                delay(1_000)
            }
        }
        LaunchedEffect(Unit) { ProbeLog.write(this@MainActivity, "activity UI composed") }

        val canStart = snapshot.phase == ProbePhase.IDLE && !waitingForReply
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when (snapshot.phase) {
                    ProbePhase.IDLE -> snapshot.stopReason ?: "停止中"
                    ProbePhase.PERMISSION -> "許可待ち"
                    ProbePhase.STARTING -> "配信準備中"
                    ProbePhase.STREAMING -> "配信中"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = ::start, enabled = canStart) { Text("配信開始") }
                Button(onClick = ::stop, enabled = snapshot.phase != ProbePhase.IDLE) { Text("停止") }
            }
            Text("スマホで開く URL")
            if (addresses.isEmpty()) {
                Text("IPv4 アドレスがありません")
            }
            for (address in addresses) {
                Text(
                    "http://${address.address}:${CaptureService.PORT}/",
                    style = if (address.interfaceName == "wlan0") MaterialTheme.typography.headlineMedium
                    else MaterialTheme.typography.bodySmall,
                )
            }
            Text("視聴 ${snapshot.viewers} 人", style = MaterialTheme.typography.titleMedium)
            ExpandableSection("詳細設定") {
                Choices("大きさ", CaptureSize.entries, settings.size, canStart, { it.label }) {
                    updateSettings(settings.copy(size = it))
                }
                Text("1920×1200 はテザリングでは不安定になりやすい", style = MaterialTheme.typography.bodySmall)
                Choices("上限 fps", CaptureSettings.fpsOptions, settings.fps, canStart, Int::toString) {
                    updateSettings(settings.copy(fps = it))
                }
                Choices("JPEG 画質", CaptureSettings.qualityOptions, settings.quality, canStart, Int::toString) {
                    updateSettings(settings.copy(quality = it))
                }
            }
            ExpandableSection("診断") {
                val stats = snapshot.stats
                Text("入力 ${number(stats.inputFps)} fps　JPEG ${number(stats.jpegFps)} fps")
                Text("Bitmap ${number(stats.bitmapMsAvg)} ms　JPEG ${number(stats.jpegMsAvg)} ms　${number(stats.jpegKbAvg)} KB/枚")
                Text("送信 ${number(stats.sentKbps)} kbps　CPU ${number(stats.cpuPercent)}%　電池 ${number(stats.batteryTempC)} °C")
                for (viewer in stats.displayDelays) {
                    Text("視聴 #${viewer.viewerId}　遅れ 平均 ${number(viewer.displayDelayMsAvg)} ms ／ 最大 ${viewer.displayDelayMsMax ?: "—"} ms")
                }
                Text("直近の出来事", style = MaterialTheme.typography.titleMedium)
                for (event in snapshot.recent) Text(event, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    @Composable
    private fun ExpandableSection(title: String, content: @Composable () -> Unit) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { expanded = !expanded }) {
                Text("$title ${if (expanded) "▾" else "▸"}")
            }
            if (expanded) content()
        }
    }

    @Composable
    private fun <T> Choices(
        title: String,
        values: List<T>,
        selected: T,
        enabled: Boolean,
        label: (T) -> String,
        select: (T) -> Unit,
    ) {
        Column {
            Text(title)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (value in values) {
                    FilterChip(
                        selected = value == selected, onClick = { select(value) },
                        label = { Text(label(value)) }, enabled = enabled,
                    )
                }
            }
        }
    }

    private fun number(value: Double?): String =
        value?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—"
}
