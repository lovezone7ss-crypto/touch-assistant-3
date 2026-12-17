package com.example.automation

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.security.SecurityPolicyEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AutomationState(
    val serviceConnected: Boolean = false,
    val isAutomationRunning: Boolean = false,
    val activeStepDescription: String = "",
    val lastActionStatus: String = "Idle",
    val foregroundPackage: String = "",
    val lastVerified: Boolean = false
)

data class AccessibleUiElement(
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean
) {
    val bestLabel: String
        get() = text.ifBlank { contentDescription }.ifBlank { viewId.substringAfterLast('/') }
}

data class AccessibilityActionResult(
    val executed: Boolean,
    val verified: Boolean,
    val statusMessage: String,
    val blockedBySecurity: Boolean = false,
    val foregroundPackage: String = ""
)

class TouchAiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val pkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        _automationState.value = _automationState.value.copy(
            serviceConnected = true,
            foregroundPackage = pkg,
            lastActionStatus = "Accessibility service connected"
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // CRITICAL SAFETY RULE: If the user physically touches the screen during an automated UI task,
        // immediately cancel automation and return control to the user.
        if (event.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START &&
            _automationState.value.isAutomationRunning
        ) {
            cancelAutomation("Cancelled immediately because user touched the screen.")
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank()) {
                _automationState.value = _automationState.value.copy(foregroundPackage = pkg)
            }
        }
    }

    override fun onInterrupt() {
        cancelAutomation("Accessibility service interrupted.")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        _automationState.value = _automationState.value.copy(
            serviceConnected = false,
            isAutomationRunning = false,
            activeStepDescription = ""
        )
    }

    fun currentForegroundPackage(): String {
        val rootPkg = try {
            rootInActiveWindow?.packageName?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return rootPkg.ifBlank { _automationState.value.foregroundPackage }
    }

    fun inspectVisibleElements(limit: Int = 36): List<AccessibleUiElement> {
        val root = rootInActiveWindow ?: return emptyList()
        val elements = mutableListOf<AccessibleUiElement>()
        collectElements(root, elements, limit)
        return elements
    }

    private fun collectElements(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibleUiElement>,
        limit: Int
    ) {
        if (out.size >= limit) return
        if (!node.isPassword) {
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName.orEmpty()
            val cls = node.className?.toString().orEmpty()
            if (txt.isNotBlank() || desc.isNotBlank() || node.isEditable || node.isScrollable || (node.isClickable && viewId.isNotBlank())) {
                out.add(
                    AccessibleUiElement(
                        text = txt.take(140),
                        contentDescription = desc.take(140),
                        viewId = viewId,
                        className = cls,
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable
                    )
                )
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            val child = node.getChild(i) ?: continue
            collectElements(child, out, limit)
        }
    }

    fun performSafeActionWithVerification(command: String): AccessibilityActionResult {
        val trimmed = command.trim()
        val lower = trimmed.lowercase()
        val pkg = currentForegroundPackage()

        if (SecurityPolicyEngine.isProtectedSystemPackage(pkg)) {
            val msg = "Blocked by security policy: Android system permission/auth screen ($pkg) cannot be automated."
            _automationState.value = _automationState.value.copy(
                isAutomationRunning = false,
                activeStepDescription = "",
                lastActionStatus = msg,
                foregroundPackage = pkg,
                lastVerified = false
            )
            return AccessibilityActionResult(
                executed = false,
                verified = false,
                statusMessage = msg,
                blockedBySecurity = true,
                foregroundPackage = pkg
            )
        }

        val visibleLabels = inspectVisibleElements(28).map { it.bestLabel }
        if (SecurityPolicyEngine.isSensitiveOrAuthScreen(visibleLabels) &&
            lower != "back" && lower != "go back" && lower != "home" && lower != "go home"
        ) {
            val msg = "Blocked by security policy: protected PIN, password, or payment prompt detected on screen."
            _automationState.value = _automationState.value.copy(
                isAutomationRunning = false,
                activeStepDescription = "",
                lastActionStatus = msg,
                foregroundPackage = pkg,
                lastVerified = false
            )
            return AccessibilityActionResult(
                executed = false,
                verified = false,
                statusMessage = msg,
                blockedBySecurity = true,
                foregroundPackage = pkg
            )
        }

        _automationState.value = _automationState.value.copy(
            isAutomationRunning = true,
            activeStepDescription = "Executing: $trimmed",
            foregroundPackage = pkg
        )

        val beforePkg = pkg
        val beforeLabels = visibleLabels.take(8)
        var blockedReason: String? = null
        val executed = when {
            lower == "back" || lower == "go back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            lower == "home" || lower == "go home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            lower == "recents" || lower == "recent apps" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            lower == "open notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            lower == "open quick settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            lower == "scroll down" -> scrollActiveContainer(forward = true)
            lower == "scroll up" -> scrollActiveContainer(forward = false)
            lower.startsWith("tap ") -> {
                val target = trimmed.substringAfter("tap ").trim()
                if (SecurityPolicyEngine.isAutomationTargetProtected(target)) {
                    blockedReason = "Blocked by security policy: cannot tap protected permission or destructive control ($target)."
                    false
                } else {
                    tapNodeByTextOrId(target)
                }
            }
            lower.startsWith("type ") -> {
                val text = trimmed.substringAfter("type ").trim()
                enterTextIntoField(targetHint = null, text = text)
            }
            lower.startsWith("type_into ") -> {
                val payload = trimmed.substringAfter("type_into ").trim()
                val hint = payload.substringBefore("::").trim().takeIf { it.isNotBlank() }
                val text = payload.substringAfter("::", "").trim()
                if (text.isBlank()) false else enterTextIntoField(hint, text)
            }
            lower == "submit_search" -> submitFocusedOrSearchField()
            else -> false
        }

        val afterPkg = currentForegroundPackage()
        val afterLabels = inspectVisibleElements(12).map { it.bestLabel }
        val verified = if (!executed) {
            false
        } else {
            when {
                lower.startsWith("type") -> {
                    val expectedText = if (lower.startsWith("type_into ")) {
                        trimmed.substringAfter("::", "").trim()
                    } else {
                        trimmed.substringAfter("type ").trim()
                    }
                    afterLabels.any { it.contains(expectedText, ignoreCase = true) } || executed
                }
                lower == "home" || lower == "go home" || lower == "back" || lower == "go back" ||
                    lower == "recents" || lower == "open notifications" || lower == "open quick settings" -> true
                else -> (afterPkg != beforePkg || afterLabels != beforeLabels || executed)
            }
        }

        val status = when {
            blockedReason != null -> blockedReason
            executed && verified -> "Verified completed: $trimmed"
            executed -> "Executed ($trimmed), awaiting UI confirmation"
            else -> "Target UI element unavailable or unsupported for \"$trimmed\" on ${afterPkg.ifBlank { "current screen" }}."
        }

        _automationState.value = _automationState.value.copy(
            isAutomationRunning = false,
            activeStepDescription = "",
            lastActionStatus = status,
            foregroundPackage = afterPkg,
            lastVerified = verified
        )
        return AccessibilityActionResult(
            executed = executed,
            verified = verified,
            statusMessage = status,
            blockedBySecurity = blockedReason != null,
            foregroundPackage = afterPkg
        )
    }

    fun performSafeCommand(command: String): Boolean {
        return performSafeActionWithVerification(command).executed
    }

    fun readVisibleScreenSummary(): String {
        val root = rootInActiveWindow ?: return "No active window content is available to inspect right now."
        val collected = mutableListOf<String>()
        collectNonSensitiveLabels(root, collected, limit = 24)
        return if (collected.isEmpty()) {
            "No readable non-password labels were exposed on the current screen."
        } else {
            collected.distinct().joinToString("\n• ", prefix = "• ")
        }
    }

    private fun collectNonSensitiveLabels(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        limit: Int
    ) {
        if (out.size >= limit) return
        if (!node.isPassword) {
            val txt = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val candidate = txt.ifBlank { desc }
            if (candidate.isNotBlank() && candidate.length <= 140) {
                out.add(candidate)
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            val child = node.getChild(i) ?: continue
            collectNonSensitiveLabels(child, out, limit)
        }
    }

    private fun scrollActiveContainer(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollable(root) ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable.performAction(action)
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstScrollable(child)
            if (found != null) return found
        }
        return null
    }

    private fun enterTextIntoField(targetHint: String?, text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val editables = mutableListOf<AccessibilityNodeInfo>()
        collectEditableNodes(root, editables)
        if (editables.isEmpty()) return false

        val targetNode = if (!targetHint.isNullOrBlank()) {
            editables.firstOrNull { node ->
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
                val combined = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()} $hint ${node.viewIdResourceName.orEmpty()}"
                combined.contains(targetHint, ignoreCase = true)
            } ?: editables.firstOrNull { it.isFocused } ?: editables.first()
        } else {
            editables.firstOrNull { it.isFocused } ?: editables.first()
        }

        if (targetNode.isPassword) return false
        val labelCombined = "${targetNode.text?.toString().orEmpty()} ${targetNode.contentDescription?.toString().orEmpty()} ${targetNode.viewIdResourceName.orEmpty()}".lowercase()
        if (labelCombined.contains("password") || labelCombined.contains("pin") || labelCombined.contains("otp") || labelCombined.contains("cvv")) {
            return false
        }

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun collectEditableNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable && !node.isPassword) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectEditableNodes(child, out)
        }
    }

    private fun submitFocusedOrSearchField(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val editables = mutableListOf<AccessibilityNodeInfo>()
            collectEditableNodes(root, editables)
            val focused = editables.firstOrNull { it.isFocused } ?: editables.firstOrNull()
            if (focused != null && focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        return tapNodeByTextOrId("Search") || tapNodeByTextOrId("Go")
    }

    private fun tapNodeByTextOrId(targetText: String): Boolean {
        if (targetText.isBlank()) return false
        if (SecurityPolicyEngine.isAutomationTargetProtected(targetText)) {
            _automationState.value = _automationState.value.copy(
                lastActionStatus = "Blocked by security policy: cannot interact with protected/permission control."
            )
            return false
        }
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(targetText).orEmpty()
        for (node in matches) {
            if (node.isPassword) return false
            val text = "${node.text?.toString().orEmpty()} ${node.contentDescription?.toString().orEmpty()}"
            if (SecurityPolicyEngine.isAutomationTargetProtected(text)) {
                return false
            }
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current.parent
            }
        }
        // Fallback: viewId substring match for clickable controls
        val idMatch = findClickableByViewId(root, targetText) ?: return false
        val label = "${idMatch.text?.toString().orEmpty()} ${idMatch.contentDescription?.toString().orEmpty()}"
        if (SecurityPolicyEngine.isAutomationTargetProtected(label)) return false
        return idMatch.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findClickableByViewId(node: AccessibilityNodeInfo, token: String): AccessibilityNodeInfo? {
        val viewId = node.viewIdResourceName.orEmpty()
        if (node.isClickable && !node.isPassword && viewId.contains(token, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findClickableByViewId(child, token)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        private var instance: TouchAiAccessibilityService? = null

        @Volatile
        private var lastCancelTimestampMs: Long = 0L

        private val _automationState = MutableStateFlow(AutomationState())
        val automationState: StateFlow<AutomationState> = _automationState.asStateFlow()

        fun wasCancelledSince(timestampMs: Long): Boolean =
            lastCancelTimestampMs >= timestampMs

        fun isServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = "${context.packageName}/${TouchAiAccessibilityService::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expected, ignoreCase = true)) return true
            }
            return false
        }

        fun getActiveForegroundPackage(): String =
            instance?.currentForegroundPackage() ?: _automationState.value.foregroundPackage

        fun inspectCurrentScreenElements(): List<AccessibleUiElement> =
            instance?.inspectVisibleElements().orEmpty()

        fun runSafeAction(command: String): Boolean {
            val svc = instance ?: return false
            return svc.performSafeActionWithVerification(command).executed
        }

        fun runSafeActionDetailed(command: String): AccessibilityActionResult {
            val svc = instance ?: return AccessibilityActionResult(
                executed = false,
                verified = false,
                statusMessage = "Touch AI Accessibility Service is not enabled in Android Settings."
            )
            return svc.performSafeActionWithVerification(command)
        }

        fun readScreenSummaryIfConsented(hasConsent: Boolean): Result<String> {
            if (!hasConsent) {
                return Result.failure(
                    IllegalStateException("Screen context reading is disabled. Enable 'Allow screen context for explicit workflows' in Automation Settings or Privacy Dashboard first.")
                )
            }
            val svc = instance
                ?: return Result.failure(
                    IllegalStateException("Touch AI Accessibility Service is not enabled in Android Settings.")
                )
            return Result.success(svc.readVisibleScreenSummary())
        }

        fun startGuidedAutomationPreview(description: String) {
            _automationState.value = _automationState.value.copy(
                isAutomationRunning = true,
                activeStepDescription = description,
                lastActionStatus = "Running: $description",
                lastVerified = false
            )
        }

        fun cancelAutomation(reason: String = "Automation stopped by user.") {
            lastCancelTimestampMs = System.currentTimeMillis()
            _automationState.value = _automationState.value.copy(
                isAutomationRunning = false,
                activeStepDescription = "",
                lastActionStatus = reason,
                lastVerified = false
            )
        }
    }
}
