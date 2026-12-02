package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import net.iothing.iowall.NightFace
import net.iothing.iowall.AlarmWords
import java.time.LocalDate
import java.time.Instant
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import net.iothing.iowall.Dark
import java.time.LocalTime
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import net.iothing.iowall.Alarms
import net.iothing.iowall.Prefs
import net.iothing.iowall.MainActivity
import net.iothing.iowall.WallModel

/** Everything on the screen: setting up or the wall, and over either what rings, a short word, and the night. */
@Composable
fun WallRoot(model: WallModel, dark: StateFlow<Dark>, activity: MainActivity) {
    val signedIn by model.signedIn.collectAsStateWithLifecycle()
    val isDark by dark.collectAsStateWithLifecycle()
    val toast by model.toast.collectAsStateWithLifecycle()
    val ringing by Alarms.ringing.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // 1280 across, and never taller than the screen has room for (a 4:3 tablet has more than enough; a very wide
        // one is the limit)
        val unit = minOf(maxWidth.value / 1280f, maxHeight.value / 720f)
        CompositionLocalProvider(LocalUnit provides unit) {
            if (signedIn) WallScreen(model, activity) else SetupScreen(model, activity)

            if (toast.isNotEmpty()) {
                LaunchedEffect(toast) {
                    delay(3000)
                    model.toast.value = ""
                }
                Box(Modifier.fillMaxSize().padding(bottom = p(70)), contentAlignment = Alignment.BottomCenter) {
                    Text(toast, Modifier.clip(RoundedCornerShape(50)).background(Color(0xE61B2533)).padding(horizontal = p(28), vertical = p(14)),
                        color = TEXT, fontSize = f(26))
                }
            }

            ringing?.let { r ->
                Box(Modifier.fillMaxSize().background(Color(0xD9000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(p(28))) {
                        Text(r.what, color = TEXT, fontSize = f(72), fontWeight = FontWeight.Light)
                        Row(horizontalArrangement = Arrangement.spacedBy(p(24))) {
                            val t = r.timer
                            if (t != null) Btn("1 more minute", color = CARD2) { Alarms.more(t) } else Btn("Snooze", color = CARD2) { Alarms.snooze() }
                            Btn("Stop", on = true) { Alarms.stop() }
                        }
                        if (Prefs.listen) Text("or say “Hey Jarvis, stop” between two rings", color = DIM, fontSize = f(24))
                    }
                }
            }

            if (isDark != Dark.NO) Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (isDark == Dark.CLOCK) FaintClock()
            }
        }
    }
}

/** The clock of a dark room (NightFace): the digits as wide as the screen, the alarms that are set small under them,
 *  and all of it a little elsewhere every minute, so it leaves no mark on a screen that keeps one. */
@Composable
private fun BoxScope.FaintClock() {
    var now by remember { mutableStateOf(LocalTime.now(zone())) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now(zone())
            delay(1000L * (60 - now.second))
        }
    }
    val changed by Alarms.alarmsChanged.collectAsStateWithLifecycle()
    val alarms = remember(changed, now.hour) { Alarms.alarmsOn().take(3) }
    val m = now.hour * 60 + now.minute
    BoxWithConstraints(Modifier.fillMaxSize().offset(x = p((m * 37) % 25 - 12), y = p((m * 53) % 17 - 8))) {
        val px = LocalDensity.current.density
        val w = (maxWidth.value * px).toInt()
        val h = (maxHeight.value * px * if (alarms.isEmpty()) 0.80f else 0.70f).toInt()
        val face = remember(w, h, now.hour, now.minute, Prefs.clock24) { NightFace.draw(w, h, now.hour, now.minute, Prefs.clock24).asImageBitmap() }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(face, null)
            if (alarms.isNotEmpty()) Row(Modifier.padding(top = p(6)), horizontalArrangement = Arrangement.spacedBy(p(44)), verticalAlignment = Alignment.CenterVertically) {
                val today = LocalDate.now(zone())
                alarms.forEach { a ->
                    val day = if (a.days == 0 && a.after > 0) Instant.ofEpochMilli(a.after).atZone(zone()).toLocalDate() else null
                    val days = AlarmWords.days(a.days, day, today).takeIf { it != "every day" }.orEmpty()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(10))) {
                        Icon(Icons.Filled.Alarm, null, Modifier.size(p(40)), tint = Color(NightFace.DIGIT))
                        Text(AlarmWords.time(a.hour, a.minute, Prefs.clock24), color = Color(NightFace.DOT), fontSize = f(40), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (days.isNotEmpty()) Text(days, color = Color(NightFace.WHERE_THEY_MEET).copy(alpha = 1f), fontSize = f(30), maxLines = 1)
                    }
                }
            }
        }
    }
}
