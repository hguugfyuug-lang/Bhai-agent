package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

fun isBatteryOptimizationUnrestricted(context: Context): Boolean {
    return try {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        pm.isIgnoringBatteryOptimizations(context.packageName)
    } catch (_: Exception) {
        true
    }
}

/**
 * Guided One-Time Setup Checklist with real Battery-Saver check.
 * Auto-collapses cleanly once all core permissions are enabled so it never clutters Pilot.
 */
@Composable
fun PilotSetupChecklistCard(
    hasAccessibility: Boolean,
    hasMicrophone: Boolean,
    batteryUnrestricted: Boolean,
    notificationAccessEnabled: Boolean,
    onRequestMicrophone: () -> Unit,
    onOpenAccessibility: () -> Unit,
) {
    val context = LocalContext.current
    val readyCount = listOf(
        hasAccessibility,
        batteryUnrestricted,
        hasMicrophone,
        notificationAccessEnabled,
    ).count { it }
    val allCoreReady = hasAccessibility && batteryUnrestricted && hasMicrophone
    var expanded by remember(allCoreReady) { mutableStateOf(!allCoreReady) }

    // Hide completely when everything is green and user hasn't opened it
    if (readyCount == 4 && !expanded) return

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        border = BorderStroke(
            1.dp,
            if (allCoreReady) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { expanded = !expanded }
                    .testTag("setup_checklist_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (allCoreReady) Icons.Outlined.CheckCircle else Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = if (allCoreReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = if (allCoreReady) "Setup Ready" else "One-Time Setup",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "$readyCount of 4 checks active • Keeps Pilot reliable",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse setup" else "Expand setup",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            LinearProgressIndicator(
                progress = { readyCount / 4f },
                modifier = Modifier.fillMaxWidth(),
                color = if (allCoreReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SetupCheckRow(
                        icon = Icons.Outlined.AccessibilityNew,
                        title = "Accessibility Pilot",
                        subtitle = if (hasAccessibility) "Enabled and ready" else "Needed to read & tap apps",
                        done = hasAccessibility,
                        actionLabel = "Enable",
                        onAction = onOpenAccessibility,
                    )
                    SetupCheckRow(
                        icon = Icons.Outlined.BatteryChargingFull,
                        title = "Battery Saver Unrestricted",
                        subtitle = if (batteryUnrestricted) "Won't be killed in background" else "Prevents Android from stopping Pilot",
                        done = batteryUnrestricted,
                        actionLabel = "Fix",
                        onAction = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            }
                        },
                    )
                    SetupCheckRow(
                        icon = Icons.Outlined.Mic,
                        title = "Microphone Access",
                        subtitle = if (hasMicrophone) "Ready for live voice" else "Needed for voice commands",
                        done = hasMicrophone,
                        actionLabel = "Allow",
                        onAction = onRequestMicrophone,
                    )
                    SetupCheckRow(
                        icon = Icons.Outlined.NotificationsActive,
                        title = "Inbox Auto-Reply Access",
                        subtitle = if (notificationAccessEnabled) "Background replies enabled" else "Optional for FB/WA/SMS replies",
                        done = notificationAccessEnabled,
                        actionLabel = "Open",
                        onAction = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupCheckRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (done) 0.35f else 0.7f),
        border = BorderStroke(
            1.dp,
            if (done) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (done) Icons.Outlined.CheckCircle else icon,
                contentDescription = null,
                tint = if (done) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!done) {
                OutlinedButton(
                    onClick = onAction,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
            } else {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "OK",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}
