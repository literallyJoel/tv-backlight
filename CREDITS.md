# Credits

The undocumented Govee LAN commands (`ptReal`, `razer`, scenes, gradient) were reimplemented from protocol details that these community reverse-engineering projects published. Thanks to their authors.

No source files were copied. The one close adaptation is the scene `a3` line-framing algorithm in `tools/govee.py` (`scene_packets`), which follows govee2mqtt's `SetSceneCode::encode`; its licence notice is reproduced below.

| Project | Used for | License |
|---|---|---|
| [wez/govee2mqtt](https://github.com/wez/govee2mqtt), © 2024-Present Wez Furlong | Scene `a3` framing algorithm and test vector; scene library endpoint and `AppVersion` header; `ptReal` segment discussion | MIT |
| [LeoSko/GoveeDreamView](https://github.com/LeoSko/GoveeDreamView), © 2026 LeoSko | `razer` enable/disable packets and colour-frame layout (`BB 00 <len> B0 …`, XOR checksum) | MIT |
| [Mezzle/govee-bluetooth](https://github.com/Mezzle/govee-bluetooth) | RGBIC `0x15` sub-mode packet layout | MIT |
| [gavin-vbmedia/govee-ha-show](https://github.com/gavin-vbmedia/govee-ha-show) | `33 05 15 01` segment colour sent via `ptReal` | MIT |
| [lasswellt/govee-homeassistant](https://github.com/lasswellt/govee-homeassistant) | Segment bitmask examples | MIT |
| [teh-hippo/ha-govee-led-ble](https://github.com/teh-hippo/ha-govee-led-ble) | H6076 music-mode format (`33 05 0f`), tried as a candidate | MIT |
| [Galorhallen/govee-local-api](https://github.com/Galorhallen/govee-local-api) | Per-model scene library approach (issue #370) | Apache-2.0 |
| [egold555/Govee-Reverse-Engineering](https://github.com/egold555/Govee-Reverse-Engineering) | Scene-code discussion (issue #11); facts only | none stated |
| [ihoment-hch/Govee-H6199-Reverse-Engineering](https://github.com/ihoment-hch/Govee-H6199-Reverse-Engineering) | BLE packet catalogue (H6199); facts only | none stated |
| ShiroePL/GoveeDreamView | Note on stability with more than 10 razer zones (repo no longer public) | n/a |

If any of their code is copied in later, include that project's copyright and licence text alongside it. Don't copy code from the projects with no stated licence.

## Third-party data
The scene catalogue is fetched at runtime from Govee's public scene library and cached locally (`~/.cache/tv-backlight/`). It is Govee's data and is not committed to this repo.

## Fonts

The Bandstand theme bundles two typefaces in `app/src/main/assets/bandstand/` (licence text in `OFL.txt` beside them), both under the SIL Open Font License 1.1:

| Font | Copyright | License |
|---|---|---|
| [Space Grotesk](https://github.com/floriankarsten/space-grotesk) | © 2020 The Space Grotesk Project Authors | SIL OFL 1.1 |
| [Space Mono](https://github.com/googlefonts/spacemono) | © 2016 The Space Mono Project Authors | SIL OFL 1.1 |

## Hub dependencies

The hub uses [matter.js](https://github.com/matter-js/matter.js) (Apache-2.0), installed from npm and not
included in this repository.

---

### wez/govee2mqtt licence

```
MIT License

Copyright (c) 2024-Present Wez Furlong

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
