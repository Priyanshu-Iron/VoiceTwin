package com.voicetwin.bench

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.core.content.FileProvider
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.VoiceCloneEngine
import com.voicetwin.safety.SpeakerCheck
import com.voicetwin.speak.LiveEngines
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Peak resident memory of this process, from procfs. */
object ProcMemory {
    /** Resets VmHWM to the current RSS (writes 5 to clear_refs); false if the kernel or SELinux refuses. */
    fun resetPeak(): Boolean = try {
        File("/proc/self/clear_refs").writeText("5")
        true
    } catch (e: Exception) {
        false
    }

    fun peakKb(status: String = File("/proc/self/status").readText()): Long =
        status.lineSequence().firstOrNull { it.startsWith("VmHWM:") }
            ?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull() ?: 0L
}

/** Benchmarks the app's own engines through the shared EngineHost, so only one large engine is resident. */
class AndroidBenchEnv @Inject constructor(
    private val host: EngineHost,
    private val engines: LiveEngines,
    private val embedder: Provider<SpeakerEmbedder>,
) : BenchEnv {
    override fun missing(engineId: String): List<String> = when (engineId) {
        engines.en.id -> engines.en.missing()
        engines.hi.id -> engines.hi.missing()
        engines.hiHq.id -> engines.hiHq.missing()
        else -> listOf(engineId)
    }

    override suspend fun acquireCold(engineId: String): VoiceCloneEngine {
        host.trim()
        return host.acquire(engineId)
    }

    override fun release() = host.trim()
    override fun nowNanos(): Long = System.nanoTime()
    override fun resetPeakRss(): Boolean = ProcMemory.resetPeak()
    override fun peakRssKb(): Long = ProcMemory.peakKb()

    /** WeSpeaker cosine at 16 kHz; NaN when the speaker model is missing or the reference can't be read. */
    override suspend fun similarity(ref: ReferenceClip, out: FloatArray, outRate: Int): Double = withContext(Dispatchers.Default) {
        try {
            val r = Wav.read(File(ref.wavPath))
            val e = embedder.get()
            val a = e.embed(Resampler.resample(r.samples, r.sampleRate, 16000))
            val b = e.embed(Resampler.resample(out, outRate, 16000))
            SpeakerCheck.cosine(a, b).toDouble()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Double.NaN
        }
    }
}

class AndroidDeviceInfo @Inject constructor(@ApplicationContext private val ctx: Context) : DeviceInfo {
    override fun describe(): Map<String, String> {
        val mem = ActivityManager.MemoryInfo().also { (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        return linkedMapOf(
            "manufacturer" to Build.MANUFACTURER,
            "model" to Build.MODEL,
            "soc" to if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else "unknown",
            "abi" to Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
            "cores" to Runtime.getRuntime().availableProcessors().toString(),
            "ram_mb" to (mem.totalMem / (1024 * 1024)).toString(),
            "android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "app_version" to version,
            "emulator" to isEmulator().toString(),
            "time" to LocalDateTime.now().toString(),
        )
    }

    private fun isEmulator() = Build.HARDWARE in setOf("ranchu", "goldfish") || Build.FINGERPRINT.contains("generic") ||
        Build.PRODUCT.contains("sdk")
}

/** Writes the report into cache/bench (cleared each export), shared through the app's FileProvider. */
class FileBenchExporter @Inject constructor(@ApplicationContext private val ctx: Context) : BenchExporter {
    override suspend fun export(device: Map<String, String>, rows: List<BenchResult>): List<String> = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "bench").apply { deleteRecursively(); mkdirs() }
        val name = "VoiceTwin_bench_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val csv = File(dir, "$name.csv").apply { writeText(BenchReport.csv(device, rows)) }
        val json = File(dir, "$name.json").apply { writeText(BenchReport.json(device, rows)) }
        listOf(csv, json).map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", it).toString() }
    }
}
