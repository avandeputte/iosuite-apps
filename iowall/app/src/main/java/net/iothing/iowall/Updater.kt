package net.iothing.iowall

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from the release `iowall-latest` of avandeputte/iosuite-apps (version.txt: the build's number, iowall.apk),
 * at 3 AM or from Settings › Check and update, as the firmware does from `wall-latest`. As the device owner it installs
 * without asking and the wall starts again by itself (StartReceiver); otherwise Android asks on the screen first. A
 * build made by hand ("dev") never updates itself.
 */
object Updater {
    private const val BASE = "https://github.com/avandeputte/iosuite-apps/releases/download/iowall-latest"

    /** What a check found, in words for Settings. */
    @Volatile var last: String = ""

    private fun fetch(url: String, to: File? = null): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 15_000
            c.readTimeout = 60_000
            c.instanceFollowRedirects = true
            if (c.responseCode != 200) return null
            if (to != null) {
                c.inputStream.use { i -> to.outputStream().use { i.copyTo(it) } }
                ByteArray(0)
            } else {
                c.inputStream.use { it.readBytes() }
            }
        } finally {
            c.disconnect()
        }
    }

    /** The newest build's number, or null when the release could not be read. */
    suspend fun newest(): Int? = withContext(Dispatchers.IO) {
        runCatching { fetch("$BASE/version.txt")?.toString(Charsets.UTF_8)?.trim()?.substringAfterLast('.')?.toIntOrNull() }.getOrNull()
    }

    /** Checks, and installs when there is a newer one. Returns what it did, in words. */
    suspend fun checkAndUpdate(c: Context): String {
        if (BuildConfig.VERSION_NAME == "dev") return "A build made by hand does not update itself".also { last = it }
        val n = newest() ?: return "The release could not be read".also { last = it }
        if (n <= BuildConfig.VERSION_CODE) return "Up to date (1.${BuildConfig.VERSION_CODE})".also { last = it }
        last = "Downloading 1.$n…"
        val apk = File(c.cacheDir, "iowall.apk")
        val ok = withContext(Dispatchers.IO) { runCatching { fetch("$BASE/iowall.apk", apk) != null }.getOrDefault(false) }
        if (!ok) return "1.$n could not be downloaded".also { last = it }
        return withContext(Dispatchers.IO) {
            runCatching { install(c, apk); "Installing 1.$n: the wall starts again in a moment" }
                .getOrElse { "1.$n could not be installed (${it.message})" }
        }.also { last = it }
    }

    private fun install(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            if (android.os.Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("iowall.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val done = PendingIntent.getBroadcast(c, id, Intent(c, Done::class.java), flags)
            s.commit(done.intentSender)
        }
    }

    /** What Android says of the install: when it wants the person to agree first, it shows them. */
    class Done : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            Log.i(TAG, "update: $status ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                ask?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                last = "The update was not installed: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: status}"
            }
        }
    }
}
