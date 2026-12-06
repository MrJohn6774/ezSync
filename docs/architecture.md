# Architecture

ezSync is a single-module Android app (`:app`) written in Kotlin with Jetpack Compose. It has no
dependency-injection framework: `AppContainer` builds the long-lived objects once, in
`EzSyncApp.onCreate`, and screens reach them through `(application as EzSyncApp).container`.

```
ui/ (Compose screens + ViewModels)
 │
 ├── service/SyncService ── foreground service that keeps a sync session alive
 │
 core/
 ├── network/   CardNetworkManager · CardConnectionManager · CardHttpClientFactory
 ├── protocol/  CardClient + ez Share adapters (directory, photo gallery) + mock
 ├── sync/      SyncEngine · SyncPlanner · StabilityTracker · TransferProcessor · CardDownloader
 ├── storage/   MediaStorePublisher · FileNames · ExifSummary
 ├── database/  Room: profiles, remote files, imports, tasks, sessions, baseline
 ├── settings/  DataStore settings · Keystore-encrypted credentials
 └── diagnostics/ in-memory log ring + shareable report
```

## Networking (spec §6)

The card is a Wi-Fi access point with no internet. Android prefers networks with internet, so
**every card request is bound to the card's `Network` object**, not the default route:

* `CardNetworkManager` tracks all Wi-Fi networks with a `NetworkCallback` (SSID needs
  `FLAG_INCLUDE_LOCATION_INFO` on API 31+). It finds the card network by SSID, or failing that by
  a network whose link routes to the card's IP. Networks come from both the callback and
  `getAllNetworks()`, because the callback reports networks one at a time and a secondary
  Wi-Fi link (ASUS `VICE_WIFI` on `wlan1`) has no `WifiInfo` and therefore no SSID. Each candidate
  gets a TCP check to the card before it is used.
* The default "Connected Wi-Fi" method only uses networks that are already up. It never changes
  the phone's Wi-Fi. "Request connection" asks the system for the network with a
  `WifiNetworkSpecifier`. On phones without local-only STA+STA, that drops every Wi-Fi link,
  including a secondary one, so it is opt-in only.
* `CardHttpClientFactory` builds an OkHttp client for that network: the `Network`'s socket factory
  and DNS, no proxy, **no redirects**, at most 2 concurrent requests, and an interceptor that
  rejects any host other than the card's address before a socket is opened. The app has no other
  HTTP client and makes no requests to third-party servers.
* `CardConnectionManager` is a `StateFlow` state machine:
  `Disconnected → SearchingForNetwork → Connecting → Detecting → Connected / Synchronizing`,
  plus `Reconnecting` and `Error(kind)`. Backoff is 2, 5, 10, 20, 30 s (then 30 s). The first
  connection gives up after 3 failed attempts and reports an error. Once connected, it retries
  indefinitely until the user disconnects.

All card I/O runs on `Dispatchers.IO`. The clients are main-safe, so ViewModels can call them directly.

## Protocol adapters (spec §5)

`CardClient` is the boundary between ez Share specifics and everything else. `ProtocolDetector`
checks that the server answers, then tries `EzShareDirectoryClient` (`/dir?dir=A:`), then
`EzSharePhotoClient` (`/photo?`). An adapter is only selected if its parser recognises the page
structurally. An HTTP 200 alone is never enough. Findings from real hardware are in
[protocol.md](protocol.md).

## Sync engine (spec §7)

`SyncEngine` runs one session per connected profile on a coroutine scope owned by the app:

1. **Scan.** It lists the camera folders and their files. Normally only the newest folder plus any
   new folders are listed. A full rescan runs every 12 cycles, on the first cycle, and when a new
   folder appears.
2. **Plan.** For each entry `SyncPlanner` decides whether to queue it:
   * Kind filter from the sync mode (JPEG only by default; NEF files are never touched).
   * Stability: `StabilityTracker` needs the same size and time on 2 consecutive scans and the
     settle delay since first sighting.
   * Initial policy: in "Only new photos" mode, files in the `baseline_entry` snapshot taken on
     first connection are skipped.
   * Duplicates: the remote identity is
     `profileId | upper-cased path | listed size | listed time`. A file that was already imported,
     or a task that is already queued, is skipped. After a card format, a reused filename gets a
     new identity because its time and size differ.
3. **Transfer.** `TransferProcessor` takes runnable tasks in capture order, one at a time
   (the card manages about 1.1 MB/s).

### Download integrity (spec §7.4)

`CardDownloader` streams the body straight into a MediaStore item inserted with
`IS_PENDING=1`, hashing as it goes (SHA-256). Before publishing, it checks all of these:

* the byte count matches `Content-Length`
* the byte count matches the listing size (the listing is rounded to KB, so 1 KB tolerance)
* the body is not an HTML page (the firmware's 404 page)
* JPEGs start with SOI (`FFD8`) and contain EOI (`FFD9`) in the tail, allowing trailing padding

Only then is `IS_PENDING` cleared. A failed check deletes the pending item, so incomplete files
never appear in the gallery. Original bytes and EXIF are untouched.

### Interrupted downloads (spec §7.5)

* **Connection drop:** the task becomes `INTERRUPTED` and is retried after
  `3 s × attempt`, up to the profile's retry limit.
* **Process death:** at start-up, `recoverInterrupted()` deletes any pending MediaStore item
  left by a `DOWNLOADING` or `VERIFYING` task and marks the task `INTERRUPTED`.
* Downloads restart from byte 0. The card supports `Range` (see protocol.md), but resuming
  into a pending MediaStore item is not implemented yet.

## Storage (spec §8)

`MediaStorePublisher` writes to `Pictures/ezSync/<profile>/<capture date>/` by default. Other
layouts are configurable. `FileNames` keeps the camera's original name, rejects unsafe names
(path separators, `..`, control characters), and never overwrites: on a name clash MediaStore
picks `name (1).JPG`. The capture
date comes from EXIF `DateTimeOriginal` and falls back to the listing time.

## Background work (spec §10)

`SyncService` is a foreground service of type `connectedDevice`. It runs only while auto-sync is
on and stops itself when the session ends. While running, it holds a partial wake lock and a
`WIFI_MODE_FULL_HIGH_PERF` Wi-Fi lock, and releases both when it stops. The notification shows
progress and has a Stop action.

## Data

Room database `ezsync.db`. The tables follow spec §8, plus `baseline_entry` for the "Only new
photos" snapshot. Settings live in DataStore. The card Wi-Fi password is encrypted with an
AES-GCM key held in the Android Keystore. It is stored in `credentials.xml`, which is excluded from
cloud backup and device transfer.

## Tests

The JVM unit tests (`./gradlew testDebugUnitTest`) cover the parsers against **real hardware
captures** (`fixtures/ezshare/hardware-*`) and clearly labelled synthetic fixtures. They also cover
path encoding, file naming, identity, stability, planning, backoff, and download verification. A
MockWebServer "fake card" covers detection, listing, Range, 404/redirect/foreign-host handling and
mid-transfer drops.
