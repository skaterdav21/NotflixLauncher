// From sherpa-onnx v1.13.8 (https://github.com/k2-fsa/sherpa-onnx, Apache-2.0), sherpa-onnx/kotlin-api.
// Launcher: kept here instead of the sherpa-onnx AAR so its native libraries are not in the APK: they are
// downloaded with the speech model (com.nuvio.tv.launcher.SherpaRuntime). Only the native-library loading
// line differs from upstream; names and fields must stay as they are, the native code looks them up.
package com.k2fsa.sherpa.onnx

data class HomophoneReplacerConfig(
    var dictDir: String = "", // unused
    var lexicon: String = "",
    var ruleFsts: String = "",
)
