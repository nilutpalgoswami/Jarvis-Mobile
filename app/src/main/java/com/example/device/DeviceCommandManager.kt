package com.example.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import com.example.data.model.TelemetryData
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class LocalCommandResult {
    data class Handled(
        val speechResponse: String,
        val systemLog: String? = null
    ) : LocalCommandResult()

    object NotHandled : LocalCommandResult()
}

open class DeviceCommandManager(private val context: Context) {

    private var lastKnownTorchState = false

    private val appAliases = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "chrome" to listOf("com.android.chrome"),
        "google chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome"),
        "internet" to listOf("com.android.chrome"),
        "instagram" to listOf("com.instagram.android"),
        "insta" to listOf("com.instagram.android"),
        "ig" to listOf("com.instagram.android"),
        "spotify" to listOf("com.spotify.music"),
        "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "gmail" to listOf("com.google.android.gm"),
        "email" to listOf("com.google.android.gm"),
        "mail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "navigation" to listOf("com.google.android.apps.maps"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "calc" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "netflix" to listOf("com.netflix.mediaclient", "com.netflix.ninja"),
        "facebook" to listOf("com.facebook.katana"),
        "fb" to listOf("com.facebook.katana"),
        "twitter" to listOf("com.twitter.android"),
        "x" to listOf("com.twitter.android"),
        "play store" to listOf("com.android.vending"),
        "google play" to listOf("com.android.vending"),
        "store" to listOf("com.android.vending")
    )

    companion object {
        private val DOMAIN_REGEX = Regex("^(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(?:/\\S*)?$")

        internal fun validateWebUrl(rawInput: String): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty() || trimmed.contains(' ') || trimmed.contains('\n') || trimmed.contains('\t')) {
                return null
            }
            val lower = trimmed.lowercase(Locale.US)
            if (lower.startsWith("javascript:") ||
                lower.startsWith("file:") ||
                lower.startsWith("data:") ||
                lower.startsWith("content:") ||
                lower.startsWith("intent:")
            ) {
                return null
            }
            val withScheme = if (lower.startsWith("http://") || lower.startsWith("https://")) {
                trimmed
            } else {
                if (!DOMAIN_REGEX.matches(trimmed)) return null
                "https://$trimmed"
            }
            val uri = Uri.parse(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
            val host = uri.host?.lowercase(Locale.US) ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (host.isBlank() || !host.contains('.')) return null
            return uri.toString()
        }

        internal fun normalizeCommand(raw: String): String {
            var text = raw.trim().lowercase(Locale.US)
            val prefixesToStrip = listOf(
                "hey jarvis,", "hey jarvis",
                "ok jarvis,", "ok jarvis",
                "jarvis,", "jarvis",
                "please", "could you", "can you", "would you"
            )
            var changed = true
            while (changed) {
                changed = false
                for (prefix in prefixesToStrip) {
                    if (text.startsWith("$prefix ")) {
                        text = text.removePrefix("$prefix ").trim()
                        changed = true
                    }
                }
            }
            text = text.trimEnd('.', '?', '!', ',')
            return text.trim()
        }
    }

    open fun tryHandleCommand(
        query: String,
        userName: String,
        assistantName: String,
        telemetry: TelemetryData
    ): LocalCommandResult {
        val normalized = normalizeCommand(query)
        if (normalized.isEmpty()) return LocalCommandResult.NotHandled

        // 1. YouTube Specific Handling (Open vs Search/Play search)
        val youTubeResult = handleYouTubeCommand(normalized, userName)
        if (youTubeResult != null) return youTubeResult

        // 2. WhatsApp Messaging & Communication
        val whatsAppResult = handleWhatsAppCommand(normalized, userName)
        if (whatsAppResult != null) return whatsAppResult

        // 3. Web Commands ("open google", "open facebook", "open website X", "search google for X")
        val webResult = handleWebCommand(normalized, userName)
        if (webResult != null) return webResult

        // 4. Universal App Launcher ("open X", "launch X", "start X")
        val appLaunchResult = handleAppLauncherCommand(normalized, userName)
        if (appLaunchResult != null) return appLaunchResult

        // 5. Hardware / Device Actions (Flashlight, Volume, Time, Date, Salutations)
        val hardwareResult = handleHardwareAndSystem(normalized, userName, assistantName)
        if (hardwareResult != null) return hardwareResult

        // Not handled locally -> Forward to Gemini AI reasoning layer
        return LocalCommandResult.NotHandled
    }

    // =========================================================================
    // 1. YOUTUBE SYSTEM (OPEN vs SEARCH)
    // =========================================================================

    private fun handleYouTubeCommand(cmd: String, userName: String): LocalCommandResult? {
        if (!cmd.contains("youtube") && !cmd.startsWith("play ")) {
            return null
        }

        // A) Direct "open YouTube"
        if (cmd == "open youtube" || cmd == "launch youtube" || cmd == "start youtube" || cmd == "youtube") {
            return when (launchAppOrUrl(listOf("com.google.android.youtube"), "https://www.youtube.com")) {
                LaunchOutcome.APP -> LocalCommandResult.Handled(
                    "Opening the YouTube app, $userName.",
                    "LAUNCHED: YouTube (app)"
                )
                LaunchOutcome.WEB -> LocalCommandResult.Handled(
                    "YouTube app is unavailable, so I opened YouTube in your browser, $userName.",
                    "LAUNCHED: YouTube (browser fallback)"
                )
                is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                    "Unable to open YouTube, $userName. No compatible app or browser responded.",
                    "ERROR: YouTube launch failed"
                )
            }
        }

        // B) "play [content] on youtube" / "play [content] in youtube"
        if (cmd.startsWith("play ") && (cmd.contains(" on youtube") || cmd.contains(" in youtube") || cmd.contains(" youtube"))) {
            val content = cmd.removePrefix("play ")
                .replace(" on youtube", "")
                .replace(" in youtube", "")
                .replace(" youtube", "")
                .trim()

            if (content.isNotBlank()) {
                val outcome = openYouTubeSearch(content)
                return when (outcome) {
                    LaunchOutcome.APP -> LocalCommandResult.Handled(
                        "Opening YouTube search for \"$content\", $userName. Select a video to start playback.",
                        "YOUTUBE: Opened app search for \"$content\""
                    )
                    LaunchOutcome.WEB -> LocalCommandResult.Handled(
                        "Opening YouTube search for \"$content\" in your browser, $userName. Select a video to play.",
                        "YOUTUBE: Opened browser search for \"$content\""
                    )
                    is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                        "Unable to open YouTube search for \"$content\", $userName.",
                        "ERROR: YouTube search failed (${outcome.reason})"
                    )
                }
            }
        }

        // C) "search youtube for [content]" / "search for [content] on youtube"
        if (cmd.contains("search") && cmd.contains("youtube")) {
            val content = cmd
                .replace("search youtube for ", "")
                .replace("search for ", "")
                .replace(" on youtube", "")
                .replace(" in youtube", "")
                .replace("search youtube ", "")
                .trim()

            if (content.isNotBlank()) {
                val outcome = openYouTubeSearch(content)
                return when (outcome) {
                    LaunchOutcome.APP -> LocalCommandResult.Handled(
                        "Searching YouTube for \"$content\", $userName.",
                        "YOUTUBE: App search \"$content\""
                    )
                    LaunchOutcome.WEB -> LocalCommandResult.Handled(
                        "Searching YouTube for \"$content\" in your browser, $userName.",
                        "YOUTUBE: Browser search \"$content\""
                    )
                    is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                        "Unable to search YouTube, $userName.",
                        "ERROR: YouTube search failed (${outcome.reason})"
                    )
                }
            }
        }

        return null
    }

    private fun openYouTubeSearch(query: String): LaunchOutcome {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "https://www.youtube.com/results?search_query=$encoded"

        if (isPackageInstalled("com.google.android.youtube")) {
            try {
                val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage("com.google.android.youtube")
                    putExtra("query", query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(searchIntent)
                return LaunchOutcome.APP
            } catch (_: Exception) {}

            try {
                val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                    setPackage("com.google.android.youtube")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(uriIntent)
                return LaunchOutcome.APP
            } catch (_: Exception) {}
        }

        return openBrowserUrl(searchUrl)
    }

    // =========================================================================
    // 2. WHATSAPP MESSAGING SYSTEM (NEVER CLAIMS AUTO-SEND)
    // =========================================================================

    private fun handleWhatsAppCommand(cmd: String, userName: String): LocalCommandResult? {
        if (!cmd.contains("whatsapp")) return null

        val standardInstalled = isPackageInstalled("com.whatsapp")
        val businessInstalled = isPackageInstalled("com.whatsapp.w4b")
        val isInstalled = standardInstalled || businessInstalled
        val whatsAppPkg = if (standardInstalled) "com.whatsapp" else "com.whatsapp.w4b"

        // Plain open command
        if (cmd == "open whatsapp" || cmd == "launch whatsapp" || cmd == "start whatsapp" || cmd == "whatsapp") {
            if (!isInstalled) {
                return LocalCommandResult.Handled(
                    "WhatsApp is not installed on this device, $userName.",
                    "WHATSAPP: Missing"
                )
            }
            val result = launchAppPackage(whatsAppPkg)
            return if (result == null) {
                LocalCommandResult.Handled("Opening WhatsApp, $userName.", "LAUNCHED: WhatsApp ($whatsAppPkg)")
            } else {
                LocalCommandResult.Handled("Could not open WhatsApp ($result), $userName.", "ERROR: WhatsApp launch failed ($result)")
            }
        }

        val isMessageCommand = cmd.startsWith("message ") ||
            cmd.startsWith("send a message ") ||
            cmd.startsWith("send message ") ||
            cmd.startsWith("send a whatsapp message") ||
            cmd.startsWith("send whatsapp message") ||
            cmd.startsWith("whatsapp ")

        if (!isMessageCommand) return null

        var recipient: String? = null
        var message: String? = null

        when {
            cmd.contains(" saying ") -> {
                val parts = cmd.split(" saying ", limit = 2)
                message = parts[1].trim().takeIf { it.isNotBlank() }
                val targetPart = cleanWhatsAppRecipient(parts[0])
                if (targetPart.isNotBlank() && targetPart != "someone" && targetPart != "whatsapp") {
                    recipient = targetPart
                }
            }

            cmd.contains(":") -> {
                val parts = cmd.split(":", limit = 2)
                message = parts[1].trim().takeIf { it.isNotBlank() }
                val targetPart = cleanWhatsAppRecipient(parts[0])
                if (targetPart.isNotBlank() && targetPart != "someone" && targetPart != "whatsapp") {
                    recipient = targetPart
                }
            }

            cmd.contains(" on whatsapp") || cmd.startsWith("whatsapp ") || cmd.contains("message ") -> {
                val targetPart = cleanWhatsAppRecipient(cmd)
                if (targetPart.isNotBlank() && targetPart != "someone" && targetPart != "whatsapp") {
                    recipient = targetPart
                }
            }
        }

        if (recipient != null && message == null) {
            return LocalCommandResult.Handled(
                "What message would you like to prepare for $recipient on WhatsApp, $userName?",
                "WHATSAPP: Missing message"
            )
        }

        if (recipient == null && message != null) {
            return LocalCommandResult.Handled(
                "Who should I prepare this WhatsApp message for, $userName?",
                "WHATSAPP: Missing recipient"
            )
        }

        if (recipient == null && message == null) {
            return LocalCommandResult.Handled(
                "Who would you like to message on WhatsApp, and what should the message say, $userName?",
                "WHATSAPP: Ambiguous command"
            )
        }

        if (!isInstalled) {
            return LocalCommandResult.Handled(
                "WhatsApp is not installed on this device, $userName.",
                "WHATSAPP: Missing"
            )
        }

        val cleanNumber = recipient!!.replace(" ", "").replace("-", "")
        val isNumeric = cleanNumber.matches(Regex("^\\+?[0-9]{7,15}\$"))

        val failureReason = openWhatsAppCompose(cleanNumber, isNumeric, message!!, whatsAppPkg)
        return if (failureReason == null) {
            if (isNumeric) {
                LocalCommandResult.Handled(
                    "Opened WhatsApp chat compose for $recipient, $userName. Review the message and tap Send in WhatsApp.",
                    "WHATSAPP: Opened compose for numeric recipient"
                )
            } else {
                LocalCommandResult.Handled(
                    "Opened WhatsApp share picker with your message, $userName. Choose $recipient and tap Send in WhatsApp.",
                    "WHATSAPP: Opened share picker (message not auto-sent)"
                )
            }
        } else {
            LocalCommandResult.Handled(
                "Could not open WhatsApp compose ($failureReason), $userName.",
                "ERROR: WhatsApp compose failed ($failureReason)"
            )
        }
    }

    private fun cleanWhatsAppRecipient(raw: String): String {
        return raw
            .replace(" on whatsapp", "")
            .replace(" in whatsapp", "")
            .removePrefix("send a whatsapp message to ")
            .removePrefix("send whatsapp message to ")
            .removePrefix("send a whatsapp message ")
            .removePrefix("send whatsapp message ")
            .removePrefix("send a message to ")
            .removePrefix("send message to ")
            .removePrefix("send a message ")
            .removePrefix("send message ")
            .removePrefix("message to ")
            .removePrefix("message ")
            .removePrefix("whatsapp to ")
            .removePrefix("whatsapp ")
            .removePrefix("to ")
            .trim()
    }

    private fun openWhatsAppCompose(
        cleanNumber: String,
        isNumeric: Boolean,
        message: String,
        pkg: String
    ): String? {
        return try {
            val intent = if (isNumeric) {
                val encoded = URLEncoder.encode(message, "UTF-8")
                val uri = Uri.parse("https://api.whatsapp.com/send?phone=$cleanNumber&text=$encoded")
                Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            "Activity not found"
        } catch (_: SecurityException) {
            "Permission denied"
        } catch (e: Exception) {
            e.localizedMessage ?: "Launch error"
        }
    }

    // =========================================================================
    // 3. GENERAL WEB & SEARCH COMMANDS
    // =========================================================================

    private fun handleWebCommand(cmd: String, userName: String): LocalCommandResult? {
        if (cmd == "open google" || cmd == "google") {
            return when (val outcome = openBrowserUrl("https://www.google.com")) {
                LaunchOutcome.WEB, LaunchOutcome.APP -> LocalCommandResult.Handled(
                    "Opening Google in your browser, $userName.",
                    "WEB: Google"
                )
                is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                    "Unable to open browser (${outcome.reason}), $userName.",
                    "ERROR: Web open failed (${outcome.reason})"
                )
            }
        }

        if (cmd == "open facebook") {
            return when (val outcome = launchAppOrUrl(listOf("com.facebook.katana"), "https://www.facebook.com")) {
                LaunchOutcome.APP -> LocalCommandResult.Handled("Opening Facebook app, $userName.", "LAUNCHED: Facebook (app)")
                LaunchOutcome.WEB -> LocalCommandResult.Handled("Facebook app is unavailable, so I opened Facebook in your browser, $userName.", "WEB: Facebook (fallback)")
                is LaunchOutcome.FAILED -> LocalCommandResult.Handled("Unable to open Facebook (${outcome.reason}), $userName.", "ERROR: Facebook open failed")
            }
        }

        if (cmd.startsWith("open website ")) {
            val rawTarget = cmd.removePrefix("open website ").trim()
            val validUrl = validateWebUrl(rawTarget)
                ?: return LocalCommandResult.Handled(
                    "That does not look like a valid HTTP or HTTPS web address, $userName.",
                    "ERROR: Rejected invalid URL"
                )
            return when (val outcome = openBrowserUrl(validUrl)) {
                LaunchOutcome.WEB, LaunchOutcome.APP -> LocalCommandResult.Handled(
                    "Opening $validUrl in your browser, $userName.",
                    "WEB: $validUrl"
                )
                is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                    "Unable to navigate to $validUrl (${outcome.reason}), $userName.",
                    "ERROR: URL navigation failed (${outcome.reason})"
                )
            }
        }

        if (cmd.startsWith("open ") && !cmd.removePrefix("open ").contains(' ')) {
            val candidate = cmd.removePrefix("open ").trim()
            val looksLikeDomain = candidate.contains('.') && DOMAIN_REGEX.matches(candidate)
            if (looksLikeDomain) {
                val validUrl = validateWebUrl(candidate)
                if (validUrl != null) {
                    return when (val outcome = openBrowserUrl(validUrl)) {
                        LaunchOutcome.WEB, LaunchOutcome.APP -> LocalCommandResult.Handled(
                            "Opening $validUrl in your browser, $userName.",
                            "WEB: $validUrl"
                        )
                        is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                            "Unable to navigate to $validUrl (${outcome.reason}), $userName.",
                            "ERROR: URL navigation failed (${outcome.reason})"
                        )
                    }
                }
            }
        }

        if (cmd.startsWith("search google for ") || cmd.startsWith("search for ") || cmd.startsWith("google ")) {
            val query = cmd
                .removePrefix("search google for ")
                .removePrefix("search for ")
                .removePrefix("google ")
                .trim()

            if (query.isNotBlank()) {
                val encoded = URLEncoder.encode(query, "UTF-8")
                return when (val outcome = openBrowserUrl("https://www.google.com/search?q=$encoded")) {
                    LaunchOutcome.WEB, LaunchOutcome.APP -> LocalCommandResult.Handled(
                        "Opening Google search for \"$query\", $userName.",
                        "WEB_SEARCH: $query"
                    )
                    is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                        "Unable to open web search (${outcome.reason}), $userName.",
                        "ERROR: Web search failed (${outcome.reason})"
                    )
                }
            }
        }

        return null
    }

    private fun openBrowserUrl(url: String): LaunchOutcome {
        val validated = validateWebUrl(url) ?: return LaunchOutcome.FAILED("Invalid URL scheme or host")
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(validated)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            LaunchOutcome.WEB
        } catch (_: ActivityNotFoundException) {
            LaunchOutcome.FAILED("No browser app found")
        } catch (_: SecurityException) {
            LaunchOutcome.FAILED("Permission denied")
        } catch (e: Exception) {
            LaunchOutcome.FAILED(e.localizedMessage ?: "Launch error")
        }
    }

    // =========================================================================
    // 4. UNIVERSAL APP LAUNCHER SYSTEM
    // =========================================================================

    private fun handleAppLauncherCommand(cmd: String, userName: String): LocalCommandResult? {
        val triggers = listOf("open ", "launch ", "start ", "run ")
        val trigger = triggers.firstOrNull { cmd.startsWith(it) } ?: return null

        var appName = cmd.removePrefix(trigger).trim()
        appName = appName.removeSuffix(" app")
            .removeSuffix(" application")
            .trim()

        if (appName.isBlank()) return null
        val capitalized = appName.replaceFirstChar { it.uppercase(Locale.US) }

        when (appName) {
            "settings", "setting" -> {
                return launchStandardIntent(Intent(Settings.ACTION_SETTINGS), "Settings", userName)
            }
            "camera" -> {
                return launchStandardIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Camera", userName)
            }
            "calculator", "calc" -> {
                val resolved = launchFirstAvailable(listOf("com.google.android.calculator", "com.android.calculator2"), userName, "Calculator")
                return resolved ?: findAndLaunchInstalledApp("calculator", userName) ?: LocalCommandResult.Handled(
                    speechResponse = "Calculator is not installed on this device, $userName.",
                    systemLog = "NOT_INSTALLED: Calculator"
                )
            }
            "clock", "alarm", "alarms", "timer" -> {
                return launchStandardIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Clock", userName)
            }
            "calendar" -> {
                return launchStandardIntent(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI), "Calendar", userName)
            }
            "contacts", "people" -> {
                return launchStandardIntent(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI), "Contacts", userName)
            }
            "phone", "dialer" -> {
                return launchStandardIntent(Intent(Intent.ACTION_DIAL), "Phone", userName)
            }
            "messages", "sms", "messaging" -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_MESSAGING)
                }
                return launchStandardIntent(intent, "Messages", userName)
            }
            "mail", "email", "gmail" -> {
                val resolved = launchFirstAvailable(listOf("com.google.android.gm"), userName, "Gmail")
                if (resolved != null) return resolved
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_EMAIL)
                }
                return launchStandardIntent(intent, "Email", userName)
            }
            "maps", "google maps", "navigation" -> {
                val resolved = launchFirstAvailable(listOf("com.google.android.apps.maps"), userName, "Maps")
                if (resolved != null) return resolved
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
                return launchStandardIntent(intent, "Maps", userName)
            }
            "chrome", "google chrome", "browser" -> {
                val resolved = launchFirstAvailable(listOf("com.android.chrome"), userName, "Chrome")
                if (resolved != null) return resolved
                return when (openBrowserUrl("https://www.google.com")) {
                    LaunchOutcome.WEB, LaunchOutcome.APP -> LocalCommandResult.Handled(
                        "Chrome is not installed, so I opened your default browser, $userName.",
                        "LAUNCHED: Browser (fallback)"
                    )
                    is LaunchOutcome.FAILED -> LocalCommandResult.Handled(
                        "No browser app is available on this device, $userName.",
                        "FAILED: Browser"
                    )
                }
            }
        }

        val targetPackages = appAliases[appName]
        if (targetPackages != null) {
            val result = launchFirstAvailable(targetPackages, userName, capitalized)
            if (result != null) return result
        }

        val dynamicResult = findAndLaunchInstalledApp(appName, userName)
        if (dynamicResult != null) return dynamicResult

        return LocalCommandResult.Handled(
            speechResponse = "$capitalized does not appear to be installed on this device, $userName.",
            systemLog = "NOT_INSTALLED: $capitalized"
        )
    }

    private fun findAndLaunchInstalledApp(targetName: String, userName: String): LocalCommandResult? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos: List<ResolveInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        // Ranked matching to prevent short app labels (e.g. "X", "TV") from matching unrelated commands.
        val exactMatches = mutableListOf<Pair<ResolveInfo, String>>()
        val prefixMatches = mutableListOf<Pair<ResolveInfo, String>>()
        val wordMatches = mutableListOf<Pair<ResolveInfo, String>>()

        for (info in resolveInfos) {
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) continue
            val normalizedLabel = label.lowercase(Locale.US)
            when {
                normalizedLabel == targetName -> exactMatches.add(info to label)
                targetName.length >= 3 && normalizedLabel.startsWith(targetName) -> prefixMatches.add(info to label)
                targetName.length >= 3 && normalizedLabel.split(Regex("\\s+")).any { it == targetName } -> {
                    wordMatches.add(info to label)
                }
            }
        }

        val bestMatch = exactMatches.firstOrNull()
            ?: prefixMatches.firstOrNull()
            ?: wordMatches.firstOrNull()
            ?: return null

        val (info, label) = bestMatch
        val pkg = info.activityInfo.packageName
        val failure = launchAppPackage(pkg)
        return if (failure == null) {
            LocalCommandResult.Handled(
                speechResponse = "Opening $label, $userName.",
                systemLog = "LAUNCHED: $label ($pkg)"
            )
        } else {
            LocalCommandResult.Handled(
                speechResponse = "Found $label, but could not launch it ($failure), $userName.",
                systemLog = "FAILED: $label ($pkg) - $failure"
            )
        }
    }

    private fun launchFirstAvailable(
        packages: List<String>,
        userName: String,
        displayName: String
    ): LocalCommandResult? {
        for (pkg in packages) {
            if (isPackageInstalled(pkg)) {
                val failure = launchAppPackage(pkg)
                if (failure == null) {
                    return LocalCommandResult.Handled(
                        speechResponse = "Opening $displayName, $userName.",
                        systemLog = "LAUNCHED: $displayName ($pkg)"
                    )
                }
            }
        }
        return null
    }

    private fun launchStandardIntent(intent: Intent, appName: String, userName: String): LocalCommandResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val failure = try {
            context.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            "Activity not found"
        } catch (_: SecurityException) {
            "Permission denied"
        } catch (e: Exception) {
            e.localizedMessage ?: "Launch error"
        }

        return if (failure == null) {
            LocalCommandResult.Handled("Opening $appName, $userName.", "LAUNCHED: $appName")
        } else {
            LocalCommandResult.Handled(
                "$appName is not available on this device ($failure), $userName.",
                "FAILED: $appName ($failure)"
            )
        }
    }

    private fun launchAppPackage(pkg: String): String? {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return "No launcher activity"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            "Activity not found"
        } catch (_: SecurityException) {
            "Permission denied"
        } catch (e: Exception) {
            e.localizedMessage ?: "Launch error"
        }
    }

    private fun launchAppOrUrl(preferredPackages: List<String>, fallbackUrl: String): LaunchOutcome {
        for (pkg in preferredPackages) {
            if (isPackageInstalled(pkg) && launchAppPackage(pkg) == null) {
                return LaunchOutcome.APP
            }
        }
        return openBrowserUrl(fallbackUrl)
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    // =========================================================================
    // 5. HARDWARE & LOCAL SYSTEM ACTIONS
    // =========================================================================

    private fun handleHardwareAndSystem(cmd: String, userName: String, assistantName: String): LocalCommandResult? {
        if (cmd.contains("flashlight") || cmd.contains("torch")) {
            val enable = !cmd.contains("off") && !cmd.contains("disable")
            val failure = setTorch(enable)
            val stateText = if (enable) "on" else "off"
            return if (failure == null) {
                LocalCommandResult.Handled(
                    speechResponse = "Flashlight turned $stateText, $userName.",
                    systemLog = "HARDWARE: Torch $stateText"
                )
            } else {
                LocalCommandResult.Handled(
                    speechResponse = "Flashlight is not available ($failure), $userName.",
                    systemLog = "HARDWARE_ERR: Torch $stateText failed ($failure)"
                )
            }
        }

        if (cmd.contains("volume") || cmd.contains("sound")) {
            when {
                cmd.contains("up") || cmd.contains("increase") || cmd.contains("raise") || cmd.contains("louder") -> {
                    val failure = adjustVolume(AudioManager.ADJUST_RAISE)
                    return if (failure == null) {
                        LocalCommandResult.Handled("Increasing media volume, $userName.", "HARDWARE: Volume UP")
                    } else {
                        LocalCommandResult.Handled("Could not adjust volume ($failure), $userName.", "HARDWARE_ERR: Volume UP ($failure)")
                    }
                }
                cmd.contains("down") || cmd.contains("decrease") || cmd.contains("lower") || cmd.contains("quieter") -> {
                    val failure = adjustVolume(AudioManager.ADJUST_LOWER)
                    return if (failure == null) {
                        LocalCommandResult.Handled("Lowering media volume, $userName.", "HARDWARE: Volume DOWN")
                    } else {
                        LocalCommandResult.Handled("Could not adjust volume ($failure), $userName.", "HARDWARE_ERR: Volume DOWN ($failure)")
                    }
                }
                cmd.contains("mute") || cmd.contains("silence") -> {
                    val failure = adjustVolume(AudioManager.ADJUST_MUTE)
                    return if (failure == null) {
                        LocalCommandResult.Handled("Media volume muted, $userName.", "HARDWARE: Volume MUTE")
                    } else {
                        LocalCommandResult.Handled("Could not mute media volume ($failure), $userName.", "HARDWARE_ERR: Volume MUTE ($failure)")
                    }
                }
            }
        }

        if (cmd == "time" || cmd.contains("what time") || cmd.contains("current time")) {
            val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            return LocalCommandResult.Handled("The time is currently $timeStr, $userName.", "SYS: Time query")
        }

        if (cmd == "date" || cmd.contains("what is today") || cmd.contains("today's date") || cmd.contains("what day is it")) {
            val dateStr = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(Date())
            return LocalCommandResult.Handled("Today is $dateStr, $userName.", "SYS: Date query")
        }

        if (cmd.contains("who are you") || cmd.contains("what is your name") || cmd.contains("introduce yourself")) {
            return LocalCommandResult.Handled(
                "I am $assistantName, your Android voice and AI assistant, $userName.",
                "SYS: Identity reported"
            )
        }

        if (cmd == "hello" || cmd == "hi" || cmd == "hey" || cmd.contains("wake up") || cmd == "hi jarvis" || cmd == "hey jarvis") {
            return LocalCommandResult.Handled(
                "Online and ready, $userName.",
                "SYS: Salutation acknowledged"
            )
        }

        if (cmd.contains("thank you") || cmd == "thanks") {
            return LocalCommandResult.Handled(
                "Always at your service, $userName.",
                "SYS: Acknowledged"
            )
        }

        if (cmd.contains("tell me a joke") || cmd == "joke") {
            return LocalCommandResult.Handled(
                "Why do programmers prefer dark mode? Because light attracts bugs, $userName.",
                "SYS: Humor subroutine"
            )
        }

        return null
    }

    private fun setTorch(enable: Boolean): String? {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "Camera service unavailable"
        return try {
            val flashCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                try {
                    val chars = cameraManager.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } catch (_: Exception) {
                    false
                }
            } ?: return "No flash hardware found"
            cameraManager.setTorchMode(flashCameraId, enable)
            lastKnownTorchState = enable
            null
        } catch (_: CameraAccessException) {
            "Camera flash access denied or in use"
        } catch (_: SecurityException) {
            "Permission denied"
        } catch (e: Exception) {
            e.localizedMessage ?: "Flashlight error"
        }
    }

    private fun adjustVolume(direction: Int): String? {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "Audio service unavailable"
        return try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            null
        } catch (_: SecurityException) {
            "Blocked by Do Not Disturb or system policy"
        } catch (e: Exception) {
            e.localizedMessage ?: "Audio error"
        }
    }

    private sealed class LaunchOutcome {
        object APP : LaunchOutcome()
        object WEB : LaunchOutcome()
        data class FAILED(val reason: String) : LaunchOutcome()
    }
}
