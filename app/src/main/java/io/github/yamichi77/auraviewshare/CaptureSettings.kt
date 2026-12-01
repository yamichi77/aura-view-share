package io.github.yamichi77.auraviewshare

import android.content.Intent
import android.content.SharedPreferences

internal enum class CaptureSize(val width: Int, val height: Int) {
    SMALL(960, 600), MEDIUM(1280, 800), LARGE(1920, 1200);

    val argument get() = "${width}x${height}"
    val label get() = "${width}×${height}"
}

internal data class CaptureSettings(
    val size: CaptureSize = CaptureSize.SMALL,
    val fps: Int = 15,
    val quality: Int = 70,
) {
    fun fromIntent(intent: Intent) = CaptureSettings(
        CaptureSize.entries.find { it.argument == intent.getStringExtra("size") } ?: size,
        intent.getIntExtra("fps", fps).takeIf { it in fpsOptions } ?: fps,
        intent.getIntExtra("quality", quality).takeIf { it in qualityOptions } ?: quality,
    )

    fun putExtras(intent: Intent): Intent = intent
        .putExtra("size", size.argument)
        .putExtra("fps", fps)
        .putExtra("quality", quality)

    fun save(preferences: SharedPreferences) {
        preferences.edit().putString("size", size.argument).putInt("fps", fps)
            .putInt("quality", quality).apply()
    }

    companion object {
        val fpsOptions = listOf(5, 10, 15, 30)
        val qualityOptions = listOf(50, 70, 85)

        fun load(preferences: SharedPreferences) = CaptureSettings(
            CaptureSize.entries.find { it.argument == preferences.getString("size", null) }
                ?: CaptureSize.SMALL,
            preferences.getInt("fps", 15).takeIf { it in fpsOptions } ?: 15,
            preferences.getInt("quality", 70).takeIf { it in qualityOptions } ?: 70,
        )
    }
}
