# iosuite-apps

*The iPhone, iPad, Mac, Apple TV and Android apps of the ioThing suite.*

Each app is a folder of this repository and builds on its own. The servers they talk to are in
[iosuite](https://github.com/avandeputte/iosuite).

| Folder | App | For | Server |
|---|---|---|---|
| [`iopix/`](iopix/) | ioPix | iPhone, iPad, Mac, Apple TV, and the Mac menu bar uploader | [iopix](https://github.com/avandeputte/iosuite/tree/main/iopix) |
| [`ionote/`](ionote/) | ioNote | Mac, iPhone, iPad | [ioNote](https://github.com/avandeputte/iosuite/tree/main/ionote) |
| [`iohealth/`](iohealth/) | ioHealth | iPhone, iPad: Apple Health data to your own server, and what the server makes of it | [iohealth](https://github.com/avandeputte/iosuite/tree/main/iohealth) |
| [`iostart/`](iostart/) | ioStart | iPhone, iPad, Mac: the start page's day, news and bookmarks | [iostart](https://github.com/avandeputte/iosuite/tree/main/iostart) |
| [`iorecipe/`](iorecipe/) | ioRecipe | iPhone, iPad: the family's recipes, to cook from | [iorecipe](https://github.com/avandeputte/iosuite/tree/main/iorecipe) |
| [`iomoney/`](iomoney/) | ioMoney | iPhone, iPad: the household's accounts, spending and bills | [iomoney](https://github.com/avandeputte/iosuite/tree/main/iomoney) |
| [`iodocs/`](iodocs/) | ioDocs | iPhone, iPad: the family's passports, cards and papers, and when they need renewing | [iodocs](https://github.com/avandeputte/iosuite/tree/main/iodocs) |
| [`iothings/`](iothings/) | ioThings | iPhone, iPad: what the household owns, where it is, its warranty and upkeep | [iothings](https://github.com/avandeputte/iosuite/tree/main/iothings) |
| [`iowall/`](iowall/) | ioWall | Android tablets: the start page's wall, on a tablet that does nothing else | [iostart](https://github.com/avandeputte/iosuite/tree/main/iostart) |

On the App Store:

| App | Download |
|---|---|
| ioPix | <a href="https://apple.co/3XBqfTQ"><img src="images/app-store-badge.svg" alt="Download ioPix on the App Store" height="40"></a> |
| ioNote | <a href="https://apps.apple.com/app/ionote/id6828201341"><img src="images/app-store-badge.svg" alt="Download ioNote on the App Store" height="40"></a> |
| ioHealth | <a href="https://apps.apple.com/app/id6832069715"><img src="images/app-store-badge.svg" alt="Download ioHealth on the App Store" height="40"></a> |
| ioStart | <a href="https://apps.apple.com/app/iostart/id6834241241"><img src="images/app-store-badge.svg" alt="Download ioStart on the App Store" height="40"></a> |

## Build

Every Apple app has a `project.yml` for [XcodeGen](https://github.com/yonaskolb/XcodeGen); its README has the schemes.
ioWall is a Gradle project (its README says how it is built and installed).

```sh
git clone https://github.com/avandeputte/iosuite-apps && cd iosuite-apps/ionote
xcodegen generate
open *.xcodeproj
```

`tools/testflight.sh` in an app's folder archives and uploads a TestFlight build from a Mac. The workflows in
`.github/workflows/` (one per app) check that an app still builds when a pull request changes its folder; nothing is
signed or uploaded there.

## License

GPL-3.0-or-later; see [LICENSE](LICENSE).
