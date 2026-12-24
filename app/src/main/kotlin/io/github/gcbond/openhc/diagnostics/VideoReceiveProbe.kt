package io.github.gcbond.openhc.diagnostics

import io.github.gcbond.openhc.platform.log.Log

/**
 * 视频 socket 读完到协议线程开始处理之间的等待。用来判断接收线程调度/协议线程排队是否造成画面突发或长间隔。
 * 每秒一条 `OpenHC-VideoReceive` 日志；只看 VIDEO 通道，由控制器过滤。
 */
object VideoReceiveProbe {
    private const val TAG = "OpenHC-VideoReceive"
    private const val WINDOW_NS = 1_000_000_000L
    private const val OVER_10_MS = 10_000_000L
    private const val OVER_20_MS = 20_000_000L
    private const val OVER_50_MS = 50_000_000L

    private var windowStartNs = 0L
    private var count = 0L
    private var sumNs = 0L
    private var maxNs = 0L
    private var over10 = 0
    private var over20 = 0
    private var over50 = 0

    @Synchronized
    fun record(waitNs: Long) {
        val now = System.nanoTime()
        if (windowStartNs == 0L) windowStartNs = now
        val w = waitNs.coerceAtLeast(0L)
        count++
        sumNs += w
        if (w > maxNs) maxNs = w
        if (w > OVER_10_MS) over10++
        if (w > OVER_20_MS) over20++
        if (w > OVER_50_MS) over50++
        if (now - windowStartNs < WINDOW_NS) return
        if (count > 0) {
            Log.i(
                TAG,
                "视频接收线程等待（${(now - windowStartNs) / 1_000_000}ms）：$count 次 均 " +
                    "${sumNs / count / 1_000_000}ms 最大 ${maxNs / 1_000_000}ms " +
                    ">10ms $over10 >20ms $over20 >50ms $over50",
            )
        }
        windowStartNs = now
        count = 0
        sumNs = 0
        maxNs = 0
        over10 = 0
        over20 = 0
        over50 = 0
    }
}
