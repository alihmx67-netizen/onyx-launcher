#!/usr/bin/env node
/**
 * Build an ONYX curated mod catalog from real jar files.
 *
 * Usage:
 *   node admin/catalog.mjs --source catalog-source.json --jars ./jars \
 *     --out ./catalog-out --base-url https://cdn.example.com/jars
 *
 * Source format: an array (or { "mods": [...] }) of catalog entries with a
 * local `file` path. The script fills file_name, sha256 and size from the bytes
 * on disk; those fields are never trusted from the input.
 */
import { createHash } from "node:crypto";
import { copyFileSync, existsSync, mkdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { basename, join, resolve } from "node:path";

const ID_RE = /^[a-z][a-z0-9_-]{0,63}$/;
const MAX_SIZE = 256 * 1024 * 1024;

function die(message) {
  console.error(`catalog: ${message}`);
  process.exit(1);
}

function parseArgs(argv) {
  const args = { version: 1 };
  for (let i = 0; i < argv.length; i++) {
    const flag = argv[i];
    const value = () => {
      const v = argv[++i];
      if (v === undefined || v.startsWith("--")) die(`missing value for ${flag}`);
      return v;
    };
    switch (flag) {
      case "--source": args.source = value(); break;
      case "--jars": args.jars = value(); break;
      case "--out": args.out = value(); break;
      case "--base-url": args.baseUrl = value(); break;
      case "--version": args.version = Number(value()); break;
      case "--help":
      case "-h":
        console.log("Usage: node admin/catalog.mjs --source <json> --jars <dir> --out <dir> --base-url <url>");
        process.exit(0);
      default:
        die(`unknown argument ${flag}`);
    }
  }
  for (const name of ["source", "jars", "out", "baseUrl"]) {
    if (!args[name]) die(`--${name === "baseUrl" ? "base-url" : name} is required`);
  }
  if (!Number.isInteger(args.version) || args.version < 0 || args.version > 1) die("--version must be 0 or 1");
  return args;
}

function safeJarName(raw) {
  const name = String(raw ?? "").trim();
  if (!name.toLowerCase().endsWith(".jar")) die(`file '${name}' is not a .jar`);
  if (name.length > 160) die(`file name '${name}' is too long`);
  if (name.includes("/") || name.includes("\\") || name.includes("..") || name !== basename(name)) {
    die(`file name '${name}' must be a plain jar name without directories`);
  }
  return name;
}

function stringList(value, field) {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value) || value.some((v) => typeof v !== "string")) {
    die(`'${field}' must be an array of strings`);
  }
  return value.map((v) => v.trim()).filter(Boolean);
}

function optionalString(value, field) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") die(`'${field}' must be a string or null`);
  return value.trim() || null;
}

const args = parseArgs(process.argv.slice(2));
const sourcePath = resolve(args.source);
const jarsDir = resolve(args.jars);
const outDir = resolve(args.out);
const baseUrl = args.baseUrl.replace(/\/+$/, "");
try {
  const parsed = new URL(baseUrl);
  const loopback = ["localhost", "127.0.0.1", "::1"].includes(parsed.hostname);
  if (parsed.protocol !== "https:" && !(parsed.protocol === "http:" && loopback)) {
    die("--base-url must use HTTPS (HTTP is allowed only for localhost)");
  }
} catch {
  die(`--base-url is not a valid URL: ${args.baseUrl}`);
}

if (!existsSync(sourcePath)) die(`source file not found: ${sourcePath}`);
if (!existsSync(jarsDir) || !statSync(jarsDir).isDirectory()) die(`jar directory not found: ${jarsDir}`);

let source;
try {
  source = JSON.parse(readFileSync(sourcePath, "utf8"));
} catch (e) {
  die(`cannot read ${sourcePath}: ${e.message}`);
}
const entries = Array.isArray(source) ? source : Array.isArray(source?.mods) ? source.mods : null;
if (!entries) die("source must be an array or an object with a mods array");
if (entries.length > 500) die("a catalog may contain at most 500 mods");

mkdirSync(outDir, { recursive: true });

const ids = new Set();
const files = new Set();
const mods = [];
for (const [index, entry] of entries.entries()) {
  if (!entry || typeof entry !== "object") die(`entry ${index + 1} is not an object`);
  const id = String(entry.id ?? "").trim();
  if (!ID_RE.test(id)) die(`entry ${index + 1}: id '${id}' must match ${ID_RE}`);
  if (ids.has(id)) die(`duplicate mod id '${id}'`);
  ids.add(id);

  const name = String(entry.name ?? "").trim();
  const version = String(entry.version ?? "").trim();
  if (!name) die(`entry '${id}': name is required`);
  if (!version) die(`entry '${id}': version is required`);

  const fileName = safeJarName(entry.file_name ?? entry.file);
  if (files.has(fileName.toLowerCase())) die(`duplicate file name '${fileName}'`);
  files.add(fileName.toLowerCase());

  const jarPath = join(jarsDir, fileName);
  if (!existsSync(jarPath)) die(`entry '${id}': jar not found at ${jarPath}`);
  const size = statSync(jarPath).size;
  if (size <= 0) die(`entry '${id}': jar is empty`);
  if (size > MAX_SIZE) die(`entry '${id}': jar exceeds 256 MB`);

  const bytes = readFileSync(jarPath);
  const sha256 = createHash("sha256").update(bytes).digest("hex");
  copyFileSync(jarPath, join(outDir, fileName));

  mods.push({
    id,
    name,
    version,
    summary: String(entry.summary ?? "").trim(),
    description: String(entry.description ?? "").trim(),
    authors: stringList(entry.authors, "authors"),
    categories: stringList(entry.categories, "categories"),
    loaders: stringList(entry.loaders, "loaders"),
    game_versions: stringList(entry.game_versions, "game_versions"),
    icon_url: optionalString(entry.icon_url, "icon_url"),
    homepage: optionalString(entry.homepage, "homepage"),
    file_name: fileName,
    download_url: `${baseUrl}/${encodeURIComponent(fileName)}`,
    sha256,
    size,
  });
  console.log(`  + ${id} ${version} (${fileName}, ${size} bytes, ${sha256.slice(0, 12)}…)`);
}

const output = { version: args.version, mods };
const outputPath = join(outDir, "catalog.json");
writeFileSync(outputPath, `${JSON.stringify(output, null, 2)}\n`, "utf8");
console.log(`catalog: wrote ${mods.length} mod(s) to ${outputPath}`);
console.log(`catalog: jars copied to ${outDir}`);
console.log(`catalog: publish jars first, then catalog.json`);
