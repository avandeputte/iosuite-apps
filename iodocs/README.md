# ioDocs for iPhone and iPad

**ioDocs**, the iPhone and iPad app for [ioDocs](https://github.com/avandeputte/iosuite/tree/main/iodocs), the
family's passports, ID cards, licences and papers in ioSuite, and when each one needs renewing.

- **Documents**: everyone's documents, the ones that run out soonest first. Search by words, and narrow to a kind,
  a person, or those valid, running out, expired or renewed. Each row shows whose it is and how long it has left.
- **Add one** (the + button): scan it with the camera (the document scanner), take a photo, choose photos, pick a
  file, or type it in. A scan or a photo is sent to the server, which reads it (the passport's machine-readable lines,
  the text of a card) and fills in what it can: the kind, the number, the country, the dates, whose it is.
- **A document**: its pictures, the number (hidden until **Show**, with **Copy**), the issuer, the dates and the
  reminder, whose it is, notes, its own fields. **Read from the scan** shows what the server read that differs from
  what is kept, with **Use** for each. Its files: tap to open, read one again, put one first, remove one.
- **Renew**: when the new one comes, a new document takes the old one's place, and the old one stays, marked as
  renewed.
- **To renew**: what runs out within its reminder, or has run out (the tab's badge counts them).
- **People**: the family, and each person's documents.
- **Edit** changes the kind, title, number, issuer, country, dates, the reminder (the usual one, a number of days,
  or none), whose it is, who sees it, notes and its own fields.

**Who sees what** is the server's business, as on the web: every call is answered as the person signed in.

**Kept on the device**: the server's address, the name, and the app password (in the keychain). Nothing of the
documents: every screen asks the server, pictures are kept in memory only, a file that is opened is a temporary file
removed at the next start, and the app switcher shows the app's icon. With Settings › Ask for Face ID or the passcode
(on by default) the app asks each time it is opened.

Not in the app: the kinds and the usual reminders (Settings on the web), sharing a document with a link, exporting.

## How it talks to the server

`Authorization: Bearer <app password>` on every call, below ioDocs' address at the server's address for apps
(`https://start-api.example.com/docs/api/…`). That address serves only the calls named in the server's
`iodocs/app.json` (`devices`): a call added to `Shared/API.swift` has to be added there too.

Signing in is the one sign-in of the ioSuite apps (`shared/DeviceSignIn`, see `shared/README.md`). The app password
it gets is listed and removed like every other one (Settings › Account on the web). Signing out gives it back.

## Build

Needs a Mac with Xcode 16 or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

    brew install xcodegen
    xcodegen                   # makes ioDocs.xcodeproj from project.yml
    open ioDocs.xcodeproj      # pick your iPhone, Run

`project.yml` names the team (`DEVELOPMENT_TEAM`) and the id, `net.iothing.iodocs`. Signing is automatic.

## TestFlight

1. The app exists in App Store Connect (bundle id `net.iothing.iodocs`, name "ioDocs by ioSuite").
2. `tools/testflight.sh` archives, signs and uploads it, with the Apple account signed in to Xcode (or an App Store
   Connect API key: `ASC_KEY_ID=… ASC_ISSUER_ID=… tools/testflight.sh`). The build number is the time of the build.
3. In TestFlight, add yourself as an internal tester and install it from Apple's TestFlight app.

## Layout

    project.yml        the project, for XcodeGen
    Shared/            the API, the account (keychain), the models
    iOS/               the app: sign-in and the lock, the documents, a document, the editor, scanning and photos
    tools/             testflight.sh, its export options, icon.svg (the app icon as drawn; the PNG in Assets is this at 1024 px)
