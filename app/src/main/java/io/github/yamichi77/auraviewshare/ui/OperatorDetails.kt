package io.github.yamichi77.auraviewshare.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.yamichi77.auraviewshare.CaptureSettings
import io.github.yamichi77.auraviewshare.CaptureSize
import io.github.yamichi77.auraviewshare.R
import java.util.Locale

@Composable
internal fun SettingsCard(
    settings: CaptureSettings,
    enabled: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSettingsChange: (CaptureSettings) -> Unit,
) {
    val summary = "${settings.size.label} / ${settings.fps} fps / 画質 ${settings.quality}"
    ExpandableCard("詳細設定", R.drawable.ic_operator_settings, expanded, onToggle, subtitle = summary) {
        val colors = MaterialTheme.colorScheme
        if (!enabled) {
            Text(
                "配信や許可待ちが終わると変更できます。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Choices("大きさ", CaptureSize.entries, settings.size, enabled, CaptureSize::label) {
                onSettingsChange(settings.copy(size = it))
            }
            Text(
                "1920×1200 はテザリングでは不安定になりやすい設定です。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Choices("上限 fps", CaptureSettings.fpsOptions, settings.fps, enabled, Int::toString) {
            onSettingsChange(settings.copy(fps = it))
        }
        Choices("JPEG 画質", CaptureSettings.qualityOptions, settings.quality, enabled, Int::toString) {
            onSettingsChange(settings.copy(quality = it))
        }
    }
}

@Composable
private fun <T> Choices(
    title: String,
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
internal fun DiagnosticsCard(snapshot: OperatorSnapshot, expanded: Boolean, onToggle: () -> Unit) {
    ExpandableCard("診断", R.drawable.ic_operator_chart, expanded, onToggle) {
        val stats = snapshot.stats
        Column {
            DiagnosticRow("入力", reading(stats.inputFps, " fps"))
            DiagnosticRow("JPEG", reading(stats.jpegFps, " fps"))
            DiagnosticRow("Bitmap 変換（平均）", reading(stats.bitmapMsAvg, " ms"))
            DiagnosticRow("JPEG 圧縮（平均）", reading(stats.jpegMsAvg, " ms"))
            DiagnosticRow("JPEG の大きさ（平均）", reading(stats.jpegKbAvg, " KB/枚"))
            DiagnosticRow("送信", reading(stats.sentKbps, " kbps", decimals = 0))
            DiagnosticRow("CPU", reading(stats.cpuPercent, "%"))
            DiagnosticRow("電池温度", reading(stats.batteryTempC, " °C"))
            DiagnosticRow("CPU クロック", reading(stats.cpuFrequencyMhz, " MHz"))
        }

        if (stats.displayDelays.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("視聴者ごとの遅れ", style = MaterialTheme.typography.titleSmall)
            for (viewer in stats.displayDelays) {
                Column {
                    Text("視聴 #${viewer.viewerId}", style = MaterialTheme.typography.labelLarge)
                    DiagnosticRow("中央値（p50）", reading(viewer.p50Ms, " ms", decimals = 0))
                    DiagnosticRow("p95", viewer.p95Ms?.let { "${it} ms" } ?: "—")
                    DiagnosticRow("平均", reading(viewer.displayDelayMsAvg, " ms", decimals = 0))
                    DiagnosticRow("最大", viewer.displayDelayMsMax?.let { "${it} ms" } ?: "—")
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("直近の出来事", style = MaterialTheme.typography.titleSmall)
            for (event in snapshot.recent) {
                Text(
                    localEventTime(event),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            label,
            modifier = Modifier.weight(1.5f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun ExpandableCard(
    title: String,
    @DrawableRes icon: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .semantics { stateDescription = if (expanded) "展開中" else "折りたたみ中" }
                    .clickable(role = Role.Button, onClick = onToggle)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                Icon(
                    painterResource(R.drawable.ic_operator_chevron),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp).rotate(if (expanded) 180f else 0f),
                    tint = colors.onSurfaceVariant,
                )
            }
            if (expanded) {
                HorizontalDivider(color = colors.outlineVariant)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    content()
                }
            }
        }
    }
}

internal fun reading(value: Double?, unit: String, decimals: Int = 1): String =
    value?.let { String.format(Locale.ROOT, "%.${decimals}f", it) + unit } ?: "—"
