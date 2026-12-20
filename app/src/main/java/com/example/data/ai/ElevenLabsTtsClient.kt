package com.example.data.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

private const val TAG = "ElevenLabsTts"
private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

/**
 * Ultra-fast ElevenLabs neural TTS client with zero-hardcoded keys,
 * short OkHttp timeouts, MediaPlayer playback, and instant stop/barge-in support.
 */
object ElevenLabsTtsClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Volatile
    private var activePlayer: MediaPlayer? = null

    fun stopPlayback() {
        try {
            activePlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Exception) {
        } finally {
            activePlayer = null
        }
    }

    /**
     * Synthesizes speech using ElevenLabs API and plays it immediately.
     * Returns true if playback started cleanly, false so caller can seamlessly fall back to Android TTS.
     */
    suspend fun synthesizeAndPlay(
        context: Context,
        apiKey: String,
        voiceId: String,
        modelId: String,
        text: String,
        onStarted: () -> Unit = {},
        onFinished: () -> Unit = {},
    ): Boolean {
        val cleanKey = apiKey.trim()
        val cleanText = text.trim().take(1200)
        if (cleanKey.isEmpty() || cleanText.isEmpty()) return false
        if (!FirebaseSafetyHelper.isOnline(context)) return false

        val safeVoiceId = voiceId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "")
            .ifBlank { "JBFqnCBsd6RMkjVDRZzb" }
        val safeModelId = modelId.trim().ifBlank { "eleven_flash_v2_5" }

        val mp3File = try {
            withContext(Dispatchers.IO) {
                val url = "https://api.elevenlabs.io/v1/text-to-speech/$safeVoiceId?optimize_streaming_latency=4&output_format=mp3_22050_32"
                val payload = JSONObject().apply {
                    put("text", cleanText)
                    put("model_id", safeModelId)
                    put(
                        "voice_settings",
                        JSONObject().apply {
                            put("stability", 0.45)
                            put("similarity_boost", 0.78)
                            put("style", 0.15)
                            put("use_speaker_boost", true)
                        },
                    )
                }
                val req = Request.Builder()
                    .url(url)
                    .addHeader("xi-api-key", cleanKey)
                    .addHeader("Accept", "audio/mpeg")
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty().take(180)
                        Log.w(TAG, "ElevenLabs HTTP ${resp.code}: $errBody")
                        return@withContext null
                    }
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    if (bytes.size < 256) return@withContext null
                    val out = File(context.cacheDir, "bhai_el_${System.currentTimeMillis()}.mp3")
                    out.writeBytes(bytes)
                    out
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ElevenLabs synthesis failed; falling back to device TTS", e)
            return false
        } ?: return false

        return withContext(Dispatchers.Main) {
            stopPlayback()
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .build(),
                    )
                    setDataSource(mp3File.absolutePath)
                    setOnPreparedListener { mp ->
                        onStarted()
                        mp.start()
                    }
                    setOnCompletionListener { mp ->
                        try {
                            mp.release()
                        } catch (_: Exception) {
                        }
                        if (activePlayer === mp) activePlayer = null
                        mp3File.delete()
                        onFinished()
                    }
                    setOnErrorListener { mp, _, _ ->
                        try {
                            mp.release()
                        } catch (_: Exception) {
                        }
                        if (activePlayer === mp) activePlayer = null
                        mp3File.delete()
                        onFinished()
                        true
                    }
                    prepareAsync()
                }
                activePlayer = player
                true
            } catch (e: Exception) {
                Log.w(TAG, "ElevenLabs playback failed", e)
                mp3File.delete()
                false
            }
        }
    }

    /**
     * Quick connection check that lists or speaks a test phrase via ElevenLabs.
     */
    suspend fun testVoiceConnection(
        context: Context,
        apiKey: String,
        voiceId: String,
        modelId: String,
    ): Pair<Boolean, String> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return false to "Age ElevenLabs API Key boshao."
        if (!FirebaseSafetyHelper.isOnline(context)) return false to "Internet connection nei."
        val ok = synthesizeAndPlay(
            context = context,
            apiKey = cleanKey,
            voiceId = voiceId,
            modelId = modelId,
            text = "Assalamu alaikum! BHAI AGENT version 4 ElevenLabs voice ready.",
        )
        return if (ok) {
            true to "ElevenLabs voice connected & playing!"
        } else {
            false to "ElevenLabs key/voice ID check koro (device TTS fallback ready)."
        }
    }
}
