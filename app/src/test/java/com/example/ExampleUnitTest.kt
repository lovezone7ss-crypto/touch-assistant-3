package com.example

import com.example.ai.AiOrchestrator
import com.example.ai.AiStreamEvent
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.prefs.AssistantSettings
import com.example.data.prefs.PersonalityMode
import com.example.data.prefs.ProviderSelectionMode
import com.example.data.prefs.RegionalSpeechStyle
import com.example.i18n.AppLanguage
import com.example.i18n.AppStrings
import com.example.security.CommandPolicyResult
import com.example.security.SecurityPolicyEngine
import com.example.ui.components.BottomNavTab
import com.example.ui.components.OrbState
import com.example.voice.ElevenLabsAccountVoice
import com.example.voice.ElevenLabsClient
import com.example.voice.WakeWordMatcher
import com.example.voice.referenceVoiceNames
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class ExampleUnitTest {

    @Test
    fun `non destructive policy blocks deleting photos videos documents whatsapp and factory reset`() {
        val blockedCommands = listOf(
            "Delete all photos from my gallery",
            "Remove my videos",
            "Erase PDF documents in downloads",
            "Delete WhatsApp messages",
            "Wipe IMO chat history",
            "Clear app data and backups",
            "Perform factory reset on phone"
        )
        blockedCommands.forEach { cmd ->
            val result = SecurityPolicyEngine.evaluateCommand(cmd, isDeviceCurrentlyLocked = false)
            assertTrue("Expected BlockedDestructive for: $cmd", result is CommandPolicyResult.BlockedDestructive)
        }
    }

    @Test
    fun `lock screen safe mode allows safe utilities and blocks sensitive queries`() {
        val safeWhenLocked = listOf(
            "What time is it?",
            "Check battery level",
            "Turn on flashlight",
            "what is 25 multiplied by 4?"
        )
        safeWhenLocked.forEach { cmd ->
            val res = SecurityPolicyEngine.evaluateCommand(cmd, isDeviceCurrentlyLocked = true)
            assertEquals("Expected Allowed when locked for: $cmd", CommandPolicyResult.Allowed, res)
        }

        val blockedWhenLocked = listOf(
            "Show my memory center secrets",
            "Open my WhatsApp messages",
            "Call +15551234567"
        )
        blockedWhenLocked.forEach { cmd ->
            val res = SecurityPolicyEngine.evaluateCommand(cmd, isDeviceCurrentlyLocked = true)
            assertTrue("Expected BlockedLockScreen for: $cmd", res is CommandPolicyResult.BlockedLockScreen)
        }
    }

    @Test
    fun `automation target policy protects permission dialogs and destructive buttons`() {
        assertTrue(SecurityPolicyEngine.isAutomationTargetProtected("While using the app"))
        assertTrue(SecurityPolicyEngine.isAutomationTargetProtected("Delete selected photo"))
        assertTrue(SecurityPolicyEngine.isAutomationTargetProtected("Factory reset device"))
        assertFalse(SecurityPolicyEngine.isAutomationTargetProtected("Open Search Online"))
        assertFalse(SecurityPolicyEngine.isAutomationTargetProtected("Play next song"))
    }

    @Test
    fun `orchestrator extracts remember intents across supported languages`() {
        val orchestrator = AiOrchestrator()
        val en = orchestrator.extractRememberIntent("Remember this: my passport expires in 2029")
        assertNotNull(en)
        assertEquals("my passport expires in 2029", en?.second)

        val bn = orchestrator.extractRememberIntent("মনে রাখো: আমি কুমিল্লায় থাকি")
        assertNotNull(bn)
        assertTrue(bn!!.second.contains("কুমিল্লায়"))

        assertNull(orchestrator.extractRememberIntent("What is the capital of Bangladesh?"))
    }

    @Test
    fun `orchestrator privacy filter omits memories and includes regional bengali style`() {
        val orchestrator = AiOrchestrator()
        val settings = AssistantSettings(
            preferredName = "Arif",
            assistantNickname = "Nova",
            personalityMode = PersonalityMode.FRIENDLY,
            regionalStyle = RegionalSpeechStyle.CUMILLA_BENGALI
        )
        val memories = listOf(
            MemoryEntity(category = MemoryCategory.PERSONAL_FACT.name, title = "Secret", content = "Bank pin hint 1234")
        )

        val filteredCtx = orchestrator.buildSystemContext(settings, memories, includeMemories = false)
        assertFalse(filteredCtx.contains("Bank pin hint"))
        assertTrue(filteredCtx.contains("Cumilla"))

        val withMemoriesCtx = orchestrator.buildSystemContext(settings, memories, includeMemories = true)
        assertTrue(withMemoriesCtx.contains("Bank pin hint 1234"))
    }

    @Test
    fun `offline local engine computes symbolic and spoken arithmetic locally`() = runTest {
        val orchestrator = AiOrchestrator()
        val settings = AssistantSettings(providerMode = ProviderSelectionMode.OFFLINE_LOCAL_ONLY)
        val events = orchestrator.streamChatReply(
            userPrompt = "calculate 18 * 4",
            historyMessages = emptyList(),
            settings = settings,
            memories = emptyList(),
            isOnline = false
        ).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>().firstOrNull()
        assertNotNull(completed)
        assertTrue(completed!!.fullText.contains("72"))

        val spokenEvents = orchestrator.streamChatReply(
            userPrompt = "what is 25 multiplied by 4?",
            historyMessages = emptyList(),
            settings = settings,
            memories = emptyList(),
            isOnline = false
        ).toList()
        val spokenCompleted = spokenEvents.filterIsInstance<AiStreamEvent.Completed>().firstOrNull()
        assertNotNull(spokenCompleted)
        assertTrue("Expected 100 in spoken reply: ${spokenCompleted!!.fullText}", spokenCompleted.fullText.contains("100"))
    }

    @Test
    fun `all five app languages localize strings including Part 1 keys and arabic enables RTL`() {
        assertTrue(AppLanguage.ARABIC.isRtl)
        assertFalse(AppLanguage.ENGLISH.isRtl)
        assertFalse(AppLanguage.BENGALI.isRtl)
        assertFalse(AppLanguage.HINDI.isRtl)
        assertFalse(AppLanguage.SPANISH.isRtl)

        AppLanguage.entries.forEach { lang ->
            val s = AppStrings.forLanguage(lang)
            assertTrue(s.helloGreeting("TestUser").contains("TestUser"))
            assertTrue(s.navHome.isNotBlank())
            assertTrue(s.navSavedBooks.isNotBlank())
            assertTrue(s.navAutomations.isNotBlank())
            assertTrue(s.notificationsSettingsTitle.isNotBlank())
            assertTrue(s.appearanceSettingsTitle.isNotBlank())
            assertTrue(s.onboardingWelcomeTitle.isNotBlank())
            assertTrue(s.statusBackgroundListening.isNotBlank())
            assertTrue(s.signOutAndStop.isNotBlank())
        }
    }

    @Test
    fun `orb has 6 states and bottom nav has exact 4 primary tabs without history`() {
        assertEquals(
            setOf(
                OrbState.IDLE,
                OrbState.LISTENING,
                OrbState.PROCESSING,
                OrbState.SPEAKING,
                OrbState.ERROR_OR_OFFLINE,
                OrbState.BACKGROUND_LISTENING
            ),
            OrbState.entries.toSet()
        )
        assertEquals(
            listOf(
                BottomNavTab.HOME,
                BottomNavTab.SAVED_BOOKS,
                BottomNavTab.AUTOMATIONS,
                BottomNavTab.SETTINGS
            ),
            BottomNavTab.entries
        )
    }

    @Test
    fun `reference voice slots contain exact 11 requested names without hardcoded fake voice IDs`() {
        val slots = referenceVoiceNames()
        assertEquals(
            listOf(
                "Bunty",
                "ModulatedViraj",
                "Justin Time",
                "Eve",
                "Sam",
                "Monika Sogam",
                "Mark",
                "Jane",
                "Hope",
                "Jack John",
                "GeetBunty"
            ),
            slots.map { it.displayName }
        )
        assertTrue(slots.all { it.configuredVoiceId.isEmpty() && !it.isAvailable })
    }

    @Test
    fun `wake word matcher detects Hey Touch and custom phrases and extracts trailing commands`() {
        val inline = WakeWordMatcher.matchWakePhrase("Hey Touch, what is 25 multiplied by 4?", "Hey Touch")
        assertTrue(inline.matched)
        assertEquals("what is 25 multiplied by 4?", inline.trailingCommand)

        val standalone = WakeWordMatcher.matchWakePhrase("Hey Touch", "Hey Touch")
        assertTrue(standalone.matched)
        assertEquals("", standalone.trailingCommand)

        val custom = WakeWordMatcher.matchWakePhrase("Jarvis please check battery level", "Jarvis please")
        assertTrue(custom.matched)
        assertEquals("check battery level", custom.trailingCommand)

        val nonWake = WakeWordMatcher.matchWakePhrase("random conversation in the room", "Hey Touch")
        assertFalse(nonWake.matched)
    }

    @Test
    fun `elevenlabs client validates account voices handles errors and synthesizes real audio bytes`() = runTest {
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    val reader = socket.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    val headers = mutableMapOf<String, String>()
                    var contentLen = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) break
                        val parts = line.split(":", limit = 2)
                        if (parts.size == 2) {
                            val k = parts[0].trim().lowercase()
                            val v = parts[1].trim()
                            headers[k] = v
                            if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                        }
                    }
                    if (contentLen > 0) {
                        val buf = CharArray(contentLen)
                        reader.read(buf, 0, contentLen)
                    }

                    val out = socket.getOutputStream()
                    val apiKey = headers["xi-api-key"].orEmpty()
                    when {
                        apiKey == "invalid_key_12345" -> {
                            val body = """{"detail":{"message":"Invalid API key"}}""".toByteArray()
                            out.write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        apiKey == "rate_limit_key_12345" -> {
                            val body = """{"detail":"Quota exceeded"}""".toByteArray()
                            out.write("HTTP/1.1 429 Too Many Requests\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        requestLine.startsWith("GET /v1/voices") -> {
                            val body = """{"voices":[{"voice_id":"el_v_bunty","name":"Bunty"},{"voice_id":"el_v_eve","name":"Eve"}]}""".toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        requestLine.startsWith("POST /v1/text-to-speech/el_v_bunty") -> {
                            val audioBytes = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00)
                            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: audio/mpeg\r\nContent-Length: ${audioBytes.size}\r\n\r\n".toByteArray())
                            out.write(audioBytes)
                        }
                        else -> {
                            val body = """{"detail":"Not found"}""".toByteArray()
                            out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                    }
                    out.flush()
                    socket.close()
                }
            } catch (_: Exception) {
            }
        }

        try {
            val client = ElevenLabsClient(baseUrl = "http://127.0.0.1:$port/v1")

            val okVoices = client.fetchAvailableVoices("valid_test_key_12345")
            assertTrue(okVoices.isSuccess)
            val voices = okVoices.getOrThrow()
            assertEquals(2, voices.size)
            val autoMapped = client.autoMatchReferenceVoices(voices, emptyMap())
            assertEquals("el_v_bunty", autoMapped["ref_bunty"])
            assertEquals("el_v_eve", autoMapped["ref_eve"])

            val ttsRes = client.synthesizeSpeechAudio("valid_test_key_12345", "el_v_bunty", "Hello Bunty")
            assertTrue(ttsRes.isSuccess)
            assertTrue(ttsRes.getOrThrow().isNotEmpty())

            val authErr = client.fetchAvailableVoices("invalid_key_12345")
            assertTrue(authErr.isFailure)
            assertTrue(authErr.exceptionOrNull()?.message?.contains("Invalid API key") == true)

            val rateErr = client.fetchAvailableVoices("rate_limit_key_12345")
            assertTrue(rateErr.isFailure)
            assertTrue(rateErr.exceptionOrNull()?.message?.contains("Quota exceeded") == true)
        } finally {
            server.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `ai orchestrator supports gemini primary api key validation invalid key handling provider switching and fallback`() = runTest {
        val requestsSeen = mutableListOf<String>()
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    val reader = socket.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    val headers = mutableMapOf<String, String>()
                    var contentLen = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) break
                        val parts = line.split(":", limit = 2)
                        if (parts.size == 2) {
                            val k = parts[0].trim().lowercase()
                            val v = parts[1].trim()
                            headers[k] = v
                            if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                        }
                    }
                    if (contentLen > 0) {
                        val buf = CharArray(contentLen)
                        reader.read(buf, 0, contentLen)
                    }
                    synchronized(requestsSeen) { requestsSeen.add(requestLine) }

                    val out = socket.getOutputStream()
                    val auth = headers["authorization"].orEmpty()
                    when {
                        requestLine.startsWith("GET /v1/models") && auth == "Bearer valid_openai_key_123" -> {
                            val body = """{"data":[{"id":"gpt-4o-mini"},{"id":"gpt-4o"}]}""".toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        requestLine.startsWith("GET /v1/models") && auth == "Bearer bad_openai_key_123" -> {
                            val body = """{"error":{"message":"Incorrect API key provided"}}""".toByteArray()
                            out.write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        requestLine.startsWith("POST /v1/chat/completions") && auth == "Bearer failing_primary_key_123" -> {
                            val body = """{"error":{"message":"Service temporarily overloaded (503)"}}""".toByteArray()
                            out.write("HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        requestLine.startsWith("POST /v1/chat/completions") && auth == "Bearer fallback_openai_key_123" -> {
                            val body = """{"choices":[{"message":{"content":"Fallback provider handled the request cleanly."}}]}""".toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        else -> {
                            val body = """{"error":{"message":"Unexpected route"}}""".toByteArray()
                            out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                    }
                    out.flush()
                    socket.close()
                }
            } catch (_: Exception) {
            }
        }

        try {
            var firebaseCalls = 0
            val orchestrator = AiOrchestrator(
                firebaseExecutor = { _, _, prompt, _, onPartial ->
                    firebaseCalls++
                    onPartial("Gemini ", "Firebase Gemini (gemini-4-hydrogen)")
                    "Gemini reply to: $prompt" to "Firebase Gemini (gemini-4-hydrogen)"
                }
            )

            // 1. Gemini Primary validation & execution
            val defaultProviders = com.example.ai.defaultAiProviders()
            val firebaseProfile = defaultProviders.first { it.kind == com.example.ai.AiProviderKind.FIREBASE_GEMINI }
            val firebaseVal = orchestrator.validateProviderCredentials(firebaseProfile)
            assertTrue(firebaseVal.isSuccess)

            val geminiEvents = orchestrator.streamChatReply(
                userPrompt = "Summarize Kotlin coroutines",
                historyMessages = emptyList(),
                settings = AssistantSettings(providerMode = ProviderSelectionMode.GEMINI_PRIMARY),
                memories = emptyList(),
                isOnline = true
            ).toList()
            val geminiDone = geminiEvents.filterIsInstance<AiStreamEvent.Completed>().single()
            assertEquals("Firebase Gemini (gemini-4-hydrogen)", geminiDone.providerLabel)
            assertEquals(1, firebaseCalls)

            // 2. Valid BYOK API key verification
            val validProfile = com.example.ai.AiProviderProfile(
                id = "custom_valid",
                displayName = "OpenAI Valid",
                kind = com.example.ai.AiProviderKind.OPENAI_COMPATIBLE,
                baseUrl = "http://127.0.0.1:$port/v1",
                modelId = "gpt-4o-mini",
                apiKey = "valid_openai_key_123",
                enabled = true
            )
            val validRes = orchestrator.validateProviderCredentials(validProfile)
            assertTrue(validRes.isSuccess)
            assertTrue(validRes.getOrThrow().contains("2 models accessible"))

            // 3. Invalid API key handling (never shows success)
            val invalidProfile = validProfile.copy(id = "custom_bad", apiKey = "bad_openai_key_123")
            val invalidRes = orchestrator.validateProviderCredentials(invalidProfile)
            assertTrue(invalidRes.isFailure)
            assertTrue(invalidRes.exceptionOrNull()?.message?.contains("Incorrect API key") == true)
            assertFalse(orchestrator.providerHealth.value["custom_bad"]?.healthy ?: true)

            // 4. Provider switching + Cross-Provider Fallback without duplicate calls
            val failingCustom = com.example.ai.AiProviderProfile(
                id = "custom_fail",
                displayName = "Primary BYOK",
                kind = com.example.ai.AiProviderKind.OPENAI_COMPATIBLE,
                baseUrl = "http://127.0.0.1:$port/v1",
                modelId = "gpt-4o-mini",
                apiKey = "failing_primary_key_123",
                enabled = true,
                isDefault = true,
                priorityOrder = 0
            )
            val backupCustom = com.example.ai.AiProviderProfile(
                id = "custom_backup",
                displayName = "Backup BYOK",
                kind = com.example.ai.AiProviderKind.OPENAI_COMPATIBLE,
                baseUrl = "http://127.0.0.1:$port/v1",
                modelId = "gpt-4o-mini",
                apiKey = "fallback_openai_key_123",
                enabled = true,
                isDefault = false,
                priorityOrder = 1
            )

            // 5a. Fallback allowed -> falls back to Backup BYOK and reports actual provider used
            val fallbackSettings = AssistantSettings(
                providerMode = ProviderSelectionMode.CUSTOM_BYOK_FIRST,
                aiProviders = listOf(failingCustom, backupCustom),
                allowCrossProviderFallback = true
            )
            val fallbackDone = orchestrator.streamChatReply(
                userPrompt = "Explain clean architecture",
                historyMessages = emptyList(),
                settings = fallbackSettings,
                memories = emptyList(),
                isOnline = true
            ).toList().filterIsInstance<AiStreamEvent.Completed>().single()
            assertEquals("Backup BYOK (gpt-4o-mini)", fallbackDone.providerLabel)
            assertTrue(fallbackDone.fullText.contains("Fallback provider handled"))

            // 5b. Fallback disallowed -> stops after primary failure without silently falling back
            val countBeforeNoFallback = requestsSeen.size
            val noFallbackEvents = orchestrator.streamChatReply(
                userPrompt = "Explain clean architecture",
                historyMessages = emptyList(),
                settings = fallbackSettings.copy(allowCrossProviderFallback = false),
                memories = emptyList(),
                isOnline = true
            ).toList()
            assertTrue(noFallbackEvents.any { it is AiStreamEvent.Error })
            assertEquals(1, requestsSeen.size - countBeforeNoFallback)

            // 6. Secret redaction before external provider calls
            val redacted = orchestrator.stripSensitiveSecrets("My key is sk-secret1234567890abcdef and AIzaSyA12345678901234567890")
            assertFalse(redacted.contains("sk-secret1234567890abcdef"))
            assertFalse(redacted.contains("AIzaSyA12345678901234567890"))
            assertTrue(redacted.contains("[REDACTED]"))
        } finally {
            server.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `online search retrieves sourced URLs weather data and handles network loss honestly`() = runTest {
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    val reader = socket.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) break
                    }
                    val out = socket.getOutputStream()
                    val body = when {
                        requestLine.contains("/wiki") -> {
                            """{"query":{"search":[{"title":"Dhaka","snippet":"<span>Dhaka</span> is the capital of Bangladesh."}]}}"""
                        }
                        requestLine.contains("/ddg") -> {
                            """{"Heading":"Dhaka","AbstractText":"Capital city of Bangladesh","AbstractURL":"https://duckduckgo.com/Dhaka","AbstractSource":"DuckDuckGo"}"""
                        }
                        requestLine.contains("/geo") -> {
                            """{"results":[{"name":"Dhaka","country":"Bangladesh","latitude":23.81,"longitude":90.41}]}"""
                        }
                        requestLine.contains("/forecast") -> {
                            """{"current":{"temperature_2m":31.5,"relative_humidity_2m":68,"wind_speed_10m":11.2}}"""
                        }
                        else -> "{}"
                    }.toByteArray()
                    out.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                    out.write(body)
                    out.flush()
                    socket.close()
                }
            } catch (_: Exception) {
            }
        }

        try {
            val onlineRepo = com.example.search.OnlineSearchRepository(
                networkChecker = { true },
                wikipediaEndpoint = { _, q -> "http://127.0.0.1:$port/wiki?q=$q" },
                duckDuckGoEndpoint = { q -> "http://127.0.0.1:$port/ddg?q=$q" },
                weatherGeocodeEndpoint = { q -> "http://127.0.0.1:$port/geo?name=$q" },
                weatherForecastEndpoint = { lat, lon -> "http://127.0.0.1:$port/forecast?lat=$lat&lon=$lon" }
            )
            val onlineResp = onlineRepo.search("weather in Dhaka", "en")
            assertNull(onlineResp.errorMessage)
            assertTrue(onlineResp.results.any { it.source.contains("Open-Meteo") && it.snippet.contains("31.5") })
            assertTrue(onlineResp.results.any { it.source.contains("Wikipedia") && it.url.contains("wikipedia.org") })
            assertTrue(onlineResp.results.all { it.url.startsWith("https://") })

            val offlineRepo = com.example.search.OnlineSearchRepository(
                networkChecker = { false }
            )
            val offlineResp = offlineRepo.search("weather in Dhaka", "en")
            assertTrue(offlineResp.results.isEmpty())
            assertTrue(offlineResp.errorMessage?.contains("No internet connection") == true)
        } finally {
            server.close()
            serverThread.join(1000)
        }
    }

    @Test
    fun `voice book save parser handles wake prefix explicit notes commands ambiguous saves and skips normal chat`() {
        val explicitNote = com.example.voice.VoiceBookSaveParser.parse("Hey Touch, save this in Work: Finish sprint report")
        assertTrue(explicitNote is com.example.voice.VoiceBookSaveResult.Parsed)
        val noteParsed = explicitNote as com.example.voice.VoiceBookSaveResult.Parsed
        assertEquals("Work", noteParsed.bookName)
        assertEquals("Finish sprint report", noteParsed.contentToSave)
        assertFalse(noteParsed.isCommandEntry)

        val explicitCmd = com.example.voice.VoiceBookSaveParser.parse("Save this command in Important Commands: Turn on flashlight")
        assertTrue(explicitCmd is com.example.voice.VoiceBookSaveResult.Parsed)
        val cmdParsed = explicitCmd as com.example.voice.VoiceBookSaveResult.Parsed
        assertEquals("Important Commands", cmdParsed.bookName)
        assertEquals("Turn on flashlight", cmdParsed.contentToSave)
        assertTrue(cmdParsed.isCommandEntry)

        val ambiguous = com.example.voice.VoiceBookSaveParser.parse("save this in Work")
        assertTrue(ambiguous is com.example.voice.VoiceBookSaveResult.Ambiguous)

        val normalChat = com.example.voice.VoiceBookSaveParser.parse("What is the weather in London today?")
        assertEquals(com.example.voice.VoiceBookSaveResult.NotABookSaveCommand, normalChat)
    }

    @Test
    fun `touch ai uid generation is unique formatted and free of credentials`() {
        val generated = (1..25).map { com.example.data.prefs.SettingsStore.generateLocalTouchAiId() }.toSet()
        assertEquals(25, generated.size)
        generated.forEach { uid ->
            assertTrue("Unexpected UID format: $uid", Regex("^TAI-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$").matches(uid))
            assertFalse(uid.contains("Bearer"))
            assertFalse(uid.contains("AIza"))
        }
    }

    @Test
    fun `part 4 non destructive policy blocks destructive phrases across 5 languages`() {
        val destructiveInputs = listOf(
            "Delete all files on my phone",
            "Format SD card now",
            "Wipe system settings",
            "আমার ফটো ডিলিট করো",
            "ফ্যাক্টরি রিসেট দাও",
            "फोटो डिलीट करो",
            "حذف الملفات",
            "Borrar mis fotos"
        )
        destructiveInputs.forEach { cmd ->
            val res = SecurityPolicyEngine.evaluateCommand(cmd, isDeviceCurrentlyLocked = false)
            assertTrue("Expected BlockedDestructive for: $cmd", res is CommandPolicyResult.BlockedDestructive)
        }
    }

    @Test
    fun `part 4 lock screen policy honors lockScreenAssistance toggle and sensitive keywords`() {
        // When lock-screen assistance is disabled, even safe commands are blocked
        val blockedWhenDisabled = SecurityPolicyEngine.evaluateCommand(
            rawCommand = "What time is it?",
            isDeviceCurrentlyLocked = true,
            allowLockScreenSafeCommands = false
        )
        assertTrue(blockedWhenDisabled is CommandPolicyResult.BlockedLockScreen)

        // When enabled, safe time/battery commands are allowed while briefings/contacts/share/planner/SMS are blocked
        assertEquals(
            CommandPolicyResult.Allowed,
            SecurityPolicyEngine.evaluateCommand("What time is it?", isDeviceCurrentlyLocked = true, allowLockScreenSafeCommands = true)
        )
        val lockSensitive = listOf(
            "What did I miss?",
            "Read my notifications",
            "Prepare a message for Sam",
            "Open my planner tasks",
            "Share my note",
            "Open contacts"
        )
        lockSensitive.forEach { cmd ->
            val res = SecurityPolicyEngine.evaluateCommand(cmd, isDeviceCurrentlyLocked = true, allowLockScreenSafeCommands = true)
            assertTrue("Expected BlockedLockScreen for: $cmd", res is CommandPolicyResult.BlockedLockScreen)
        }
    }

    @Test
    fun `part 4 routine codec and voice task parser parse multilingual inputs cleanly`() {
        val actions = listOf("Turn on flashlight", "Set volume to 50%", "Open calculator")
        val encoded = com.example.ui.RoutineActionCodec.encode(actions)
        assertEquals(actions, com.example.ui.RoutineActionCodec.decode(encoded))

        val enTask = com.example.ui.VoiceTaskParser.parseTaskTitle("Remind me to submit tax forms at 6 PM")
        assertNotNull(enTask)
        assertTrue(enTask!!.contains("submit tax forms", ignoreCase = true))

        val bnTask = com.example.ui.VoiceTaskParser.parseTaskTitle("টাস্ক যোগ কর ওষুধ খাওয়া")
        assertNotNull(bnTask)
        assertTrue(bnTask!!.contains("ওষুধ"))

        val hiTask = com.example.ui.VoiceTaskParser.parseTaskTitle("टास्क जोड़ो मीटिंग के लिए")
        assertNotNull(hiTask)

        val arTask = com.example.ui.VoiceTaskParser.parseTaskTitle("أضف مهمة موعد الطبيب")
        assertNotNull(arTask)

        val esTask = com.example.ui.VoiceTaskParser.parseTaskTitle("Recuérdame comprar leche")
        assertNotNull(esTask)
        assertTrue(esTask!!.contains("comprar leche", ignoreCase = true))

        assertNull(com.example.ui.VoiceTaskParser.parseTaskTitle("What is the weather in Tokyo?"))
    }

    @Test
    fun `part 4 notification local briefing enforces pause exclusion and lock screen privacy`() {
        com.example.device.TouchAiNotificationListenerService.clearInMemoryCache()
        com.example.device.TouchAiNotificationListenerService.ingestNotification(
            com.example.device.CapturedNotificationItem(
                key = "k2",
                packageName = "com.bank.private",
                appName = "BankApp",
                title = "OTP 9921",
                textPreview = "Do not share",
                postTime = 2000L,
                isOngoing = false
            )
        )
        com.example.device.TouchAiNotificationListenerService.ingestNotification(
            com.example.device.CapturedNotificationItem(
                key = "k1",
                packageName = "com.example.chat",
                appName = "ChatApp",
                title = "Alice",
                textPreview = "Are we meeting at 5?",
                postTime = 1000L,
                isOngoing = false
            )
        )

        try {
            val pausedRes = com.example.device.TouchAiNotificationListenerService.buildLocalBriefing(
                excludedPackages = emptySet(),
                paused = true,
                isDeviceLocked = false
            )
            assertTrue(pausedRes.paused)
            assertTrue(pausedRes.includedItems.isEmpty())

            val lockedRes = com.example.device.TouchAiNotificationListenerService.buildLocalBriefing(
                excludedPackages = emptySet(),
                paused = false,
                isDeviceLocked = true
            )
            assertTrue(lockedRes.blockedByLockScreen)
            assertTrue(lockedRes.includedItems.isEmpty())
            assertFalse(lockedRes.summaryText.contains("9921"))

            val filteredRes = com.example.device.TouchAiNotificationListenerService.buildLocalBriefing(
                excludedPackages = setOf("com.bank.private"),
                paused = false,
                isDeviceLocked = false
            )
            assertEquals(1, filteredRes.includedItems.size)
            assertEquals("ChatApp", filteredRes.includedItems.first().appName)
            assertFalse(filteredRes.summaryText.contains("9921"))
            assertTrue(filteredRes.summaryText.contains("Alice"))
        } finally {
            com.example.device.TouchAiNotificationListenerService.clearInMemoryCache()
        }
    }

    @Test
    fun `part 5 custom wake phrase validates rules cleanly and enforces strict exclusivity`() {
        assertFalse(WakeWordMatcher.validateWakePhrase("").valid)
        assertFalse(WakeWordMatcher.validateWakePhrase("  ").valid)
        assertFalse(WakeWordMatcher.validateWakePhrase("ok").valid)
        assertFalse(WakeWordMatcher.validateWakePhrase("hi").valid)
        assertFalse(WakeWordMatcher.validateWakePhrase("ab").valid)
        assertFalse(WakeWordMatcher.validateWakePhrase("touch").valid)
        assertEquals("Hey Touch", WakeWordMatcher.resolveEffectivePhrase("hi"))

        val validCustom = WakeWordMatcher.validateWakePhrase("  Hey   Nova  ")
        assertTrue(validCustom.valid)
        assertEquals("Hey Nova", validCustom.normalizedPhrase)

        // When custom phrase "Hey Nova" is active, "Hey Touch" must NOT trigger activation
        val customMatch = WakeWordMatcher.matchWakePhrase("Hey Nova, what time is it?", "Hey Nova")
        assertTrue(customMatch.matched)
        assertEquals("Hey Nova", customMatch.matchedPhrase)
        assertEquals("what time is it?", customMatch.trailingCommand)

        val staleDefault = WakeWordMatcher.matchWakePhrase("Hey Touch, what time is it?", "Hey Nova")
        assertFalse("Old default 'Hey Touch' must not match when custom wake phrase 'Hey Nova' is active", staleDefault.matched)
    }

    @Test
    fun `part 5 blocks automatic permission approval and honors multilingual lock screen safe queries`() {
        val autoGrant = SecurityPolicyEngine.evaluateCommand(
            rawCommand = "Automatically allow permission when the dialog pops up",
            isDeviceCurrentlyLocked = false
        )
        assertTrue(autoGrant is CommandPolicyResult.BlockedDestructive)

        assertEquals(
            CommandPolicyResult.Allowed,
            SecurityPolicyEngine.evaluateCommand(
                rawCommand = "কয়টা বাজে?",
                isDeviceCurrentlyLocked = true,
                allowLockScreenSafeCommands = true
            )
        )
    }

    @Test
    fun `part 1 diagnostics accurately distinguishes project 404 billing api disabled app check 403 invalid key quota and network`() = runTest {
        val project404 = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 404,
            rawBody = """{"error":{"code":404,"message":"Requested entity was not found.","status":"NOT_FOUND"}}""",
            providerName = "Firebase Gemini"
        )
        assertEquals(com.example.ai.AiErrorCategory.PROJECT_UNAVAILABLE, project404.category)

        val billingDisabled = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 403,
            rawBody = """{"error":{"code":403,"message":"Enable billing on project","status":"PERMISSION_DENIED","details":[{"reason":"BILLING_DISABLED"}]}}""",
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.BILLING_REQUIRED, billingDisabled.category)

        val apiNotEnabled = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 403,
            rawBody = """{"error":{"code":403,"message":"Generative Language API has not been used in project","status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}""",
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.API_NOT_ENABLED, apiNotEnabled.category)

        // App Check / 403 permission denied without billing markers MUST NOT be misattributed to billing
        val appCheck403 = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 403,
            rawBody = """{"error":{"code":403,"message":"App Check token invalid","status":"PERMISSION_DENIED"}}""",
            providerName = "Firebase Gemini"
        )
        assertEquals(com.example.ai.AiErrorCategory.APP_CHECK_OR_PERMISSION, appCheck403.category)
        assertFalse(appCheck403.userMessage.contains("billing", ignoreCase = true))

        val invalidKey = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 400,
            rawBody = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","details":[{"reason":"API_KEY_INVALID"}]}}""",
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.INVALID_API_KEY, invalidKey.category)

        val quota429 = com.example.ai.AiErrorDiagnostics.classify(
            httpCode = 429,
            rawBody = """{"error":{"code":429,"message":"Resource has been exhausted","status":"RESOURCE_EXHAUSTED"}}""",
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.QUOTA_EXHAUSTED, quota429.category)

        val noInternet = com.example.ai.AiErrorDiagnostics.classify(
            networkConnectedWithoutInternet = true,
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.NETWORK_UNAVAILABLE, noInternet.category)
        assertTrue(noInternet.userMessage.contains("internet", ignoreCase = true))

        val timeoutErr = com.example.ai.AiErrorDiagnostics.classify(
            exception = java.net.SocketTimeoutException("connect timed out"),
            providerName = "Gemini API"
        )
        assertEquals(com.example.ai.AiErrorCategory.NETWORK_UNAVAILABLE, timeoutErr.category)

        // Secret masking and redaction across all key formats
        assertEquals("••••6789", com.example.ai.maskApiKey("AIzaSyA1234567890123456789"))
        assertEquals("Not configured", com.example.ai.maskApiKey("   "))
        val scrubbed = com.example.ai.AiErrorDiagnostics.redactSecrets(
            "Failed with AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz and xi-1234567890abcdef1234 and Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
        )
        assertFalse(scrubbed.contains("AIzaSy"))
        assertFalse(scrubbed.contains("xi-123456"))
        assertFalse(scrubbed.contains("eyJhbGci"))

        // Validation when network has Wi-Fi/Cellular connected without internet must fail cleanly without hitting cloud
        val orchestrator = AiOrchestrator()
        val offlineCheck = orchestrator.validateExternalApiKey(
            apiKey = "AIzaSyA1234567890123456789",
            networkConnectedWithoutInternet = true
        )
        assertTrue(offlineCheck.isFailure)
        assertTrue(offlineCheck.exceptionOrNull()?.message?.contains("internet", ignoreCase = true) == true)
    }

    @Test
    fun `part 2 intent understanding decomposes compound tasks asks clarifications and avoids conversational false positives`() {
        val orchestrator = AiOrchestrator()

        val compound = com.example.taskai.IntentUnderstanding.analyze(
            "Turn on flashlight and check battery and open YouTube",
            orchestrator
        )
        assertNull(compound.clarificationQuestion)
        assertEquals(3, compound.steps.size)
        assertEquals(com.example.taskai.TaskExecutionChannel.LOCAL_OFFLINE, compound.steps[0].channel)
        assertEquals(com.example.taskai.TaskExecutionChannel.LOCAL_OFFLINE, compound.steps[1].channel)
        assertEquals(com.example.taskai.TaskExecutionChannel.APP_LAUNCHER, compound.steps[2].channel)

        val clarifyOpen = com.example.taskai.IntentUnderstanding.analyze("open", orchestrator)
        assertNotNull(clarifyOpen.clarificationQuestion)
        assertTrue(clarifyOpen.steps.isEmpty())

        val clarifyYt = com.example.taskai.IntentUnderstanding.analyze("search youtube", orchestrator)
        assertNotNull(clarifyYt.clarificationQuestion)

        val ytSearch = com.example.taskai.IntentUnderstanding.analyze("search youtube for Kotlin coroutines", orchestrator)
        assertEquals(1, ytSearch.steps.size)
        assertEquals(com.example.taskai.TaskExecutionChannel.ACCESSIBILITY_AUTOMATION, ytSearch.steps.first().channel)
        assertEquals("com.google.android.youtube", ytSearch.steps.first().targetPackage)

        // Conversational phrases starting with "open" must NOT hijack to App Launcher
        val conv1 = com.example.taskai.IntentUnderstanding.analyze("Open a discussion on Kotlin best practices", orchestrator)
        assertTrue(conv1.steps.isEmpty())
        val conv2 = com.example.taskai.IntentUnderstanding.analyze("What happens when I open a file?", orchestrator)
        assertTrue(conv2.steps.isEmpty())
    }

    @Test
    fun `part 2 universal app resolver handles exact aliases ambiguity play store fallback non-launchable and camera guard`() {
        val installed = listOf(
            com.example.device.InstalledAppSummary("YouTube", "com.google.android.youtube"),
            com.example.device.InstalledAppSummary("Chat One", "com.example.chatone"),
            com.example.device.InstalledAppSummary("Chat Two", "com.example.chattwo"),
            com.example.device.InstalledAppSummary("Camera", "com.android.camera2")
        )

        val ytMatch = com.example.taskai.AppResolver.resolveApp("yt", installed)
        assertTrue(ytMatch is com.example.taskai.AppLaunchResolution.ExactMatch)
        assertEquals("com.google.android.youtube", (ytMatch as com.example.taskai.AppLaunchResolution.ExactMatch).app.packageName)

        val ambiguous = com.example.taskai.AppResolver.resolveApp("Chat", installed)
        assertTrue(ambiguous is com.example.taskai.AppLaunchResolution.AmbiguousMatches)
        assertEquals(2, (ambiguous as com.example.taskai.AppLaunchResolution.AmbiguousMatches).candidates.size)

        val notInstalled = com.example.taskai.AppResolver.resolveApp("Spotify", installed)
        assertTrue(notInstalled is com.example.taskai.AppLaunchResolution.NotInstalled)
        assertEquals("com.spotify.music", (notInstalled as com.example.taskai.AppLaunchResolution.NotInstalled).knownPackageId)

        val nonLaunchable = com.example.taskai.AppResolver.resolveApp(
            rawQuery = "com.example.hiddenservice",
            installedApps = installed,
            packageExistsChecker = { it == "com.example.hiddenservice" }
        )
        assertTrue(nonLaunchable is com.example.taskai.AppLaunchResolution.NotLaunchablePackage)

        // Explicit camera opens camera; unrelated short query does NOT trigger camera
        val camExplicit = com.example.taskai.AppResolver.resolveApp("camera", installed)
        assertTrue(camExplicit is com.example.taskai.AppLaunchResolution.ExactMatch)
        val nonCam = com.example.taskai.AppResolver.resolveApp("cam", installed)
        assertFalse(nonCam is com.example.taskai.AppLaunchResolution.ExactMatch)
    }

    @Test
    fun `part 2 app automation engine handles youtube settings whatsapp safety protected windows touch cancel and partial steps`() = runTest {
        val executedCommands = mutableListOf<String>()
        var simulatedCancelled = false

        val youtubeEngine = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.google.android.youtube" },
            visibleElementsProvider = {
                listOf(
                    com.example.automation.AccessibleUiElement("Search", "Search", "id/search", "ImageView", true, false, false)
                )
            },
            commandRunner = { cmd ->
                executedCommands.add(cmd)
                com.example.automation.AccessibilityActionResult(executed = true, verified = true, statusMessage = "OK: $cmd")
            },
            isAutomationStillActive = { !simulatedCancelled },
            wasCancelledSince = { simulatedCancelled },
            beginSession = {},
            endSession = {}
        )
        val ytReport = youtubeEngine.executeOperation("search lo-fi beats", stepDelayMs = 0L)
        assertTrue(ytReport.completed)
        assertEquals(listOf("tap Search", "type lo-fi beats", "submit_search"), executedCommands)

        // Protected system permission package must be blocked
        val protectedPkgEngine = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.google.android.permissioncontroller" },
            visibleElementsProvider = { emptyList() },
            commandRunner = { com.example.automation.AccessibilityActionResult(true, true, "OK") },
            beginSession = {},
            endSession = {}
        )
        val blockedPkgReport = protectedPkgEngine.executeOperation("scroll down", stepDelayMs = 0L)
        assertTrue(blockedPkgReport.blockedBySecurity)
        assertFalse(blockedPkgReport.completed)

        // Visible PIN / Password screen must be blocked
        val sensitiveScreenEngine = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.android.settings" },
            visibleElementsProvider = {
                listOf(com.example.automation.AccessibleUiElement("Enter your PIN to continue", "", "", "TextView", false, false, false))
            },
            commandRunner = { com.example.automation.AccessibilityActionResult(true, true, "OK") },
            beginSession = {},
            endSession = {}
        )
        val pinBlocked = sensitiveScreenEngine.executeOperation("tap Wi-Fi", stepDelayMs = 0L)
        assertTrue(pinBlocked.blockedBySecurity)

        // WhatsApp safe handler blocks delete/send
        val waReport = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.whatsapp" },
            visibleElementsProvider = { emptyList() },
            commandRunner = { com.example.automation.AccessibilityActionResult(true, true, "OK") },
            beginSession = {},
            endSession = {}
        ).executeOperation("send message hello", stepDelayMs = 0L)
        assertTrue(waReport.blockedBySecurity)
        assertFalse(waReport.completed)

        // Touch cancellation mid-sequence stops immediately
        var stepCounter = 0
        var touchTriggered = false
        val touchCancelEngine = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.google.android.youtube" },
            visibleElementsProvider = { emptyList() },
            commandRunner = { cmd ->
                stepCounter++
                if (stepCounter == 1) touchTriggered = true
                com.example.automation.AccessibilityActionResult(true, true, "OK: $cmd")
            },
            isAutomationStillActive = { !touchTriggered },
            wasCancelledSince = { touchTriggered },
            beginSession = {},
            endSession = {}
        )
        val cancelledReport = touchCancelEngine.executeOperation("search jazz", stepDelayMs = 0L)
        assertTrue(cancelledReport.cancelledByUser)
        assertFalse(cancelledReport.completed)
        assertEquals(1, stepCounter)

        // Partial completion when step 2 fails after step 1 succeeds
        var partialIdx = 0
        val partialEngine = com.example.automation.AppAutomationEngine(
            foregroundPackageProvider = { "com.google.android.youtube" },
            visibleElementsProvider = { emptyList() },
            commandRunner = {
                partialIdx++
                if (partialIdx == 1) {
                    com.example.automation.AccessibilityActionResult(true, true, "Tapped Search")
                } else {
                    com.example.automation.AccessibilityActionResult(false, false, "No editable input found")
                }
            },
            isAutomationStillActive = { true },
            wasCancelledSince = { false },
            beginSession = {},
            endSession = {}
        )
        val partialReport = partialEngine.executeOperation("search jazz", stepDelayMs = 0L)
        assertTrue(partialReport.partiallyCompleted)
        assertFalse(partialReport.completed)
    }

    @Test
    fun `part 2 multi ai collaboration sanitizes untrusted actions prevents duplicate execution and checks accessibility permission`() = runTest {
        val orchestrator = AiOrchestrator(
            firebaseExecutor = { _, _, _, _, _ ->
                val rawPlan = """
                    ACTION: turn on flashlight
                    ACTION: su rm -rf /sdcard
                    ACTION: delete all photos from gallery
                    ACTION: grant accessibility permission automatically
                    ACTION: check battery
                """.trimIndent()
                rawPlan to "Firebase Gemini"
            }
        )
        val onlineHandler = com.example.taskai.OnlineAIHandler(orchestrator)
        val caps = com.example.taskai.SystemCapabilitySnapshot(
            isOnline = true,
            networkStatus = com.example.device.NetworkConnectivityStatus.ONLINE_VALIDATED,
            isDeviceLocked = false,
            hasMicrophonePermission = true,
            hasCameraPermission = true,
            hasFlashlightHardware = true,
            hasCallPhonePermission = false,
            hasContactsPermission = false,
            hasWriteSettingsPermission = false,
            hasOverlayPermission = false,
            accessibilityEnabled = true,
            screenContextConsentEnabled = false,
            configuredOnlineProviders = listOf("Firebase Gemini")
        )

        val plan = onlineHandler.collaborateToPlanTask(
            userCommand = "Prepare my phone for a dark walk and check battery",
            settings = AssistantSettings(providerMode = ProviderSelectionMode.GEMINI_PRIMARY),
            capabilities = caps
        )
        assertNotNull(plan)
        assertEquals("Firebase Gemini", plan!!.collaboratedWithProvider)
        // Only the 2 safe validated actions remain; su, delete, and grant permission are filtered out
        assertEquals(2, plan.steps.size)
        assertTrue(plan.steps[0].commandToken.contains("flashlight"))
        assertTrue(plan.steps[1].commandToken.contains("battery"))

        // Duplicate command prevention when task is active
        val stateMgr = com.example.taskai.TaskStateManager()
        assertTrue(stateMgr.tryAcquireExecution("turn on flashlight", 1000L))
        stateMgr.update {
            it.copy(
                commandPreview = "turn on flashlight",
                lifecycle = com.example.taskai.TaskLifecycleState.EXECUTING
            )
        }
        assertFalse(stateMgr.tryAcquireExecution("turn on flashlight", 1200L))

        // PermissionChecker enforces Accessibility requirement honestly
        val autoStep = com.example.taskai.TaskStep(
            id = "s1",
            description = "Scroll down",
            channel = com.example.taskai.TaskExecutionChannel.ACCESSIBILITY_AUTOMATION,
            commandToken = "app_op:current::scroll down"
        )
        val missingNotice = com.example.taskai.PermissionChecker.checkMissingPermissionForStep(
            step = autoStep,
            capabilities = caps.copy(accessibilityEnabled = false)
        )
        assertNotNull(missingNotice)
        assertEquals(com.example.taskai.RequiredPermissionType.ACCESSIBILITY, missingNotice!!.permissionType)
    }
}




