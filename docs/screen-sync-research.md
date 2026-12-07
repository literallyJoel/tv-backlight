# Screen-sync research (TCL G10, Realtek RTD6748, Android 12)

Goal: any low-fidelity signal for what's on screen, to drive the backlight. Tested 2026-11-08.

## Pixel data: not available without root ❌

| Route | Result |
|---|---|
| `screencap` / MediaProjection | UI captures fine. **During video (YouTube, non-DRM) the frame is pure black.** The video `SurfaceView` is `isSecure=true`, and its buffers are 40×40 placeholders: decoded video goes Realtek decoder → video plane, never through SurfaceFlinger. |
| Realtek PQ / local-dimming devices `/dev/vpqdev`, `/dev/vpqleddev`, `vpqexdev`, `vpqmemc` | Mode `crw-rw---- system:drmrpc`. The shell (uid 2000) and normal apps can't open them. They would hold the per-frame luma/histogram stats; needs root. |
| `/dev/rtk-ai` (Realtek AI-PQ NPU) | `crw-rw-rw-`, so any app can open it, but the ioctl interface is proprietary and undocumented. **Not probed**: blind ioctls risk wedging the TV's picture pipeline. `rtkm_aipq` service is stopped. |
| `tcl_tv_display` binder | `dumpsys` → `FAILED_TRANSACTION`; no interface descriptor. |
| `/proc/rtkvdec/statistics`, `/proc/rtkdecmp/dbg`, `/proc/rtkomx/status` | Listed `rw-rw-rw-` but return nothing to the shell; nothing picture-related seen. |

## Media-session artwork ✅ (app-dependent)

A `NotificationListenerService` (enabled via `cmd notification allow_listener`) can read every app's media session.

| App | Metadata | Artwork |
|---|---|---|
| YouTube (`com.google.android.youtube.tv`) | TITLE, ARTIST, ALBUM, DURATION, ART | ✅ 640×360 thumbnail bitmap in `METADATA_KEY_ART` |
| HBO Max (`com.wbd.stream`) | TITLE ("Baseball"), DISPLAY_TITLE, DISPLAY_SUBTITLE ("Veep"), DURATION, MEDIA_ID | ❌ none |

- **Quirk:** on a video change, YouTube publishes the new title before the new art, so a title-keyed dedupe briefly applies the previous video's palette. Debounce about 0.5 s and dedupe on the image content instead.
- `ArtPalette` (12 hue buckets, weighted by saturation×value, greys and blacks skipped, boosted for LEDs) gave plausible palettes: warm skin/cardboard tones → `#FF8B59 #FFB359 #FF5979`; a blue-heavy thumbnail → `#496AFF …`. 3 colours → 3 segment blocks + gradient on, sent as one `ptReal` datagram (4 packets). Confirmed visually.
- **Fallback for apps with no artwork:** look up the show by title (e.g. TVmaze `singlesearch/shows?q=`, no API key), or use the app's brand colours.

## Global audio level ✅ (works for DRM apps too)

`android.media.audiofx.Visualizer` on **session 0** (output mix), with `RECORD_AUDIO` granted via adb:

| Condition | peak / RMS (mB) | waveform energy |
|---|---|---|
| YouTube playing (speech) | −272…−762 / −1542…−2437 | 0–27, varies frame to frame |
| YouTube **paused** | −9600 / −9600 (digital silence) | 0 |
| HBO Max playing (DRM) | −907…−1831 / −2302…−3608 | 0–9 |

So the TV's real output is readable, including from DRM apps. Sample rate 44.1 kHz, capture size 256. FFT is available too, for bass/mid/treble splits.

## Tools
- Debug broadcasts (debug builds): `am broadcast -a io.github.literallyjoel.tvbacklight.ACTION -p io.github.literallyjoel.tvbacklight --es probe audio` / `--es ambient on|off`
- Log tags: `MediaListener`, `AudioProbe`.
