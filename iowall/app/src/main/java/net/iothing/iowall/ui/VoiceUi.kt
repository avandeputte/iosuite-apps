package net.iothing.iowall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.iothing.iowall.Voice
import net.iothing.iowall.VoiceState

/** What the voice is doing, over the wall: listening (the ring grows with the room's sound), thinking, the answer. */
@Composable
fun VoiceOverlay() {
    val s by Voice.state.collectAsStateWithLifecycle()
    if (s == VoiceState.Idle) return
    // an answer stays long enough to read, then goes
    LaunchedEffect(s) {
        val st = s
        if (st is VoiceState.Answer && !st.more && !st.speaking) {
            // said to its end, it goes soon; not said, or cut short by a touch, it stays long enough to be read
            delay(if (st.heardOut) 4000 else 9000 + st.said.length * 40L)
            Voice.dismiss()
        } else if (st is VoiceState.Problem) {
            delay(5000)
            Voice.dismiss()
        }
    }
    // in the middle of the screen, where the wall has only the photo
    Box(Modifier.fillMaxSize().padding(bottom = p(70)), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(max = p(1000)).clip(RoundedCornerShape(p(28))).background(Color(0xF01B2533)).clickable { Voice.dismiss() }
                .padding(horizontal = p(28), vertical = p(20)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(p(22)),
        ) {
            val level = (s as? VoiceState.Listening)?.level ?: 0f
            Box(Modifier.size(p(64)).graphicsLayer { scaleX = 1f + level * 0.5f; scaleY = 1f + level * 0.5f }.clip(CircleShape)
                .background(if (s is VoiceState.Listening) ACCENT else CARD2), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Mic, null, Modifier.size(p(36)), tint = TEXT)
            }
            Column(verticalArrangement = Arrangement.spacedBy(p(4))) {
                when (val st = s) {
                    is VoiceState.Listening -> {
                        Text("Listening…", color = TEXT, fontSize = f(32))
                        Text("Touch the screen to cancel", color = DIM, fontSize = f(22))
                    }
                    VoiceState.Thinking -> {
                        Text("Asking Home Assistant…", color = TEXT, fontSize = f(32))
                        Text("Touch the screen to cancel", color = DIM, fontSize = f(22))
                    }
                    is VoiceState.Answer -> {
                        if (st.heard.isNotEmpty()) Text("“${st.heard}”", color = DIM, fontSize = f(24))
                        Text(st.said.ifEmpty { "Done" }, color = TEXT, fontSize = f(32), lineHeight = f(40))
                        if (st.speaking) Text("Touch the screen to stop the voice", color = DIM, fontSize = f(22))
                    }
                    is VoiceState.Problem -> Text(st.text, color = SUNNY, fontSize = f(28))
                    VoiceState.Idle -> {}
                }
            }
        }
    }
}
