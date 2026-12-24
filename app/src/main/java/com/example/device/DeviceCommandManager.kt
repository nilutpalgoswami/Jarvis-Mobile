package com.example.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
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

class DeviceCommandManager(private val context: Context) {

    private var isTorchOn = false

    // Known package aliases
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

    fun tryHandleCommand(
        query: String,
        userName: String,
        assistantName: String,
        telemetry: TelemetryData
    ): LocalCommandResult {
        val normalized = normalizeCommand(query)

        // 1. YouTube Specific Handling (Play vs Search vs Open)
        val youTubeResult = handleYouTubeCommand(normalized, userName)
        if (youTubeResult != null) {
            return youTubeResult
        }

        // 2. WhatsApp Messaging & Communication
        val whatsAppResult = handleWhatsAppCommand(normalized, userName)
        if (whatsAppResult != null) {
            return whatsAppResult
        }

        // 3. Web Commands ("open google", "open facebook", "search google for X")
        val webResult = handleWebCommand(normalized, userName)
        if (webResult != null) {
            return webResult
        }

        // 4. Universal App Launcher ("open X", "launch X", "start X")
        val appLaunchResult = handleAppLauncherCommand(normalized, userName)
        if (appLaunchResult != null) {
            return appLaunchResult
        }

        // 5. Hardware / Device Actions (Flashlight, Volume, Time, Date, Salutations)
        val hardwareResult = handleHardwareAndSystem(normalized, userName, assistantName)
        if (hardwareResult != null) {
            return hardwareResult
        }

        // Not handled locally -> Forward to Gemini AI reasoning layer!
        return LocalCommandResult.NotHandled
    }

    private fun normalizeCommand(raw: String): String {
        var text = raw.trim().lowercase(Locale.getDefault())

        val prefixesToStrip = listOf(
            "hey jarvis,", "hey jarvis",
            "ok jarvis,", "ok jarvis",
            "jarvis,", "jarvis",
            "please", "could you", "can you", "would you"
        )
        for (prefix in prefixesToStrip) {
            if (text.startsWith("$prefix ")) {
                text = text.removePrefix("$prefix ").trim()
            }
        }

        text = text.trimEnd('.', '?', '!', ',')
        return text.trim()
    }

    // =========================================================================
    // 1. YOUTUBE SYSTEM (OPEN vs SEARCH vs PLAY)
    // =========================================================================

    private fun handleYouTubeCommand(cmd: String, userName: String): LocalCommandResult? {
        if (!cmd.contains("youtube") && !cmd.startsWith("play ")) {
            return null
        }

        // A) Direct "open YouTube" or "launch YouTube"
        if (cmd == "open youtube" || cmd == "launch youtube" || cmd == "start youtube" || cmd == "youtube") {
            val opened = launchAppOrUrl(
                preferredPackages = listOf("com.google.android.youtube"),
                fallbackUrl = "https://www.youtube.com"
            )
            return if (opened) {
                LocalCommandResult.Handled("Opening YouTube now, $userName.", "LAUNCHED: YouTube")
            } else {
                LocalCommandResult.Handled("Sir, YouTube could not be opened.", "ERROR: YouTube launch failed")
            }
        }

        // B) "play [content] on youtube" / "play [content] in youtube"
        if (cmd.startsWith("play ") && (cmd.contains(" on youtube") || cmd.contains(" in youtube") || cmd.contains(" youtube"))) {
            var content = cmd.removePrefix("play ").trim()
            content = content.replace(" on youtube", "")
                .replace(" in youtube", "")
                .replace(" youtube", "")
                .trim()

            if (content.isNotBlank()) {
                val success = playYouTubeContent(content)
                return if (success) {
                    LocalCommandResult.Handled("Playing \"$content\" on YouTube, $userName.", "YOUTUBE: Play \"$content\"")
                } else {
                    LocalCommandResult.Handled("Sir, unable to play content on YouTube.", "ERROR: YouTube playback failed")
                }
            }
        }

        // C) "search youtube for [content]" / "search for [content] on youtube"
        if (cmd.contains("search") && cmd.contains("youtube")) {
            var content = cmd
            content = content.replace("search youtube for ", "")
                .replace("search for ", "")
                .replace(" on youtube", "")
                .replace(" in youtube", "")
                .replace("search youtube ", "")
                .trim()

            if (content.isNotBlank()) {
                val success = searchYouTube(content)
                return if (success) {
                    LocalCommandResult.Handled("Searching YouTube for \"$content\", $userName.", "YOUTUBE: Search \"$content\"")
                } else {
                    LocalCommandResult.Handled("Sir, unable to search YouTube.", "ERROR: YouTube search failed")
                }
            }
        }

        return null
    }

    private fun playYouTubeContent(query: String): Boolean {
        val encoded = URLEncoder.encode(query, "UTF-8")

        // 1. Try native YouTube app
        if (isPackageInstalled("com.google.android.youtube")) {
            try {
                val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage("com.google.android.youtube")
                    putExtra("query", query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(searchIntent)
                return true
            } catch (_: Exception) {}

            try {
                val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                    setPackage("com.google.android.youtube")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(uriIntent)
                return true
            } catch (_: Exception) {}
        }

        // 2. Fallback to Web Browser
        return try {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun searchYouTube(query: String): Boolean = playYouTubeContent(query)

    // =========================================================================
    // 2. WHATSAPP MESSAGING SYSTEM
    // =========================================================================

    private fun handleWhatsAppCommand(cmd: String, userName: String): LocalCommandResult? {
        if (!cmd.contains("whatsapp")) {
            return null
        }

        val isInstalled = isPackageInstalled("com.whatsapp") || isPackageInstalled("com.whatsapp.w4b")
        val whatsAppPkg = if (isPackageInstalled("com.whatsapp")) "com.whatsapp" else "com.whatsapp.w4b"

        // Plain open command
        if (cmd == "open whatsapp" || cmd == "launch whatsapp" || cmd == "start whatsapp" || cmd == "whatsapp") {
            if (!isInstalled) {
                return LocalCommandResult.Handled("Sir, WhatsApp is not installed on this device.", "WHATSAPP: Missing")
            }
            val opened = launchAppPackage(whatsAppPkg)
            return if (opened) {
                LocalCommandResult.Handled("Opening WhatsApp, $userName.", "LAUNCHED: WhatsApp")
            } else {
                LocalCommandResult.Handled("Sir, could not open WhatsApp.", "ERROR: WhatsApp launch failed")
            }
        }

        // Messaging command check
        val isMessageCommand = cmd.startsWith("message ") ||
                cmd.startsWith("send a message ") ||
                cmd.startsWith("send message ") ||
                cmd.startsWith("send a whatsapp message") ||
                cmd.startsWith("send whatsapp message") ||
                cmd.startsWith("whatsapp ")

        if (!isMessageCommand) {
            return null
        }

        // Parse recipient and message
        var recipient: String? = null
        var message: String? = null

        when {
            // Pattern: "... saying [message]"
            cmd.contains(" saying ") -> {
                val parts = cmd.split(" saying ", limit = 2)
                message = parts[1].trim()
                val targetPart = parts[0]
                    .removePrefix("send a whatsapp message to ")
                    .removePrefix("send whatsapp message to ")
                    .removePrefix("send a message to ")
                    .removePrefix("send message to ")
                    .removePrefix("message ")
                    .removePrefix("whatsapp ")
                    .replace(" on whatsapp", "")
                    .replace(" in whatsapp", "")
                    .trim()
                if (targetPart.isNotBlank() && targetPart != "someone" && targetPart != "whatsapp") {
                    recipient = targetPart
                }
            }

            // Pattern: "whatsapp [recipient]: [message]"
            cmd.contains(":") -> {
                val parts = cmd.split(":", limit = 2)
                message = parts[1].trim()
                recipient = parts[0]
                    .removePrefix("whatsapp ")
                    .removePrefix("send a whatsapp message to ")
                    .replace(" on whatsapp", "")
                    .trim()
            }

            // Pattern without message (e.g. "send a whatsapp message to Rahul")
            cmd.contains(" on whatsapp") || cmd.startsWith("whatsapp ") || cmd.contains("message ") -> {
                val targetPart = cmd
                    .removePrefix("send a whatsapp message to ")
                    .removePrefix("send whatsapp message to ")
                    .removePrefix("send a message to ")
                    .removePrefix("send message to ")
                    .removePrefix("message ")
                    .removePrefix("whatsapp ")
                    .replace(" on whatsapp", "")
                    .replace(" in whatsapp", "")
                    .trim()
                if (targetPart.isNotBlank() && targetPart != "someone") {
                    recipient = targetPart
                }
            }
        }

        // 1. Missing message check -> prompt user first
        if (recipient != null && message == null) {
            return LocalCommandResult.Handled(
                "Sir, what message would you like to send to $recipient on WhatsApp?",
                "WHATSAPP: Missing message"
            )
        }

        // 2. Missing recipient check -> prompt user first
        if (recipient == null && message != null) {
            return LocalCommandResult.Handled(
                "Sir, who should I send this WhatsApp message to?",
                "WHATSAPP: Missing recipient"
            )
        }

        // 3. Ambiguous command check -> prompt user
        if (recipient == null && message == null) {
            return LocalCommandResult.Handled(
                "Sir, who would you like to message on WhatsApp, and what is the message?",
                "WHATSAPP: Ambiguous command"
            )
        }

        // 4. Both recipient and message present -> verify WhatsApp availability
        if (!isInstalled) {
            return LocalCommandResult.Handled(
                "Sir, WhatsApp is not installed on this device.",
                "WHATSAPP: Missing"
            )
        }

        val sent = sendWhatsAppMessage(recipient!!, message!!, whatsAppPkg)
        return if (sent) {
            LocalCommandResult.Handled("Preparing WhatsApp message for $recipient, $userName.", "WHATSAPP: Prepared for $recipient")
        } else {
            LocalCommandResult.Handled("Sir, I could not initialize WhatsApp messaging.", "ERROR: WhatsApp send failed")
        }
    }

    private fun sendWhatsAppMessage(recipient: String, message: String, pkg: String): Boolean {
        val cleanNumber = recipient.replace(" ", "").replace("-", "")
        val isNumeric = cleanNumber.matches(Regex("^\\+?[0-9]{7,15}\$"))

        if (isNumeric) {
            val encoded = URLEncoder.encode(message, "UTF-8")
            val uri = Uri.parse("https://api.whatsapp.com/send?phone=$cleanNumber&text=$encoded")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(sendIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    // =========================================================================
    // 3. GENERAL WEB & SEARCH COMMANDS
    // =========================================================================

    private fun handleWebCommand(cmd: String, userName: String): LocalCommandResult? {
        // "open google"
        if (cmd == "open google" || cmd == "google") {
            val opened = openBrowserUrl("https://www.google.com")
            return if (opened) {
                LocalCommandResult.Handled("Opening Google, $userName.", "WEB: Google")
            } else {
                LocalCommandResult.Handled("Sir, unable to open browser.", "ERROR: Web open failed")
            }
        }

        // "open facebook"
        if (cmd == "open facebook") {
            val opened = launchAppOrUrl(listOf("com.facebook.katana"), "https://www.facebook.com")
            return if (opened) {
                LocalCommandResult.Handled("Opening Facebook, $userName.", "WEB: Facebook")
            } else {
                LocalCommandResult.Handled("Sir, unable to open Facebook.", "ERROR: Facebook open failed")
            }
        }

        // "open website [url]" / "open [domain.com]"
        if (cmd.startsWith("open website ") || (cmd.startsWith("open ") && (cmd.contains(".com") || cmd.contains(".org") || cmd.contains(".net") || cmd.contains(".io")))) {
            var url = cmd.removePrefix("open website ").removePrefix("open ").trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "https://$url"
            }
            val opened = openBrowserUrl(url)
            return if (opened) {
                LocalCommandResult.Handled("Opening requested destination, $userName.", "WEB: $url")
            } else {
                LocalCommandResult.Handled("Sir, unable to navigate to $url.", "ERROR: URL navigation failed")
            }
        }

        // "search google for [query]" / "search for [query]"
        if (cmd.startsWith("search google for ") || cmd.startsWith("search for ") || cmd.startsWith("google ")) {
            val query = cmd
                .removePrefix("search google for ")
                .removePrefix("search for ")
                .removePrefix("google ")
                .trim()

            if (query.isNotBlank()) {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val opened = openBrowserUrl("https://www.google.com/search?q=$encoded")
                return if (opened) {
                    LocalCommandResult.Handled("Searching Google for \"$query\", $userName.", "WEB_SEARCH: $query")
                } else {
                    LocalCommandResult.Handled("Sir, search operation could not be initiated.", "ERROR: Web search failed")
                }
            }
        }

        return null
    }

    private fun openBrowserUrl(url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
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
        val capitalized = appName.replaceFirstChar { it.uppercase() }

        // A) Check known system aliases first (Settings, Camera, Clock, Calculator, etc.)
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
                    speechResponse = "Sir, Calculator is not installed on this device.",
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
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                return launchStandardIntent(intent, "Browser", userName)
            }
        }

        // B) Check Alias Map
        val targetPackages = appAliases[appName]
        if (targetPackages != null) {
            val result = launchFirstAvailable(targetPackages, userName, capitalized)
            if (result != null) return result
        }

        // C) Dynamic Installed Applications Discovery via PackageManager
        val dynamicResult = findAndLaunchInstalledApp(appName, userName)
        if (dynamicResult != null) {
            return dynamicResult
        }

        // D) App is definitively not installed
        return LocalCommandResult.Handled(
            speechResponse = "Sir, $capitalized is not installed on this device.",
            systemLog = "NOT_INSTALLED: $capitalized"
        )
    }

    private fun findAndLaunchInstalledApp(targetName: String, userName: String): LocalCommandResult? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos: List<ResolveInfo> = try {
            pm.queryIntentActivities(mainIntent, 0)
        } catch (_: Exception) {
            emptyList()
        }

        for (info in resolveInfos) {
            val label = info.loadLabel(pm).toString()
            val normalizedLabel = label.lowercase(Locale.getDefault())

            if (normalizedLabel == targetName ||
                normalizedLabel.contains(targetName) ||
                targetName.contains(normalizedLabel)
            ) {
                val pkg = info.activityInfo.packageName
                val launchIntent = pm.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val success = try {
                        context.startActivity(launchIntent)
                        true
                    } catch (e: ActivityNotFoundException) {
                        false
                    } catch (e: SecurityException) {
                        false
                    } catch (_: Exception) {
                        false
                    }

                    if (success) {
                        return LocalCommandResult.Handled(
                            speechResponse = "Opening $label now, $userName.",
                            systemLog = "LAUNCHED: $label ($pkg)"
                        )
                    }
                }
            }
        }
        return null
    }

    private fun launchFirstAvailable(packages: List<String>, userName: String, displayName: String): LocalCommandResult? {
        for (pkg in packages) {
            if (isPackageInstalled(pkg)) {
                val success = launchAppPackage(pkg)
                if (success) {
                    return LocalCommandResult.Handled(
                        speechResponse = "Opening $displayName now, $userName.",
                        systemLog = "LAUNCHED: $displayName ($pkg)"
                    )
                }
            }
        }
        return null
    }

    private fun launchStandardIntent(intent: Intent, appName: String, userName: String): LocalCommandResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val success = try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }

        return if (success) {
            LocalCommandResult.Handled("Opening $appName now, $userName.", "LAUNCHED: $appName")
        } else {
            LocalCommandResult.Handled("Sir, $appName is not available on this device.", "FAILED: $appName")
        }
    }

    private fun launchAppPackage(pkg: String): Boolean {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun launchAppOrUrl(preferredPackages: List<String>, fallbackUrl: String): Boolean {
        for (pkg in preferredPackages) {
            if (isPackageInstalled(pkg) && launchAppPackage(pkg)) {
                return true
            }
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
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
        // Flashlight / Torch
        if (cmd.contains("flashlight") || cmd.contains("torch")) {
            val enable = !cmd.contains("off") && !cmd.contains("disable")
            val torchResult = setTorch(enable)
            val stateText = if (enable) "activated" else "deactivated"
            return LocalCommandResult.Handled(
                speechResponse = if (torchResult) {
                    "Illumination $stateText, $userName."
                } else {
                    "Illumination hardware is not accessible on this unit, $userName."
                },
                systemLog = "HARDWARE: Torch $stateText"
            )
        }

        // Volume Controls
        if (cmd.contains("volume") || cmd.contains("sound")) {
            when {
                cmd.contains("up") || cmd.contains("increase") || cmd.contains("raise") || cmd.contains("louder") -> {
                    adjustVolume(AudioManager.ADJUST_RAISE)
                    return LocalCommandResult.Handled("Increasing audio volume, $userName.", "HARDWARE: Volume UP")
                }
                cmd.contains("down") || cmd.contains("decrease") || cmd.contains("lower") || cmd.contains("quieter") -> {
                    adjustVolume(AudioManager.ADJUST_LOWER)
                    return LocalCommandResult.Handled("Lowering audio volume, $userName.", "HARDWARE: Volume DOWN")
                }
                cmd.contains("mute") || cmd.contains("silence") -> {
                    adjustVolume(AudioManager.ADJUST_MUTE)
                    return LocalCommandResult.Handled("Audio output muted, $userName.", "HARDWARE: Volume MUTE")
                }
            }
        }

        // Time and Date
        if (cmd == "time" || cmd.contains("what time") || cmd.contains("current time")) {
            val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            return LocalCommandResult.Handled("The time is currently $timeStr, $userName.", "SYS: Time query")
        }

        if (cmd == "date" || cmd.contains("what is today") || cmd.contains("today's date") || cmd.contains("what day is it")) {
            val dateStr = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(Date())
            return LocalCommandResult.Handled("Today is $dateStr, $userName.", "SYS: Date query")
        }

        // Identity & Core Salutations
        if (cmd.contains("who are you") || cmd.contains("what is your name") || cmd.contains("introduce yourself")) {
            return LocalCommandResult.Handled(
                "I am $assistantName: Just A Rather Very Intelligent System. Operating on Mark LIV protocols to assist and protect you, $userName.",
                "SYS: Identity reported"
            )
        }

        if (cmd == "hello" || cmd == "hi" || cmd == "hey" || cmd.contains("wake up") || cmd == "hi jarvis" || cmd == "hey jarvis") {
            return LocalCommandResult.Handled(
                "Online and fully attentive, $userName. All diagnostic protocols are standing by.",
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
                "I asked Mr. Stark if I could have a day off. He informed me that artificial intelligence doesn't experience fatigue—only firmware updates, $userName.",
                "SYS: Humor subroutine"
            )
        }

        return null
    }

    private fun setTorch(enable: Boolean): Boolean {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull() ?: return false
            cameraManager.setTorchMode(cameraId, enable)
            isTorchOn = enable
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun adjustVolume(direction: Int) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        } catch (_: Exception) {}
    }
}
