package io.github.gcbond.openhc.platform.media

import io.github.gcbond.openhc.core.hisight.HiSightInput
import io.github.gcbond.openhc.platform.log.Log
import kotlin.math.hypot

/** 仅诊断无线单指起步。事件时间使用 uptime，同一进程的阶段间隔用 nanoTime。
 * 首个后到的视频帧可能早已在手机上生成，不能将其视为地图实际位移。 */
object FirstMoveProbe {
    private val trace = MoveTrace { Log.i("OpenHC-FirstMove", it) }
    private var down: HiSightInput.Point? = null
    private var downTime = 0L
    private var skipped = 0

    internal fun down(point: HiSightInput.Point?, time: Long) {
        down = point
        downTime = time
        skipped = 0
    }

    internal fun move(touch: HiSightInput.Touch?, sample: Long, received: Long, atNs: Long, history: Int) {
        val origin = down ?: return
        if (touch == null) {
            skipped++
            return
        }
        down = null
        val p = touch.points.singleOrNull() ?: return
        val distance = hypot((p.x - origin.x).toDouble(), (p.y - origin.y).toDouble()).toInt()
        trace.start(touch, atNs, sample - downTime, received - sample, distance, history, skipped)
    }

    fun task(input: HiSightInput, queuedNs: Long) = trace.task(input, queuedNs, System.nanoTime())
    fun prepared(input: HiSightInput, write: Any) = trace.prepared(input, write)
    fun written(write: Any, duration: Long) = trace.written(write, duration, System.nanoTime())
    internal fun arrival(decoder: Any, seq: Long, ns: Long) = trace.arrival(decoder, seq, ns)
    internal fun feed(decoder: Any, seq: Long, pts: Long) = trace.feed(decoder, seq, pts, System.nanoTime())
    internal fun decoded(decoder: Any, pts: Long) = trace.decoded(decoder, pts, System.nanoTime())
    internal fun render(decoder: Any, pts: Long, ns: Long) = trace.render(decoder, pts, ns)
    fun expire() = trace.expire(System.nanoTime())
}

internal class MoveTrace(private val report: (String) -> Unit) {
    private class Sample(val id: Long, val input: Any, val start: Long, val info: String) {
        var write: Any? = null
        var queue = 0L
        var task = 0L
        var written = 0L
        var cost = 0L
        var decoder: Any? = null
        var seq = -1L
        var arrival = 0L
        var feed = 0L
        var pts = -1L
        var decoded = 0L
    }
    private val active = ArrayList<Sample>()
    /** 最新一次触摸，正在等下一帧到达。 */
    private var waitingArrival: Sample? = null
    private var serial = 0L

    @Synchronized fun start(input: Any, ns: Long, held: Long, dispatch: Long, distance: Int, history: Int, skipped: Int) {
        // 上一次触摸还没等到「下一帧」就来了新手势：这一条只能记 superseded。
        // 已经拿到那一帧的样本留在 active 里等 decode/render 回调，不能因为新手势就丢掉；
        // 444 的 22 条样本都是这样被下一手势顶掉，后来永远匹配不到渲染。
        waitingArrival?.let { finish(it, "superseded") }
        val sample = Sample(++serial, input, ns,
            "heldMs=$held dispatchMs=$dispatch distancePx=$distance history=$history skipped=$skipped")
        active += sample
        waitingArrival = sample
        if (active.size > MAX_ACTIVE) finish(active.first(), "superseded")
    }

    @Synchronized fun task(input: Any, queued: Long, ns: Long) {
        val s = waitingArrival ?: return
        if (s.input === input) { s.queue = queued; s.task = ns }
    }

    @Synchronized fun prepared(input: Any, write: Any) {
        val s = waitingArrival ?: return
        if (s.input === input) s.write = write
    }

    @Synchronized fun written(write: Any, cost: Long, ns: Long) {
        val s = waitingArrival ?: return
        if (s.write !== write) return
        s.write = null
        s.cost = cost
        s.written = ns
    }

    @Synchronized fun arrival(decoder: Any, seq: Long, ns: Long) {
        val s = waitingArrival ?: return
        if (s.written == 0L || ns < s.written || s.decoder != null) return
        s.decoder = decoder
        s.arrival = ns
        s.seq = seq
        waitingArrival = null
    }

    @Synchronized fun feed(decoder: Any, seq: Long, pts: Long, ns: Long) {
        val s = active.firstOrNull { it.decoder === decoder && it.seq == seq && it.feed == 0L } ?: return
        s.pts = pts
        s.feed = ns
    }

    @Synchronized fun decoded(decoder: Any, pts: Long, ns: Long) {
        val s = active.firstOrNull { it.decoder === decoder && it.feed != 0L && it.pts == pts && it.decoded == 0L } ?: return
        s.decoded = ns
    }

    @Synchronized fun render(decoder: Any, pts: Long, ns: Long) {
        val s = active.firstOrNull { it.decoder === decoder && it.decoded != 0L && it.pts == pts && ns >= it.decoded } ?: return
        finish(s, "render", ns)
    }

    @Synchronized fun expire(ns: Long) {
        val copy = ArrayList(active)
        for (s in copy) {
            if (ns - s.start >= 2_000_000_000L) finish(s, "timeout")
        }
    }

    private fun finish(s: Sample, status: String, render: Long = 0) {
        active.remove(s)
        if (waitingArrival === s) waitingArrival = null
        fun us(a: Long, b: Long) = if (a != 0L && b >= a) (b - a) / 1000 else -1L
        report("id=${s.id} $status ${s.info} mapUs=${us(s.start,s.queue)} waitUs=${us(s.queue,s.task)} " +
            "taskToWriteUs=${us(s.task,s.written)} writeUs=${if (s.written == 0L) -1L else s.cost / 1000} " +
            "nextVideoUs=${us(s.written,s.arrival)} feedUs=${us(s.arrival,s.feed)} " +
            "decodeUs=${us(s.feed,s.decoded)} renderUs=${us(s.decoded,render)} appUs=${us(s.start,render)}")
    }

    private companion object {
        const val MAX_ACTIVE = 16
    }
}
