package com.nuvio.tv.alerts

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import java.util.Calendar

/** Puts notifications on the phone. Each [AlertKind] is a channel of its own, so Android's settings can tell them apart too. */
internal object AlertPoster {
    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    @SuppressLint("MissingPermission") // [allowed] is asked first.
    fun post(context: Context, alert: PlannedAlert, settings: AlertSettings) {
        if (!allowed(context)) return
        val app = context.applicationContext
        channel(app, alert.kind)
        val open = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (alert.link != null) open.setAction(Intent.ACTION_VIEW).setData(Uri.parse(alert.link))
        else open.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val tap = PendingIntent.getActivity(app, alert.tag.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(app, channelId(alert.kind))
            .setSmallIcon(R.drawable.ic_alert_bell)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(if (alert.kind.urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setSilent(settings.isQuiet(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)))
            .build()
        runCatching { NotificationManagerCompat.from(app).notify(alert.tag, alert.kind.ordinal + FIRST_ID, notification) }
    }

    private fun channelId(kind: AlertKind) = "alert_${kind.key}"

    private fun channel(context: Context, kind: AlertKind) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val importance = if (kind.urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
        // Making it again only brings its name up to date (another language).
        context.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(channelId(kind), context.withAppLocale().getString(kind.title), importance))
    }

    private const val FIRST_ID = 7_300
}
