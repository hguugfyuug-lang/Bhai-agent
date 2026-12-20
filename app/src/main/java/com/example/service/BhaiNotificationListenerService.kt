package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.data.ai.AiConfigDataStore
import com.example.data.ai.FirebaseSafetyHelper
import com.example.data.ai.UniversalAiClient
import com.example.data.ai.UniversalAiNormalizer
import com.example.data.ai.configureAppCheck
import com.example.data.local.AppDatabase
import com.example.data.local.ContactToneMemoryStore
import com.example.data.local.V4Settings
import com.example.data.local.V4SettingsStore
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "BhaiAutoReply"
private const val REPLY_COOLDOWN_MS = 18_000L
private const val AI_REPLY_TIMEOUT_MS = 12_000L

/**
 * BHAI AGENT v4.0 Background Inbox Auto-Reply Service.
 * Listens for incoming Messenger, Facebook, WhatsApp, Instagram, and SMS notifications
 * that carry a direct RemoteInput reply action, generates a human-like reply in the user's
 * personal tone using Gemini Helium (Minimal thinking) or configured Universal AI provider,
 * and replies silently in the background without opening the app.
 */
class BhaiNotificationListenerService : NotificationListenerService() {

    private var scope: CoroutineScope? = null
    private val lastRepliedSignature = ConcurrentHashMap<String, Long>()
    private val recentSelfTexts = ConcurrentHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        V4SettingsStore.hydrate(applicationContext)
        configureAppCheck(applicationContext, null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        Log.d(TAG, "BHAI v4.0 Notification Listener connected")
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        _isConnected.value = false
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val settings = V4SettingsStore.snapshot(applicationContext)
        if (!settings.autoReplyEnabled) return

        val appLabel = allowedAppLabel(pkg, settings) ?: return
        val notification = sbn.notification ?: return

        // Skip ongoing/summary notifications
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val replyAction = findReplyAction(notification) ?: return
        val (sender, incomingText) = extractSenderAndText(notification) ?: return
        val cleanText = incomingText.trim()
        if (cleanText.isEmpty() || cleanText.length > 800) return

        // Prevent replying to our own echoed message
        val selfTs = recentSelfTexts[cleanText.lowercase()]
        if (selfTs != null && System.currentTimeMillis() - selfTs < 60_000L) return

        // Cooldown dedupe per sender + message signature
        val now = System.currentTimeMillis()
        val dedupeKey = "$pkg|$sender|${cleanText.take(64)}"
        val lastAt = lastRepliedSignature[dedupeKey] ?: 0L
        if (now - lastAt < REPLY_COOLDOWN_MS) return

        val senderKey = "$pkg|$sender"
        val lastSenderAt = lastRepliedSignature[senderKey] ?: 0L
        if (now - lastSenderAt < 7_000L) return

        lastRepliedSignature[dedupeKey] = now
        lastRepliedSignature[senderKey] = now

        val activeScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope = it }
        activeScope.launch {
            try {
                val replyText = generatePersonaReply(
                    appLabel = appLabel,
                    sender = sender,
                    incomingMessage = cleanText,
                    persona = settings.autoReplyPersona,
                ).trim()

                if (replyText.isEmpty()) return@launch

                val sent = sendDirectRemoteReply(replyAction, replyText)
                if (sent) {
                    recentSelfTexts[replyText.lowercase()] = System.currentTimeMillis()
                    ContactToneMemoryStore.recordExchange(
                        context = applicationContext,
                        appLabel = appLabel,
                        sender = sender,
                        incoming = cleanText,
                        replySent = replyText,
                    )
                    V4SettingsStore.recordAutoReply(
                        context = applicationContext,
                        appLabel = appLabel,
                        packageName = pkg,
                        sender = sender,
                        incomingMessage = cleanText,
                        replySent = replyText,
                    )
                    Log.d(TAG, "Auto-replied on $appLabel to $sender")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auto-reply failed for $appLabel/$sender", e)
            }
        }
    }

    private fun allowedAppLabel(pkg: String, s: V4Settings): String? {
        return when {
            s.autoReplyFacebook && (
                pkg == "com.facebook.orca" ||
                    pkg == "com.facebook.mlite"
                ) -> "Messenger"
            s.autoReplyFacebook && (
                pkg == "com.facebook.katana" ||
                    pkg == "com.facebook.lite"
                ) -> "Facebook"
            s.autoReplyWhatsApp && (
                pkg == "com.whatsapp" ||
                    pkg == "com.whatsapp.w4b"
                ) -> "WhatsApp"
            s.autoReplyInstagram && (
                pkg == "com.instagram.android" ||
                    pkg == "com.instagram.lite"
                ) -> "Instagram"
            s.autoReplySms && (
                pkg == "com.google.android.apps.messaging" ||
                    pkg == "com.samsung.android.messaging" ||
                    pkg.contains("mms") ||
                    pkg.contains("messaging")
                ) -> "SMS"
            else -> null
        }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions ?: return null
        return actions.firstOrNull { action ->
            val inputs = action.remoteInputs
            !inputs.isNullOrEmpty() && action.actionIntent != null
        }
    }

    private fun extractSenderAndText(notification: Notification): Pair<String, String>? {
        val extras = notification.extras ?: return null
        val messagingStyle = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        val latestMsg = messagingStyle?.messages?.lastOrNull()
        val sender = latestMsg?.person?.name?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val text = latestMsg?.text?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        // Skip generic notification placeholders
        val lower = text.lowercase()
        if (lower.endsWith("new messages") && lower.firstOrNull()?.isDigit() == true) return null
        if (lower == "checking for new messages" || lower == "typing…" || lower == "typing...") return null
        if (lower.startsWith("you:") || lower.startsWith("you replied")) return null

        return sender to text
    }

    private suspend fun generatePersonaReply(
        appLabel: String,
        sender: String,
        incomingMessage: String,
        persona: String,
    ): String {
        val memoryHints = runCatching {
            AppDatabase.getInstance(applicationContext).memoryDao()
                .observeAll()
                .first()
                .filter { it.isEnabled }
                .take(6)
                .joinToString("; ") { "${it.title}: ${it.content}" }
        }.getOrDefault("")

        val friendToneContext = ContactToneMemoryStore.buildPromptContext(
            context = applicationContext,
            appLabel = appLabel,
            sender = sender,
        )

        val systemPrompt = buildString {
            appendLine("You are replying to a private $appLabel inbox message AS THE USER THEMSELVES.")
            appendLine("Persona / speaking style: $persona")
            if (friendToneContext.isNotBlank()) {
                appendLine(friendToneContext)
            }
            if (memoryHints.isNotBlank()) {
                appendLine("Personal facts/context: $memoryHints")
            }
            appendLine("Rules:")
            appendLine("- Match the sender's language and personal vibe naturally (Bangla, Banglish, or English).")
            appendLine("- Keep it very short (1 sentence, natural human chat reply, no quotes, no prefixes, no signatures).")
            appendLine("- Never reveal you are an AI or bot. Never share passwords, OTPs, bank info, or private addresses.")
            appendLine("- If the sender asks for something urgent/money/OTP, politely say you're a bit busy right now and will call/check shortly.")
        }

        val userPrompt = "Sender: $sender\nMessage: $incomingMessage\nWrite the exact reply:"

        val cfg = AiConfigDataStore.getInstance(applicationContext).getConfig()
        val cleanKey = UniversalAiNormalizer.sanitizeApiKey(cfg.apiKey)

        if (!FirebaseSafetyHelper.isOnline(applicationContext)) return ""

        if (cleanKey.isNotBlank()) {
            val res = UniversalAiClient.generateWithFailover(
                context = applicationContext,
                config = cfg,
                systemInstruction = systemPrompt,
                userPrompt = userPrompt,
                jsonMode = false,
                maxTokens = 120,
            )
            return res.text.replace("\"", "").trim().take(240)
        }

        if (!FirebaseSafetyHelper.isFirebaseAvailable(applicationContext)) return ""

        val primary = Firebase.ai.generativeModel(
            modelName = "gemini-helium",
            systemInstruction = com.google.firebase.ai.type.content { text(systemPrompt) },
            generationConfig = generationConfig {
                maxOutputTokens = 120
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
        )
        return try {
            withTimeout(AI_REPLY_TIMEOUT_MS) {
                primary.generateContent(userPrompt).text.orEmpty()
            }.replace("\"", "").trim().take(240)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val fallback = Firebase.ai.generativeModel(
                modelName = "gemini-3.5-flash-lite",
                systemInstruction = com.google.firebase.ai.type.content { text(systemPrompt) },
                generationConfig = generationConfig {
                    maxOutputTokens = 120
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                },
            )
            withTimeout(AI_REPLY_TIMEOUT_MS) {
                fallback.generateContent(userPrompt).text.orEmpty()
            }.replace("\"", "").trim().take(240)
        }
    }

    private fun sendDirectRemoteReply(action: Notification.Action, replyText: String): Boolean {
        val remoteInputs = action.remoteInputs ?: return false
        val pendingIntent: PendingIntent = action.actionIntent ?: return false
        val fillIn = Intent()
        val results = Bundle()
        for (ri in remoteInputs) {
            results.putCharSequence(ri.resultKey, replyText)
        }
        RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
        return try {
            pendingIntent.send(applicationContext, 0, fillIn)
            true
        } catch (e: Exception) {
            Log.w(TAG, "RemoteInput send failed", e)
            false
        }
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isNotificationAccessEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                .orEmpty()
            val component = ComponentName(context, BhaiNotificationListenerService::class.java).flattenToString()
            return flat.contains(component) || flat.contains("${context.packageName}/")
        }
    }
}
