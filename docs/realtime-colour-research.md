# Real-time colour source research (TCL G10, RTD6748, Android TV 12)

Research spike, 2026-11-08. Scope: can the Ambient mode learn what is on screen (beyond title artwork and audio) well enough to drive the Govee strip? Read-only on the TV; nothing installed, granted, started or changed.

**Legend:** ✅ verified on the test TV · 📚 from sources (URL cited) · ❓ unverified / inferred

---

## 0. Summary

1. **Direct pixel capture is dead for YouTube on this TV.** ✅ `screencap` during YouTube playback is black (mean luma 1.4, 99.3% near-black). The video is composed by the HWC onto a hardware overlay (Video Composer, dvo), so SurfaceFlinger never sees its pixels. The earlier note that the video SurfaceView is `isSecure=true` is **wrong**: the layer reports `isSecure=false`; only the display reports `isSecure=true`, and no window has `FLAG_SECURE`.
2. **YouTube video IDs are not exposed on Android TV.** ✅ The MediaSession metadata has title, channel (ARTIST), duration and a bitmap; the launch intent has no data; there is no queue and no notification. Lookup from title+channel is possible through the official Data API (📚), but it costs search quota (see §1).
3. **Storyboards are the only trickplay source for YouTube, and fetching them is a ToS problem.** 📚 Storyboard specs live only in the innertube player response, an undocumented API. The API Services Terms say you may access YouTube only through the API and within its documentation (📚).
4. **MediaSession position is not refreshed during playback on the TV.** ✅ YouTube's PlaybackState sat at `position=495, updated=<fixed>` while PLAYING for >10 s, and at `position=0` for 15–30 s. Extrapolation has to be anchored on the last state change, and we must not assume periodic updates.
5. **Trickplay is legitimately available only from self-hosted servers** (Jellyfin, Plex, Emby) through the user's own token. 📚 Jellyfin's `/Videos/{itemId}/Trickplay/{width}/tiles.m3u8` and `{index}.jpg` are documented in SDK references. Netflix, Prime, Disney+ and HBO Max: no trickplay format found in sources; not verified (❓). Treat them as no-go.
6. **Recommended order:** (a) title-artwork palette (current, works for YouTube only), with audio modulation on top of every source; (b) self-hosted trickplay if configured; (c) direct capture only where a runtime probe proves it is non-black (untested on this TV for any non-YouTube app); (d) no storyboard/innertube scraping.
7. **Capture cost is unmeasured** (❓). CPU is 4× ARMv8 with a 32-bit armeabi-v7a userspace app; RAM 1.8 GB total, ~480 MB available at sample time (✅). The 64×36 VirtualDisplay cost needs a timed test in a debug build.

---

## 1. YouTube storyboards and video ID

### 1a. Storyboard format (📚, from yt-dlp source)

yt-dlp's `YoutubeIE._extract_storyboard` (📚 https://raw.githubusercontent.com/yt-dlp/yt-dlp/master/yt_dlp/extractor/youtube/_video.py) reads the spec from `playerResponse.storyboards.playerStoryboardSpecRenderer.spec`:

- The spec is `|`-separated. Segment 0 is a base URL template relative to `https://i.ytimg.com/`. Segments 1..N are levels, each with 8 `#`-separated fields:
  `width # height # frameCount # cols # rows # (unused) # N (name) # sigh`
- Fragment URL template: `base.replace('$L', level).replace('$N', N) + '&sigh=' + sigh`, then `$M` replaced with the sheet index `j` in `range(ceil(frameCount / (cols*rows)))`.
- **Interval is not in the spec.** yt-dlp derives it: `fragment_duration = duration / fragment_count`, `fps = frameCount / duration`. So frame interval = `duration / frameCount`.
- Sheets are JPEG grids (`mhtml` in yt-dlp); each sheet holds `cols × rows` frames.

Typical values and sizes are ❓ (not verified here). Example arithmetic for a 10-minute video with 100 frames per sheet: `interval = 600 s / frameCount`; a 6 s interval needs 100 frames.

### 1b. How a client gets them (📚)

Only from the innertube player response for a given video ID (`/youtubei/v1/player`). Undocumented; not in the Data API. ❓ No official storyboard endpoint found.

### 1c. Can our app learn the video ID on Android TV? (✅ on the test TV)

Checked on the TV, read-only (`dumpsys media_session`, `dumpsys activity`, `dumpsys notification`):

| Source | Result |
|---|---|
| MediaSession metadata | `size=5` with title, channel (shown as `subtitle` = ARTIST), and the bitmap art. Matches the five keys noted earlier (TITLE, ARTIST, ALBUM, DURATION, ART). No MEDIA_ID observed; inferred from key count, not read directly (❓). |
| Queue | `queueTitle=null, size=0`, `active item id=-1` |
| Launch intent | `act=MAIN cat=LEANBACK_LAUNCHER`, no data URI, `launchIntent=null` in the session |
| Notifications | No YouTube media notification present |
| Window/activity | No deep-link data in the activity intent |
| Video ID in artwork | Art is a bitmap (640×360), not a URL, so the `i.ytimg.com/vi/<ID>/…` URL is not available |

**Conclusion:** no video ID on the TV. The only identifiers are title and channel.

### 1d. Title + channel → video ID (📚)

- **Official:** YouTube Data API v3 `search.list` (`q=title`, `channelId` if known, `type=video`) then `videos.list` for duration/ID confirmation. Needs a free API key.
- **Quota** (📚 https://developers.google.com/youtube/v3/determine_quota_cost, fetched 2026-11-08): default 10,000 units/day for all endpoints except `search.list` and `videos.insert`; `search.list` has its own fixed allowance of 100 calls/day; `videos.list` = 1 unit; quota resets at midnight Pacific.
  - **Conflict:** a third-party reading (📚 search snippets) says `search.list` costs 100 units per call. The official page as fetched says a separate 100-call/day bucket. Verify in the Google Cloud console before designing around it. Either way, search is the bottleneck: ~100 title lookups/day, so cache title+channel → ID aggressively.
- **Unofficial:** innertube search/player endpoints. No quota, but ToS risk (§1e).

### 1e. Terms of Service risk (📚, flagged)

- API Services Terms (📚 https://developers.google.com/youtube/terms/api-services-terms-of-service, read in full): §3.1 — access the API services only "to develop and operate your API Client(s)" and "in accordance with the documentation". §15 — "will not … exceed or circumvent use or quota restrictions".
- Developer Policies (📚 https://developers.google.com/youtube/terms/developer-policies, read to ~40% verbatim; the rest from summary, so treat as ❓ where noted): "use any technology other than YouTube API Services to access or retrieve API Data" (❓ summary); "download, import, backup, cache, or store copies of YouTube audiovisual content without YouTube's prior written approval" (❓ summary); "must not … scrape YouTube Applications" (❓ summary); "must not use undocumented APIs without express permission" (❓ summary).
- **Assessment:** using innertube to get storyboards is outside the API Terms and touches the undocumented-API and caching prohibitions. Caching storyboard sprites or thumbnails for colour extraction is also a grey area under "store copies of audiovisual content". Official Data API lookups for ID + duration are within the API terms and their quota rules. Personal sideload use lowers enforcement risk but does not make innertube use compliant.

### 1f. Achievable latency and accuracy

Inputs:
- Storyboard frame interval = `duration / frameCount` (📚). Unknown until a sample is observed (❓).
- MediaSession: ✅ YouTube's PlaybackState is **not refreshed periodically during playback**. Observed: `position=495, updated=88230983` unchanged across >10 s while state=3 (PLAYING, speed 1.0). Later `position=0, updated=88462738` unchanged across ~12 s, and `updated=88566326` unchanged across ~30 s. Whether the video was on screen during those windows: ❓ (one was the YouTube Home screen).
- Android docs (📚 https://developer.android.com/reference/android/media/session/PlaybackState): `getLastPositionUpdateTime()` is "the elapsed real time at which position was last updated"; the framework does not document extrapolation. We must compute `pos(t) = position + (now − updateTime) × speed`.

Estimated latency and accuracy:
- Anchoring works only if YouTube pushes a state change on play, pause and seek. ❓ Seeks are not verified on the TV; a seek that does not push a state change would make extrapolation drift by the seek amount until the next push.
- Assuming anchored extrapolation works: colour lag ≈ tile interval (e.g. 1–10 s, ❓) plus fetch time for one sheet. Accuracy is good for slow scenes, poor for fast cuts. For ambient colour this is probably acceptable; it is not frame-accurate.
- Storyboard frames are thumbnails, so colour (not detail) is all that is usable, which matches what we need.

---

## 2. Other services with seek previews

| Service | On TV? | Preview format (📚 unless noted) | Third-party reachable without breaking DRM/ToS? | IDs needed from media session |
|---|---|---|---|---|
| **YouTube** | ✅ yes (`com.google.android.youtube.tv`) | Storyboard sheets from innertube (§1) | ❌ ToS risk (§1e) | Video ID (not available; title+channel → ID via Data API) |
| **Netflix** | ✅ `com.netflix.ninja` | ❓ BIF-style trickplay likely; no source found in search | ❌ No. Netflix content and its streams are DRM-protected; scraping/extracting trickplay breaks the service terms and is not a legitimate third-party route | Not applicable |
| **Prime Video** | ✅ `com.amazon.amazonvideo.livingroom` | ❓ no source found | ❌ Same reasoning; no legitimate route | Not applicable |
| **Disney+** | ✅ `com.disney.disneyplus` | ❓ no source found | ❌ Same reasoning | Not applicable |
| **HBO Max** | ✅ `com.wbd.stream` | ❓ no source found. Earlier note: session exposes MEDIA_ID, value not inspected | ❌ Same reasoning | MEDIA_ID (unverified content) |
| **Plex** | ❌ not installed | 📚 BIF files (`index-sd.bif`) generated server-side per item (https://support.plex.tv/articles/202197528-video-preview-thumbnails/; https://forums.plex.tv/t/how-does-plex-create-the-video-preview-thumbnails/691887). Server endpoint for BIF data not verified (❓) | ✅ Plausible with the user's own server and token; check Plex developer docs before building | Plex item identity (ratingKey / part ID). Mapping from TV title → Plex item is ❓ |
| **Jellyfin** | ❌ not installed | 📚 Trickplay API: `GET /Videos/{itemId}/Trickplay/{width}/tiles.m3u8` and `GET /Videos/{itemId}/Trickplay/{width}/{index}.jpg`, optional `mediaSourceId`, auth via token/`api_key`. Default tile grid 10×10 (📚 https://webysther.github.io/jellyfin-sdk-python.github.io/api_10_10/docs/TrickplayApi; https://jellyrock.github.io/api-docs/trickplay.html; https://forum.jellyfin.org/t-trickplay-error-on-roku) | ✅ Yes, the cleanest option: documented API, user's own server, user's own token | Jellyfin `itemId` (GUID) from a library search by title; server URL and token from settings |
| **Emby** | ❌ not installed | 📚 "Library Seek Previews" feature exists (https://emby.media/learn/articles/libraries-collections/scanning/analysis-previews/Library-Seek-Previews.html; seen only as a search result, not read) | ❓ Likely yes via the user's own server; API not verified | Emby item ID; mapping ❓ |
| **Kodi** | ❌ not installed | ❓ No seek-preview feature found in JSON-RPC. 2020 forum thread requests one (https://forums.kodi.tv/showthread.php?tid=359431). Kodi generates thumbnails internally and does not expose them via JSON-RPC (📚 search snippet) | ❓ Not a practical route | Not applicable |

Other apps seen on the TV, not evaluated: Tubi, Twitch, Google Videos, Apple TV, ITV/Channel 4/5, BBC iPlayer.

**Rule of thumb:** only self-hosted servers give us trickplay through a documented, user-authorised API. The streaming services either have no documented route or are DRM/ToS-protected.

---

## 3. Direct capture when DRM isn't involved

### 3a. What the TV does with video (✅ verified)

From `dumpsys SurfaceFlinger` (read-only) during YouTube playback:

- The YouTube video SurfaceView (`SurfaceView[com.google.android.youtube.tv/…MainActivity](BLAST)#0`) is **DEVICE**-composed, z=0, with `geomContentCrop=[0 0 1920 1080]`, `isSecure=false`.
- The "Video Composer" section shows `VSC[0]: type = dvo(2) … input-region/frameInfo: [0, 0, 1920, 1080 / 1920, 1080] … output-region: [0, 0, 3840, 2160]`. So the decoded frames go to the hardware video plane, not through SurfaceFlinger's composition.
- The SurfaceView's gralloc buffers imported by SF are 40×40 placeholders (matches earlier notes).
- A black `SOLID_COLOR` layer sits behind the SurfaceView (the "hole").
- The YouTube window has no `FLAG_SECURE` (`fl=KEEP_SCREEN_ON LAYOUT_IN_SCREEN … HARDWARE_ACCELERATED`).
- The only `isSecure=true` in the SF dump is the **display** (`DisplayDevice{0, internal, primary}`), not a layer.

**Correction to earlier research:** the cause of black video is hardware-overlay composition, not a secure flag on the SurfaceView. A DRM secure flag may add a second restriction (📚 secure surfaces are excluded from capture generally; ❓ not verified on this TV).

### 3b. Observed captures (✅)

| Capture | Screen | Mean luma | Near-black fraction |
|---|---|---|---|
| `screencap -p` during YouTube playback (earlier) | YouTube video | 1.4 | 0.993 |
| `screencap -p` later | YouTube Home screen (UI, no video) | 53.3 | 0.646 |

So UI captures fine; video does not. Screenshots are in scratch (`shot_yt_playing.png`, `shot_2.png`) and not in the repo. Stats computed by a stdlib PNG reader (`png_stats.py`) in scratch.

### 3c. MediaProjection / VirtualDisplay

- 📚 MediaProjection requires user consent per session; a token is single-use; `createScreenCaptureIntent()` starts it (https://developer.android.com/reference/android/media/projection/MediaProjection; https://developer.android.com/media/grow/media-projection). The docs mention `VIRTUAL_DISPLAY_FLAG_SECURE` but do not say what it excludes.
- 📚 The docs do not say DRM or hardware-overlay video is excluded from capture, and do not mention Android TV as a capture source.
- ❓ **Inference:** a VirtualDisplay composes the same SurfaceFlinger layer stack as `screencap`, so it should also show black for YouTube's overlay video. Not tested: this needs an app build (forbidden here). Test in a debug build before ruling capture out.
- ✅ `dumpsys media_projection` shows no active projection (`null`).

### 3d. Pre-granting consent with `appops`

- ✅ `appops get io.github.literallyjoel.tvbacklight PROJECT_MEDIA` → `No operations. Default mode: ignore`. Nothing is granted. Not changed.
- 📚 A TSplus guide (secondary source, https://docs.tsplus.net/remote-support-v3/android-permanently-enable-project-media-permission) describes `adb shell cmd appops set --user 0 <pkg> PROJECT_MEDIA allow`, persistent across reboot, reverting with `default`.
- 📚 An AOSP commit (via a search result, e/OS mirror) notes that PROJECT_MEDIA can capture the lock screen and that tools obtain it by granting the op through shell.
- ❓ Whether this bypasses the consent dialog on Android 12 TV, and whether it changes the black-video result, is untested. Do not grant it on the TV for this spike. If tested later, it is a material security change.

### 3e. Accessibility `takeScreenshot` (partly 📚)

Our `BacklightService` is already an enabled accessibility service (✅ `enabled_accessibility_services` includes `io.github.literallyjoel.tvbacklight/.BacklightService`). Its config (`app/src/main/res/xml/accessibility_service.xml`) has `canRetrieveWindowContent=false` and no screenshot capability.

- 📚 `AccessibilityService.takeScreenshot` exists with error codes `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` ("the window contains secure content") and `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT` (rate limit) (https://developer.android.com/reference/android/accessibilityservice/AccessibilityService).
- 📚 Listed as API level 30 (search-result title, not read verbatim).
- ❓ `canTakeScreenshot` manifest documentation: the page returned 404 during fetch. Required attribute name and API level unverified.
- ❓ Whether `takeScreenshot` returns black for YouTube's overlay: expected yes (same SF path), untested.
- ❓ Rate limit value not documented in what was readable (only the error code).

### 3f. Runtime detection a normal app can do vs adb-only

| Check | Normal app | adb-only |
|---|---|---|
| Sample captured frames (ImageReader or `takeScreenshot`) and compute luma / near-black fraction | ✅ possible | — |
| Read other apps' window flags (`FLAG_SECURE`) | ❌ | ✅ `dumpsys window windows` |
| Read SF layers, isSecure, composition type, video overlay | ❌ | ✅ `dumpsys SurfaceFlinger` (needs DUMP) |
| Read MediaSession metadata/state of other apps | ✅ (NotificationListener, already used) | ✅ `dumpsys media_session` |
| Read foreground app | ✅ (accessibility window events, already used) | ✅ |
| Read audio playback state | ✅ (AudioManager/Visualizer, already used) | ✅ `dumpsys audio` |

Proposed runtime test (no secure-flag checks needed): while MediaSession says PLAYING and audio is active, sample one frame every ~2 s; if mean luma < ~5 and near-black > ~0.95 across 3 consecutive samples, mark capture **unusable for this app**. Re-test on title change.

### 3g. Cost on this TV (✅ partial, ❓ rest)

- ✅ CPU: 4 cores, `ARMv8 Processor rev 0 (v8l)`; app ABI `armeabi-v7a` (32-bit userspace). SDK 31 (Android 12). Board `rtd6748`.
- ✅ RAM: MemTotal 1,807,396 kB; MemAvailable ~486,544 kB at sample time.
- ❓ Frame rate and CPU cost of a 64×36 VirtualDisplay + ImageReader: untested (no build). Anecdote (📚 https://xckevin.github.io/en/blog/android-screen-capture-mediaprojection/): ImageReader copies are much slower than a Surface → encoder path, but that is for video encoding, not tiny-frame sampling. Sampling 1–2 fps at 64×36 should be cheap; must be measured.

---

## 4. Findings table

| # | Approach | Feasibility on this TV | Legality / ToS | Effort | Quality | Verdict |
|---|---|---|---|---|---|---|
| 1 | Audio level (Visualizer session 0) | ✅ works, incl. DRM apps | ✅ no issue | done | Brightness only, no hue | Keep. Universal modulator. |
| 2 | Title artwork palette (MediaSession ART) | ✅ YouTube only (640×360); ❌ HBO Max | ✅ | done | Per-title, static | Keep as default fallback. |
| 3 | Direct screen capture (MediaProjection / screencap / accessibility) | ✅ UI only; ❌ YouTube video black (overlay) | ✅ (user-consented) | medium | Would be ideal where it works | Probe at runtime; expect no use for video apps on this TV. |
| 4 | Pre-grant PROJECT_MEDIA via adb | ❓ untested on Android 12 TV | ⚠️ security change | low | — | Do not use for now. |
| 5 | YouTube storyboards (innertube) | ❓ sprites reachable in principle | ❌ ToS/undocumented API | high (fragile) | Good (≈ tile interval) | Reject. |
| 6 | YouTube ID via Data API + storyboard | Not usable without #5 | ✅ for ID; ❌ for storyboard | medium | — | Only useful for future official trickplay; no official sprite API. |
| 7 | Jellyfin trickplay tiles | ❓ server needed; documented API | ✅ own server + token | medium | Good | Best legit trickplay option if user runs Jellyfin. |
| 8 | Plex BIF | ❓ endpoint unverified | ✅ own server + token (verify) | medium-high | Good | Possible later. |
| 9 | Emby seek previews | ❓ | ✅ own server (verify) | medium | Good | Possible later. |
| 10 | Netflix/Prime/Disney+/HBO Max trickplay | ❓ no format found | ❌ DRM/ToS | — | — | Reject. |
| 11 | Kodi | ❓ no JSON-RPC preview | ✅ | — | — | Not worth it. |
| 12 | Accessibility `takeScreenshot` | ❓ expected black for overlay | ✅ (already an a11y service) | low-medium | Same as #3 | Include in the probe; cheap to try. |

---

## 5. Recommendation and design

### 5a. Ranking

1. **Audio** — always on, all apps, no legal issue. Use for brightness/motion on top of any palette.
2. **Title artwork palette** — keep; it is the reliable colour source for YouTube today.
3. **Self-hosted trickplay (Jellyfin first)** — only if the user's media lives on their server; documented API; best accuracy with a legitimate source.
4. **Direct capture (probe-gated)** — implement only the probe and diagnostics first; use frames only if the probe passes. Expect it to fail on this TV for overlay video.
5. **Storyboards via innertube / bypassing DRM** — reject.

### 5b. Colour-source chooser (per tick, with hysteresis)

```
source = first available of:
  1. capture    — consented MediaProjection (or a11y takeScreenshot) AND
                  last 3 samples not near-black AND media PLAYING
  2. trickplay  — provider configured (e.g. Jellyfin) AND item resolved AND
                  extrapolated position within known duration
  3. artwork    — MediaSession ART bitmap present (palette cached per title)
  4. brand      — fixed palette per package (optional)
  always: audio RMS/bass modulates brightness; if no media at all, audio-only
```

- Re-evaluate on title/package change and every ~3 s.
- Switch only after the new source has been valid for N seconds to avoid flicker.
- YouTube default today resolves to step 3, not 1 or 2 (because capture is black and storyboards are rejected).

### 5c. Position model

- Anchor: `position`, `updateTime` (elapsedRealtime), `speed` from PlaybackState, re-anchored on every state change (📚 PlaybackState).
- Extrapolate: `pos(now) = position + (now − updateTime) × speed`, clamped to `[0, DURATION]`.
- Re-anchor also on title change (new video) and on any observed jump (e.g. a timeline jump > 2 s versus extrapolation) — requires a second source of truth, which we do not currently have on the TV (❓ seeks not verified).

### 5d. Diagnostics panel (what to show)

- **Active source** and reason (e.g. `artwork: capture black (3/3 samples, luma 1.4)`).
- **Capture:** consent state, last sample time and luma, near-black fraction, sample rate, sample size (e.g. 64×36), CPU time per sample.
- **Media:** package, title (not persisted), ARTIST, DURATION, playback state, speed, `position`, `updateTime`, age of anchor, extrapolated position.
- **Trickplay:** provider, item ID resolved (cache hit / search / miss), tile width, tile index, last fetch latency, HTTP status.
- **Quota:** Data API calls today / 100 search budget; units used.
- **Audio:** RMS, peak, bass/mid/treble, source (session 0).
- **Errors:** last MediaListener restart, missing permissions (listener, RECORD_AUDIO, accessibility).

---

## 6. Observations and caveats

- ✅ **MediaListener restarts:** logcat shows `Scheduling restart of crashed service … MediaListener` at 15:46:35 (`ActivityManager`), followed by reconnects. Likely from rebuilds during this session, but it means the listener can drop; diagnostics should show it.
- ✅ **YouTube session flicker:** the YouTube MediaSession disappeared and reappeared several times while the TV showed the YouTube Home screen. A new video produced a session with `position=0` and empty metadata (`metadata: size=5, description=null, null, null`) before the title filled in. Consistent with the debounce note in the earlier research; handle "session present, metadata empty".
- ✅ The sessions dump is the same info the app already reads.
- ❓ Whether YouTube pushes PlaybackState on seeks: not tested.
- No personal content recorded: the YouTube Home screenshot shows the signed-in account's recommendations; titles are not reproduced here.

---

## 7. Next steps (suggested, not done)

1. Debug-build probe: MediaProjection VirtualDisplay at 64×36, ImageReader at 1–2 fps, log luma and CPU time while YouTube plays. Confirms or rules out §3c.
2. Add the black-frame probe to the Ambient diagnostics (§3f) and the source chooser skeleton (§5b) behind a debug flag.
3. Check the Google Cloud quota console for the `search.list` budget (§1d conflict).
4. If the user runs Jellyfin: test `GET /Videos/{id}/Trickplay/{width}/tiles.m3u8` against their server with a token.
5. Measure a real seek on YouTube to see whether PlaybackState updates on seek (§1f).

---

## 8. Sources

- YouTube API Services Terms of Service — https://developers.google.com/youtube/terms/api-services-terms-of-service (read in full)
- YouTube API Developer Policies — https://developers.google.com/youtube/terms/developer-policies (read ~40% verbatim; remainder summary)
- YouTube Data API quota cost — https://developers.google.com/youtube/v3/determine_quota_cost (read in full)
- yt-dlp storyboard code — https://raw.githubusercontent.com/yt-dlp/yt-dlp/master/yt_dlp/extractor/youtube/_video.py (function `_extract_storyboard`, read verbatim)
- Android PlaybackState — https://developer.android.com/reference/android/media/session/PlaybackState
- Android MediaProjection — https://developer.android.com/reference/android/media/projection/MediaProjection ; https://developer.android.com/media/grow/media-projection
- Android AccessibilityService.takeScreenshot — https://developer.android.com/reference/android/accessibilityservice/AccessibilityService (error constants read verbatim); TakeScreenshotCallback API 30 — https://developer.android.com/reference/android/accessibilityservice/AccessibilityService.TakeScreenshotCallback (search result only)
- Jellyfin Trickplay API — https://webysther.github.io/jellyfin-sdk-python.github.io/api_10_10/docs/TrickplayApi ; https://jellyrock.github.io/api-docs/trickplay.html ; https://forum.jellyfin.org/t-trickplay-error-on-roku (search results)
- Plex video previews — https://support.plex.tv/articles/202197528-video-preview-thumbnails/ ; https://forums.plex.tv/t/how-does-plex-create-the-video-preview-thumbnails/691887 (search results)
- Roku BIF format (general BIF reference) — https://developer.roku.com/dev/docs/bif-file-creation (search result)
- Emby Library Seek Previews — https://emby.media/learn/articles/libraries-collections/scanning/analysis-previews/Library-Seek-Previews.html (search result)
- Kodi seek-preview request — https://forums.kodi.tv/showthread.php?tid=359431 (search result)
- PROJECT_MEDIA appop (secondary) — https://docs.tsplus.net/remote-support-v3/android-permanently-enable-project-media-permission (search result)
- MediaProjection/ImageReader anecdote — https://xckevin.github.io/en/blog/android-screen-capture-mediaprojection/ (search result)

Not found in sources (❓): Netflix, Prime Video, Disney+, HBO Max trickplay formats; a Netflix BIF reference.
