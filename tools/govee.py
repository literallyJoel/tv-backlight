#!/usr/bin/env python3
"""Minimal Govee LAN client incl. undocumented ptReal (raw BLE) and razer (streaming) commands.

Set GOVEE_IP to the light's IP address, and GOVEE_SKU to its model (e.g. H618A) for the scene commands,
in the environment or in the repo's .env.

Usage examples:
  govee.py status
  govee.py seg 255 0 0 1,2,3          # segments 1-3 red (1-based; #1 nearest the controller)
  govee.py segbright 20 4,5            # segments 4-5 at 20%
  govee.py razer-on | razer-off
  govee.py frame ff0000 00ff00 0000ff  # razer frame, one hex colour per zone
  govee.py raw 33 05 15 01 ...         # arbitrary BLE packet via ptReal (padded + checksummed)
  govee.py scenes [--refresh]          # list scenes from Govee's public library (cached)
  govee.py scene Aurora [--type=N]     # activate a library scene
"""
import base64, json, os, socket, sys, time


def _load_env(path=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".env")):
    """Reads KEY=VALUE lines from the repo's .env (see .env.example); the environment wins."""
    if os.path.exists(path):
        for line in open(path):
            key, sep, value = line.strip().partition("=")
            if sep and not key.startswith("#"):
                os.environ.setdefault(key, value.strip('"'))


_load_env()
IP = os.environ.get("GOVEE_IP", "")
SKU = os.environ.get("GOVEE_SKU", "")
CTRL_PORT, REPLY_PORT = 4003, 4002


def _send(cmd, data, ip=IP):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.sendto(json.dumps({"msg": {"cmd": cmd, "data": data}}).encode(), (ip, CTRL_PORT))
    s.close()


def status(ip=IP, timeout=3):
    r = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    r.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    r.bind(("", REPLY_PORT)); r.settimeout(timeout)
    _send("devStatus", {}, ip)
    try:
        return json.loads(r.recvfrom(4096)[0])["msg"]["data"]
    except socket.timeout:
        return None
    finally:
        r.close()


# ---------- ptReal: raw 20-byte BLE packets tunnelled over LAN ----------
def ble_packet(*payload):
    """Pad payload to 19 bytes and append XOR checksum -> 20 bytes."""
    b = bytearray(payload)
    if len(b) > 19:
        raise ValueError("BLE payload > 19 bytes")
    b += bytes(19 - len(b))
    chk = 0
    for x in b:
        chk ^= x
    return bytes(b) + bytes([chk])


def ptreal(*packets, ip=IP):
    _send("ptReal", {"command": [base64.b64encode(p).decode() for p in packets]}, ip)


def mask_bytes(segments, width=2):
    """1-based segment list -> little-endian bitmask bytes."""
    m = 0
    for s in segments:
        m |= 1 << (s - 1)
    return list(m.to_bytes(width, "little"))


def seg_color(r, g, b, segments, ip=IP, width=2):
    ptreal(ble_packet(0x33, 0x05, 0x15, 0x01, r, g, b, 0, 0, 0, 0, 0, *mask_bytes(segments, width)), ip=ip)


def seg_brightness(pct, segments, ip=IP, width=2):
    ptreal(ble_packet(0x33, 0x05, 0x15, 0x02, pct, *mask_bytes(segments, width)), ip=ip)


# ---------- scenes: Govee scene library + multi-packet upload over ptReal ----------
SCENE_LIB_URL = "https://app2.govee.com/appsku/v1/light-effect-libraries?sku={sku}"
SCENE_CACHE = "~/.cache/tv-backlight/scenes-{sku}.json"


def scene_library(sku=SKU, refresh=False):
    """Return [{name, category, code, type, param}] from Govee's public scene library (cached)."""
    import urllib.request
    path = os.path.expanduser(SCENE_CACHE.format(sku=sku))
    if refresh or not os.path.exists(path):
        req = urllib.request.Request(SCENE_LIB_URL.format(sku=sku), headers={"AppVersion": "6.5.02"})
        body = urllib.request.urlopen(req, timeout=10).read()
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(body)
    with open(path) as f:
        j = json.load(f)
    out = []
    for cat in j["data"]["categories"]:
        for s in cat["scenes"]:
            for e in s["lightEffects"]:
                out.append({"name": s["sceneName"], "category": cat.get("categoryName"),
                            "code": e["sceneCode"], "type": e.get("sceneType", 0),
                            "param": e.get("scenceParam") or ""})
    return out


def scene_packets(code, param_b64="", scene_type=2):
    """BLE packets to activate a scene.

    With a param: a3-framed upload of the decoded scenceParam
      line 0: a3 00 01 <line count> <scene type> <data...>
      line n: a3 <n> <data...>          (last line uses ff instead of n)
    each line padded to 19 bytes + XOR, then the activation packet 33 05 04 <code LE>.
    Framing algorithm per wez/govee2mqtt (MIT), see CREDITS.md.
    """
    act = ble_packet(0x33, 0x05, 0x04, code & 0xFF, code >> 8)
    if not param_b64:
        return [act]
    data = bytearray([0xA3, 0x00, 0x01, 0x00, scene_type])
    lines, last = 0, 1
    for b in base64.b64decode(param_b64):
        if len(data) % 19 == 0:
            lines += 1
            data.append(0xA3)
            last = len(data)
            data.append(lines)
        data.append(b)
    data[last] = 0xFF
    data[3] = lines + 1
    return [ble_packet(*data[i:i + 19]) for i in range(0, len(data), 19)] + [act]


def scene(name, sku=SKU, ip=IP, scene_type=None):
    matches = [s for s in scene_library(sku) if s["name"].lower() == name.lower()]
    if not matches:
        raise SystemExit(f"no scene named {name!r}")
    s = matches[0]
    ptreal(*scene_packets(s["code"], s["param"], s["type"] if scene_type is None else scene_type), ip=ip)
    return s


# ---------- razer: real-time streaming (DreamView / Razer Chroma path) ----------
def _razer(raw, ip=IP):
    _send("razer", {"pt": base64.b64encode(bytes(raw)).decode()}, ip)


def _xor(b):
    c = 0
    for x in b:
        c ^= x
    return c


def razer_enable(on=True, ip=IP):
    p = [0xBB, 0x00, 0x01, 0xB1, 0x01 if on else 0x00]
    _razer(p + [_xor(p)], ip)


def razer_frame(colors, stretch=False, ip=IP):
    """colors: list of (r,g,b). Frame: BB 00 <2+3N> B0 <stretch> <N> RGB*N <xor>."""
    rgb = [c for col in colors for c in col]
    p = [0xBB, 0x00, 2 + len(rgb), 0xB0, 1 if stretch else 0, len(colors)] + rgb
    _razer(p + [_xor(p)], ip)


def _hex(c):
    return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4))


if __name__ == "__main__":
    a = sys.argv[1:]
    if not IP:
        sys.exit("set GOVEE_IP to the light's IP address")
    if a[:1] in (["scenes"], ["scene"]) and not SKU:
        sys.exit("set GOVEE_SKU to the light's model, e.g. H618A")
    if not a or a[0] == "status":
        print(status())
    elif a[0] == "seg":
        seg_color(int(a[1]), int(a[2]), int(a[3]), [int(x) for x in a[4].split(",")])
    elif a[0] == "segbright":
        seg_brightness(int(a[1]), [int(x) for x in a[2].split(",")])
    elif a[0] == "razer-on":
        razer_enable(True)
    elif a[0] == "razer-off":
        razer_enable(False)
    elif a[0] == "frame":
        razer_frame([_hex(c) for c in a[1:]])
    elif a[0] == "scenes":
        for s in scene_library(refresh="--refresh" in a):
            print(f'{s["category"]:<10} {s["name"]:<18} code={s["code"]:<6} type={s["type"]} {"(param)" if s["param"] else ""}')
    elif a[0] == "scene":
        print(scene(" ".join(x for x in a[1:] if not x.startswith("--type=")),
                    scene_type=next((int(x[7:]) for x in a if x.startswith("--type=")), None))["name"])
    elif a[0] == "raw":
        ptreal(ble_packet(*[int(x, 16) for x in a[1:]]))
    else:
        print(__doc__)
