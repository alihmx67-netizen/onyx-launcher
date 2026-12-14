import { useCallback, useEffect, useRef, useState, type RefObject } from "react";
import { isTauri } from "./api";
import { useRouter } from "../router";

/** Normalize any rejection (Tauri string errors, JS Errors, unknown) to a display string. */
export function errMsg(e: unknown): string {
  if (typeof e === "string") return e;
  if (e instanceof Error) return e.message;
  try {
    return JSON.stringify(e);
  } catch {
    return String(e);
  }
}

/** Sentinel error used when the UI runs in a plain browser (no Tauri commands). */
export const PREVIEW_ERROR = "__preview__";

export function isPreviewError(e: string | null | undefined): boolean {
  return e === PREVIEW_ERROR;
}

export interface UseInvokeResult<T> {
  data: T | null;
  error: string | null;
  loading: boolean;
  reload: () => void;
  setData: (d: T | null) => void;
}

/**
 * Fetch-once hook around a promise factory.
 * `deps` control re-fetching; `reload()` re-runs with the same deps.
 * Outside Tauri it resolves immediately with a soft "preview" error instead of throwing.
 */
export function useInvoke<T>(fn: () => Promise<T>, deps: unknown[] = []): UseInvokeResult<T> {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [tick, setTick] = useState(0);
  const fnRef = useRef(fn);
  fnRef.current = fn;

  useEffect(() => {
    let alive = true;
    if (!isTauri()) {
      setData(null);
      setError(PREVIEW_ERROR);
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    fnRef
      .current()
      .then((d) => {
        if (alive) {
          setData(d);
          setLoading(false);
        }
      })
      .catch((e) => {
        if (alive) {
          setError(errMsg(e));
          setLoading(false);
        }
      });
    return () => {
      alive = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, tick]);

  const reload = useCallback(() => setTick((t) => t + 1), []);
  return { data, error, loading, reload, setData };
}

export interface UseActionResult {
  busy: boolean;
  error: string | null;
  clearError: () => void;
  run: <T>(fn: () => Promise<T>, onDone?: (result: T) => void) => Promise<T | null>;
}

/** Helper for one-shot button actions with busy + error state. */
export function useAction(): UseActionResult {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const clearError = useCallback(() => setError(null), []);
  const run = useCallback(async <T,>(fn: () => Promise<T>, onDone?: (result: T) => void) => {
    setBusy(true);
    setError(null);
    try {
      const r = await fn();
      onDone?.(r);
      return r;
    } catch (e) {
      setError(errMsg(e));
      return null;
    } finally {
      setBusy(false);
    }
  }, []);
  return { busy, error, clearError, run };
}

/** Listen to a Tauri event for the lifetime of the component. */
export function useTauriEvent<T>(event: string, handler: (payload: T) => void): void {
  const handlerRef = useRef(handler);
  handlerRef.current = handler;
  useEffect(() => {
    let unlisten: (() => void) | null = null;
    let cancelled = false;
    import("@tauri-apps/api/event")
      .then(({ listen }) =>
        listen<T>(event, (e) => handlerRef.current(e.payload)),
      )
      .then((fn) => {
        if (cancelled) fn();
        else unlisten = fn;
      })
      .catch(() => {
        /* not running under Tauri; ignore */
      });
    return () => {
      cancelled = true;
      unlisten?.();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [event]);
}

/** Run `handler` when a key is pressed anywhere (used to close popovers with Escape). */
export function useEscape(handler: (() => void) | null): void {
  const ref = useRef(handler);
  ref.current = handler;
  useEffect(() => {
    if (!handler) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") ref.current?.();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [handler]);
}

/** Close a popover when clicking outside of the returned ref. */
export function useClickOutside<T extends HTMLElement>(onOutside: (() => void) | null): RefObject<T> {
  const ref = useRef<T>(null);
  const cbRef = useRef(onOutside);
  cbRef.current = onOutside;
  useEffect(() => {
    if (!onOutside) return;
    const onDown = (e: MouseEvent | TouchEvent) => {
      const el = ref.current;
      if (el && !el.contains(e.target as Node)) cbRef.current?.();
    };
    document.addEventListener("mousedown", onDown);
    document.addEventListener("touchstart", onDown);
    return () => {
      document.removeEventListener("mousedown", onDown);
      document.removeEventListener("touchstart", onDown);
    };
  }, [onOutside]);
  return ref;
}

/**
 * Tab state that lives in the hash (`#/page?tab=…`) so tabs stay linkable
 * and survive reloads. Falls back to `fallback` for unknown values.
 */
export function useTabParam(key: string, allowed: readonly string[], fallback: string): [string, (v: string) => void] {
  const { path, params, navigate } = useRouter();
  const raw = params[key];
  const current = allowed.includes(raw) ? raw : fallback;
  const setTab = useCallback((v: string) => navigate(path, { [key]: v }), [path, key, navigate]);
  return [current, setTab];
}
