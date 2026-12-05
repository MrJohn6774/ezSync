# Real hardware capture — ez Share, firmware LZ1801 (2016-03-19)

**Source:** responses captured on 2026-12-06 from a physical ez Share Wi-Fi SD card in a
Nikon D810, using read-only `curl` GET requests from an Android phone joined to the card's Wi-Fi.
Bodies only; transfer encoding removed, line endings normalised to LF. Nothing else was edited.

| File | Request |
|---|---|
| `root.html` | `GET /` (JavaScript redirect to `publicdir/welcome.htm`) |
| `publicdir-welcome.html` | `GET /publicdir/welcome.htm` |
| `client-version.xml` | `GET /client?command=version` |
| `dir-root.html` | `GET /dir?dir=A:` |
| `dir-dcim.html` | `GET /dir?dir=A:%5CDCIM` |
| `dir-102nd810.html` | `GET /dir?dir=A:%5CDCIM%5C102ND810` (NEF + JPG pairs) |
| `dir-100dscim.html` | `GET /dir?dir=A:%5CDCIM%5C100DSCIM` (old AVI files) |
| `photo-default.html` | `GET /photo?` |
| `download-404.html` | `GET /download?file=DCIM%5C102ND810%5CNOPE0000.JPG` (missing file, HTTP 404) |
| `thumbnail-jpg.jpg` | `GET /thumbnail?fname=_CYH5714.JPG&fdir=102ND810&ftype=0` (160×120 EXIF thumbnail) |
| `thumbnail-nef-placeholder.jpg` | `GET /thumbnail?fname=_CYH5714.NEF&fdir=102ND810&ftype=0` (generic "RAW" icon) |

See `docs/protocol.md` for headers and behaviour observed alongside these captures.
