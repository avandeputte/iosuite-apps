# ioHealth for iPhone and iPad

**ioHealth** (*ioHealth by ioSuite* on the App Store and in TestFlight): the app of your own
[ioHealth server](https://github.com/avandeputte/iosuite/tree/main/iohealth). It copies your Apple Health data, all of it or
just the types you pick, to the server, which keeps it in MariaDB, and it shows what the server made of it: the same
figures as the fitness web app. Nothing goes through a cloud service: the app talks straight to your server, over HTTPS
behind your reverse proxy or plain HTTP on your own network.

<a href="https://apps.apple.com/app/id6832069715"><img src="../images/app-store-badge.svg" alt="Download ioHealth on the App Store" height="40"></a>

**Sync** is on top of every screen: when the data was last sent, and **Sync now**.

- **Everything or a choice**: every HealthKit type the app can read, grouped and searchable under **Sync › Data types**,
  marked when the phone has no data for them.
- **Incremental**: later syncs send only what is new or changed (HealthKit anchors, advanced only for batches the
  server has acknowledged); **Send everything again** for a new or emptied database.
- **Automatic**: syncs when the app opens, when iOS reports new Health data (background delivery, about hourly while
  the phone is unlocked) and in background-refresh slots.
- **One device sends**: only an iPhone sends Health data, and each iPhone has a switch, **Sync › Sync from this iPhone**.
  With the app on several phones, leave it on for one and turn it off on the others: a device where it is off sends
  nothing, by itself or by hand. There, and on an iPad, the bar says which device synced last, and its button reads
  the figures again.

**The pages** read the server, so every device shows the same, whichever one sent the data:

- **Dashboard**: today's Move, Exercise and Stand rings and the week's, last night's sleep, 14 days of blood glucose
  (when there is glucose data), a card per metric (today or the latest value, the 7-day average against the 4 weeks
  before, 60 days as a sparkline, the goal), the recent workouts and 12 weeks of training time by activity, and the
  **Heads-up** list: glucose time in range and lows, what is outside your usual, no sync for a day, goal streaks,
  misses and trends.
- **Day**: one day's totals and rings, a timeline of glucose (with carbohydrates), heart rate, steps and energy with
  sleep and workouts shaded, the night that ended that morning, the workouts. Touch a chart to read a value; the charts
  move together.
- **Metrics**: any metric over any period (today to all time, or your own dates), per sample, hour, day, week, month or
  year; several at once, stacked or overlaid; the min/max band; the previous period or a year earlier as a dashed line;
  goal lines; a summary of what is in view. Pinch, or the buttons, zoom and move; the detail is read again to fit.
- **Workouts**: by activity and period: totals, a calendar (tap a day), time per week or month, training load
  (fitness, fatigue, form), the list.
- **A workout**: the route on a map coloured by pace, heart rate or elevation; heart rate, pace or speed, elevation and
  power over time (the cursor moves a marker along the route); splits per km or mile; heart rate zones; best efforts;
  laps, segments and every statistic; the glucose curve around it.

- **Correlations**: whether two metrics go together, the same day or the day after: the correlation, a dot per day,
  and what else goes with the second one.
- **Map**: every workout's route in the colour of its activity, of a period or of one activity; touch a route for its
  workout.
- **Records**: the fastest running efforts, the best days, the best health readings, ring streaks and the bests of
  each activity.
- **Sleep**: the averages, the stages of each night, bedtime and wake time, and a night's stages over time.
- **Glucose**: the averages, GMI and time in range; the readings with other metrics below them and the workouts
  shaded; the daily pattern; time in range per day; how glucose moves around workouts and meals.
- **Medicines**: the doses of a day to tick taken or skipped, the medicines with their times and days, the allergies,
  and the last 30 days. **Reminders** are this device's own notifications, at each time a medicine is due, with a
  **Taken** button: on every iPhone and iPad signed in, whether it syncs or not (Settings › Medicine reminders turns
  them off on a device).
- **Emergency card**: the wallet-size card with your allergies, conditions, medicines, doctors, people to call and
  insurance, to print or share as a PDF; what it says about you is edited here, the doctors and people come from
  ioContact and the insurance from ioDocs.
- **Settings**: what the account keeps, the same as on the web (units, the sections and metrics shown, the glucose
  unit and range, the maximum heart rate, goals and alerts), and this device's sign-in and medicine reminders.

On an iPhone the pages are a bottom bar with the rest under More; on an iPad a sidebar beside the page.

CSV and PDF export, and the settings of the server and of the suite (People, Apps, Servers, Keys), stay on the web.

**The suite's accounts**: the one sign-in of the ioSuite apps (`shared/DeviceSignIn`, see `shared/README.md`): the
server's address for apps, the name and password (and the two-step code when asked) get this device an app password
of its own (`POST /health/api/auth/device`), and only that is kept (in the Keychain) and sent, as
`Authorization: Bearer`; it is listed, and can be removed, in Settings › Account on the web. Each person in the
household uploads into, and sees, their own account.

## Build and run

You need a Mac with Xcode 15 or later, an iPhone or iPad on iOS 17 or later, and an Apple developer team (a free Apple ID
works, but the app then has to be re-installed every 7 days).

```sh
brew install xcodegen        # once
git clone https://github.com/avandeputte/iosuite-apps && cd iosuite-apps/iohealth
xcodegen generate
open ioHealth.xcodeproj
```

In Xcode select the **ioHealth** target › *Signing & Capabilities* › pick your Team (HealthKit and background
delivery are already enabled through the entitlements in `project.yml`), plug in your iPhone, choose it as the run
destination, and run.

### First run

1. Open **ioHealth** and sign in: the server's address for apps (e.g. `https://start-api.example.com`; the app adds
   `/health`), your **name and password**, and the code when two-step sign-in is on. Plain http to an address outside
   your network is flagged in Settings: the password would travel unencrypted. **Settings › Test connection** asks
   `GET /v1/health` with the app password.
2. On the iPhone that is to send the data, tap **Sync now**: the first time it asks for your Health data; on Apple's
   permission screen turn everything on. (What you actually sync is chosen separately, without asking again.)
3. Optionally open **Sync › Data types** and switch off what you don't want.
4. A decade of Apple Watch data (a few million samples) takes a few minutes; keep the app open for the first sync.

The account must be a **member** or more in ioHealth to upload; a viewer can look.

## TestFlight

1. In App Store Connect, create the app once (bundle id `net.iothing.ioHealthSync`, name "ioHealth by ioSuite").
2. `tools/testflight.sh` builds, signs and uploads it, with the Apple account signed in to Xcode (or an App Store
   Connect API key: `ASC_KEY_ID=… ASC_ISSUER_ID=… tools/testflight.sh`). The build number is the build's date and time.
3. In TestFlight, add yourself as an internal tester and install it from Apple's TestFlight app.

## Syncing

The app opens a session (`POST /v1/sessions`), sends gzip NDJSON batches (`POST /v1/sessions/{id}/items`, one line
per item as in `Shared/SyncProtocol.swift`) and closes it (`POST /v1/sessions/{id}/finish`). Each batch carries a
sequence number and every write is an upsert keyed on HealthKit's UUIDs, so a batch resent after a lost reply is
never applied twice. The server's README describes the API and the tables.

Not sent: ECGs (most of the data by volume), vision prescriptions (HealthKit reads them one at a time, with a prompt)
and clinical (FHIR) records (a separate entitlement Apple grants per app).

## Layout

| path | what |
|---|---|
| `iOS/App/` | the app's frame: the Sync bar on top, the tab bar (iPhone) or sidebar (iPad), sign-in, Settings |
| `iOS/Sync/` | sending Health data: Health reading, type selection, the sync engine and client, background sync, the Sync page |
| `iOS/Data/` | the server's API (`HealthAPI`: the calls the server's `iohealth/app.json` lists under `devices`; a call added here has to be added there), its replies, what is around every page (`HealthModel`), the glucose maths, and the medicine reminders (`MedicineReminders`) |
| `iOS/Screens/` | a file per page: Dashboard, Day, Metrics, Workouts and one workout, Correlations, the map of routes, Records, Sleep, Glucose, Medicines, the Emergency card |
| `iOS/UI/` | how numbers, units and names are written (as the web app writes them), cards, rings, charts |
| `Shared/` | the upload line format (`SyncProtocol.swift`), the same as the server's |
| `tools/` | `testflight.sh` (build, sign and upload to TestFlight) and its export options; `icon.svg`, the app icon as drawn (the PNG in Assets is this at 1024 px) |
| `project.yml` | [XcodeGen](https://github.com/yonaskolb/XcodeGen) spec for the Xcode project |

The bundle ID is `net.iothing.ioHealthSync`, in the suite's `net.iothing.` space like `net.iothing.ionotes` and `net.iothing.iopix` (it keeps the app's first name, ioHealthSync; on the App Store the app is *ioHealth by ioSuite*, as the name ioHealth alone was taken).

## License

GPL-3.0-or-later (the GNU General Public License, version 3 or later), see [LICENSE](../LICENSE).
