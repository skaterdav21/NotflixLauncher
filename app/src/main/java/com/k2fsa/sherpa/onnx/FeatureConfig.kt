// From sherpa-onnx v1.13.8 (https://github.com/k2-fsa/sherpa-onnx, Apache-2.0), sherpa-onnx/kotlin-api.
// Launcher: kept here instead of the sherpa-onnx AAR so its native libraries are not in the APK: they are
// downloaded with the speech model (com.nuvio.tv.launcher.SherpaRuntime). Only the native-library loading
// line differs from upstream; names and fields must stay as they are, the native code looks them up.
package com.k2fsa.sherpa.onnx

data class FeatureConfig(
    var sampleRate: Int = 16000,
    var featureDim: Int = 80,
    var dither: Float = 0.0f
)

fun getFeatureConfig(sampleRate: Int, featureDim: Int): FeatureConfig {
    return FeatureConfig(sampleRate = sampleRate, featureDim = featureDim)
}
