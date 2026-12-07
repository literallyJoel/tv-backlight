import assert from "node:assert/strict";
import { test } from "node:test";
import { createApi, ipv6Prefix64, isPrivate } from "../api.js";

test("private and link-local addresses are local; public ones are not", () => {
    const none = () => new Set();
    for (const a of ["10.1.2.3", "127.0.0.1", "192.168.1.218", "172.16.0.1", "172.31.255.255", "169.254.1.1", "::ffff:192.168.1.5", "::1", "fd12::1", "fe80::1%wlan0"]) {
        assert.ok(isPrivate(a, none), a);
    }
    for (const a of ["8.8.8.8", "172.32.0.1", "192.169.0.1", "2001:db8::1", "", undefined]) {
        assert.ok(!isPrivate(a, none), String(a));
    }
});

test("a global IPv6 address in one of this host's /64s is local", () => {
    const mine = () => new Set([ipv6Prefix64("2a00:23c8:1:2:aaaa::1")]);
    assert.ok(isPrivate("2a00:23c8:1:2::99", mine));
    assert.ok(!isPrivate("2a00:23c8:1:3::99", mine));
});

test("ipv6Prefix64 expands :: before taking the first four groups", () => {
    assert.equal(ipv6Prefix64("2001:db8::1"), "8193:3512:0:0");
    assert.equal(ipv6Prefix64("2001:db8:0:0:1::"), "8193:3512:0:0");
    assert.equal(ipv6Prefix64("fe80::1%eth0"), "65152:0:0:0");
});

async function withApi(handlers, fn) {
    const api = createApi(handlers);
    await new Promise(resolve => api.server.listen(0, "127.0.0.1", resolve));
    const base = `http://127.0.0.1:${api.server.address().port}`;
    try { await fn(base, api); } finally { api.close(); }
}

test("POST /set passes the body on, and refuses one that sets nothing", async () => {
    const bodies = [];
    const handlers = { state: () => null, set: async b => { bodies.push(b); return "on" in b; }, status: () => ({ name: "x" }) };
    await withApi(handlers, async base => {
        const post = body => fetch(`${base}/set`, { method: "POST", body });
        assert.equal((await post('{"on":true}')).status, 200);
        assert.equal((await post("{}")).status, 400);
        assert.equal((await post("not json")).status, 400);
        assert.equal((await post("x".repeat(5000))).status, 400);
        assert.deepEqual(bodies, [{ on: true }, {}]);
        assert.equal((await fetch(`${base}/nope`)).status, 404);
    });
});

test("GET /events sends the state at once, then only changes", async () => {
    let state = { on: true, brightness: 10, rgb: 0, kelvin: 0 };
    await withApi({ state: () => state, set: async () => true, status: () => ({}) }, async (base, api) => {
        const res = await fetch(`${base}/events`);
        const reader = res.body.getReader();
        const read = async () => new TextDecoder().decode((await reader.read()).value);
        let text = "";
        while (!text.includes("brightness")) text += await read();
        assert.match(text, /event: state\ndata: {"state":{"on":true,"brightness":10,/);
        api.broadcast();
        api.broadcast(); // unchanged since the last broadcast: not sent
        state = { ...state, brightness: 20 };
        api.broadcast();
        text = "";
        while (!text.includes('"brightness":20')) text += await read();
        assert.equal(text.match(/"brightness":10/g)?.length ?? 0, 1);
        const status = await (await fetch(`${base}/status`)).json();
        assert.equal(status.clients, 1);
        await reader.cancel();
    });
});
