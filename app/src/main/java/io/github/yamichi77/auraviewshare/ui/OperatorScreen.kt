package io.github.yamichi77.auraviewshare.ui

import android.os.PowerManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.yamichi77.auraviewshare.CaptureService
import io.github.yamichi77.auraviewshare.CaptureSettings
import io.github.yamichi77.auraviewshare.Ipv4Address
import io.github.yamichi77.auraviewshare.ProbePhase
import io.github.yamichi77.auraviewshare.ProbeStats
import io.github.yamichi77.auraviewshare.R

internal data class OperatorSnapshot(
    val phase: ProbePhase = ProbePhase.IDLE,
    val stopReason: String? = null,
    val stats: ProbeStats = ProbeStats(),
    val viewers: Int = 0,
    val recent: List<String> = emptyList(),
    val elapsedSeconds: Long? = null,
)

@Composable
internal fun OperatorScreen(
    snapshot: OperatorSnapshot,
    settings: CaptureSettings,
    addresses: List<Ipv4Address>,
    canStart: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSettingsChange: (CaptureSettings) -> Unit,
) {
    var settingsExpanded by rememberSaveable { mutableStateOf(false) }
    var diagnosticsExpanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 840.dp
            Column(
                modifier = Modifier.widthIn(max = 1120.dp).fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (wide) 32.dp else 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "AURA View Share",
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "AURA の画面を、スマホのブラウザに配信します。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    StatusBadge(snapshot.phase, Modifier.align(Alignment.Top))
                }

                val overview: @Composable () -> Unit = {
                    AddressCard(addresses)
                    StreamAction(snapshot.phase, canStart, onStart, onStop)
                    if (snapshot.phase == ProbePhase.IDLE) {
                        snapshot.stopReason?.let { StopMessage(it) }
                    }
                }
                val details: @Composable () -> Unit = {
                    SettingsCard(
                        settings = settings,
                        enabled = canStart,
                        expanded = settingsExpanded,
                        onToggle = { settingsExpanded = !settingsExpanded },
                        onSettingsChange = onSettingsChange,
                    )
                    DiagnosticsCard(snapshot, diagnosticsExpanded) { diagnosticsExpanded = !diagnosticsExpanded }
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            overview()
                        }
                        Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            StreamStats(snapshot)
                            details()
                        }
                    }
                } else {
                    overview()
                    if (snapshot.phase == ProbePhase.STREAMING) StreamStats(snapshot)
                    details()
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_operator_info),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Text(
                        "実景が映ります。同じネットワークの人は誰でも見られます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(phase: ProbePhase, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val (label, background, foreground) = when (phase) {
        ProbePhase.IDLE -> Triple("停止中", colors.surfaceContainerHigh, colors.onSurfaceVariant)
        ProbePhase.PERMISSION -> Triple("許可待ち", colors.tertiaryContainer, colors.onTertiaryContainer)
        ProbePhase.STARTING -> Triple("配信準備中", colors.tertiaryContainer, colors.onTertiaryContainer)
        ProbePhase.STREAMING -> Triple("配信中", colors.errorContainer, colors.onErrorContainer)
    }
    Surface(modifier = modifier, shape = CircleShape, color = background, contentColor = foreground) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(foreground, CircleShape))
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun StreamAction(phase: ProbePhase, canStart: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    val button = Modifier.fillMaxWidth().heightIn(min = 64.dp)
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.titleMedium
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (phase) {
            ProbePhase.IDLE -> {
                Button(onClick = onStart, modifier = button, enabled = canStart) {
                    ActionLabel(R.drawable.ic_operator_play, "配信開始")
                }
                if (!canStart) {
                    Text("許可ダイアログが閉じるまでお待ちください。", color = colors.onSurfaceVariant)
                }
            }
            ProbePhase.PERMISSION, ProbePhase.STARTING -> {
                val message = if (phase == ProbePhase.PERMISSION) {
                    "グラス内の許可ダイアログを確認してください。"
                } else {
                    "配信を準備しています。"
                }
                OutlinedButton(onClick = onStop, modifier = button) { Text("取り消し", style = labelStyle) }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                    border = BorderStroke(1.dp, colors.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = colors.onTertiaryContainer,
                            trackColor = colors.onTertiaryContainer.copy(alpha = 0.2f),
                            strokeWidth = 2.dp,
                        )
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            ProbePhase.STREAMING -> {
                Button(
                    onClick = onStop,
                    modifier = button,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFBC263D),
                        contentColor = Color.White,
                    ),
                ) { ActionLabel(R.drawable.ic_operator_stop, "停止") }
            }
        }
    }
}

@Composable
private fun ActionLabel(@DrawableRes icon: Int, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun StopMessage(message: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Text(message, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AddressCard(addresses: List<Ipv4Address>) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_operator_phone), contentDescription = null, tint = colors.primary)
                Text("スマホのブラウザで開く", style = MaterialTheme.typography.titleMedium)
            }
            if (addresses.isEmpty()) {
                Text("Wi-Fi かテザリングにつないでください。", color = colors.onSurfaceVariant)
            } else {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (address in addresses) {
                            val wifi = address.interfaceName == "wlan0"
                            val url = "http://${address.address}:${CaptureService.PORT}/"
                            val typography = MaterialTheme.typography
                            Text(
                                if (wifi) url else "${address.interfaceName}  $url",
                                style = if (wifi) typography.headlineMedium else typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (wifi) colors.primary else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamStats(snapshot: OperatorSnapshot) {
    val colors = MaterialTheme.colorScheme
    val streaming = snapshot.phase == ProbePhase.STREAMING
    val stats = snapshot.stats
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("配信の様子", style = MaterialTheme.typography.titleMedium)
                val status = if (streaming) snapshot.elapsedSeconds?.let(::elapsedStreamTime) else "配信していません"
                status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (streaming) snapshot.viewers.toString() else "—",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text("視聴者", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tile = Modifier.weight(1f).widthIn(min = 98.dp).heightIn(min = 60.dp)
                MetricTile("送信量", if (streaming) reading(stats.sentKbps / 1_000, " Mbps") else "—", tile)
                MetricTile("JPEG", reading(stats.jpegFps.takeIf { streaming }, " fps"), tile)
                MetricTile("温度の状態", if (streaming) thermalLabel(stats.thermalStatus) else "—", tile)
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = colors.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun thermalLabel(status: Int?): String = when (status) {
    null -> "計測待ち"
    PowerManager.THERMAL_STATUS_NONE -> "正常"
    PowerManager.THERMAL_STATUS_LIGHT -> "軽度"
    PowerManager.THERMAL_STATUS_MODERATE -> "中程度"
    PowerManager.THERMAL_STATUS_SEVERE -> "重度"
    PowerManager.THERMAL_STATUS_CRITICAL -> "危険"
    PowerManager.THERMAL_STATUS_EMERGENCY -> "緊急"
    PowerManager.THERMAL_STATUS_SHUTDOWN -> "停止レベル"
    else -> "不明"
}
