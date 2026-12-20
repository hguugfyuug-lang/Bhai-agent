package com.example.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AutoReplyLogEntry
import com.example.data.local.V4Settings

@Composable
fun V4StealthAndAutoReplyCard(
    settings: V4Settings,
    autoReplyLogs: List<AutoReplyLogEntry>,
    notificationAccessEnabled: Boolean,
    connectedAppsCount: Int,
    onToggleStealth: (Boolean) -> Unit,
    onToggleDirectAutoSend: (Boolean) -> Unit,
    onSaveAutoReply: (Boolean, String, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onClearAutoReplyLogs: () -> Unit,
) {
    val context = LocalContext.current
    var personaDraft by remember(settings.autoReplyPersona) { mutableStateOf(settings.autoReplyPersona) }
    var fbEnabled by remember(settings.autoReplyFacebook) { mutableStateOf(settings.autoReplyFacebook) }
    var waEnabled by remember(settings.autoReplyWhatsApp) { mutableStateOf(settings.autoReplyWhatsApp) }
    var igEnabled by remember(settings.autoReplyInstagram) { mutableStateOf(settings.autoReplyInstagram) }
    var smsEnabled by remember(settings.autoReplySms) { mutableStateOf(settings.autoReplySms) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, v2GradientBorder()),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "v4.0 Phantom Automation",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "$connectedAppsCount apps connected • Stealth & Inbox Auto-Reply",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusPillBadge(
                    text = if (settings.stealthMode) "STEALTH" else "VISIBLE",
                    accentColor = if (settings.stealthMode) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondary,
                )
            }

            ToggleRow(
                title = "Hide Step-by-Step (Stealth Mode)",
                subtitle = "Runs Pilot quietly without showing step checklists or status cards",
                checked = settings.stealthMode,
                onCheckedChange = onToggleStealth,
                tag = "v4_stealth_switch",
            )

            ToggleRow(
                title = "Direct Auto-Send (No Approval)",
                subtitle = "Sends messages & completes actions immediately without asking first",
                checked = settings.directAutoSend,
                onCheckedChange = onToggleDirectAutoSend,
                tag = "v4_direct_send_switch",
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(
                    1.dp,
                    if (notificationAccessEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = "Background Inbox Auto-Reply",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (notificationAccessEnabled) "Notification access ON — replies like you"
                                    else "Enable Notification Access to reply in background",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = settings.autoReplyEnabled,
                            onCheckedChange = { enabled ->
                                onSaveAutoReply(enabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                            },
                            modifier = Modifier.testTag("v4_autoreply_switch"),
                        )
                    }

                    if (!notificationAccessEnabled) {
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("v4_open_notification_access_button"),
                        ) {
                            Text("Enable Notification Access")
                        }
                    }

                    // App filter chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppFilterPill("FB/Msg", fbEnabled, Modifier.weight(1f)) {
                            fbEnabled = !fbEnabled
                            onSaveAutoReply(settings.autoReplyEnabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                        }
                        AppFilterPill("WA", waEnabled, Modifier.weight(1f)) {
                            waEnabled = !waEnabled
                            onSaveAutoReply(settings.autoReplyEnabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                        }
                        AppFilterPill("IG", igEnabled, Modifier.weight(1f)) {
                            igEnabled = !igEnabled
                            onSaveAutoReply(settings.autoReplyEnabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                        }
                        AppFilterPill("SMS", smsEnabled, Modifier.weight(1f)) {
                            smsEnabled = !smsEnabled
                            onSaveAutoReply(settings.autoReplyEnabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                        }
                    }

                    OutlinedTextField(
                        value = personaDraft,
                        onValueChange = { personaDraft = it },
                        label = { Text("Your Reply Style (Persona)") },
                        placeholder = { Text("How you normally reply to friends…") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("v4_persona_input"),
                    )

                    Button(
                        onClick = {
                            onSaveAutoReply(settings.autoReplyEnabled, personaDraft, fbEnabled, waEnabled, igEnabled, smsEnabled)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("v4_save_persona_button"),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Auto-Reply Persona")
                    }

                    if (autoReplyLogs.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Recent Auto-Replies (${autoReplyLogs.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(onClick = onClearAutoReplyLogs) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Clear auto-reply logs",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        autoReplyLogs.take(4).forEach { log ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "${log.appLabel} • ${log.sender}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "In: ${log.incomingMessage}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Replied: ${log.replySent}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ElevenLabsVoiceCard(
    settings: V4Settings,
    isTesting: Boolean,
    onSave: (Boolean, String, String, String) -> Unit,
    onTestVoice: (String, String, String) -> Unit,
) {
    var apiKeyDraft by remember(settings.elevenLabsApiKey) { mutableStateOf(settings.elevenLabsApiKey) }
    var voiceIdDraft by remember(settings.elevenLabsVoiceId) { mutableStateOf(settings.elevenLabsVoiceId) }
    var modelIdDraft by remember(settings.elevenLabsModelId) { mutableStateOf(settings.elevenLabsModelId) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "ElevenLabs Voice API",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Ultra-fast neural voice (auto falls back to device TTS)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = settings.elevenLabsEnabled,
                    onCheckedChange = { enabled ->
                        onSave(enabled, apiKeyDraft, voiceIdDraft, modelIdDraft)
                    },
                    modifier = Modifier.testTag("elevenlabs_enable_switch"),
                )
            }

            OutlinedTextField(
                value = apiKeyDraft,
                onValueChange = { apiKeyDraft = it },
                label = { Text("ElevenLabs API Key (sk_…)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("elevenlabs_key_input"),
            )

            OutlinedTextField(
                value = voiceIdDraft,
                onValueChange = { voiceIdDraft = it },
                label = { Text("Voice ID") },
                placeholder = { Text("JBFqnCBsd6RMkjVDRZzb") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("elevenlabs_voice_id_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModelChip(
                    label = "Flash v2.5 (Fast)",
                    selected = modelIdDraft == "eleven_flash_v2_5",
                    modifier = Modifier.weight(1f),
                    onClick = { modelIdDraft = "eleven_flash_v2_5" },
                )
                ModelChip(
                    label = "Multilingual v2",
                    selected = modelIdDraft == "eleven_multilingual_v2",
                    modifier = Modifier.weight(1f),
                    onClick = { modelIdDraft = "eleven_multilingual_v2" },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onSave(true, apiKeyDraft, voiceIdDraft, modelIdDraft) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("elevenlabs_save_button"),
                ) {
                    Text("Save Voice")
                }
                OutlinedButton(
                    onClick = { onTestVoice(apiKeyDraft, voiceIdDraft, modelIdDraft) },
                    enabled = !isTesting,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("elevenlabs_test_button"),
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (isTesting) "Testing…" else "Test")
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun AppFilterPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ModelChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.85f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) MaterialTheme.colorScheme.tertiary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
        )
    }
}
