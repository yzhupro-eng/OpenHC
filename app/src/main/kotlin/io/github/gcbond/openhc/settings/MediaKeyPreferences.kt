package io.github.gcbond.openhc.settings

import android.content.Context
import androidx.core.content.edit

/**
 * 方向盘、媒体键切歌的开关（单独一个 SharedPreferences 文件），默认开。改动在下一次连接时生效。任意线程可读写。
 *
 * 开：投屏协商时声明按键（手机不选也不影响投屏），车机的媒体键转给手机。关：不声明，媒体键照车机原来的方式处理。
 */
class MediaKeyPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit { putBoolean(KEY_ENABLED, value) }

    /**
     * 不播放音乐时也保留媒体按钮会话：默认关。开：连接期间一直保留会话，方控可以在没放歌时
     * 启动手机音乐；关：沿用手册里的策略，只有 OpenHC 替手机拿着媒体焦点时才接管，避免抢车机收音机。
     */
    var keepSession: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SESSION, false)
        set(value) = prefs.edit { putBoolean(KEY_KEEP_SESSION, value) }

    /**
     * OpenHC 自己注册到车机 EAS 媒体中心，作为车机方控的直接来源：默认关。
     * 打开后需要关闭 EVCC 的媒体桥，避免两边同时抢当前媒体源。
     */
    var nativeEasSource: Boolean
        get() = prefs.getBoolean(KEY_NATIVE_EAS_SOURCE, false)
        set(value) = prefs.edit { putBoolean(KEY_NATIVE_EAS_SOURCE, value) }

    private companion object {
        const val FILE = "openhc-media-keys"
        const val KEY_ENABLED = "enabled"
        const val KEY_KEEP_SESSION = "keep_session"
        const val KEY_NATIVE_EAS_SOURCE = "native_eas_source"
    }
}
