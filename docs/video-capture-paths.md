# Live video-capture paths on this TV (TCL G10, Realtek RTD6748, Android 12)

Goal: get low-res frames / average colours of the **video** on screen (incl. streaming apps) to
drive the backlight. Investigated read-only over adb (shell uid 2000) on 2026-11-08.
Labels: ✅ verified on the TV · 📚 from sources · ❓ unverified.

## Headline conclusion

The firmware **has** a video-plane capture path, but it is **permission-gated to privileged callers**.
A normal app (or the adb `shell` user) cannot use it. No adb-grantable permission opens it — the gate
is a signature/SELinux-domain one, not an app-op, so unlike the earlier `APP_AUTO_START` /
`RECORD_AUDIO` / notification-listener grants, we can't hand it to our app without a system-signed
build or root. **On-TV live capture of video is therefore not available to our app on this TV as it
stands.**

## What was found

### 1. TCL's vendor `screencap` exposes the video plane — but denies it ✅
The stock-looking `screencap` binary is vendor-modified. `screencap -h`:
```
usage: screencap [-hp] [-d display-id] [-s sourceType] [FILENAME]
   -s: which source should cap, eg: 0 osd, 1 video, 2 osd&video, default: 2 osd&video
```
So there are three capture sources: `0` = OSD (the Android UI layer), `1` = the hardware **video**
plane, `2` = both composited.

Results on the TV, YouTube playing full-screen:
| Source | Result |
|---|---|
| `screencap -s 0` (UI) | ✅ ~8 MB PNG — the UI layer (what we already knew worked) |
| `screencap -s 1` (video) | ❌ **0 bytes**, 3/3 attempts |
| `screencap -s 2` (both) | ❌ **0 bytes** |

logcat on each denied attempt:
```
tcl-screencontrol-cap: Intercept capture : PERMISSION_DENIED or Last Not Finished
```
Repeated attempts always return 0 bytes, so it's a permanent permission denial, not a transient
"capture already in progress".

### 2. The capability lives inside SurfaceFlinger, behind a privilege gate ✅/❓
The video-capture plumbing is real and present:
- `libtclscreencap.so` (/system/lib) and `vendor.tcl.display.screencontrol@1.0.so` — a TCL
  HIDL interface (`ITclScreenControl`) that SurfaceFlinger (pid 443, `tcl-screencontrol-cap`) calls
  to intercept the video plane.
- Realtek backing libs: `librtk_videocapture.so`, `librtk_avcapture.so`, `librtk_avcaptureapi.so`,
  `librtk_kadp_vo.so` (VO = video output).
- The denial is enforced by that HIDL service (the `Intercept capture : PERMISSION_DENIED` log comes
  from `tcl-screencontrol-cap`), i.e. a vendor/SELinux-domain gate. ❓ The exact caller requirement
  (platform signature? specific vendor domain? a TCL permission?) was not fully pinned down, but the
  shell user (uid 2000) — which has more reach than an ordinary app — is denied, so an ordinary app
  will be too.

### 3. Realtek PQ / dimming devices — still inaccessible ✅
As in `screen-sync-research.md`: `/dev/vpqdev`, `/dev/vpqleddev` etc. are `system:drmrpc 0660` — not
openable by our app. These hold the real per-frame luma/colour stats and remain root/system-only.

### 4. `/dev/rtk-ai` — not probed (deliberately) ✅
World-accessible (`crw-rw-rw-`) but undocumented. Not opened: blind ioctls risk wedging the picture
pipeline on a TV in daily use. Low priority given the capture route above is the clean one and it's
gated.

## What this rules in / out

| Approach | Verdict |
|---|---|
| Ordinary app `MediaProjection` / `screencap` of video | ❌ black (known) |
| TCL vendor `screencap -s 1` video plane | ❌ permission-denied to apps/shell |
| Realtek PQ stats devices | ❌ system/root only |
| **System-signed or rooted build** calling `ITclScreenControl` | ✅ likely the capability exists — but needs root / platform signing we don't have |
| External HDMI capture (Pi + HyperHDR → our LAN streaming) | ✅ works, HDMI sources only, extra hardware |
| Current pseudo-ambient (artwork palette + audio-reactive) | ✅ already shipping; no video |

## Recommendation

1. **Don't pursue on-TV video capture further without root.** The one real path (`ITclScreenControl`)
   is privilege-gated and there's no app-op to open it. Rooting this TCL/Realtek model is out of
   scope (risky, warranty, no established method verified here).
2. **Keep the pseudo-ambient we have** (artwork/poster palette + audio-reactive brightness) as the
   "live-ish" mode — it's the best that works for built-in streaming apps without root.
3. **If true frame-accurate ambient matters**, the supported route is **external HDMI capture**
   (HDMI splitter → USB capture → Raspberry Pi running HyperHDR) feeding the strip over the LAN
   streaming protocol we already use. Covers HDMI sources (console, streaming stick) — not the TV's
   own apps.
4. **Revisit only if** the TV is ever rooted, or TCL ships a system-level ambient hook.

## Next experiment (only if pursued)
A system-signed test APK (not possible without the platform key) calling `ITclScreenControl` to
confirm `-s 1` returns frames for a privileged caller. Not actionable on an unrooted retail unit.

## Artefacts (in the research run's scratchpad, not committed)
Pulled vendor libs (`libtclscreencap.so`, `vendor.tcl.display.screencontrol@1.0.so`,
`librtk_*capture*.so`) and the UI-plane screenshots used above.
