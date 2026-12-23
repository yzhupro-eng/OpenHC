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
 *
 * 播放/暂停这个物理键在车机媒体中心里会按它认为的状态分别回调 onPlay/onPause。
 * 车机不知道手机真实在放还是已暂停（手机自己起播/暂停时 EAS 收不到状态），
 * 照回调转「播放」或「暂停」就会在状态不一致时按了没反应。这里两个都转成手机的
 * 「播放暂停」键（85），由手机按自己的真实状态切换；HiCar/CarPlay 盒子也只认这个键。
 */
internal class OpenHcMusicClient(
    packageName: String,
    private val onCommand: (MediaKeyForwarder.Command) -> Unit,
) : MusicClient() {
    private val info = MusicPlaybackInfo().apply {
        setPackageName(packageName)
        setAppName("OpenHC")
        setTitle("手机音乐")
        setSourceType(SOURCE_TYPE)
        setPlaybackStatus(0)
    }

    val playbackInfo: MusicPlaybackInfo get() = info

    override fun onPlay(): Boolean = dispatch(MediaKeyForwarder.Command.PLAY_PAUSE)

    override fun onPause(): Boolean = dispatch(MediaKeyForwarder.Command.PLAY_PAUSE)

    override fun onNext(): Boolean = dispatch(MediaKeyForwarder.Command.NEXT)

    override fun onPrevious(): Boolean = dispatch(MediaKeyForwarder.Command.PREVIOUS)

    override fun onExit(): Boolean = dispatch(MediaKeyForwarder.Command.STOP)

    override fun onReplay(): Boolean = dispatch(MediaKeyForwarder.Command.PLAY)

    override fun onMediaForward(z: Boolean): Boolean = false

    override fun onMediaRewind(z: Boolean): Boolean = false

    override fun onPlayMediaList(index: Int, position: Int): Boolean = dispatch(MediaKeyForwarder.Command.PLAY)

    override fun ctrlPlayMediaList(index: Int): Boolean = dispatch(MediaKeyForwarder.Command.PLAY)

    override fun ctrlPauseMediaList(index: Int): Boolean = dispatch(MediaKeyForwarder.Command.PAUSE)

    override fun onSourceSelected(sourceType: Int): Boolean = true

    override fun getCurrentSourceType(): Int = SOURCE_TYPE

    override fun getMediaSourceTypeList(): IntArray = intArrayOf(SOURCE_TYPE)

    override fun getMusicPlaybackInfo(): MusicPlaybackInfo = info

    override fun onMediaCenterFocusChanged(packageName: String?) {
        EasMediaSource.onFocusChanged(packageName)
    }

    private fun dispatch(command: MediaKeyForwarder.Command): Boolean {
        return try {
            onCommand(command)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "处理 EAS 命令 ${command.name} 失败：${e.message}")
            false
        }
    }

    private companion object {
        const val TAG = "OpenHC-Eas"
        const val SOURCE_TYPE = 6
    }
}
