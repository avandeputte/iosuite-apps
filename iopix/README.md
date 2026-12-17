# ioPix for iPhone, iPad, Mac and Apple TV

Native apps for [ioPix](https://github.com/avandeputte/iosuite/tree/main/iopix), the photo library you run yourself.

<a href="https://apple.co/3XBqfTQ"><img src="../images/app-store-badge.svg" alt="Download ioPix on the App Store" height="40"></a>

- **ioPix for iPhone and iPad**: the library in a native app (see [iPhone and iPad](#iphone-and-ipad) below), plus
  - **Send to ioPix** in the share sheet (Photos, Files, any app that shares photos or videos),
  - a button to pick photos and videos from the camera roll and send them,
  - a choice of the folder they go to (Send to ioPix › Folder in ioPix), used by the share sheet too,
  - optionally, a list of the new photos and videos in the photo library each time the app is opened, where you pick
    which ones to send and which to ignore,
  - **Family and Mine**: every account has a library of its own beside the family's, with a switch at the top of
    Explore, More and the sidebar. Photos of one's own are given to the family's library (an editor or admin) or
    offered to it (everybody else; a parent answers on the Offers page), as a copy or as the photo itself.
- **ioPix Native for Mac**: the same app on a Mac, where it is named ioPix Native and sits beside the menu bar app
  below. It adds a menu bar icon of its own (what is being sent, new photos to look at) and Settings › Mac, with what
  the menu bar app's settings have.
- **ioPix for Mac**, the menu bar app: an icon in the menu bar that sends photos to ioPix and keeps working with its
  window closed. The window shows what is being sent and takes photos dropped on it; the library itself is browsed in
  ioPix Native or in a browser. It
  - watches the Photos library and lists every photo and video added to it from the moment watching is turned on;
    you pick which ones to send and which to ignore (Review… in the menu),
  - takes files and folders dropped on it (or chosen with the button),
  - lets you choose the folder in ioPix: by date taken in one of ioPix's layouts (2026/202610 by default), a
    pattern of your own such as `Phone/{yyyy}-{mm}`, or one fixed folder such as `Upload`; missing folders are
    created by ioPix,
  - keeps a queue on disk, so nothing is lost when the Mac sleeps, goes offline or restarts.
  - **Send to ioPix** in the Share menu (Finder, Photos, Preview, Safari) and Finder's right-click Services / Quick Actions,
  - **watched folders** and **memory cards / cameras** (a drive with a DCIM folder): new photos are listed to review or import,
  - **notifications** (new photos to review, uploads done, an optional daily On this day), a **Dock badge** and
    progress bar,
  - **desktop picture** and a **screen saver folder** (Pictures › iopix Screen Saver for macOS's photo screen saver)
    from On this day, favorites, random photos or a person, a desktop **widget** (Rediscover, favorites or an album, picked with Edit "ioPix"),
  - **Shortcuts** actions (Send to ioPix, Show On this day, Search ioPix, Review new photos) and ioPix's people,
    folders, places and albums in **Spotlight**,
  - **offline folders**: favorites, albums or people kept as originals in Pictures › iopix Offline.

- **ioPix for Apple TV**: a native viewer. Tabs: For You (On this day, Then and
  now, Events and trips, Rediscover), Folders, Albums, People, Places (a map, then places by country), Years,
  Search and Settings. Full-screen photos: ◀ ▶ move, ▲ ▼ or a click show the info panel, holding select adds to
  your favorites, ⏯ runs a slideshow (speed, shuffle, slow pan and zoom, videos: Settings). Ambient mode starts a
  slideshow by itself when the remote is left alone. "Who's watching" switches between family accounts without
  passwords once each has signed in. The Top Shelf shows On this day (or Rediscover) on the home screen; it needs
  the App Group, so a build signed with it (an Apple TV registered to the team). Nothing in the library is changed
  from the TV; favorites are the viewer's own. Same bundle id as the iPhone app.

Sending a photo only sends the file. ioPix does the rest on the server: it puts each file in the library's dated
folders, reads it into the library with a sidecar beside it, and skips anything that is already in that library
(same content), so sending a photo twice does no harm.

## Build and run

Needs Xcode 16 or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`).

```sh
xcodegen generate
open iopix.xcodeproj
```

The Xcode project is generated from `project.yml` and not kept in git.

### Signing (once)

1. In Xcode › Settings › Accounts, add your Apple ID.
2. Put your team ID in `project.yml` (`DEVELOPMENT_TEAM`) and run `xcodegen generate` again, or pick the team in
   each target's *Signing & Capabilities* tab.
3. The iPhone app and its share extension share an App Group, `group.net.iothing.iopix`, for the sign-in and the
   queue. Xcode registers it with automatic signing. If the bundle ids `net.iothing.iopix*` are taken on your
   account, change them and the group in `project.yml`, and the group in `Shared/Core/AppConfig.swift`.
4. Run the `iopix` scheme on your iPhone, iPad or Mac (on a Mac it builds ioPix Native), and `iopixUploader` (the
   menu bar app, iopix.app) on the Mac. The Mac apps run signed for this Mac only; turn on *Open at login* in their
   settings.

## iPhone and iPad

The iPhone and iPad app is native; no screen loads a web page. Explore, Photos (filters, search, saved searches,
selection with bulk actions), People and Faces, Places with a map, Folders, Albums, Tags, Events and trips, Trash,
Import, Detected content, the Edit log, Offers, Settings (Account, Display, Editing, Library and AI, as in the web
app), Tools for admins (Metadata consistency and quality, Duplicate and Damaged files, Date and Place suggestions,
Jersey numbers, Clothing matches, Wrongly rotated), and editing a photo (details, tags, location, faces, rotate,
crop, adjustments, edit log). Settings and Tools follow the web app (one Settings menu, app passwords under
Account); the ages and birthdays come from ioContact.

The Family / Mine switch chooses the library every page shows. In Mine anyone adds, edits, tags and deletes,
whatever their role; the family's library is changed by editors and admins. Give to the family (or Offer to the
family, for an account that may not add to it) is in the selection bar and the viewer's menu, and a link copied in
Mine opens in Mine again.

## How it signs in

Every app (iPhone, iPad, Mac, Apple TV, the uploader, widgets, share extensions, top shelf) uses the one sign-in
of the ioSuite apps (`shared/DeviceSignIn`, see `shared/README.md`): the server's address for apps (e.g.
`https://start-api.example.com`; the app adds `/pix`, or uses an ioPix address of its own as it is), the name and
password, and the two-step code when asked. `POST /pix/api/auth/device` gives the device an app password of its own,
kept in the Keychain and sent as `Authorization: Bearer` with every request, pictures and videos included. Sign Out
gives the password back; when it is removed in Settings › Account, the sign-in screen comes back with the address
and name filled in. Any account adds photos to its own library; adding to the family's takes the editor or admin
role.

The server's port for devices answers only everyday calls. The admin and maintenance screens (settings, tools,
database, users, folders, review queues, …) use the optional **Home address (for admin screens)** in Settings, e.g.
`http://192.168.1.10/pix`, with the same app password; without it, or away from home, they show "Available at
home only". See `Shared/Core/HomeServer.swift` for the list. Pictures, videos and originals (`/orig/`) come from the
address for apps.

The address for apps must not sit behind a Cloudflare Access login or service token: the apps send only their app
password.

An account with two-step sign-in on (Settings › Account in the web app) is asked for
the code from its code app after the password, on the iPhone, iPad and Apple TV sign-in alike; a recovery code works
too. Nothing is asked of an account that did not turn it on.

## TestFlight

Needs a paid Apple Developer Program membership (the free Personal Team cannot upload).

1. Put the paid team's id in `project.yml` (`DEVELOPMENT_TEAM`).
2. In App Store Connect, create the app (bundle id `net.iothing.iopix`).
3. `tools/testflight.sh` builds, signs and uploads the iPhone app, with the Apple account signed in to Xcode; add
   `tvos` for the Apple TV app. The build number is the build's date and time, so every upload counts as newer.
   With an App Store Connect API key instead (App Manager role, Users and Access › Integrations, the `.p8` file saved
   as `~/.appstoreconnect/private_keys/AuthKey_<key id>.p8`): `ASC_KEY_ID=… ASC_ISSUER_ID=… tools/testflight.sh`.
4. In TestFlight, add yourself (and family) as internal testers; they install from Apple's TestFlight app.

## Sharing the Mac app

`tools/release-mac.sh` (same key as TestFlight) signs the menu bar app with your Developer ID, has Apple notarize it
and writes `build/iopix-<version>.dmg`, which opens on any Mac without warnings. A build from Xcode with the free team
only runs on your own Mac.

## Good to know

- The original of each photo is sent, as it came from the camera: edits made in Apple Photos are not, and of a
  Live Photo only the still is sent.
- Photos stored only in iCloud are downloaded first.
- On iPhone, new photos are looked for while the app is open (iOS does not let an app watch the library in the
  background). The share sheet hands its photos to iOS, which goes on sending them after the sheet closes.
- Sending or ignoring a photo in the review list on one device takes it off the review list on your other
  devices too (iPhone, iPad and Mac signed in to the same iCloud, with iCloud Photos on). A photo just taken
  joins in once it has reached iCloud Photos.
- An ignored photo does not come back. Turning watching off and on again later lists what was added in between.
  *Also list the last 7 days* lists the recent photos again (ioPix skips the ones it already has).
- The apps only ever talk to the server address you gave them: a redirect to another site (a sign-in page in
  front of the server, for example) is not followed, and the app asks you to sign in instead.
- If an upload is cut short (iPhone put away, the Mac went to sleep) the photo stays in the queue and is sent
  the next time the app is open. A photo the server refuses is marked failed and kept in the list.
- A server on the home network may be plain `http://`; the apps try that when `https://` does not answer.
- Which library uploads go to is part of the folder choice (Folder in ioPix › Library): the family's for an
  account that may add to it, unless it chooses its own; everybody else's uploads go to their own library. The
  Import page fills the library on screen. The Mac's desktop picture, screen saver folder, widget, Spotlight and
  notifications, and the Apple TV app, only ever show the family's library.

## Layout

| Folder | What |
| --- | --- |
| `Shared/Core` | server and home addresses, the API client with the app password, the upload client, which library is on screen (all targets) |
| `Shared/App` | upload queue, Photos library watcher (both apps) |
| `iOS` | the iPhone and iPad app, which is ioPix Native on a Mac (`iOS/Native` the pages, `iOS/MacExtras` what it adds on a Mac) |
| `ShareExtension` | the share sheet extension |
| `NativeWidget` | the widget of ioPix Native, on the Mac desktop and in Notification Center |
| `Mac` | the menu bar app: its window, the menu and the extras |
| `MacBridge` | the menu bar icon of ioPix Native, a Mac-only plug-in inside that app |
| `MacShare`, `MacWidget`, `MacWidgetShared` | the menu bar app's Share menu entry and widget; what a widget shows, shared by the widget and the app |
| `TV` | the Apple TV app |
| `TopShelf` | the Apple TV home screen row |
| `tools` | the TestFlight and release scripts; `icon.svg` and `icon-mac.svg`, the app icon as drawn, and `art/`, the in-app mark, the Apple TV icon layers and the top shelf pictures (the PNGs in the asset catalogs are these files; the wordmark is Poppins Bold) |

## License

GPL-3.0-or-later (the GNU General Public License, version 3 or later), see [LICENSE](../LICENSE).
