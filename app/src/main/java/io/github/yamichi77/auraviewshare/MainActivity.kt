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
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import io.github.yamichi77.auraviewshare.ui.OperatorScreen
import io.github.yamichi77.auraviewshare.ui.OperatorSnapshot
import io.github.yamichi77.auraviewshare.ui.theme.AuraViewShareTheme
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
            val snapshot by produceState(OperatorSnapshot()) {
                while (true) {
                    value = OperatorSnapshot(
                        phase = ProbeUi.phase,
                        stopReason = ProbeUi.stopReason,
                        stats = ProbeUi.stats,
                        viewers = ProbeUi.metrics?.viewers?.value ?: 0,
                        recent = ProbeLog.recent.value,
                        elapsedSeconds = ProbeUi.streamStartedAtMs?.let {
                            (SystemClock.elapsedRealtime() - it) / 1_000
                        },
                    )
                    delay(1_000)
                }
            }
            LaunchedEffect(Unit) { ProbeLog.write(this@MainActivity, "activity UI composed") }

            AuraViewShareTheme {
                OperatorScreen(
                    snapshot = snapshot,
                    settings = settings,
                    addresses = addresses,
                    canStart = snapshot.phase == ProbePhase.IDLE && !waitingForReply,
                    onStart = ::start,
                    onStop = ::stop,
                    onSettingsChange = ::updateSettings,
                )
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
}
