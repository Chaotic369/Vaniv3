package com.vani.app.executor

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent

/**
 * Device controls that do not need a tap: audio, brightness, torch, DND, alarms, settings pages and raw settings.
 * Anything Android forbids to third-party apps (Wi-Fi, Bluetooth, airplane mode on 10+) is done by opening the
 * real Settings page and flipping its switch through accessibility.
 * Permissions that are special ("Modify system settings", DND access, WRITE_SECURE_SETTINGS) are checked first and the
 * failure message says exactly what to grant.
 */
object SystemControl {
    @Volatile private var torchOn = false
    private val blockedKeys = setOf("enabled_accessibility_services", "accessibility_enabled", "device_provisioned", "user_setup_complete")

    private fun start(ctx: Context, i: Intent): Boolean = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }

    private fun needWriteSettings(ctx: Context) {
        if (Settings.System.canWrite(ctx)) return
        start(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        throw StepFailure("Vani needs 'Modify system settings'. I opened that page; ask the user to switch it on, then retry.")
    }

    private fun settingsIntent(page: String, ctx: Context): Intent? {
        if (page.startsWith("app:")) return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + page.removePrefix("app:")))
        val pkgUri = Uri.parse("package:${ctx.packageName}")
        return when (page.lowercase().replace(' ', '_')) {
            "settings", "main" -> Intent(Settings.ACTION_SETTINGS)
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "internet" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "nfc" -> Intent(Settings.ACTION_NFC_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "volume" -> Intent(Settings.Panel.ACTION_VOLUME)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "battery_optimization" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            "apps" -> Intent(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS)
            "default_apps" -> Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            "date" -> Intent(Settings.ACTION_DATE_SETTINGS)
            "language" -> Intent(Settings.ACTION_LOCALE_SETTINGS)
            "about" -> Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
            "developer" -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            "vpn" -> Intent(Settings.ACTION_VPN_SETTINGS)
            "data" -> Intent(Settings.ACTION_DATA_USAGE_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            "write_settings" -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri)
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
            "dnd_access" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "usage_access" -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            "notification_access" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "all_files" -> Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            else -> null
        }
    }

    suspend fun run(svc: AccessibilityService, driver: ScreenDriver, key: String, value: String): String {
        val ctx: Context = svc
        val v = value.trim()
        return when (key.trim().lowercase()) {
            "brightness" -> {
                needWriteSettings(ctx)
                val cr = ctx.contentResolver
                if (v.equals("auto", true)) {
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC); "Auto brightness on"
                } else {
                    val pct = v.trimEnd('%').toIntOrNull() ?: throw StepFailure("brightness needs 0-100 or auto")
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct.coerceIn(0, 100) * 255 / 100).coerceAtLeast(1)); "Brightness set to ${pct.coerceIn(0, 100)}%"
                }
            }
            "volume" -> {
                val am = ctx.getSystemService(AudioManager::class.java)
                val parts = if (v.contains(':')) v.split(":", limit = 2) else listOf("music", v)
                val stream = when (parts[0].lowercase()) {
                    "music", "media" -> AudioManager.STREAM_MUSIC; "ring", "ringer" -> AudioManager.STREAM_RING; "alarm" -> AudioManager.STREAM_ALARM
                    "notification" -> AudioManager.STREAM_NOTIFICATION; "call" -> AudioManager.STREAM_VOICE_CALL; "system" -> AudioManager.STREAM_SYSTEM
                    else -> throw StepFailure("Unknown volume stream ${parts[0]}")
                }
                val max = am.getStreamMaxVolume(stream); val cur = am.getStreamVolume(stream); val a = parts[1].trim().lowercase()
                val level = when {
                    a == "up" -> cur + 1; a == "down" -> cur - 1; a == "max" -> max; a == "min" || a == "0" -> 0
                    a.endsWith("%") -> (a.trimEnd('%').toIntOrNull() ?: throw StepFailure("bad volume")) * max / 100
                    else -> a.toIntOrNull() ?: throw StepFailure("volume needs a number, %, up, down, max or min")
                }.coerceIn(0, max)
                try { am.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI) } catch (e: SecurityException) { throw StepFailure("Do Not Disturb blocks changing this volume.") }
                "${parts[0]} volume $level/$max"
            }
            "mute" -> { val am = ctx.getSystemService(AudioManager::class.java); am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (v.equals("off", true) || v.equals("false", true)) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); "Media mute: $v" }
            "media" -> {
                val code = when (v.lowercase()) {
                    "play", "pause", "play_pause", "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                    else -> throw StepFailure("media needs play_pause, next, previous or stop")
                }
                val am = ctx.getSystemService(AudioManager::class.java)
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)); "Media key $v"
            }
            "flashlight", "torch" -> {
                val cm = ctx.getSystemService(CameraManager::class.java)
                val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: throw StepFailure("This phone has no flashlight")
                val want = when (v.lowercase()) { "on", "true" -> true; "off", "false" -> false; else -> !torchOn }
                cm.setTorchMode(id, want); torchOn = want; "Flashlight ${if (want) "on" else "off"}"
            }
            "dnd" -> {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (!nm.isNotificationPolicyAccessGranted) { start(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); throw StepFailure("Vani needs Do Not Disturb access. I opened that page; ask the user to allow it, then retry.") }
                val on = v.equals("on", true) || v.equals("true", true)
                nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL); "Do Not Disturb ${if (on) "on" else "off"}"
            }
            "rotation" -> {
                needWriteSettings(ctx); val cr = ctx.contentResolver
                when (v.lowercase()) {
                    "auto", "on" -> Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1)
                    "portrait" -> { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0); Settings.System.putInt(cr, Settings.System.USER_ROTATION, 0) }
                    "landscape" -> { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0); Settings.System.putInt(cr, Settings.System.USER_ROTATION, 1) }
                    "off", "lock" -> Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
                    else -> throw StepFailure("rotation needs auto, portrait, landscape or lock")
                }
                "Rotation: $v"
            }
            "screen_timeout" -> { needWriteSettings(ctx); val s = v.removeSuffix("s").toIntOrNull() ?: throw StepFailure("screen_timeout needs seconds"); Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, s.coerceIn(5, 1800) * 1000); "Screen timeout ${s}s" }
            "wake_screen" -> {
                val pm = ctx.getSystemService(PowerManager::class.java)
                @Suppress("DEPRECATION") val wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "vani:wake")
                wl.acquire(5000); "Screen woken (a PIN/pattern lock still has to be unlocked by the user)"
            }
            "timer" -> { val s = v.toIntOrNull() ?: throw StepFailure("timer needs seconds"); if (!start(ctx, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s).putExtra(AlarmClock.EXTRA_SKIP_UI, true))) throw StepFailure("No clock app could set the timer"); "Timer set for ${s}s" }
            "alarm" -> {
                val hm = v.split(":"); val hh = hm.getOrNull(0)?.trim()?.toIntOrNull(); val mm = hm.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                if (hh == null) throw StepFailure("alarm needs HH:MM (24h)")
                if (!start(ctx, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hh).putExtra(AlarmClock.EXTRA_MINUTES, mm).putExtra(AlarmClock.EXTRA_SKIP_UI, true))) throw StepFailure("No clock app could set the alarm"); "Alarm set for %02d:%02d".format(hh, mm)
            }
            "wifi" -> toggleViaSettings(ctx, driver, Intent(Settings.ACTION_WIFI_SETTINGS), v, "Wi-Fi")
            "bluetooth" -> toggleViaSettings(ctx, driver, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), v, "Bluetooth")
            "airplane" -> toggleViaSettings(ctx, driver, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS), v, "Airplane mode")
            "nfc" -> toggleViaSettings(ctx, driver, Intent(Settings.ACTION_NFC_SETTINGS), v, "NFC")
            "location" -> toggleViaSettings(ctx, driver, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), v, "Location")
            "open_settings" -> {
                val i = settingsIntent(v, ctx) ?: throw StepFailure("Unknown settings page \"$v\". Use wifi, bluetooth, display, sound, battery, apps, accessibility, location, security, storage, developer, about, app:<package>, write_settings, dnd_access, notification_access...")
                if (!start(ctx, i)) throw StepFailure("This phone has no screen for \"$v\""); driver.pause(700); "Opened settings: $v"
            }
            "setting_put" -> {
                val (ns, k, value2) = parseSetting(v, true)
                if (k in blockedKeys) throw StepFailure("Changing $k is blocked for safety")
                val cr = ctx.contentResolver
                when (ns) {
                    "system" -> { needWriteSettings(ctx); Settings.System.putString(cr, k, value2) }
                    "secure", "global" -> {
                        if (ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED)
                            throw StepFailure("Needs WRITE_SECURE_SETTINGS. One-time, from a PC: adb shell pm grant ${ctx.packageName} android.permission.WRITE_SECURE_SETTINGS")
                        if (ns == "secure") Settings.Secure.putString(cr, k, value2) else Settings.Global.putString(cr, k, value2)
                    }
                    else -> throw StepFailure("namespace must be system, secure or global")
                }
                "Set $ns.$k"
            }
            "setting_get" -> {
                val (ns, k, _) = parseSetting(v, false); val cr = ctx.contentResolver
                val r = when (ns) { "system" -> Settings.System.getString(cr, k); "secure" -> Settings.Secure.getString(cr, k); "global" -> Settings.Global.getString(cr, k); else -> throw StepFailure("namespace must be system, secure or global") }
                "$ns.$k = ${r ?: "(not set)"}"
            }
            else -> throw StepFailure("Unknown system setting \"$key\". Known: brightness, volume, mute, media, flashlight, dnd, rotation, screen_timeout, wake_screen, timer, alarm, wifi, bluetooth, airplane, nfc, location, open_settings, setting_put, setting_get")
        }
    }

    private fun parseSetting(v: String, needValue: Boolean): Triple<String, String, String> {
        val ns = v.substringBefore(':', "").trim().lowercase()
        val rest = v.substringAfter(':', "")
        val k = rest.substringBefore('=').trim()
        if (ns.isEmpty() || k.isEmpty()) throw StepFailure("Format: namespace:key=value (namespace = system, secure or global)")
        val value = rest.substringAfter('=', "")
        if (needValue && !rest.contains('=')) throw StepFailure("Format: namespace:key=value")
        return Triple(ns, k, value)
    }

    /** Opens a settings page, finds its first on/off switch, flips it if needed and goes back. */
    private suspend fun toggleViaSettings(ctx: Context, driver: ScreenDriver, i: Intent, want: String, label: String): String {
        val w = when (want.lowercase()) { "on", "true", "enable" -> true; "off", "false", "disable" -> false; "toggle", "" -> null; else -> throw StepFailure("$label needs on, off or toggle") }
        if (!start(ctx, i)) throw StepFailure("No settings page for $label")
        var sw: UiNode? = null
        for (n in 0 until 25) { driver.pause(200); sw = driver.root()?.walk()?.firstOrNull { it.checked != null && it.visible }; if (sw != null) break }
        if (sw == null) return "Opened $label settings but found no switch. Use read_screen and tap it."
        val now = sw.checked == true
        if (w == null || w != now) { if (!sw.click() && !driver.tapAt(sw.bounds.cx, sw.bounds.cy)) throw StepFailure("Could not press the $label switch"); driver.pause(700) }
        val after = driver.root()?.walk()?.firstOrNull { it.checked != null && it.visible }?.checked
        driver.back()
        return "$label is now ${if (after == true) "on" else "off"}"
    }

    /** Places a call (CALL_PHONE granted) or opens the dialer with the number filled in. */
    fun call(ctx: Context, number: String): String {
        val granted = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val ok = start(ctx, Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
        if (!ok) throw StepFailure("No phone app could place the call")
        return if (granted) "Calling $number" else "Opened the dialer with $number (grant the Phone permission for direct calls)"
    }
}
