package io.github.gcbond.openhc.platform.media

import java.util.Locale
import kotlin.math.max

/**
 * 把手机码流里的 PTS 映射到车机的 System.nanoTime，并给出一个偏未来的送显时间，
 * 让 SurfaceFlinger 按这个时间取帧。思路参考 DiPlay 对 CarPlay 的源时间戳调度：
 * 用最近一窗的 `到达 - 手机时间` 低百分位估计基础延迟，再用偏高的百分位决定自适应显示延迟。
 *
 * 这里只做纯时间逻辑；PTS 不可用、时间映射明显异常或手机时间倒跳时返回 null，让调用方回退到
 * 原来的到达时间节拍。默认关闭，由解码器选项 [VideoDecoder.Options.sourceTiming] 开启。
 */
internal class SourceTimestampPacer(
    private val window: Int = 240,
    private val refreshEvery: Int = 30,
    private val minDelayNs: Long = 30_000_000L,
    private val maxDelayNs: Long = 200_000_000L,
    private val initialDelayNs: Long = 90_000_000L,
) {
    init {
        require(window >= refreshEvery && refreshEvery > 0) { "源时间戳窗口必须不小于刷新间隔" }
        require(minDelayNs in 0..maxDelayNs) { "显示延迟范围非法" }
        require(initialDelayNs in minDelayNs..maxDelayNs) { "初始显示延迟超出范围" }
    }

    private val residuals = ArrayDeque<Long>()
    private var offsetNs = NONE
    private var delayNs = initialDelayNs
    private var frames = 0L
    private var lastArrivalNs = 0L
    private var lastSenderNs = NONE
    private var lastTargetNs = NONE
    private var fallbackFrames = 0L
    private var appliedFrames = 0L

    /** 最近一次使用的显示延迟。 */
    val currentDelayNs: Long get() = delayNs

    /** 最近一次估计出的手机时钟到车机时钟偏移。 */
    val currentOffsetNs: Long get() = offsetNs

    /**
     * [senderPtsUs] 是手机给的显示时间戳（微秒），[arrivalNs] 是这一帧出解码器的时间。
     * 返回 System.nanoTime 时间基准下的送显时间；返回 null 时调用方按原节拍/立即送显处理。
     */
    fun onFrame(senderPtsUs: Long, arrivalNs: Long): Long? {
        if (senderPtsUs <= 0 || arrivalNs <= 0) {
            fallbackFrames++
            return null
        }
        val senderNs = senderPtsUs * 1_000L
        if (lastSenderNs != NONE && senderNs < lastSenderNs - 1_000_000L) {
            // 手机时间倒跳超过 1ms：不能把两段不同的时间轴放在一起排。
            fallbackFrames++
            resetWindow()
            return null
        }
        val residual = arrivalNs - senderNs
        residuals.addLast(residual)
        if (residuals.size > window) residuals.removeFirst()
        frames++

        val warming = frames < refreshEvery
        val refresh = frames % refreshEvery == 0L
        if (offsetNs == NONE || warming) {
            offsetNs = percentile(residuals, 5)
        } else if (refresh) {
            val candidate = percentile(residuals, 5)
            if (candidate - offsetNs > 500_000_000L || offsetNs - candidate > 100_000_000L) {
                offsetNs = candidate
            } else {
                // 2 毫秒/秒的缓慢跟随，避免某个快样本离开窗口时整段画面突然前移。
                val step = ((arrivalNs - lastArrivalNs).coerceAtLeast(0L) * SLEW_PER_SECOND).toLong()
                offsetNs += (candidate - offsetNs).coerceIn(-step, step)
            }
        }
        if (!warming && refresh) {
            val p90 = percentile(residuals.map { it - offsetNs }, 90)
            delayNs = (p90 + DELAY_MARGIN_NS).coerceIn(minDelayNs, maxDelayNs)
        }

        lastArrivalNs = arrivalNs
        val localNs = senderNs + offsetNs
        if (localNs - arrivalNs !in -1_000_000_000L..100_000_000L) {
            fallbackFrames++
            return null
        }
        val target = localNs + delayNs
        lastTargetNs = max(target, if (lastTargetNs == NONE) target else lastTargetNs + 1)
        lastSenderNs = senderNs
        appliedFrames++
        return lastTargetNs
    }

    fun reset() {
        resetWindow()
        offsetNs = NONE
        delayNs = initialDelayNs
        fallbackFrames = 0
        appliedFrames = 0
    }

    fun summary(): String = String.format(
        Locale.ROOT,
        "源时间戳平滑：应用 %d 回退 %d 偏移 %s 显示延迟 %.1f ms",
        appliedFrames,
        fallbackFrames,
        if (offsetNs == NONE) "-" else String.format(Locale.ROOT, "%.1f ms", offsetNs / 1e6),
        delayNs / 1e6,
    )

    private fun resetWindow() {
        residuals.clear()
        frames = 0
        lastArrivalNs = 0
        lastSenderNs = NONE
        lastTargetNs = NONE
    }

    private fun percentile(values: Collection<Long>, percent: Int): Long {
        val sorted = values.sorted()
        return sorted[((sorted.size - 1) * percent / 100).coerceIn(0, sorted.lastIndex)]
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val DELAY_MARGIN_NS = 20_000_000L
        const val SLEW_PER_SECOND = 0.002
    }
}
