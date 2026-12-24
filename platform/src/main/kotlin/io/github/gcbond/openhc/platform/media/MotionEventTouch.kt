package io.github.gcbond.openhc.platform.media

import android.view.MotionEvent
import io.github.gcbond.openhc.core.hisight.HiSightInput

/**
 * 把一个 [MotionEvent]（坐标相对于接收触摸的视图）交给 [TouchMapper]，返回要依次发给手机的触摸事件。
 *
 * MOVE 事件里批量带来的历史采样点逐个送进去，手机端拿到的轨迹和采样率与本机一致（快速滑动时惯性更准）；
 * 位置没变的采样点不会重复发送。其他动作（悬停、滚轮等）不处理。
 */
fun TouchMapper.onMotionEvent(event: MotionEvent, probe: Boolean = false): List<HiSightInput.Touch> {
    val atNs = if (probe) System.nanoTime() else 0L
    val received = if (probe) android.os.SystemClock.uptimeMillis() else 0L
    val action = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> TouchMapper.Action.DOWN
        MotionEvent.ACTION_POINTER_DOWN -> TouchMapper.Action.POINTER_DOWN
        MotionEvent.ACTION_MOVE -> TouchMapper.Action.MOVE
        MotionEvent.ACTION_POINTER_UP -> TouchMapper.Action.POINTER_UP
        MotionEvent.ACTION_UP -> TouchMapper.Action.UP
        MotionEvent.ACTION_CANCEL -> TouchMapper.Action.CANCEL
        else -> return emptyList()
    }
    val count = event.pointerCount
    if (probe && (count != 1 || action != TouchMapper.Action.MOVE)) FirstMoveProbe.down(null, 0L)
    val ids = IntArray(count) { event.getPointerId(it) }
    val xs = FloatArray(count)
    val ys = FloatArray(count)
    if (action == TouchMapper.Action.MOVE && event.historySize > 0) {
        val out = ArrayList<HiSightInput.Touch>()
        for (h in 0 until event.historySize) {
            for (i in 0 until count) {
                xs[i] = event.getHistoricalX(i, h)
                ys[i] = event.getHistoricalY(i, h)
            }
            val mapped = onEvent(action, -1, count, ids, xs, ys)
            if (probe) FirstMoveProbe.move(mapped.firstOrNull(), event.getHistoricalEventTime(h), received, atNs, event.historySize)
            out += mapped
        }
        for (i in 0 until count) {
            xs[i] = event.getX(i)
            ys[i] = event.getY(i)
        }
        val current = onEvent(action, -1, count, ids, xs, ys)
        if (probe) FirstMoveProbe.move(current.firstOrNull(), event.eventTime, received, atNs, event.historySize)
        out += current
        return out
    }
    for (i in 0 until count) {
        xs[i] = event.getX(i)
        ys[i] = event.getY(i)
    }
    val result = onEvent(action, event.getPointerId(event.actionIndex), count, ids, xs, ys)
    if (probe && action == TouchMapper.Action.DOWN) {
        FirstMoveProbe.down(result.firstOrNull()?.points?.singleOrNull(), event.eventTime)
    } else if (probe && action == TouchMapper.Action.MOVE) {
        FirstMoveProbe.move(result.firstOrNull(), event.eventTime, received, atNs, 0)
    }
    return result
}
