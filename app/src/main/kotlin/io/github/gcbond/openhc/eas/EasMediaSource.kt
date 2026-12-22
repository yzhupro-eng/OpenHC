package io.github.gcbond.openhc.eas

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.ecarx.eas.sdk.ECarXApiClient
import com.ecarx.eas.sdk.mediacenter.MediaCenterAPI
import com.ecarx.eas.sdk.mediacenter.MusicPlaybackInfo
import io.github.gcbond.openhc.input.MediaKeys
import io.github.gcbond.openhc.platform.log.Log

/**
 * 实验：把 OpenHC 注册成车机 EAS 媒体中心的音乐源，直接接收车机方控。
 *
 * 只负责 EAS 生命周期；真正的按键转发在 [OpenHcMusicClient] -> [MediaKeys.onEasCommand]。
 * 在连接建立（MediaKeys.ready）且设置打开时启动；连接断开时注销，但保留 EAS 连接，
 * 下次连接直接重新注册。失败只记日志，不影响原来的 MediaSession 路径。
 */
internal object EasMediaSource {
    private const val TAG = "OpenHC-Eas"
    private const val SOURCE_TYPE = 6

    private val main = Handler(Looper.getMainLooper())
    private var api: MediaCenterAPI? = null
    private var apiReady = false
    private var wanted = false
    private var token: Any? = null
    private var client: OpenHcMusicClient? = null

    fun start(context: Context) {
        val app = context.applicationContext ?: context
        main.post {
            wanted = true
            ensureApi(app)
            if (apiReady) register()
        }
    }

    fun stop() {
        main.post {
            wanted = false
            unregister()
        }
    }

    private fun ensureApi(context: Context) {
        if (api != null) return
        val granted = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        Log.i(TAG, "OPENAPI 媒体中心权限：${if (granted) "已授予" else "未授予"}（$PERMISSION）")
        val sdk = MediaCenterAPI.get(context)
        api = sdk
        Log.i(TAG, "连接车机 EAS 媒体中心")
        sdk.init(context, object : ECarXApiClient.Callback {
            override fun onAPIReady(ready: Boolean) {
                main.post {
                    apiReady = ready
                    Log.i(TAG, "EAS API 就绪：$ready")
                    if (ready) {
                        register()
                    } else {
                        Log.w(TAG, "EAS API 未就绪；该车机可能没有 EAS 或未授予媒体中心权限")
                    }
                }
            }
        })
    }

    private fun register() {
        if (!wanted || token != null) return
        val center = api ?: return
        val c = OpenHcMusicClient(
            onCommand = { MediaKeys.onEasCommand(it) },
            onState = { pushState(it) },
        )
        client = c
        var newToken: Any? = null
        try {
            newToken = center.registerMusic("io.github.gcbond.openhc", c)
        } catch (e: Throwable) {
            Log.w(TAG, "EAS 注册异常：${e.message}")
        }
        if (newToken == null) {
            client = null
            Log.w(TAG, "EAS 注册失败：没有拿到 token")
            return
        }
        token = newToken
        try {
            center.updateMediaSourceTypeList(newToken, intArrayOf(SOURCE_TYPE))
            center.declareMediaCenterCapability(newToken, intArrayOf(0, 2, 3))
            center.declareSupportCollectTypes(newToken, intArrayOf(0, 3, 4))
            center.updateCurrentSourceType(newToken, SOURCE_TYPE)
            pushState(c.playbackInfo)
            Log.i(TAG, "EAS 媒体源注册成功：token=$newToken")
        } catch (e: Throwable) {
            Log.w(TAG, "EAS 媒体源注册后设置失败：${e.message}")
        }
    }

    private fun pushState(info: MusicPlaybackInfo) {
        val center = api ?: return
        val current = token ?: return
        try {
            center.updateMusicPlaybackState(current, info)
        } catch (e: Throwable) {
            Log.w(TAG, "EAS 播放状态推送失败：${e.message}")
        }
    }

    private fun unregister() {
        val center = api
        val old = token
        token = null
        client = null
        if (center != null && old != null) {
            try {
                center.unregister(old)
                Log.i(TAG, "EAS 媒体源已注销")
            } catch (e: Throwable) {
                Log.w(TAG, "EAS 注销失败：${e.message}")
            }
        }
    }

    private const val PERMISSION = "ecarx.oem.permission.OPENAPI_MEDIACENTER_PERMISSION"
}
