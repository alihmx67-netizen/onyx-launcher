import { create } from "zustand";
import { tFor } from "../i18n";
import type { DictKey } from "../i18n";
import { api, isTauri } from "../lib/api";
import { errMsg } from "../lib/hooks";
import type { DownloadProgress } from "../lib/types";
import { useSettings } from "./settings";
import { useToasts } from "./toasts";

/**
 * Game session + launch overlay.
 *
 * One module-level listener feeds this store from the real Tauri events
 * (`game-event`, `download-progress`) so the overlay, the Play page and the
 * home page always show the same truth.
 */

export type LaunchPhase = "idle" | "preparing" | "starting" | "running" | "cancelling" | "cancelled" | "failed";
export type SessionStatus = "idle" | "launching" | "running" | "exited" | "crashed";

export const MAX_LOG_LINES = 500;

interface GameStore {
  phase: LaunchPhase;
  /** overlay is mounted */
  shown: boolean;
  /** overlay is fading out */
  closing: boolean;
  instanceId: string | null;
  instanceName: string;
  statusKey: DictKey;
  detail: string | null;
  error: string | null;
  /** 0..100, or null while the total size is unknown (indeterminate bar). */
  progress: number | null;
  session: SessionStatus;
  lines: string[];
  exitCode: number | null;
  crashReason: string | null;
  launch: (instanceId: string, instanceName: string, accountId?: string | null) => Promise<void>;
  cancel: () => Promise<void>;
  dismiss: () => void;
  clearLog: () => void;
  resetSession: () => void;
}

let hideTimer: number | null = null;
let closeTimer: number | null = null;
let startedResolver: (() => void) | null = null;
let launchToken: { cancelled: boolean } | null = null;
let lastDownloadAt = 0;
let flushTimer: number | null = null;
let downloads: Record<string, { d: number; t: number | null; fin: boolean }> = {};

function pushLine(lines: string[], line: string): string[] {
  return [...lines.slice(-(MAX_LOG_LINES - 1)), line];
}

function hideAfter(ms: number): void {
  if (hideTimer != null) window.clearTimeout(hideTimer);
  hideTimer = window.setTimeout(() => useGame.getState().dismiss(), ms);
}

function waitForStarted(ms: number): Promise<void> {
  if (useGame.getState().session === "running") return Promise.resolve();
  return new Promise((resolve) => {
    const timer = window.setTimeout(() => {
      startedResolver = null;
      resolve();
    }, ms);
    startedResolver = () => {
      window.clearTimeout(timer);
      resolve();
    };
  });
}

function finishCancelled(): void {
  useGame.setState({ phase: "cancelled", statusKey: "launch.status_cancelled", detail: null, session: "idle" });
  hideAfter(1400);
}

/** Aggregate per-file download snapshots into one percentage. */
function recomputeProgress(): void {
  let done = 0;
  let total = 0;
  let unknown = 0;
  for (const f of Object.values(downloads)) {
    done += f.d;
    if (f.t != null) total += f.t;
    else if (!f.fin) unknown++;
  }
  const progress = unknown === 0 && total > 0 ? Math.min(100, Math.max(0, (done / total) * 100)) : null;
  useGame.setState({ progress });
}

function onDownload(payload: unknown): void {
  const o = payload && typeof payload === "object" ? (payload as DownloadProgress) : null;
  if (!o || typeof o.downloaded !== "number") return;
  const key = typeof o.url === "string" && o.url ? o.url : "file";
  const prev = downloads[key];
  const t = typeof o.total === "number" && o.total > 0 ? o.total : (prev?.t ?? null);
  downloads[key] = { d: o.downloaded, t: o.finished && t == null ? o.downloaded : t, fin: Boolean(o.finished) };
  lastDownloadAt = Date.now();
  if (flushTimer != null) return;
  flushTimer = window.setTimeout(() => {
    flushTimer = null;
    recomputeProgress();
  }, 80);
}

function onGameEvent(payload: unknown): void {
  const obj = payload && typeof payload === "object" ? (payload as Record<string, unknown>) : {};
  const type =
    typeof obj.type === "string"
      ? obj.type
      : "Started" in obj
        ? "started"
        : "Log" in obj
          ? "log"
          : "Exited" in obj
            ? "exited"
            : "Crashed" in obj
              ? "crashed"
              : "";
  const g = useGame.getState();
  const overlayUp = g.shown && (g.phase === "starting" || g.phase === "running");

  switch (type) {
    case "log": {
      const raw = obj.line ?? (obj.Log as { line?: string } | undefined)?.line;
      const line = typeof raw === "string" ? raw : "";
      if (line.trim()) useGame.setState({ lines: pushLine(g.lines, line) });
      break;
    }
    case "started": {
      useGame.setState({
        session: "running",
        exitCode: null,
        crashReason: null,
        lines: pushLine(g.lines, "[ONYX] game started"),
      });
      const resolve = startedResolver;
      startedResolver = null;
      resolve?.();
      break;
    }
    case "exited": {
      const raw = obj.code ?? (obj.Exited as { code?: number } | undefined)?.code;
      const code = typeof raw === "number" ? raw : 0;
      const crashed = g.session === "crashed" || Boolean(g.crashReason);
      useGame.setState({
        session: crashed ? "crashed" : "exited",
        exitCode: code,
        lines: pushLine(g.lines, `[ONYX] game exited (code ${code})`),
      });
      if (overlayUp) {
        useGame.setState({ phase: "failed", statusKey: "launch.status_exited_early", detail: `exit code ${code}` });
        hideAfter(2200);
      }
      break;
    }
    case "crashed": {
      const raw = obj.reason ?? (obj.Crashed as { reason?: string } | undefined)?.reason;
      const reason = typeof raw === "string" && raw ? raw : "unknown";
      useGame.setState({
        session: "crashed",
        crashReason: reason,
        lines: pushLine(g.lines, `[ONYX] game crashed: ${reason}`),
      });
      if (overlayUp) {
        useGame.setState({ phase: "failed", statusKey: "launch.status_crashed", detail: reason });
        hideAfter(2600);
      }
      break;
    }
    default:
      break;
  }
}

let bound = false;

/** Subscribe to the backend game events (idempotent; no-op outside Tauri). */
export function bindGameEvents(): void {
  if (bound || !isTauri()) return;
  bound = true;
  import("@tauri-apps/api/event")
    .then(async ({ listen }) => {
      await listen<unknown>("game-event", (e) => onGameEvent(e.payload));
      await listen<unknown>("download-progress", (e) => onDownload(e.payload));
    })
    .catch(() => {
      bound = false;
    });
}

export const useGame = create<GameStore>()((set, get) => ({
  phase: "idle",
  shown: false,
  closing: false,
  instanceId: null,
  instanceName: "",
  statusKey: "launch.status_prepare",
  detail: null,
  error: null,
  progress: null,
  session: "idle",
  lines: [],
  exitCode: null,
  crashReason: null,

  launch: async (instanceId, instanceName, accountId) => {
    const g = get();
    if (g.phase === "preparing" || g.phase === "starting" || g.phase === "cancelling") return;
    if (g.session === "running") {
      toastKey("common.game_already_running", "info");
      return;
    }
    if (hideTimer != null) window.clearTimeout(hideTimer);
    if (closeTimer != null) window.clearTimeout(closeTimer);
    downloads = {};
    lastDownloadAt = 0;

    set({
      phase: "preparing",
      shown: true,
      closing: false,
      instanceId,
      instanceName,
      statusKey: "launch.status_prepare",
      detail: instanceName,
      error: null,
      progress: null,
      session: "launching",
      exitCode: null,
      crashReason: null,
    });

    if (!isTauri()) {
      set({
        phase: "failed",
        statusKey: "launch.status_failed",
        error: tFor(useSettings.getState().lang)("common.preview_unavailable"),
        session: "idle",
      });
      return;
    }

    const token = { cancelled: false };
    launchToken = token;
    try {
      // The selected account becomes the active one so Microsoft tokens are used.
      // (account_name is deliberately never passed: the backend treats it as "offline".)
      if (accountId) await api.accountsSwitch(accountId);
      await api.launchInstance(instanceId);

      if (token.cancelled) {
        try {
          await api.launchCancel();
        } catch {
          /* nothing to kill */
        }
        finishCancelled();
        return;
      }

      set({ phase: "starting", statusKey: "launch.status_starting", progress: null });
      await waitForStarted(4000);

      if (token.cancelled) {
        try {
          await api.launchCancel();
        } catch {
          /* ignore */
        }
        finishCancelled();
        return;
      }
      set({ phase: "running", statusKey: "launch.status_running", detail: null });
      hideAfter(1500);
    } catch (e) {
      if (token.cancelled) finishCancelled();
      else set({ phase: "failed", statusKey: "launch.status_failed", error: errMsg(e), session: "idle" });
    } finally {
      if (launchToken === token) launchToken = null;
    }
  },

  cancel: async () => {
    const g = get();
    if (g.phase !== "preparing" && g.phase !== "starting") return;
    if (launchToken) launchToken.cancelled = true;
    set({ phase: "cancelling", statusKey: "launch.status_cancelling", detail: null });
    try {
      await api.launchCancel();
    } catch {
      /* the game process does not exist yet — it is killed right after it starts */
    }
  },

  dismiss: () => {
    if (closeTimer != null) window.clearTimeout(closeTimer);
    set({ closing: true });
    closeTimer = window.setTimeout(() => {
      closeTimer = null;
      set({ shown: false, closing: false, phase: "idle", error: null, detail: null });
    }, 320);
  },

  clearLog: () => set({ lines: [] }),

  resetSession: () => set({ session: "idle", exitCode: null, crashReason: null }),
}));

/** True while a real download reported progress during the last seconds. */
export function downloadActive(): boolean {
  return Date.now() - lastDownloadAt < 2500;
}

/** Translated toast pushed from outside React (store actions). */
function toastKey(key: DictKey, tone: "ok" | "info" | "warn" | "danger" = "info"): void {
  useToasts.getState().push(tFor(useSettings.getState().lang)(key), tone);
}
