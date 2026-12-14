import { create } from "zustand";
import { api, isTauri } from "../lib/api";
import type { Lang, QuickServer, Theme } from "../lib/types";

interface Persisted {
  lang: Lang;
  theme: Theme;
  ui_scale: number;
  disable_animations: boolean;
  auto_manage_instances: boolean;
  quick_servers: QuickServer[];
}

export interface SettingsState extends Persisted {
  hydrated: boolean;
  hydrate: () => Promise<void>;
  setLang: (lang: Lang) => void;
  setTheme: (theme: Theme) => void;
  setUiScale: (scale: number) => void;
  setNoAnim: (v: boolean) => void;
  setAutoManage: (v: boolean) => void;
  setQuickServers: (list: QuickServer[]) => void;
}

const defaults: Persisted = {
  lang: "ar",
  theme: "light",
  ui_scale: 1,
  disable_animations: false,
  auto_manage_instances: true,
  quick_servers: [],
};

/** Forces the beige/gold palette once for existing installs after the rebrand. */
const THEME_MIGRATION_VERSION = 2;

function persist(updates: Record<string, unknown>): void {
  if (!isTauri()) return;
  api
    .settingsSet(updates)
    .catch(() => {
      /* persistence failures are surfaced by the backend logs; UI stays usable */
    });
}

export const useSettings = create<SettingsState>()((set, get) => ({
  ...defaults,
  hydrated: false,

  hydrate: async () => {
    if (get().hydrated) return;
    if (!isTauri()) {
      set({ hydrated: true });
      return;
    }
    try {
      const stored = await api.settingsGet();
      const themeMigrated = stored.theme_version === THEME_MIGRATION_VERSION;
      const theme: Theme = themeMigrated && (stored.theme === "light" || stored.theme === "dark")
        ? (stored.theme as Theme)
        : defaults.theme;
      if (!themeMigrated) {
        // one-time palette migration: the launcher ships beige + gold by default
        api.settingsSet({ theme, theme_version: THEME_MIGRATION_VERSION }).catch(() => {
          /* the UI still uses the beige/gold theme even if this write fails */
        });
      }
      const merged: Persisted = {
        lang: (stored.lang as Lang) ?? defaults.lang,
        theme,
        ui_scale: typeof stored.ui_scale === "number" ? stored.ui_scale : defaults.ui_scale,
        disable_animations:
          typeof stored.disable_animations === "boolean"
            ? stored.disable_animations
            : defaults.disable_animations,
        auto_manage_instances:
          typeof stored.auto_manage_instances === "boolean"
            ? stored.auto_manage_instances
            : defaults.auto_manage_instances,
        quick_servers: Array.isArray(stored.quick_servers)
          ? (stored.quick_servers as QuickServer[])
          : [],
      };
      set({ ...merged, hydrated: true });
    } catch {
      set({ hydrated: true });
    }
  },

  setLang: (lang) => {
    set({ lang });
    persist({ lang });
  },
  setTheme: (theme) => {
    set({ theme });
    persist({ theme });
  },
  setUiScale: (scale) => {
    set({ ui_scale: scale });
    persist({ ui_scale: scale });
  },
  setNoAnim: (v) => {
    set({ disable_animations: v });
    persist({ disable_animations: v });
  },
  setAutoManage: (v) => {
    set({ auto_manage_instances: v });
    persist({ auto_manage_instances: v });
  },
  setQuickServers: (list) => {
    set({ quick_servers: list });
    persist({ quick_servers: list });
  },
}));

/** Push the current settings into the DOM (direction, theme, zoom, animations). */
export function applySettingsToDom(s: SettingsState): void {
  const html = document.documentElement;
  html.lang = s.lang;
  html.dir = s.lang === "ar" ? "rtl" : "ltr";
  html.dataset.theme = s.theme;
  html.style.setProperty("--ui-zoom", String(s.ui_scale));
  document.body.classList.toggle("no-anim", s.disable_animations);
}
