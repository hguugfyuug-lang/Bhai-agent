package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.ai.ElevenLabsTtsClient
import com.example.data.local.V4SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

private const val TAG = "SkydiveLiveAudio"
private const val SAMPLE_RATE = 16_000
private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

// Adaptive VAD timing parameters
private const val SPEECH_START_HOLD_MS = 140L
private const val SPEECH_END_SILENCE_MS = 1_150L
private const val MAX_UTTERANCE_MS = 18_000L
private const val MIN_UTTERANCE_BYTES = (SAMPLE_RATE * 2 * 350) / 1000 // ~350ms min speech
private const val PRE_ROLL_BYTES = (SAMPLE_RATE * 2 * 400) / 1000 // ~400ms pre-roll

enum class VoiceEngineState {
    IDLE,
    LISTENING,      // Continuous silent listening — AudioRecord stays open with zero restarts/beeps
    USER_SPEAKING,  // Active human utterance detected by VAD
    THINKING,       // Raw audio sent to Gemini multimodal engine
    SPEAKING,       // Agent TTS speaking aloud (mic remains open for barge-in)
    UNAVAILABLE,
}

enum class VoiceLang(val code: String, val shortLabel: String, val fullLabel: String) {
    AUTO("", "AUTO", "Auto"),
    ENGLISH("en-US", "EN", "English"),
    BANGLA("bn-BD", "বাং", "বাংলা"),
    INDIA_BN("bn-IN", "IN-BN", "বাংলা (IN)"),
}

/**
 * True Skydive-style continuous live audio engine.
 * - Opens ONE persistent AudioRecord stream (ZERO SpeechRecognizer, ZERO ON/OFF restart loops, ZERO system beeps!).
 * - Runs adaptive RMS Voice Activity Detection (VAD) with a 400ms pre-roll ring buffer.
 * - Slices finished utterances directly into WAV bytes for native Gemini multimodal audio understanding.
 * - Keeps mic alive during TTS playback with AcousticEchoCanceler for true hands-free barge-in.
 */
class SkydiveVoiceController(
    private val context: Context,
    private val onUtteranceReady: (wavBytes: ByteArray) -> Unit,
    private val onErrorMessage: (String) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var captureJob: Job? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isDestroyed = false

    @Volatile
    private var isProcessingTurn = false

    @Volatile
    private var isSpeakingFlag = false

    @Volatile
    private var isManualMute = false

    private val _state = MutableStateFlow(VoiceEngineState.IDLE)
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _handsFreeEnabled = MutableStateFlow(true)
    val handsFreeEnabled: StateFlow<Boolean> = _handsFreeEnabled.asStateFlow()

    private val _selectedLang = MutableStateFlow(VoiceLang.AUTO)
    val selectedLang: StateFlow<VoiceLang> = _selectedLang.asStateFlow()

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

    private val _speechDurationSec = MutableStateFlow(0f)
    val speechDurationSec: StateFlow<Float> = _speechDurationSec.asStateFlow()

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                applyTtsLocale(_selectedLang.value)
                tts?.setSpeechRate(1.06f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeakingFlag = true
                        mainHandler.post {
                            if (!isDestroyed) {
                                _state.value = VoiceEngineState.SPEAKING
                                _rmsLevel.value = 0.45f
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        isSpeakingFlag = false
                        mainHandler.post {
                            if (isDestroyed) return@post
                            _rmsLevel.value = 0f
                            if (_sessionActive.value && _handsFreeEnabled.value && !isProcessingTurn) {
                                _state.value = VoiceEngineState.LISTENING
                            } else if (!_sessionActive.value) {
                                _state.value = VoiceEngineState.IDLE
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeakingFlag = false
                        mainHandler.post {
                            if (!isDestroyed) {
                                _rmsLevel.value = 0f
                                _state.value = if (_sessionActive.value) VoiceEngineState.LISTENING
                                else VoiceEngineState.IDLE
                            }
                        }
                    }
                })
                ttsReady = true
            }
        }
    }

    private fun applyTtsLocale(lang: VoiceLang) {
        val targetLocale = when (lang) {
            VoiceLang.BANGLA -> Locale.forLanguageTag("bn-BD")
            VoiceLang.INDIA_BN -> Locale.forLanguageTag("bn-IN")
            VoiceLang.ENGLISH -> Locale.US
            VoiceLang.AUTO -> Locale.getDefault()
        }
        val res = tts?.setLanguage(targetLocale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.language = Locale.getDefault()
        }
    }

    fun setHandsFree(enabled: Boolean) {
        _handsFreeEnabled.value = enabled
    }

    fun cycleLanguage() {
        val all = VoiceLang.entries
        val next = all[(all.indexOf(_selectedLang.value) + 1) % all.size]
        _selectedLang.value = next
        if (ttsReady) {
            applyTtsLocale(next)
        }
    }

    fun setThinking(thinking: Boolean, label: String = "") {
        isProcessingTurn = thinking
        mainHandler.post {
            if (isDestroyed) return@post
            if (thinking) {
                _partialTranscript.value = label
                _state.value = VoiceEngineState.THINKING
            } else if (!isSpeakingFlag) {
                _partialTranscript.value = ""
                _state.value = if (_sessionActive.value) {
                    if (_handsFreeEnabled.value) VoiceEngineState.LISTENING
                    else VoiceEngineState.IDLE
                } else {
                    VoiceEngineState.IDLE
                }
            }
        }
    }

    fun setHeardCaption(text: String) {
        mainHandler.post {
            if (!isDestroyed) {
                _partialTranscript.value = text
            }
        }
    }

    /**
     * Opens ONE continuous microphone session. No SpeechRecognizer popups, no restart beeps.
     */
    @SuppressLint("MissingPermission")
    fun startLiveListening() {
        if (isDestroyed) return
        // If agent was speaking, interrupt immediately (barge-in!)
        if (isSpeakingFlag) {
            tts?.stop()
            isSpeakingFlag = false
        }
        isProcessingTurn = false
        isManualMute = false

        if (_sessionActive.value && captureJob?.isActive == true) {
            _state.value = VoiceEngineState.LISTENING
            _partialTranscript.value = ""
            return
        }

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            _state.value = VoiceEngineState.UNAVAILABLE
            onErrorMessage("Audio recording is not supported on this device.")
            return
        }

        val bufferSize = max(minBuf * 2, SAMPLE_RATE) // ~0.5s buffer for rock-solid capture
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize,
            )
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord creation failed", e)
            onErrorMessage("Could not open microphone: ${e.localizedMessage ?: "unknown error"}")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onErrorMessage("Microphone failed to initialize.")
            return
        }

        // Hardware echo cancellation & noise suppression for clean barge-in
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Optional audio FX unavailable", e)
        }

        audioRecord = record
        _sessionActive.value = true
        _partialTranscript.value = ""
        _state.value = VoiceEngineState.LISTENING

        captureJob?.cancel()
        captureJob = scope.launch {
            runContinuousVadLoop(record)
        }
    }

    private fun runContinuousVadLoop(record: AudioRecord) {
        val chunkSamples = 512 // ~32ms frames at 16kHz
        val pcmBuffer = ShortArray(chunkSamples)
        val byteChunk = ByteArray(chunkSamples * 2)

        // Pre-roll circular buffer to preserve the opening syllable of speech
        val preRoll = ArrayDeque<ByteArray>()
        var preRollBytes = 0

        val utteranceOut = ByteArrayOutputStream(SAMPLE_RATE * 4)
        var inSpeech = false
        var speechStartAccumMs = 0L
        var silenceAccumMs = 0L
        var utteranceStartMs = 0L

        var noiseFloorRms = 240.0
        var lastBargeInMs = 0L

        try {
            record.startRecording()
        } catch (e: Exception) {
            Log.e(TAG, "startRecording failed", e)
            mainHandler.post {
                _sessionActive.value = false
                _state.value = VoiceEngineState.IDLE
                onErrorMessage("Could not start microphone stream.")
            }
            return
        }

        val frameDurationMs = (chunkSamples * 1000L) / SAMPLE_RATE

        while (scope.isActive && !isDestroyed && _sessionActive.value) {
            val read = record.read(pcmBuffer, 0, chunkSamples)
            if (read <= 0) continue

            // Compute RMS energy of this 32ms frame
            var sumSq = 0.0
            for (i in 0 until read) {
                val s = pcmBuffer[i].toDouble()
                sumSq += s * s
            }
            val rms = sqrt(sumSq / read)

            // Smooth normalized meter for Orb & Waveform (0..1)
            val norm = ((rms - 120.0) / 3600.0).toFloat().coerceIn(0f, 1f)
            if (!isSpeakingFlag && !isProcessingTurn) {
                _rmsLevel.value = _rmsLevel.value * 0.55f + norm * 0.45f
            }

            if (isManualMute) continue

            // Adapt background noise floor slowly only when silent and agent is not speaking
            if (!inSpeech && !isSpeakingFlag && !isProcessingTurn) {
                val clampedSample = rms.coerceIn(120.0, 1200.0)
                noiseFloorRms = noiseFloorRms * 0.96 + clampedSample * 0.04
            }

            // Use higher threshold during TTS playback so speaker echo doesn't falsely trigger barge-in
            val baseThreshold = max(650.0, noiseFloorRms * 2.9)
            val bargeInThreshold = max(2100.0, noiseFloorRms * 6.5)
            val activeThreshold = if (isSpeakingFlag) bargeInThreshold else baseThreshold

            val now = System.currentTimeMillis()
            val isLoud = rms > activeThreshold

            // Skip capturing while processing current turn (wait cleanly without stopping AudioRecord!)
            if (isProcessingTurn && !isSpeakingFlag) {
                continue
            }

            // Convert shorts to little-endian PCM16 bytes
            val bb = ByteBuffer.wrap(byteChunk).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until read) {
                bb.putShort(pcmBuffer[i])
            }
            val frameCopy = byteChunk.copyOf(read * 2)

            if (!inSpeech) {
                // Keep rolling 400ms pre-roll
                preRoll.addLast(frameCopy)
                preRollBytes += frameCopy.size
                while (preRollBytes > PRE_ROLL_BYTES && preRoll.isNotEmpty()) {
                    preRollBytes -= preRoll.removeFirst().size
                }

                if (isLoud) {
                    speechStartAccumMs += frameDurationMs
                    if (speechStartAccumMs >= SPEECH_START_HOLD_MS) {
                        // True speech detected!
                        if (isSpeakingFlag && now - lastBargeInMs > 800L) {
                            // Real acoustic barge-in: cut off TTS right away!
                            lastBargeInMs = now
                            isSpeakingFlag = false
                            mainHandler.post { tts?.stop() }
                        }
                        inSpeech = true
                        silenceAccumMs = 0L
                        utteranceStartMs = now
                        utteranceOut.reset()
                        for (old in preRoll) {
                            utteranceOut.write(old)
                        }
                        preRoll.clear()
                        preRollBytes = 0
                        mainHandler.post {
                            if (!isDestroyed) {
                                _state.value = VoiceEngineState.USER_SPEAKING
                                _speechDurationSec.value = 0f
                            }
                        }
                    }
                } else {
                    speechStartAccumMs = 0L
                }
            } else {
                // Currently recording an utterance
                utteranceOut.write(frameCopy)
                val durSec = (now - utteranceStartMs) / 1000f
                _speechDurationSec.value = durSec

                if (isLoud) {
                    silenceAccumMs = 0L
                } else {
                    silenceAccumMs += frameDurationMs
                }

                val reachedSilence = silenceAccumMs >= SPEECH_END_SILENCE_MS
                val reachedMaxLen = (now - utteranceStartMs) >= MAX_UTTERANCE_MS

                if (reachedSilence || reachedMaxLen) {
                    inSpeech = false
                    speechStartAccumMs = 0L
                    silenceAccumMs = 0L
                    _speechDurationSec.value = 0f

                    val pcmBytes = utteranceOut.toByteArray()
                    utteranceOut.reset()

                    if (pcmBytes.size >= MIN_UTTERANCE_BYTES) {
                        val wav = wrapPcmAsWav(pcmBytes, SAMPLE_RATE, 1, 16)
                        isProcessingTurn = true
                        mainHandler.post {
                            if (!isDestroyed) {
                                _state.value = VoiceEngineState.THINKING
                                _rmsLevel.value = 0.25f
                                onUtteranceReady(wav)
                            }
                        }
                    } else {
                        mainHandler.post {
                            if (!isDestroyed && _sessionActive.value && !isSpeakingFlag) {
                                _state.value = VoiceEngineState.LISTENING
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Ends the live audio session and releases AudioRecord cleanly.
     */
    fun stopSession() {
        _sessionActive.value = false
        isProcessingTurn = false
        isSpeakingFlag = false
        captureJob?.cancel()
        captureJob = null
        releaseAudioRecord()
        mainHandler.post {
            tts?.stop()
            _partialTranscript.value = ""
            _rmsLevel.value = 0f
            _speechDurationSec.value = 0f
            if (_state.value != VoiceEngineState.UNAVAILABLE) {
                _state.value = VoiceEngineState.IDLE
            }
        }
    }

    fun stopSpeakingOnly() {
        isSpeakingFlag = false
        ElevenLabsTtsClient.stopPlayback()
        mainHandler.post {
            tts?.stop()
            _rmsLevel.value = 0f
            if (_sessionActive.value && !isProcessingTurn) {
                _state.value = VoiceEngineState.LISTENING
            } else if (!isProcessingTurn) {
                _state.value = VoiceEngineState.IDLE
            }
        }
    }

    fun speak(rawText: String) {
        val clean = rawText
            .replace(Regex("```[\\s\\S]*?```"), " Code snippet shown on screen. ")
            .replace(Regex("[*_#`]"), "")
            .trim()
            .take(1500)
        if (clean.isEmpty() || isDestroyed) return

        val v4 = V4SettingsStore.snapshot(context)
        if (v4.elevenLabsEnabled && v4.elevenLabsApiKey.isNotBlank()) {
            scope.launch {
                val played = ElevenLabsTtsClient.synthesizeAndPlay(
                    context = context,
                    apiKey = v4.elevenLabsApiKey,
                    voiceId = v4.elevenLabsVoiceId,
                    modelId = v4.elevenLabsModelId,
                    text = clean,
                    onStarted = {
                        isSpeakingFlag = true
                        mainHandler.post {
                            if (!isDestroyed) {
                                _state.value = VoiceEngineState.SPEAKING
                                _rmsLevel.value = 0.58f
                            }
                        }
                    },
                    onFinished = {
                        isSpeakingFlag = false
                        mainHandler.post {
                            if (!isDestroyed) {
                                _rmsLevel.value = 0f
                                _state.value = if (_sessionActive.value && _handsFreeEnabled.value && !isProcessingTurn) {
                                    VoiceEngineState.LISTENING
                                } else {
                                    VoiceEngineState.IDLE
                                }
                            }
                        }
                    },
                )
                if (!played && !isDestroyed) {
                    speakWithDeviceTts(clean)
                }
            }
            return
        }

        speakWithDeviceTts(clean)
    }

    private fun speakWithDeviceTts(clean: String) {
        mainHandler.post {
            if (isDestroyed) return@post
            if (!ttsReady) {
                onErrorMessage("Voice output is still initializing.")
                return@post
            }
            isSpeakingFlag = true
            _state.value = VoiceEngineState.SPEAKING
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "skydive_utterance")
        }
    }

    private fun releaseAudioRecord() {
        try {
            echoCanceler?.release()
        } catch (_: Exception) {
        }
        echoCanceler = null
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        noiseSuppressor = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    fun destroy() {
        isDestroyed = true
        _sessionActive.value = false
        ElevenLabsTtsClient.stopPlayback()
        captureJob?.cancel()
        captureJob = null
        releaseAudioRecord()
        scope.cancel()
        mainHandler.post {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
        }
    }

    companion object {
        private fun wrapPcmAsWav(
            pcmData: ByteArray,
            sampleRate: Int,
            channels: Int,
            bitsPerSample: Int,
        ): ByteArray {
            val byteRate = sampleRate * channels * bitsPerSample / 8
            val blockAlign = channels * bitsPerSample / 8
            val dataSize = pcmData.size
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(36 + dataSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1.toShort()) // PCM format
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort(blockAlign.toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataSize)
            }
            return ByteArray(44 + dataSize).also { out ->
                System.arraycopy(header.array(), 0, out, 0, 44)
                System.arraycopy(pcmData, 0, out, 44, dataSize)
            }
        }
    }
}
