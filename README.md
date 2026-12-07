# tv-backlight

Control a Govee LAN light strip used as a TV backlight, from Google Home and from the TV's remote.

It has two parts:

- **The hub** (`hub/`), a small Node.js service for a Linux machine on the same network, such as a
  Raspberry Pi. It is the strip's only controller. It drives the strip over Govee's LAN API and exposes it
  to Google Home (or any Matter controller) as a colour light.
- **The TV app** (`app/`), an Android TV app that adds a light panel over whatever is playing, binds the
  remote's colour buttons to the light, and switches the light off and on with the TV. It is a thin client
  of the hub and never talks to the strip itself.

Every change goes through the hub's Matter state, so Google Home, the TV and the Govee app always agree on
what the light is doing.

```
Google Home ──Matter──┐
                      ├── hub ──Govee LAN (UDP)──► light strip
TV app ──HTTP + SSE───┘
```

## Requirements

- A Govee light with **LAN Control** turned on in the Govee app. Developed against an H618A.
- For the hub: Linux with systemd, Avahi and Node.js 22 or newer. It needs under 100 MB of memory, so a
  Raspberry Pi Zero shared with other services such as Zigbee2MQTT is enough.
- For the app: Android TV 8.0 (API 26) or newer, with network debugging (adb) turned on.
- To build the app: JDK 17 and the Android SDK (platform 34, build-tools 34.0.0).

## Configuration

Nothing about a particular network is built in. Settings come from two gitignored files:

| File | Where | Read by | Example |
|---|---|---|---|
| `.env` | repo root, on your computer | `tools/*.sh`, `tools/govee.py`, `hub/deploy.sh` | [.env.example](.env.example) |
| `hub.env` | next to the hub, on the hub machine | `hub/install.sh` and the hub service | [hub/hub.env.example](hub/hub.env.example) |

Variables already set in the environment take precedence over `.env`.

## Hub

`hub/govee-matter.js` is the service. `hub/light.js` converts between Matter attributes, the strip's
state and the TV API. `hub/api.js` serves the TV API, described in
[docs/hub-protocol.md](docs/hub-protocol.md).

### Install and update

On the hub machine, put a copy of `hub/` in a directory, create `hub.env` there from `hub.env.example`
and set at least `GOVEE_IP`. Then, as the user the service should run as:

```sh
./install.sh
journalctl -u govee-matter | grep PAIRING   # the code to add the light in Google Home
```

`install.sh` installs the npm dependencies when the lockfile has changed. It writes the systemd unit
from `govee-matter.service` and the DNS-SD record from `tv-backlight-hub.service`, then restarts the
service. It asks for sudo.

From your computer, `hub/deploy.sh` copies the hub to `$HUB:$HUB_DIR` over SSH and runs `install.sh`
there. The defaults are `zigpi` and `govee-matter`.

The hub listens on port 5540 (Matter), on `HUB_PORT` (the TV API, 8738 by default) and on UDP 4002 for the
light's replies. Matter pairing data is kept in `storage/` next to the hub, so keep that directory
across updates.

### Tests

```sh
cd hub && npm ci && npm test
```

## TV app

### What it does

- **Light panel**, a sheet down the right of the screen. It shows the light's name and status and a
  brightness pill: up/down changes brightness (faster when held) and OK turns the light on or off.
  It also has tiles for power, "With TV" and the sleep timer (Off/15/30/60/90 min), and white and colour
  swatches. Back closes it, and it closes itself after 15 s with no key presses. The layout is in
  [docs/design/panel.md](docs/design/panel.md).
- **Remote buttons**, which work in every app through an accessibility service. The defaults are:
  - red turns the light on or off;
  - green opens the panel;
  - yellow cycles brightness (100 → 60 → 30 → 10);
  - blue makes it brighter (hold for dimmer).

  Settings → Remote buttons changes them.
- **Power sync**. When the TV goes to standby the light is switched off. When the TV wakes the light is
  switched on again, but only if the TV switched it off.
- **Sleep timer**, which switches the light off when it runs out. Standby or restarting the service cancels it.
- **Settings** (the launcher icon): hub connection, remote buttons, power sync, updates and version.

The app finds the hub through DNS-SD (`_tvbacklight-hub._tcp`). Without a hub the panel says "Hub not
connected". On a debug build you can give a fixed address instead:

```sh
adb shell am broadcast -a io.github.literallyjoel.tvbacklight.ACTION --es hub_address 192.168.1.20:8738
adb shell am broadcast -a io.github.literallyjoel.tvbacklight.ACTION --es hub_address ''   # back to discovery
```

### Build and install

```sh
./gradlew testDebugUnitTest assembleDebug
tools/install-tv.sh   # installs on the TV at $TV
```

`install-tv.sh` builds and installs the debug APK, keeping the app's settings. It also:

- turns on the accessibility service, because Android TV hides that switch for sideloaded apps;
- grants the app-op that lets in-app updates install;
- runs `tools/platforms/<manufacturer>.sh` if the TV's manufacturer has one. TCL firmware, for example,
  needs `APP_AUTO_START`.

`versionCode` is the number of commits (`git rev-list --count HEAD`), and `versionName` comes from
`git describe --tags --always --dirty`. The updater only offers a higher `versionCode`, so history on
`main` must only grow.

### Theme

The colours and fonts come from the Bandstand design system: `app/src/main/java/bandstand/`,
`app/src/main/res/values*/bandstand_colors.xml` and `app/src/main/assets/bandstand/`. These files are
generated, so don't edit them. To update them, run `tools/sync-theme.sh` with a Bandstand Android build.

## Releases and in-app updates

The app updates itself from the GitHub releases of the repository named in `update/UpdateSource.kt`.
If you fork the project, change it there.

### Signing

A release must be signed with the same key as the app already on the TV. Otherwise it won't install over
the app, and uninstalling first deletes the app's settings. Debug builds use your debug keystore, so run
this once to make release builds use the same key:

```sh
tools/setup-signing.sh
```

It copies `~/.android/debug.keystore` to `~/.config/tv-backlight/signing.jks` and writes the gitignored
`keystore.properties`. The variables `TVB_KEYSTORE`, `TVB_KEYSTORE_PASSWORD`, `TVB_KEY_ALIAS` and
`TVB_KEY_PASSWORD` override that file. Back the keystore up. A release build without a keystore fails
rather than falling back to the debug key.

### Publishing

```sh
tools/release.sh --dry-run   # tests, signed release build and checksum; prints the gh command
tools/release.sh             # the same, then creates the GitHub release
```

It needs a clean tree, the commit pushed to a remote branch, and `gh` logged in. The release is tagged
`v<versionName>`, so tag a version such as `v0.3.0` first for readable tags.

On the TV, **Settings → Updates** checks for and installs updates, and a background check runs about
once a day. The app checks the APK's SHA-256 against the release before handing it to the package
installer, and the TV asks you to confirm the install.

If the repository is private, give the updater a read-only GitHub token from a debug build:

```sh
adb shell am broadcast -a io.github.literallyjoel.tvbacklight.ACTION --es update_token '<token>'
adb shell am broadcast -a io.github.literallyjoel.tvbacklight.ACTION --es update_token ''   # clears it
```

The token is kept in the app's private preferences and is never logged. The code for it is marked
`TEMP(private-repo)`.

## Other tools and docs

- [docs/govee-lan-protocol.md](docs/govee-lan-protocol.md): the Govee LAN API, including undocumented commands.
- `tools/govee.py`: a command-line client for the light. `tools/ble_send.sh` sends it raw BLE packets with
  `bluetoothctl`.
- `docs/realtime-colour-research.md`, `docs/screen-sync-research.md` and `docs/video-capture-paths.md`:
  research into matching the light to what's on screen.

## CI

Every pull request to `main` runs four checks, and all four must pass before it can merge:

- **App tests:** the app's unit tests. The test report is kept as an artifact.
- **App build:** the debug build. The APK is kept as an artifact.
- **Hub tests:** the hub's tests.
- **ShellCheck:** [ShellCheck](https://www.shellcheck.net) on every shell script.

`main` takes changes only through pull requests, with an approving review from a code owner (`.github/CODEOWNERS`).

## License

MIT, see [LICENSE](LICENSE). Third-party credits are in [CREDITS.md](CREDITS.md).
