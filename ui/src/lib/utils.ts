import type { Lang } from "./types";

export function formatNumber(n: number, lang: Lang): string {
  try {
    return new Intl.NumberFormat(lang === "ar" ? "ar" : "en").format(n);
  } catch {
    return String(n);
  }
}

/** Compact count: 12.3K / 4.5M. */
export function compactNumber(n: number | null | undefined, lang: Lang): string {
  if (n == null || Number.isNaN(n)) return "—";
  try {
    return new Intl.NumberFormat(lang === "ar" ? "ar" : "en", {
      notation: "compact",
      maximumFractionDigits: 1,
    }).format(n);
  } catch {
    return String(n);
  }
}

/** "069a79f4-44b5-…-b5e8" → "069a79f4…b5e8" (first 8 / last 4). */
export function shortUuid(id: string | null | undefined): string {
  if (!id) return "—";
  const clean = id.replace(/-/g, "");
  if (clean.length <= 12) return id;
  return `${clean.slice(0, 8)}…${clean.slice(-4)}`;
}

export function formatDate(iso: string | null | undefined, lang: Lang): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  try {
    return new Intl.DateTimeFormat(lang === "ar" ? "ar" : "en", {
      dateStyle: "medium",
    }).format(d);
  } catch {
    return d.toISOString().slice(0, 10);
  }
}

export function formatBytes(n: number | null | undefined, lang: Lang): string {
  if (n == null || Number.isNaN(n)) return "—";
  const units = lang === "ar" ? ["بايت", "ك.ب", "م.ب", "ج.ب"] : ["B", "KB", "MB", "GB"];
  let v = n;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${v.toFixed(v >= 10 || i === 0 ? 0 : 1)} ${units[i]}`;
}

export function formatMb(mb: number | null | undefined, lang: Lang): string {
  if (mb == null || Number.isNaN(mb)) return "—";
  const gb = mb / 1024;
  return lang === "ar" ? `${gb.toFixed(1)} ج.ب` : `${gb.toFixed(1)} GB`;
}

export function timeAgo(iso: string | null | undefined, lang: Lang): string {
  if (!iso) return lang === "ar" ? "أبداً" : "never";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const diff = Date.now() - d.getTime();
  const mins = Math.floor(diff / 60000);
  const rtf = new Intl.RelativeTimeFormat(lang === "ar" ? "ar" : "en", { numeric: "auto" });
  if (mins < 1) return rtf.format(0, "minute");
  if (mins < 60) return rtf.format(-mins, "minute");
  const hours = Math.floor(mins / 60);
  if (hours < 24) return rtf.format(-hours, "hour");
  const days = Math.floor(hours / 24);
  if (days < 30) return rtf.format(-days, "day");
  const months = Math.floor(days / 30);
  if (months < 12) return rtf.format(-months, "month");
  return rtf.format(-Math.floor(months / 12), "year");
}

export function greetingKey(hour: number): "morning" | "afternoon" | "evening" | "night" {
  if (hour >= 5 && hour < 12) return "morning";
  if (hour >= 12 && hour < 17) return "afternoon";
  if (hour >= 17 && hour < 21) return "evening";
  return "night";
}

/** Parse "host" or "host:port" into --server/--port game args. */
export function serverArgs(address: string): string[] {
  const a = address.trim();
  if (!a) return [];
  const idx = a.lastIndexOf(":");
  if (idx > 0 && !a.includes("]")) {
    const host = a.slice(0, idx);
    const port = Number(a.slice(idx + 1));
    if (!Number.isNaN(port) && port > 0) return ["--server", host, "--port", String(port)];
  }
  return ["--server", a];
}

export async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    try {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      const ok = document.execCommand("copy");
      document.body.removeChild(ta);
      return ok;
    } catch {
      return false;
    }
  }
}

export function stripHtml(s: string): string {
  return s
    .replace(/<[^>]*>/g, "")
    .replace(/&nbsp;/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"');
}
