package com.example.ui.components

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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CursorSpeed
import com.example.data.local.SkydiveRoutine
import com.example.data.local.V4Settings

/**
 * Skydive A-Z Pro Controls Card (Studio tab):
 * Cursor Speed (Slow/Normal/Fastest), Instant Human Takeover,
 * Zero-Retention Privacy Mode, Live Guide Mode Default, and Custom Agent Rules.
 */
@Composable
fun SkydiveProControlsCard(
    settings: V4Settings,
    onSaveSkydivePro: (CursorSpeed, Boolean, Boolean, Boolean, String) -> Unit,
) {
    var cursorSpeed by remember(settings.cursorSpeed) { mutableStateOf(settings.cursorSpeed) }
    var instantTakeover by remember(settings.instantTakeoverEnabled) { mutableStateOf(settings.instantTakeoverEnabled) }
    var zeroRetention by remember(settings.zeroRetentionMode) { mutableStateOf(settings.zeroRetentionMode) }
    var guideDefault by remember(settings.guideModeDefault) { mutableStateOf(settings.guideModeDefault) }
    var customRules by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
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
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Skydive A–Z Controls",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Cursor speed, takeover, live guide & privacy rules",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusPillBadge(
                    text = if (zeroRetention) "PRIVATE" else cursorSpeed.label.uppercase(),
                    accentColor = if (zeroRetention) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.primary,
                )
            }

            // Cursor Speed selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Cursor Speed",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                CursorSpeed.entries.forEach { sp ->
                    val selected = cursorSpeed == sp
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                cursorSpeed = sp
                                onSaveSkydivePro(sp, instantTakeover, zeroRetention, guideDefault, customRules)
                            }
                            .testTag("cursor_speed_${sp.id}"),
                    ) {
                        Text(
                            text = sp.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            SkydiveToggleRow(
                title = "Instant Human Takeover",
                subtitle = "Auto-pauses when you manually tap the screen during a run",
                checked = instantTakeover,
                onCheckedChange = {
                    instantTakeover = it
                    onSaveSkydivePro(cursorSpeed, it, zeroRetention, guideDefault, customRules)
                },
                tag = "skydive_takeover_switch",
            )

            SkydiveToggleRow(
                title = "Live Guide Mode Default",
                subtitle = "Voice orb draws glowing circles/hints first instead of clicking",
                checked = guideDefault,
                onCheckedChange = {
                    guideDefault = it
                    onSaveSkydivePro(cursorSpeed, instantTakeover, zeroRetention, it, customRules)
                },
                tag = "skydive_guide_default_switch",
            )

            SkydiveToggleRow(
                title = "Zero-Retention Privacy Mode",
                subtitle = "Doesn't save mission history; keeps screenshots in memory only",
                checked = zeroRetention,
                onCheckedChange = {
                    zeroRetention = it
                    onSaveSkydivePro(cursorSpeed, instantTakeover, it, guideDefault, customRules)
                },
                tag = "skydive_zero_retention_switch",
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PrivacyTip,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "Live audio/screenshots are never stored permanently.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = customRules,
                onValueChange = { customRules = it },
                label = { Text("Custom Agent Instructions (Always On)") },
                placeholder = { Text("e.g., Always reply in short Banglish, avoid buying anything…") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("skydive_custom_rules_input"),
            )

            Button(
                onClick = {
                    onSaveSkydivePro(cursorSpeed, instantTakeover, zeroRetention, guideDefault, customRules)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("skydive_save_rules_button"),
            ) {
                Text("Save Skydive A–Z Settings")
            }
        }
    }
}

/**
 * Skydive Routines Card (Pilot tab):
 * Save recurring workflows ("teach once, replay in 1 tap"), pick Act or Guide mode,
 * or save the last completed task directly as a Routine.
 */
@Composable
fun SkydiveRoutinesCard(
    routines: List<SkydiveRoutine>,
    lastCompletedGoal: String,
    enabled: Boolean,
    onRunRoutine: (SkydiveRoutine) -> Unit,
    onSaveRoutine: (String, String, String, String) -> Unit,
    onDeleteRoutine: (Long) -> Unit,
) {
    var showAddForm by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var goalDraft by remember { mutableStateOf("") }
    var modeDraft by remember { mutableStateOf("ACT") }
    var scheduleDraft by remember { mutableStateOf("Daily") }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        imageVector = Icons.Outlined.Repeat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = "Skydive Routines",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Saved one-tap Act & Guide workflows",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showAddForm = !showAddForm },
                    modifier = Modifier.testTag("toggle_add_routine_button"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddForm) "Close" else "New")
                }
            }

            if (lastCompletedGoal.isNotBlank() && !showAddForm) {
                OutlinedButton(
                    onClick = {
                        onSaveRoutine(lastCompletedGoal.take(26), lastCompletedGoal, "ACT", "Saved run")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_last_run_routine_button"),
                ) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Save Last Run: \"${lastCompletedGoal.take(28)}\"",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showAddForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Routine Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = goalDraft,
                        onValueChange = { goalDraft = it },
                        label = { Text("Task Instruction") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ModeChip("ACT", modeDraft == "ACT", Modifier.weight(1f)) { modeDraft = "ACT" }
                        ModeChip("GUIDE", modeDraft == "GUIDE", Modifier.weight(1f)) { modeDraft = "GUIDE" }
                        OutlinedTextField(
                            value = scheduleDraft,
                            onValueChange = { scheduleDraft = it },
                            label = { Text("Schedule") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f),
                        )
                    }
                    Button(
                        onClick = {
                            if (goalDraft.isNotBlank()) {
                                onSaveRoutine(nameDraft, goalDraft, modeDraft, scheduleDraft)
                                nameDraft = ""
                                goalDraft = ""
                                showAddForm = false
                            }
                        },
                        enabled = goalDraft.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save Routine")
                    }
                }
            }

            routines.forEach { routine ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = routine.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                StatusPillBadge(
                                    text = routine.mode,
                                    accentColor = if (routine.mode == "GUIDE") MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = routine.goal,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${routine.scheduleLabel} • Ran ${routine.runCount}×",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                        IconButton(
                            onClick = { onDeleteRoutine(routine.id) },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete routine",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Button(
                            onClick = { onRunRoutine(routine) },
                            enabled = enabled,
                        ) {
                            Icon(
                                imageVector = if (routine.mode == "GUIDE") Icons.Outlined.TouchApp
                                else Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkydiveToggleRow(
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
private fun ModeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
        )
    }
}
