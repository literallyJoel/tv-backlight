// The TV client API (docs/hub-protocol.md). The TV is a client like Google Home: it asks for changes with
// POST /set, which go through the same Matter state, and it hears the result on GET /events.
import http from "node:http";
import os from "node:os";

const PING_MS = 15_000;
const MAX_BODY = 4096;

// The /64 prefix of an IPv6 address, as a comparable string.
export function ipv6Prefix64(address) {
    const [head, tail = ""] = address.split("%")[0].split("::");
    const h = head ? head.split(":") : [], t = tail ? tail.split(":") : [];
    const groups = [...h, ...Array(8 - h.length - t.length).fill("0"), ...t];
    return groups.slice(0, 4).map(g => parseInt(g || "0", 16)).join(":");
}

function localIpv6Prefixes() {
    const prefixes = new Set();
    for (const addrs of Object.values(os.networkInterfaces())) {
        for (const a of addrs ?? []) if (a.family === "IPv6" && !a.internal) prefixes.add(ipv6Prefix64(a.address));
    }
    return prefixes;
}

/**
 * Whether a peer is on the local network: RFC 1918, loopback, link-local or IPv6 ULA, or a global IPv6
 * address in one of this host's own /64s (Android often picks one of those). `localPrefixes` is for tests.
 */
export function isPrivate(address, localPrefixes = localIpv6Prefixes) {
    const a = (address ?? "").replace(/^::ffff:/i, "");
    if (/^(10|127)\./.test(a) || /^192\.168\./.test(a) || /^169\.254\./.test(a) || /^172\.(1[6-9]|2\d|3[01])\./.test(a)) return true;
    if (a === "::1" || /^f[cd]/i.test(a) || /^fe[89ab]/i.test(a)) return true;
    return a.includes(":") && localPrefixes().has(ipv6Prefix64(a));
}

function reply(res, status, body) {
    const data = JSON.stringify(body);
    res.writeHead(status, { "Content-Type": "application/json", "Content-Length": Buffer.byteLength(data), "Cache-Control": "no-store" });
    res.end(data);
}

async function readJson(req) {
    let raw = "";
    for await (const part of req) { raw += part; if (raw.length > MAX_BODY) throw new Error("request too large"); }
    return raw ? JSON.parse(raw) : {};
}

/**
 * The API server. `state()` is the light as the API reports it (or null), `set(body)` applies a /set body and
 * returns false when there was nothing to set, and `status()` adds fields to GET /status.
 * Call `broadcast()` whenever the state may have changed; repeats are not sent.
 */
export function createApi({ state, set, status }) {
    const clients = new Set(); // open /events responses
    let lastSent = null;
    const sendEvent = (res, s) => res.write(`event: state\ndata: ${JSON.stringify({ state: s })}\n\n`);

    const server = http.createServer(async (req, res) => {
        if (!isPrivate(req.socket.remoteAddress)) return reply(res, 403, { ok: false, error: "private network only" });
        const path = (req.url ?? "").split("?")[0];
        try {
            if (path === "/events" && req.method === "GET") {
                res.writeHead(200, { "Content-Type": "text/event-stream", "Cache-Control": "no-store", "Connection": "keep-alive" });
                req.socket.setKeepAlive(true, PING_MS);
                clients.add(res);
                res.on("close", () => clients.delete(res));
                res.write("retry: 3000\n\n");
                sendEvent(res, state());
                return;
            }
            if (path === "/set" && req.method === "POST") {
                if (!(await set(await readJson(req)))) return reply(res, 400, { ok: false, error: "nothing to set" });
                return reply(res, 200, { ok: true });
            }
            if (path === "/status" && req.method === "GET") {
                return reply(res, 200, { ok: true, ...status(), clients: clients.size, state: state() });
            }
            return reply(res, 404, { ok: false, error: "not found" });
        } catch (e) {
            return reply(res, 400, { ok: false, error: String(e?.message ?? e) });
        }
    });
    const pinger = setInterval(() => { for (const res of clients) res.write(": ping\n\n"); }, PING_MS);

    return {
        server,
        broadcast() {
            const s = state();
            const text = JSON.stringify(s);
            if (text === lastSent) return;
            lastSent = text;
            for (const res of clients) sendEvent(res, s);
        },
        close() {
            clearInterval(pinger);
            for (const res of clients) res.end();
            server.close();
            server.closeAllConnections();
        },
    };
}
