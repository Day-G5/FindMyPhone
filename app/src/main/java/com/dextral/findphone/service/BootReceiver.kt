package com.dextral.findphone.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dextral.findphone.FindPhoneApp
import com.dextral.findphone.MainActivity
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
        // Opening the app after this reboot also resumes, in case the notification is denied or dismissed.
        c.prefs.resumePending = true
        if (Build.VERSION.SDK_INT <= 29) {
            try { ListenService.start(context); return } catch (_: Exception) { /* fall through to the notification */ }
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("resume", "Resume listening", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_RESUME, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(context, 6, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, "resume")
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle("Phone restarted")
            .setContentText("Tap to resume listening for your whistle, clap or sound")
            .setContentIntent(pi).setAutoCancel(true).build()
        try { nm.notify(7, n) } catch (_: SecurityException) { /* notifications not allowed */ }
    }
}
