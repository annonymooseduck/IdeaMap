package com.hinz.ideamap.stt

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

class WhisperEngine(assets: AssetManager) : SpeechEngine {
    companion object { const val MODEL_ID = "whisper-base-int8-bb53ee2-sherpa-2.0.0" }
    private val recognizer = OfflineRecognizer(assetManager = assets, config = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
        modelConfig = OfflineModelConfig(
            whisper = OfflineWhisperModelConfig(
                encoder = "whisper-base/base-encoder.int8.onnx",
                decoder = "whisper-base/base-decoder.int8.onnx",
                language = "", task = "transcribe", tailPaddings = 300,
            ),
            tokens = "whisper-base/base-tokens.txt",
            modelType = "whisper", provider = "cpu",
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
        ),
    ))
    override fun transcribe(samples: FloatArray, sampleRate: Int): String {
        val stream = recognizer.createStream()
        try {
            // sherpa resamples the supplied sample rate locally when needed.
            stream.acceptWaveform(samples, sampleRate)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally { stream.release() }
    }
    override fun close() = recognizer.release()
}
