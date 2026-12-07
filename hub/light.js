// The light's state in its three forms, and the pure conversions between them:
//  - Matter attributes (what Google Home and the TV change),
//  - the hub's own view of the strip, `{ onOff, brightness: 1..100, color: {r,g,b} | null, kelvin | null }`,
//  - the TV API's `/set` body and state (docs/hub-protocol.md).
import { ColorControl } from "@matter/main/clusters/color-control";
import { hsvToRgb, rgbToHsv, xyToRgb } from "@matter/main/behaviors/color-control";

export const KELVIN_MIN = 2000, KELVIN_MAX = 9000;
const { ColorMode } = ColorControl;

export const kelvinToMireds = k => Math.round(1_000_000 / k);
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
const percentToLevel = p => clamp(Math.round((clamp(p, 1, 100) / 100) * 254), 1, 254);
const levelToPercent = level => Math.max(1, Math.round((level / 254) * 100));
export const sameRgb = (a, b) => !!a && !!b && a.r === b.r && a.g === b.g && a.b === b.b;

// The strip's own colour-temperature mode looks much cooler than real warm-white LEDs,
// so whites are sent as RGB: a blackbody approximation, white-balanced for this strip.
// Calibrated by eye against warm-white bulbs: 2700K looks right as RGB(255, 138, 46).
const CAL_KELVIN = 2700, CAL_RGB = [255, 138, 46];
function blackbody(kelvin) {
    const t = kelvin / 100;
    const r = t <= 66 ? 255 : 329.698727446 * Math.pow(t - 60, -0.1332047592);
    const g = t <= 66 ? 99.4708025861 * Math.log(t) - 161.1195681661 : 288.1221695283 * Math.pow(t - 60, -0.0755148492);
    const b = t >= 66 ? 255 : t <= 19 ? 0 : 138.5177312231 * Math.log(t - 10) - 305.0447927307;
    return [r, g, b].map(v => clamp(v, 0, 255));
}
const GAINS = blackbody(CAL_KELVIN).map((v, i) => CAL_RGB[i] / v);

/** The calibrated RGB the strip shows for a white of `kelvin`. */
export function whiteRgb(kelvin) {
    const rgb = blackbody(kelvin).map((v, i) => v * GAINS[i]);
    const max = Math.max(...rgb);
    const [r, g, b] = rgb.map(v => Math.round((v / max) * 255));
    return { r, g, b };
}

/** The colour temperature (as Matter can express it, in whole mireds) whose calibrated white is exactly `color`, or null. */
export function whiteKelvinFor(color) {
    if (!color) return null;
    for (let m = kelvinToMireds(KELVIN_MAX); m <= kelvinToMireds(KELVIN_MIN); m++) {
        const k = Math.round(1_000_000 / m);
        if (sameRgb(whiteRgb(k), color)) return k;
    }
    return null;
}

const hueSaturation = ({ r, g, b }) => {
    const [h, s] = rgbToHsv(r / 255, g / 255, b / 255);
    return { colorMode: ColorMode.CurrentHueAndCurrentSaturation, enhancedColorMode: ColorMode.CurrentHueAndCurrentSaturation, currentHue: Math.round((h / 360) * 254) % 255, currentSaturation: Math.round(s * 254) };
};
const temperature = kelvin => ({
    colorMode: ColorMode.ColorTemperatureMireds, enhancedColorMode: ColorMode.ColorTemperatureMireds,
    colorTemperatureMireds: kelvinToMireds(clamp(Math.round(kelvin), KELVIN_MIN, KELVIN_MAX)),
});

/** The light that Matter's state describes: `state` holds the endpoint's onOff, levelControl and colorControl. */
export function fromMatter({ onOff, levelControl, colorControl: cc }) {
    const brightness = levelToPercent(levelControl.currentLevel ?? 254);
    if (cc.colorMode === ColorMode.ColorTemperatureMireds) {
        return { onOff: onOff.onOff, brightness, color: null, kelvin: clamp(Math.round(1_000_000 / cc.colorTemperatureMireds), KELVIN_MIN, KELVIN_MAX) };
    }
    const rgb = cc.colorMode === ColorMode.CurrentXAndCurrentY
        ? xyToRgb(cc.currentX / 65536, cc.currentY / 65536)
        : hsvToRgb((cc.currentHue * 360) / 254, cc.currentSaturation / 254, 1);
    const max = Math.max(...rgb) || 1; // full-intensity colour; brightness is separate
    const [r, g, b] = rgb.map(v => Math.round((v / max) * 255));
    return { onOff: onOff.onOff, brightness, color: { r, g, b }, kelvin: null };
}

/** The Matter update that shows `light` (a white when it has a kelvin, else its colour). */
export function toMatter({ onOff, brightness, color, kelvin }) {
    const update = { onOff: { onOff }, levelControl: { currentLevel: percentToLevel(brightness) } };
    if (kelvin) update.colorControl = temperature(kelvin);
    else if (color) update.colorControl = hueSaturation(color);
    return update;
}

/** A `/set` body as a Matter update. Fields left out are unchanged; `kelvin` wins over `rgb`. */
export function fromSetBody(body) {
    const update = {};
    if (typeof body.on === "boolean") update.onOff = { onOff: body.on };
    if (Number.isFinite(body.brightness)) update.levelControl = { currentLevel: percentToLevel(body.brightness) };
    if (Number.isFinite(body.kelvin) && body.kelvin > 0) update.colorControl = temperature(body.kelvin);
    else if (Number.isInteger(body.rgb)) update.colorControl = hueSaturation({ r: (body.rgb >> 16) & 255, g: (body.rgb >> 8) & 255, b: body.rgb & 255 });
    return update;
}

/** The state the TV API reports for `light`, or null before anything is known. */
export function toApiState(light) {
    if (!light || light.onOff === undefined) return null;
    const { r, g, b } = light.kelvin ? (light.wireColor ?? whiteRgb(light.kelvin)) : (light.color ?? { r: 255, g: 255, b: 255 });
    return { on: !!light.onOff, brightness: light.brightness ?? 100, rgb: (r << 16) | (g << 8) | b, kelvin: light.kelvin ?? 0 };
}
