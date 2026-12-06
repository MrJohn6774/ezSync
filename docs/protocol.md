# ez Share protocol notes

Everything in the **Observed on hardware** section was verified on a real card on 2026-12-06.
Anything else is marked as unverified. Captures live in
`app/src/test/resources/fixtures/ezshare/hardware-lz1801-2016-03-19/`.

## Observed on hardware

**Setup:** ez Share Wi-Fi SD card in a Nikon D810 (SD slot only), ASUS ROG Phone 3 (Android 12)
joined to SSID `NIKON_D810`. Card address `192.168.4.1`, phone got `192.168.4.x` by DHCP.
`ezshare.card` resolves on the card's own DNS.

**Firmware string** (`GET /client?command=version`):
`LZ1801EDPG:1.0.0:2016-03-19:72 LZ1801EDRS:1.0.0:2016-03-19:72 SPEED:-H:SPEED`

### `GET /`
HTTP 200 with a JavaScript form redirect to `http://ezshare.card/publicdir/welcome.htm`.
Not useful for detection beyond proving the HTTP server is up. Android flags this network as a
captive portal because of it.

### `GET /dir?dir=A:` — directory listing (supported)
* HTML `<pre>` block, one row per entry:
  `   2026-12- 6    5:37:22       17843KB  <a href="http://192.168.4.1/download?file=DCIM%5C102ND810%5C_CYH5714.JPG"> _CYH5714.JPG</a>`
* Date and time fields are **space padded** (`2026-12- 6`, `4:17: 4`). Time is camera-local, no zone.
* Sizes are **rounded to KB** (`17843KB`). Directories show `<DIR>` (HTML-escaped).
* Directory links are relative (`dir?dir=A:%5CDCIM%5C102ND810`) and use **8.3 short names**
  (`FSEVEN~1`) while the link text shows the long name (`.fseventsd`).
* File links are **absolute with the IP address** (`http://192.168.4.1/download?file=...`), even
  when the page was requested via `ezshare.card`.
* Sub-folders include `.` and `..` rows. Footer: `Total Entries: N` / `Total Size: NKB`.
* Declares `charset=gb2312`; content seen so far is ASCII.
* RAW (`.NEF`) files **are** listed and downloadable on this firmware.
* Directory timestamps do not change when files are added, so they can't be used to detect new files.

### `GET /download?file=DCIM%5C102ND810%5C_CYH5714.JPG`
```
HTTP/1.1 200 OK
Content-Type: image/jpeg
Content-Disposition: attachment; filename="_cyh5714.jpg"
Content-Length: 18270810
Accept-Ranges: bytes
ETag: "116ca5a"
Last-Modified: Thu, 14 Oct 1990 05:46:10 GMT   <- bogus, constant
```
* **`Content-Length` is exact.** The ETag is the size in hex (`0x116ca5a` = 18270810).
* **Range works:** `Range: bytes=0-99` → `206 Partial Content`, `Content-Range: bytes 0-99/18270810`.
  This gives a cheap way to get the exact size of a file.
  Bounded ranges are honoured too (`bytes=0-8191` → exactly 8192 bytes). The first data byte
  arrives about 1 s after the headers, and a second bounded read on the same kept-alive
  connection waits about 3 s, so ezSync sends `Connection: close` with bounded reads.
* Throughput: **~1.1 MB/s** (18.3 MB in 15.8 s). A full-size D810 JPEG Fine takes ~16 s.
* Body starts `FF D8 FF E1` and ends `FF D9`.
* A missing file returns **HTTP 404** (`404 OK` status line) with a small HTML body:
  `Url 'NOPE0000.JPG' not found on server. Files have been updated! Please refresh the page!`

### `GET /photo?` — photo gallery (also present)
* Shows the newest camera folder (`<input type="hidden" name="fdir" value="102ND810">`), links to
  other folders (`photo?vtype=0&fdir=100DSCIM&dirpage=1&ftype=0&...`), and for each file:
  * `download?fname=_CYH5714.JPG&fdir=102ND810&folderFlag=0`
  * `thumbnail?fname=_CYH5714.JPG&fdir=102ND810&ftype=0&time=1569074347`
  * `preview?vtype=0&fname=...&fdir=...&pid=1&devw=320&devh=356&allpage=1`
* `time` is a **packed FAT timestamp** (high word date, low word time), e.g. `1569074364` →
  2026-12-06 05:37:56, which matches the directory listing.
* No file sizes. `ftype=0` lists photos (JPEG + RAW), `ftype=1` lists videos.
* Also links to `publicdir/index.htm` ("Change Configuration"). **ezSync never requests it.**

### `GET /thumbnail?fname=...&fdir=...&ftype=0`
* JPEG: the 160×120 EXIF thumbnail (~10 KB, ~0.6 s).
* NEF: a generic 150×150 "RAW" icon. ezSync shows its own placeholder for RAW files instead.

## How ezSync uses this

| Need | Endpoint |
|---|---|
| Detection | `/` reachable → `/dir?dir=A:` parses as a listing → otherwise `/photo?` parses as a gallery |
| Camera folders | `/dir?dir=A:%5CDCIM` |
| Files | `/dir?dir=A:%5CDCIM%5C<folder>` |
| Thumbnails | `/thumbnail?fname=<name>&fdir=<folder>&ftype=0`, only if `/photo?` contains thumbnail links. An empty card's gallery has none, so `/photo?` is checked again the first time a listing shows a JPEG or RAW file |
| Download | URL taken from the listing as-is |

**Remote identity:** profile ID + upper-cased path + listed size + listed timestamp. Because sizes
are KB-rounded, a final exact check uses `Content-Length` during download.

**Stability:** a file must show the same (size, timestamp) on two consecutive scans and have been
visible for the settle delay before it's queued.

## Not verified

* Pagination on `/photo?` (the capture had one page). The parser follows same-folder `photo?`
  links with a `pid` parameter if they appear.
* Behaviour of the `/dir` listing with more than ~1,000 files, and listing latency during a transfer.
* Other ez Share firmware generations, which the photo-only adapter is meant for.
* Whether `/download` keeps returning the same bytes while the camera is still writing the file.
