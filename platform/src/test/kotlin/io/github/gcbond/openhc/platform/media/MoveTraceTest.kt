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
}
