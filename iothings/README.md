# ioThings for iPhone and iPad

**ioThings**, the iPhone and iPad app for [ioThings](https://github.com/avandeputte/iosuite/tree/main/iothings),
what the household owns in ioSuite: where it is, whose it is, its warranty, and what it needs every so often.

- **Things**: everything, with its photo, where it is, its labels and whose it is. Search by words, and narrow to a
  place, a label, a person, the warranties that end soon, or what is archived (sold or gone); sort by name, newest,
  price or when the warranty ends.
- **A thing**: its photos, where it is and whose, the maker, model and serial number (with Copy),
  when and where it was bought and for how much, the warranty and when it ends, notes, its own fields. Files by kind
  (photo, manual, receipt, warranty, other): tap to open, put one first, remove one.
- **Add one** (the + button): the name, a photo from the camera or the library, the place (or a new one), whose it
  is, labels (or new ones), the purchase and the warranty. **Edit** changes all of it, and archives it when it is sold
  or gone.
- **Upkeep**: what a thing needs every so often (the filter every 3 months, a service every year). **Done** puts it
  in the maintenance log with the cost and who did it, and the next one is counted from that day. The Upkeep tab
  shows what is late, due within a month, and later (its badge counts what is due).
- **Maintenance log**: a repair, a service, a part: what was done, when, by whom, and what it cost.
- **Places**: the house as a tree (House › Kitchen › Pantry), with how many things each holds, and the warranties
  that end soon. Add a place anywhere in the tree.

**Who sees what** is the server's business, as on the web: every call is answered as the person signed in.

**Kept on the device**: the server's address, the name, and the app password (in the keychain). Every screen asks
the server; pictures are kept in memory only, and a file that is opened is a temporary file removed at the next start.

Not in the app: labels and places beyond adding them (renaming, moving, removing), importing, exporting, printing
labels.

## How it talks to the server

`Authorization: Bearer <app password>` on every call, below ioThings' address at the server's address for apps
(`https://start-api.example.com/things/api/…`). That address serves only the calls named in the server's
`iothings/app.json` (`devices`): a call added to `Shared/API.swift` has to be added there too.

Signing in is the one sign-in of the ioSuite apps (`shared/DeviceSignIn`, see `shared/README.md`). The app password
it gets is listed and removed like every other one (Settings › Account on the web). Signing out gives it back.

## Build

Needs a Mac with Xcode 16 or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

    brew install xcodegen
    xcodegen                   # makes ioThings.xcodeproj from project.yml
    open ioThings.xcodeproj    # pick your iPhone, Run

`project.yml` names the team (`DEVELOPMENT_TEAM`) and the id, `net.iothing.iothings`. Signing is automatic.

## TestFlight

1. The app exists in App Store Connect (bundle id `net.iothing.iothings`, name "ioThings by ioSuite").
2. `tools/testflight.sh` archives, signs and uploads it, with the Apple account signed in to Xcode (or an App Store
   Connect API key: `ASC_KEY_ID=… ASC_ISSUER_ID=… tools/testflight.sh`). The build number is the time of the build.
3. In TestFlight, add yourself as an internal tester and install it from Apple's TestFlight app.

## Layout

    project.yml        the project, for XcodeGen
    Shared/            the API, the account (keychain), the models
    iOS/               the app: sign-in, things, a thing, places, upkeep, the editors, photos
    tools/             testflight.sh, its export options, icon.svg (the app icon as drawn; the PNG in Assets is this at 1024 px)
