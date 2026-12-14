const list = await fetch("http://127.0.0.1:9222/json/list").then((r) => r.json());
const page = list.find((t) => t.type === "page" && t.title.includes("ONYX"));
if (!page) throw new Error("no ONYX page");
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((resolve, reject) => {
  ws.addEventListener("open", resolve, { once: true });
  ws.addEventListener("error", reject, { once: true });
});
let seq = 0;
const pending = new Map();
ws.addEventListener("message", (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id);
    pending.delete(msg.id);
    if (msg.error) reject(new Error(JSON.stringify(msg.error)));
    else resolve(msg.result);
  }
});
function call(method, params = {}) {
  const id = ++seq;
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject });
    ws.send(JSON.stringify({ id, method, params }));
  });
}
async function evaluate(expression) {
  const r = await call("Runtime.evaluate", {
    expression,
    awaitPromise: true,
    returnByValue: true,
  });
  if (r.exceptionDetails) throw new Error(JSON.stringify(r.exceptionDetails));
  return r.result.value;
}

const feed = await evaluate(
  `window.__TAURI_INTERNALS__.invoke("update_feed_set", { feed_url: "https://127.0.0.1:8791/latest.json" })`,
);
console.log("feed set:", JSON.stringify(feed));

const result = await evaluate(`(async () => {
  const t0 = Date.now();
  try {
    const r = await window.__TAURI_INTERNALS__.invoke("update_check");
    return JSON.stringify({ ms: Date.now() - t0, ok: true, r });
  } catch (e) {
    return JSON.stringify({ ms: Date.now() - t0, ok: false, error: String(e) });
  }
})()`);
console.log("update_check:", result);

const cleared = await evaluate(
  `window.__TAURI_INTERNALS__.invoke("update_feed_set", { feed_url: "" })`,
);
console.log("feed cleared:", JSON.stringify(cleared));
ws.close();
