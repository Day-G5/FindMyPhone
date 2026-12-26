package com.dextral.findphone.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dextral.findphone.MainActivity
import com.dextral.findphone.R

private const val CH_RESUME = "resume"
private const val RESUME_NOTIF_ID = 7

/**
 * "Tap to resume listening": shown when listening should be on but Android only lets the app turn it on again from
 * the screen (after a restart, or when a service the system brought back could not start).
 */
internal fun postResumeNotification(context: Context, title: String, text: String) {
    val nm = context.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(NotificationChannel(CH_RESUME, context.getString(R.string.channel_resume), NotificationManager.IMPORTANCE_DEFAULT))
    }
    val open = Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_RESUME, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val pi = PendingIntent.getActivity(context, 6, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val n = NotificationCompat.Builder(context, CH_RESUME)
        .setSmallIcon(R.drawable.ic_stat_listen)
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(pi).setAutoCancel(true).build()
    try { nm.notify(RESUME_NOTIF_ID, n) } catch (_: SecurityException) { /* notifications not allowed */ }
}

internal fun cancelResumeNotification(context: Context) {
    context.getSystemService(NotificationManager::class.java).cancel(RESUME_NOTIF_ID)
}
