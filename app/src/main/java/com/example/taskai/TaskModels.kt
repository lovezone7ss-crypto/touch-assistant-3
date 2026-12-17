package com.example.taskai

enum class TaskLifecycleState(val label: String) {
    IDLE("Idle"),
    UNDERSTANDING("Understanding"),
    PLANNING("Planning"),
    WAITING_FOR_PERMISSION("Waiting for Permission"),
    WAITING_FOR_CONFIRMATION("Waiting for Confirmation"),
    EXECUTING("Executing"),
    VERIFYING("Verifying"),
    COMPLETED("Completed"),
    PARTIALLY_COMPLETED("Partially Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class TaskExecutionChannel {
    LOCAL_OFFLINE,
    APP_LAUNCHER,
    ACCESSIBILITY_AUTOMATION,
    ANDROID_CONFIRMED_ACTION,
    ONLINE_SEARCH,
    ONLINE_AI_REASONING,
    ONLINE_AI_COLLABORATION
}

enum class RequiredPermissionType(val title: String, val guidance: String) {
    ACCESSIBILITY(
        "Touch AI Screen Automation",
        "Enable Touch AI in Android Accessibility Settings to allow guided screen navigation, scrolling, tapping, or text entry."
    ),
    CAMERA_HARDWARE(
        "Camera Hardware / Permission",
        "Camera or Flashlight hardware is required."
    ),
    WRITE_SETTINGS(
        "Modify System Settings",
        "Grant 'Modify system settings' (WRITE_SETTINGS) for direct screen brightness adjustments."
    ),
    CALL_PHONE(
        "Phone Call Permission",
        "Grant Phone permission to initiate direct calls, or Touch AI will safely open the dialer instead."
    ),
    CONTACTS(
        "Contacts Permission",
        "Grant Contacts permission to resolve contact names automatically."
    ),
    INTERNET(
        "Active Internet Connection",
        "Cloud AI reasoning and live web search require verified internet access."
    )
}

data class AmbiguousAppOption(
    val label: String,
    val packageName: String
)

data class PlayStoreInstallOffer(
    val requestedAppName: String,
    val knownPackageId: String?
)

data class MissingPermissionNotice(
    val permissionType: RequiredPermissionType,
    val message: String
)

data class TaskStep(
    val id: String,
    val description: String,
    val channel: TaskExecutionChannel,
    val commandToken: String,
    val targetPackage: String? = null,
    val requiresConfirmation: Boolean = false,
    val confirmationReason: String = ""
)

data class TaskPlan(
    val taskId: String,
    val rawCommand: String,
    val steps: List<TaskStep>,
    val collaboratedWithProvider: String? = null,
    val clarificationQuestion: String? = null
)

data class StepExecutionRecord(
    val stepId: String,
    val description: String,
    val channel: TaskExecutionChannel,
    val succeeded: Boolean,
    val verified: Boolean,
    val detail: String
)

data class MainTaskSnapshot(
    val taskId: String = "",
    val commandPreview: String = "",
    val lifecycle: TaskLifecycleState = TaskLifecycleState.IDLE,
    val progressMessage: String = "",
    val activeStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val collaboratedProvider: String? = null,
    val stepRecords: List<StepExecutionRecord> = emptyList(),
    val ambiguousAppOptions: List<AmbiguousAppOption> = emptyList(),
    val playStoreOffer: PlayStoreInstallOffer? = null,
    val missingPermission: MissingPermissionNotice? = null
) {
    val isActive: Boolean
        get() = lifecycle == TaskLifecycleState.UNDERSTANDING ||
            lifecycle == TaskLifecycleState.PLANNING ||
            lifecycle == TaskLifecycleState.EXECUTING ||
            lifecycle == TaskLifecycleState.VERIFYING
}
