package io.github.gcbond.openhc.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import io.github.gcbond.openhc.core.hisight.HiSightInput
import io.github.gcbond.openhc.core.session.SessionAction
import io.github.gcbond.openhc.core.session.SessionOutput
import io.github.gcbond.openhc.platform.log.Log
import io.github.gcbond.openhc.platform.media.MediaKeyForwarder
import io.github.gcbond.openhc.platform.media.MediaKeySession
import io.github.gcbond.openhc.settings.MediaKeyPreferences
import io.github.gcbond.openhc.eas.EasMediaSource

/**
 * 车机的方向盘、媒体键转给手机（全进程唯一；有线和无线同时只有一个连接）。日志标签 `OpenHC-Keys`。
 *
 * 两个入口共用一个 [MediaKeyForwarder]（配对按下抬起、去掉重复）：
 * - **车机 EAS 媒体源**：方向盘方控经车机媒体中心直接回调 [onEasCommand]；
 * - **前台窗口 / 媒体按钮会话**：主界面收到的按键交给 [onWindowKey]；本应用不在前台时，只在「按键已就绪」
 *   且「我们替手机拿着媒体焦点」时建立会话，长期失去媒体焦点（车机收音机等）、手机放弃焦点、连接结束时关掉。
 * 同一个物理按键可能从 EAS 和媒体按键两路各来一次，[MediaKeyForwarder] 在 500 毫秒内只转一次。
 *
 * 连接这边：手机选回了按键、接受了 PLAY 后调 [ready]，收尾时调 [gone]；音频焦点的变化经 [mediaFocus] 报进来
 * （可以早于 [ready]）。公开方法任意线程可调，状态都在主线程上改；[onWindowKey] 只在主线程上调。
 */
object MediaKeys {
    private const val TAG = "OpenHC-Keys"

    /** 一次连接：[label] 用于日志，[send] 把一个按键投到协议线程上发出（不阻塞，主线程上调用）。 */
    class Target(val label: String, val send: (HiSightInput.Key) -> Unit) {
        internal var keysReady = false
        internal var mediaFocus = false
        internal var retired = false
    }

    private val main = Handler(Looper.getMainLooper())

    // 以下只在主线程上访问。
    private val forwarder = MediaKeyForwarder()
    private var appContext: Context? = null
    private var target: Target? = null
    private var session: MediaKeySession? = null
    /** 语音键短按会从车机广播来两次，500 毫秒内只转一次。 */
    private var lastVoiceAt = 0L

    /** 这次连接可以发键了（手机选回了按键事件、接受了 PLAY）。 */
    fun ready(context: Context, target: Target) {
        val app = context.applicationContext ?: context
        main.post {
            if (target.retired) return@post
            appContext = app
            this.target?.takeIf { it !== target }?.let {
                Log.w(TAG, "上一个连接（${it.label}）没报结束，按已结束处理")
                forwarder.ready = false
            }
            this.target = target
            target.keysReady = true
            lastVoiceAt = 0L
            forwarder.ready = true
            Log.i(TAG, "按键已就绪（${target.label}）：方向盘、媒体键转给手机；替手机拿着媒体焦点：${yesNo(target.mediaFocus)}")
            updateSession("按键就绪")
            if (MediaKeyPreferences(app).nativeEasSource) EasMediaSource.start(app, target.mediaFocus)
        }
    }

    /** 连接收尾：不再转键，关掉媒体按钮会话。可重复调用。 */
    fun gone(target: Target) {
        main.post {
            target.retired = true
            target.keysReady = false
            target.mediaFocus = false
            if (this.target !== target) return@post
            this.target = null
            forwarder.ready = false
            Log.i(TAG, "按键停用（${target.label}）：连接结束，媒体键交还车机")
            updateSession("连接结束")
            EasMediaSource.stop()
        }
    }

    /** 我们是不是在替手机拿着媒体焦点（音频焦点控制报来的变化）。 */
    fun mediaFocus(target: Target, held: Boolean) {
        main.post {
            if (target.retired || target.mediaFocus == held) return@post
            target.mediaFocus = held
            if (this.target !== target) return@post
            Log.i(TAG, "替手机拿着媒体焦点：${yesNo(held)}（${target.label}）")
            EasMediaSource.setPlaying(held)
            updateSession(if (held) "拿到媒体焦点" else "媒体焦点放掉了")
        }
    }

    /** 投屏参数协商完了（任意线程）：记一行这次能不能转键。 */
    fun negotiated(target: Target, declared: Boolean, keyInput: Boolean) {
        when {
            !declared -> Log.i(TAG, "（${target.label}）设置里关了方向盘切歌，这次没声明按键")
            keyInput -> Log.i(TAG, "（${target.label}）手机选回了按键事件，手机接受 PLAY 后开始转键")
            else -> Log.w(TAG, "（${target.label}）手机没选回按键事件或没给回控端口：这次方向盘切歌不可用，投屏照常")
        }
    }

    /**
     * 协议线程上把一个按键交给会话（[send] 是会话的 sendInput），写一行发出了多少字节。不合法或顺序不对只记日志、
     * 不影响连接。不走触摸那条路：那边按触摸是否就绪放行，出错还会清掉触摸状态。
     */
    fun sendNow(label: String, key: HiSightInput.Key, send: (HiSightInput) -> List<SessionOutput>): List<SessionOutput> {
        val what = "${if (key.action == HiSightInput.Key.Action.DOWN) "按下" else "抬起"} ${MediaKeyForwarder.label(key.keyCode)}"
        return try {
            val outputs = send(key)
            val bytes = outputs.sumOf { (it as? SessionAction.Write)?.bytes?.size ?: 0 }
            if (bytes > 0) {
                Log.i(TAG, "（$label）回控连接写出按键包：$what，$bytes 字节")
            } else {
                Log.w(TAG, "（$label）$what 没发出：回控连接还没就绪或会话已结束")
            }
            outputs
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "（$label）$what 没发出：${e.message}")
            emptyList()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "（$label）$what 没发出：${e.message}")
            emptyList()
        }
    }

    /**
     * 车机方向盘语音键（短按）：车机 keyserver 发广播，OpenHC 收到后经回控通道向手机发
     * KEYCODE_VOICE_ASSIST(219)，交给手机语音助手。按键本身不是 Linux input，也不会进前台窗口的 onKeyDown。
     * 短按广播可能有重复，500ms 内只转一次。
     */
    fun voiceAssist(keyCode: Int = KEYCODE_VOICE_ASSIST) {
        main.post {
            val current = target
            if (current == null || current.retired || !current.keysReady) {
                Log.w(TAG, "语音键：没有正在连接且可发键的手机")
                return@post
            }
            val now = SystemClock.uptimeMillis()
            if (now - lastVoiceAt < VOICE_DEDUP_MS) {
                Log.i(TAG, "语音键：${now - lastVoiceAt}ms 内重复广播，忽略")
                return@post
            }
            lastVoiceAt = now
            Log.i(TAG, "语音键：经${current.label}向手机发语音助手键(${keyCode})")
            current.send(HiSightInput.Key(HiSightInput.Key.Action.DOWN, keyCode, 0))
            current.send(HiSightInput.Key(HiSightInput.Key.Action.UP, keyCode, 0))
        }
    }

    /**
     * 主界面收到的按键（主线程，在交给界面之前）。返回 true 表示吃掉了（转给了手机，或是已转过的按键的后续），
     * 调用方不要再往下派；返回 false 照常处理。
     */
    fun onWindowKey(event: KeyEvent): Boolean {
        if (event.keyCode !in MediaKeyForwarder.KEY_CODES) {
            if (event.repeatCount == 0) {
                Log.i(
                    TAG,
                    "未识别的窗口按键：keyCode=${event.keyCode} action=${event.action} " +
                        "scanCode=${event.scanCode} source=${event.source}",
                )
            }
            return false
        }
        return handle(event, MediaKeyForwarder.Source.WINDOW)
    }

    /**
     * EAS 媒体中心（车机自己的方控桥）发来的高层命令。和窗口/媒体会话走同一个
     * 配对、去重与发送路径，所以不需要 EVCC 的媒体桥也能转给手机。
     */
    fun onEasCommand(command: MediaKeyForwarder.Command) {
        main.post {
            val result = forwarder.onCommand(command, MediaKeyForwarder.Source.EAS, SystemClock.uptimeMillis())
            Log.i(
                TAG,
                "收到播放控制命令 ${MediaKeyForwarder.label(command.keyCode)}，来自车机 EAS 媒体源：${result.note}",
            )
            deliver(result)
        }
    }

    // ---------------- 主线程 ----------------

    private fun handle(event: KeyEvent, source: MediaKeyForwarder.Source): Boolean {
        val down = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }
        val result = forwarder.onKey(
            event.keyCode,
            down,
            event.repeatCount,
            event.eventTime,
            source,
            SystemClock.uptimeMillis(),
        )
        if (event.repeatCount == 0) {
            Log.i(
                TAG,
                "收到 ${MediaKeyForwarder.label(event.keyCode)} ${if (down) "按下" else "抬起"}，来自${source.label}：" +
                    "${result.note}${if (result.handled) "" else "（不吃掉）"}",
            )
        }
        deliver(result)
        return result.handled
    }

    private fun deliver(result: MediaKeyForwarder.Result) {
        if (result.keys.isEmpty()) return
        val current = target ?: return
        for (key in result.keys) {
            Log.i(
                TAG,
                "发给手机（${current.label}）：${if (key.action == HiSightInput.Key.Action.DOWN) "按下" else "抬起"} " +
                    MediaKeyForwarder.label(key.keyCode),
            )
            current.send(key)
        }
    }

    /** 媒体按钮会话只在「按键就绪」且「替手机拿着媒体焦点」时存在。 */
    private fun updateSession(why: String) {
        val current = target
        val want = current != null && current.keysReady && current.mediaFocus
        val open = session
        if (want && open == null) {
            val context = appContext ?: return
            session = try {
                MediaKeySession(context, SESSION_TAG, SessionListener)
            } catch (e: RuntimeException) {
                Log.w(TAG, "建媒体按钮会话失败（${e.javaClass.simpleName}：${e.message}），只能在投屏页前台时转键")
                null
            }
            if (session != null) Log.i(TAG, "建媒体按钮会话（$why）：不在前台时按方向盘也转给手机")
        } else if (!want && open != null) {
            open.close()
            session = null
            Log.i(TAG, "关媒体按钮会话（$why）：不在前台时方向盘键交还车机")
        }
    }

    private object SessionListener : MediaKeySession.Listener {
        override fun onMediaKey(event: KeyEvent): Boolean = handle(event, MediaKeyForwarder.Source.SESSION)

        override fun onCommand(command: MediaKeyForwarder.Command) {
            val result = forwarder.onCommand(command, MediaKeyForwarder.Source.SESSION, SystemClock.uptimeMillis())
            Log.i(TAG, "收到播放控制命令 ${MediaKeyForwarder.label(command.keyCode)}，来自媒体会话：${result.note}")
            deliver(result)
        }
    }

    private fun yesNo(value: Boolean) = if (value) "是" else "否"

    private const val SESSION_TAG = "OpenHC"

    /** Android KeyEvent.KEYCODE_VOICE_ASSIST。 */
    private const val KEYCODE_VOICE_ASSIST = 219
    private const val VOICE_DEDUP_MS = 500L
}
