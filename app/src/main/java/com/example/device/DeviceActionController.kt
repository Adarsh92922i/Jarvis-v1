package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat

private const val TAG = "DeviceActionController"

sealed interface DeviceActionResult {
    data class Executed(val actionTag: String, val message: String) : DeviceActionResult
    data class NeedsPermission(val actionTag: String, val message: String) : DeviceActionResult
    data class Unavailable(val actionTag: String, val message: String) : DeviceActionResult
}

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

class DeviceActionController(private val context: Context) {

    private val knownPackageAliases: Map<String, List<String>> = mapOf(
        "instagram" to listOf("com.instagram.android"),
        "youtube" to listOf("com.google.android.youtube"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "chrome" to listOf("com.android.chrome"),
        "calculator" to listOf(
            "com.google.android.calculator",
            "com.android.calculator2",
            "com.sec.android.app.popupcalculator",
            "com.miui.calculator"
        ),
        "gallery" to listOf(
            "com.google.android.apps.photos",
            "com.sec.android.gallery3d",
            "com.miui.gallery",
            "com.android.gallery3d"
        ),
        "photos" to listOf("com.google.android.apps.photos"),
        "maps" to listOf("com.google.android.apps.maps"),
        "gmail" to listOf("com.google.android.gm"),
        "spotify" to listOf("com.spotify.music"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms")
    )

    fun listInstalledApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        return resolveInfos.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
            InstalledAppInfo(label = label, packageName = pkg)
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun openAppByName(appName: String): DeviceActionResult {
        val query = appName.trim().lowercase()
        if (query.isBlank()) {
            return DeviceActionResult.Unavailable("OPEN_APP", "No application name was provided.")
        }

        when {
            "camera" in query || "कैमरा" in query -> return openCamera()
            "dialer" in query || query == "phone" || "call" in query || "फोन" in query -> return openDialer()
            "setting" in query || "सेटिंग" in query -> return openSystemSettings()
        }

        // 1. Check known package aliases first
        val matchedAliasPackages = knownPackageAliases.entries
            .firstOrNull { (alias, _) -> alias in query || query in alias }
            ?.value
            .orEmpty()

        for (pkg in matchedAliasPackages) {
            if (isPackageInstalled(pkg) && launchPackage(pkg)) {
                return DeviceActionResult.Executed("LAUNCH_APP", "Launched $appName ($pkg).")
            }
        }

        // 2. Search all launcher apps by label
        val installed = listInstalledApps()
        val match = installed.firstOrNull { it.label.lowercase() == query }
            ?: installed.firstOrNull { query in it.label.lowercase() || it.label.lowercase() in query }

        if (match != null && launchPackage(match.packageName)) {
            return DeviceActionResult.Executed("LAUNCH_APP", "Launched ${match.label}.")
        }

        return DeviceActionResult.Unavailable(
            "APP_NOT_INSTALLED",
            "$appName is not installed on this Android device, so I cannot launch it."
        )
    }

    fun openCamera(): DeviceActionResult {
        return try {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                startActivitySafely(intent)
                DeviceActionResult.Executed("OPEN_CAMERA", "Opened the device camera.")
            } else {
                DeviceActionResult.Unavailable("OPEN_CAMERA", "No camera activity is available on this device.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open camera", e)
            DeviceActionResult.Unavailable("OPEN_CAMERA", "Unable to open camera: ${e.localizedMessage}")
        }
    }

    fun takePhotoWithCamera(useFrontCamera: Boolean = false): DeviceActionResult {
        val accService = JarvisAccessibilityService.instance
        if (accService != null && accService.isCameraAppInForeground() && !useFrontCamera) {
            if (accService.clickCameraShutter()) {
                return DeviceActionResult.Executed("PHOTO_CLICKED", "Clicked the shutter in your Camera app.")
            }
        }

        val hasCameraPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasCameraPerm) {
            return DeviceActionResult.NeedsPermission(
                "CAMERA_PERMISSION_REQUIRED",
                "Camera permission is required so JARVIS can click photos and selfies automatically."
            )
        }

        return try {
            val intent = Intent(context, QuickCameraCaptureActivity::class.java).apply {
                putExtra(QuickCameraCaptureActivity.EXTRA_USE_FRONT_CAMERA, useFrontCamera)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (startActivitySafely(intent)) {
                DeviceActionResult.Executed(
                    "PHOTO_CAPTURE_STARTED",
                    if (useFrontCamera) "Opening JARVIS front optics to click your selfie..."
                    else "Opening JARVIS optics to click your photo..."
                )
            } else {
                DeviceActionResult.Unavailable(
                    "PHOTO_CAPTURE_FAILED",
                    "Android blocked background camera launch. Say \"Hey JARVIS\" inside the app or tap the orb to snap."
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch QuickCameraCaptureActivity", e)
            DeviceActionResult.Unavailable("PHOTO_CAPTURE_FAILED", "Could not start camera capture: ${e.localizedMessage}")
        }
    }

    fun openDialer(phoneNumber: String? = null): DeviceActionResult {
        return try {
            val uri = if (!phoneNumber.isNullOrBlank()) Uri.parse("tel:${phoneNumber.trim()}") else null
            val intent = Intent(Intent.ACTION_DIAL, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                startActivitySafely(intent)
                DeviceActionResult.Executed("OPEN_DIALER", "Opened the phone dialer.")
            } else {
                DeviceActionResult.Unavailable("OPEN_DIALER", "Phone dialer is unavailable on this device.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open dialer", e)
            DeviceActionResult.Unavailable("OPEN_DIALER", "Unable to open dialer: ${e.localizedMessage}")
        }
    }

    fun openSystemSettings(): DeviceActionResult {
        return try {
            val intent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(intent)
            DeviceActionResult.Executed("OPEN_SETTINGS", "Opened Android system settings.")
        } catch (e: Exception) {
            DeviceActionResult.Unavailable("OPEN_SETTINGS", "Unable to open settings: ${e.localizedMessage}")
        }
    }

    fun openAccessibilitySettings(): DeviceActionResult {
        return try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(intent)
            DeviceActionResult.Executed("ACCESSIBILITY_SETTINGS", "Opened Accessibility settings.")
        } catch (e: Exception) {
            DeviceActionResult.Unavailable("ACCESSIBILITY_SETTINGS", "Unable to open accessibility settings.")
        }
    }

    fun openAppDetailsSettings(): DeviceActionResult {
        return try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(intent)
            DeviceActionResult.Executed("APP_DETAILS_SETTINGS", "Opened JARVIS App Info.")
        } catch (e: Exception) {
            DeviceActionResult.Unavailable("APP_DETAILS_SETTINGS", "Unable to open App Info settings.")
        }
    }

    fun openBatteryOptimizationSettings(): DeviceActionResult {
        return try {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(intent)
            DeviceActionResult.Executed("BATTERY_SETTINGS", "Opened Battery Optimization settings.")
        } catch (e: Exception) {
            openAppDetailsSettings()
        }
    }

    fun openDefaultAssistantSettings(): DeviceActionResult {
        return try {
            val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                startActivitySafely(intent)
            } else {
                startActivitySafely(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            DeviceActionResult.Executed("DEFAULT_ASSISTANT_SETTINGS", "Opened Default Assistant settings.")
        } catch (e: Exception) {
            openSystemSettings()
        }
    }

    fun openInstagramReels(): DeviceActionResult {
        val pkg = "com.instagram.android"
        if (!isPackageInstalled(pkg)) {
            return DeviceActionResult.Unavailable(
                "INSTAGRAM_NOT_INSTALLED",
                "Instagram is not installed on this device."
            )
        }
        return try {
            val reelsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("instagram://reels")).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (reelsIntent.resolveActivity(context.packageManager) != null && startActivitySafely(reelsIntent)) {
                DeviceActionResult.Executed("INSTAGRAM_REELS", "Opened Instagram Reels.")
            } else if (launchPackage(pkg)) {
                DeviceActionResult.Executed("INSTAGRAM_OPENED", "Opened Instagram app.")
            } else {
                DeviceActionResult.Unavailable("INSTAGRAM_FAILED", "Could not open Instagram Reels.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open Instagram Reels", e)
            if (launchPackage(pkg)) {
                DeviceActionResult.Executed("INSTAGRAM_OPENED", "Opened Instagram app.")
            } else {
                DeviceActionResult.Unavailable("INSTAGRAM_FAILED", "Could not launch Instagram.")
            }
        }
    }

    fun openYouTubeShorts(): DeviceActionResult {
        val pkg = "com.google.android.youtube"
        if (!isPackageInstalled(pkg)) {
            return DeviceActionResult.Unavailable(
                "YOUTUBE_NOT_INSTALLED",
                "YouTube app is not installed on this device."
            )
        }
        return try {
            val shortsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/shorts")).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (shortsIntent.resolveActivity(context.packageManager) != null && startActivitySafely(shortsIntent)) {
                DeviceActionResult.Executed("YOUTUBE_SHORTS", "Opened YouTube Shorts in the YouTube app.")
            } else if (launchPackage(pkg)) {
                DeviceActionResult.Executed("YOUTUBE_OPENED", "Opened the YouTube app.")
            } else {
                DeviceActionResult.Unavailable("YOUTUBE_FAILED", "Could not launch YouTube Shorts.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open YouTube Shorts", e)
            if (launchPackage(pkg)) {
                DeviceActionResult.Executed("YOUTUBE_OPENED", "Opened the YouTube app.")
            } else {
                DeviceActionResult.Unavailable("YOUTUBE_FAILED", "Could not launch YouTube.")
            }
        }
    }

    fun performMediaGesture(action: String): DeviceActionResult {
        val service = JarvisAccessibilityService.instance
            ?: return DeviceActionResult.NeedsPermission(
                "ACCESSIBILITY_REQUIRED",
                "Enable 'JARVIS Voice Automation' in Accessibility Settings to scroll Reels & YouTube. (On Android 13+ sideloaded APKs: open JARVIS App Info → ⋮ top-right → Allow restricted settings first.)"
            )

        val ok = when (action) {
            "next" -> service.swipeNextVideo()
            "previous" -> service.swipePreviousVideo()
            "pause_resume" -> service.tapCenter()
            "like" -> service.likeVisiblePost()
            "back" -> service.goBack()
            "home" -> service.goHome()
            else -> false
        }

        return if (ok) {
            DeviceActionResult.Executed("UI_AUTOMATION_${action.uppercase()}", "Executed $action gesture.")
        } else {
            DeviceActionResult.Unavailable(
                "UI_AUTOMATION_FAILED",
                "Could not locate or perform '$action' on the currently visible screen."
            )
        }
    }

    private fun startActivitySafely(intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (bgEx: Exception) {
            val accService = JarvisAccessibilityService.instance
            if (accService != null) {
                runCatching {
                    accService.startActivity(intent)
                    true
                }.getOrDefault(false)
            } else {
                Log.e(TAG, "Failed launching activity from context", bgEx)
                false
            }
        }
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
        }
    }

    private fun launchPackage(packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            try {
                context.startActivity(intent)
                true
            } catch (bgEx: Exception) {
                val accService = JarvisAccessibilityService.instance
                if (accService != null) {
                    accService.startActivity(intent)
                    true
                } else {
                    Log.e(TAG, "Failed launching package $packageName", bgEx)
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed launching package $packageName", e)
            false
        }
    }
}
