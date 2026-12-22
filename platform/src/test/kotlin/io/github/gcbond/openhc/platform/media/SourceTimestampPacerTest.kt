package io.github.gcbond.openhc.platform.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceTimestampPacerTest {
    @Test
    fun mapsPtsToLocalClockAndSchedulesAfterArrival() {
        val pacer = SourceTimestampPacer(window = 60, refreshEvery = 10)
        var lastTarget = 0L
        for (i in 0 until 40) {
            val senderUs = 1_000_000L + i * 16_667L
            val arrivalNs = senderUs * 1_000L + 10_000_000L
            val target = pacer.onFrame(senderUs, arrivalNs)
            assertNotNull("第 $i 帧应能映射", target)
            assertTrue("第 $i 帧应晚于到达", target!! > arrivalNs)
            assertTrue("目标时间应单调", target >= lastTarget)
            lastTarget = target
        }
        assertTrue(pacer.currentOffsetNs in 5_000_000L..20_000_000L)
        assertTrue(pacer.currentDelayNs in 30_000_000L..200_000_000L)
        assertTrue(pacer.summary().contains("应用 40"))
    }

    @Test
    fun invalidPtsFallsBackAndIsCounted() {
        val pacer = SourceTimestampPacer(window = 60, refreshEvery = 10)
        assertNull(pacer.onFrame(0, 1_000_000_000L))
        assertNull(pacer.onFrame(-5, 1_000_000_000L))
        assertTrue(pacer.summary().contains("回退 2"))
    }

    @Test
    fun largerJitterRaisesAdaptiveDelay() {
        val steady = SourceTimestampPacer(window = 60, refreshEvery = 10)
        val jittery = SourceTimestampPacer(window = 60, refreshEvery = 10)
        var senderUs = 1_000_000L
        var now = senderUs * 1_000L
        repeat(30) {
            steady.onFrame(senderUs, now + 10_000_000L)
            // 基础 10ms，再叠 0～60ms 的到达抖动
            val jitter = if (it % 2 == 0) 0L else 60_000_000L
            jittery.onFrame(senderUs, now + 10_000_000L + jitter)
            senderUs += 16_667
            now = senderUs * 1_000L
        }
        assertTrue(jittery.currentDelayNs > steady.currentDelayNs)
    }

    @Test
    fun senderClockGoingBackwardsFallsBack() {
        val pacer = SourceTimestampPacer(window = 60, refreshEvery = 10)
        assertNotNull(pacer.onFrame(1_000_000, 1_010_000_000))
        assertNull(pacer.onFrame(900_000, 1_020_000_000))
        assertTrue(pacer.summary().contains("回退 1"))
    }
}
