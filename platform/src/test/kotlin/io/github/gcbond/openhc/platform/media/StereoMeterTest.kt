package io.github.gcbond.openhc.platform.media

import kotlin.test.*

class StereoMeterTest {
    @Test fun splitWindowAndReset() {
        val m = StereoMeter(2)
        val data = byteArrayOf(7, 0, 64, 0, -64, 7)
        assertNull(m.accept(data, 1, 4))
        assertEquals("frames=2 rmsDbFS=-6.0,-6.0 peakDbFS=-6.0 rails=0 corr=-1.000", m.accept(data, 1, 4))
        assertEquals("frames=2 rmsDbFS=-inf,-inf peakDbFS=-inf rails=0 corr=NA", m.accept(ByteArray(8), 0, 8))
    }

    @Test fun railsAndIdenticalChannels() {
        val b = byteArrayOf(0,-128,0,-128,-1,127,-1,127)
        val copy = b.copyOf()
        assertEquals("frames=2 rmsDbFS=-0.0,-0.0 peakDbFS=0.0 rails=4 corr=1.000", StereoMeter(2).accept(b, 0, 8))
        assertContentEquals(copy, b)
    }
}
