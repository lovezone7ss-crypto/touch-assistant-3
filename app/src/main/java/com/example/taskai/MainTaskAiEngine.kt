package com.example.taskai

import android.content.Context
import com.example.ai.AiOrchestrator
import com.example.ai.AiStreamEvent
import com.example.automation.AppAutomationEngine
import com.example.automation.TouchAiAccessibilityService
import com.example.data.prefs.AssistantSettings
import com.example.device.DeviceControlManager
import com.example.device.PendingDeviceConfirmation
import com.example.security.CommandPolicyResult
import com.example.security.SecurityPolicyEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.toList
import java.util.UUID

class TaskStateManager {
    private val _snapshot = MutableStateFlow(MainTaskSnapshot())
    val snapshot: StateFlow<MainTaskSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var lastStartedCommandKey: String = ""

    @Volatile
    private var lastStartedAtMs: Long = 0L

    fun tryAcquireExecution(command: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val norm = command.trim().lowercase()
        val current = _snapshot.value
        if (current.isActive && current.commandPreview.lowercase() == norm) {
            return false
        }
        if (norm == lastStartedCommandKey && (nowMs - lastStartedAtMs) in 0..850L && current.isActive) {
            return false
        }
        lastStartedCommandKey = norm
        lastStartedAtMs = nowMs
        return true
    }

    fun update(transform: (MainTaskSnapshot) -> MainTaskSnapshot) {
        _snapshot.value = transform(_snapshot.value)
    }

    fun cancel(reason: String = "Task stopped by user.") {
        val cur = _snapshot.value
        if (cur.isActive || cur.lifecycle == TaskLifecycleState.WAITING_FOR_PERMISSION || cur.lifecycle == TaskLifecycleState.WAITING_FOR_CONFIRMATION) {
            _snapshot.value = cur.copy(
                lifecycle = TaskLifecycleState.CANCELLED,
                progressMessage = reason
            )
        }
    }

    fun clearTransientPrompts() {
        _snapshot.value = _snapshot.value.copy(
            ambiguousAppOptions = emptyList(),
            playStoreOffer = null,
            missingPermission = null
        )
    }
}

object IntentUnderstanding {

    data class UnderstandingResult(
        val steps: List<TaskStep> = emptyList(),
        val clarificationQuestion: String? = null,
        val requiresComplexAiCollaboration: Boolean = false
    )

    private val clauseSeparators = Regex("""\s+(?:and\s+then|then|and|তারপর|এবং|फिर|और|ثم|y\s+luego)\s+""", RegexOption.IGNORE_CASE)

    fun analyze(rawCommand: String, aiOrchestrator: AiOrchestrator): UnderstandingResult {
        val trimmed = rawCommand.trim()
        val lower = trimmed.lowercase()

        // 1. Check for missing essential parameters that require clarification
        val clarification = detectMissingParameters(trimmed, lower)
        if (clarification != null) {
            return UnderstandingResult(clarificationQuestion = clarification)
        }

        // 2. Split into candidate clauses ONLY if multiple actionable segments exist
        val rawClauses = splitActionableClauses(trimmed)
        if (rawClauses.size > 1) {
            val mappedSteps = rawClauses.mapIndexedNotNull { idx, clause ->
                mapSingleActionableClause("step_${idx + 1}", clause, aiOrchestrator)
            }
            if (mappedSteps.size == rawClauses.size && mappedSteps.isNotEmpty()) {
                return UnderstandingResult(steps = mappedSteps)
            }
        }

        // 3. Single actionable clause
        val singleStep = mapSingleActionableClause("step_1", trimmed, aiOrchestrator)
        if (singleStep != null) {
            return UnderstandingResult(steps = listOf(singleStep))
        }

        // 4. Complex natural-language multi-step / task intent needing Multi-AI collaboration
        val looksLikeDeviceOrWorkflowTask = isComplexTaskRequest(lower)
        return UnderstandingResult(
            steps = emptyList(),
            requiresComplexAiCollaboration = looksLikeDeviceOrWorkflowTask
        )
    }

    private fun detectMissingParameters(trimmed: String, lower: String): String? {
        return when {
            lower == "open" || lower == "launch" || lower == "খোলো" || lower == "खोलो" || lower == "abrir" ->
                "Which app would you like me to open? (For example: YouTube, Settings, WhatsApp, or Camera)"
            lower == "call" || lower == "dial" ->
                "Who would you like to call, or what phone number should I dial?"
            lower == "tap" ->
                "Which button or item on the screen should I tap?"
            lower == "type" ->
                "What text would you like me to type into the active field?"
            lower == "search youtube" || lower == "search on youtube" || lower == "youtube search" ->
                "What would you like me to search for on YouTube?"
            lower == "set volume" || lower == "change volume" || lower == "volume" ->
                "What volume level would you like (for example: volume up, volume down, mute, or 60%)?"
            else -> null
        }
    }

    private fun splitActionableClauses(trimmed: String): List<String> {
        val parts = trimmed.split(clauseSeparators).map { it.trim().trimEnd('.', '!', ',') }.filter { it.isNotBlank() }
        if (parts.size <= 1) return listOf(trimmed)
        return parts
    }

    fun mapSingleActionableClause(
        stepId: String,
        clause: String,
        aiOrchestrator: AiOrchestrator
    ): TaskStep? {
        val trimmed = clause.trim()
        val lower = trimmed.lowercase()

        // Explicit YouTube in-app search: "search youtube for X" / "search X on youtube"
        if ((lower.startsWith("search youtube for ") || lower.startsWith("search on youtube for ")) && trimmed.length > 18) {
            val query = trimmed.substringAfter(" for ").trim()
            if (query.isNotBlank()) {
                return TaskStep(
                    id = stepId,
                    description = "Search YouTube for \"$query\"",
                    channel = TaskExecutionChannel.ACCESSIBILITY_AUTOMATION,
                    commandToken = "app_op:com.google.android.youtube::search $query",
                    targetPackage = "com.google.android.youtube"
                )
            }
        }
        if (lower.startsWith("search ") && lower.endsWith(" on youtube")) {
            val query = trimmed.removePrefix("search ").removePrefix("Search ")
                .replace(Regex("""\s+on youtube$""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (query.isNotBlank()) {
                return TaskStep(
                    id = stepId,
                    description = "Search YouTube for \"$query\"",
                    channel = TaskExecutionChannel.ACCESSIBILITY_AUTOMATION,
                    commandToken = "app_op:com.google.android.youtube::search $query",
                    targetPackage = "com.google.android.youtube"
                )
            }
        }

        // Accessibility app-level or UI operations
        if (lower == "go back" || lower == "navigate back" || lower == "পছনে যাও" || lower == "वापस जाओ" || lower == "volver" ||
            lower == "go home" || lower == "হোমে যাও" || lower == "होम जाओ" || lower == "ir al inicio" ||
            lower == "scroll down" || lower.contains("নিচে স্ক্রল") || lower.contains("नीचे स्क्रॉल") ||
            lower.contains("مرر لأسفل") || lower.contains("desplazar abajo") ||
            lower == "scroll up" || lower.contains("উপরে স্ক্রল") || lower.contains("ऊपर स्क्रॉल") ||
            lower.contains("مرر لأعلى") || lower.contains("desplazar arriba") ||
            lower == "open notifications" || lower == "open quick settings" || lower == "open recents" ||
            lower == "open menu" || lower.startsWith("tap ") || lower.startsWith("type ")
        ) {
            return TaskStep(
                id = stepId,
                description = "UI Automation: $trimmed",
                channel = TaskExecutionChannel.ACCESSIBILITY_AUTOMATION,
                commandToken = "app_op:current::$trimmed"
            )
        }

        // Calculator math offline
        if (aiOrchestrator.evaluateOfflineMath(trimmed) != null) {
            return TaskStep(
                id = stepId,
                description = "Local calculation: $trimmed",
                channel = TaskExecutionChannel.LOCAL_OFFLINE,
                commandToken = "math::$trimmed"
            )
        }

        // Sensitive confirmation-gated Android actions (Call, SMS, Share)
        if (lower.startsWith("call ") || lower.startsWith("dial ") ||
            lower.startsWith("send message") || lower.startsWith("compose message") ||
            lower.startsWith("prepare a message") || lower.startsWith("prepare message") ||
            lower.startsWith("share ")
        ) {
            return TaskStep(
                id = stepId,
                description = "Confirmed action: $trimmed",
                channel = TaskExecutionChannel.ANDROID_CONFIRMED_ACTION,
                commandToken = trimmed,
                requiresConfirmation = true,
                confirmationReason = "Requires user confirmation before proceeding."
            )
        }

        // Flashlight, Volume, Brightness, Battery, Time, Device info, Media, Open Calculator
        val isLocalControl = lower.contains("flashlight") || lower.contains("torch") ||
            lower.contains("টর্চ") || lower.contains("ফ্ল্যাশলাইট") || lower.contains("टॉर्च") || lower.contains("الكشاف") || lower.contains("linterna") ||
            lower.contains("volume") || lower.contains("ভলিউম") || lower.contains("वॉल्यूम") || lower.contains("الصوت") || lower.contains("volumen") ||
            lower == "mute" || lower.contains("মিউট") ||
            lower.contains("brightness") || lower.contains("ব্রাইটনেস") || lower.contains("ब्राइटनेस") || lower.contains("السطوع") || lower.contains("brillo") ||
            lower.contains("battery") || lower.contains("ব্যাটারি") || lower.contains("बैटरी") || lower.contains("البطارية") || lower.contains("batería") ||
            lower.contains("device info") || lower.contains("phone info") ||
            lower == "time" || lower.contains("what time") || lower.contains("current time") ||
            lower.contains("what is the date") || lower.contains("today's date") ||
            lower.contains("কয়টা বাজে") || lower.contains("কয়টা বাজে") || lower.contains("क्या समय") || lower.contains("كم الساعة") || lower.contains("qué hora") ||
            lower.contains("pause music") || lower.contains("play music") || lower.contains("next track") ||
            lower.contains("next song") || lower.contains("previous track") || lower.contains("stop music") ||
            lower.contains("calculator") || lower.contains("ক্যালকুলেটর") || lower.contains("कैलकुलेटर") || lower.contains("calculadora")

        if (isLocalControl) {
            return TaskStep(
                id = stepId,
                description = "Device control: $trimmed",
                channel = TaskExecutionChannel.LOCAL_OFFLINE,
                commandToken = trimmed
            )
        }

        // Explicit app launch: "open <app>" / "launch <app>"
        val isLaunchVerb = lower.startsWith("launch ")
        val openTarget = when {
            lower.startsWith("open ") -> trimmed.substringAfter("open ").trim()
            lower.startsWith("launch ") -> trimmed.substringAfter("launch ").trim()
            lower.startsWith("খোলো ") -> trimmed.substringAfter("খোলো ").trim()
            lower.startsWith("खोलो ") -> trimmed.substringAfter("खोलो ").trim()
            lower.startsWith("افتح ") -> trimmed.substringAfter("افتح ").trim()
            lower.startsWith("abrir ") -> trimmed.substringAfter("abrir ").trim()
            else -> null
        }
        if (!openTarget.isNullOrBlank() && !trimmed.contains("?")) {
            val wordCount = openTarget.split(Regex("\\s+")).size
            val isConversationalPrefix = openTarget.lowercase().let {
                it.startsWith("up ") || it.startsWith("a ") || it.startsWith("an ") || it.startsWith("the door") ||
                    it.startsWith("to ") || it.startsWith("for ")
            }
            val matchesCatalog = AppAliasCatalog.findAlias(openTarget) != null ||
                openTarget.lowercase().contains("settings")
            if (!isConversationalPrefix && (isLaunchVerb || wordCount <= 2 || matchesCatalog)) {
                return TaskStep(
                    id = stepId,
                    description = "Open app: $openTarget",
                    channel = TaskExecutionChannel.APP_LAUNCHER,
                    commandToken = "open $openTarget"
                )
            }
        }

        // Implicit in-app search after opening app in compound command (e.g. "Open YouTube and search relaxing jazz")
        if (lower.startsWith("search ")) {
            val query = trimmed.substringAfter(" ").trim()
            return TaskStep(
                id = stepId,
                description = "Search inside app for \"$query\"",
                channel = TaskExecutionChannel.ACCESSIBILITY_AUTOMATION,
                commandToken = "app_op:current::search $query"
            )
        }

        return null
    }

    private fun isComplexTaskRequest(lower: String): Boolean {
        val actionVerbs = listOf(
            "turn on", "turn off", "open ", "launch ", "adjust ", "set ", "mute",
            "prepare ", "help me ", "do ", "automate ", "scroll ", "click ", "tap "
        )
        val hasActionCue = actionVerbs.any { lower.contains(it) }
        val hasMultiCue = lower.contains(" and ") || lower.contains(" then ") || lower.contains("prepare my phone")
        return hasActionCue && hasMultiCue
    }
}

class OfflineCommandHandler(
    private val deviceManager: DeviceControlManager,
    private val aiOrchestrator: AiOrchestrator
) {
    fun execute(step: TaskStep): StepExecutionRecord {
        val cmd = step.commandToken
        if (cmd.startsWith("math::")) {
            val expr = cmd.removePrefix("math::")
            val mathRes = aiOrchestrator.evaluateOfflineMath(expr)
            return if (mathRes != null) {
                StepExecutionRecord(
                    stepId = step.id,
                    description = step.description,
                    channel = TaskExecutionChannel.LOCAL_OFFLINE,
                    succeeded = true,
                    verified = true,
                    detail = mathRes
                )
            } else {
                StepExecutionRecord(
                    stepId = step.id,
                    description = step.description,
                    channel = TaskExecutionChannel.LOCAL_OFFLINE,
                    succeeded = false,
                    verified = false,
                    detail = "Could not evaluate math expression locally."
                )
            }
        }

        val localRes = deviceManager.tryHandleLocalDeviceCommand(cmd) { act ->
            TouchAiAccessibilityService.runSafeAction(act)
        }
        return StepExecutionRecord(
            stepId = step.id,
            description = step.description,
            channel = TaskExecutionChannel.LOCAL_OFFLINE,
            succeeded = localRes.handled,
            verified = localRes.handled && localRes.verified,
            detail = localRes.replyText.ifBlank { "Unsupported offline device operation." }
        )
    }
}

class OnlineAIHandler(
    private val aiOrchestrator: AiOrchestrator
) {
    /**
     * Multi-AI Collaboration Step 3-6:
     * Sends minimal task + capability context to an authorized online AI provider,
     * validates the returned step tokens through SecurityPolicyEngine & IntentUnderstanding,
     * and never permits arbitrary untrusted execution.
     */
    suspend fun collaborateToPlanTask(
        userCommand: String,
        settings: AssistantSettings,
        capabilities: SystemCapabilitySnapshot
    ): TaskPlan? {
        if (!capabilities.isOnline || capabilities.configuredOnlineProviders.isEmpty()) {
            return null
        }

        val plannerPrompt = """
            You are assisting Touch AI's Main Task Controller to break a user's Android task into SAFE, supported atomic actions.
            Device capabilities: ${capabilities.summarizeForPlanner()}
            Allowed command lines (use ONLY these exact formats, max 4 lines):
            - ACTION: turn on flashlight
            - ACTION: turn off flashlight
            - ACTION: check battery
            - ACTION: what time is it
            - ACTION: volume up | volume down | mute volume | set volume to <0 to 100>%
            - ACTION: open <app name>
            - ACTION: scroll down | scroll up | go back | go home
            - ACTION: calculate <math expression>

            If the task cannot be performed safely or needs conversational advice instead, output:
            ACTION: NONE

            User request: ${aiOrchestrator.stripSensitiveSecrets(userCommand)}
        """.trimIndent()

        val events = aiOrchestrator.streamChatReply(
            userPrompt = plannerPrompt,
            historyMessages = emptyList(),
            settings = settings,
            memories = emptyList(),
            isOnline = true,
            allowLocalMathShortcut = false
        ).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>().firstOrNull() ?: return null
        val suggestedLines = completed.fullText
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("ACTION:", ignoreCase = true) }
            .map { it.substringAfter(":").trim() }
            .filter { it.isNotBlank() && !it.equals("NONE", ignoreCase = true) }
            .take(8)
            .toList()

        if (suggestedLines.isEmpty()) return null

        val validatedSteps = mutableListOf<TaskStep>()
        for ((index, line) in suggestedLines.withIndex()) {
            // STEP 5: Evaluate safety, non-destructive rules, and Android compatibility
            val policy = SecurityPolicyEngine.sanitizeExternalAiSuggestedAction(
                action = line,
                isDeviceLocked = capabilities.isDeviceLocked,
                allowLockScreenSafeCommands = settings.lockScreenAssistanceEnabled
            )
            if (policy !is CommandPolicyResult.Allowed) continue

            val mapped = IntentUnderstanding.mapSingleActionableClause(
                stepId = "collab_${index + 1}",
                clause = line,
                aiOrchestrator = aiOrchestrator
            ) ?: continue
            validatedSteps.add(mapped)
            if (validatedSteps.size >= 4) break
        }

        if (validatedSteps.isEmpty()) return null

        return TaskPlan(
            taskId = UUID.randomUUID().toString(),
            rawCommand = userCommand,
            steps = validatedSteps,
            collaboratedWithProvider = completed.providerLabel
        )
    }
}

class ActionResultVerifier(
    private val deviceManager: DeviceControlManager
) {
    fun verifyDeviceStateAfterStep(step: TaskStep, record: StepExecutionRecord): StepExecutionRecord {
        if (!record.succeeded) return record
        val cmd = step.commandToken.lowercase()
        val verified = when {
            cmd.contains("flashlight") || cmd.contains("torch") -> {
                val tel = deviceManager.readTelemetry()
                val expectedOn = cmd.contains(" on") || cmd.contains("turn on") || cmd.contains("চালু") || cmd.contains("تشغيل") || cmd.contains("encender")
                val expectedOff = cmd.contains(" off") || cmd.contains("turn off") || cmd.contains("বন্ধ") || cmd.contains("اطفاء") || cmd.contains("apagar")
                when {
                    expectedOn -> tel.flashlightOn || record.verified
                    expectedOff -> !tel.flashlightOn || record.verified
                    else -> record.verified
                }
            }
            cmd.contains("volume") -> {
                val tel = deviceManager.readTelemetry()
                if (cmd.contains("mute")) tel.mediaVolume == 0 else record.verified
            }
            else -> record.verified
        }
        return record.copy(verified = verified)
    }
}

class MainTaskAiExecutionResult(
    val handledDirectly: Boolean,
    val finalLifecycle: TaskLifecycleState,
    val replyText: String = "",
    val providerBadge: String = "Main Task AI",
    val pendingConfirmation: PendingDeviceConfirmation? = null,
    val ambiguousOptions: List<AmbiguousAppOption> = emptyList(),
    val playStoreOffer: PlayStoreInstallOffer? = null,
    val missingPermission: MissingPermissionNotice? = null
)

class MainTaskAiEngine(
    private val context: Context,
    private val deviceManager: DeviceControlManager,
    private val aiOrchestrator: AiOrchestrator,
    private val appLauncher: UniversalAppLauncher = UniversalAppLauncher(context),
    private val appAutomationEngine: AppAutomationEngine = AppAutomationEngine()
) {
    val taskStateManager = TaskStateManager()
    val capabilityRegistry = CapabilityRegistry(context, deviceManager, aiOrchestrator)
    private val offlineHandler = OfflineCommandHandler(deviceManager, aiOrchestrator)
    private val onlineAiHandler = OnlineAIHandler(aiOrchestrator)
    private val verifier = ActionResultVerifier(deviceManager)

    suspend fun processCommand(
        rawCommand: String,
        settings: AssistantSettings,
        isDeviceLocked: Boolean
    ): MainTaskAiExecutionResult {
        val taskId = UUID.randomUUID().toString()

        if (!taskStateManager.tryAcquireExecution(rawCommand)) {
            return MainTaskAiExecutionResult(
                handledDirectly = true,
                finalLifecycle = TaskLifecycleState.CANCELLED,
                replyText = "This exact task is already running. Wait a moment or tap Stop first."
            )
        }

        taskStateManager.update {
            MainTaskSnapshot(
                taskId = taskId,
                commandPreview = rawCommand.take(72),
                lifecycle = TaskLifecycleState.UNDERSTANDING,
                progressMessage = "Understanding request..."
            )
        }

        // Security / Non-Destructive & Lock-Screen enforcement FIRST
        val policy = SecurityPolicyEngine.evaluateCommand(
            rawCommand = rawCommand,
            isDeviceCurrentlyLocked = isDeviceLocked,
            allowLockScreenSafeCommands = settings.lockScreenAssistanceEnabled
        )
        when (policy) {
            is CommandPolicyResult.BlockedDestructive -> {
                taskStateManager.update {
                    it.copy(lifecycle = TaskLifecycleState.FAILED, progressMessage = policy.reason)
                }
                return MainTaskAiExecutionResult(
                    handledDirectly = true,
                    finalLifecycle = TaskLifecycleState.FAILED,
                    replyText = policy.reason,
                    providerBadge = "Security Policy Engine"
                )
            }
            is CommandPolicyResult.BlockedLockScreen -> {
                taskStateManager.update {
                    it.copy(lifecycle = TaskLifecycleState.FAILED, progressMessage = policy.reason)
                }
                return MainTaskAiExecutionResult(
                    handledDirectly = true,
                    finalLifecycle = TaskLifecycleState.FAILED,
                    replyText = policy.reason,
                    providerBadge = "Lock-Screen Security"
                )
            }
            is CommandPolicyResult.RequiresConfirmation, CommandPolicyResult.Allowed -> Unit
        }

        val capabilities = capabilityRegistry.inspect(settings, isDeviceLocked)

        // STEP 1-2: Main Task AI IntentUnderstanding
        val understanding = IntentUnderstanding.analyze(rawCommand, aiOrchestrator)
        if (understanding.clarificationQuestion != null) {
            taskStateManager.update {
                it.copy(
                    lifecycle = TaskLifecycleState.WAITING_FOR_CONFIRMATION,
                    progressMessage = understanding.clarificationQuestion
                )
            }
            return MainTaskAiExecutionResult(
                handledDirectly = true,
                finalLifecycle = TaskLifecycleState.WAITING_FOR_CONFIRMATION,
                replyText = understanding.clarificationQuestion,
                providerBadge = "Main Task AI"
            )
        }

        taskStateManager.update {
            it.copy(lifecycle = TaskLifecycleState.PLANNING, progressMessage = "Planning safe execution...")
        }

        var plan = TaskPlan(
            taskId = taskId,
            rawCommand = rawCommand,
            steps = understanding.steps
        )

        // STEP 3-6: Multi-AI Collaboration if complex task wasn't deterministically mapped locally
        if (plan.steps.isEmpty() && understanding.requiresComplexAiCollaboration) {
            val collabPlan = try {
                onlineAiHandler.collaborateToPlanTask(rawCommand, settings, capabilities)
            } catch (_: Exception) {
                null
            }
            if (collabPlan != null) {
                plan = collabPlan.copy(taskId = taskId)
            }
        }

        // If still empty, delegate to normal AI reasoning / online search pipeline in ViewModel
        if (plan.steps.isEmpty()) {
            taskStateManager.update {
                it.copy(
                    lifecycle = TaskLifecycleState.IDLE,
                    progressMessage = "Routing to conversational AI..."
                )
            }
            return MainTaskAiExecutionResult(
                handledDirectly = false,
                finalLifecycle = TaskLifecycleState.IDLE
            )
        }

        // STEP 7: Execute planned steps cleanly via AndroidActionExecutor & AppAutomationEngine
        taskStateManager.update {
            it.copy(
                lifecycle = TaskLifecycleState.EXECUTING,
                totalSteps = plan.steps.size,
                collaboratedProvider = plan.collaboratedWithProvider,
                progressMessage = "Executing ${plan.steps.size} step(s)..."
            )
        }

        val stepRecords = mutableListOf<StepExecutionRecord>()
        var pendingConfirmation: PendingDeviceConfirmation? = null
        var ambiguousOptions: List<AmbiguousAppOption> = emptyList()
        var playStoreOffer: PlayStoreInstallOffer? = null
        var missingPerm: MissingPermissionNotice? = null
        var lastTargetAppPkg: String? = null
        var cancelledByUser = false

        for ((idx, step) in plan.steps.withIndex()) {
            if (taskStateManager.snapshot.value.lifecycle == TaskLifecycleState.CANCELLED) {
                cancelledByUser = true
                break
            }

            // Pre-step permission/capability check
            val missing = PermissionChecker.checkMissingPermissionForStep(step, capabilities)
            if (missing != null) {
                missingPerm = missing
                stepRecords.add(
                    StepExecutionRecord(
                        stepId = step.id,
                        description = step.description,
                        channel = step.channel,
                        succeeded = false,
                        verified = false,
                        detail = missing.message
                    )
                )
                taskStateManager.update {
                    it.copy(
                        lifecycle = TaskLifecycleState.WAITING_FOR_PERMISSION,
                        progressMessage = missing.message,
                        missingPermission = missing,
                        stepRecords = stepRecords.toList()
                    )
                }
                return MainTaskAiExecutionResult(
                    handledDirectly = true,
                    finalLifecycle = TaskLifecycleState.WAITING_FOR_PERMISSION,
                    replyText = missing.message,
                    providerBadge = "Permission Checker",
                    missingPermission = missing
                )
            }

            taskStateManager.update {
                it.copy(
                    lifecycle = TaskLifecycleState.EXECUTING,
                    activeStepIndex = idx + 1,
                    progressMessage = "Step ${idx + 1}/${plan.steps.size}: ${step.description}"
                )
            }

            val rawRecord = when (step.channel) {
                TaskExecutionChannel.LOCAL_OFFLINE -> offlineHandler.execute(step)

                TaskExecutionChannel.APP_LAUNCHER -> {
                    val target = step.commandToken.removePrefix("open ").trim()
                    val outcome = appLauncher.launchApp(target)
                    if (outcome.launched && outcome.resolution is AppLaunchResolution.ExactMatch) {
                        lastTargetAppPkg = outcome.resolution.app.packageName
                        if (idx < plan.steps.lastIndex) {
                            delay(650L) // allow target app window to come to foreground before next automation step
                        }
                    }
                    if (outcome.ambiguousOptions.isNotEmpty()) {
                        ambiguousOptions = outcome.ambiguousOptions
                    }
                    if (outcome.playStoreOffer != null) {
                        playStoreOffer = outcome.playStoreOffer
                    }
                    StepExecutionRecord(
                        stepId = step.id,
                        description = step.description,
                        channel = step.channel,
                        succeeded = outcome.launched,
                        verified = outcome.verified,
                        detail = outcome.message
                    )
                }

                TaskExecutionChannel.ACCESSIBILITY_AUTOMATION -> {
                    val payload = step.commandToken.removePrefix("app_op:")
                    val targetPkgHint = payload.substringBefore("::", "").takeUnless { it == "current" }
                        ?: lastTargetAppPkg
                    val op = payload.substringAfter("::", payload)
                    val report = appAutomationEngine.executeOperation(
                        operation = op,
                        expectedPackage = targetPkgHint
                    )
                    if (report.cancelledByUser) cancelledByUser = true
                    StepExecutionRecord(
                        stepId = step.id,
                        description = step.description,
                        channel = step.channel,
                        succeeded = report.completed,
                        verified = report.completed,
                        detail = report.finalMessage
                    )
                }

                TaskExecutionChannel.ANDROID_CONFIRMED_ACTION -> {
                    val localRes = deviceManager.tryHandleLocalDeviceCommand(step.commandToken) { act ->
                        TouchAiAccessibilityService.runSafeAction(act)
                    }
                    pendingConfirmation = localRes.pendingConfirmation
                    StepExecutionRecord(
                        stepId = step.id,
                        description = step.description,
                        channel = step.channel,
                        succeeded = localRes.handled,
                        verified = localRes.pendingConfirmation != null,
                        detail = localRes.replyText
                    )
                }

                TaskExecutionChannel.ONLINE_SEARCH,
                TaskExecutionChannel.ONLINE_AI_REASONING,
                TaskExecutionChannel.ONLINE_AI_COLLABORATION -> {
                    StepExecutionRecord(
                        stepId = step.id,
                        description = step.description,
                        channel = step.channel,
                        succeeded = false,
                        verified = false,
                        detail = "Delegated to online provider."
                    )
                }
            }

            taskStateManager.update {
                it.copy(lifecycle = TaskLifecycleState.VERIFYING, progressMessage = "Verifying step ${idx + 1}...")
            }
            val verifiedRecord = verifier.verifyDeviceStateAfterStep(step, rawRecord)
            stepRecords.add(verifiedRecord)
            if (cancelledByUser) break
            if (!verifiedRecord.succeeded && step.channel == TaskExecutionChannel.APP_LAUNCHER && (ambiguousOptions.isNotEmpty() || playStoreOffer != null)) {
                break
            }
        }

        // STEP 8: Honest final lifecycle verification
        val succeededCount = stepRecords.count { it.succeeded }
        val finalLifecycle = when {
            cancelledByUser -> TaskLifecycleState.CANCELLED
            pendingConfirmation != null || ambiguousOptions.isNotEmpty() -> TaskLifecycleState.WAITING_FOR_CONFIRMATION
            succeededCount == stepRecords.size && stepRecords.isNotEmpty() -> TaskLifecycleState.COMPLETED
            succeededCount > 0 -> TaskLifecycleState.PARTIALLY_COMPLETED
            else -> TaskLifecycleState.FAILED
        }

        val providerTag = buildString {
            append(
                if (plan.collaboratedWithProvider != null) {
                    "Main Task AI + ${plan.collaboratedWithProvider}"
                } else {
                    when (plan.steps.first().channel) {
                        TaskExecutionChannel.LOCAL_OFFLINE ->
                            if (plan.steps.first().commandToken.startsWith("math::")) "Local Calculator Engine" else "Android Device Control"
                        TaskExecutionChannel.APP_LAUNCHER -> "Universal App Launcher"
                        TaskExecutionChannel.ACCESSIBILITY_AUTOMATION -> "Accessibility Automation"
                        else -> "Main Task AI"
                    }
                }
            )
        }

        val summaryReply = if (stepRecords.size == 1) {
            stepRecords.first().detail
        } else {
            val prefix = if (plan.collaboratedWithProvider != null) {
                "Planned with ${plan.collaboratedWithProvider}:\n"
            } else ""
            prefix + stepRecords.joinToString("\n") { rec ->
                val icon = if (rec.verified) "✓" else if (rec.succeeded) "•" else "✗"
                "$icon ${rec.detail}"
            }
        }

        taskStateManager.update {
            it.copy(
                lifecycle = finalLifecycle,
                progressMessage = summaryReply.lines().firstOrNull().orEmpty(),
                stepRecords = stepRecords,
                ambiguousAppOptions = ambiguousOptions,
                playStoreOffer = playStoreOffer,
                missingPermission = missingPerm
            )
        }

        return MainTaskAiExecutionResult(
            handledDirectly = true,
            finalLifecycle = finalLifecycle,
            replyText = summaryReply,
            providerBadge = providerTag,
            pendingConfirmation = pendingConfirmation,
            ambiguousOptions = ambiguousOptions,
            playStoreOffer = playStoreOffer,
            missingPermission = missingPerm
        )
    }

    fun cancelActiveTask(reason: String = "Stopped by user.") {
        TouchAiAccessibilityService.cancelAutomation(reason)
        taskStateManager.cancel(reason)
    }

    fun clearInteractivePrompts() {
        taskStateManager.clearTransientPrompts()
    }
}
