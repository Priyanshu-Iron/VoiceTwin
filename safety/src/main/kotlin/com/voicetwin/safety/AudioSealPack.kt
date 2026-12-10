package com.voicetwin.safety

import com.voicetwin.engine.api.PackPaths
import com.voicetwin.nativelib.OrtSessionFactory

/** The `audioseal` model pack (manifest id) and its two graphs. */
object AudioSealPack {
    const val ID = "audioseal"
    const val GENERATOR = "audioseal-16bit-generator.onnx"
    const val DETECTOR = "audioseal-16bit-detector.onnx"

    fun isInstalled(paths: PackPaths): Boolean =
        paths.pathOf(ID, GENERATOR) != null && paths.pathOf(ID, DETECTOR) != null

    /** A model over the installed pack; throws [com.voicetwin.engine.api.MissingModelException] on first use if absent. */
    fun model(paths: PackPaths, factory: OrtSessionFactory): WatermarkModel {
        val gen = paths.pathOf(ID, GENERATOR)
        val det = paths.pathOf(ID, DETECTOR)
        if (gen == null || det == null) throw com.voicetwin.engine.api.MissingModelException(listOf(ID))
        return OrtWatermarkModel(gen.path, det.path, factory)
    }
}
