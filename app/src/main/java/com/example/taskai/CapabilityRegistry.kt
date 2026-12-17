package com.example.taskai

import android.content.Context
import com.example.ai.AiOrchestrator
import com.example.automation.TouchAiAccessibilityService
import com.example.data.prefs.AssistantSettings
import com.example.device.DeviceControlManager
import com.example.device.NetworkConnectivityStatus

data class SystemCapabilitySnapshot(
    val isOnline: Boolean,
    val networkStatus: NetworkConnectivityStatus,
    val isDeviceLocked: Boolean,
    val hasMicrophonePermission: Boolean,
    val hasCameraPermission: Boolean,
    val hasFlashlightHardware: Boolean,
    val hasCallPhonePermission: Boolean,
    val hasContactsPermission: Boolean,
    val hasWriteSettingsPermission: Boolean,
    val hasOverlayPermission: Boolean,
    val accessibilityEnabled: Boolean,
    val screenContextConsentEnabled: Boolean,
    val configuredOnlineProviders: List<String>
) {
    fun summarizeForPlanner(): String = buildString {
        append("network=${networkStatus.label}, ")
        append("flashlight=${if (hasFlashlightHardware) "yes" else "no"}, ")
        append("accessibility=${if (accessibilityEnabled) "enabled" else "disabled"}, ")
        append("writeSettings=${hasWriteSettingsPermission}, ")
        append("onlineProviders=${configuredOnlineProviders.joinToString(",").ifBlank { "none" }}")
    }
}

class CapabilityRegistry(
    private val context: Context,
    private val deviceManager: DeviceControlManager,
    private val aiOrchestrator: AiOrchestrator
) {
    fun inspect(settings: AssistantSettings, isDeviceLocked: Boolean): SystemCapabilitySnapshot {
        val tel = deviceManager.readTelemetry()
        val providers = if (tel.isOnline) {
            aiOrchestrator.resolveOrderedProviders(settings).map { "${it.displayName} (${it.modelId})" }
        } else {
            emptyList()
        }
        return SystemCapabilitySnapshot(
            isOnline = tel.isOnline,
            networkStatus = tel.networkStatus,
            isDeviceLocked = isDeviceLocked,
            hasMicrophonePermission = deviceManager.hasMicrophonePermission(),
            hasCameraPermission = deviceManager.hasCameraPermission(),
            hasFlashlightHardware = tel.flashlightAvailable,
            hasCallPhonePermission = deviceManager.hasCallPhonePermission(),
            hasContactsPermission = deviceManager.hasContactsPermission(),
            hasWriteSettingsPermission = deviceManager.hasWriteSettingsPermission(),
            hasOverlayPermission = deviceManager.hasOverlayPermission(),
            accessibilityEnabled = TouchAiAccessibilityService.isServiceEnabled(context),
            screenContextConsentEnabled = settings.automationScreenContextConsent,
            configuredOnlineProviders = providers
        )
    }
}

object PermissionChecker {
    fun checkMissingPermissionForStep(
        step: TaskStep,
        capabilities: SystemCapabilitySnapshot
    ): MissingPermissionNotice? {
        return when (step.channel) {
            TaskExecutionChannel.ACCESSIBILITY_AUTOMATION -> {
                if (!capabilities.accessibilityEnabled) {
                    MissingPermissionNotice(
                        permissionType = RequiredPermissionType.ACCESSIBILITY,
                        message = "Touch AI Accessibility Service is currently OFF. Enable 'Touch AI Screen Automation' in Android Accessibility Settings to perform on-screen automation."
                    )
                } else null
            }
            TaskExecutionChannel.ONLINE_SEARCH,
            TaskExecutionChannel.ONLINE_AI_REASONING,
            TaskExecutionChannel.ONLINE_AI_COLLABORATION -> {
                if (!capabilities.isOnline) {
                    MissingPermissionNotice(
                        permissionType = RequiredPermissionType.INTERNET,
                        message = "Internet access is currently unavailable (${capabilities.networkStatus.label}). Offline commands remain ready."
                    )
                } else null
            }
            TaskExecutionChannel.LOCAL_OFFLINE -> {
                val cmd = step.commandToken.lowercase()
                if ((cmd.contains("flashlight") || cmd.contains("torch")) && !capabilities.hasFlashlightHardware) {
                    MissingPermissionNotice(
                        permissionType = RequiredPermissionType.CAMERA_HARDWARE,
                        message = "This device does not report a hardware flashlight unit."
                    )
                } else null
            }
            else -> null
        }
    }
}
