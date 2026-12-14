import { useCallback } from "react";
import { create } from "zustand";
import { useT } from "../i18n";
import type { DictKey } from "../i18n";

export type ToastTone = "ok" | "info" | "warn" | "danger";

export interface ToastItem {
  id: number;
  message: string;
  tone: ToastTone;
}

interface ToastStore {
  toasts: ToastItem[];
  push: (message: string, tone?: ToastTone) => void;
  dismiss: (id: number) => void;
}

let seq = 1;

export const useToasts = create<ToastStore>()((set, get) => ({
  toasts: [],
  push: (message, tone = "info") => {
    const id = seq++;
    set((s) => ({ toasts: [...s.toasts.slice(-3), { id, message, tone }] }));
    const ttl = tone === "ok" || tone === "info" ? 4200 : 7000;
    window.setTimeout(() => get().dismiss(id), ttl);
  },
  dismiss: (id) => set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) })),
}));

/** Translated toast helper for components: `toast("key", { n: 1 }, "ok")`. */
export function useToast() {
  const t = useT();
  return useCallback(
    (key: DictKey, vars?: Record<string, string | number>, tone: ToastTone = "ok") => {
      useToasts.getState().push(t(key, vars), tone);
    },
    [t],
  );
}
