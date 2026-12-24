package io.github.gcbond.openhc.platform.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaRecoveryTest {
    @Test fun fastRestartWithRepeatProtection() {
        var now = 0L
        val q = AudioJitterQueue(250, 350, 800, clockNanos = { now })
        fun drainAt(n: Int) {
            q.offer(byteArrayOf(1), n - 1)
            assertNull(q.take(0))
            q.offer(byteArrayOf(2), 1)
            assertEquals(n - 1, q.take(0)?.frames)
            assertEquals(1, q.take(0)?.frames)
        }
        drainAt(250)
        for ((seconds, expected) in listOf(1 to 160, 20 to 250, 49 to 250, 79 to 160)) {
            now = seconds * 1_000_000_000L
            assertEquals(expected, q.onStarved(160))
            drainAt(expected)
        }
        assertEquals(0L, q.droppedFrames + q.trimmedFrames + q.startTrimmedFrames)
    }
}
