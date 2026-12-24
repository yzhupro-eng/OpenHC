package io.github.gcbond.openhc.platform.media

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/** 仅播放线程使用。按音频时长分窗，不保留样本。 */
internal class StereoMeter(private val window: Int) {
    private var frames = 0
    private var left = 0L
    private var right = 0L
    private var cross = 0L
    private var peak = 0
    private var rails = 0

    private fun sample(b: ByteArray, i: Int) =
        (b[i].toInt() and 255) or (b[i + 1].toInt() shl 8)

    private fun db(power: Double) =
        if (power == 0.0) "-inf" else "%.1f".format(java.util.Locale.ROOT, 10 * log10(power / 1073741824.0))

    fun accept(b: ByteArray, offset: Int, length: Int): String? {
        var result: String? = null
        var i = offset
        while (i + 3 < offset + length) {
            val l = sample(b, i)
            val r = sample(b, i + 2)
            left += l * l
            right += r * r
            cross += l * r
            peak = maxOf(peak, abs(l), abs(r))
            if (l == -32768 || l == 32767) rails++
            if (r == -32768 || r == 32767) rails++
            i += 4
            if (++frames == window) {
                val norm = sqrt(left.toDouble() * right)
                val corr = if (norm == 0.0) "NA" else "%.3f".format(java.util.Locale.ROOT, cross / norm)
                result = "frames=$frames rmsDbFS=${db(left.toDouble()/frames)},${db(right.toDouble()/frames)} " +
                    "peakDbFS=${db(peak.toDouble()*peak)} rails=$rails corr=$corr"
                frames = 0
                left = 0
                right = 0
                cross = 0
                rails = 0
                peak = 0
            }
        }
        return result
    }
}
