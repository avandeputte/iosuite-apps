package net.iothing.iowall

import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.UserManager
import android.provider.Settings
import android.util.Log

/** Device owner: set once from a computer (`adb shell dpm set-device-owner net.iothing.iowall/.AdminReceiver`), on a
 *  tablet with no account on it. */
class AdminReceiver : DeviceAdminReceiver()

/** Back on the wall after the tablet restarts or the app is updated. A device owner may start its activity from the
 *  background; an app that is only the home screen comes back when Home is pressed or the tablet starts anyway. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Log.i(TAG, "start: ${i.action}")
        runCatching {
            c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

const val TAG = "iowall"

/**
 * The wall takes the tablet over.
 *
 * As the device owner: it is the home screen whatever is picked in Android's settings, the tablet is locked to it
 * (lock task: no Home, no Recents, no notifications, no status bar), there is no lock screen, the screen stays on while
 * powered, it starts again after a restart, and it updates itself without asking. Leaving it takes the PIN set in its
 * Settings (when one is set).
 *
 * Without it (the app only picked as the home screen): the system bars are hidden and the screen kept on, but a swipe
 * from the edge still shows them, and Android's own Settings stay a few taps away.
 */
object Kiosk {
    fun admin(c: Context) = ComponentName(c, AdminReceiver::class.java)
    private fun dpm(c: Context) = c.getSystemService(DevicePolicyManager::class.java)

    fun isOwner(c: Context): Boolean = dpm(c).isDeviceOwnerApp(c.packageName)

    /** Whether the wall is pinned now (lock task). */
    fun isLocked(c: Context): Boolean =
        c.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    /** The device owner's rules; called at every start, so a change here reaches a tablet with the next update. */
    fun apply(c: Context) {
        if (!isOwner(c)) return
        val d = dpm(c)
        val a = admin(c)
        runCatching {
            d.setLockTaskPackages(a, arrayOf(c.packageName))
            // nothing of the system while pinned: no Home, no Recents, no notifications, no status bar, no power menu
            // (the power button still turns the screen off and on, and a long press still restarts)
            d.setLockTaskFeatures(a, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
            val home = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            d.addPersistentPreferredActivity(a, home, ComponentName(c, MainActivity::class.java))
            d.setKeyguardDisabled(a, true)
            d.setStatusBarDisabled(a, true)
            // the screen stays on while on AC, USB or wireless power
            val plugged = BatteryManager.BATTERY_PLUGGED_AC or BatteryManager.BATTERY_PLUGGED_USB or BatteryManager.BATTERY_PLUGGED_WIRELESS
            d.setGlobalSetting(a, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, plugged.toString())
            // no one starts the tablet in safe mode to get around the wall, or adds a user to it
            d.addUserRestriction(a, UserManager.DISALLOW_SAFE_BOOT)
            d.addUserRestriction(a, UserManager.DISALLOW_ADD_USER)
        }.onFailure { Log.w(TAG, "kiosk rules", it) }
        // the microphone, for "Hey Jarvis": allowed here, since Android's own question cannot show over a pinned app
        runCatching {
            d.setPermissionGrantState(a, c.packageName, android.Manifest.permission.RECORD_AUDIO, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        }.onFailure { Log.w(TAG, "microphone", it) }
    }

    /** Pins the wall (when the device owner allowed it). */
    fun lock(a: Activity) {
        if (!isOwner(a) || isLocked(a)) return
        runCatching { a.startLockTask() }.onFailure { Log.w(TAG, "lock task", it) }
    }

    /** Lets go of the tablet until Home is pressed: Android's own Settings open, with the status bar; Home brings the
     *  wall back, and it pins itself again (MainActivity.onResume). */
    fun leave(a: Activity) {
        runCatching { a.stopLockTask() }
        if (isOwner(a)) runCatching { dpm(a).setStatusBarDisabled(admin(a), false) }
        runCatching { a.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Gives the tablet back: no longer the device owner (every rule above is lifted), so the app can be removed. */
    fun release(a: Activity) {
        runCatching { a.stopLockTask() }
        if (!isOwner(a)) return
        val d = dpm(a)
        val ad = admin(a)
        runCatching {
            d.clearPackagePersistentPreferredActivities(ad, a.packageName)
            d.setKeyguardDisabled(ad, false)
            d.setStatusBarDisabled(ad, false)
            d.setLockTaskPackages(ad, arrayOf())
            d.clearUserRestriction(ad, UserManager.DISALLOW_SAFE_BOOT)
            d.clearUserRestriction(ad, UserManager.DISALLOW_ADD_USER)
            d.setGlobalSetting(ad, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, "0")
            @Suppress("DEPRECATION")
            d.clearDeviceOwnerApp(a.packageName)
        }.onFailure { Log.w(TAG, "release", it) }
    }
}
