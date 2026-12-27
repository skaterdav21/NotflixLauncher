package com.nuvio.tv.core.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R

/**
 * Foreground service that prevents the system from killing Nuvio while an
 * external video player is active, or while a sign-in page is open (mobile/SignInPage).
 *
 *
 * IMPORTANT: startForeground() must be called immediately in onStartCommand()
 * to avoid ForegroundServiceDidNotStartInTime crashes on Android 8+.
 */
class ExternalPlaybackKeepAliveService : Service() {

    companion object {
        private const val TAG = "ExtPlaybackKeepAlive"
        private const val CHANNEL_ID = "external_playback_channel"
        private const val NOTIFICATION_ID = 9529 // Zidoo port number as a nod :)
        private const val EXTRA_TEXT = "text"
        private const val MAX_SIGN_IN_MS = 30L * 60 * 1000 // Longer than any sign-in code lasts
        private const val MAX_ALIVE_MS = 8L * 60 * 60 * 1000 // 8 hours safety limit

        /** [text] says what for in the notification; without it, an external player. */
        fun start(context: Context, @StringRes text: Int = 0) {
            if (!BuildConfig.FEATURE_EXTERNAL_PLAYBACK_KEEP_ALIVE_ENABLED) return
            val intent = Intent(context, ExternalPlaybackKeepAliveService::class.java).putExtra(EXTRA_TEXT, text)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                Log.d(TAG, "Service start requested")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start keep-alive service", e)
            }
        }

        fun stop(context: Context) {
            if (!BuildConfig.FEATURE_EXTERNAL_PLAYBACK_KEEP_ALIVE_ENABLED) return
            try {
                val intent = Intent(context, ExternalPlaybackKeepAliveService::class.java)
                context.stopService(intent)
                Log.d(TAG, "Service stop requested")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to stop keep-alive service", e)
            }
        }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val timeoutRunnable = Runnable {
        Log.d(TAG, "Safety timeout reached, stopping service")
        stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getIntExtra(EXTRA_TEXT, 0) ?: 0
        try {
            startForeground(NOTIFICATION_ID, buildNotification(if (text != 0) text else R.string.external_playback_notification_text))
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException on Android 12+ when the app
            // is no longer in a state that allows foreground service starts.
            Log.w(TAG, "startForeground() not allowed, stopping: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        // Safety timeout in case stop() is never called
        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, if (text != 0) MAX_SIGN_IN_MS else MAX_ALIVE_MS)
        Log.d(TAG, "Foreground service started")

        return if (text != 0) START_NOT_STICKY else START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.d(TAG, "Task removed, keeping service alive")
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeoutRunnable)
        Log.d(TAG, "Service destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.app_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.external_playback_channel_description)
                setShowBadge(false)
                setSound(null, null)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(@StringRes text: Int): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(text))
            .setSmallIcon(R.drawable.ic_stat_notflix)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }
}
