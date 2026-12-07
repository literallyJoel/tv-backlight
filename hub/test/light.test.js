import assert from "node:assert/strict";
import { test } from "node:test";
import { ColorControl } from "@matter/main/clusters/color-control";
import { fromMatter, fromSetBody, kelvinToMireds, toApiState, toMatter, whiteKelvinFor, whiteRgb } from "../light.js";

const { ColorMode } = ColorControl;

test("2700 K is the calibrated warm white", () => {
    assert.deepEqual(whiteRgb(2700), { r: 255, g: 138, b: 46 });
});

test("every white Matter can express is recognised again from its RGB", () => {
    for (const kelvin of [2000, 2203, 2703, 4000, 6494, 9009]) {
        const back = whiteKelvinFor(whiteRgb(kelvin));
        assert.ok(back, `${kelvin} K not recognised`);
        assert.deepEqual(whiteRgb(back), whiteRgb(kelvin));
    }
    assert.equal(whiteKelvinFor({ r: 0, g: 0, b: 255 }), null);
    assert.equal(whiteKelvinFor(null), null);
});

test("brightness survives the trip through Matter's 1..254 level", () => {
    for (let percent = 1; percent <= 100; percent++) {
        const update = toMatter({ onOff: true, brightness: percent, kelvin: 2700 });
        const back = fromMatter({ ...update, colorControl: { colorMode: ColorMode.ColorTemperatureMireds, ...update.colorControl } });
        assert.equal(back.brightness, percent);
    }
});

test("a colour survives the trip through Matter's hue and saturation", () => {
    const update = toMatter({ onOff: true, brightness: 50, color: { r: 255, g: 0, b: 0 } });
    assert.equal(update.colorControl.colorMode, ColorMode.CurrentHueAndCurrentSaturation);
    assert.deepEqual(fromMatter(update).color, { r: 255, g: 0, b: 0 });
});

test("a white is read from Matter as a clamped colour temperature", () => {
    const state = { onOff: { onOff: true }, levelControl: { currentLevel: 254 }, colorControl: { colorMode: ColorMode.ColorTemperatureMireds, colorTemperatureMireds: 50 } };
    assert.deepEqual(fromMatter(state), { onOff: true, brightness: 100, color: null, kelvin: 9000 });
});

test("a /set body changes only the fields it names, and kelvin wins over rgb", () => {
    assert.deepEqual(fromSetBody({}), {});
    assert.deepEqual(fromSetBody({ on: "yes", brightness: "50" }), {});
    assert.deepEqual(fromSetBody({ on: false }), { onOff: { onOff: false } });
    assert.equal(fromSetBody({ brightness: 500 }).levelControl.currentLevel, 254);
    assert.equal(fromSetBody({ brightness: -1 }).levelControl.currentLevel, 3);
    const both = fromSetBody({ rgb: 0xff0000, kelvin: 12000 }).colorControl;
    assert.equal(both.colorMode, ColorMode.ColorTemperatureMireds);
    assert.equal(both.colorTemperatureMireds, kelvinToMireds(9000));
    assert.equal(fromSetBody({ rgb: 0x0000ff }).colorControl.colorMode, ColorMode.CurrentHueAndCurrentSaturation);
});

test("the API reports a white as the RGB the strip shows", () => {
    assert.equal(toApiState(null), null);
    assert.deepEqual(toApiState({ onOff: true, brightness: 40, color: null, kelvin: 2700 }), { on: true, brightness: 40, rgb: 0xff8a2e, kelvin: 2700 });
    assert.deepEqual(toApiState({ onOff: false, brightness: 5, color: { r: 0, g: 0, b: 255 }, kelvin: null }), { on: false, brightness: 5, rgb: 0x0000ff, kelvin: 0 });
});
