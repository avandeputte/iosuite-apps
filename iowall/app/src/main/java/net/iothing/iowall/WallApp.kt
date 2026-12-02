package net.iothing.iowall

import android.app.Application

/** The wall's one process: what is kept (Prefs), the start page (Api), the timers and alarms (Alarms). */
class WallApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Alarms.init(this)
        Net.kept = java.io.File(filesDir, "kept")
        NightFace.init(assets)
    }
}
