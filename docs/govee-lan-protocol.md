# Govee LAN protocol notes (H618A)

Notes on the documented and undocumented Govee LAN API commands, tested against an H618A strip.
Each item is marked **✅ verified on the test hardware**, **🧪 testing**, or **📚 from sources only**.

## Test hardware

| Device | Notes |
|---|---|
| Govee H618A (RGBIC strip) | WiFi fw 2.06.02, BLE fw 3.04.37 |
| TCL G10 TV | Android 12 (SDK 31), `armeabi-v7a`, product `G10_4K_GB_NF` |

The IPs come from DHCP. The app should discover the strip itself (see Discovery) rather than hard-code the IP.

## Transport ✅

- Everything is JSON over UDP. Wrapper: `{"msg":{"cmd":"<cmd>","data":{...}}}`.
- Commands go **unicast to `<strip>:4003`**.
- Replies come back to the **sender's IP on port 4002**. You must bind UDP 4002 to receive them.
- Control commands get no reply or ack. Sending is fire-and-forget, so check the result with `devStatus`.
- "LAN Control" must be switched on for the device in the Govee Home app.

## Documented commands ✅

| cmd | data | Notes |
|---|---|---|
| `scan` | `{"account_topic":"reserve"}` | Send to multicast `239.255.255.250:4001`. Reply on 4002: `{"ip","device","sku","bleVersionHard","bleVersionSoft","wifiVersionHard","wifiVersionSoft"}` |
| `devStatus` | `{}` | Reply: `{"onOff":0/1,"brightness":0-100,"color":{"r","g","b"},"colorTemInKelvin"}`. Reports **whole-strip** state only; it does not reflect segment colours. |
| `turn` | `{"value":0/1}` | |
| `brightness` | `{"value":1-100}` | |
| `colorwc` | `{"color":{"r","g","b"},"colorTemInKelvin":0}` | Set kelvin to a non-zero value (2000–9000) for white-temperature mode. |

Verified sent from the PC (python, OpenBSD `nc`) and from the TV (toybox `nc` over adb).

## H618A summary (verified 2026-11-08)

- **15 segments.** Segment 1 is nearest the controller; segment 15 is the far end.
- `ptReal` segment colour ✅, `ptReal` segment brightness ✅, `razer` streaming with 15 zones at 20 fps ✅ (stable, smooth, no freeze).
- `devStatus` never reports per-segment or streaming state. To read the actual state, look at the strip.
- Confirmation run through `tools/govee.py` passed every step, checked by eye: three segment colour blocks in the right order, dimming of one block only, a 15-zone rainbow stream, then a clean reset with the sequence in Gotchas #2.

### Gotchas ✅
1. **Per-segment brightness is sticky.** `colorwc` and `brightness` do not reset it. Send `33 05 15 02 64 FF 7F` (100%, all 15 segments) to clear it.
2. **Exit `razer` mode before sending normal commands.** A `colorwc` sent while streaming partly applied and left a stale segment. Use this sequence: razer disable, then `colorwc`/`brightness`, then reset segment brightness.
3. **A whole-strip colour reflected off a white wall shifts the hue.** Red looks pinkish, and `226,113,29` looks yellow ("sunshine") rather than orange. Colour mapping for the app will need tuning by eye.
4. **Painting segments on top of a white base washed them out** (red looked pink). Painting onto a red base looked correct. Likely cause: the base colour mixes in until each segment is overwritten. Set a base with a full-mask segment command rather than `colorwc` when the exact colour matters.
5. When `ptReal` segment colour is sent with **all bits set**, `devStatus` reports that colour as the whole-strip colour. A partial mask leaves `devStatus` unchanged.
6. Sending is fire-and-forget over UDP. Re-send important state commands once or twice.

## Undocumented: `ptReal`, raw BLE packets over LAN ✅

```json
{"msg":{"cmd":"ptReal","data":{"command":["<base64 20-byte BLE packet>", "..."]}}}
```

- BLE packet: 19 bytes of payload (zero-padded), then a **checksum byte = XOR of bytes 0–18**. 20 bytes total.
- `command` takes an array, so several packets can go in one datagram.

### RGBIC segment colour (sub-mode `0x15`, op `0x01`) ✅
```
33 05 15 01  RR GG BB  00 00  00 00 00  MASK_LO MASK_HI  00 .. 00  XOR
             colour    kelvin  white-pt  segment bitmask (LE, bit0 = segment 1)
```
Colour-temperature variant (per Mezzle/govee-bluetooth): `33 05 15 01 FF FF FF kHi kLo R G B <mask>`.

Example (H618A): segments 2, 4, …, 14 blue = mask `0x2AAA` → `33 05 15 01 00 00 FF 00 00 00 00 00 AA 2A …`.
The colour-temperature variant (`FF FF FF kHi kLo …`) has not been tested.

### RGBIC segment brightness (op `0x02`) ✅
```
33 05 15 02  PCT  MASK_LO MASK_HI  00 .. 00  XOR
```
PCT is 0–100 (`0x64` = 100). A 2-byte mask covers all 15 segments of the H618A (`FF 7F` = all).

### Gradient toggle ✅
```
33 14 01   gradient ON  (blend between segment colours)
33 14 00   gradient OFF (hard edges between segments)
```
Verified both ways on the H618A, with three red/green/blue segment blocks. (The H6199 write-up's `33 a3 01` was not needed.)

### Scenes ✅
The scene catalogue comes from Govee's public **scene library**. No account or API key is needed:
```
GET https://app2.govee.com/appsku/v1/light-effect-libraries?sku=H618A
Header: AppVersion: 6.5.02        (without this header the server returns "service is busy")
```
Response: `data.categories[].scenes[]`. Each scene has `sceneName` and `lightEffects[]`, and each effect has `sceneCode`, `sceneType` and `scenceParam` (base64; the spelling is Govee's).
Use `lightEffects[].sceneCode` as the code. The scene-level `sceneId` is a different number.

The **H618A has 83 effects (80 scene names)** in 5 categories (Natural, Festival, Life, Emotion, Funny):
- 9 simple scenes with `sceneType` 0 and no param: Sunrise 0, Sunset 1, Movie 4, Romantic 7, Twinkle 8, Candlelight 9, Breathe 10, Energetic 16, Rainbow 22.
- 72 with `sceneType` 2 and a param; 2 with `sceneType` 1 and a param (Halloween 1173, Sweet 1170). All their codes are greater than 255.

**Simple scene:** send one packet, `33 05 04 <code lo> <code hi>`.

**Param scene:** send the decoded `scenceParam` as `a3` lines, then the activation packet, all in **one** `ptReal` command array:
```
line 0:      a3 00 01 <line count> <sceneType> <param bytes…>
line 1..n-1: a3 <n> <param bytes…>
last line:   a3 ff <param bytes…>          (ff replaces the line number)
then:        33 05 04 <code lo> <code hi>
```
Each line is chunked at 19 bytes and padded, then gets the XOR checksum. Line count = number of `a3` lines. This framing follows wez/govee2mqtt's `SetSceneCode::encode`; `tools/govee.py` reproduces its Forest test vector byte for byte.
Verified by eye on the H618A: Aurora (type 2), Candlelight (simple) and Halloween (type 1, header byte = 1).
The scene library JSON is cached in `~/.cache/tv-backlight/` and **not committed**, because it's Govee's data.

### Music mode ❌ (not found yet)
The H618A has an on-strip microphone and music profiles (Energetic, …), selectable in the Govee app. None of these candidates had any visible effect (strip showing segment blocks, sound present):
`33 05 13 00 63`, `33 05 0c 00 63` (H6199 format), `33 05 0f 00 63` (H6076 format).
The sub-mode byte differs between models (`0x0c`, `0x0f`, `0x11`, `0x13` have all been reported). Untried: `0x11`, other effect/sensitivity byte orders, and extra flag bytes.

### State read-back ❌
The strip never reports per-segment state or mode, over LAN or BLE:
- **LAN:** `ptReal` with `aa 01`, `aa 04`, `aa 05`, `aa 05 01`, `aa 05 15 01`, `aa a5 01`, `aa 06`, `aa 11` produced no reply on 4002.
- **BLE** (see below): the same queries with notifications enabled on both `2b10` and `2b11` produced no notifications, even though BLE writes do work.

The app has to keep track of what it last sent.

## BLE access (for reference) ✅
- Advertised name `Govee_<model>_<last 4 hex digits of the MAC>`. The BLE MAC is the last 6 bytes of the LAN device ID.
- Service `00010203-0405-0607-0809-0a0b0c0d1910`: write to `…2b11` (handle `char0013`) with **write-without-response**; notify on `…2b10` (`char000f`).
- Same 20-byte packets as `ptReal`. Verified: `33 01 00` / `33 01 01` (power off/on) work over BLE from the PC.
- One connection at a time: close the Govee app first. bluetoothctl needs `scan on` before `connect`. Connections sometimes abort (`le-connection-abort-by-local`); retrying works.
- A second service `02f00000-…-fe00` (chars `ff00`–`ff03`) is present; its purpose is unknown, possibly OTA.

## Undocumented: `razer`, real-time streaming (DreamView / Razer Chroma path) ✅

```json
{"msg":{"cmd":"razer","data":{"pt":"<base64 raw frame>"}}}
```
Every frame ends with an XOR of all bytes before it.

| Frame | Bytes | base64 |
|---|---|---|
| Enable streaming | `BB 00 01 B1 01 0A` | `uwABsQEK` |
| Disable streaming | `BB 00 01 B1 00 0B` | `uwABsQAL` |
| Colour frame | `BB 00 <len> B0 <stretch> <N> [R G B]×N <XOR>` | — |

- `len = 2 + 3N` (counts the stretch byte, N, and the RGB bytes). The device **silently drops** frames with a wrong `len`.
- `stretch`: `00` = one colour per segment, `01` = stretch the N colours across all LEDs.
- No keepalive is documented. Disable leaves the strip lit on its last frame; use `turn` 0 to switch it off.
- Reported elsewhere (H6609): a 15-segment strip was only stable with N ≤ 10; 14–15 zones froze it white until power-cycled.
- **On the H618A ✅:** stretch with N=3 gave a smooth RGB gradient. Per-segment with N=15 at ~20 fps for 20 s was smooth with no freeze, and frame `i` maps to segment `i+1` (controller end first). When streaming stops, the strip holds the last frame. Higher frame rates have not been tested.
- While streaming is on, normal commands only partly apply (see Gotchas). Disable streaming first.

## Tools

`tools/govee.py` implements all of the above: `status`, `seg`, `segbright`, `razer-on/off`, `frame`, `raw`, `scenes`, `scene <name>`.
Gradient: `govee.py raw 33 14 01` / `raw 33 14 00`.

## Sources
No code was copied from these projects. They are the sources for the protocol facts (byte layouts, magic values) we reimplemented. The one exception is the scene `a3` framing, which closely follows govee2mqtt's algorithm; its MIT notice is in `CREDITS.md`. All the repos still available are MIT-licensed.

- wez/govee2mqtt `src/ble.rs` (`SetSceneCode::encode`, Forest test vector) and `src/undoc_api.rs` (scene library endpoint): https://github.com/wez/govee2mqtt
- egold555/Govee-Reverse-Engineering issue #11 (scene codes): https://github.com/egold555/Govee-Reverse-Engineering/issues/11
- Galorhallen/govee-local-api issue #370 (per-model scene library): https://github.com/Galorhallen/govee-local-api/issues/370
- ihoment-hch/Govee-H6199-Reverse-Engineering (BLE packet catalogue, H6199): https://github.com/ihoment-hch/Govee-H6199-Reverse-Engineering
- teh-hippo/ha-govee-led-ble issue #343 (H6076 music `33 05 0f`): https://github.com/teh-hippo/ha-govee-led-ble/issues/343

- LeoSko/GoveeDreamView, `GoveeClient.cs` (razer framing): https://github.com/LeoSko/GoveeDreamView
- ShiroePL/GoveeDreamView (H6609 segment-count stability note): https://github.com/ShiroePL/GoveeDreamView
- Mezzle/govee-bluetooth PR #6 (0x15 RGBIC sub-mode): https://github.com/Mezzle/govee-bluetooth/pull/6
- gavin-vbmedia/govee-ha-show PR #79 (`33 05 15 01` over ptReal): https://github.com/gavin-vbmedia/govee-ha-show/pull/79
- lasswellt/govee-homeassistant PR #248 (segment mask example): https://github.com/lasswellt/govee-homeassistant/pull/248
- wez/govee2mqtt issue #105: https://github.com/wez/govee2mqtt/issues/105
