package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
fun WallRoot(model: WallModel, dark: StateFlow<Boolean>, activity: MainActivity) {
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

            if (isDark) Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
}
