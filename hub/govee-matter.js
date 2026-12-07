// Exposes a Govee LAN-controlled light to Matter (Google Home) as an extended colour light.
// Matter -> Govee: attribute changes are coalesced and the latest state is sent over UDP.
// Govee -> Matter: devStatus is polled, so changes from the Govee app show up in Google Home.
// TV -> hub: the TV app changes the light through the same Matter state (POST /set) and follows it on
// GET /events, so this process is the light's only controller. Protocol: docs/hub-protocol.md.
import dgram from "node:dgram";
import os from "node:os";
import { Endpoint, ServerNode, VendorId } from "@matter/main";
import { ColorControl } from "@matter/main/clusters/color-control";
import { ExtendedColorLightDevice, ExtendedColorLightRequirements } from "@matter/main/devices/extended-color-light";
import { createApi } from "./api.js";
import { fromMatter, fromSetBody, kelvinToMireds, KELVIN_MAX, KELVIN_MIN, sameRgb, toApiState, toMatter, whiteKelvinFor, whiteRgb } from "./light.js";

const GOVEE_IP = process.env.GOVEE_IP;
if (!GOVEE_IP) throw new Error("set GOVEE_IP to the light's IP address (see hub.env.example)");
const NAME = process.env.GOVEE_NAME ?? "TV Backlight";
const HUB_PORT = Number(process.env.HUB_PORT ?? 8738);
const POLL_MS = 10_000;
const SEND_DELAY_MS = 150;  // Matter changes arriving within this window go to the strip as one
const SETTLE_MS = 1_000;    // a poll this soon after a send may still report the old state

// ---- Govee LAN API (docs/govee-lan-protocol.md) ----------------------------
const sock = dgram.createSocket({ type: "udp4", reuseAddr: true });
let statusWaiter = null;
sock.on("message", buf => {
    try {
        const msg = JSON.parse(buf.toString()).msg;
        if (msg?.cmd === "devStatus") statusWaiter?.(msg.data);
    } catch { /* not a Govee reply */ }
});
await new Promise(resolve => sock.bind(4002, resolve));
const govee = (cmd, data) => sock.send(JSON.stringify({ msg: { cmd, data } }), 4003, GOVEE_IP);
function goveeStatus() {
    return new Promise(resolve => {
        const timer = setTimeout(() => { statusWaiter = null; resolve(null); }, 2000);
        statusWaiter = data => { clearTimeout(timer); statusWaiter = null; resolve(data); };
        govee("devStatus", {});
    });
}

// ---- Matter device -------------------------------------------------------
const ColorControlServer = ExtendedColorLightRequirements.ColorControlServer.with("HueSaturation", "Xy", "ColorTemperature");
const LightDevice = ExtendedColorLightDevice.with(ColorControlServer);

const server = await ServerNode.create({
    id: "govee-matter",
    network: { port: 5540 },
    commissioning: { passcode: 97563836, discriminator: 2521 },
    productDescription: { name: NAME, deviceType: LightDevice.deviceType },
    basicInformation: {
        vendorName: "zigpi", vendorId: VendorId(0xfff1), nodeLabel: NAME,
        productName: "Govee bridge", productLabel: NAME, productId: 0x8000,
        serialNumber: "zigpi-govee-1", uniqueId: "zigpi-govee-1",
    },
});

const light = new Endpoint(LightDevice, {
    id: "govee",
    colorControl: {
        colorTempPhysicalMinMireds: kelvinToMireds(KELVIN_MAX),
        colorTempPhysicalMaxMireds: kelvinToMireds(KELVIN_MIN),
        coupleColorTempToLevelMinMireds: kelvinToMireds(KELVIN_MAX),
        startUpColorTemperatureMireds: null,
        colorTemperatureMireds: kelvinToMireds(2700),
        colorMode: ColorControl.ColorMode.ColorTemperatureMireds,
        enhancedColorMode: ColorControl.EnhancedColorMode.ColorTemperatureMireds,
        currentHue: 0,
        currentSaturation: 0,
        currentX: 0x616b,
        currentY: 0x607d,
    },
});
await server.add(light);

// ---- Matter <-> strip ----------------------------------------------------
let sent = null;          // the strip's state as last sent or polled (light.js's form, plus wireColor for a white)
let lastSendAt = 0;
let syncingFromGovee = false;
let pending = null;

// Sends the change Matter wants (from Google Home or the TV), relative to what the strip is known to show.
function scheduleSend() {
    if (syncingFromGovee || pending) return;
    pending = setTimeout(() => {
        pending = null;
        const w = fromMatter(light.state);
        const prev = sent ?? {};
        const delta = {};
        if (w.onOff !== prev.onOff) delta.on = w.onOff;
        if (w.onOff) {
            if (w.brightness !== prev.brightness) delta.brightness = w.brightness;
            if (w.kelvin && w.kelvin !== prev.kelvin) {
                w.wireColor = whiteRgb(w.kelvin);
                delta.rgb = w.wireColor;
            } else if (w.color && !sameRgb(w.color, prev.color)) {
                delta.rgb = w.color;
            }
        }
        // While off nothing but power is sent, so the strip keeps its last brightness and colour.
        sent = w.onOff ? { ...prev, ...w } : { ...prev, onOff: false };
        if (Object.keys(delta).length) sendToGovee(delta);
        api.broadcast();
    }, SEND_DELAY_MS);
}
for (const ev of [
    light.events.onOff.onOff$Changed,
    light.events.levelControl.currentLevel$Changed,
    light.events.colorControl.colorMode$Changed,
    light.events.colorControl.currentHue$Changed,
    light.events.colorControl.currentSaturation$Changed,
    light.events.colorControl.currentX$Changed,
    light.events.colorControl.currentY$Changed,
    light.events.colorControl.colorTemperatureMireds$Changed,
]) ev.on(scheduleSend);

function sendToGovee(delta) {
    lastSendAt = Date.now();
    if (delta.on !== undefined) govee("turn", { value: delta.on ? 1 : 0 });
    if (delta.brightness !== undefined) govee("brightness", { value: delta.brightness });
    if (delta.rgb) govee("colorwc", { color: delta.rgb, colorTemInKelvin: 0 });
    console.log("-> govee", JSON.stringify(delta));
}

// Copies a state the strip reports (e.g. after the Govee app changed it) into Matter, without sending
// anything back to the strip. `color` is {r,g,b}; `reportedKelvin` is the strip's own white, or 0.
async function adopt(onOff, brightness, color, reportedKelvin) {
    const prev = sent ?? {};
    // A white we sent as RGB reads back as that RGB; keep treating it as the colour temperature.
    const ourWhite = !reportedKelvin && prev.kelvin && sameRgb(color, prev.wireColor);
    // After a restart nothing is remembered, so also recognise any of our calibrated whites.
    const knownWhite = !reportedKelvin && !ourWhite ? whiteKelvinFor(color) : null;
    const kelvin = ourWhite ? prev.kelvin : (reportedKelvin || knownWhite);
    const state = { onOff, brightness, color: kelvin ? null : color, kelvin, wireColor: ourWhite ? prev.wireColor : knownWhite ? color : undefined };
    const same = state.onOff === prev.onOff && (!state.onOff || (state.brightness === prev.brightness
        && state.kelvin === prev.kelvin && JSON.stringify(state.color) === JSON.stringify(prev.color)));
    if (same) return;
    sent = state;
    syncingFromGovee = true;
    try { await light.set(toMatter(state)); } finally { syncingFromGovee = false; }
    console.log("<- govee", JSON.stringify(state));
    api.broadcast();
}

async function pollGovee() {
    const startedAt = Date.now();
    const s = await goveeStatus();
    // A reply to a poll sent around a command may still show the old state, and would undo the command.
    if (!s || pending || lastSendAt > startedAt - SETTLE_MS) return;
    await adopt(!!s.onOff, Math.max(1, s.brightness), s.color, s.colorTemInKelvin || 0);
}

// ---- TV client API (api.js) ------------------------------------------------
const api = createApi({
    state: () => toApiState(sent),
    async set(body) {
        const update = fromSetBody(body);
        if (!Object.keys(update).length) return false;
        await light.set(update);
        return true;
    },
    status: () => ({ name: NAME, host: os.hostname(), commissioned: !!server.state.commissioning.commissioned }),
});

await server.start();
await pollGovee();
const poller = setInterval(() => pollGovee().catch(e => console.error("poll failed", e)), POLL_MS);
// matter.js shuts the node down on SIGTERM; release everything else too, or the open sockets and timers
// keep Node alive until systemd kills it (90 s later).
process.once("SIGTERM", () => {
    clearInterval(poller);
    api.close();
    sock.close();
    setTimeout(() => process.exit(0), 10_000).unref();
});
api.server.listen(HUB_PORT, "::", () => console.log(`TV hub API on port ${HUB_PORT}`));

if (!server.state.commissioning.commissioned) {
    const codes = server.state.commissioning.pairingCodes;
    console.log(`PAIRING manual code: ${codes.manualPairingCode}`);
    console.log(`PAIRING QR: ${codes.qrPairingCode}`);
}
