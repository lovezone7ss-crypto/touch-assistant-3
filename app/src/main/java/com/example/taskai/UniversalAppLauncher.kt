package com.example.taskai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import com.example.device.InstalledAppSummary

sealed interface AppLaunchResolution {
    data class ExactMatch(val app: InstalledAppSummary) : AppLaunchResolution
    data class AmbiguousMatches(val query: String, val candidates: List<InstalledAppSummary>) : AppLaunchResolution
    data class SpecialIntentAction(val label: String, val intentAction: String) : AppLaunchResolution
    data class NotLaunchablePackage(val label: String, val packageName: String) : AppLaunchResolution
    data class NotInstalled(val query: String, val knownPackageId: String?) : AppLaunchResolution
}

data class AppLaunchOutcome(
    val launched: Boolean,
    val verified: Boolean,
    val resolution: AppLaunchResolution,
    val message: String,
    val ambiguousOptions: List<AmbiguousAppOption> = emptyList(),
    val playStoreOffer: PlayStoreInstallOffer? = null
)

object AppAliasCatalog {
    data class KnownAppAlias(
        val canonicalName: String,
        val aliases: Set<String>,
        val knownPackages: List<String>,
        val requiresExplicitCameraRequest: Boolean = false
    )

    val knownApps: List<KnownAppAlias> = listOf(
        KnownAppAlias(
            canonicalName = "YouTube",
            aliases = setOf("youtube", "yt", "ইউটিউব", "यूट्यूब", "يوتيوب"),
            knownPackages = listOf("com.google.android.youtube")
        ),
        KnownAppAlias(
            canonicalName = "TikTok",
            aliases = setOf("tiktok", "tik tok", "টিকটক", "टिकटॉक", "تيك توك"),
            knownPackages = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
        ),
        KnownAppAlias(
            canonicalName = "Instagram",
            aliases = setOf("instagram", "insta", "ig", "ইনস্টাগ্রাম", "इंस्टाग्राम", "انستغرام"),
            knownPackages = listOf("com.instagram.android")
        ),
        KnownAppAlias(
            canonicalName = "Facebook",
            aliases = setOf("facebook", "fb", "ফেসবুক", "फेसबुक", "فيسبوك"),
            knownPackages = listOf("com.facebook.katana", "com.facebook.lite")
        ),
        KnownAppAlias(
            canonicalName = "WhatsApp",
            aliases = setOf("whatsapp", "whats app", "wa", "হোয়াটসঅ্যাপ", "व्हाट्सएप", "واتساب"),
            knownPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
        ),
        KnownAppAlias(
            canonicalName = "Telegram",
            aliases = setOf("telegram", "tg"),
            knownPackages = listOf("org.telegram.messenger", "org.thunderdog.challegram")
        ),
        KnownAppAlias(
            canonicalName = "Spotify",
            aliases = setOf("spotify"),
            knownPackages = listOf("com.spotify.music")
        ),
        KnownAppAlias(
            canonicalName = "Chrome",
            aliases = setOf("chrome", "google chrome", "ব্রাউজার"),
            knownPackages = listOf("com.android.chrome")
        ),
        KnownAppAlias(
            canonicalName = "Gmail",
            aliases = setOf("gmail", "google mail"),
            knownPackages = listOf("com.google.android.gm")
        ),
        KnownAppAlias(
            canonicalName = "Google Maps",
            aliases = setOf("maps", "google maps", "map", "navigation"),
            knownPackages = listOf("com.google.android.apps.maps")
        ),
        KnownAppAlias(
            canonicalName = "Google Play Store",
            aliases = setOf("play store", "google play", "playstore"),
            knownPackages = listOf("com.android.vending")
        ),
        KnownAppAlias(
            canonicalName = "Messages",
            aliases = setOf("messages", "sms", "text messages"),
            knownPackages = listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms")
        ),
        KnownAppAlias(
            canonicalName = "Contacts",
            aliases = setOf("contacts", "address book"),
            knownPackages = listOf("com.google.android.contacts", "com.samsung.android.app.contacts", "com.android.contacts")
        ),
        KnownAppAlias(
            canonicalName = "Clock",
            aliases = setOf("clock", "alarm", "timer"),
            knownPackages = listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage", "com.android.deskclock")
        ),
        KnownAppAlias(
            canonicalName = "Photos",
            aliases = setOf("photos", "google photos", "gallery"),
            knownPackages = listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.android.gallery3d")
        ),
        KnownAppAlias(
            canonicalName = "X",
            aliases = setOf("twitter", "x app"),
            knownPackages = listOf("com.twitter.android")
        ),
        KnownAppAlias(
            canonicalName = "Camera",
            aliases = setOf("camera", "ক্যামেরা", "कैमरा", "الكاميرا", "cámara", "camara"),
            knownPackages = listOf("com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.camera2", "com.android.camera"),
            requiresExplicitCameraRequest = true
        )
    )

    fun findAlias(query: String): KnownAppAlias? {
        val norm = query.lowercase().trim()
        return knownApps.firstOrNull { alias ->
            alias.aliases.any { it == norm } || alias.canonicalName.equals(norm, ignoreCase = true)
        }
    }
}

object AppResolver {
    fun resolveApp(
        rawQuery: String,
        installedApps: List<InstalledAppSummary>,
        packageExistsChecker: (String) -> Boolean = { false }
    ): AppLaunchResolution {
        val clean = rawQuery.trim()
            .removePrefix("the ")
            .removeSuffix(" app")
            .trim()
        val lower = clean.lowercase()
        if (lower.isBlank()) {
            return AppLaunchResolution.NotInstalled(rawQuery, null)
        }

        // System Settings & explicit sub-settings shortcuts
        when (lower) {
            "settings", "android settings", "phone settings", "system settings" ->
                return AppLaunchResolution.SpecialIntentAction("Settings", Settings.ACTION_SETTINGS)
            "wifi settings", "wi-fi settings", "wifi", "wi-fi" ->
                return AppLaunchResolution.SpecialIntentAction("Wi-Fi Settings", Settings.ACTION_WIFI_SETTINGS)
            "bluetooth settings", "bluetooth" ->
                return AppLaunchResolution.SpecialIntentAction("Bluetooth Settings", Settings.ACTION_BLUETOOTH_SETTINGS)
            "display settings" ->
                return AppLaunchResolution.SpecialIntentAction("Display Settings", Settings.ACTION_DISPLAY_SETTINGS)
            "camera", "ক্যামেরা", "कैमरा", "الكاميرا", "cámara", "camara" -> {
                val camKnown = AppAliasCatalog.findAlias(lower)
                val camInstalled = camKnown?.knownPackages?.firstNotNullOfOrNull { pkg ->
                    installedApps.firstOrNull { it.packageName == pkg }
                } ?: installedApps.firstOrNull { it.label.equals("Camera", ignoreCase = true) }
                if (camInstalled != null) {
                    return AppLaunchResolution.ExactMatch(camInstalled)
                }
                return AppLaunchResolution.SpecialIntentAction("Camera", MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            }
        }

        // 1. Exact label or package match
        val exactMatches = installedApps.filter {
            it.label.equals(clean, ignoreCase = true) || it.packageName.equals(clean, ignoreCase = true)
        }
        if (exactMatches.size == 1) return AppLaunchResolution.ExactMatch(exactMatches.first())
        if (exactMatches.size > 1) return AppLaunchResolution.AmbiguousMatches(clean, exactMatches)

        // 2. Known common app alias catalog match (e.g. YouTube, TikTok, Instagram, Facebook, WhatsApp)
        val knownAlias = AppAliasCatalog.findAlias(clean)
        if (knownAlias != null) {
            // Never accidentally launch Camera unless explicitly requested
            if (knownAlias.requiresExplicitCameraRequest && !lower.contains("camera") && !lower.contains("ক্যামেরা") && !lower.contains("कैमरा") && !lower.contains("الكاميرا")) {
                return AppLaunchResolution.NotInstalled(clean, null)
            }
            val pkgMatches = installedApps.filter { it.packageName in knownAlias.knownPackages }
            if (pkgMatches.size == 1) return AppLaunchResolution.ExactMatch(pkgMatches.first())
            if (pkgMatches.size > 1) return AppLaunchResolution.AmbiguousMatches(clean, pkgMatches)

            val labelMatches = installedApps.filter {
                it.label.equals(knownAlias.canonicalName, ignoreCase = true)
            }
            if (labelMatches.size == 1) return AppLaunchResolution.ExactMatch(labelMatches.first())
            if (labelMatches.size > 1) return AppLaunchResolution.AmbiguousMatches(clean, labelMatches)

            // Check if installed as non-launcher system/utility package
            val installedNonLauncherPkg = knownAlias.knownPackages.firstOrNull { packageExistsChecker(it) }
            if (installedNonLauncherPkg != null) {
                return AppLaunchResolution.NotLaunchablePackage(knownAlias.canonicalName, installedNonLauncherPkg)
            }
            return AppLaunchResolution.NotInstalled(knownAlias.canonicalName, knownAlias.knownPackages.firstOrNull())
        }

        // 3. Word/prefix match across installed apps (detect ambiguity cleanly instead of guessing!)
        val wordBoundaryRegex = Regex("""\b${Regex.escape(lower)}\b""")
        val strongMatches = installedApps.filter { app ->
            val lbl = app.label.lowercase()
            lbl.startsWith("$lower ") || lbl == lower || wordBoundaryRegex.containsMatchIn(lbl)
        }
        if (strongMatches.size == 1) return AppLaunchResolution.ExactMatch(strongMatches.first())
        if (strongMatches.size > 1) return AppLaunchResolution.AmbiguousMatches(clean, strongMatches.take(6))

        // 4. Careful substring match only when query is >= 4 chars
        if (lower.length >= 4) {
            val subMatches = installedApps.filter {
                it.label.lowercase().contains(lower) || it.packageName.lowercase().contains(lower)
            }
            if (subMatches.size == 1) return AppLaunchResolution.ExactMatch(subMatches.first())
            if (subMatches.size > 1) return AppLaunchResolution.AmbiguousMatches(clean, subMatches.take(6))
        }

        // 5. Direct package name passed by user that exists without launcher activity
        if (clean.contains('.') && packageExistsChecker(clean)) {
            return AppLaunchResolution.NotLaunchablePackage(clean, clean)
        }

        return AppLaunchResolution.NotInstalled(clean, null)
    }
}

class UniversalAppLauncher(private val context: Context) {
    private val appContext = context.applicationContext

    fun queryInstalledLaunchableApps(): List<InstalledAppSummary> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved
            .map { info ->
                InstalledAppSummary(
                    label = info.loadLabel(pm).toString().trim(),
                    packageName = info.activityInfo.packageName
                )
            }
            .filter { it.packageName != appContext.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun resolveApp(
        rawQuery: String,
        installedApps: List<InstalledAppSummary> = queryInstalledLaunchableApps(),
        packageExistsChecker: (String) -> Boolean = { pkg -> isPackageInstalledOnDevice(pkg) }
    ): AppLaunchResolution = AppResolver.resolveApp(rawQuery, installedApps, packageExistsChecker)

    fun launchApp(rawQuery: String): AppLaunchOutcome {
        val resolution = resolveApp(rawQuery)
        return executeResolution(resolution)
    }

    fun launchExactPackage(packageName: String, displayLabel: String = packageName): AppLaunchOutcome {
        val resolution = AppLaunchResolution.ExactMatch(InstalledAppSummary(displayLabel, packageName))
        return executeResolution(resolution)
    }

    fun executeResolution(resolution: AppLaunchResolution): AppLaunchOutcome {
        return when (resolution) {
            is AppLaunchResolution.ExactMatch -> {
                val started = startPackageLauncherIntent(resolution.app.packageName)
                if (started) {
                    AppLaunchOutcome(
                        launched = true,
                        verified = true,
                        resolution = resolution,
                        message = "Opened ${resolution.app.label}."
                    )
                } else {
                    AppLaunchOutcome(
                        launched = false,
                        verified = false,
                        resolution = resolution,
                        message = "${resolution.app.label} (${resolution.app.packageName}) cannot be opened with a standard launcher intent or was blocked by Android."
                    )
                }
            }
            is AppLaunchResolution.SpecialIntentAction -> {
                val started = startSettingsOrSystemAction(resolution.intentAction)
                AppLaunchOutcome(
                    launched = started,
                    verified = started,
                    resolution = resolution,
                    message = if (started) "Opened ${resolution.label}." else "Could not open ${resolution.label} on this Android device."
                )
            }
            is AppLaunchResolution.AmbiguousMatches -> {
                val options = resolution.candidates.map { AmbiguousAppOption(it.label, it.packageName) }
                val names = options.joinToString(", ") { it.label }
                AppLaunchOutcome(
                    launched = false,
                    verified = false,
                    resolution = resolution,
                    message = "Multiple apps match \"${resolution.query}\": $names. Which one should I open?",
                    ambiguousOptions = options
                )
            }
            is AppLaunchResolution.NotLaunchablePackage -> {
                AppLaunchOutcome(
                    launched = false,
                    verified = false,
                    resolution = resolution,
                    message = "${resolution.label} (${resolution.packageName}) is installed on the device, but it does not expose a launchable main screen."
                )
            }
            is AppLaunchResolution.NotInstalled -> {
                val offer = PlayStoreInstallOffer(resolution.query, resolution.knownPackageId)
                AppLaunchOutcome(
                    launched = false,
                    verified = false,
                    resolution = resolution,
                    message = "\"${resolution.query}\" is not installed on this device. You can open its official Google Play Store page below.",
                    playStoreOffer = offer
                )
            }
        }
    }

    fun openPlayStoreListing(appNameOrQuery: String, knownPackageId: String? = null): Boolean {
        val pkg = knownPackageId?.takeIf { it.isNotBlank() }
        val marketUri = if (pkg != null) {
            Uri.parse("market://details?id=$pkg")
        } else {
            Uri.parse("market://search?q=${Uri.encode(appNameOrQuery)}")
        }
        val webUri = if (pkg != null) {
            Uri.parse("https://play.google.com/store/apps/details?id=$pkg")
        } else {
            Uri.parse("https://play.google.com/store/search?q=${Uri.encode(appNameOrQuery)}&c=apps")
        }
        return try {
            val marketIntent = Intent(Intent.ACTION_VIEW, marketUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (marketIntent.resolveActivity(appContext.packageManager) != null) {
                appContext.startActivity(marketIntent)
                true
            } else {
                val webIntent = Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (webIntent.resolveActivity(appContext.packageManager) != null) {
                    appContext.startActivity(webIntent)
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun startPackageLauncherIntent(packageName: String): Boolean {
        return try {
            val pm = appContext.packageManager
            val launch = pm.getLaunchIntentForPackage(packageName) ?: return false
            if (launch.resolveActivity(pm) == null) return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(launch)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startSettingsOrSystemAction(action: String): Boolean {
        return try {
            val pm = appContext.packageManager
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(pm) == null) return false
            appContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isPackageInstalledOnDevice(packageName: String): Boolean {
        return try {
            val pm = appContext.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
