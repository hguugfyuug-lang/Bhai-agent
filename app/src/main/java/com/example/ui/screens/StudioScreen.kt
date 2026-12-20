package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ai.AiProvider
import com.example.data.ai.ConnectionProbeResult
import com.example.data.ai.UniversalAiConfig
import com.example.data.local.AgentModelTier
import com.example.data.local.AutoReplyLogEntry
import com.example.data.local.CursorSpeed
import com.example.data.local.V4Settings
import com.example.ui.components.AuroraBackdrop
import com.example.ui.components.ElevenLabsVoiceCard
import com.example.ui.components.SkydiveProControlsCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.UniversalAiSettingsCard
import com.example.ui.components.V4StealthAndAutoReplyCard
import com.example.ui.components.v2GradientBorder
import com.example.ui.theme.MonoFontFamily

private data class BridgePreset(
    val title: String,
    val description: String,
    val command: String,
)

private val HARNESS_BRIDGE_PRESETS = listOf(
    BridgePreset(
        title = "Mobile Agent Local Bridge",
        description = "Launch the local host harness bridge on your computer",
        command = "npx mabridge",
    ),
    BridgePreset(
        title = "Remote Cloudflare Tunnel",
        description = "Expose host coding harnesses securely via HTTPS tunnel",
        command = "npx mabridge --remote",
    ),
    BridgePreset(
        title = "Termux Dev Environment",
        description = "Install Git, Node.js LTS, and OpenSSH inside Android Termux",
        command = "pkg update && pkg install git nodejs-lts openssh",
    ),
    BridgePreset(
        title = "Termux MCP Helper",
        description = "Run Termux tool server for compatible coding agents",
        command = "npx -y @tecnicalbot/termux-mcp",
    ),
)

@Composable
fun StudioScreen(
    conversationCount: Int,
    activeSkillCount: Int,
    enabledMemoryCount: Int,
    darkTheme: Boolean,
    autoSpeak: Boolean,
    floatingOrbEnabled: Boolean,
    modelTier: AgentModelTier,
    userName: String,
    universalAiConfig: UniversalAiConfig,
    isProbingAi: Boolean,
    aiProbeResult: ConnectionProbeResult?,
    v4Settings: V4Settings,
    autoReplyLogs: List<AutoReplyLogEntry>,
    notificationAccessEnabled: Boolean,
    connectedAppsCount: Int,
    isTestingElevenLabs: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onToggleFloatingOrb: (Boolean) -> Unit,
    onSelectModelTier: (AgentModelTier) -> Unit,
    onSaveUserName: (String) -> Unit,
    onSaveUniversalAiConfig: (AiProvider, String, String, String, Boolean) -> Unit,
    onTestAndProbeAi: (AiProvider, String, String, String, Boolean) -> Unit,
    onToggleAutoFastModel: (Boolean) -> Unit,
    onClearUniversalApiKey: () -> Unit,
    onToggleStealth: (Boolean) -> Unit,
    onToggleDirectAutoSend: (Boolean) -> Unit,
    onSaveAutoReply: (Boolean, String, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onClearAutoReplyLogs: () -> Unit,
    onSaveElevenLabs: (Boolean, String, String, String) -> Unit,
    onTestElevenLabs: (String, String, String) -> Unit,
    onSaveSkydivePro: (CursorSpeed, Boolean, Boolean, Boolean, String) -> Unit,
    onBuildTranscript: () -> String,
    onClearAllChats: () -> Unit,
    onShowSnackbar: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var nameInput by remember(userName) { mutableStateOf(userName) }
    var showClearDialog by remember { mutableStateOf(false) }

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            val md = onBuildTranscript()
            if (md.isBlank()) {
                onShowSnackbar("Open a non-empty chat before exporting.")
            } else {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(md.toByteArray(Charsets.UTF_8))
                    }
                    onShowSnackbar("Transcript exported to Markdown.")
                } catch (_: Exception) {
                    onShowSnackbar("Could not write file.")
                }
            }
        }
    }

    AuroraBackdrop {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Developer Signature Hero Card v2.0
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .border(1.3.dp, v2GradientBorder(), RoundedCornerShape(28.dp)),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_v2_hero_banner_1797672126128),
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.28f), Color(0xE806070B)),
                                ),
                            ),
                    )
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_v4_launcher_logo_1797788036866),
                                contentDescription = "BHAI AGENT v4 core emblem",
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, v2GradientBorder(), CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "BHAI AGENT",
                                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                    )
                                    StatusPillBadge(
                                        text = "v4.0",
                                        accentColor = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                                Text(
                                    text = "Phantom Edition • Developer Saidul",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                                StatusPillBadge(
                                    text = "HELIUM • ELEVENLABS • STEALTH",
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    showDot = true,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatTile(value = "$conversationCount", label = "Chats", modifier = Modifier.weight(1f))
                            StatTile(value = "$activeSkillCount", label = "Skills On", modifier = Modifier.weight(1f))
                            StatTile(value = "$enabledMemoryCount", label = "Memories", modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Universal Multi-Provider AI API Setup (Zero-Crash, Auto-Detect, Auto-Fast Probe)
            item {
                UniversalAiSettingsCard(
                    config = universalAiConfig,
                    isProbing = isProbingAi,
                    probeResult = aiProbeResult,
                    onSaveConfig = onSaveUniversalAiConfig,
                    onTestAndProbe = onTestAndProbeAi,
                    onToggleAutoFast = onToggleAutoFastModel,
                    onClearKey = onClearUniversalApiKey,
                )
            }

            // v4.0 Stealth Mode, Direct Auto-Send & Background Inbox Auto-Reply
            item {
                V4StealthAndAutoReplyCard(
                    settings = v4Settings,
                    autoReplyLogs = autoReplyLogs,
                    notificationAccessEnabled = notificationAccessEnabled,
                    connectedAppsCount = connectedAppsCount,
                    onToggleStealth = onToggleStealth,
                    onToggleDirectAutoSend = onToggleDirectAutoSend,
                    onSaveAutoReply = onSaveAutoReply,
                    onClearAutoReplyLogs = onClearAutoReplyLogs,
                )
            }

            // Skydive A-Z Pro Controls (Cursor Speed, Instant Takeover, Guide Default, Zero-Retention & Custom Rules)
            item {
                SkydiveProControlsCard(
                    settings = v4Settings,
                    onSaveSkydivePro = onSaveSkydivePro,
                )
            }

            // v4.0 ElevenLabs Ultra-Fast Voice API
            item {
                ElevenLabsVoiceCard(
                    settings = v4Settings,
                    isTesting = isTestingElevenLabs,
                    onSave = onSaveElevenLabs,
                    onTestVoice = onTestElevenLabs,
                )
            }

            // Personalization & Preferences
            item {
                SectionCard(title = "Agent Preferences") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("Your Name") },
                            placeholder = { Text("e.g., Saidul") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = { onSaveUserName(nameInput) }) {
                            Text("Save")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Midnight Dark Theme", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Signature obsidian & electric cyan UI",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = darkTheme,
                            onCheckedChange = onToggleDarkTheme,
                            modifier = Modifier.testTag("theme_toggle_switch"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Speak Replies", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Read new agent answers aloud via TTS",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = autoSpeak,
                            onCheckedChange = onToggleAutoSpeak,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Floating Voice Orb", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Show draggable voice bubble over all apps when Accessibility is ON",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = floatingOrbEnabled,
                            onCheckedChange = onToggleFloatingOrb,
                            modifier = Modifier.testTag("studio_floating_orb_switch"),
                        )
                    }
                }
            }

            // Default Model Tier
            item {
                SectionCard(title = "Reasoning Engine") {
                    AgentModelTier.entries.forEach { tier ->
                        val selected = tier == modelTier
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectModelTier(tier) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tier.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        tier.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                StatusPillBadge(text = tier.badge)
                            }
                        }
                    }
                }
            }

            // Host Harness Bridge Presets (copyable CLI commands)
            item {
                SectionCard(
                    title = "Host Harness Bridge Presets",
                    subtitle = "Tap to copy CLI bridge commands for Termux or desktop coding harnesses.",
                ) {
                    HARNESS_BRIDGE_PRESETS.forEach { preset ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Terminal,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = preset.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = preset.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                        .padding(start = 10.dp, end = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = preset.command,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(preset.command))
                                            onShowSnackbar("Command copied: ${preset.title}")
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy command",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Data & Export
            item {
                SectionCard(title = "Data & Export") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val md = onBuildTranscript()
                                if (md.isBlank()) {
                                    onShowSnackbar("No active chat to export yet.")
                                } else {
                                    exportDocLauncher.launch("bhai-agent-chat.md")
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export .md")
                        }
                        OutlinedButton(
                            onClick = {
                                val md = onBuildTranscript()
                                if (md.isBlank()) {
                                    onShowSnackbar("No active chat to share yet.")
                                } else {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, md)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share chat transcript"))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear All Conversations")
                    }
                }
            }

            // Footer credit
            item {
                Text(
                    text = "BHAI AGENT v4.0 Phantom • Stealth steps, direct auto-send, ElevenLabs voice & background inbox auto-reply. Chats, skills & memories stay local • by Developer Saidul.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Clear all conversations?") },
            text = {
                Text("This removes every saved chat from this device. Your custom skills and memories will be kept.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearAllChats()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}
