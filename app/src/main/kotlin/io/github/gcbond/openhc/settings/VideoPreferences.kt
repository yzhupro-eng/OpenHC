package io.github.gcbond.openhc.settings

import android.content.Context
import androidx.core.content.edit
import io.github.gcbond.openhc.platform.media.VideoDecoder

/**
 * 画面上屏策略（单独一个 SharedPreferences 文件）。改动在下一次连接时生效。任意线程可读写。
 */
enum class VideoLatencyMode {
    /** 按屏幕刷新节拍，最多扣两帧：画面最匀，延迟可能多一帧。 */
    SMOOTH,

    /**
     * 顺滑+：按屏幕节拍，允许最多扣 6 帧并跳过“晚两拍就顶替”；用最多约 0.1 秒延迟吸收无线抖动。
     */
    SMOOTH_PLUS,

    /**
     * 按屏幕刷新节拍，但最多只扣一帧；新帧来了替换扣着的旧帧。比流畅优先少等一帧，可能多丢一点帧。
     */
    LOW_LATENCY,

    /** 不等节拍，解码出来立即上屏：延迟最低，但帧率接近刷新率时容易跳帧。 */
    MINIMUM_LATENCY,

    /**
     * 试验：用手机帧 PTS 映射到车机时钟，按自适应延迟交给 SurfaceFlinger 定时上屏。
     * 不启用 app 侧扣帧；PTS 不可用时回退到立即送显，所以默认不选。
     */
    SOURCE_PACING,
}

class VideoPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * 本次试验默认 [VideoLatencyMode.LOW_LATENCY]（最多扣一帧）；设置页可以切回流畅优先或最低延迟。
     * 旧版本只有一个隐藏的「按屏幕刷新节拍上屏」键，读到 false 时按最低延迟迁移。
     */
    var latencyMode: VideoLatencyMode
        get() {
            val stored = prefs.getString(KEY_LATENCY_MODE, null)
            stored?.let { name ->
                VideoLatencyMode.entries.firstOrNull { it.name == name }?.let { return it }
            }
            if (prefs.contains(KEY_FRAME_PACING) && !prefs.getBoolean(KEY_FRAME_PACING, true)) {
                return VideoLatencyMode.MINIMUM_LATENCY
            }
            return DEFAULT_MODE
        }
        set(value) = prefs.edit {
            putString(KEY_LATENCY_MODE, value.name)
            // 老版本只认这个键；继续写，回退老版本时按它理解成开/关节拍。
            putBoolean(
                KEY_FRAME_PACING,
                value != VideoLatencyMode.MINIMUM_LATENCY && value != VideoLatencyMode.SOURCE_PACING,
            )
        }

    /** 下一次连接的解码器选项。 */
    fun decoderOptions(): VideoDecoder.Options = when (latencyMode) {
        VideoLatencyMode.SMOOTH -> VideoDecoder.Options(framePacing = true, maxHeldFrames = 2)
        VideoLatencyMode.SMOOTH_PLUS -> VideoDecoder.Options(
            framePacing = true,
            maxHeldFrames = 6,
            allowDeepQueue = true,
        )
        VideoLatencyMode.LOW_LATENCY -> VideoDecoder.Options(framePacing = true, maxHeldFrames = 1)
        VideoLatencyMode.MINIMUM_LATENCY -> VideoDecoder.Options(framePacing = false, maxHeldFrames = 1)
        VideoLatencyMode.SOURCE_PACING -> VideoDecoder.Options(
            framePacing = false,
            maxHeldFrames = 1,
            sourceTiming = true,
        )
    }

    private companion object {
        const val FILE = "openhc-video"
        const val KEY_FRAME_PACING = "debug_frame_pacing"
        const val KEY_LATENCY_MODE = "latency_mode"
        val DEFAULT_MODE: VideoLatencyMode = VideoLatencyMode.LOW_LATENCY
    }
}
