package net.iothing.iowall

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** An answer of the start page; status < 0: none came (why says so). */
class Reply(val status: Int, val body: ByteArray?, val why: String) {
    val ok get() = status in 200..299
    val text get() = body?.toString(Charsets.UTF_8) ?: ""
    fun json(): JSONObject? = runCatching { JSONObject(text) }.getOrNull()
}

/** HTTP to the start page with the tablet's app password (as the firmware's api.c). Blocking: call it off the main
 *  thread (Dispatchers.IO). */
object Api {
    /** The address as typed ("192.168.1.20:8600", "Start.Example.com/") made a URL, or null. */
    fun normalize(input: String): String? {
        var t = input.trim().trimEnd('/', '#', ' ')
        if (t.isEmpty() || t.contains(' ')) return null
        val hostAt = t.indexOf("://").let { if (it >= 0) it + 3 else 0 }
        val pathAt = t.indexOf('/', hostAt).let { if (it < 0) t.length else it }
        t = t.substring(0, pathAt).lowercase() + t.substring(pathAt)
        if (!t.startsWith("http://") && !t.startsWith("https://")) t = "http://$t"
        return if (t.length > 8) t else null
    }

    fun get(path: String, base: String? = null) = request("GET", path, null, base)
    fun post(path: String, body: JSONObject? = JSONObject(), base: String? = null) = request("POST", path, body?.toString(), base)

    /** A stream of server-sent events: [onData] gets each event's data until the start page ends it, an error does, or
     *  [going] says to stop (looked at when a line comes: the start page sends one at least every 20 seconds). */
    fun events(path: String, going: () -> Boolean, onData: (String) -> Unit) {
        val c = URL(Prefs.server + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 60_000
            c.setRequestProperty("Accept", "text/event-stream")
            c.setRequestProperty("Authorization", "Bearer ${Prefs.token}")
            if (c.responseCode != 200) return
            c.inputStream.bufferedReader().use { r ->
                while (going()) {
                    val line = r.readLine() ?: break
                    if (line.startsWith("data:")) onData(line.substring(5).trim())
                }
            }
        } finally {
            c.disconnect()
        }
    }

    /** A body that is not JSON: a recording. */
    fun postBytes(path: String, bytes: ByteArray, type: String) = request("POST", path, null, null, null, bytes, type)

    fun request(method: String, path: String, body: String? = null, base: String? = null, authorization: String? = null,
                bytes: ByteArray? = null, type: String = "application/json"): Reply {
        val server = base ?: Prefs.server
        if (server.isEmpty()) return Reply(-1, null, "No address set")
        val c = try {
            URL(server + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return Reply(-1, null, "That address cannot be used")
        }
        return try {
            c.requestMethod = method
            c.connectTimeout = 10_000
            c.readTimeout = if (bytes != null) 60_000 else 30_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json, image/jpeg")
            val auth = authorization ?: Prefs.token.takeIf { it.isNotEmpty() }?.let { "Bearer $it" }
            if (!auth.isNullOrEmpty()) c.setRequestProperty("Authorization", auth)   // "": none, for what anyone may ask
            val send = bytes ?: body?.toByteArray()
            if (send != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.setFixedLengthStreamingMode(send.size)
                c.outputStream.use { it.write(send) }
            }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { it.readBytes() }
            var why = ""
            if (status >= 400) {
                why = runCatching { JSONObject(String(bytes ?: ByteArray(0))).optString("detail") }.getOrNull().orEmpty()
                if (why.isEmpty()) why = "The start page said $status"
                if (status == 401) why = "Not signed in (the app password was removed?)"
            }
            Reply(status, bytes, why)
        } catch (e: UnknownHostException) {
            Reply(-1, null, "No such address (${e.message ?: "unknown host"})")
        } catch (e: SocketTimeoutException) {
            Reply(-1, null, "The start page did not answer in time")
        } catch (e: SSLException) {
            Reply(-1, null, "The secure connection failed (${e.message ?: "certificate"})")
        } catch (e: IOException) {
            Reply(-1, null, e.message ?: "No answer")
        } finally {
            c.disconnect()
        }
    }
}
