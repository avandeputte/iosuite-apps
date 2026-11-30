package net.iothing.iowall

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * The tablet as a player of Music Assistant (the music server that comes with Home Assistant): it shows up there as a
 * player of its own, to play to, to group and to put in automations, and Home Assistant gets a media player for it.
 *
 * It speaks SlimProto, the protocol of the Squeezebox players, which Music Assistant serves with its "Squeezelite"
 * player provider: a TCP connection to port 3483 on which the server says what to do ("strm": start this stream,
 * pause, stop; "audg": the volume) and the player says how it goes ("STAT"). The music itself is an HTTP stream the
 * server names, played here with ExoPlayer. The server is found by a broadcast on the network (as the players do), or
 * is the address typed in Settings.
 *
 * The tablet talks to Music Assistant directly, on the home's network: sound cannot go by way of the start page.
 */
object Music {
    /** For Settings and the wall: is it on, does Music Assistant know the tablet, does something play. */
    data class Now(val on: Boolean = false, val connected: Boolean = false, val playing: Boolean = false, val server: String = "", val note: String = "")

    private val _now = MutableStateFlow(Now())
    val now: StateFlow<Now> = _now

    private const val PORT = 3483
    private const val CAPS = "Model=squeezelite,AccuratePlayPoints=1,HasDigitalOut=0,HasPolarityInversion=0,Balance=0," +
        "Firmware=v1.9.9-1432,ModelName=ioWall,MaxSampleRate=48000,flc,mp3,aac,ogg"

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var epoch = 0             // counts starts and stops: a thread of an earlier one ends
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null

    // the player and what it is at: touched on the main thread only
    private var player: ExoPlayer? = null
    private var stream = 0                      // counts streams, so a late word of an old one is not acted on
    private var autostart = true
    private var readySaid = false
    private var startSaid = false
    private var ticks = 0

    // what the status reports say, written on the main thread and read where they are sent
    @Volatile private var positionMs = 0L
    @Volatile private var playing = false
    @Volatile private var loaded = false
    @Volatile private var volume = 1f
    @Volatile private var powered = true
    @Volatile private var ducked = false

    /** Starts or stops as Settings says; called at start and when a setting changes. */
    fun sync(c: Context) {
        app = c.applicationContext
        if (Prefs.music && Prefs.token.isNotEmpty()) start() else stop()
    }

    /** A setting of the player changed (its name, the server's address): connect again. */
    fun restart(c: Context) {
        stop()
        sync(c)
    }

    /** Quieter while the assistant listens and answers. */
    fun duck(on: Boolean) {
        ducked = on
        main.post { applyVolume() }
    }

    fun status(): String {
        val n = _now.value
        return when {
            !n.on -> "Off. On, the tablet is a player in Music Assistant: play to it from there or from Home Assistant."
            n.connected -> "“${Prefs.musicName}” in Music Assistant at ${n.server}" + if (n.playing) ", playing." else "."
            else -> n.note.ifEmpty { "Looking for Music Assistant…" }
        }
    }

    private fun start() {
        if (_now.value.on) return
        val mine = ++epoch
        _now.value = Now(on = true, note = "Looking for Music Assistant on the network…")
        thread(name = "music", isDaemon = true) { loop(mine) }
    }

    private fun stop() {
        epoch++
        runCatching { socket?.close() }
        main.post {
            main.removeCallbacks(tick)
            player?.release()
            player = null
            playing = false
            loaded = false
        }
        _now.value = Now()
    }

    private fun alive(mine: Int) = mine == epoch

    private fun pause(ms: Long, mine: Int) {
        val until = SystemClock.elapsedRealtime() + ms
        while (alive(mine) && SystemClock.elapsedRealtime() < until) Thread.sleep(250)
    }

    private fun loop(mine: Int) {
        var wait = 3_000L
        while (alive(mine)) {
            val typed = Prefs.musicServer.trim()
            val host = typed.ifEmpty { discover() ?: beside() }
            if (host.isNullOrEmpty()) {
                if (alive(mine)) _now.value = Now(on = true, note = "Music Assistant was not found on the network. Is its “Squeezelite” player provider on? " +
                    "Its address can be typed below.")
                pause(20_000, mine)
                continue
            }
            val began = SystemClock.elapsedRealtime()
            val why = runCatching { session(host, mine) }.exceptionOrNull()
            runCatching { socket?.close() }
            socket = null
            out = null
            main.post {
                main.removeCallbacks(tick)
                halt()
            }
            if (!alive(mine)) break
            Log.i(TAG, "music: the connection to $host ended (${why?.message ?: "closed"})")
            _now.value = Now(on = true, note = "Music Assistant at $host does not answer (${why?.message ?: "it closed the connection"}); trying again.")
            if (SystemClock.elapsedRealtime() - began > 60_000) wait = 3_000L
            pause(wait, mine)
            wait = (wait * 2).coerceAtMost(30_000L)
        }
    }

    private var said = ""

    /** A line in the log, once for the same words in a row: the search goes on every twenty seconds. */
    private fun once(text: String) {
        if (text == said) return
        said = text
        Log.i(TAG, "music: $text")
    }

    /** The server that answers the players' broadcast ("who serves SlimProto here?"), or null. Asked of the whole
     *  network and of each network the tablet is on by its own broadcast address (some routers drop the first). */
    private fun discover(): String? {
        val to = LinkedHashSet<InetAddress>()
        runCatching { to.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            for (n in NetworkInterface.getNetworkInterfaces()) {
                if (!n.isUp || n.isLoopback) continue
                n.interfaceAddresses.mapNotNullTo(to) { it.broadcast }
            }
        }
        val found = runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 2500
                val ask = "eIPAD\u0000NAME\u0000JSON\u0000".toByteArray(Charsets.ISO_8859_1)
                to.forEach { a -> runCatching { s.send(DatagramPacket(ask, ask.size, a, PORT)) } }
                val buf = ByteArray(512)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                if (p.length > 0 && buf[0] == 'E'.code.toByte()) p.address.hostAddress else null
            }
        }.getOrNull()
        once(if (found != null) "found on the network at $found" else "asked the network (${to.joinToString { it.hostAddress ?: "?" }}): no answer")
        return found
    }

    /** Music Assistant most often runs beside Home Assistant, on the same machine: where the start page says Home
     *  Assistant is, when something answers on the players' port there. */
    private fun beside(): String? {
        val url = Api.get("/api/ha").let { if (it.status == 200) it.json()?.str("url") else null }.orEmpty()
        val host = runCatching { java.net.URI(url).host }.getOrNull()
        if (host.isNullOrEmpty()) return null
        val there = runCatching { Socket().use { it.connect(InetSocketAddress(host, PORT), 2500) } }.isSuccess
        if (there) Log.i(TAG, "music: found beside Home Assistant at $host") else once("nothing on port $PORT beside Home Assistant at $host")
        return if (there) host else null
    }

    private fun session(host: String, mine: Int) {
        val s = Socket()
        s.connect(InetSocketAddress(host.substringBefore(':'), host.substringAfter(':', "").toIntOrNull() ?: PORT), 6000)
        s.tcpNoDelay = true
        s.keepAlive = true
        socket = s
        out = s.getOutputStream()
        val input = DataInputStream(BufferedInputStream(s.getInputStream()))
        send("HELO", helo())
        Log.i(TAG, "music: connected to $host as ${Prefs.musicName}")
        _now.value = Now(on = true, connected = true, server = host)
        main.post {
            main.removeCallbacks(tick)
            main.postDelayed(tick, 1000)
        }
        while (alive(mine)) {
            // from the server: two bytes of length, four of the command's name, the rest its body
            val len = input.readUnsignedShort()
            if (len < 4) error("a broken message")
            val op = ByteArray(4)
            input.readFully(op)
            val body = ByteArray(len - 4)
            input.readFully(body)
            handle(String(op, Charsets.ISO_8859_1), body, host.substringBefore(':'))
        }
    }

    /** The player's own address on the network, as a Squeezebox has one: made once, kept. Music Assistant knows the
     *  player by it. */
    private fun mac(): ByteArray {
        var hex = Prefs.musicId
        if (hex.length != 12) {
            val b = ByteArray(6)
            SecureRandom().nextBytes(b)
            b[0] = ((b[0].toInt() and 0xFC) or 0x02).toByte()   // one made up here, not a maker's
            hex = b.joinToString("") { "%02x".format(it) }
            Prefs.musicId = hex
        }
        return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun helo(): ByteArray {
        val caps = CAPS.toByteArray(Charsets.ISO_8859_1)
        val b = ByteBuffer.allocate(36 + caps.size)
        b.put(12.toByte())          // the kind of player: a software one
        b.put(0.toByte())           // its revision
        b.put(mac())
        b.put(ByteArray(16))        // uuid
        b.putShort(0)               // wlan channels
        b.putLong(0)                // bytes received
        b.put('e'.code.toByte())
        b.put('n'.code.toByte())
        b.put(caps)
        return b.array()
    }

    /** To the server: four bytes of the message's name, four of length, its body. In the order asked, off every
     *  thread that asks. */
    private fun send(op: String, body: ByteArray) {
        val o = out ?: return
        val head = ByteBuffer.allocate(8).put(op.toByteArray(Charsets.ISO_8859_1)).putInt(body.size).array()
        io.execute {
            runCatching {
                o.write(head)
                o.write(body)
                o.flush()
            }.onFailure { runCatching { socket?.close() } }
        }
    }

    /** How it goes: [event] is what happened (STMs: the track started; STMt: nothing, the regular word). */
    private fun stat(event: String, serverTime: Int = 0) {
        val pos = positionMs
        val b = ByteBuffer.allocate(53)
        b.put(event.toByteArray(Charsets.ISO_8859_1))
        b.put(0.toByte()).put(0.toByte()).put(0.toByte())
        b.putInt(2 * 1024 * 1024)                           // the stream's buffer
        b.putInt(if (loaded) 1024 * 1024 else 0)            // and how full
        b.putLong(pos * 100)                                // bytes received, about
        b.putShort(0xFFFF.toShort())                        // signal: wired
        b.putInt(SystemClock.elapsedRealtime().toInt())     // the player's clock, ms
        b.putInt(3_528_000)                                 // the output's buffer
        b.putInt(if (playing) 352_800 else 0)               // and how full
        b.putInt((pos / 1000).toInt())
        b.putShort(0)                                       // voltage
        b.putInt(pos.toInt())
        b.putInt(serverTime)
        b.putShort(0)                                       // no error
        send("STAT", b.array())
    }

    private fun handle(op: String, body: ByteArray, host: String) {
        when (op) {
            "strm" -> strm(body, host)
            "audg" -> if (body.size >= 18) {
                // the volume: the new gain is 16.16 fixed point, 65536 full
                val b = ByteBuffer.wrap(body)
                val old = b.int
                b.int
                b.get()
                b.get()
                val gain = b.int
                volume = if (gain in 1..65536) gain / 65536f else if (gain > 65536) 1f else (old.coerceIn(0, 128) / 128f).let { if (gain == 0) 0f else it }
                main.post { applyVolume() }
            }
            "aude" -> if (body.isNotEmpty()) {   // the output on or off (the player "powered"): the first of its two switches
                powered = body[0].toInt() != 0
                main.post { applyVolume() }
            }
            "setd" -> if (body.isNotEmpty() && body[0].toInt() == 0) {
                if (body.size == 1) {
                    // the server asks the player's name
                    val name = Prefs.musicName.toByteArray(Charsets.UTF_8)
                    send("SETD", ByteArray(name.size + 2).also { name.copyInto(it, 1) })
                } else {
                    // or gives it one
                    val name = String(body, 1, body.size - 1, Charsets.UTF_8).trimEnd('\u0000').trim()
                    if (name.isNotEmpty()) Prefs.musicName = name.take(40)
                }
            }
        }
    }

    private fun strm(body: ByteArray, host: String) {
        if (body.size < 24) return
        val command = body[0].toInt().toChar()
        val auto = body[1].toInt().toChar()
        val flags = body[11].toInt() and 0xFF
        val b = ByteBuffer.wrap(body, 14, 10)
        val word = b.int                               // "replay gain": a time, for pause, unpause and the regular word
        val port = b.short.toInt() and 0xFFFF
        val ip = b.int
        when (command) {
            's' -> {
                // start a stream: what follows is the HTTP request to make of the server
                val request = String(body, 24, body.size - 24, Charsets.ISO_8859_1)
                val path = request.substringBefore("\r\n").split(' ').getOrNull(1) ?: return
                val named = Regex("(?im)^Host:\\s*(\\S+)").find(request)?.groupValues?.get(1)
                val address = if (ip == 0) host else "%d.%d.%d.%d".format(ip ushr 24 and 0xFF, ip ushr 16 and 0xFF, ip ushr 8 and 0xFF, ip and 0xFF)
                val url = when {
                    path.startsWith("http://") || path.startsWith("https://") -> path
                    flags and 0x20 != 0 && named != null -> "https://$named$path"
                    else -> "http://$address:$port$path"
                }
                powered = true   // a stream to play is the output wanted on, whatever was said before
                stat("STMc")
                main.post { play(url, auto == '1' || auto == '3') }
            }
            'p' -> main.post {
                player?.pause()
                if (word > 0) main.postDelayed({ player?.play() }, word.toLong()) else stat("STMp")
            }
            'u' -> main.post {
                player?.play()
                stat("STMr")
            }
            'q', 'f' -> main.post {
                halt()
                stat("STMf")
            }
            't' -> stat("STMt", word)
        }
    }

    // ------------------------------------------------------------------ the player (main thread)

    private fun applyVolume() {
        player?.volume = (if (powered) volume else 0f) * (if (ducked) 0.2f else 1f)
    }

    private fun play(url: String, auto: Boolean) {
        stream++
        val p = player ?: ExoPlayer.Builder(app).build().also {
            it.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            it.addListener(listener)
            player = it
        }
        autostart = auto
        readySaid = false
        startSaid = false
        loaded = true
        positionMs = 0
        p.stop()
        p.clearMediaItems()
        p.setMediaItem(MediaItem.fromUri(url))
        p.playWhenReady = auto
        p.prepare()
        applyVolume()
        Log.i(TAG, "music: a stream from ${url.substringBefore('?').take(80)}")
    }

    /** Nothing plays any more (the server said stop, or the connection went). */
    private fun halt() {
        stream++
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
        loaded = false
        playing = false
        positionMs = 0
        _now.update { it.copy(playing = false) }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> if (!readySaid) {
                    readySaid = true
                    send("RESP", "HTTP/1.0 200 OK\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                    if (!autostart) stat("STMl")   // enough is here: the server says when to start (players in a group start together)
                }
                Player.STATE_ENDED -> {
                    // the stream is through: the server may have the next track; if it names none, the music is over
                    val mine = stream
                    stat("STMd")
                    main.postDelayed({
                        if (mine == stream) {
                            loaded = false
                            playing = false
                            stat("STMu")
                            _now.update { it.copy(playing = false) }
                        }
                    }, 1500)
                }
                else -> {}
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (isPlaying && !startSaid) {
                startSaid = true
                stat("STMs")
            }
            _now.update { it.copy(playing = isPlaying) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "music: ${error.errorCodeName}", error)
            loaded = false
            playing = false
            stat("STMn")
            _now.update { it.copy(playing = false) }
        }
    }

    /** Each second while Music Assistant knows the tablet: where the track is, said every second while it plays and
     *  every five while it does not. */
    private val tick = object : Runnable {
        override fun run() {
            player?.let { if (loaded) positionMs = it.currentPosition.coerceAtLeast(0) }
            if (playing || ++ticks % 5 == 0) stat("STMt")
            main.postDelayed(this, 1000)
        }
    }
}
