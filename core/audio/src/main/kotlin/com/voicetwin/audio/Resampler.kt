package com.voicetwin.audio

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rational resampler equivalent to `scipy.signal.resample_poly(x, up, down)` with its default
 * `('kaiser', 5.0)` window and zero padding (SciPy 1.17.1), computed polyphase without
 * materialising the upsampled signal.
 */
object Resampler {
    private val filters = HashMap<Pair<Int, Int>, DoubleArray>()

    fun resample(x: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        require(fromRate > 0 && toRate > 0) { "rates must be positive" }
        val g = gcd(fromRate, toRate)
        val up = toRate / g
        val down = fromRate / g
        if (up == 1 && down == 1) return x.copyOf()
        val nIn = x.size
        val nOut = ((nIn.toLong() * up + down - 1) / down).toInt()
        val halfLen = 10 * maxOf(up, down)
        val h = synchronized(filters) { filters.getOrPut(up to down) { design(up, down, halfLen) } }
        // scipy prepends nPrePad zeros to h so output samples land on the filter centre.
        val nPrePad = down - halfLen % down
        val nPreRemove = (halfLen + nPrePad) / down
        val lh = h.size + nPrePad
        val y = FloatArray(nOut)
        for (k in 0 until nOut) {
            val m = (k + nPreRemove).toLong() * down // index into the full upsampled convolution
            // full[m] = sum_i hp[m - i*up] * x[i], hp = (nPrePad zeros) + h
            val iMax = minOf((m / up).toInt(), nIn - 1)
            val lo = m - lh + 1
            val iMin = maxOf(0, if (lo <= 0) 0 else ((lo + up - 1) / up).toInt())
            var acc = 0.0
            for (i in iMin..iMax) {
                val j = (m - i.toLong() * up).toInt() - nPrePad
                if (j >= 0 && j < h.size) acc += h[j] * x[i]
            }
            y[k] = acc.toFloat()
        }
        return y
    }

    /** firwin(2*halfLen+1, 1/max(up,down), window=('kaiser', 5.0)) * up. */
    private fun design(up: Int, down: Int, halfLen: Int): DoubleArray {
        val n = 2 * halfLen + 1
        val fc = 1.0 / maxOf(up, down)
        val alpha = (n - 1) / 2.0
        val beta = 5.0
        val i0b = besselI0(beta)
        val h = DoubleArray(n) { i ->
            val m = i - alpha
            val r = 2.0 * i / (n - 1) - 1.0
            fc * sinc(fc * m) * besselI0(beta * sqrt(maxOf(0.0, 1.0 - r * r))) / i0b
        }
        val s = h.sum()
        for (i in h.indices) h[i] = h[i] / s * up
        return h
    }

    private fun sinc(x: Double) = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)

    private fun besselI0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val q = x * x / 4.0
        var k = 1
        while (term > 1e-17 * sum) {
            term *= q / (k.toDouble() * k)
            sum += term
            k++
        }
        return sum
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
