package com.voicetwin.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The inverse STFT of Vocos' head (`padding="center"`): `torch.istft(mag·(cos + i·sin), n_fft=1024,
 * hop=256, win=1024, hann (periodic), center=True)`, used after sherpa's `vocos_24khz.onnx`, which returns
 * `mag`, `cos` and `sin` with shape (513, frames). Output length `256·(frames−1)`.
 */
object Istft {
    private const val N = 1024
    private const val HOP = 256
    private const val BINS = N / 2 + 1
    private val window = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
    private val twRe = DoubleArray(N / 2) { cos(2 * PI * it / N) }
    private val twIm = DoubleArray(N / 2) { sin(2 * PI * it / N) } // +sign: inverse transform
    private val bitRev = IntArray(N) { Integer.reverse(it) ushr (32 - 10) }

    /** [mag], [cos], [sin] are `[bin][frame]` row-major (bin * frames + frame). */
    fun vocos(mag: FloatArray, cos: FloatArray, sin: FloatArray, frames: Int): FloatArray {
        require(mag.size == BINS * frames && cos.size == mag.size && sin.size == mag.size) { "expected 513 x $frames" }
        val full = N + HOP * (frames - 1)
        val ola = DoubleArray(full)
        val env = DoubleArray(full)
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        for (f in 0 until frames) {
            // Hermitian spectrum; imag parts of DC and Nyquist are ignored, as irfft does.
            for (k in 0 until BINS) {
                val m = mag[k * frames + f].toDouble()
                re[k] = m * cos[k * frames + f]
                im[k] = if (k == 0 || k == N / 2) 0.0 else m * sin[k * frames + f]
            }
            for (k in 1 until N / 2) {
                re[N - k] = re[k]
                im[N - k] = -im[k]
            }
            inverseFft(re, im)
            val at = f * HOP
            for (n in 0 until N) {
                val w = window[n]
                ola[at + n] += re[n] / N * w
                env[at + n] += w * w
            }
        }
        val out = FloatArray(HOP * (frames - 1))
        for (i in out.indices) {
            val e = env[i + N / 2]
            out[i] = if (e > 1e-11) (ola[i + N / 2] / e).toFloat() else 0f
        }
        return out
    }

    /** In-place radix-2 complex FFT with a positive exponent (unscaled inverse DFT). */
    private fun inverseFft(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until N) {
            val j = bitRev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= N) {
            val half = size / 2
            val step = N / size
            var start = 0
            while (start < N) {
                for (k in 0 until half) {
                    val wr = twRe[k * step]
                    val wi = twIm[k * step]
                    val a = start + k
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                }
                start += size
            }
            size *= 2
        }
    }
}
