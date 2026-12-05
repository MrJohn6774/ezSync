# ezSync — Android Wi-Fi SD Card Client

**Product Requirements & Technical Specification**

Version: 1.0  
Project type: Native Android application  
License: GPL-3.0-or-later (proposed)  
Primary hardware: ez Share Wi-Fi SD card  
Reference camera: Nikon D810

## 1. Project objective

Build a free and open-source Android application for browsing, downloading and automatically synchronizing photographs from ez Share Wi-Fi SD cards.

The application must communicate directly with the card's embedded HTTP server without relying on the manufacturer's application, proprietary SDK, remote servers or cloud infrastructure.

The primary workflow is:

1. The photographer shoots RAW + JPEG on a DSLR.
2. Both files are written to the same Wi-Fi SD card. (Currently, seeking a SD-to-CF adapter so that RAW can go to the CF slot, but finding one in 2 days is unlikely)
3. The Android application detects newly captured photographs.
4. JPEG files are automatically downloaded to the phone.
5. RAW files remain untouched on the SD card.
6. Downloaded photographs become available in the Android system gallery.

The application should function as a lightweight wireless tethering solution for legacy digital cameras.

## 2. Product principles

- Fully functional without internet access.
- No account or registration.
- No advertising, analytics or telemetry.
- No Google Play Services dependency.
- Read-only interaction with the SD card.
- Preserve original image quality and EXIF metadata.
- Minimal battery consumption.
- Reliable recovery from intermittent camera connectivity.
- Suitable for eventual F-Droid distribution.
- Extensible support for other Wi-Fi SD card manufacturers.

## 3. Technology stack

Use stable dependency versions, centralized through a Gradle version catalog. Avoid unnecessary third-party dependencies and premature architectural complexity.

## 4. Functional requirements

### FR-01 — Card connection

Support two connection methods.

**Manual connection**

- User connects to the SD card through Android Wi-Fi settings.
- Application detects or verifies the selected Wi-Fi network.
- Application establishes an HTTP connection to the card.

**Assisted connection**

- User selects a saved card profile.
- Application requests connection through WifiNetworkSpecifier.
- Android presents its native connection approval dialog.
- Application verifies the card's HTTP interface.

Default connection parameters:

| Parameter | Default |
|---|---|
| SSID | NIKON_D810 |
| Wi-Fi password | 77743952 |
| Hostname | ezshare.card |
| IP address | 192.168.4.1 |
| Port | 80 |
| Protocol | HTTP |

All parameters must be configurable.

The application must not require the card to provide internet connectivity.

### FR-02 — Device profiles

Allow users to create, edit and remove multiple saved card profiles.

Each profile contains:

- Custom display name.
- Unique local profile identifier.
- SSID.
- Optional BSSID.
- Optional securely stored Wi-Fi credentials.
- Hostname or IP address.
- Preferred protocol adapter.
- Download preferences.
- Last successful connection.
- Import history.

Example profiles:

- Nikon D810
- Travel Camera
- Secondary SD Card

### FR-03 — Remote gallery

Display photographs stored on the connected SD card.

Required features:

- Grid and list views.
- Lazy loading.
- Thumbnail previews when supported by firmware.
- Full-screen image preview.
- Filename, file size and capture date.
- Sorting by name, size and date.
- Folder navigation.
- Multi-selection.
- Download selected photographs.
- Download all eligible photographs.
- Imported and pending status indicators.
- Pull-to-refresh.

Supported file filters:

- JPEG.
- RAW.
- Video.
- All supported files.
- Not yet imported.
- Previously imported.

RAW preview is optional. If unavailable, display a file placeholder rather than downloading the complete RAW file automatically.

### FR-04 — Automatic synchronization

Implement continuous synchronization while a camera session is active.

Default behavior:

- Scan the card every five seconds when idle.
- Discover newly created files.
- Identify eligible files using the configured file-type filter.
- Wait until a file appears stable before downloading.
- Download files sequentially.
- Verify download integrity.
- Publish completed files to the system gallery.
- Update the local import database.
- Repeat until the user stops synchronization.

Supported synchronization modes:

| Mode | Behavior |
|---|---|
| Manual | Download selected files only |
| JPEG only | Automatically import JPG and JPEG |
| RAW only | Automatically import supported RAW formats |
| RAW + JPEG | Import both formats |
| All media | Import supported images and videos |

JPEG-only synchronization must be the default.

Polling interval options:

- 3 seconds.
- 5 seconds.
- 10 seconds.
- 30 seconds.
- 60 seconds.

Do not overlap directory scans. Avoid polling while a download is active if doing so would overload the card.

### FR-05 — Initial synchronization policy

When connecting to a previously unknown card, offer three options:

1. Import all existing eligible photographs.
2. Import photographs captured after this session begins.
3. Browse existing photographs without automatic import.

Default to option 2.

For new-files-only mode, establish an initial remote file snapshot before activating automatic downloads. Do not rely solely on the camera's clock.

This prevents accidental downloading of thousands of historical photographs.

### FR-06 — Live capture mode

Provide a dedicated photographer-oriented interface for monitoring newly captured photographs.

Requirements:

- Automatically display the latest successfully imported JPEG.
- Full-screen image presentation.
- Pinch-to-zoom and pan.
- Double-tap zoom.
- Histogram display.
- Basic EXIF information.
- Swipe between recent captures.
- Optional screen-awake mode.
- Optional audible notification after successful import.
- Toggle automatic presentation of new photographs.

Display:

- Camera connection status.
- Last captured photograph.
- Download speed.
- Pending photograph count.
- Number of photographs imported during the session.

The photographer must be able to continue shooting without interacting with the application.

### FR-07 — Download manager

Implement a persistent download queue.

Each download has one of the following states:

- Discovered.
- Waiting for file stability.
- Queued.
- Downloading.
- Verifying.
- Completed.
- Interrupted.
- Failed.
- Cancelled.

Required controls:

- Pause queue.
- Resume queue.
- Cancel individual download.
- Retry failed download.
- Clear completed queue entries.
- Display bytes transferred.
- Display percentage when total size is known.
- Display transfer speed.
- Display estimated remaining time when calculable.

Default to one concurrent download.

Only increase concurrency after testing against physical hardware.

### FR-08 — Local storage

Save downloaded JPEG photographs using Android MediaStore.

Default destination:

`Pictures/ezSync/`

Optional organization:

- By camera profile.
- By capture date.
- By import date.
- By original camera directory.
- Flat directory.

Example:

`Pictures/ezSync/Nikon-D810/2026-12-03/DSC_0001.JPG`

Requirements:

- Preserve original image bytes.
- Preserve EXIF metadata.
- Preserve original filenames where possible.
- Never silently overwrite an existing photograph.
- Make completed images visible to system gallery applications.
- Use MediaStore Downloads or Storage Access Framework for formats not reliably supported by the Images collection.
- Support a user-selected destination through Storage Access Framework.

Do not request unrestricted filesystem access.

### FR-09 — Local gallery

Provide an independent gallery of photographs imported through the application.

Features:

- Browse photographs without connecting to the SD card.
- Group by camera or date.
- Full-screen preview.
- View EXIF information.
- Android native share sheet.
- Open photographs in external editing applications.
- Delete local copies with explicit confirmation.
- Re-download a missing local file when the card is connected.

Local deletion must never delete the corresponding remote file.

### FR-10 — EXIF metadata

Display the following metadata when available:

- Camera manufacturer and model.
- Lens model.
- Capture date and time.
- ISO.
- Aperture.
- Shutter speed.
- Focal length.
- Exposure compensation.
- Metering mode.
- Flash status.
- Image dimensions.
- Orientation.
- GPS coordinates.

Correctly apply EXIF orientation when rendering previews.

Do not rewrite or strip metadata from downloaded files.

## 5. SD card protocol implementation

### 5.1 Protocol adapter architecture

Do not couple the application directly to a single ez Share firmware implementation.

Define a generic CardClient interface with operations equivalent to:

- probe()
- getCapabilities()
- listDirectory(path)
- listMedia()
- getThumbnail(file)
- download(file)
- close()

All network operations must support cancellation.

Implement the following initial adapters:

- EzShareDirectoryClient
- EzSharePhotoClient
- MockCardClient

Future adapters may include Toshiba FlashAir and Transcend Wi-Fi SD.

### 5.2 Directory-based protocol

Some ez Share firmware versions expose filesystem listings through:

`GET /dir?dir=A:`

The response is an HTML directory listing rather than a structured JSON API.

The adapter must:

- Parse directory entries and hyperlinks.
- Distinguish directories from files.
- Extract filenames, sizes and timestamps when available.
- Recursively traverse the DCIM directory.
- Follow card-provided download URLs.
- Preserve the actual download URL separately from the display filename.
- Handle spaces, percent encoding and DOS-style paths.
- Handle incomplete or malformed HTML.
- Ignore parent-directory links.

Do not assume that visible filenames and URL filenames are identical.

### 5.3 Photo-based protocol

Other firmware versions expose a photo-gallery-oriented interface.

Known examples include:

`GET /photo?`

`GET /photo?vtype=0&fdir=100CANON&ftype=0&devw=320&devh=356&folderFlag=0`

An observed download URL format is:

`GET /download?fname=IMAGE.JPG&fdir=EOSMISC&ftype=0&time=1391742389`

These are reference examples, not a universal firmware specification.

The implementation must discover folders, pagination links, thumbnail URLs and download parameters from actual card responses.

Do not hardcode Canon-specific folder names. Nikon DCIM directory names must be supported dynamically.

### 5.4 Protocol detection

Upon establishing a connection:

1. Probe the configured HTTP address.
2. Attempt the directory-based protocol.
3. Validate the response as an actual directory listing.
4. If unsupported, probe the photo-based protocol.
5. Select the appropriate adapter.
6. Record detected capabilities.
7. Display a descriptive unsupported-firmware error if neither adapter works.

An HTTP 200 response alone is insufficient to establish successful protocol detection.

### 5.5 Capabilities

Each adapter should expose capability flags:

- Directory browsing.
- Thumbnail retrieval.
- RAW discovery.
- RAW download.
- Video download.
- Exact file size availability.
- Remote timestamps.
- HTTP Range support.
- Pagination.

The UI must adapt to the detected capabilities.

Unsupported features must not be presented as functional.

### 5.6 Hardware compatibility

Do not assume every ez Share card exposes RAW files through its web interface.

If the firmware exposes JPEG files but not NEF files, JPEG synchronization must continue to work normally.

Never attempt filesystem modification, firmware exploitation or configuration changes as a workaround.

## 6. Android network handling

### 6.1 Network routing

This is a critical implementation requirement.

Android may prefer mobile data or another validated network when connected to an SD card that does not provide internet access.

The application must:

- Obtain the Android Network object corresponding to the SD card.
- Route card HTTP traffic through that specific Network.
- Use its socket factory for OkHttp.
- Resolve card hostnames through the selected Network where necessary.
- Disable unintended fallback to unrelated networks.
- Recreate network-bound HTTP clients when the network changes.
- Release network requests when the camera session ends.

Avoid binding the entire application process to the card network.

Where hardware and Android support concurrent connectivity, other applications should retain mobile data or normal internet access.

### 6.2 Connection state machine

Implement explicit connection states:

- Disconnected.
- Awaiting user approval.
- Connecting.
- Probing card.
- Connected.
- Synchronizing.
- Connection lost.
- Reconnecting.
- Permission required.
- Unsupported firmware.
- Error.

Expose connection state through StateFlow.

### 6.3 Connection recovery

When the camera sleeps, powers off or moves out of Wi-Fi range:

- Cancel affected HTTP requests.
- Retain queued downloads.
- Transition to reconnecting state.
- Retry with exponential backoff.
- Re-establish the network when Android permits it.
- Revalidate the card before resuming synchronization.

Suggested retry intervals:

2, 5, 10, 20 and 30 seconds, capped at 30 seconds.

If Android requires renewed user approval, notify the user rather than attempting to bypass the platform restriction.

## 7. Synchronization engine

### 7.1 File identification

Do not use filenames alone as unique identifiers.

Construct a remote file identity from:

- Local card profile ID.
- Normalized remote path.
- File size, if known.
- Remote modification timestamp, if known.

Where metadata is insufficient, use a downloaded content hash or an explicit card-generation reset mechanism.

This is necessary because cameras can reuse filenames after card formatting or sequence rollover.

### 7.2 File stability

A newly listed photograph may still be written by the camera.

Before importing:

- Prefer observing an unchanged file size across two consecutive scans.
- Use an additional configurable settling delay where sizes are missing or rounded.
- Validate the completed download.
- Retry if the file is incomplete.

Treat remote metadata as advisory rather than an absolute guarantee.

### 7.3 Synchronization algorithm

For each active synchronization session:

1. Verify connectivity.
2. Enumerate eligible remote directories.
3. Build or update the remote file index.
4. Apply the selected file-type filter.
5. Apply the initial synchronization policy.
6. Exclude successfully imported file identities.
7. Check file stability.
8. Add eligible files to the persistent queue.
9. Download the next queued file.
10. Verify its content and size.
11. Publish the file to local media storage.
12. Record successful completion.
13. Notify observers.
14. Repeat after the configured polling interval.

A failed directory scan must not be interpreted as an empty card.

A file disappearing from the remote listing must not trigger local deletion.

### 7.4 Download integrity

Downloads must be streamed rather than loaded entirely into memory.

Use an application-controlled temporary file or pending MediaStore entry.

Verification should include:

- Successful HTTP status.
- Expected Content-Length, when reliable.
- Exact remote file size, when available.
- Basic JPEG structure validation.
- Detection of HTML error pages masquerading as image downloads.
- SHA-256 hash of completed local content for integrity tracking.

Only mark a file as completed after verification and successful local publication.

Use MediaStore IS_PENDING to prevent incomplete images from appearing in the system gallery.

### 7.5 Interrupted downloads

Support HTTP Range resumption only if verified against the connected firmware.

Otherwise:

- Discard the incomplete temporary file.
- Preserve the queue entry.
- Restart the download when connectivity returns.

Do not append resumed data unless the server returns a valid partial-content response and the remote file identity remains consistent.

### 7.6 Performance requirements

- Keep network and disk operations off the main thread.
- Avoid downloading full images solely to generate thumbnails.
- Use bounded thumbnail caches.
- Prioritize active downloads over background gallery requests.
- Avoid full-card rescans every few seconds where incremental scanning is possible.
- Periodically rescan the complete directory structure to discover new camera folders.
- Avoid uncontrolled parallel HTTP requests.

## 8. Local database schema

### CardProfile

| Field | Type |
|---|---|
| id | UUID |
| displayName | String |
| ssid | String |
| bssid | Nullable String |
| host | String |
| port | Integer |
| protocolType | Enum |
| lastConnectedAt | Nullable Timestamp |
| createdAt | Timestamp |

Wi-Fi passwords must not be stored as plaintext database fields.

### RemoteFile

| Field | Type |
|---|---|
| id | UUID |
| cardProfileId | Foreign key |
| remotePath | String |
| downloadUrl | String |
| thumbnailUrl | Nullable String |
| filename | String |
| sizeBytes | Nullable Long |
| modifiedAt | Nullable Timestamp |
| mimeType | Nullable String |
| extension | String |
| discoveredAt | Timestamp |
| remoteIdentity | String |

### ImportedFile

| Field | Type |
|---|---|
| id | UUID |
| remoteFileId | Nullable foreign key |
| cardProfileId | Foreign key |
| remoteIdentity | String |
| originalFilename | String |
| localUri | String |
| sizeBytes | Long |
| sha256 | String |
| capturedAt | Nullable Timestamp |
| importedAt | Timestamp |

### DownloadTask

| Field | Type |
|---|---|
| id | UUID |
| remoteFileId | Foreign key |
| status | Enum |
| bytesDownloaded | Long |
| totalBytes | Nullable Long |
| retryCount | Integer |
| temporaryLocation | Nullable String |
| errorMessage | Nullable String |
| createdAt | Timestamp |
| updatedAt | Timestamp |

### SyncSession

| Field | Type |
|---|---|
| id | UUID |
| cardProfileId | Foreign key |
| startedAt | Timestamp |
| endedAt | Nullable Timestamp |
| syncMode | Enum |
| initialImportPolicy | Enum |
| importedCount | Integer |
| failedCount | Integer |
| transferredBytes | Long |

Persist the initial remote snapshot when required for new-files-only synchronization.

Add appropriate uniqueness constraints and indexes to prevent duplicate queue entries.

## 9. Application interface

Use a Material 3 interface with bottom navigation.

Primary destinations:

1. Camera.
2. Live.
3. Gallery.
4. Transfers.
5. Settings.

### Camera screen

- Active camera profile.
- Connect and disconnect controls.
- Card connection status.
- Remote photograph grid.
- Folder navigation.
- Manual refresh.
- File-type filters.
- Multi-select import.
- Start automatic synchronization.

### Live screen

- Large latest-photo preview.
- Camera metadata overlay.
- Import progress.
- Histogram toggle.
- Screen-awake toggle.
- Start or stop synchronization.
- Recent photograph filmstrip.

### Gallery screen

- Local imported photographs.
- Date grouping.
- Camera filter.
- Image viewer.
- Share and external-editor actions.

### Transfers screen

- Active downloads.
- Pending queue.
- Failed downloads.
- Download history.
- Pause, resume and retry controls.

### Settings screen

- Saved card profiles.
- Default synchronization mode.
- Polling interval.
- Initial synchronization policy.
- Download destination.
- Folder organization.
- Retry settings.
- Notification preferences.
- Thumbnail cache limits.
- Keep-screen-awake preference.
- Diagnostics.
- License information.
- Application version.

Support light mode, dark mode and system theme.

All interactive controls must have appropriate accessibility descriptions.

## 10. Background execution

Use a user-initiated Foreground Service for active synchronization sessions.

The foreground notification should display:

- Connected camera.
- Synchronization state.
- Pending file count.
- Current download progress.
- Stop action.

Requirements:

- Continue transferring when the screen turns off, subject to Android restrictions.
- Continue when the application is minimized.
- Stop when explicitly requested.
- Handle foreground-service execution limits.
- Handle Android process termination without corrupting the download database.
- Resume interrupted queues after the next user-authorized session.
- Release all network requests, sockets and wake locks on shutdown.

Do not use WorkManager for continuous five-second polling.

Do not promise uninterrupted 24-hour background operation. Android imposes restrictions on foreground services, background starts and network connections.

Select the appropriate foreground-service type based on the actual synchronization use case and current Android requirements.

## 11. Android permissions

Request only permissions necessary for implemented features.

Potential permissions include:

- INTERNET.
- ACCESS_NETWORK_STATE.
- ACCESS_WIFI_STATE.
- CHANGE_WIFI_STATE.
- NEARBY_WIFI_DEVICES, where applicable.
- ACCESS_FINE_LOCATION on older Android versions when required by Wi-Fi APIs.
- ACCESS_LOCAL_NETWORK when required by the target SDK.
- FOREGROUND_SERVICE.
- Appropriate foreground-service-type permission.
- POST_NOTIFICATIONS on supported versions.
- WAKE_LOCK, only if needed during active transfers.

Avoid requesting:

- MANAGE_EXTERNAL_STORAGE.
- Background location.
- Contacts.
- Microphone.
- Camera.
- Bluetooth permissions.

The application receives photographs from the SD card; it does not need access to the phone's camera.

Use version-aware permission handling and provide clear explanations before requesting runtime permissions.

## 12. Privacy and security

The SD card's HTTP server does not necessarily support HTTPS.

Implement the following controls:

- Restrict cleartext HTTP to the card communication use case.
- Apply explicit destination validation inside the networking layer.
- Require user-selected or confirmed card hosts.
- Reject redirects to unrelated or public hosts.
- Bind requests to the designated card network.
- Disable unnecessary HTTP proxies.
- Sanitize remote filenames and paths.
- Prevent directory traversal in local output paths.
- Treat remote HTML as untrusted data.
- Never execute JavaScript received from the card.
- Protect stored credentials with Android Keystore-backed encryption.
- Exclude credentials and sensitive temporary data from backups.
- Never include passwords in diagnostic logs.
- Do not expose imported photographs to external applications except through authorized Android media and sharing mechanisms.

The application must never issue remote delete, upload, format or firmware modification requests.

## 13. Error handling

Provide actionable error messages for:

| Error | Suggested user action |
|---|---|
| Card not detected | Check camera power and Wi-Fi switch |
| HTTP server unreachable | Reconnect to card Wi-Fi |
| Connection approval rejected | Retry connection |
| Camera enters standby | Wake the camera or extend standby duration |
| Unsupported firmware | Export protocol diagnostics |
| File still being written | Wait and retry automatically |
| Incomplete download | Retry automatically |
| Insufficient storage | Free storage or change destination |
| Permission denied | Open relevant Android settings |
| RAW unavailable | Continue JPEG synchronization |
| Background session stopped | Restart synchronization |

One failed photograph must not terminate the entire synchronization session.

## 14. Diagnostics

Include an optional diagnostics screen containing:

- Android version.
- Application version.
- Network connection state.
- Selected card address.
- Detected protocol adapter.
- Available capabilities.
- HTTP status codes.
- Recent synchronization events.
- Transfer throughput.
- Parsing errors.

Allow export of a sanitized diagnostic report.

Provide an explicit, opt-in firmware compatibility report containing anonymized HTML structure samples when troubleshooting unsupported cards.

Do not include image bytes, passwords or personal metadata by default.

## 15. Suggested project structure

    ezsync/
      app/
        navigation/
        ui/
          camera/
          live/
          gallery/
          transfers/
          settings/
        service/
      core/
        model/
        network/
        protocol/
          ezshare/
          mock/
        database/
        storage/
        sync/
      docs/
        protocol.md
        architecture.md
        hardware-testing.md
      fixtures/
        ezshare-directory/
        ezshare-photo/
      gradle/
      .github/workflows/
      README.md
      LICENSE

Initially, these may be packages within a single Android module.

Extract independent Gradle modules when justified by testing, reuse or build complexity.

Do not create excessive abstraction before basic hardware compatibility is established.

## 16. Testing requirements

### Unit tests

Cover:

- Directory HTML parsing.
- Photo-gallery HTML parsing.
- URL encoding.
- Filename normalization.
- Directory recursion.
- Pagination.
- File-type filtering.
- Remote identity generation.
- Duplicate detection.
- Initial snapshot logic.
- Download queue transitions.
- Retry and backoff behavior.
- File stability checks.
- File size verification.
- Invalid JPEG detection.
- Unsafe filename rejection.

### Integration tests

Use MockWebServer and sanitized response fixtures.

Simulate:

- Valid directory listings.
- Alternate firmware layouts.
- Newly appearing photographs.
- HTTP 404 and 503 responses.
- Malformed HTML.
- Connection timeouts.
- Interrupted downloads.
- Incorrect Content-Length.
- HTML returned instead of image bytes.
- Supported and unsupported Range requests.
- Files with reused filenames.
- Card removal and reconnection.
- Application process termination.

### Physical hardware tests

Test using a Nikon D810 with an ez Share card installed as the only storage device.

Required scenarios:

1. Single-shot JPEG capture.
2. RAW + JPEG capture.
3. JPEG-only automatic synchronization.
4. RAW files remain untouched on the card.
5. Multiple photographs captured rapidly.
6. Camera entering standby.
7. Camera power cycling.
8. Wi-Fi disconnection during transfer.
9. Android screen turning off.
10. Application minimized during transfer.
11. Mobile data enabled concurrently.
12. Card formatting and filename reuse.
13. Large JPEG files.
14. A card containing at least 1,000 photographs.

Test on stock Android and GrapheneOS where hardware is available.

## 17. Development roadmap

### Phase 0 — Protocol verification

- Inspect existing open-source implementations.
- Implement a mock HTTP server.
- Confirm actual hardware endpoints.
- Capture sanitized directory and gallery responses.
- Document supported firmware capabilities.
- Establish a successful raw HTTP JPEG download.

Do not proceed on the assumption that every documented endpoint is supported by the target card.

### Phase 1 — Minimum viable product

- Native Android application scaffold.
- Manual Wi-Fi connection.
- Network-specific HTTP routing.
- Card detection.
- Directory browsing.
- Manual JPEG download.
- MediaStore integration.
- Local import history.
- Basic protocol diagnostics.

### Phase 2 — Automatic synchronization

- Continuous file discovery.
- JPEG-only synchronization.
- Initial remote snapshot.
- Persistent download queue.
- Duplicate prevention.
- File integrity verification.
- Connection recovery.
- Foreground Service.

### Phase 3 — Photographer workflow

- Live capture mode.
- Remote thumbnails where supported.
- Local gallery.
- EXIF display.
- Histogram.
- Multiple card profiles.
- Improved connection assistance.
- User-configurable download destinations.

### Phase 4 — Distribution

- Automated builds and tests.
- Signed release APK.
- F-Droid-compatible build configuration.
- Reproducible-build assessment.
- Documentation.
- Third-party license notices.
- Public source repository.

## 18. Future extensions

Do not implement these until the core ez Share workflow is stable.

- Toshiba FlashAir protocol adapter.
- Transcend Wi-Fi SD protocol adapter.
- Nextcloud or WebDAV upload.
- Automatic cloud backup after reconnecting to the internet.
- SMB or SFTP destination support.
- RAW embedded JPEG extraction.
- Focus peaking on captured-image previews.
- Highlight and shadow clipping indicators.
- Image rating.
- Desktop companion application.
- Session-based client delivery galleries.
- Android tablet-optimized interface.
- USB-connected camera support through a separate protocol implementation.

Any cloud integration must be optional, independently configured and disabled by default.

## 19. Out of scope

The following are not part of the initial product:

- Remote shutter release.
- Camera exposure control.
- Live sensor video.
- Camera firmware modification.
- Bluetooth camera communication.
- Remote file deletion.
- SD card formatting.
- Image editing.
- Mandatory cloud synchronization.

An ez Share card provides access to stored files, not general-purpose control over the camera.

## 20. Acceptance criteria

The MVP is accepted when:

- The application connects to the target ez Share card without the official app.
- JPEG photographs can be discovered and downloaded.
- Automatic synchronization can import JPEG files while ignoring accompanying NEF files.
- A newly captured JPEG is queued within two successful polling cycles after becoming visible and stable.
- Successfully imported photographs are not repeatedly downloaded.
- Incomplete photographs do not appear in the Android gallery.
- Original JPEG bytes and EXIF metadata are preserved.
- Interrupted transfers can recover without database corruption.
- Downloaded photographs are accessible through the native Android gallery.
- The application operates without internet access.
- No requests are made to third-party servers.
- No remote files are modified or deleted.
- The project compiles into an installable APK.
- Automated tests pass.
- Known firmware and Android limitations are documented.

Do not report physical hardware acceptance tests as passed unless they have actually been performed.

## 21. Coding agent instructions

Implement the application incrementally.

For each development phase:

1. Inspect the relevant protocol and Android documentation.
2. Implement the smallest functional vertical slice.
3. Add automated tests.
4. Run compilation and lint checks.
5. Fix errors before progressing.
6. Update documentation and compatibility notes.

Maintain an implementation checklist in the repository.

Do not fabricate firmware responses or claim unsupported endpoint compatibility. Mock fixtures must be clearly distinguished from actual hardware captures.

Prioritize working network routing and reliable JPEG synchronization over UI polish.

The first deliverable must demonstrate a JPEG being downloaded from a compatible HTTP interface and published to Android MediaStore.

## 22. Reference documentation

Existing ez Share implementation:

https://github.com/nekromant/ezshare

Additional directory downloader:

https://github.com/dwbrott/ezfetch

Firmware protocol research:

https://nelsonslog.wordpress.com/2021/07/20/ez-share-hacking-notes-wifi-sd-cards/

Android Wi-Fi connection API:

https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap

Android shared media storage:

https://developer.android.com/training/data-storage/shared/media

Android foreground services:

https://developer.android.com/develop/background-work/services/fgs/service-types

Android local network permissions:

https://developer.android.com/privacy-and-security/local-network-permission
