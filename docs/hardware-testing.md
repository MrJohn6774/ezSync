# Hardware testing

Only results that were actually observed are marked as passed. Everything else is
**Not yet performed**.

## Setup

| | |
|---|---|
| Camera | Nikon D810, ez Share card in the SD slot (CF slot empty) |
| Card firmware | `LZ1801EDPG:1.0.0:2016-03-19:72` (directory + photo-gallery interfaces) |
| Phone | ASUS ROG Phone 3, Android 12, stock firmware |
| App | debug build 0.1.0 (`io.github.mrjohn6774.ezsync.debug`) |
| Date | 2026-12-06 |

The phone's main Wi-Fi was joined to `NIKON_D810`. A first attempt used the phone's secondary
(dual-band) Wi-Fi. `adb shell` tools could not use that network, so protocol probing was done with
the main Wi-Fi on the card. The app binds to the card's `Network` object regardless.

## Results, 2026-12-06

| # | Scenario (spec §16) | Result |
|---|---|---|
| — | Connect without the official app (default method, saved profile) | **Passed.** Detected the directory adapter. |
| — | Browse `DCIM/102ND810`, JPEG thumbnails from `/thumbnail` | **Passed** |
| — | Manual import of `_CYH5716.JPG` (18.2 MB) into MediaStore | **Passed.** SHA-256 identical to a direct card download. Stored in `Pictures/ezSync/Nikon-D810/2026-12-06/`, `is_pending=0`, and visible in the in-app gallery. |
| — | Start/stop auto-sync: foreground service, notification, wake lock released on stop | **Passed** |
| — | Live screen shows the latest import with EXIF (shutter, aperture, ISO, focal length, EV) | **Passed** |
| — | Connect and import over the phone's **secondary** Wi-Fi (ASUS dual Wi-Fi, `wlan1`) while the primary stays on home Wi-Fi | **Passed** (after fix, see below). `_CYH5714.JPG` imported over `wlan1`; home Wi-Fi on `wlan0` stayed connected. |
| 1 | Single-shot JPEG capture | Not yet performed |
| 2 | RAW + JPEG capture | Not yet performed |
| 3 | JPEG-only automatic synchronization | **Passed.** Two RAW + JPEG shots: JPEGs auto-imported, NEFs left on the card. |
| 4 | RAW files remain untouched on the card | Not yet performed. ezSync has no delete or write endpoints. |
| 5 | Multiple photographs captured rapidly | Not yet performed |
| 6 | Camera entering standby | Not yet performed |
| 7 | Camera power cycling | Not yet performed |
| 8 | Wi-Fi disconnection during transfer | Not yet performed |
| 9 | Android screen turning off | Not yet performed |
| 10 | Application minimized during transfer | Not yet performed |
| 11 | Mobile data enabled concurrently | **Passed (connect and browse).** Main Wi-Fi on the card, dual Wi-Fi off, LTE as Android's default network, "Switch to mobile data automatically" and ASUS HyperFusion on. Connected via `wlan0`, listed folders and loaded JPEG thumbnails. No new JPEG was available to import (see observations). |
| 12 | Card formatting and filename reuse | Not yet performed |
| 13 | Large JPEG files | Partly. An 18.2 MB JPEG Fine imported manually. |
| 14 | Card with at least 1,000 photographs | Not yet performed |
| — | GrapheneOS | Not yet performed (no device) |

## Observations

* **Bug found and fixed.** Reading a listing from a ViewModel threw
  `NetworkOnMainThreadException` (fixed in `fix: run card HTTP reads on the IO dispatcher`).
* **Bug found and fixed: dual Wi-Fi.** With the card on the secondary Wi-Fi, Connect crashed.
  The app picked a network as soon as the *first* Wi-Fi network was reported (home Wi-Fi), before
  the secondary one arrived. With nothing reachable, it fell back to a `WifiNetworkSpecifier`
  request, which crashed (`CHANGE_NETWORK_STATE` was not declared). Even with the permission, that
  request drops **both** Wi-Fi links and joins the card on the primary radio, because this phone does
  not support Android's local-only STA+STA. Fixed by also enumerating `getAllNetworks()`. The
  secondary link shows up as a separate Wi-Fi `Network` (`VICE_WIFI`, `wlan1`) with no `WifiInfo`,
  so no SSID is available. It is matched by its route to the card address and a TCP check.
  The default connection method no longer falls back to the specifier request at all.
* **Camera clock vs MediaStore "date taken".** The D810 writes `DateTimeOriginal` with no
  time-zone offset. When an item is published, MediaProvider re-scans it and guesses the offset
  from the file's modification time, which replaces the `DATE_TAKEN` value ezSync set. During this
  test the camera clock read 05:37 while the phone read about 03:20 SGT, so `DATE_TAKEN` came out as
  03:22 local. The folder date (from EXIF) and the file bytes were correct. With the camera clock
  set to the phone's time, the guess is correct. Setting the camera's time zone and clock is
  recommended.
* **Mobile data test (2026-12-06, ~09:00).** On the first connect, the browser stayed at the card
  root and showed an empty folder. The card had answered the connection probe moments earlier,
  and a manual refresh listed it correctly. Three fresh connects afterwards all opened
  `DCIM/102ND810` normally. The camera-folder lookup used to swallow its error. It is now logged
  (`Browse` tag), so the cause will be visible if it happens again.
* **Bug found and fixed: auto-sync imported nothing after "Browse only".** The profile had
  "Browse only" as its first-connection choice, from the earlier manual-import test. Auto-sync
  started, showed "Watching for new photos", and listed the new `_CYH5719.JPG`, but the
  planner queued nothing for "Browse only" profiles. Starting auto-sync now switches such a profile
  (and Manual sync mode) to "Only new photos" / "JPEG only", takes a fresh baseline and says so.
  `_CYH5719.JPG` predated the new baseline and was imported manually over the card Wi-Fi with
  LTE as the default network.
* **Auto-sync passed on hardware:** `_CYH5720.JPG` and `_CYH5721.JPG`, shot in RAW + JPEG,
  were imported automatically over the card Wi-Fi with LTE as the default network. Their NEFs
  stayed on the card.
* **Bug found and fixed: blank Gallery after deleting the last photo.** Deleting the oldest photo
  in the viewer left the pager pointing past the end of the list. The viewer then returned
  without drawing anything, so the pager never re-measured and the screen stayed blank. The page
  is now clamped, and the viewer closes if no photos are left.
* **Photos deleted in the camera.** The card's listing reflects deletions made in the camera
  straight away (`_CYH5722` and `_CYH5726`, RAW + JPEG, were gone on the next listing). The Camera
  page did not re-list during auto-sync, so they stayed visible. It now uses each auto-sync scan's
  listing. `_CYH5722.JPG` and `_CYH5726.JPG` had been imported, so they now show with a phone
  badge ("on phone only") and open in the Gallery. Their NEFs, never imported, are gone.
* **Live mode.** Photos deleted in the camera (`_CYH5722`, `_CYH5724`, `_CYH5726`) show the
  phone badge on the filmstrip; photos still on the card show none. **Bug found and fixed:**
  "show new photos automatically" jumped before the new photo was in the list, so it often stayed
  on the previous one. Now "Always show the latest shot": with an older photo on screen and sync
  running, a new shot was brought to the front.
* **Bug found and fixed: Gallery crash after a delete.** Deleting the oldest of six photos in the
  viewer crashed the app (`IndexOutOfBoundsException`, index 5 of length 5, in the pager's key
  lookup). The page count and keys read different copies of the list for a frame. Both now read
  one live list, and lookups tolerate a stale page. Retested by deleting `_CYH5721.JPG`: the
  viewer moved to `_CYH5722.JPG`, swiping worked and the grid showed 5 photos.
* **Bug found and fixed: empty folder on connect (intermittent).** `activeCard` was derived from
  the connection state by a separate coroutine, so a screen reacting to "Connected" could read no
  card and skip loading. It reproduced right after reinstalling. The card is now set in the same
  step as the state. Three reinstall-and-connect runs afterwards all listed `DCIM/102ND810`.
* Without the location permission (Android 12), the app can't read the SSID, even for the main Wi-Fi.
  The card network is matched by its route to the card address and a TCP check instead.
* Android flags the card network as a captive portal, because `GET /` redirects to a welcome page.
  This does not affect ezSync.
* Throughput is about 1.1 MB/s, so a D810 JPEG Fine takes about 16 s.
* **Bug found and fixed: portrait thumbnails sideways.** `/thumbnail` returns the camera's
  embedded EXIF thumbnail, which carries no orientation tag. ezSync now reads the orientation
  from the start of the full JPEG with a Range request (on the D810 the tag is in the first
  1,460-byte TCP segment) and rotates the thumbnail. `_CYH5724.JPG` (orientation 8) shows upright.
* **Card latency on small ranged reads.** The card sends the 206 headers in about 10 ms but takes
  about 1 s to open the file before the first data byte. On a kept-alive connection, a ranged
  download that follows another ranged download is answered about 3 s late, whatever the size of
  the earlier file. Listings on the same connection are not affected. Bounded reads therefore send
  `Connection: close`. Thumbnails show straight away and turn upright when the orientation
  arrives, and orientations are kept in the app's cache folder, so each photo is read only once.
* **Bug found and fixed: no thumbnails after swapping in a freshly formatted card.** With a new
  32 GB microSD (same LZ1801 firmware), the Camera page showed no thumbnails for new shots while
  Live and Gallery were fine. Diagnostics listed no "Thumbnail endpoint present": at connect the
  card was empty, so `/photo` had no thumbnail links and thumbnails were turned off for the whole
  session. Support is now "unknown" until a listing contains photos, then `/photo` is checked
  again. To retest: format the card in the camera, connect, take a shot, open its folder.

## How to run the remaining scenarios

1. Settings → profile: sync mode **JPEG only**, initial policy **Only new photos**.
2. Camera tab → Connect → **Start auto-sync**.
3. Shoot. A new JPEG should be queued within two polling cycles (default poll 5 s, settle 2 s)
   once the camera has finished writing it. It should then appear in Transfers and Live.
4. Record pass/fail and anything unexpected in this file. Settings → Diagnostics → Share
   produces a report without the Wi-Fi password.
