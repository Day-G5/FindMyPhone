package com.dextral.findphone.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** What the app can do about a runtime permission right now. */
enum class PermState {
    GRANTED,

    /** The system dialog can still be shown. */
    CAN_ASK,

    /** Denied for good: the system answers "denied" without showing anything, so only the app settings can change it. */
    BLOCKED,
}

fun hasMic(c: Context): Boolean =
    ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

fun notificationsEnabled(c: Context): Boolean = NotificationManagerCompat.from(c).areNotificationsEnabled()

/**
 * [rationale] is false both before the first request and after a permanent denial, so [askedBefore] is what tells
 * those two apart: without it the app cannot know whether asking again will show anything at all.
 */
fun permState(granted: Boolean, askedBefore: Boolean, rationale: Boolean): PermState = when {
    granted -> PermState.GRANTED
    !askedBefore || rationale -> PermState.CAN_ASK
    else -> PermState.BLOCKED
}

fun permState(activity: Activity, permission: String, askedBefore: Boolean): PermState = permState(
    granted = ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED,
    askedBefore = askedBefore,
    rationale = activity.shouldShowRequestPermissionRationale(permission),
)

/**
 * Android 13+ asks for POST_NOTIFICATIONS at runtime; before that notifications are only the user's settings toggle,
 * which is why the answer there is either granted or blocked. [NotificationManagerCompat.areNotificationsEnabled] is
 * the authority in both cases: it is also false when the permission is granted but the user switched the app off.
 */
fun notificationState(activity: Activity, askedBefore: Boolean): PermState =
    if (Build.VERSION.SDK_INT < 33) {
        if (notificationsEnabled(activity)) PermState.GRANTED else PermState.BLOCKED
    } else {
        permState(
            granted = notificationsEnabled(activity),
            askedBefore = askedBefore,
            rationale = activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS),
        )
    }

fun openAppSettings(c: Context) {
    start(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
}

fun openNotificationSettings(c: Context) {
    start(c, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName))
}

/** Android 14+ full-screen intents are a "special app access" the app cannot request, only link to. */
fun openFullScreenIntentSettings(c: Context) {
    if (Build.VERSION.SDK_INT < 34) return
    start(c, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")))
}

private fun start(c: Context, intent: Intent) {
    try {
        c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        // Some vendor builds ship without this settings screen; the user can still find it by hand.
    }
}
