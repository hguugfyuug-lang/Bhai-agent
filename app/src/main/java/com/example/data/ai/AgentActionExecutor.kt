package com.example.data.ai

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import androidx.core.net.toUri
import com.example.service.BhaiAccessibilityService

data class StepExecutionResult(
    val success: Boolean,
    val message: String,
)

class AgentActionExecutor(private val context: Context) {

    /**
     * Lists user-launchable app labels via Play-compliant <queries> ACTION_MAIN/CATEGORY_LAUNCHER.
     */
    fun getInstalledAppNames(maxCount: Int = 45): List<String> {
        return try {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                .mapNotNull { info ->
                    val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                    if (label.isNotEmpty() && info.activityInfo.packageName != context.packageName) label else null
                }
                .distinct()
                .sorted()
                .take(maxCount)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun execute(step: PilotStep): StepExecutionResult {
        return try {
            when (step.type) {
                PilotActionType.OPEN_APP -> openAppByName(step.target)
                PilotActionType.WEB_SEARCH -> webSearch(step.value.ifBlank { step.target })
                PilotActionType.OPEN_URL -> openUrl(step.value.ifBlank { step.target })
                PilotActionType.OPEN_MAPS -> openMaps(step.value.ifBlank { step.target })
                PilotActionType.SET_ALARM -> setAlarm(step.target, step.value)
                PilotActionType.SET_TIMER -> setTimer(step.target, step.value)
                PilotActionType.DRAFT_SMS -> draftSms(step.target, step.value)
                PilotActionType.OPEN_SETTINGS -> openSettings(step.target)
                PilotActionType.DIAL_NUMBER -> openDialer(step.target)
                PilotActionType.TAP_TEXT -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.clickByText(step.target)
                    StepExecutionResult(ok, if (ok) "Tapped \"${step.target}\"" else "Could not find \"${step.target}\" on screen")
                }
                PilotActionType.TYPE_TEXT -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.typeIntoField(step.target, step.value)
                    StepExecutionResult(ok, if (ok) "Typed \"${step.value}\"" else "No editable text field found on screen")
                }
                PilotActionType.SCROLL_DOWN -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.scrollScreen(forward = true)
                    StepExecutionResult(ok, if (ok) "Scrolled down" else "Could not scroll")
                }
                PilotActionType.SCROLL_UP -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.scrollScreen(forward = false)
                    StepExecutionResult(ok, if (ok) "Scrolled up" else "Could not scroll")
                }
                PilotActionType.PRESS_BACK -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.performBack()
                    StepExecutionResult(ok, if (ok) "Pressed Back" else "Back action failed")
                }
                PilotActionType.PRESS_HOME -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    val ok = svc.performHome()
                    StepExecutionResult(ok, if (ok) "Returned to Home" else "Home action failed")
                }
                PilotActionType.READ_SCREEN -> {
                    val svc = BhaiAccessibilityService.instance
                        ?: return StepExecutionResult(false, "Enable BHAI AGENT Pilot in Accessibility Settings first.")
                    StepExecutionResult(true, svc.readVisibleScreenSummary(20))
                }
                PilotActionType.SPEAK -> StepExecutionResult(true, step.value.ifBlank { step.target })
                PilotActionType.WAIT -> StepExecutionResult(true, "Paused briefly")
            }
        } catch (e: Exception) {
            StepExecutionResult(false, e.localizedMessage ?: "Action failed")
        }
    }

    private fun openAppByName(rawName: String): StepExecutionResult {
        val target = rawName.trim().lowercase()
        val pm = context.packageManager

        val knownPackageCandidates: List<Pair<List<String>, List<String>>> = listOf(
            listOf("messenger lite") to listOf("com.facebook.mlite", "com.facebook.orca"),
            listOf("facebook lite", "fb lite", "fb lite e", "facebook lite e", "ফেসবুক লাইট") to listOf("com.facebook.lite", "com.facebook.katana"),
            listOf(
                "messenger", "fb message", "facebook message", "fb inbox", "facebook inbox",
                "fb msg", "facebook msg", "facebook e message", "facebook chat", "fb chat",
                "ম্যাসেঞ্জার", "মেসেঞ্জার", "ফেসবুক মেসেজ", "ফেসবুক ইনবক্স",
            ) to listOf("com.facebook.orca", "com.facebook.mlite", "com.facebook.lite", "com.facebook.katana"),
            listOf("facebook", "fb") to listOf("com.facebook.katana", "com.facebook.lite"),
            listOf("whatsapp business") to listOf("com.whatsapp.w4b", "com.whatsapp"),
            listOf("whatsapp", "wa") to listOf("com.whatsapp", "com.whatsapp.w4b"),
            listOf("instagram", "insta", "ig") to listOf("com.instagram.android", "com.instagram.lite"),
            listOf("youtube music") to listOf("com.google.android.apps.youtube.music"),
            listOf("youtube", "yt") to listOf("com.google.android.youtube"),
            listOf("telegram") to listOf("org.telegram.messenger", "org.telegram.plus"),
            listOf("imo") to listOf("com.imo.android.imoim"),
            listOf("tiktok") to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
            listOf("snapchat") to listOf("com.snapchat.android"),
            listOf("twitter", "x app") to listOf("com.twitter.android"),
            listOf("discord") to listOf("com.discord"),
            listOf("linkedin") to listOf("com.linkedin.android"),
            listOf("messages", "sms") to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            listOf("chrome", "browser") to listOf("com.android.chrome"),
            listOf("camera") to listOf("com.android.camera", "com.android.camera2"),
            listOf("calculator") to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator"),
            listOf("maps") to listOf("com.google.android.apps.maps"),
            listOf("gmail", "mail") to listOf("com.google.android.gm"),
            listOf("play store", "playstore", "google play", "app store") to listOf("com.android.vending"),
            listOf("calendar") to listOf("com.google.android.calendar"),
            listOf("clock", "alarm") to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage"),
            listOf("settings") to listOf("com.android.settings"),
            listOf("termux") to listOf("com.termux"),
            listOf("github") to listOf("com.github.android"),
        )

        val matchedCandidates = knownPackageCandidates.firstOrNull { (aliases, _) ->
            aliases.any { alias -> target == alias || target.contains(alias) }
        }?.second

        if (matchedCandidates != null) {
            for (pkg in matchedCandidates) {
                pm.getLaunchIntentForPackage(pkg)?.let { intent ->
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return StepExecutionResult(true, "Opened $rawName")
                }
            }
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        val matched = apps.firstOrNull {
            it.loadLabel(pm).toString().equals(target, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.loadLabel(pm).toString().contains(target, ignoreCase = true)
        } ?: apps.firstOrNull { info ->
            val labelLower = info.loadLabel(pm).toString().lowercase()
            target.split(" ").filter { it.length >= 3 }.any { tok -> tok in labelLower }
        }
        return if (matched != null) {
            val pkg = matched.activityInfo.packageName
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                StepExecutionResult(true, "Opened ${matched.loadLabel(pm)}")
            } else {
                StepExecutionResult(false, "Cannot launch $rawName")
            }
        } else {
            if (target.contains("settings")) {
                openSettings("main")
            } else {
                StepExecutionResult(false, "App \"$rawName\" is not installed on this device.")
            }
        }
    }

    private fun webSearch(query: String): StepExecutionResult {
        val searchIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(searchIntent)
            StepExecutionResult(true, "Searched web for \"$query\"")
        } catch (_: Exception) {
            val fallbackUrl = "https://www.google.com/search?q=${Uri.encode(query)}"
            openUrl(fallbackUrl)
        }
    }

    private fun openUrl(rawUrl: String): StepExecutionResult {
        val url = rawUrl.trim().let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
        }
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return StepExecutionResult(true, "Opened $url")
    }

    private fun openMaps(query: String): StepExecutionResult {
        val uri = "geo:0,0?q=${Uri.encode(query)}".toUri()
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            StepExecutionResult(true, "Opened Maps for \"$query\"")
        } catch (_: Exception) {
            openUrl("https://maps.google.com/?q=${Uri.encode(query)}")
        }
    }

    fun searchPlayStore(rawQuery: String): StepExecutionResult {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            return openAppByName("Play Store")
        }
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            "market://search?q=${Uri.encode(query)}&c=apps".toUri(),
        ).apply {
            setPackage("com.android.vending")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(marketIntent)
            StepExecutionResult(true, "Searched Play Store for \"$query\"")
        } catch (_: Exception) {
            try {
                val genericMarket = Intent(
                    Intent.ACTION_VIEW,
                    "market://search?q=${Uri.encode(query)}&c=apps".toUri(),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(genericMarket)
                StepExecutionResult(true, "Searched Play Store for \"$query\"")
            } catch (_: Exception) {
                openUrl("https://play.google.com/store/search?q=${Uri.encode(query)}&c=apps")
            }
        }
    }

    private fun setAlarm(timeRaw: String, label: String): StepExecutionResult {
        val match = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?", RegexOption.IGNORE_CASE).find(timeRaw)
        var hour = match?.groupValues?.get(1)?.toIntOrNull() ?: 7
        val minute = match?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val amPm = match?.groupValues?.get(3)?.lowercase().orEmpty()
        if (amPm == "pm" && hour in 1..11) hour += 12
        if (amPm == "am" && hour == 12) hour = 0
        hour = hour.coerceIn(0, 23)

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "BHAI AGENT Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return StepExecutionResult(true, "Prepared alarm for %02d:%02d".format(hour, minute))
    }

    private fun setTimer(secondsRaw: String, label: String): StepExecutionResult {
        val num = Regex("\\d+").find(secondsRaw)?.value?.toIntOrNull() ?: 60
        val seconds = if (secondsRaw.contains("min", ignoreCase = true)) num * 60 else num
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "BHAI AGENT Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return StepExecutionResult(true, "Prepared ${seconds}s timer")
    }

    private fun draftSms(recipient: String, body: String): StepExecutionResult {
        val uri = "smsto:${Uri.encode(recipient)}".toUri()
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return StepExecutionResult(true, "Opened SMS draft for ${recipient.ifBlank { "recipient" }}")
    }

    private fun openDialer(number: String): StepExecutionResult {
        val uri = "tel:${Uri.encode(number)}".toUri()
        val intent = Intent(Intent.ACTION_DIAL, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return StepExecutionResult(true, "Opened dialer for $number")
    }

    private fun openSettings(section: String): StepExecutionResult {
        val action = when (section.lowercase().trim()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return StepExecutionResult(true, "Opened ${section.ifBlank { "device" }} settings")
    }
}
