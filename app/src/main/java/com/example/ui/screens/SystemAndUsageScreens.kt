package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AssistantSettings
import com.example.device.DeviceControlManager
import com.example.device.FloatingAssistantState
import com.example.i18n.LocalizedStrings
import com.example.ui.components.CosmicBackground
import com.example.ui.components.SubScreenTopBar
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceCardTop
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextWhite
import com.example.ui.theme.WarningAmber

@Composable
fun SystemLockAndOverlayScreen(
    strings: LocalizedStrings,
    settings: AssistantSettings,
    floatingState: FloatingAssistantState,
    isCellularCallActive: Boolean,
    deviceManager: DeviceControlManager,
    onBack: () -> Unit,
    onToggleLockScreenAssistance: (Boolean) -> Unit,
    onToggleFloatingBubble: (Boolean) -> Unit,
    onOpenAutomation: () -> Unit
) {
    val context = LocalContext.current

    CosmicBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            SubScreenTopBar(
                title = "System, Lock Screen & Overlay",
                backDescription = strings.backLabel,
                onBack = onBack
            )

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally)
                    .testTag("system_overlay_list")
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("default_assistant_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Call, contentDescription = null, tint = if (isCellularCallActive) WarningAmber else ElectricBlue)
                                Text(
                                    text = if (isCellularCallActive) "Cellular Call Active — Audio Yielded" else "Default Assistant & Call Independence",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextWhite
                                )
                            }
                            Text(
                                text = "Touch AI automatically pauses assistant speech and standby listening during active cellular calls.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            OutlinedButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    } catch (_: Exception) {
                                        deviceManager.openAppDetailsSettings()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("default_assistant_settings_button")
                            ) {
                                Icon(Icons.Default.Assistant, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Default Digital Assistant Settings")
                            }
                            OutlinedButton(
                                onClick = { deviceManager.openBatteryOptimizationSettings() },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("battery_optimization_settings_button")
                            ) {
                                Icon(Icons.Default.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Battery Optimization Settings")
                            }
                            Button(
                                onClick = onOpenAutomation,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_automation_from_system_button")
                            ) {
                                Text("Open Automation & Routines")
                            }
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lock_screen_policy_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = CyanGlow)
                                Text("Lock-Screen Assistance", style = MaterialTheme.typography.titleMedium, color = TextWhite)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Safe Lock-Screen Utilities", style = MaterialTheme.typography.titleSmall, color = TextWhite)
                                    Text(
                                        text = "Allows time, battery, calculator math, and flashlight while locked; blocks personal data and app actions until unlocked.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextMuted
                                    )
                                }
                                Switch(
                                    checked = settings.lockScreenAssistanceEnabled,
                                    onCheckedChange = onToggleLockScreenAssistance,
                                    modifier = Modifier.testTag("system_lock_screen_toggle")
                                )
                            }
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, NeonPurple.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("system_floating_overlay_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.BubbleChart, contentDescription = null, tint = CyanGlow)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Floating Assistant Bubble", style = MaterialTheme.typography.titleMedium, color = TextWhite)
                                    Text(
                                        text = if (floatingState.hasOverlayPermission) "Overlay permission: GRANTED" else "Overlay permission: NOT GRANTED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (floatingState.hasOverlayPermission) SuccessGreen else WarningAmber
                                    )
                                }
                                Switch(
                                    checked = settings.floatingAssistantEnabled && floatingState.isRunning,
                                    onCheckedChange = onToggleFloatingBubble,
                                    modifier = Modifier.testTag("system_floating_bubble_toggle")
                                )
                            }
                            Text(
                                text = floatingState.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                            OutlinedButton(
                                onClick = { deviceManager.openOverlayPermissionSettings() },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("system_overlay_settings_button")
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Display Over Other Apps Settings")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UsageAndAdsScreen(
    strings: LocalizedStrings,
    settings: AssistantSettings,
    conversationCount: Int,
    memoryCount: Int,
    savedBookCount: Int,
    routineCount: Int,
    plannerTaskCount: Int,
    onBack: () -> Unit,
    onToggleAnonymousStats: (Boolean) -> Unit
) {
    CosmicBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            SubScreenTopBar(
                title = "Usage & Ads",
                backDescription = strings.backLabel,
                onBack = onBack
            )

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally)
                    .testTag("usage_ads_list")
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("usage_stats_summary_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Analytics, contentDescription = null, tint = CyanGlow)
                                Text("Local On-Device Usage Summary", style = MaterialTheme.typography.titleMedium, color = TextWhite)
                            }
                            UsageMetricRow("Conversations", conversationCount)
                            UsageMetricRow("Personal Memories", memoryCount)
                            UsageMetricRow("Saved Books", savedBookCount)
                            UsageMetricRow("Routines", routineCount)
                            UsageMetricRow("Planner Tasks", plannerTaskCount)
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Anonymous Usage Statistics", style = MaterialTheme.typography.titleSmall, color = TextWhite)
                                Text(
                                    text = "Off by default. No prompts, personal memories, or API keys are ever included in diagnostics.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Switch(
                                checked = settings.anonymousUsageStatsEnabled,
                                onCheckedChange = onToggleAnonymousStats,
                                modifier = Modifier.testTag("usage_anonymous_stats_toggle")
                            )
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = SurfaceCardTop.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("usage_ads_disabled_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Block, contentDescription = null, tint = SuccessGreen)
                                Text("Ad-Free Guarantee", style = MaterialTheme.typography.titleMedium, color = SuccessGreen)
                            }
                            Text(
                                text = "Touch AI Assistant does not display third-party ads, ad trackers, or sell behavioral profiles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageMetricRow(label: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Text(count.toString(), style = MaterialTheme.typography.titleSmall, color = TextWhite)
    }
}
