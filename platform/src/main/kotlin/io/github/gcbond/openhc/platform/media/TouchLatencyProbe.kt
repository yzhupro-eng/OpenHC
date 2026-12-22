package io.github.gcbond.openhc.platform.media

import io.github.gcbond.openhc.platform.log.Log
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * P3 触摸打点：从车机收到触摸事件，到下一帧真正送显的时间（app 侧，不含手指采样和屏幕发光）。
 *
 * 它不是完整端到端值；完整值仍需 240fps 相机。这里先给每次短车测一个可比较的 app 内基线，
 * 并用来判断 TCP_NODELAY/后续输入优先级是否值得继续投入。只打点，不改触摸路径。
 */
object TouchLatencyProbe {
    private const val TAG = "OpenHC-Touch"
    private const val WINDOW = 100
    private const val MAX_VALID_NS = 2_000_000_000L

    private val pendingTouchNs = AtomicLong(0)
    private val samples = ArrayDeque<Long>()
    private val queueSamples = ArrayDeque<Long>()
    private val prepareSamples = ArrayDeque<Long>()
    private val writeSamples = ArrayDeque<Long>()
    private var dropped = 0L
    private var measured = 0L
    private var queued = 0L
    private var prepared = 0L
    private var writes = 0L

    /**
     * 主线程：触摸事件已经交给发送路径。
     *
     * 返回值是这次触摸的入队时刻；调用方应把它带进投递的协议线程任务，供
     * [onProtocolTask] 计算入队等待。其他调用方可以忽略返回值。
     */
    fun onTouch(nowNs: Long = System.nanoTime()): Long {
        pendingTouchNs.set(nowNs)
        return nowNs
    }

    /** 协议线程：从主线程写下入队时刻到本任务真正执行。 */
    fun onProtocolTask(touchNs: Long, nowNs: Long = System.nanoTime()) {
        val delta = nowNs - touchNs
        if (delta !in 0L..MAX_VALID_NS) return
        synchronized(this) {
            track(queueSamples, delta)
            queued++
        }
    }

    /** 协议线程：sendInput 编码/封装准备耗时；不含随后 SocketRunner 的实际 write。 */
    fun onProtocolPrepared(nanos: Long) {
        if (nanos !in 0L..MAX_VALID_NS) return
        synchronized(this) {
            track(prepareSamples, nanos)
            prepared++
        }
    }

    /** 协议线程：SocketRunner 写回控连接的实际耗时。 */
    fun onSocketWrite(nanos: Long) {
        if (nanos !in 0L..MAX_VALID_NS) return
        synchronized(this) {
            track(writeSamples, nanos)
            writes++
        }
    }

    private fun track(target: ArrayDeque<Long>, sample: Long) {
        target.addLast(sample)
        while (target.size > WINDOW) target.removeFirst()
    }

    /** 解码器渲染线程：一帧确实已送到 Surface。每帧消费最近一次触摸。 */
    fun onFrameRendered(nowNs: Long = System.nanoTime()) {
        val touch = pendingTouchNs.getAndSet(0L)
        if (touch == 0L) return
        val delta = nowNs - touch
        if (delta !in 0L..MAX_VALID_NS) {
            synchronized(this) { dropped++ }
            return
        }
        synchronized(this) {
            measured++
            track(samples, delta)
            if (measured % WINDOW == 0L) logSummaryLocked()
        }
    }

    /** 测试/下一轮车测前清一次，不要跨会话混算。 */
    fun reset() {
        pendingTouchNs.set(0L)
        synchronized(this) {
            samples.clear()
            queueSamples.clear()
            prepareSamples.clear()
            writeSamples.clear()
            dropped = 0
            measured = 0
            queued = 0
            prepared = 0
            writes = 0
        }
    }

    private fun logSummaryLocked() {
        val sorted = samples.sorted()
        if (sorted.isEmpty()) return
        val p50 = percentile(sorted, 50)
        val p90 = percentile(sorted, 90)
        Log.i(
            TAG,
            "触摸→下一帧 app 内延迟（最近 ${sorted.size} 个，累计 $measured）：" +
                "p50 ${p50 / 1_000_000}ms，p90 ${p90 / 1_000_000}ms，max ${sorted.last() / 1_000_000}ms，" +
                "无效 $dropped 次；入队等待（累计 $queued）${summary(queueSamples)}；" +
                "协议准备（累计 $prepared）${summary(prepareSamples)}；" +
                "回控写（累计 $writes）${summary(writeSamples)}",
        )
    }

    private fun summary(values: ArrayDeque<Long>): String {
        val sorted = values.sorted()
        if (sorted.isEmpty()) return "无样本"
        return "p50 ${percentile(sorted, 50) / 1_000_000}ms，" +
            "p90 ${percentile(sorted, 90) / 1_000_000}ms，" +
            "max ${sorted.last() / 1_000_000}ms"
    }

    private fun percentile(sorted: List<Long>, percent: Int): Long =
        sorted[(sorted.size - 1) * percent / 100]
}
