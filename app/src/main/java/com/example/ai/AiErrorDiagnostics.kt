package com.example.ai

import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class AiErrorCategory(val title: String) {
    PROJECT_UNAVAILABLE("Project Unavailable"),
    BILLING_REQUIRED("Billing Required"),
    API_NOT_ENABLED("API Access Disabled"),
    APP_CHECK_OR_PERMISSION("App Check / Permission Denied"),
    INVALID_API_KEY("Invalid API Key"),
    QUOTA_EXHAUSTED("Free-Tier / Quota Limit"),
    NETWORK_UNAVAILABLE("Connection Unavailable"),
    UNKNOWN("Provider Error")
}

data class AiDiagnosticResult(
    val category: AiErrorCategory,
    val userMessage: String
)

object AiErrorDiagnostics {

    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private val secretPatterns = listOf(
        Regex("""AIza[0-9A-Za-z\-_]{20,}"""),
        Regex("""sk-[a-zA-Z0-9\-_]{16,}"""),
        Regex("""xi-[a-zA-Z0-9\-_]{16,}"""),
        Regex("""Bearer\s+[A-Za-z0-9\-_.=]{16,}""", RegexOption.IGNORE_CASE)
    )

    fun redactSecrets(input: String): String {
        var sanitized = input
        secretPatterns.forEach { regex ->
            sanitized = regex.replace(sanitized, "[REDACTED]")
        }
        return sanitized
    }

    fun classify(
        httpCode: Int? = null,
        rawBody: String = "",
        exception: Throwable? = null,
        providerName: String = "AI Provider",
        networkConnectedWithoutInternet: Boolean = false
    ): AiDiagnosticResult {
        if (networkConnectedWithoutInternet) {
            return AiDiagnosticResult(
                category = AiErrorCategory.NETWORK_UNAVAILABLE,
                userMessage = "Wi-Fi or mobile data is connected, but verified internet access is unavailable. Check your router, DNS, or captive portal."
            )
        }

        val parsed = parseErrorPayload(rawBody)
        val combinedRaw = buildString {
            append(parsed.message)
            append(" ")
            append(parsed.status)
            append(" ")
            append(parsed.reasons.joinToString(" "))
            append(" ")
            append(rawBody)
            append(" ")
            append(exception?.localizedMessage.orEmpty())
            append(" ")
            append(exception?.cause?.localizedMessage.orEmpty())
        }
        val lower = combinedRaw.lowercase()
        val detailSnippet = redactSecrets(parsed.message.ifBlank { exception?.localizedMessage.orEmpty() }).trim().take(220)

        // 1. Network / timeout failures
        if (exception is UnknownHostException ||
            exception is ConnectException ||
            exception is SocketTimeoutException ||
            exception is TimeoutCancellationException ||
            exception is RequestTimeoutException ||
            (exception is IOException && httpCode == null)
        ) {
            val isTimeout = exception is SocketTimeoutException ||
                exception is TimeoutCancellationException ||
                exception is RequestTimeoutException
            return AiDiagnosticResult(
                category = AiErrorCategory.NETWORK_UNAVAILABLE,
                userMessage = if (isTimeout) {
                    "$providerName timed out. Check your internet connection speed and try again."
                } else {
                    "Unable to reach $providerName. Verify active internet access and try again."
                }
            )
        }

        // 2. Explicit Billing markers ONLY (never assume billing for 403/400 without billing signals)
        val hasBillingReason = parsed.reasons.any { it.equals("BILLING_DISABLED", ignoreCase = true) }
        if (hasBillingReason ||
            lower.contains("billing_disabled") ||
            lower.contains("billing account") ||
            lower.contains("enable billing") ||
            lower.contains("billing must be enabled") ||
            lower.contains("insufficient_quota") ||
            lower.contains("credit balance is too low")
        ) {
            return AiDiagnosticResult(
                category = AiErrorCategory.BILLING_REQUIRED,
                userMessage = "$providerName reported a billing or account-credit restriction. Check billing status on your provider account."
            )
        }

        // 3. API Access / Service Disabled
        val hasDisabledReason = parsed.reasons.any {
            it.equals("SERVICE_DISABLED", ignoreCase = true) ||
                it.equals("API_NOT_ENABLED", ignoreCase = true)
        }
        if (hasDisabledReason ||
            lower.contains("service_disabled") ||
            lower.contains("api_not_enabled") ||
            lower.contains("has not been used in project") ||
            lower.contains("api is disabled") ||
            lower.contains("it is disabled")
        ) {
            return AiDiagnosticResult(
                category = AiErrorCategory.API_NOT_ENABLED,
                userMessage = "API access is not enabled for the selected project ($providerName). Enable the Generative Language / Vertex API in Google Cloud or use a personal AI Studio key."
            )
        }

        // 4. Invalid / Missing API Key
        val hasInvalidKeyReason = parsed.reasons.any {
            it.equals("API_KEY_INVALID", ignoreCase = true) ||
                it.equals("INVALID_API_KEY", ignoreCase = true)
        }
        if (hasInvalidKeyReason ||
            httpCode == 401 ||
            parsed.status.equals("UNAUTHENTICATED", ignoreCase = true) ||
            lower.contains("api_key_invalid") ||
            lower.contains("api key not valid") ||
            lower.contains("incorrect api key") ||
            lower.contains("invalid api key") ||
            lower.contains("invalid x-api-key") ||
            lower.contains("authentication_error")
        ) {
            return AiDiagnosticResult(
                category = AiErrorCategory.INVALID_API_KEY,
                userMessage = "Invalid API key for $providerName. Check that your key was copied cleanly without extra spaces and has not been revoked."
            )
        }

        // 5. Project Unavailable / Model / Endpoint Not Found
        if (httpCode == 404 ||
            parsed.status.equals("NOT_FOUND", ignoreCase = true) ||
            lower.contains("default firebaseapp") ||
            lower.contains("project_not_found") ||
            lower.contains("project not found") ||
            lower.contains("no firebaseapp")
        ) {
            return AiDiagnosticResult(
                category = AiErrorCategory.PROJECT_UNAVAILABLE,
                userMessage = "$providerName project, endpoint, or model was not found (${if (detailSnippet.isNotBlank()) detailSnippet else "HTTP 404"}). Verify configuration or select a personal Gemini API key."
            )
        }

        // 6. Quota / Rate Limits (429 / RESOURCE_EXHAUSTED)
        if (exception is QuotaExceededException ||
            httpCode == 429 ||
            parsed.status.equals("RESOURCE_EXHAUSTED", ignoreCase = true) ||
            lower.contains("resource_exhausted") ||
            lower.contains("rate limit") ||
            lower.contains("too many requests") ||
            lower.contains("quota exceeded")
        ) {
            return AiDiagnosticResult(
                category = AiErrorCategory.QUOTA_EXHAUSTED,
                userMessage = "Free-tier quota or rate limit reached for $providerName. Wait a moment, switch providers, or check your Google account quota."
            )
        }

        // 7. App Check / Permission Denied (403 / PERMISSION_DENIED)
        if (httpCode == 403 ||
            parsed.status.equals("PERMISSION_DENIED", ignoreCase = true) ||
            lower.contains("app check") ||
            lower.contains("appcheck") ||
            lower.contains("attestation") ||
            lower.contains("permission_denied") ||
            lower.contains("forbidden")
        ) {
            val isAppCheck = lower.contains("app check") || lower.contains("appcheck") || lower.contains("attestation")
            return AiDiagnosticResult(
                category = AiErrorCategory.APP_CHECK_OR_PERMISSION,
                userMessage = if (isAppCheck) {
                    "Firebase App Check verification was rejected. Register the debug App Check token in Firebase Console or use your personal Gemini API key."
                } else {
                    "Permission denied by $providerName (HTTP 403). Verify key restrictions (Android app/API scope) or App Check setup."
                }
            )
        }

        // 8. Server / Transient failures
        if ((httpCode != null && httpCode >= 500) || exception is ServerException) {
            return AiDiagnosticResult(
                category = AiErrorCategory.UNKNOWN,
                userMessage = "$providerName service temporarily unavailable${if (httpCode != null) " (HTTP $httpCode)" else ""}. Try again or switch providers."
            )
        }

        val fallbackMsg = detailSnippet.ifBlank {
            if (httpCode != null) "$providerName returned HTTP $httpCode."
            else "$providerName request failed (${exception?.javaClass?.simpleName ?: "unknown error"})."
        }
        return AiDiagnosticResult(
            category = AiErrorCategory.UNKNOWN,
            userMessage = fallbackMsg
        )
    }

    private data class ParsedErrorPayload(
        val status: String = "",
        val message: String = "",
        val reasons: List<String> = emptyList()
    )

    private fun parseErrorPayload(rawBody: String): ParsedErrorPayload {
        if (rawBody.isBlank()) return ParsedErrorPayload()
        return try {
            val root = mapAdapter.fromJson(rawBody) ?: return ParsedErrorPayload()
            val errorObj = root["error"]
            when (errorObj) {
                is Map<*, *> -> {
                    val status = (errorObj["status"] as? String).orEmpty()
                    val msg = (errorObj["message"] as? String).orEmpty()
                    val details = errorObj["details"] as? List<*>
                    val reasons = details.orEmpty().mapNotNull { item ->
                        (item as? Map<*, *>)?.get("reason") as? String
                    }
                    ParsedErrorPayload(status = status, message = msg, reasons = reasons)
                }
                is String -> ParsedErrorPayload(message = errorObj)
                else -> ParsedErrorPayload(message = (root["message"] as? String).orEmpty())
            }
        } catch (_: Exception) {
            ParsedErrorPayload()
        }
    }
}
