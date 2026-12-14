#!/usr/bin/env node
/**
 * ONYX Publisher — local, owner-only control panel for launcher updates.
 *
 * It never reads launcher accounts or user data. The only authority it has is
 * the updater private key the owner points it at, plus the output folder used
 * to stage a signed `latest.json` and installer for upload.
 *
 * Run:  node admin/server.mjs
 * Open: the URL printed in the terminal (contains a one-time token).
 */
import { createServer } from "node:http";
import { spawn } from "node:child_process";
import { createHash, randomBytes } from "node:crypto";
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { copyFile, mkdir, readFile, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, "..");
const UI = path.join(__dirname, "ui.html");
const DEFAULT_KEY = path.join(ROOT, "keys", "onyx-updater.key");
const DEFAULT_OUTPUT = path.join(ROOT, "dist", "updates");
const CONF = path.join(ROOT, "app", "src-tauri", "tauri.conf.json");
const ADMIN_CONF = path.join(__dirname, "config.json");
const NSIS_DIR = path.join(ROOT, "target", "release", "bundle", "nsis");
const PORT = Number(process.env.ONYX_PUBLISHER_PORT || 47821);
const TOKEN = randomBytes(18).toString("hex");
const MAX_BODY = 1024 * 1024;

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
};

function json(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
  });
  res.end(body);
}

function fail(res, status, message) {
  json(res, status, { ok: false, error: message });
}

function configVersion() {
  try {
    return JSON.parse(readFileSync(CONF, "utf8")).version || "2.0.0";
  } catch {
    return "2.0.0";
  }
}

const EMPTY_ADMIN_CONFIG = {
  r2: { accountId: "", bucket: "", apiToken: "", accessKeyId: "", secretAccessKey: "", publicBaseUrl: "", prefix: "public" },
  onyxApi: { baseUrl: "", apiKey: "" },
};

function readAdminConfig() {
  try {
    const raw = JSON.parse(readFileSync(ADMIN_CONF, "utf8"));
    return {
      r2: { ...EMPTY_ADMIN_CONFIG.r2, ...(raw.r2 || {}) },
      onyxApi: { ...EMPTY_ADMIN_CONFIG.onyxApi, ...(raw.onyxApi || {}) },
    };
  } catch {
    return structuredClone(EMPTY_ADMIN_CONFIG);
  }
}

function cleanValue(value, max = 2048) {
  return String(value ?? "").trim().slice(0, max);
}

function normalizeAdminConfig(body) {
  const r2 = body?.r2 || {};
  const api = body?.onyxApi || {};
  return {
    r2: {
      accountId: cleanValue(r2.accountId, 128),
      bucket: cleanValue(r2.bucket, 128),
      apiToken: cleanValue(r2.apiToken, 512),
      accessKeyId: cleanValue(r2.accessKeyId, 256),
      secretAccessKey: cleanValue(r2.secretAccessKey, 512),
      publicBaseUrl: cleanValue(r2.publicBaseUrl, 1024).replace(/\/+$/, ""),
      prefix: cleanValue(r2.prefix, 128).replace(/^\/+|\/+$/g, ""),
    },
    onyxApi: {
      baseUrl: cleanValue(api.baseUrl, 1024).replace(/\/+$/, ""),
      apiKey: cleanValue(api.apiKey, 512),
    },
  };
}

function findSigner() {
  const explicit = process.env.ONYX_TAURI_CLI_JS;
  if (explicit && existsSync(explicit)) return explicit;

  const candidates = [];
  const localAppData = process.env.LOCALAPPDATA;
  if (localAppData) {
    const npx = path.join(localAppData, "npm-cache", "_npx");
    if (existsSync(npx)) {
      for (const entry of readdirSync(npx)) {
        candidates.push(path.join(npx, entry, "node_modules", "@tauri-apps", "cli", "tauri.js"));
      }
    }
  }
  candidates.push(
    path.join(ROOT, "ui", "node_modules", "@tauri-apps", "cli", "tauri.js"),
    path.join(ROOT, "node_modules", "@tauri-apps", "cli", "tauri.js"),
  );
  return candidates.find((p) => existsSync(p)) || null;
}

function latestNsisArtifact() {
  if (!existsSync(NSIS_DIR)) return null;
  const files = readdirSync(NSIS_DIR)
    .filter((name) => name.toLowerCase().endsWith(".exe"))
    .map((name) => {
      const full = path.join(NSIS_DIR, name);
      return { path: full, mtime: statSync(full).mtimeMs };
    })
    .sort((a, b) => b.mtime - a.mtime);
  return files[0]?.path ?? null;
}

function cleanPath(value) {
  let p = String(value || "").trim();
  if ((p.startsWith('"') && p.endsWith('"')) || (p.startsWith("'") && p.endsWith("'"))) {
    p = p.slice(1, -1);
  }
  return p;
}

function validFeedBase(value) {
  let url;
  try {
    url = new URL(value);
  } catch {
    return null;
  }
  const local = url.hostname === "127.0.0.1" || url.hostname === "localhost" || url.hostname === "::1";
  if (url.protocol !== "https:" && !(url.protocol === "http:" && local)) return null;
  url.search = "";
  url.hash = "";
  return url.toString().replace(/\/+$/, "");
}

function readArtifactVersion(artifact) {
  if (process.platform !== "win32") return Promise.resolve(null);
  return new Promise((resolve) => {
    const script =
      "$p=$env:ONYX_ARTIFACT; try { $v=(Get-Item -LiteralPath $p).VersionInfo.ProductVersion; if ($v) { $v } } catch { }";
    const child = spawn("powershell.exe", ["-NoProfile", "-NonInteractive", "-Command", script], {
      env: { ...process.env, ONYX_ARTIFACT: artifact },
      windowsHide: true,
      stdio: ["ignore", "pipe", "ignore"],
    });
    let out = "";
    const timer = setTimeout(() => {
      child.kill();
      resolve(null);
    }, 10_000);
    child.stdout.on("data", (d) => (out += d.toString()));
    child.on("error", () => {
      clearTimeout(timer);
      resolve(null);
    });
    child.on("close", () => {
      clearTimeout(timer);
      resolve(out.trim() || null);
    });
  });
}

function runSigner({ signer, keyPath, password, version, artifact }) {  return new Promise((resolve) => {
    const args = [
      signer,
      "signer",
      "sign",
      "-f",
      keyPath,
      "--app-version",
      version,
      artifact,
    ];
    const child = spawn(process.execPath, args, {
      env: { ...process.env, TAURI_SIGNING_PRIVATE_KEY_PASSWORD: password },
      windowsHide: true,
      stdio: ["ignore", "pipe", "pipe"],
    });
    let out = "";
    let err = "";
    const timer = setTimeout(() => {
      child.kill();
      resolve({ ok: false, error: "The signing process timed out (60s)." });
    }, 60_000);
    child.stdout.on("data", (d) => (out += d.toString()));
    child.stderr.on("data", (d) => (err += d.toString()));
    child.on("error", (e) => {
      clearTimeout(timer);
      resolve({ ok: false, error: e.message });
    });
    child.on("close", (code) => {
      clearTimeout(timer);
      if (code === 0) resolve({ ok: true, output: out + err });
      else resolve({ ok: false, error: (err || out || `Signer exited with code ${code}`).trim() });
    });
  });
}

function sha256(buffer) {
  return createHash("sha256").update(buffer).digest("hex");
}

async function readBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY) {
        reject(new Error("Request body is too large."));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

function authorized(req, url) {
  return req.headers["x-onyx-token"] === TOKEN || url.searchParams.get("token") === TOKEN;
}

async function handleApi(req, res, url) {
  if (!authorized(req, url)) return fail(res, 401, "Invalid owner token.");

  if (req.method === "GET" && url.pathname === "/api/state") {
    return json(res, 200, {
      ok: true,
      version: configVersion(),
      platform: process.platform,
      signer: findSigner(),
      defaultKey: DEFAULT_KEY,
      keyExists: existsSync(DEFAULT_KEY),
      defaultOutput: DEFAULT_OUTPUT,
      latestArtifact: latestNsisArtifact(),
      node: process.version,
      config: readAdminConfig(),
      configPath: ADMIN_CONF,
    });
  }

  if (req.method === "GET" && url.pathname === "/api/config") {
    return json(res, 200, { ok: true, config: readAdminConfig(), path: ADMIN_CONF });
  }

  if (req.method === "POST" && url.pathname === "/api/config") {
    let body;
    try {
      body = JSON.parse(await readBody(req));
    } catch (e) {
      return fail(res, 400, `Invalid request: ${e.message}`);
    }
    const config = normalizeAdminConfig(body);
    await writeFile(ADMIN_CONF, JSON.stringify(config, null, 2) + "\n", "utf8");
    return json(res, 200, { ok: true, config, path: ADMIN_CONF });
  }

  if (req.method === "POST" && url.pathname === "/api/publish") {
    let body;
    try {
      body = JSON.parse(await readBody(req));
    } catch (e) {
      return fail(res, 400, `Invalid request: ${e.message}`);
    }

    const version = String(body.version || "").trim();
    if (!/^\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?$/.test(version)) {
      return fail(res, 400, "Version must be a semver value such as 2.0.1.");
    }
    const channel = String(body.channel || "stable").trim().toLowerCase();
    if (!/^[a-z0-9-]{1,24}$/.test(channel)) {
      return fail(res, 400, "Channel may only contain a-z, 0-9 and dashes.");
    }
    const artifact = cleanPath(body.artifactPath);
    if (!artifact || !existsSync(artifact) || !statSync(artifact).isFile()) {
      return fail(res, 400, "Choose an existing installer artifact.");
    }
    if (!artifact.toLowerCase().endsWith(".exe")) {
      return fail(res, 400, "The updater artifact must be the NSIS .exe installer.");
    }
    if (/\s/.test(artifact) && artifact.includes('"')) {
      return fail(res, 400, "Artifact path contains unsupported quotes.");
    }
    const feedBase = validFeedBase(String(body.feedBaseUrl || "").trim());
    if (!feedBase) {
      return fail(res, 400, "Feed URL must be HTTPS (HTTP is allowed only for localhost).");
    }
    const outputDir = path.resolve(cleanPath(body.outputDir) || DEFAULT_OUTPUT);
    const keyPath = path.resolve(cleanPath(body.privateKeyPath) || DEFAULT_KEY);
    if (!existsSync(keyPath)) return fail(res, 400, "Updater private key not found.");
    const password = String(body.password || "");
    if (!password) return fail(res, 400, "The updater key password is required.");
    const signer = findSigner();
    if (!signer) {
      return fail(
        res,
        500,
        "Tauri CLI not found. Run `npx @tauri-apps/cli@2 --version` once, then reopen this panel.",
      );
    }

    const notes = String(body.notes || "").trim();
    if (notes.length > 12_000) return fail(res, 400, "Release notes are too long.");

    await mkdir(outputDir, { recursive: true });
    const fileName = path.basename(artifact);
    const stagedArtifact = path.join(outputDir, fileName);

    const artifactVersion = await readArtifactVersion(artifact);
    if (artifactVersion) {
      const match = artifactVersion.match(/(\d+)\.(\d+)\.(\d+)/);
      const expected = version.split(/[-+]/)[0];
      if (match && `${match[1]}.${match[2]}.${match[3]}` !== expected) {
        return fail(
          res,
          400,
          `Artifact is version ${artifactVersion}, but the manifest says ${version}. Rebuild with the matching version first.`,
        );
      }
    }

    if (path.resolve(artifact) !== path.resolve(stagedArtifact)) {
      await copyFile(artifact, stagedArtifact);
    }
    const signed = await runSigner({ signer, keyPath, password, version, artifact: stagedArtifact });
    if (!signed.ok) return fail(res, 500, `Signing failed: ${signed.error}`);

    let signature;
    try {
      signature = (await readFile(`${stagedArtifact}.sig`, "utf8")).replace(/\s+/g, "");
    } catch {
      return fail(res, 500, "The signer finished but no .sig file was produced.");
    }
    if (!signature) return fail(res, 500, "The produced signature is empty.");

    const bytes = await readFile(stagedArtifact);
    const digest = sha256(bytes);
    const manifest = {
      version,
      notes,
      pub_date: new Date().toISOString(),
      channel,
      platforms: {
        "windows-x86_64": {
          signature,
          url: `${feedBase}/${encodeURIComponent(fileName)}`,
        },
      },
    };
    const manifestJson = JSON.stringify(manifest, null, 2) + "\n";
    await writeFile(path.join(outputDir, "latest.json"), manifestJson, "utf8");
    if (channel !== "stable") {
      await writeFile(path.join(outputDir, `latest-${channel}.json`), manifestJson, "utf8");
    }
    await writeFile(
      path.join(outputDir, "SHA256SUMS.txt"),
      `${digest}  ${fileName}\n`,
      "utf8",
    );

    return json(res, 200, {
      ok: true,
      version,
      channel,
      signature,
      sha256: digest,
      bytes: bytes.length,
      files: [
        stagedArtifact,
        `${stagedArtifact}.sig`,
        path.join(outputDir, "latest.json"),
        ...(channel !== "stable" ? [path.join(outputDir, `latest-${channel}.json`)] : []),
        path.join(outputDir, "SHA256SUMS.txt"),
      ],
      feedUrl: `${feedBase}/latest.json`,
      artifactUrl: manifest.platforms["windows-x86_64"].url,
      manifest,
    });
  }

  if (req.method === "POST" && url.pathname === "/api/verify") {
    let body;
    try {
      body = JSON.parse(await readBody(req));
    } catch (e) {
      return fail(res, 400, `Invalid request: ${e.message}`);
    }
    const feedBase = validFeedBase(String(body.feedBaseUrl || "").trim());
    if (!feedBase) return fail(res, 400, "Feed URL must be HTTPS (or localhost).");
    const feedUrl = `${feedBase}/latest.json`;
    try {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 15_000);
      const response = await fetch(feedUrl, { signal: controller.signal, cache: "no-store" });
      clearTimeout(timer);
      if (!response.ok) return fail(res, 502, `Feed answered HTTP ${response.status}.`);
      const manifest = await response.json();
      const platform = manifest?.platforms?.["windows-x86_64"];
      if (!manifest?.version || !platform?.url || !platform?.signature) {
        return fail(res, 502, "Feed is reachable but is not a valid Windows updater manifest.");
      }
      return json(res, 200, {
        ok: true,
        feedUrl,
        version: manifest.version,
        artifactUrl: platform.url,
        notes: manifest.notes ?? "",
        pubDate: manifest.pub_date ?? null,
      });
    } catch (e) {
      return fail(res, 502, `Could not verify the feed: ${e.message}`);
    }
  }

  return fail(res, 404, "Unknown API route.");
}

const server = createServer(async (req, res) => {
  const url = new URL(req.url || "/", `http://127.0.0.1:${PORT}`);
  try {
    if (url.pathname.startsWith("/api/")) return await handleApi(req, res, url);
    if (url.pathname === "/" || url.pathname === "/index.html") {
      if (!authorized(req, url)) {
        res.writeHead(401, { "content-type": "text/plain; charset=utf-8", "cache-control": "no-store" });
        res.end("ONYX Publisher: open the tokenized URL printed in the terminal.");
        return;
      }
      const html = await readFile(UI);
      res.writeHead(200, {
        "content-type": MIME[".html"],
        "cache-control": "no-store",
        "x-frame-options": "DENY",
        "x-content-type-options": "nosniff",
        "content-security-policy":
          "default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src 'self' data:; connect-src 'self'",
      });
      res.end(html);
      return;
    }
    res.writeHead(404, { "content-type": "text/plain; charset=utf-8" });
    res.end("Not found.");
  } catch (e) {
    fail(res, 500, e.message || String(e));
  }
});

server.listen(PORT, "127.0.0.1", () => {
  const url = `http://127.0.0.1:${PORT}/?token=${TOKEN}`;
  const signer = findSigner();
  console.log("");
  console.log("  ONYX Publisher — owner control panel");
  console.log("  ------------------------------------");
  console.log(`  URL:    ${url}`);
  console.log(`  Key:    ${existsSync(DEFAULT_KEY) ? DEFAULT_KEY : "NOT FOUND"}`);
  console.log(`  Signer: ${signer || "NOT FOUND — run: npx @tauri-apps/cli@2 --version"}`);
  console.log("  No launcher accounts or user data are accessible from this tool.");
  console.log("");
  if (process.platform === "win32" && !process.argv.includes("--no-open")) {
    spawn("cmd.exe", ["/c", "start", "", url], { windowsHide: true, stdio: "ignore" }).unref();
  }
});

server.on("error", (e) => {
  console.error(`ONYX Publisher could not start: ${e.message}`);
  process.exitCode = 1;
});
