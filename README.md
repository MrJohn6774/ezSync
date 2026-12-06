# ezSync

A free and open-source Android app that pulls photos off an **ez Share Wi-Fi SD card** while you
shoot. It was built for a Nikon D810 shooting RAW + JPEG: ezSync copies the JPEGs to the phone
automatically and leaves the NEF files alone on the card.

* No account and no cloud. ezSync only talks to the card. Requests to any other host are blocked.
* Read-only: it never deletes, renames or writes anything on the card.
* Photos land in the normal Android gallery at `Pictures/ezSync/<profile>/<capture date>/`.
  They appear only after the bytes have been verified, so a half-written file never shows up.

Status: **0.1.0, early.** Connecting, browsing, manual import and the sync service work on real
hardware. Automatic sync while shooting is implemented and unit tested, but hasn't been through the
full hardware test list yet ([docs/hardware-testing.md](docs/hardware-testing.md)).

## Features

| Screen | What it does |
|---|---|
| **Camera** | Connect, browse the card's folders (grid or list, JPEG thumbnails), filter by type or "not imported", start or stop auto-sync. Tap a photo to open it in the Gallery if it's on the phone, or to preview it from the card with an Import button. Long-press to multi-select and import. |
| **Live** | Shows each new photo full screen as it arrives, with shutter, aperture, ISO, focal length, exposure compensation and a histogram. Has keep-awake and sound options. |
| **Gallery** | Imported photos by date or by camera, zoomable viewer, EXIF, share. |
| **Transfers** | Queue, progress, retries, history. |
| **Settings** | Card profiles (SSID, password, address, sync mode, first-connection policy, folder layout), polling, theme, diagnostics. |

Sync modes: Manual, JPEG only (default), RAW only, RAW + JPEG, All media.
On first connection to a card that already has photos, you choose: import everything, only new
photos, or browse only.

## Requirements

* Android 10 (API 29) or newer
* An ez Share card with the `/dir` directory listing or the `/photo` gallery interface. Tested with
  firmware `LZ1801EDPG:1.0.0:2016-03-19` (see [docs/protocol.md](docs/protocol.md)).

## Using it

1. Put the card in the camera and turn the camera on.
2. In ezSync → Settings, add or edit a profile with the card's SSID and password (factory default
   address `192.168.4.1`).
3. Join the card's Wi-Fi in Android settings. On phones with dual Wi-Fi (e.g. ASUS), the secondary
   Wi-Fi works, so the main one can stay on your home network.
4. Camera tab → **Connect**. ezSync finds the network that reaches the card and binds its traffic
   to it, so other Wi-Fi and mobile data keep working. It never changes your Wi-Fi unless you set
   the profile's connection method to "Request connection".
5. Tap **Start auto-sync** and shoot. A foreground notification shows progress and has a Stop button.

Tip: set the camera's clock to the phone's time. The card reports camera-local times with no time
zone, and Android uses the file times to guess "date taken".

## Building

Requires JDK 17 or newer (built with JDK 25) and the Android SDK (platform 37.2 is downloaded automatically by AGP).

```sh
./gradlew testDebugUnitTest     # unit + MockWebServer integration tests
./gradlew assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug
```

The debug build installs alongside a release build (`.debug` application ID suffix).

## Documentation

* [SPEC.md](SPEC.md): requirements and technical specification
* [docs/architecture.md](docs/architecture.md): how the app is put together
* [docs/protocol.md](docs/protocol.md): ez Share endpoints as observed on hardware
* [docs/hardware-testing.md](docs/hardware-testing.md): what has been tested on a real camera
* [docs/CHECKLIST.md](docs/CHECKLIST.md): implementation status against the spec

## Acknowledgements

Protocol knowledge from [nekromant/ezshare](https://github.com/nekromant/ezshare),
[dwbrott/ezfetch](https://github.com/dwbrott/ezfetch) and
[Nelson Minar's ez Share notes](https://nelsonslog.wordpress.com/2021/07/20/ez-share-hacking-notes-wifi-sd-cards/).
ezSync is not affiliated with ez Share or Nikon.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).
