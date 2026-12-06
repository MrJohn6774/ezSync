# Implementation checklist

Tracks [SPEC.md](../SPEC.md) §17 (roadmap) and §20 (acceptance). `[x]` = implemented and covered by
automated tests or a recorded hardware result. `[~]` = implemented, but not yet verified on
hardware. `[ ]` = not done.

## Phase 0 — Protocol verification
- [x] Review existing open-source implementations (nekromant/ezshare, ezfetch, Nelson's notes)
- [x] Mock HTTP server (`FakeCardServer`, MockWebServer)
- [x] Confirm hardware endpoints: `/dir`, `/download`, `/photo`, `/thumbnail`, `/client?command=version`
- [x] Capture real responses ([fixtures](../app/src/test/resources/fixtures/ezshare/hardware-lz1801-2016-03-19/))
- [x] Document firmware capabilities ([protocol.md](protocol.md))
- [x] Raw HTTP JPEG download verified (Content-Length exact, Range supported)

## Phase 1 — MVP
- [x] App scaffold (Kotlin, Compose, Material 3, Room, DataStore, OkHttp, Coil)
- [x] Connection through any Wi-Fi already up, including a secondary (dual Wi-Fi) link, plus opt-in `WifiNetworkSpecifier` request
- [x] Network-bound HTTP with host allowlist, no redirects, no proxy
- [x] Card detection with structural validation
- [x] Directory browsing
- [x] Manual JPEG download → MediaStore (verified on hardware: byte-identical)
- [x] Local import history
- [x] Diagnostics screen and sanitised report

## Phase 2 — Automatic synchronization
- [~] Continuous file discovery (incremental scan, full rescan every 12 cycles)
- [~] JPEG-only synchronization (NEF ignored; unit tested)
- [x] Initial policy: import all / only new (baseline snapshot) / browse only
- [x] Persistent download queue (Room)
- [x] Duplicate prevention (identity + import table)
- [x] Integrity verification (hash, Content-Length, listing size, HTML detection, SOI/EOI)
- [~] Connection recovery (backoff 2/5/10/20/30 s)
- [x] Foreground service (`connectedDevice`) with wake and Wi-Fi locks only while running

## Phase 3 — Photographer workflow (partly done in the expanded MVP)
- [x] Live screen (latest import, EXIF strip, histogram, auto-show, keep awake, import sound)
- [x] Remote thumbnails where supported
- [x] Local gallery (by date / by camera, zoomable viewer, share)
- [x] EXIF display and histogram
- [x] Multiple card profiles (editor in Settings)
- [ ] Improved connection assistance (beyond the current Wi-Fi settings shortcut)
- [ ] User-chosen destination folder (Storage Access Framework). Only MediaStore paths for now.

## Phase 4 — Distribution
- [ ] CI builds and tests
- [ ] Signed release APK
- [ ] F-Droid metadata and build recipe
- [ ] Reproducible-build assessment
- [x] Documentation (README, architecture, protocol, hardware testing)
- [ ] Third-party license notices screen
- [ ] Public source repository

## Known gaps
- [ ] HTTP Range resume of interrupted downloads. The card supports it, but downloads restart from 0.
- [ ] Physical hardware scenarios 1–14 ([hardware-testing.md](hardware-testing.md))
- [ ] Default profile ships with the author's card SSID and password in source (`DefaultCard`).
      This is fine for personal builds, but must be removed before a public release.

## Acceptance criteria (§20)
| Criterion | Status |
|---|---|
| Connects without the official app | Verified on hardware |
| JPEGs discovered and downloaded | Verified on hardware (manual import) |
| Auto-sync imports JPEG and ignores NEF | Unit tested; not yet on hardware |
| New JPEG queued within two polling cycles once stable | Unit tested (stability tracker); not yet on hardware |
| No repeated downloads | Unit tested |
| Incomplete photos never in gallery | By design (`IS_PENDING` until verified); unit tested verifier |
| Original bytes and EXIF preserved | Verified on hardware (SHA-256 match) |
| Interrupted transfers recover without DB corruption | Unit tested (drop mid-transfer); startup recovery implemented |
| Photos visible in the Android gallery | MediaStore row published; checked via content query |
| Works without internet | Yes. The card network has no internet. |
| No third-party requests | Enforced by host allowlist interceptor; unit tested |
| No remote files modified or deleted | No such endpoints used |
| Builds installable APK | Yes |
| Automated tests pass | Yes (`./gradlew testDebugUnitTest`) |
| Limitations documented | protocol.md, hardware-testing.md |
