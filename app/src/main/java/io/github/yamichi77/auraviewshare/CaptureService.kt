package io.github.yamichi77.auraviewshare

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class CaptureService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Session? = null
    private var shutdown: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (session == null) startCapture(intent)
            ACTION_STOP -> stopCapture("操作による停止")
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        val active = Session(CaptureSettings().fromIntent(intent))
        session = active
        try {
            startForeground(NOTIFICATION_ID, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val consent = checkNotNull(intent.getParcelableExtra(EXTRA_CONSENT, Intent::class.java))
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, consent))
            active.projection = projection
            projection.registerCallback(active.callback, main)
            val encoder = FrameEncoder(this, active.settings, active.frames, active.metrics) { error ->
                main.post { fail(active, "JPEG", error) }
            }
            active.encoder = encoder
            val size = active.settings.size
            active.display = checkNotNull(
                projection.createVirtualDisplay(
                    "AuraViewProbe", size.width, size.height, resources.displayMetrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, encoder.surface, null, null,
                ),
            )
            ProbeUi.metrics = active.metrics
            ProbeLog.prepareFrames(this)
            ProbeLog.write(
                this, "capture started size=${size.argument} fps=${active.settings.fps} " +
                    "quality=${active.settings.quality} interactive=${getSystemService(PowerManager::class.java).isInteractive}",
            )
            logDisplays("start")
            registerObservers(active)
            active.notificationUpdates = runNotificationUpdates(active)
            active.server = runServer(active)
            active.telemetry = runTelemetry(active)
        } catch (error: Exception) {
            fail(active, "capture start", error)
        }
    }

    private fun runServer(active: Session) = scope.launch {
        try {
            withContext(Dispatchers.IO) {
                serverPort.withLock {
                    val encoder = checkNotNull(active.encoder)
                    val viewer = assets.open("viewer.html").bufferedReader().use { it.readText() }
                    val probe = assets.open("probe.html").bufferedReader().use { it.readText() }
                    val size = active.settings.size
                    val event: (String) -> Unit = { ProbeLog.write(this@CaptureService, it) }
                    val server = embeddedServer(CIO, host = "0.0.0.0", port = PORT) {
                        probeRoutes(
                            viewer, probe, active.frames.updates,
                            { active.stats }, active.metrics, encoder::requestEncode, event,
                        )
                        streamWebSockets(
                            active.frames, size.width, size.height, active.settings.fps,
                            active.metrics, encoder::requestEncode, event,
                        )
                    }
                    try {
                        server.startSuspend(wait = false)
                        server.engine.resolvedConnectors()
                        withContext(Dispatchers.Main.immediate) {
                            if (session === active) {
                                ProbeUi.streamStartedAtMs = SystemClock.elapsedRealtime()
                                ProbeUi.phase = ProbePhase.STREAMING
                                ProbeLog.write(this@CaptureService, "http listening port=$PORT")
                            }
                        }
                        active.frames.snapshots.first { it.status == StreamState.STOPPING }
                        // Give current viewers time to receive the stopping message before closing the port.
                        withTimeoutOrNull(750) { active.metrics.awaitWebSocketsClosed() }
                    } finally {
                        server.stop(gracePeriodMillis = 0, timeoutMillis = 500)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            fail(active, "HTTP", error)
        }
    }

    private fun runNotificationUpdates(active: Session) = scope.launch {
        val manager = getSystemService(NotificationManager::class.java)
        active.metrics.viewers.drop(1).collect { count ->
            if (session === active) manager.notify(NOTIFICATION_ID, notification(count))
        }
    }

    private fun runTelemetry(active: Session) = scope.launch {
        try {
            withContext(Dispatchers.IO) {
                val sampler = DeviceSampler(this@CaptureService, active.metrics)
                var ticks = 0
                while (isActive) {
                    delay(5_000)
                    val stats = sampler.sample()
                    active.stats = stats
                    ProbeLog.write(this@CaptureService, stats.logLine(), event = false)
                    if (++ticks % 2 == 0 && stats.encoding && stats.jpegFps > 0) {
                        active.frames.latest?.let { ProbeLog.sample(this@CaptureService, it, "periodic") }
                    }
                    withContext(Dispatchers.Main.immediate) {
                        if (session === active) ProbeUi.stats = stats
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ProbeLog.write(this@CaptureService, "telemetry error ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private fun registerObservers(active: Session) {
        val screenEvents = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(active.screen, screenEvents, RECEIVER_NOT_EXPORTED)
        active.screenRegistered = true
        logNetwork("start")
        val network = getSystemService(ConnectivityManager::class.java)
        network.registerNetworkCallback(
            NetworkRequest.Builder().clearCapabilities().build(), active.network, main,
        )
        active.networkRegistered = true
    }

    private fun logNetwork(reason: String) {
        val addresses = ipv4Addresses().joinToString { it.address }.ifEmpty { "(none)" }
        ProbeLog.write(this, "network $reason ipv4=$addresses")
    }

    private fun logDisplays(reason: String) {
        val displays = getSystemService(DisplayManager::class.java).displays.joinToString("; ") { display ->
            val mode = display.mode
            val state = when (display.state) {
                Display.STATE_OFF -> "OFF"
                Display.STATE_ON -> "ON"
                Display.STATE_DOZE -> "DOZE"
                Display.STATE_DOZE_SUSPEND -> "DOZE_SUSPEND"
                Display.STATE_ON_SUSPEND -> "ON_SUSPEND"
                else -> display.state.toString()
            }
            "${display.displayId}:${display.name} ${mode.physicalWidth}x${mode.physicalHeight} $state"
        }
        ProbeLog.write(this, "displays $reason [$displays]", event = false)
    }

    private fun fail(active: Session, operation: String, error: Exception) {
        if (session !== active) return
        ProbeLog.write(this, "$operation error ${error.javaClass.simpleName}: ${error.message}")
        stopCapture("$operation エラー（${error.javaClass.simpleName}）")
    }

    private fun stopCapture(reason: String, destroying: Boolean = false) {
        val active = session
        if (active == null) {
            if (!destroying && shutdown?.isActive != true) stopSelf()
            return
        }
        session = null
        val lastFrame = active.frames.latest.takeIf { active.metrics.isEncoding() }
        active.frames.close()
        active.telemetry?.cancel()
        active.notificationUpdates?.cancel()
        if (active.screenRegistered) unregisterReceiver(active.screen)
        if (active.networkRegistered) {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(active.network)
        }
        active.display?.release()
        active.projection?.unregisterCallback(active.callback)
        active.projection?.stop()
        active.encoder?.close(lastFrame)
        ProbeLog.write(this, "capture stopped reason=$reason")
        stopForeground(STOP_FOREGROUND_REMOVE)
        ProbeUi.idle(reason)
        if (!destroying) {
            shutdown?.cancel()
            shutdown = scope.launch {
                active.server?.join()
                if (session == null) stopSelf()
            }
        }
    }

    override fun onDestroy() {
        if (session != null) stopCapture("サービス終了", destroying = true)
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(viewers: Int): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "AURA View Share", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_capture)
            .setContentTitle("AURA View Share")
            .setContentText("画面を配信しています · 視聴 $viewers 人")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
    }

    private inner class Session(val settings: CaptureSettings) {
        val frames = LatestFrame(getSystemService(PowerManager::class.java).isInteractive)
        val metrics = ProbeMetrics(SystemClock::elapsedRealtime)
        @Volatile var stats = ProbeStats()
        var projection: MediaProjection? = null
        var display: VirtualDisplay? = null
        var encoder: FrameEncoder? = null
        var server: Job? = null
        var telemetry: Job? = null
        var notificationUpdates: Job? = null
        var screenRegistered = false
        var networkRegistered = false

        private fun captureEvent(label: String, message: String = label) {
            if (session !== this) return
            encoder?.sampleAfter(label)
            ProbeLog.write(this@CaptureService, message)
        }

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (session !== this@Session) return
                captureEvent("onStop")
                logDisplays("onStop")
                stopCapture("MediaProjection により停止されました（onStop）")
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                if (session !== this@Session) return
                captureEvent("onCapturedContentResize", "onCapturedContentResize ${width}x${height}")
                logDisplays("onCapturedContentResize")
            }

            override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                if (session !== this@Session) return
                captureEvent("onCapturedContentVisibilityChanged-$isVisible", "onCapturedContentVisibilityChanged visible=$isVisible")
                logDisplays("onCapturedContentVisibilityChanged")
            }
        }

        val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (session !== this@Session) return
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> frames.screenOff()
                    Intent.ACTION_SCREEN_ON -> frames.screenOn(SystemClock.elapsedRealtimeNanos())
                }
                intent.action?.substringAfterLast('.')?.let { captureEvent(it) }
            }
        }

        val network = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (session === this@Session) logNetwork("link network=$network")
            }

            override fun onLost(network: Network) {
                if (session === this@Session) logNetwork("lost network=$network")
            }
        }
    }

    companion object {
        internal const val PORT = 8080
        private const val CHANNEL_ID = "capture"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_START = "io.github.yamichi77.auraviewshare.START"
        private const val ACTION_STOP = "io.github.yamichi77.auraviewshare.STOP"
        private const val EXTRA_CONSENT = "consent"
        private val serverPort = Mutex()

        internal fun startIntent(context: Context, consent: Intent, settings: CaptureSettings): Intent =
            settings.putExtras(Intent(context, CaptureService::class.java).setAction(ACTION_START))
                .putExtra(EXTRA_CONSENT, consent)

        internal fun stopIntent(context: Context): Intent =
            Intent(context, CaptureService::class.java).setAction(ACTION_STOP)
    }
}
