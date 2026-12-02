package io.github.yamichi77.auraviewshare

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.PowerManager
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runEmptyComposeUiTest
import io.github.yamichi77.auraviewshare.ui.OperatorScreen
import io.github.yamichi77.auraviewshare.ui.OperatorSnapshot
import io.github.yamichi77.auraviewshare.ui.localEventTime
import io.github.yamichi77.auraviewshare.ui.theme.AuraViewShareTheme
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
@OptIn(ExperimentalTestApi::class)
class OperatorScreenSnapshotsTest {
    @Test
    @Config(qualifiers = "ja-w600dp-h900dp-port-night-mdpi")
    fun darkNarrow() {
        recordStates("dark-600x900")
        record(
            "dark-600x900-streaming-diagnostics-open",
            streaming,
            openPanel = "診断",
            scrollTo = localEventTime(streaming.recent.last()),
        )
    }

    @Test
    @Config(qualifiers = "ja-w1024dp-h640dp-land-night-mdpi")
    fun darkWide() {
        recordStates("dark-1024x640")
        record(
            "dark-1024x640-streaming-settings-open",
            streaming,
            openPanel = "詳細設定",
            scrollTo = CaptureSettings.qualityOptions.last().toString(),
        )
    }

    @Test
    @Config(qualifiers = "ja-w600dp-h900dp-port-notnight-mdpi")
    fun lightNarrow() {
        record("light-600x900-idle", OperatorSnapshot())
        record("light-600x900-no-address", OperatorSnapshot(), addresses = emptyList())
    }

    @Test
    @Config(qualifiers = "ja-w1024dp-h640dp-land-notnight-mdpi")
    fun lightWide() {
        record("light-1024x640-streaming", streaming)
    }

    private fun recordStates(prefix: String) {
        record("$prefix-idle", OperatorSnapshot())
        record("$prefix-stopped", OperatorSnapshot(stopReason = "画面共有が終了しました"))
        record("$prefix-permission", OperatorSnapshot(phase = ProbePhase.PERMISSION))
        record("$prefix-streaming", streaming)
        record("$prefix-no-address", OperatorSnapshot(), addresses = emptyList())
    }

    private fun record(
        name: String,
        snapshot: OperatorSnapshot,
        addresses: List<Ipv4Address> = sampleAddresses,
        openPanel: String? = null,
        scrollTo: String? = null,
    ) = runEmptyComposeUiTest {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.setContent {
                AuraViewShareTheme {
                    OperatorScreen(
                        snapshot = snapshot,
                        settings = CaptureSettings(),
                        addresses = addresses,
                        canStart = snapshot.phase == ProbePhase.IDLE,
                        onStart = {},
                        onStop = {},
                        onSettingsChange = {},
                    )
                }
            }
            openPanel?.let { onNodeWithText(it).performClick() }
            scrollTo?.let { onNodeWithText(it).performScrollTo() }

            val directory = File(checkNotNull(System.getProperty("operatorSnapshotDir")))
            directory.mkdirs()
            val bitmap = runOnIdle {
                // Draw the laid-out view with Robolectric's native Canvas.
                val content = activity.findViewById<View>(android.R.id.content)
                Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888).apply {
                    content.draw(Canvas(this))
                }
            }
            try {
                directory.resolve("$name.png").outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private val sampleAddresses = listOf(
        Ipv4Address("wlan0", "192.0.2.10"),
        Ipv4Address("eth0", "198.51.100.10"),
    )

    private val streaming = OperatorSnapshot(
        phase = ProbePhase.STREAMING,
        viewers = 2,
        elapsedSeconds = 754,
        stats = ProbeStats(
            inputFps = 36.0,
            jpegFps = 14.8,
            bitmapMsAvg = 0.9,
            jpegMsAvg = 6.7,
            jpegKbAvg = 62.0,
            sentKbps = 7_200.0,
            cpuPercent = 26.6,
            cpuFrequencyMhz = 1_800.0,
            thermalStatus = PowerManager.THERMAL_STATUS_LIGHT,
            batteryTempC = 37.5,
            viewers = 2,
            encoding = true,
            displayDelays = listOf(
                ViewerDisplayDelay(
                    viewerId = 1, pageId = null, displayDelayMsAvg = 18.5,
                    displayDelayMsMax = 48, p50Ms = 15.0, p95Ms = 32,
                ),
                ViewerDisplayDelay(
                    viewerId = 2, pageId = null, displayDelayMsAvg = 37.2,
                    displayDelayMsMax = 92, p50Ms = 31.0, p95Ms = 70,
                ),
            ),
        ),
        recent = listOf(
            "2026-12-02T14:52:51.150623Z viewer connected id=2",
            "2026-12-02T14:52:40Z capture started",
        ),
    )
}
