package com.voicetwin.nativelib

/**
 * How much of the CPU VoiceTwin's models may use. Kept low on purpose: at 4 threads a 15 s Hindi
 * reference drove the Moto Edge 70 to thermal status SEVERE (P8 phone run), and measured there
 * 4 -> 3 threads cost only ~13% speed. Every engine and ONNX Runtime session uses this.
 */
object ComputeBudget {
    const val THREADS = 2
}
