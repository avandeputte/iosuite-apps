# ioWall

*The start page's wall on an Android tablet that does nothing else.*

An app that puts the wall of the [start page](https://github.com/avandeputte/iosuite/tree/main/iostart) (`#/wall`) on
a tablet, on power and always on, and takes the tablet over: it is the home screen, nothing else can be opened, and it
is back after a restart. It does what the [firmware for the ESP32-P4 screens](https://github.com/avandeputte/iosuite/tree/main/devices/tab5-wall)
does, with what a tablet adds. For Android 9 and later, on any maker's tablet.

- **The wall:** clock and date, the weather now with the coming hours and days and a rain note, today's events with
  their places ("6:00 PM Dinner @ Nan Xiang Dumpling") and the week's (a tap on Week), birthdays, today's tasks, Home
  Assistant tiles, and ioPix photos behind it all, one fading into the next (or a sky, or black: the start page's
  wall setting).
- **Whose each event is:** a wall in the living room is everyone's, so an event carries a badge, in their colour, for
  each member of the family it is for: the ones it is tagged with in ioCalendar, or, on a calendar of the person the
  tablet is signed in as, that person.
- **Views a swipe away,** each on the whole screen: the tablet's Home view, the month, today's tasks to tick off, the papers to
  renew, the weather and the headlines. A view is there when the person signed in may see its app; Settings chooses
  which are swiped to; a view left alone for three minutes goes back to the wall. Money and health are never on the
  wall, not even as views to switch on: it is read by whoever walks by.
- **The Home view:** the Home Assistant things chosen for this tablet, as tiles: a light with its brightness, a
  switch, a fan with its speed, the thermostat with − and +, a blind to open, stop and close, sensors to read. Every
  tablet has its own choice (Home › Choose): rooms whole, and single things from any other room or from none (a
  scene, a script, a helper), so a tablet that hangs between two rooms has things of both, each under its room's
  name. The rooms are Home Assistant's own areas, so there is nothing to keep twice: a whole room shows what people
  use there, without Home Assistant's diagnostic and configuration entities, and goes on following it: a device
  given that area in Home Assistant shows up by itself, and one thing of a whole room can be left out. Lights,
  switches, fans, players and thermostats are switched by a tap, and a script or a button picked for the tablet is
  run by one; a lock or a cover is only shown until an admin says "A tap switches it" beside it. An admin choosing for a tablet is what lets tablets switch what is
  chosen, so choosing asks for the PIN when one is set.
- **All of a device:** a tile shows the one thing people set most (a light's brightness, a fan's or a purifier's
  speed, the thermostat's temperature); the corner of the tile opens the rest. A thermostat: its temperature or its
  range, mode, preset, fan, swing and humidity. A fan or an air purifier: speed, its modes (auto, sleep), swing, which
  way it turns. A light: white from warm to cold, a color, an effect. A blind: position and tilt. A player: source,
  sound, mute, shuffle, repeat. A humidifier, a vacuum (start, pause, to its dock, find it, suction), a water heater,
  a select, a number. Each control is there because the device itself offers it. Under it, what else the device has
  in Home Assistant: its own settings and upkeep (a purifier's child lock, its display, what is left of its filter).
  Those are read there, and set once an admin lets a tap in (Home › Choose › the device's room › With their device).
- **What plays:** a media player among the tablet's things shows what it plays, with its sleeve, where the track is, play, pause,
  next, previous and the volume; and on the wall itself as a small strip under the clock.
- **A player of Music Assistant:** the tablet shows up in [Music Assistant](https://www.music-assistant.io/) (the
  music server that comes with Home Assistant) as a player of its own, to play to, to group with others and to use in
  automations. Turn on Music Assistant's "Squeezelite" player provider; the tablet finds it on the network, or beside
  Home Assistant where the start page knows it to be (or type its address in Settings), and Settings names the player. Home Assistant then has a media player for the tablet too:
  add it to the tablet's Home view for its sleeve and buttons. While the assistant listens and answers, the music is quieter.
- **The month:** the five weeks from this one, with what is on each day and an initial for whose it is, and the
  arrows turn to whole months; tap a day for its events in full and what comes after it, and add an event for that
  day.
- **The weather in full:** now, with what it feels like, the wind, humidity, UV, the air and the sun's hours; the
  next twelve hours as a line with the chance of rain; five days with how far each goes; the warnings in force; and
  the rain of the last hour as a moving map (radar from [RainViewer](https://www.rainviewer.com/) over the map
  of © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, darkened on the tablet and kept there
  for a month; the tablet fetches both itself: they learn roughly where it is, and nothing else).
- **Headlines:** the newest articles of the feeds followed on the start page's Feeds page, the newest one large; a
  tap opens one to read, and *Read it here* opens the article's own page on the wall, where its links can be
  followed (a page to read, not a browser: no address to type, only web links, nothing downloaded); or a code takes it
  along on a phone. Nothing is marked read from the wall.
- **A photo frame,** if you want one (Settings › Photo frame: On or Off, and after how long): left alone for ten minutes the wall shows the photo by itself,
  with a small clock; a touch brings the wall back. Not while a timer runs or the house has something to say.
- **Touch:** tap an event for its details and who it is for, tick a task done, tap a Home Assistant tile to switch it,
  tap the background for the bar and again for the next photo. The bar adds a task or an event, makes the photo a
  favorite in ioPix, and opens the timers, the alarms and Settings.
- **"Hey Jarvis":** say it, wait for the beep, and ask Home Assistant's assistant; the answer is shown and said
  aloud. The wake word is heard on the tablet itself, so nothing is sent anywhere until it is said. The microphone
  button on the bar asks without the wake word. A touch anywhere on the screen ends it at any point: while it
  listens the question is dropped, while Home Assistant is asked the answer is, and an answer being said aloud
  stops there (its words stay to be read; a tap on them puts them away). It needs the assistant turned on in the
  start page's Settings › Home Assistant.
- **Timers** are the family's: one started here counts down on every start page too, and one started there rings
  here. By a tap, or by voice: "Hey Jarvis, set a timer for ten minutes", "a five minute pasta timer", "an hour and
  a half", "cancel the timer". The wall starts these itself from the words Home Assistant heard (Home Assistant's
  own timers only run on its voice satellites).
- **What rings is stopped by voice too:** a ring is two seconds of sound and three of quiet, and in the quiet the
  tablet hears "Hey Jarvis". Then "stop" (or "that's enough", "okay, thanks") ends it, "snooze" gives a timer one more
  minute and an alarm its snooze. The ring is quiet while the assistant listens.
- **An alarm clock** (four alarms, by weekday or once, with snooze), on the tablet's speaker. By a tap, or by
  voice: "Hey Jarvis, set an alarm for 7 AM", "wake me up at half past six tomorrow", "an alarm at 6:45 on
  weekdays", "an alarm in twenty minutes", "cancel the 7 AM alarm", "what alarms are set?". A time said without
  morning or evening is the next time the clock shows it, and what was understood is shown ("An alarm for 7:00 PM
  today"). The house's own alarm ("arm the alarm") stays Home Assistant's.
- **Brightness:** by day as bright as the room (the tablet's light sensor), up to what Settings allows. At night,
  from 22:00 to 06:00 by default, it dims: by 5% down to 5%, then by one to "Lowest", the least light the screen
  gives, and under that the screen is off (or shows the clock below). A touch lights it for 30 seconds.
- **In the dark:** when the room is dark (under 3 lux for ten seconds), at any hour, the wall gives way to what
  Settings say: a clock, the screen off, or nothing. A tablet without a light sensor does so in the night's hours.
  - **A clock** on black at the screen's lowest brightness: the time in heavy round blue digits as wide as the
    screen, and small under it the alarms that are set (three at most, each with its days). It stands a little
    elsewhere every minute, so it leaves no mark on the screen. A touch or "Hey Jarvis" brings the wall back for 30
    seconds, and so does the light. The digits are [Nunito](https://github.com/googlefonts/nunito) Black, under the
    SIL Open Font License (`licenses/Nunito-OFL.txt`); the app carries only its ten digits.
  - **The screen off**, really: a black picture still glows on a screen with a light behind it, so the device owner
    turns the screen off (`lockNow`). A screen that is off feels no touch. It comes back on for an alarm or a timer
    that rings, for "Hey Jarvis" (a small foreground service keeps the microphone the wall's while the screen is
    off), when the room is lit again, and by the tablet's own button, which counts as a touch: the wall stays for 30
    seconds. On a tablet that is not locked to the wall the screen is only no longer kept on, and Android's own
    screen timeout turns it off.
- **Updates itself** at 3 AM from the release [`iowall-latest`](https://github.com/avandeputte/iosuite-apps/releases/tag/iowall-latest)
  (Settings turns that off, and has "Check and update").

## Install it

The wall can only lock the tablet to itself as its *device owner*, and Android lets an app be made that only on a
tablet with no account on it. So: a tablet fresh from a factory reset, and a computer with
[adb](https://developer.android.com/tools/releases/platform-tools) once.

1. Reset the tablet (Settings › System › Reset options › Erase all data). In the set-up that follows, join the
   Wi-Fi and **skip signing in to a Google account**, and skip the screen lock.
2. Turn on USB debugging: Settings › About tablet, tap *Build number* seven times; then Settings › System ›
   Developer options › USB debugging. Connect the tablet to the computer and allow it on the tablet's screen.
3. From the computer, with `iowall.apk` from the [release](https://github.com/avandeputte/iosuite-apps/releases/tag/iowall-latest):

   ```sh
   adb install iowall.apk
   adb shell dpm set-device-owner net.iothing.iowall/.AdminReceiver
   adb shell am start -n net.iothing.iowall/.MainActivity
   ```

   `set-device-owner` answers "Success". When it says there are accounts on the device, an account was added in
   step 1: remove it in Settings › Passwords & accounts (or reset again).
   On a tablet where the person is not Android's first user (Amazon's tablets of 2026, on Android 16: `adb shell am
   get-current-user` answers 10, not 0), the owner is set in that person's user:
   `adb shell dpm set-device-owner --user current net.iothing.iowall/.AdminReceiver`.
4. On the tablet: type the start page's address (`192.168.1.20:8600`, or `https://start.example.com` when no sign-in
   page such as Cloudflare Access stands in front of it), then let it in: scan the QR code with your phone, or open
   the start page at `#/pair` and type the code. Or sign in on the tablet with your name and password. The tablet
   gets an app password of yours ("Wall display (Pixel Tablet)", in the start page's Settings › Account), so it sees
   what you see. Remove that password and the tablet goes back to setting up.
5. USB debugging can be turned off again (Settings on the wall › Android settings).

From then on the tablet starts into the wall, Home and Recents do nothing, there is no status bar and no lock screen,
the screen stays on while it has power, and updates install by themselves.

**Without a reset** the app can still be installed and picked as the home app (Android asks at the first press of
Home). The system's bars are hidden and the screen kept on, but a swipe from the edge shows them again and Android's
own settings stay within reach: a wall, not a locked one. Updates then ask on the screen before they install.

**Leaving the wall:** Settings on the wall (tap the background, then Settings) has *Leave the wall*: *A browser* opens
one on the start page (the whole suite, its search box and bookmarks) and Home brings the wall back; *The tablet*
gives the whole tablet for a while, its own home screen and every app, where Home stays on the tablet's side, until
ioWall is opened from its apps or from Recents, or the tablet restarts. *Android settings* lets go of the tablet until
Home is pressed, and *Give the tablet back* makes it an ordinary tablet again for good (the app can then be removed).
A PIN set there is asked before each of these, and before signing out.

## Build it

Android Studio opens the folder as it is. From a shell, with a JDK 17 and the Android SDK (`ANDROID_HOME`):

```sh
cd iowall
./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew testReleaseUnitTest  # the tests
```

A build made by hand is version `dev` and never updates itself. `.github/workflows/iowall.yml` builds every pull
request that changes this folder and, on main, publishes the release the tablets update from; its builds are
`1.<the workflow's run number>`. Every published build is signed with one key, kept in the repository's secrets
(`tools/make-signing-key.sh` makes it): Android installs a build over another only when both are signed alike.

| File | What |
|---|---|
| `MainActivity.kt` | the one screen: full screen, kept on, the night's brightness, the tick behind timers and updates |
| `Kiosk.kt` | the device owner's rules: home screen, pinned, no lock screen, back after a restart |
| `Prefs.kt` | what is kept across restarts |
| `Api.kt` | HTTP to the start page with the tablet's app password |
| `Feed.kt` | the start page's wall feed (`/api/wall/feed`) |
| `WallModel.kt` | the feed every minute, the photos (`/api/wall/photo/<id>.jpg`), the views' data (`/api/trmnl/<screen>`, `/api/wall/days`, `/api/weather`, `/api/news/items`), the tablet's Home view (`/api/ha/display`), the taps |
| `HomeChoice.kt` | what the tablet's Home view shows: rooms whole, single things, what is left out (tested: `app/src/test`) |
| `Alarms.kt` | timers, alarms, their sound |
| `Voice.kt` | the wake word, the question, the answer (`/api/ha/assist/audio`) |
| `ListenService.kt` | the foreground service that keeps the microphone while the screen is off |
| `TimerWords.kt` | "a timer for ten minutes" as seconds and a name (tested: `app/src/test`) |
| `AlarmWords.kt` | "an alarm for seven on weekdays" as an hour, a minute and its days (tested: `app/src/test`) |
| `Music.kt` | the Music Assistant player: SlimProto to the server, the stream played with ExoPlayer |
| `Net.kt` | what is fetched from the internet itself: the rain map's tiles, a sleeve or a headline's photo |
| `Updater.kt` | updates from the release `iowall-latest` |
| `ui/` | the screens (Jetpack Compose), laid out for 1280 across as the firmware's are; `p()` brings each size to the tablet's screen |

The server side is in the start page: `iostart/wall.py`, and `iostart/homeassistant` for the rooms and each tablet's Home view.

## The wake word

"Hey Jarvis" is recognized by [openWakeWord](https://github.com/dscripka/openWakeWord)'s model of that name, run with
LiteRT. The app does not carry the models: it fetches three files (about 4 MB) from that project's release the first
time listening is turned on. They are licensed
[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) (not for commercial use).

The model gives each 80 ms of sound a score between 0 and 1, and a high score alone does not wake the tablet
(`WakeGate.kt`): the model is as sure of talk that only sounds alike, and of talk in the next room, as of the phrase said
to the tablet. Measured with the phrase and with household talk full of near misses ("Hey Travis", "the Jarvis
family"), in fifty synthetic voices: at the model's own bar of 0.5 that talk woke it 44 times an hour, and at 0.92
still about 28 times, because what it mistakes it mistakes confidently. What tells them apart is how long the score
lasts and how loud the voice is:

| *How easily it wakes* | a score of | in | by a voice | phrases caught | mistakes an hour, of talk in the same room |
|---|---|---|---|---|---|
| Easily | 0.5 | one piece | of any loudness | 96% | 44 |
| Normal | 0.8 | 3 of the last 4 pieces | 6 times the room's quiet | 93% | 12 |
| Strict | 0.9 | 3 of the last 5 pieces | 12 times the room's quiet | 92% | 5 |

The room's quiet is the lowest level the microphone has heard (it creeps up so slowly that a night resets it), so the
loudness asked for does not depend on the tablet's microphone; on a Pixel Tablet the quiet is about 6, a voice in the
room 300 and more (talk in the next room has not been measured there; it should stay well under the 70 asked for). While a timer or an alarm rings the rule is the easy one, so
that "Hey Jarvis, stop" is heard over it. Every rise of the score is written to the log with what came of it (`adb
logcat -s iowall | grep voice:`), and the last one is shown in the tablet's settings under *How easily it wakes*.

The words decide in the end. At Normal and Strict the two seconds before the wake go to the start page with the
question (`/api/ha/assist/audio?wake=hey jarvis`), which has Home Assistant turn the sound into words first and only
asks what came after "Jarvis" when that word is among them (written with a letter off, "Jervis", is taken too). Talk
the model took for the phrase then costs a beep and a moment of "Listening…": it is not answered, nothing is said
aloud, and nothing is done in the house. The settings' *Last* line says so when that happened. "Easily" skips the
check, as does the microphone button, and "Hey Jarvis, stop" while something rings.
