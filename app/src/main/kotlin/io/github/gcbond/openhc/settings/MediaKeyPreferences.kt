package io.github.gcbond.openhc.settings

import android.content.Context
import androidx.core.content.edit

/**
 * 方向盘媒体键设置（单独一个 SharedPreferences 文件）。改动在下一次连接时生效。任意线程可读写。
 *
 * 现在由 [nativeEasSource] 控制是否让 OpenHC 直接接车机 EAS 媒体源；旧的
 * [KEY_ENABLED] 只用于升级时保留原总开关的开关状态。
 */
class MediaKeyPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 旧版本的总开关。只在没有新 EAS 开关值时作为迁移默认值，不再显示在设置页。 */
    private val legacyEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)

    /**
     * OpenHC 自己注册到车机 EAS 媒体中心，作为车机方控的直接来源。
     * 新用户默认跟随旧总开关的默认值（开）；打开后需要关闭 EVCC 的媒体桥，
     * 避免两边同时抢当前媒体源。
     */
    var nativeEasSource: Boolean
        get() = prefs.getBoolean(KEY_NATIVE_EAS_SOURCE, legacyEnabled)
        set(value) = prefs.edit { putBoolean(KEY_NATIVE_EAS_SOURCE, value) }

    private companion object {
        const val FILE = "openhc-media-keys"
        const val KEY_ENABLED = "enabled"
        const val KEY_NATIVE_EAS_SOURCE = "native_eas_source"
    }
}
