# 0017. QR codes drawn as SVG from ZXing core

Date: 2026-11-22 · Status: Accepted

## Context
Until now the door poster and the waiting-room TV showed the join link as text, because a QR code
needs an encoder, and this project adds a dependency only when it is clearly worth it. A QR encoder is
(error correction and masking are easy to get subtly wrong). Constraints: the Content Security Policy from Phase 8 allows images and styles
only from our own origin (plus `data:` images) and scripts only with a nonce; the poster is printed;
the TV's code must change every minute in rotating mode (ADR 0014), and the TV already fetches the
next rotating link from `/api/display/queues/{id}/join-link` every 20 s.

## Decision
- Dependency: `com.google.zxing:core` 3.5.4 only, version in the parent POM. ZXing core computes
  the modules; the `javase` module (AWT image writing) is not needed.
- `common.QrCode` is a small pure class: `encode(text)` returns the module grid, `toSvg()` draws it
  as one `<path>` of horizontal runs with a white background. Error correction M (about 15% damage,
  enough for a creased poster without the density of Q or H), the 4-module quiet zone the spec asks
  for, UTF-8, and text limited to 1 to 512 characters (clear `IllegalArgumentException` otherwise).
  Colours are SVG attributes, not inline styles, so nothing in the CSP has to change.
- Poster: the SVG is inlined into the page (it is staff-only and printed, and SVG stays sharp at any
  print size). The markup comes only from `QrCode`, never from user text, so `th:utext` is safe.
- TV: an `<img>` from a same-origin endpoint, `/api/display/queues/{id}/join-qr.svg?key=…`, guarded
  by the display key like the board and the link endpoint, `no-store`, and only for rotating queues
  (a static queue's code is the poster). The endpoint always encodes the current window's link. The
  page script already polls the link; when the window number changes it sets the image's `src` with
  `&w=<window>` added, so each new code is a new request and no cache can show an old one. If the
  link and the image are fetched either side of a window change they may differ by one window; both
  are accepted (current and previous), so a scan still works.

Rejected: a client-side QR library (needs vendoring a script and would encode on every TV);
`data:` URIs built in JavaScript (more script for no gain); PNG through `javase` (an extra module
and blurry when printed large).

## Consequences
- `QrCodeTest` decodes the grid and the SVG back with ZXing's own reader and gets the exact URL;
  `QrImagesIT` does the same for the poster page and the TV image, including a window change.
- Checked in a browser on the dev app: screenshots of the poster and of the TV (before and after a
  rotation) decode to exactly the link printed under the code.
- The TV's image size is fixed in CSS (24rem). Very large screens far from the seats may want it
  bigger; that is a CSS change.
