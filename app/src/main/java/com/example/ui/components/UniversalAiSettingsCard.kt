package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiProvider
import com.example.data.ai.ConnectionProbeResult
import com.example.data.ai.UniversalAiConfig
import com.example.data.ai.UniversalAiNormalizer
import com.example.ui.theme.MonoFontFamily

@Composable
fun UniversalAiSettingsCard(
    config: UniversalAiConfig,
    isProbing: Boolean,
    probeResult: ConnectionProbeResult?,
    onSaveConfig: (AiProvider, String, String, String, Boolean) -> Unit,
    onTestAndProbe: (AiProvider, String, String, String, Boolean) -> Unit,
    onToggleAutoFast: (Boolean) -> Unit,
    onClearKey: () -> Unit,
) {
    var selectedProvider by remember(config.selectedProvider) { mutableStateOf(config.selectedProvider) }
    var apiKeyInput by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var modelInput by remember(config.modelName) { mutableStateOf(config.modelName) }
    var customUrlInput by remember(config.customBaseUrl) { mutableStateOf(config.customBaseUrl) }
    var autoFast by remember(config.autoFastModel) { mutableStateOf(config.autoFastModel) }
    var showKey by remember { mutableStateOf(false) }

    val sanitizedPreview = remember(apiKeyInput) {
        UniversalAiNormalizer.sanitizeApiKey(apiKeyInput)
    }
    val detectedProvider = remember(selectedProvider, sanitizedPreview, customUrlInput) {
        UniversalAiNormalizer.detectProvider(selectedProvider, sanitizedPreview, customUrlInput)
    }
    val effectiveModel = remember(detectedProvider, modelInput, config.probedFastModel, autoFast) {
        when {
            autoFast && config.probedFastModel.isNotBlank() &&
                config.selectedProvider == selectedProvider &&
                UniversalAiNormalizer.sanitizeApiKey(config.apiKey) == sanitizedPreview ->
                UniversalAiNormalizer.normalizeModelForProvider(detectedProvider, config.probedFastModel)
            modelInput.isNotBlank() ->
                UniversalAiNormalizer.normalizeModelForProvider(detectedProvider, modelInput)
            else -> detectedProvider.defaultModel
        }
    }

    val badgeText = when {
        sanitizedPreview.isNotBlank() -> "${detectedProvider.shortBadge} • ${if (config.lastLatencyMs > 0) "${config.lastLatencyMs}ms" else "KEY"}"
        else -> "HELIUM / AUTO"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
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
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Universal AI Engine",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Any API key • Auto-detect • Zero hang",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                StatusPillBadge(
                    text = badgeText,
                    accentColor = if (sanitizedPreview.isNotBlank()) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.primary,
                    showDot = sanitizedPreview.isNotBlank(),
                )
            }

            // Provider Horizontal Chip Picker
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiProvider.entries.forEach { provider ->
                    val isSelected = selectedProvider == provider
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                selectedProvider = provider
                                if (provider != AiProvider.AUTO && modelInput.isNotBlank()) {
                                    modelInput = UniversalAiNormalizer.normalizeModelForProvider(provider, modelInput)
                                }
                            }
                            .testTag("provider_chip_${provider.id}"),
                    ) {
                        Text(
                            text = provider.displayName,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // API Key Input
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = { Text("API Key (optional — stored in DataStore)") },
                placeholder = { Text(detectedProvider.keyHint) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showKey) "Hide API key" else "Show API key",
                        )
                    }
                },
                supportingText = {
                    Text(
                        text = if (selectedProvider == AiProvider.AUTO && sanitizedPreview.isNotBlank()) {
                            "Auto-detected: ${detectedProvider.displayName} • Key auto-cleaned"
                        } else {
                            "Whitespace & leading \"Bearer \" are stripped automatically."
                        },
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("universal_api_key_input"),
            )

            // Custom Base URL (shown prominently for Custom or when user already typed one)
            if (selectedProvider == AiProvider.CUSTOM ||
                selectedProvider == AiProvider.AUTO ||
                selectedProvider == AiProvider.DEEPSEEK ||
                customUrlInput.isNotBlank()
            ) {
                OutlinedTextField(
                    value = customUrlInput,
                    onValueChange = { customUrlInput = it },
                    label = {
                        Text(
                            if (selectedProvider == AiProvider.CUSTOM) "Custom Base URL (Required)"
                            else "Custom Base URL (Optional)",
                        )
                    },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    supportingText = {
                        val preview = UniversalAiNormalizer.normalizeCustomChatEndpoint(customUrlInput)
                        Text(
                            text = if (preview.isNotBlank()) "Endpoint: $preview"
                            else "OpenAI-compatible base URL auto-normalizes to /v1/chat/completions",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("universal_base_url_input"),
                )
            }

            // Model Name Input
            OutlinedTextField(
                value = modelInput,
                onValueChange = { modelInput = it },
                label = { Text("Model Name (optional)") },
                placeholder = { Text(effectiveModel) },
                singleLine = true,
                supportingText = {
                    Text("Active model: $effectiveModel (mismatched names auto-normalize)")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("universal_model_input"),
            )

            // Auto-Fast Model Switch
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = "Auto-Fast Model Probe",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Test up to 4 models in parallel & pick fastest with instant failover",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = autoFast,
                        onCheckedChange = {
                            autoFast = it
                            onToggleAutoFast(it)
                        },
                        modifier = Modifier.testTag("auto_fast_model_switch"),
                    )
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onSaveConfig(selectedProvider, apiKeyInput, modelInput, customUrlInput, autoFast)
                    },
                    enabled = !isProbing,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_ai_config_button"),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save")
                }

                Button(
                    onClick = {
                        onTestAndProbe(selectedProvider, apiKeyInput, modelInput, customUrlInput, autoFast)
                    },
                    enabled = !isProbing,
                    modifier = Modifier
                        .weight(1.3f)
                        .testTag("test_fast_ai_button"),
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Probing…")
                    } else {
                        Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test & Fast")
                    }
                }
            }

            if (config.apiKey.isNotBlank()) {
                TextButton(
                    onClick = {
                        apiKeyInput = ""
                        onClearKey()
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Remove Saved Key (${UniversalAiNormalizer.maskKey(config.apiKey)})",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            // Active Fallback Chain Preview
            val fallbackPreview = remember(selectedProvider, apiKeyInput, modelInput, customUrlInput, autoFast, effectiveModel) {
                val draftConfig = config.copy(
                    selectedProvider = selectedProvider,
                    apiKey = apiKeyInput,
                    modelName = modelInput,
                    customBaseUrl = customUrlInput,
                    autoFastModel = autoFast,
                )
                val chain = UniversalAiNormalizer.resolve(draftConfig).candidateModels
                buildList {
                    add(effectiveModel)
                    chain.forEach { if (it != effectiveModel) add(it) }
                }.take(3).joinToString(" → ")
            }
            Text(
                text = "Fallback chain: $fallbackPreview",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Probe Result or Last Status Banner with Per-Model Speed Matrix
            val statusMessage = probeResult?.message ?: config.lastStatusNote
            val statusOk = probeResult?.success ?: config.lastStatusNote.startsWith("Connected")
            AnimatedVisibility(visible = statusMessage.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (statusOk) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                    else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    border = BorderStroke(
                        1.dp,
                        if (statusOk) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (statusOk) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = if (statusOk) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        val metrics = probeResult?.metrics.orEmpty()
                        if (metrics.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                metrics.forEach { m ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = m.model,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = if (m.ok) "● ${m.note}" else "✕ ${m.note}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = if (m.ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
