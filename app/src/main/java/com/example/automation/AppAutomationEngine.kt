package com.example.automation

import com.example.security.SecurityPolicyEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

data class AppHandlerDescriptor(
    val id: String,
    val appName: String,
    val packages: Set<String>,
    val supportedOperations: List<String>
)

data class AppAutomationPlanResult(
    val supported: Boolean,
    val handlerName: String,
    val plannedCommands: List<String>,
    val unsupportedReason: String = ""
)

data class AppAutomationExecutionReport(
    val completed: Boolean,
    val partiallyCompleted: Boolean,
    val cancelledByUser: Boolean,
    val blockedBySecurity: Boolean,
    val handlerUsed: String,
    val foregroundPackage: String,
    val stepLogs: List<String>,
    val finalMessage: String
)

interface AppAutomationHandler {
    val descriptor: AppHandlerDescriptor
    fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult
}

class YouTubeAppHandler : AppAutomationHandler {
    override val descriptor = AppHandlerDescriptor(
        id = "youtube_handler",
        appName = "YouTube",
        packages = setOf("com.google.android.youtube"),
        supportedOperations = listOf(
            "Search videos (e.g. search relaxing music)",
            "Open Subscriptions / Shorts / Library",
            "Scroll feed down/up",
            "Navigate Back"
        )
    )

    override fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult {
        val lower = operation.lowercase().trim()
        return when {
            lower.startsWith("search ") -> {
                val query = operation.substringAfter(" ").trim()
                if (query.isBlank()) {
                    AppAutomationPlanResult(false, descriptor.appName, emptyList(), "Please specify what you want to search on YouTube.")
                } else {
                    AppAutomationPlanResult(
                        supported = true,
                        handlerName = descriptor.appName,
                        plannedCommands = listOf("tap Search", "type $query", "submit_search")
                    )
                }
            }
            lower.contains("subscription") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Subscriptions"))
            lower.contains("shorts") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Shorts"))
            lower.contains("library") || lower.contains("you") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap You"))
            lower.contains("scroll down") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll down"))
            lower.contains("scroll up") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll up"))
            lower.contains("back") -> AppAutomationPlanResult(true, descriptor.appName, listOf("go back"))
            else -> AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "YouTube handler supports Search, Subscriptions, Shorts, Scroll, and Back. '$operation' is unsupported or hidden by the app layout."
            )
        }
    }
}

class SettingsAppHandler : AppAutomationHandler {
    override val descriptor = AppHandlerDescriptor(
        id = "android_settings_handler",
        appName = "Android Settings",
        packages = setOf("com.android.settings"),
        supportedOperations = listOf(
            "Open Wi-Fi / Network & internet / Bluetooth / Display / Battery / Apps",
            "Search settings",
            "Scroll settings list / Go Back"
        )
    )

    override fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult {
        val lower = operation.lowercase().trim()
        return when {
            lower.startsWith("search ") -> {
                val query = operation.substringAfter(" ").trim()
                AppAutomationPlanResult(true, descriptor.appName, listOf("tap Search settings", "type $query", "submit_search"))
            }
            lower.contains("wifi") || lower.contains("wi-fi") -> {
                val hasInternet = visibleElements.any { it.bestLabel.contains("Network", ignoreCase = true) || it.bestLabel.contains("Wi-Fi", ignoreCase = true) }
                val target = if (visibleElements.any { it.bestLabel.equals("Wi-Fi", ignoreCase = true) }) "tap Wi-Fi" else if (hasInternet) "tap Network & internet" else "tap Wi-Fi"
                AppAutomationPlanResult(true, descriptor.appName, listOf(target))
            }
            lower.contains("bluetooth") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Connected devices"))
            lower.contains("display") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Display"))
            lower.contains("battery") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Battery"))
            lower.contains("apps") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Apps"))
            lower.contains("scroll down") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll down"))
            lower.contains("scroll up") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll up"))
            lower.contains("back") -> AppAutomationPlanResult(true, descriptor.appName, listOf("go back"))
            else -> AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "Android Settings handler does not recognize '$operation'. Try Wi-Fi, Display, Battery, Search, Scroll, or Back."
            )
        }
    }
}

class BrowserAppHandler : AppAutomationHandler {
    override val descriptor = AppHandlerDescriptor(
        id = "browser_handler",
        appName = "Web Browser",
        packages = setOf(
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.sec.android.app.sbrowser",
            "com.microsoft.emmx",
            "com.brave.browser"
        ),
        supportedOperations = listOf(
            "Search or enter web query in address bar",
            "Open New tab",
            "Scroll page / Go Back"
        )
    )

    override fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult {
        val lower = operation.lowercase().trim()
        return when {
            lower.startsWith("search ") -> {
                val query = operation.substringAfter(" ").trim()
                if (query.isBlank()) {
                    AppAutomationPlanResult(false, descriptor.appName, emptyList(), "Please specify a search query for the browser.")
                } else {
                    AppAutomationPlanResult(true, descriptor.appName, listOf("tap Search or type", "type $query", "submit_search"))
                }
            }
            lower.contains("new tab") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap New tab"))
            lower.contains("scroll down") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll down"))
            lower.contains("scroll up") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll up"))
            lower.contains("back") -> AppAutomationPlanResult(true, descriptor.appName, listOf("go back"))
            else -> AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "Browser handler supports Search, New Tab, Scroll, and Back."
            )
        }
    }
}

class WhatsAppSafeNavHandler : AppAutomationHandler {
    override val descriptor = AppHandlerDescriptor(
        id = "whatsapp_safe_handler",
        appName = "WhatsApp (Read-Safe Navigation)",
        packages = setOf("com.whatsapp", "com.whatsapp.w4b"),
        supportedOperations = listOf(
            "Open Chats / Updates / Calls tab",
            "Search conversations (without auto-sending)",
            "Scroll / Go Back"
        )
    )

    override fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult {
        val lower = operation.lowercase().trim()
        if (lower.contains("delete") || lower.contains("clear") || lower.contains("send ")) {
            return AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "WhatsApp safety rule: Touch AI never deletes chats/media or auto-sends WhatsApp messages."
            )
        }
        return when {
            lower.startsWith("search ") -> {
                val q = operation.substringAfter(" ").trim()
                AppAutomationPlanResult(true, descriptor.appName, listOf("tap Search", "type $q"))
            }
            lower.contains("chats") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Chats"))
            lower.contains("updates") || lower.contains("status") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Updates"))
            lower.contains("calls") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap Calls"))
            lower.contains("scroll down") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll down"))
            lower.contains("scroll up") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll up"))
            lower.contains("back") -> AppAutomationPlanResult(true, descriptor.appName, listOf("go back"))
            else -> AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "WhatsApp handler supports read-safe Chats, Search, Scroll, and Back only."
            )
        }
    }
}

class GenericAccessibleAppHandler : AppAutomationHandler {
    override val descriptor = AppHandlerDescriptor(
        id = "generic_accessible_handler",
        appName = "General Accessible UI",
        packages = emptySet(),
        supportedOperations = listOf(
            "Tap visible labeled button",
            "Type into focused/visible non-password field",
            "Scroll down / up",
            "Go Back / Home / Notifications / Menu"
        )
    )

    override fun planCommands(operation: String, visibleElements: List<AccessibleUiElement>): AppAutomationPlanResult {
        val trimmed = operation.trim()
        val lower = trimmed.lowercase()
        return when {
            lower == "go back" || lower == "back" -> AppAutomationPlanResult(true, descriptor.appName, listOf("go back"))
            lower == "go home" || lower == "home" -> AppAutomationPlanResult(true, descriptor.appName, listOf("go home"))
            lower.contains("scroll down") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll down"))
            lower.contains("scroll up") -> AppAutomationPlanResult(true, descriptor.appName, listOf("scroll up"))
            lower.contains("open menu") -> AppAutomationPlanResult(true, descriptor.appName, listOf("tap More options"))
            lower.contains("open notifications") -> AppAutomationPlanResult(true, descriptor.appName, listOf("open notifications"))
            lower.startsWith("tap ") -> {
                val target = trimmed.substringAfter("tap ").trim()
                if (SecurityPolicyEngine.isAutomationTargetProtected(target)) {
                    AppAutomationPlanResult(false, descriptor.appName, emptyList(), "Blocked by security policy: protected UI element ($target).")
                } else {
                    AppAutomationPlanResult(true, descriptor.appName, listOf("tap $target"))
                }
            }
            lower.startsWith("type ") -> {
                val text = trimmed.substringAfter(" ").trim()
                AppAutomationPlanResult(true, descriptor.appName, listOf("type $text"))
            }
            else -> AppAutomationPlanResult(
                supported = false,
                handlerName = descriptor.appName,
                plannedCommands = emptyList(),
                unsupportedReason = "The current app either lacks a specialized automation handler or does not expose an accessible action for '$trimmed'."
            )
        }
    }
}

class AppAutomationEngine(
    private val foregroundPackageProvider: () -> String = { TouchAiAccessibilityService.getActiveForegroundPackage() },
    private val visibleElementsProvider: () -> List<AccessibleUiElement> = { TouchAiAccessibilityService.inspectCurrentScreenElements() },
    private val commandRunner: (String) -> AccessibilityActionResult = { cmd -> TouchAiAccessibilityService.runSafeActionDetailed(cmd) },
    private val isAutomationStillActive: () -> Boolean = { TouchAiAccessibilityService.automationState.value.isAutomationRunning },
    private val wasCancelledSince: (Long) -> Boolean = { TouchAiAccessibilityService.wasCancelledSince(it) },
    private val beginSession: (String) -> Unit = { desc -> TouchAiAccessibilityService.startGuidedAutomationPreview(desc) },
    private val endSession: (String) -> Unit = { reason -> TouchAiAccessibilityService.cancelAutomation(reason) }
) {
    private val specializedHandlers: List<AppAutomationHandler> = listOf(
        YouTubeAppHandler(),
        SettingsAppHandler(),
        BrowserAppHandler(),
        WhatsAppSafeNavHandler()
    )
    private val genericHandler = GenericAccessibleAppHandler()

    fun listSupportedHandlers(): List<AppHandlerDescriptor> =
        specializedHandlers.map { it.descriptor } + genericHandler.descriptor

    fun resolveHandler(packageName: String): AppAutomationHandler {
        return specializedHandlers.firstOrNull { packageName in it.descriptor.packages } ?: genericHandler
    }

    suspend fun executeOperation(
        operation: String,
        expectedPackage: String? = null,
        stepDelayMs: Long = 350L
    ): AppAutomationExecutionReport {
        val foregroundPkg = (expectedPackage?.takeIf { it.isNotBlank() } ?: foregroundPackageProvider()).trim()
        if (SecurityPolicyEngine.isProtectedSystemPackage(foregroundPkg)) {
            return AppAutomationExecutionReport(
                completed = false,
                partiallyCompleted = false,
                cancelledByUser = false,
                blockedBySecurity = true,
                handlerUsed = "Security Policy Gate",
                foregroundPackage = foregroundPkg,
                stepLogs = listOf("Blocked protected window ($foregroundPkg)."),
                finalMessage = "Blocked by security policy: Android permission/installer/authentication dialogs cannot be automated."
            )
        }

        val visibleElements = visibleElementsProvider()
        if (SecurityPolicyEngine.isSensitiveOrAuthScreen(visibleElements.map { it.bestLabel })) {
            return AppAutomationExecutionReport(
                completed = false,
                partiallyCompleted = false,
                cancelledByUser = false,
                blockedBySecurity = true,
                handlerUsed = "Security Policy Gate",
                foregroundPackage = foregroundPkg,
                stepLogs = listOf("Blocked sensitive PIN/password/payment UI."),
                finalMessage = "Stopped safely: password, PIN, biometric, or payment verification screen detected."
            )
        }

        val handler = resolveHandler(foregroundPkg)
        val plan = handler.planCommands(operation, visibleElements)
        if (!plan.supported || plan.plannedCommands.isEmpty()) {
            return AppAutomationExecutionReport(
                completed = false,
                partiallyCompleted = false,
                cancelledByUser = false,
                blockedBySecurity = plan.unsupportedReason.contains("security policy", ignoreCase = true) ||
                    plan.unsupportedReason.contains("safety rule", ignoreCase = true),
                handlerUsed = plan.handlerName,
                foregroundPackage = foregroundPkg,
                stepLogs = emptyList(),
                finalMessage = plan.unsupportedReason.ifBlank {
                    "Operation '$operation' is unsupported in ${plan.handlerName}."
                }
            )
        }

        val sessionStartMs = System.currentTimeMillis()
        beginSession("${plan.handlerName}: $operation")
        val logs = mutableListOf<String>()
        var succeededSteps = 0
        var cancelledByTouch = false
        var securityStopped = false

        for ((index, cmd) in plan.plannedCommands.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (!isAutomationStillActive() || wasCancelledSince(sessionStartMs)) {
                cancelledByTouch = true
                logs.add("Cancelled before step ${index + 1} ($cmd): user took control.")
                break
            }
            val result = commandRunner(cmd)
            logs.add("Step ${index + 1}/${plan.plannedCommands.size} ($cmd): ${result.statusMessage}")
            if (wasCancelledSince(sessionStartMs)) {
                cancelledByTouch = true
                break
            }
            if (result.blockedBySecurity) {
                securityStopped = true
                break
            }
            if (!result.executed) {
                break
            }
            succeededSteps++
            if (index < plan.plannedCommands.lastIndex && stepDelayMs > 0L) {
                beginSession("${plan.handlerName}: Step ${index + 2}/${plan.plannedCommands.size}")
                delay(stepDelayMs)
                if (wasCancelledSince(sessionStartMs)) {
                    cancelledByTouch = true
                    break
                }
            }
        }

        val allDone = !cancelledByTouch && !securityStopped && succeededSteps == plan.plannedCommands.size
        val partial = !cancelledByTouch && succeededSteps in 1 until plan.plannedCommands.size
        val finalMsg = when {
            cancelledByTouch -> "Automation stopped immediately because you touched the screen or tapped Stop."
            securityStopped -> logs.lastOrNull() ?: "Stopped by security policy."
            allDone -> "Verified ${plan.handlerName} action completed (${succeededSteps}/${plan.plannedCommands.size} steps)."
            partial -> "Partially completed (${succeededSteps}/${plan.plannedCommands.size} steps). Some UI elements were unavailable or changed layout."
            else -> logs.lastOrNull() ?: "Could not perform '$operation' — target UI element was not found or app restricts accessibility."
        }
        endSession(finalMsg)

        return AppAutomationExecutionReport(
            completed = allDone,
            partiallyCompleted = partial,
            cancelledByUser = cancelledByTouch,
            blockedBySecurity = securityStopped,
            handlerUsed = plan.handlerName,
            foregroundPackage = foregroundPkg,
            stepLogs = logs,
            finalMessage = finalMsg
        )
    }
}
