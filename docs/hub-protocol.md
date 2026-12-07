# TV ↔ hub protocol

The hub (`hub/govee-matter.js`, on the Raspberry Pi "zigpi") is the **only** controller of the backlight.
It is the Matter device that Google Home uses, and the TV app is a client of it in the same way:

- **Google Home → light:** a Matter command changes the hub's Matter state, and the hub sends it to the strip.
- **TV → light:** `POST /set` changes the same Matter state, so Google Home sees it at once, and the hub
  sends it to the strip. The TV never talks to the strip itself.
- **Anything else → light** (the Govee app, the strip's own button): the hub polls the strip every 10 s and
  copies changes into Matter.
- **Everyone ← light:** Google Home follows the Matter state, and the TV follows `GET /events`.

Because there is one owner, the TV's controls, its standby on/off and Google Home can never disagree.

## Transport

HTTP/1.1 on port **8738** of the hub. There are no tokens: the API controls only the same light that the
Govee LAN API already exposes to the network without authentication. The hub accepts private-network
clients only (RFC 1918, loopback, link-local, IPv6 ULA), and rejects anything else with 403.

Discovery: the hub's host advertises the DNS-SD service `_tvbacklight-hub._tcp` through the avahi service
file `hub/tv-backlight-hub.service`. The TV resolves it with `NsdManager`. A manually set address overrides
discovery.

## State

| field        | type    | meaning |
|--------------|---------|---------|
| `on`         | boolean | power |
| `brightness` | int     | 1..100; kept while off, so it is the level the light comes back at |
| `rgb`        | int     | 0xRRGGBB on the strip; for a white, the calibrated RGB the strip shows |
| `kelvin`     | int     | colour temperature while showing a white, else 0 (values come via mireds, e.g. 2703) |

## Endpoints

### `GET /events`: Server-Sent Events

Any number of clients. Straight after connecting, and whenever the state changes:

    event: state
    data: {"state": <state or null>}

`state` is null until the hub has heard from the strip. A comment line `: ping` is sent every 15 s. A client
should reconnect if it hears nothing for 40 s.

### `POST /set`

Body: any of `{"on": bool, "brightness": 1..100, "rgb": int, "kelvin": int}`. Missing fields stay as they are.
`kelvin` (2000..9000) wins over `rgb`. A colour sets hue and saturation only: brightness is separate, as in
Google Home. Changing brightness while off doesn't turn the light on.

Replies `{"ok": true}` once the change is in the Matter state. The strip follows about 150 ms later, and the
resulting state arrives on `/events`. An empty or invalid body gets 400 `{"ok": false, "error": "..."}`.

### `GET /status`

`{"ok": true, "name": "TV Backlight", "host": "zigpi", "commissioned": bool, "clients": int, "state": <state or null>}`
