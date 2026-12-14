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
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

await evaluate('window.location.hash = "#/home"');
await sleep(1800);
const home = await evaluate("document.body.innerText");
console.log("---- HOME ----");
console.log(home);

const instances = await evaluate('window.__TAURI_INTERNALS__.invoke("instances_list")');
const arr = Array.isArray(instances) ? instances : instances?.instances ?? instances?.items ?? [];
console.log("---- INSTANCES ----");
for (const i of arr) console.log(i.id, "|", i.name, "|", i.mc_version, "|", i.loader);
const target = arr.find((i) => String(i.name).toLowerCase().includes("onexanetave"));
if (!target) throw new Error("onexanetave not found");
console.log("---- LAUNCH ----", target.id);
const result = await evaluate(
  `window.__TAURI_INTERNALS__.invoke("launch_instance", { id: ${JSON.stringify(target.id)} })`,
);
console.log("launch result:", JSON.stringify(result));
ws.close();
