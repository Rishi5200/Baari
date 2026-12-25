# 0028. Dark mode, small motion, and pages for slow phones and networks

Date: 2026-12-25 · Status: Accepted

## Context
Patients open Baari on whatever phone they have, often on a weak signal inside a building. The pages were
small already (11 to 15 KB), but the stylesheet and scripts were sent with `no-store`, so every page
downloaded them again. Live updates needed a stream; where a network holds streams back, or lets one die
without telling the browser, the page silently showed old numbers. And in a dark waiting room, or at night,
the pages were a white lamp.

## Decision
1. **Files are kept for a year, under an address that contains a hash of their content**
   (`/css/app-455a7e….css`, Spring's content version strategy). A new version has a new address, so nothing
   has to be cleared. The pages stay `no-store`: they hold names and live numbers.
2. **While a new version is rolled out**, a page from the new instance asks for files the old one doesn't
   have. Caddy then asks the other instance instead of passing on the 404.
3. **Every stream has a plain twin** (`…/stream` → `…/snapshot`) with the same access check and the same
   content. A page asks it at once and then about every 15 s when its stream is broken, says nothing within 8 s of opening, or is
   silent for 75 s (a healthy one speaks at least once a minute). This also covers browsers without
   `EventSource`.
4. **The token page works without scripts**: it arrives complete and, in a `<noscript>`, reloads itself
   every 30 s.
5. **Every request has a time limit of 15 s**, and pages show at once that a press counted: a turning circle
   on form buttons, a thin line at the top of the console.
6. **Dark mode follows the device** until somebody presses the switch, which is in the top bar of the
   staff pages, in plain sight; the choice is kept in the browser's
   `localStorage`. A few inline lines in `<head>` (with the response's nonce) apply it before the first
   paint. Colours are tokens, and the dark ones are neutral greys (green only marks what
   can be pressed or is good news), chosen for the dark background, each text at 4.5:1 or
   better. The TV, the poster and the paper slip look the same in both.
7. **Motion is short and only moves or fades things**, which old phones draw without effort: a changed
   value, a new row, the "your turn" screen. `prefers-reduced-motion` switches it off.

## Measured
Simulated slow phone (600 ms delay, 240 kbit/s, processor slowed six times), median of three, before → after:

| Page | Coming back: text visible | Coming back: downloaded | First visit: downloaded |
|---|---|---|---|
| Clinic | 2.3 → 1.6 s | 10.7 → 2.0 KB | 10.7 → 14.0 KB |
| Join | 2.2 → 1.6 s | 10.7 → 2.0 KB | 10.7 → 14.0 KB |
| Token | 2.5 → 1.5 s | 15.0 → 2.1 KB | 15.0 → 18.2 KB |

The first visit did not get faster: text shows after 2.3 to 2.6 s, against 2.2 to 2.4 s before. Its extra
3 KB are the dark colours, the motion and the theme switch. The clinic's page also
reads its queues in one transaction now: about 40 database statements instead of about 100.

## Consequences
- Good: from the second page on, a phone downloads only the page itself.
- Good: a dead stream is noticed, instead of showing old numbers.
- Bad: a page whose stream is blocked is up to 20 s behind, and costs up to four requests a minute.
- Bad: the scripts have no automated tests. The cases above were checked by a script driving Chrome.
- Bad: "old devices" were simulated (removed browser features, slowed processor), not tried on a real old phone.

## Tests
`StaticFilesIT` (hash, a year, a wrong version is not kept, the nonce), `StreamIT` (a snapshot equals the
stream's and needs the same key), `LivePagesIT.theTokenPageStaysCurrentWithoutScripts`.

## Alternatives considered
- A service worker: could show the last numbers offline, but old numbers are what we want to avoid.
- The theme in a cookie, set by the server: a cookie for every patient, and "follow the device" would still
  need a script or a second set of rules.
- Minifying: saves about 2 KB once per version, for a build step.
