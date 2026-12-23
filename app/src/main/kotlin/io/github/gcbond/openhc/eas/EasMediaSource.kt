package io.github.gcbond.openhc.eas

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ecarx.eas.sdk.ECarXApiClient
import com.ecarx.eas.sdk.mediacenter.MediaCenterAPI
import com.ecarx.eas.sdk.mediacenter.MusicPlaybackInfo
import io.github.gcbond.openhc.input.MediaKeys
import io.github.gcbond.openhc.platform.log.Log

/**
 * 把 OpenHC 注册成车机 EAS 媒体中心的音乐源，直接接收车机方控。
 *
 * 只负责 EAS 生命周期；真正的按键转发在 [OpenHcMusicClient] -> [MediaKeys.onEasCommand]。
 * 在连接建立（MediaKeys.ready）且设置打开时启动；连接断开时注销，但保留 EAS 连接，
 * 下次连接直接重新注册。开关打开期间尽量保持 OpenHC 是车机当前媒体源：注册时请求焦点，
 * 被车机自带音乐/收音机等抢走后再次请求（500 毫秒冷却）；想用方控控制原车音源需关掉开关。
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
    private var appPackage: String? = null

    /** 手机现在有没有在放媒体（由音频焦点变化报来），推给车机媒体卡显示。 */
    private var playing = false

    /** 最近一次 requestPlay 的时间，避免焦点被别的音源拉走时在几毫秒内反复争抢。 */
    private var lastClaimAt = 0L

    fun start(context: Context, playing: Boolean = false) {
        val app = context.applicationContext ?: context
        appPackage = app.packageName
        main.post {
            wanted = true
            this.playing = playing
            ensureApi(app)
            if (apiReady) register()
        }
    }

    /**
     * 手机开始/停止放媒体时同步车机那边的播放状态；开始播放时再确认一次当前源是 OpenHC。
     * 还没注册或没变就不动。
     */
    fun setPlaying(playing: Boolean) {
        main.post {
            if (this.playing == playing) return@post
            this.playing = playing
            val current = client ?: return@post
            current.playbackInfo.setPlaybackStatus(if (playing) 1 else 0)
            pushState(current.playbackInfo)
            if (playing) claimPlayFocus("手机开始放媒体")
        }
    }

    /**
     * 媒体中心当前焦点换了来源（来自 MusicClient 回调，可能在 Binder 线程）。
     * 这个开关开着时，OpenHC 就是车机当前媒体源：焦点被车机自带音乐/收音机等拿走就把当前源要回来，
     * 这样手机还没开始放歌时，方向盘播放键也会先送到 OpenHC 而不是车机自带音乐。
     * 想用方向盘控制车机自带音源，就在设置里关掉「OpenHC 直接接车机媒体源」。
     */
    fun onFocusChanged(packageName: String?) {
        main.post {
            Log.i(TAG, "EAS 媒体中心焦点变化：${packageName ?: "无"}")
            if (packageName == null || packageName == appPackage) return@post
            claimPlayFocus("焦点被 $packageName 占用")
        }
    }

    fun stop() {
        main.post {
            wanted = false
            unregister()
        }
    }

    /**
     * 请求车机把 OpenHC 设为当前播放源。只在手机真的在放媒体时调用；500 毫秒内重复的请求
     * 会合并，避免焦点反复变化时两边互相抢。无论成败都记下请求前后的焦点。
     */
    private fun claimPlayFocus(reason: String) {
        val center = api ?: return
        val current = token ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastClaimAt < CLAIM_COOLDOWN_MS) {
            Log.i(TAG, "EAS 请求焦点（$reason）：${now - lastClaimAt} 毫秒前刚请求过，先不重复")
            return
        }
        lastClaimAt = now
        try {
            val before = center.queryCurrentFocusClient(current)
            if (before == appPackage) {
                Log.i(TAG, "EAS 请求焦点（$reason）：当前焦点已经是 OpenHC，不用再请求")
                return
            }
            val requested = center.requestPlay(current)
            val after = center.queryCurrentFocusClient(current)
            Log.i(
                TAG,
                "EAS 请求焦点（$reason）：${before.ifBlank { "空" }} -> requestPlay=$requested -> ${after.ifBlank { "空" }}",
            )
        } catch (e: Throwable) {
            Log.w(TAG, "EAS 请求焦点失败：${e.message}")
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
        val packageName = appPackage ?: return
        val c = OpenHcMusicClient(
            packageName = packageName,
            onCommand = { MediaKeys.onEasCommand(it) },
        )
        c.playbackInfo.setPlaybackStatus(if (playing) 1 else 0)
        client = c
        var newToken: Any? = null
        try {
            newToken = center.registerMusic(packageName, c)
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
            Log.i(TAG, "EAS 媒体源注册成功：包名=$packageName，token=$newToken")
            val focus = center.queryCurrentFocusClient(newToken)
            Log.i(TAG, "EAS 注册后当前焦点：${focus.ifBlank { "空" }}")
            if (focus != packageName) {
                claimPlayFocus("EAS 媒体源注册完成")
            }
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
                val removed = center.unregister(old)
                Log.i(TAG, "EAS 媒体源注销结果：$removed")
            } catch (e: Throwable) {
                Log.w(TAG, "EAS 注销失败：${e.message}")
            }
        }
    }

    private const val PERMISSION = "ecarx.oem.permission.OPENAPI_MEDIACENTER_PERMISSION"
    private const val CLAIM_COOLDOWN_MS = 500L
}
