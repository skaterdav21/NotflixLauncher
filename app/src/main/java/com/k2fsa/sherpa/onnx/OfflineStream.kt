// From sherpa-onnx v1.13.8 (https://github.com/k2-fsa/sherpa-onnx, Apache-2.0), sherpa-onnx/kotlin-api.
// Launcher: kept here instead of the sherpa-onnx AAR so its native libraries are not in the APK: they are
// downloaded with the speech model (com.nuvio.tv.launcher.SherpaRuntime). Only the native-library loading
// line differs from upstream; names and fields must stay as they are, the native code looks them up.
package com.k2fsa.sherpa.onnx

class OfflineStream(var ptr: Long) {
    init {
        require(ptr != 0L) { "Failed to create native OfflineStream" }
    }

    fun acceptWaveform(samples: FloatArray, sampleRate: Int) =
        acceptWaveform(ptr, samples, sampleRate)

    fun setOption(key: String, value: String) = setOption(ptr, key, value)

    fun getOption(key: String): String = getOption(ptr, key)

    protected fun finalize() {
        if (ptr != 0L) {
            delete(ptr)
            ptr = 0
        }
    }

    fun release() = finalize()

    fun use(block: (OfflineStream) -> Unit) {
        try {
            block(this)
        } finally {
            release()
        }
    }

    private external fun acceptWaveform(ptr: Long, samples: FloatArray, sampleRate: Int)
    private external fun setOption(ptr: Long, key: String, value: String)
    private external fun getOption(ptr: Long, key: String): String
    private external fun delete(ptr: Long)

    companion object {
        init {
            com.nuvio.tv.launcher.SherpaRuntime.load()
        }
    }
}
