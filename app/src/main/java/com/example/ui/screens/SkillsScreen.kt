package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.GeneratedSkillDraft
import com.example.data.local.SkillEntity
import com.example.ui.components.StatusPillBadge

private val SKILL_CATEGORIES = listOf("All", "Coding", "Content", "System", "Custom")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(
    skills: List<SkillEntity>,
    isGeneratingSkill: Boolean,
    skillDraft: GeneratedSkillDraft?,
    onToggleSkill: (SkillEntity) -> Unit,
    onRunSkill: (SkillEntity) -> Unit,
    onSaveSkill: (
        existingId: Long,
        name: String,
        slashTag: String,
        category: String,
        description: String,
        systemPrompt: String,
        starterPrompt: String,
        isActive: Boolean,
    ) -> Unit,
    onDeleteSkill: (SkillEntity) -> Unit,
    onGenerateSkillWithAi: (String) -> Unit,
    onConsumeSkillDraft: () -> Unit,
) {
    var selectedCategory by remember { mutableStateOf("All") }
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingSkill by remember { mutableStateOf<SkillEntity?>(null) }
    var showAiDialog by remember { mutableStateOf(false) }
    var aiIdeaInput by remember { mutableStateOf("") }

    var draftName by remember { mutableStateOf("") }
    var draftSlash by remember { mutableStateOf("/custom") }
    var draftCategory by remember { mutableStateOf("Custom") }
    var draftDesc by remember { mutableStateOf("") }
    var draftSystem by remember { mutableStateOf("") }
    var draftStarter by remember { mutableStateOf("") }

    LaunchedEffect(skillDraft) {
        if (skillDraft != null) {
            editingSkill = null
            draftName = skillDraft.name
            draftSlash = skillDraft.slashTag
            draftCategory = skillDraft.category
            draftDesc = skillDraft.description
            draftSystem = skillDraft.systemPrompt
            draftStarter = skillDraft.starterPrompt
            showAiDialog = false
            aiIdeaInput = ""
            showEditorSheet = true
            onConsumeSkillDraft()
        }
    }

    val filtered = remember(skills, selectedCategory) {
        if (selectedCategory == "All") skills
        else skills.filter { it.category.equals(selectedCategory, ignoreCase = true) }
    }
    val activeCount = remember(skills) { skills.count { it.isActive } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 820.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Agent Skills",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Toggle skills to upgrade BHAI AGENT instructions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPillBadge(
                        text = "$activeCount ACTIVE",
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        showDot = activeCount > 0,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            editingSkill = null
                            draftName = ""
                            draftSlash = "/custom"
                            draftCategory = "Custom"
                            draftDesc = ""
                            draftSystem = ""
                            draftStarter = ""
                            showEditorSheet = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("new_skill_button"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Skill")
                    }
                    FilledTonalButton(
                        onClick = { showAiDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_generate_skill_button"),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Draft")
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 820.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SKILL_CATEGORIES) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat) },
                )
            }
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "No skills in $selectedCategory yet.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 820.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id }) { skill ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (skill.isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                    StatusPillBadge(
                                        text = skill.slashTag,
                                        accentColor = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = skill.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = skill.isActive,
                                    onCheckedChange = { onToggleSkill(skill) },
                                    modifier = Modifier.testTag("skill_switch_${skill.id}"),
                                )
                            }

                            Text(
                                text = skill.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusPillBadge(
                                        text = skill.category.uppercase(),
                                        accentColor = MaterialTheme.colorScheme.secondary,
                                    )
                                    if (!skill.isBuiltIn) {
                                        IconButton(
                                            onClick = {
                                                editingSkill = skill
                                                draftName = skill.name
                                                draftSlash = skill.slashTag
                                                draftCategory = skill.category
                                                draftDesc = skill.description
                                                draftSystem = skill.systemPrompt
                                                draftStarter = skill.starterPrompt
                                                showEditorSheet = true
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = "Edit skill",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        IconButton(onClick = { onDeleteSkill(skill) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "Delete skill",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onRunSkill(skill) },
                                    modifier = Modifier.testTag("run_skill_${skill.id}"),
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Run")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditorSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEditorSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (editingSkill == null) "Create Agent Skill" else "Edit Skill",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Skill Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftSlash,
                        onValueChange = { draftSlash = it },
                        label = { Text("Slash Tag") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = draftCategory,
                        onValueChange = { draftCategory = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = draftDesc,
                    onValueChange = { draftDesc = it },
                    label = { Text("Short Description") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
                OutlinedTextField(
                    value = draftSystem,
                    onValueChange = { draftSystem = it },
                    label = { Text("System Instruction") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 5,
                )
                OutlinedTextField(
                    value = draftStarter,
                    onValueChange = { draftStarter = it },
                    label = { Text("Starter Prompt") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        onSaveSkill(
                            editingSkill?.id ?: 0L,
                            draftName,
                            draftSlash,
                            draftCategory,
                            draftDesc,
                            draftSystem,
                            draftStarter,
                            editingSkill?.isActive ?: true,
                        )
                        showEditorSheet = false
                    },
                    enabled = draftName.isNotBlank() && draftSystem.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save Skill")
                }
            }
        }
    }

    if (showAiDialog) {
        AlertDialog(
            onDismissRequest = { if (!isGeneratingSkill) showAiDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Generate Skill with AI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Describe what you want the skill to do (e.g., \"YouTube SEO expert for Bangla tech videos\").",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = aiIdeaInput,
                        onValueChange = { aiIdeaInput = it },
                        label = { Text("Skill Idea") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        enabled = !isGeneratingSkill,
                    )
                    if (isGeneratingSkill) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Drafting skill with Gemini…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onGenerateSkillWithAi(aiIdeaInput) },
                    enabled = aiIdeaInput.isNotBlank() && !isGeneratingSkill,
                ) {
                    Text("Generate")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAiDialog = false },
                    enabled = !isGeneratingSkill,
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}
