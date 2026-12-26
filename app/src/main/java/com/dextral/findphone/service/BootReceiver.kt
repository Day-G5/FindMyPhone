package com.dextral.findphone.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dextral.findphone.FindPhoneApp
import com.dextral.findphone.R

/**
 * Optional resume after reboot.
 *  - Android 9-10: the microphone service can start directly from BOOT_COMPLETED.
 *  - Android 11+: a microphone foreground service may not start from the background, and Android 14 throws for
 *    BOOT_COMPLETED explicitly. So we post a "Tap to resume listening" notification; the tap opens the app, which starts
 *    the service from the foreground. The user must open the app once after each reboot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val c = (context.applicationContext as FindPhoneApp).container
        if (!c.prefs.settings.value.resumeAfterBoot || !c.prefs.listeningWanted) return
        // Opening the app after this reboot also resumes (see AppRoot), in case this notification is denied or dismissed.
        // If the service starts but cannot listen, it posts its own notification ("unattended").
        if (Build.VERSION.SDK_INT <= 29 && ListenService.start(context, unattended = true)) return
        postResumeNotification(
            context, context.getString(R.string.notif_boot_title), context.getString(R.string.notif_boot_text),
        )
    }
}
