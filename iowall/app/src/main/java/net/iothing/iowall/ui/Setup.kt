package net.iothing.iowall.ui

import android.os.Build
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.iothing.iowall.Api
import net.iothing.iowall.Kiosk
import net.iothing.iowall.MainActivity
import net.iothing.iowall.Prefs
import net.iothing.iowall.WallModel
import net.iothing.iowall.str
import org.json.JSONObject

/** The name the tablet's app password carries in the start page's Settings › Account: "Wall display (Pixel Tablet)". */
fun deviceLabel(): String = "Wall display (${Build.MODEL.take(40)})"

/** A text field in the wall's colours. */
@Composable
fun Field(
    value: String, onValue: (String) -> Unit, hint: String, modifier: Modifier = Modifier, password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text, capitalize: Boolean = false, onDone: () -> Unit = {},
) {
    Box(modifier.clip(RoundedCornerShape(p(14))).background(CARD2).padding(horizontal = p(20), vertical = p(16))) {
        if (value.isEmpty()) Line(hint, 28, DIM)
        BasicTextField(
            value, onValue, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(color = TEXT, fontSize = f(28)), cursorBrush = SolidColor(TEXT),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ImeAction.Done, autoCorrectEnabled = false,
                capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
        )
    }
}

private data class Pairing(val base: String, val token: String, val code: String, val url: String, val every: Int)

/**
 * Setting up, as the firmware's ui_setup.c: the start page's address, then let the tablet in with a code (a phone scans
 * the QR code, or the start page's #/pair takes the code) or with a name and a password. Either way the tablet keeps
 * only an app password of that person ("Wall display (<model>)"), so it sees what they see.
 */
@Composable
fun SetupScreen(model: WallModel, activity: MainActivity) {
    val scope = rememberCoroutineScope()
    val why by model.setupWhy.collectAsStateWithLifecycle()
    var address by remember { mutableStateOf(Prefs.server.removePrefix("http://")) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var byPassword by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    fun check() {
        val base = Api.normalize(address)
        if (base == null) {
            error = "Type the start page's address: 192.168.1.20:8600 or https://start.example.com"
            return
        }
        busy = true
        error = ""
        scope.launch {
            val (found, err) = withContext(Dispatchers.IO) {
                // the start page answers /api/status to anyone; then a code for this tablet
                val s = Api.request("GET", "/api/status", base = base, authorization = "")
                if (s.status != 200 || !s.text.contains("\"version\"")) {
                    return@withContext null to s.why.ifEmpty { "That does not look like the start page" }
                }
                val r = Api.request("POST", "/api/wall/pair", JSONObject().put("label", deviceLabel()).toString(), base, "")
                val o = r.json()
                when {
                    r.status == 200 && o != null && o.str("token").isNotEmpty() ->
                        Pairing(base, o.str("token"), o.str("code"), o.str("approveUrl"), o.optInt("every", 3).coerceAtLeast(2)) to ""
                    r.status == 404 -> null to "The start page is too old for a wall display: update it first"
                    else -> null to r.why.ifEmpty { "No code came" }
                }
            }
            busy = false
            pairing = found
            error = err
        }
    }

    // waiting for someone to approve the code
    pairing?.let { pr ->
        LaunchedEffect(pr.token) {
            while (true) {
                delay(pr.every * 1000L)
                val r = withContext(Dispatchers.IO) { Api.request("GET", "/api/wall/pair/${pr.token}", base = pr.base, authorization = "") }
                if (r.status == 200) {
                    val o = r.json()
                    val pw = o?.str("password").orEmpty()
                    if (pw.isNotEmpty()) {
                        model.signedIn(pr.base, pw, o?.str("name").orEmpty())
                        break
                    }
                } else if (r.status == 404) {
                    pairing = null
                    error = "The code has expired: ask for a new one"
                    break
                }
            }
        }
    }

    fun signIn(base: String) {
        busy = true
        error = ""
        scope.launch {
            val auth = "Basic " + Base64.encodeToString("$name:$password".toByteArray(), Base64.NO_WRAP)
            val r = withContext(Dispatchers.IO) {
                Api.request("POST", "/api/auth/app-passwords", JSONObject().put("label", deviceLabel()).toString(), base, auth)
            }
            busy = false
            val o = r.json()
            val pw = o?.str("password").orEmpty()
            if (r.status == 200 && pw.isNotEmpty()) {
                password = ""
                model.signedIn(base, pw, o?.str("name")?.ifEmpty { name } ?: name)
            } else {
                error = if (r.status == 401) "Wrong name or password" else r.why.ifEmpty { "It did not sign in" }
            }
        }
    }

    // on a small tablet the keyboard leaves room for half of this: what is typed in and its buttons are what stays
    val scroll = rememberScrollState()
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(typing, scroll.maxValue) { if (typing) scroll.animateScrollTo(scroll.maxValue) }
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1420)).imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(p(820)).verticalScroll(scroll).padding(vertical = p(28)), verticalArrangement = Arrangement.spacedBy(p(16))) {
            Text("The wall", color = TEXT, fontSize = f(64), fontWeight = FontWeight.Light)
            if (why.isNotEmpty()) Text(why, color = SUNNY, fontSize = f(24))
            val pr = pairing
            if (pr == null) {
                Text("Where is the start page? Its address at home, or its name on the internet when no sign-in page stands in front of it.",
                    color = DIM, fontSize = f(24))
                Field(address, { address = it }, "192.168.1.20:8600", Modifier.fillMaxWidth(), keyboard = KeyboardType.Uri, onDone = ::check)
                Row(horizontalArrangement = Arrangement.spacedBy(p(12)), verticalAlignment = Alignment.CenterVertically) {
                    Btn(if (busy) "Asking…" else "Continue", on = true) { if (!busy) check() }
                    Btn("Android settings (Wi-Fi)") { Kiosk.leave(activity) }
                }
            } else if (!byPassword) {
                Row(horizontalArrangement = Arrangement.spacedBy(p(40)), verticalAlignment = Alignment.CenterVertically) {
                    if (pr.url.isNotEmpty()) Qr(pr.url, 300)
                    Column(verticalArrangement = Arrangement.spacedBy(p(10))) {
                        Text("Let this tablet in", color = TEXT, fontSize = f(32))
                        Text("Scan the code with your phone, or open the start page at #/pair and type:", color = DIM, fontSize = f(24))
                        Text(pr.code, color = TEXT, fontSize = f(84), fontWeight = FontWeight.SemiBold, letterSpacing = f(8))
                        Text("Waiting for you to approve it…", color = DIM, fontSize = f(22))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(p(12))) {
                    Btn("Sign in with a name and password instead") { byPassword = true; error = "" }
                    Btn("Another address") { pairing = null; error = "" }
                }
            } else {
                Text("Sign in at ${pr.base}", color = TEXT, fontSize = f(32))
                Text("The tablet keeps an app password of yours, never the password you type here.", color = DIM, fontSize = f(22))
                Field(name, { name = it }, "Name", Modifier.fillMaxWidth())
                Field(password, { password = it }, "Password", Modifier.fillMaxWidth(), password = true, onDone = { signIn(pr.base) })
                Row(horizontalArrangement = Arrangement.spacedBy(p(12))) {
                    Btn(if (busy) "Signing in…" else "Sign in", on = true) { if (!busy) signIn(pr.base) }
                    Btn("Use the code instead") { byPassword = false; error = "" }
                }
            }
            if (error.isNotEmpty()) Text(error, color = RED, fontSize = f(24))
            Text(if (Kiosk.isOwner(activity)) "This tablet is locked to the wall." else "This tablet is not locked to the wall yet: see the README (device owner).",
                color = DIM, fontSize = f(22))
        }
    }
}

/** A QR code, black on white. */
@Composable
fun Qr(text: String, size: Int) {
    val m: BitMatrix? = remember(text) { runCatching { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0) }.getOrNull() }
    if (m == null) return
    Canvas(Modifier.size(p(size)).clip(RoundedCornerShape(p(12))).background(Color.White).padding(p(14))) {
        val cell = this.size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (m.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
