package net.iothing.iowall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * Keeps the microphone the wall's while the screen is off. Android lets an app hear only while it is in front, or
 * while it runs a service like this one, started when it was. The listening itself is Voice's; this only stands
 * there, with the notice Android wants of it (which a tablet locked to the wall never shows).
 */
class ListenService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("listen", "Listening", NotificationManager.IMPORTANCE_LOW))
            val notice = Notification.Builder(this, "listen")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("The wall listens for “Hey Jarvis”")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= 30) startForeground(1, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, notice)
        } catch (e: Throwable) {
            // not allowed now (the wall is not in front, or the microphone is not its): heard only with the screen on
            Log.i(TAG, "voice: not in the foreground: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
