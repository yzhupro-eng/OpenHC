package io.github.gcbond.openhc.platform.media

import kotlin.test.*

class MoveTraceTest {
    @Test fun ignoreOtherWritesCachedFramesAndUnrelatedCallbacks() {
        val rows = mutableListOf<String>()
        val trace = MoveTrace { rows.add(it) }
        val input = Any()
        val write = Any()
        val decoder = Any()
        trace.start(input, 1000, 1000, 8, 2, 3, 1)
        trace.task(input, 2000, 4000)
        trace.prepared(input, write)
        trace.written(Any(), 1000, 5000)
        trace.arrival(decoder, 1, 5500)
        trace.written(write, 1000, 6000)
        trace.arrival(decoder, 2, 5000)
        trace.arrival(decoder, 3, 9000)
        trace.feed(decoder, 2, 10, 10000)
        trace.feed(decoder, 3, 11, 11000)
        trace.decoded(decoder, 11, 14000)
        trace.render(decoder, 10, 16000)
        trace.render(Any(), 11, 18000)
        assertTrue(rows.isEmpty())
        trace.render(decoder, 11, 20000)
        assertTrue(rows.single().contains("nextVideoUs=3 feedUs=2 decodeUs=3 renderUs=6 appUs=19"))
    }

    @Test fun timeoutDoesNotCompleteNextGesture() {
        val rows = mutableListOf<String>()
        val trace = MoveTrace { rows.add(it) }
        trace.start(Any(), 1000, 0, 1, 1, 0, 0)
        trace.start(Any(), 5000, 0, 1, 1, 0, 0)
        trace.expire(2000001000L)
        assertTrue(rows.single().contains("superseded"))
        trace.expire(2000005000L)
        assertTrue(rows.last().contains("timeout"))
        assertTrue(rows.last().contains("appUs=-1"))
    }
    @Test fun renderArrivingAfterNextGestureStillMatches() {
        val rows = mutableListOf<String>()
        val trace = MoveTrace { rows.add(it) }
        val first = Any()
        val second = Any()
        val write = Any()
        val decoder = Any()
        trace.start(first, 1000, 1000, 8, 2, 1, 0)
        trace.task(first, 1000, 1200)
        trace.prepared(first, write)
        trace.written(write, 100, 1300)
        trace.arrival(decoder, 5, 2000)
        trace.feed(decoder, 5, 50, 2200)
        trace.start(second, 2500, 500, 8, 2, 1, 0)
        // 第一条已经拿到第 5 帧，等解码/渲染；新手势不能把它丢掉。
        trace.decoded(decoder, 50, 3000)
        trace.render(decoder, 50, 5000)
        assertEquals(1, rows.size)
        assertTrue(rows.single().contains("id=1 render"))
        assertTrue(rows.single().contains("renderUs=2"))
    }

}
