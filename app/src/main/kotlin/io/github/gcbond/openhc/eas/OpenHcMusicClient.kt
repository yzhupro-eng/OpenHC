package io.github.gcbond.openhc.eas

import com.ecarx.eas.sdk.mediacenter.MusicClient
import com.ecarx.eas.sdk.mediacenter.MusicPlaybackInfo
import io.github.gcbond.openhc.platform.log.Log
import io.github.gcbond.openhc.platform.media.MediaKeyForwarder

/**
 * OpenHC 在车机 EAS 媒体中心里的音乐源。
 *
 * 这里不播放音频；只把车机媒体中心发来的播放/暂停/切歌回调转给 OpenHC 的回控，
 * 让方控不再依赖 EVCC 的媒体桥。媒体中心的按钮回调是高层命令，不是 Android KeyEvent。
 */
internal class OpenHcMusicClient(
    private val onCommand: (MediaKeyForwarder.Command) -> Unit,
    private val onState: (MusicPlaybackInfo) -> Unit = {},
) : MusicClient() {
    private val info = MusicPlaybackInfo().apply {
        setPackageName(PACKAGE)
        setAppName("OpenHC")
        setTitle("手机音乐")
        setSourceType(SOURCE_TYPE)
        setPlaybackStatus(0)
    }

    val playbackInfo: MusicPlaybackInfo get() = info

    override fun onPlay(): Boolean = dispatch(MediaKeyForwarder.Command.PLAY, playing = true)

    override fun onPause(): Boolean = dispatch(MediaKeyForwarder.Command.PAUSE, playing = false)

    override fun onNext(): Boolean = dispatch(MediaKeyForwarder.Command.NEXT)

    override fun onPrevious(): Boolean = dispatch(MediaKeyForwarder.Command.PREVIOUS)

    override fun onExit(): Boolean = dispatch(MediaKeyForwarder.Command.STOP, playing = false)

    override fun onReplay(): Boolean = onPlay()

    override fun onMediaForward(z: Boolean): Boolean = false

    override fun onMediaRewind(z: Boolean): Boolean = false

    override fun onPlayMediaList(index: Int, position: Int): Boolean = onPlay()

    override fun ctrlPlayMediaList(index: Int): Boolean = onPlay()

    override fun ctrlPauseMediaList(index: Int): Boolean = onPause()

    override fun onSourceSelected(sourceType: Int): Boolean = true

    override fun getCurrentSourceType(): Int = SOURCE_TYPE

    override fun getMediaSourceTypeList(): IntArray = intArrayOf(SOURCE_TYPE)

    override fun getMusicPlaybackInfo(): MusicPlaybackInfo = info

    override fun onMediaCenterFocusChanged(packageName: String?) {
        Log.i(TAG, "EAS 媒体中心焦点变化：${packageName ?: "无"}")
    }

    private fun dispatch(command: MediaKeyForwarder.Command, playing: Boolean? = null): Boolean {
        return try {
            playing?.let {
                info.setPlaybackStatus(if (it) 1 else 0)
                onState(info)
            }
            onCommand(command)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "处理 EAS 命令 ${command.name} 失败：${e.message}")
            false
        }
    }

    private companion object {
        const val TAG = "OpenHC-Eas"
        const val PACKAGE = "io.github.gcbond.openhc"
        const val SOURCE_TYPE = 6
    }
}
