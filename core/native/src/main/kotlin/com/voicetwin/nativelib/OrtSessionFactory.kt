package com.voicetwin.nativelib

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.util.Log
import javax.inject.Inject

/** A session plus the execution provider that actually accepted the model. */
data class OrtSessionHandle(val session: OrtSession, val provider: String)

/**
 * Creates ONNX Runtime sessions, trying accelerated providers first and falling back on
 * session-creation failure: NNAPI -> XNNPACK -> CPU.
 */
class OrtSessionFactory @Inject constructor() {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()

    fun create(modelPath: String, preferAccel: Boolean = true): OrtSessionHandle {
        val order = if (preferAccel) listOf("nnapi", "xnnpack", "cpu") else listOf("cpu")
        var last: OrtException? = null
        for (provider in order) {
            try {
                return OrtSessionHandle(env.createSession(modelPath, options(provider)), provider)
            } catch (e: OrtException) {
                Log.w(TAG, "provider $provider rejected $modelPath: ${e.message}")
                last = e
            }
        }
        throw checkNotNull(last)
    }

    private fun options(provider: String) = OrtSession.SessionOptions().apply {
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        // Without this ORT uses every core (8 on the Moto) for each session: hot and battery-hungry.
        setIntraOpNumThreads(ComputeBudget.THREADS)
        setInterOpNumThreads(1)
        when (provider) {
            "nnapi" -> addNnapi()
            "xnnpack" -> addXnnpack(emptyMap())
        }
    }

    private companion object {
        const val TAG = "OrtSessionFactory"
    }
}
