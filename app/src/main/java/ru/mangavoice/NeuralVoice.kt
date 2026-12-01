package ru.mangavoice

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig

/**
 * Нейросетевой голос Supertonic 3, работает без интернета. Модель лежит в assets/tts
 * (её добавляет сборка). Создание и синтез долгие: вызывать из фонового потока.
 */
class NeuralVoice(assets: AssetManager) {
    private var engine: OfflineTts? = OfflineTts(
        assets,
        OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = "tts/duration_predictor.int8.onnx",
                    textEncoder = "tts/text_encoder.int8.onnx",
                    vectorEstimator = "tts/vector_estimator.int8.onnx",
                    vocoder = "tts/vocoder.int8.onnx",
                    ttsJson = "tts/tts.json",
                    unicodeIndexer = "tts/unicode_indexer.bin",
                    voiceStyle = "tts/voice.bin"
                ),
                numThreads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 4)
            )
        )
    )

    val sampleRate = engine!!.sampleRate()

    /** Голоса 0–4 женские, 5–9 мужские. */
    @Synchronized
    fun synthesize(text: String, sid: Int): FloatArray {
        val spoken = SpeechText.clean(text)
        val current = engine
        if (current == null || spoken.none { it.isLetterOrDigit() }) return FloatArray(0)
        return current.generateWithConfig(
            spoken,
            GenerationConfig(sid = sid, speed = 1.0f, numSteps = 6, extra = mapOf("lang" to "ru"))
        ).samples
    }

    /** Проигрывает звук с заданной скоростью без изменения высоты голоса. */
    fun play(samples: FloatArray, speed: () -> Float, stop: () -> Boolean) {
        if (samples.isEmpty()) return
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .build()
        val minimum = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        val bytes = maxOf(minimum * 8, sampleRate * 4) // не меньше секунды: нужно для x5
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        // тишина в конце гарантирует, что короткая реплика начнётся и доиграет
        val data = samples.copyOf(samples.size + bytes / 4)
        try {
            var applied = 0f
            var written = 0
            var head = 0
            var movedAt = System.currentTimeMillis()
            track.play()
            while (!stop() && track.playbackHeadPosition < samples.size) {
                val wanted = speed()
                if (wanted != applied) {
                    applied = wanted
                    // не все устройства поддерживают большие скорости
                    runCatching { track.playbackParams = PlaybackParams().setSpeed(wanted).setPitch(1f) }
                }
                if (written < data.size) {
                    val count = track.write(
                        data, written, minOf(2048, data.size - written), AudioTrack.WRITE_NON_BLOCKING
                    )
                    if (count < 0) break
                    written += count
                }
                val now = System.currentTimeMillis()
                if (track.playbackHeadPosition != head) {
                    head = track.playbackHeadPosition
                    movedAt = now
                } else if (now - movedAt > 3000) break
                Thread.sleep(5)
            }
        } finally {
            runCatching { track.pause(); track.flush() }
            track.release()
        }
    }

    @Synchronized
    fun release() {
        engine?.release()
        engine = null
    }
}
