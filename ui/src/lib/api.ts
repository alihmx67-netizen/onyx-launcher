import { invoke } from "@tauri-apps/api/core";
import type {
  Account,
  AccountRefreshResult,
  AppInfo,
  CatalogMod,
  ClientPatch,
  ClientState,
  DiagnosticsResult,
  Instance,
  JavaRuntime,
  ModCatalogResult,
  ModConflict,
  ModEntry,
  ModrinthProject,
  ModrinthSearchResult,
  ModrinthType,
  ModrinthVersion,
  MsAuthPoll,
  MsAuthStart,
  MsAuthStatus,
  PerfHardware,
  PerfPreset,
  SdkInitResult,
  SdkResult,
  ServerInfo,
  StoreProductsResult,
  StoreStatus,
  UpdateInfo,
  VersionEntry,
} from "./types";

// ────────────────────────────── defensive normalizers ──────────────────────────────
// The backend is allowed to answer with slightly different shapes; the UI must never
// crash on a null / object-instead-of-array answer (that is how blank screens happen).

function asArray<T>(v: unknown, ...keys: string[]): T[] {
  if (Array.isArray(v)) return v as T[];
  if (v && typeof v === "object") {
    for (const k of keys) {
      const inner = (v as Record<string, unknown>)[k];
      if (Array.isArray(inner)) return inner as T[];
    }
  }
  return [];
}

function asPath(v: unknown): string {
  if (typeof v === "string") return v;
  if (v && typeof v === "object") {
    const p = (v as Record<string, unknown>).path;
    if (typeof p === "string") return p;
  }
  return "";
}

function asObject<T extends object>(v: unknown): T {
  return v && typeof v === "object" && !Array.isArray(v) ? (v as T) : ({} as T);
}

/**
 * Typed wrappers around the ONYX Launcher Tauri commands.
 * Command names and payload fields are contractual: DO NOT rename.
 */
export const api = {
  // general
  appInfo: async (): Promise<AppInfo> => asObject<AppInfo>(await invoke<unknown>("app_info")),
  settingsGet: async (): Promise<Record<string, unknown>> =>
    asObject<Record<string, unknown>>(await invoke<unknown>("settings_get")),
  settingsSet: (updates: Record<string, unknown>) =>
    invoke<{ ok: boolean }>("settings_set", { updates }),
  updateCheck: async (): Promise<UpdateInfo> =>
    asObject<UpdateInfo>(await invoke<unknown>("update_check")),
  updateInstall: () => invoke<{ ok: boolean }>("update_install"),
  updateFeedSet: (feed_url: string) =>
    invoke<{ ok: boolean; feed_url: string }>("update_feed_set", { feed_url }),

  // versions
  versionsList: async (force: boolean): Promise<VersionEntry[]> =>
    asArray<VersionEntry>(await invoke<unknown>("versions_list", { force }), "versions", "items"),
  versionsInstalled: async (): Promise<{ id: string; java_major: number | null }[]> =>
    asArray(await invoke<unknown>("versions_installed"), "versions", "items"),
  versionsInstall: (id: string) => invoke<{ ok: boolean }>("versions_install", { id }),

  // java
  javaList: async (): Promise<JavaRuntime[]> => asArray<JavaRuntime>(await invoke<unknown>("java_list"), "runtimes", "items"),
  javaInstall: (major: number) => invoke<{ ok: boolean }>("java_install", { major }),

  // instances
  instancesList: async (): Promise<Instance[]> => asArray<Instance>(await invoke<unknown>("instances_list"), "instances", "items"),
  instancesCreate: async (payload: { name: string; mc_version: string; loader: string; loader_version?: string }) =>
    asObject<Instance>(await invoke<unknown>("instances_create", payload)),
  fabricVersionsList: async (mc_version: string): Promise<{ version: string; stable: boolean }[]> =>
    asArray(await invoke<unknown>("fabric_versions_list", { mc_version }), "versions", "items"),
  instancesDelete: (id: string) => invoke<void>("instances_delete", { id }),
  instancesClone: async (id: string, new_name: string) =>
    asObject<Instance>(await invoke<unknown>("instances_clone", { id, new_name })),
  instancesUpdate: (instance: Instance) => invoke<void>("instances_update", { instance }),
  instancesExport: async (id: string) => ({ path: asPath(await invoke<unknown>("instances_export", { id })) }),
  instancesImport: async (path: string) => asObject<Instance>(await invoke<unknown>("instances_import", { path })),
  instancesBackup: async (id: string, note: string) => ({
    path: asPath(await invoke<unknown>("instances_backup", { id, note })),
  }),
  instancesRestore: async (id: string) => ({ path: asPath(await invoke<unknown>("instances_restore", { id })) }),

  // launch — resolves (true) once the game process has been spawned.
  // NOTE: passing account_name forces an OFFLINE session, so it is never sent here;
  // the selected account is made active through accounts_switch instead.
  launchInstance: async (id: string): Promise<boolean> => {
    const r = await invoke<unknown>("launch_instance", { id });
    return typeof r === "boolean" ? r : Boolean((r as { started?: boolean } | null)?.started ?? true);
  },
  launchCancel: () => invoke<void>("launch_cancel"),

  // accounts
  accountsList: async (): Promise<Account[]> => asArray<Account>(await invoke<unknown>("accounts_list"), "accounts", "items"),
  /** Refresh/validate a Microsoft session (active account when id is omitted). */
  accountsRefresh: async (id?: string): Promise<AccountRefreshResult> =>
    asObject<AccountRefreshResult>(await invoke<unknown>("accounts_refresh", id ? { id } : {})),
  accountsOfflineAdd: (name: string) => invoke<void>("accounts_offline_add", { name }),
  accountsSwitch: (id: string) => invoke<void>("accounts_switch", { id }),
  accountsRemove: (id: string) => invoke<void>("accounts_remove", { id }),
  msAuthStatus: async (): Promise<MsAuthStatus> => asObject<MsAuthStatus>(await invoke<unknown>("ms_auth_status")),
  msAuthStart: async (): Promise<MsAuthStart> => asObject<MsAuthStart>(await invoke<unknown>("ms_auth_start")),
  msAuthPoll: async (device_code: string): Promise<MsAuthPoll> =>
    asObject<MsAuthPoll>(await invoke<unknown>("ms_auth_poll", { device_code })),

  // Microsoft application (client) id — stored in the launcher settings
  msClientIdSet: (client_id: string) => invoke<{ ok: boolean }>("ms_client_id_set", { client_id }),
  msClientIdGet: async (): Promise<{ configured: boolean }> =>
    asObject<{ configured: boolean }>(await invoke<unknown>("ms_client_id_get")),

  // local mods
  modsList: async (instance_id: string): Promise<ModEntry[]> =>
    asArray<ModEntry>(await invoke<unknown>("mods_list", { instance_id }), "mods", "items"),
  modsToggle: (instance_id: string, file_name: string, enable: boolean) =>
    invoke<void>("mods_toggle", { instance_id, file_name, enable }),
  modsRemove: (instance_id: string, file_name: string) =>
    invoke<string>("mods_remove", { instance_id, file_name }),
  modsConflicts: async (instance_id: string): Promise<ModConflict[]> =>
    asArray<ModConflict>(await invoke<unknown>("mods_conflicts", { instance_id }), "conflicts", "items"),
  modsInstallFile: (instance_id: string, file_name: string, data: number[]) =>
    invoke<{ ok: boolean; file_name: string }>("mods_install_file", { instance_id, file_name, data }),

  // owner-curated catalog
  modsCatalog: async (instance_id?: string): Promise<ModCatalogResult> => {
    const r = asObject<Partial<ModCatalogResult>>(
      await invoke<unknown>("mods_catalog", { instance_id: instance_id || null }),
    );
    return {
      configured: Boolean(r.configured),
      url: typeof r.url === "string" ? r.url : "",
      mods: asArray<CatalogMod>(r.mods),
    };
  },
  modsCatalogInstall: (instance_id: string, mod_id: string) =>
    invoke<{ ok: boolean; file_name: string; path: string }>("mods_catalog_install", {
      instance_id,
      mod_id,
    }),

  // modrinth
  modrinthSearch: async (payload: {
    query: string;
    loaders: string[];
    game_versions: string[];
    categories: string[];
    project_type: ModrinthType | string;
    limit: number;
    offset: number;
  }): Promise<ModrinthSearchResult> => {
    const r = asObject<Partial<ModrinthSearchResult>>(await invoke<unknown>("modrinth_search", payload));
    return { hits: asArray(r.hits), total_hits: typeof r.total_hits === "number" ? r.total_hits : 0 };
  },
  modrinthProject: async (slug: string): Promise<ModrinthProject> =>
    asObject<ModrinthProject>(await invoke<unknown>("modrinth_project", { slug })),
  modrinthVersions: async (payload: { project: string; game_version: string; loader: string }): Promise<ModrinthVersion[]> =>
    asArray<ModrinthVersion>(await invoke<unknown>("modrinth_versions", payload), "versions", "items"),
  /** Returns the file names that were installed. */
  modrinthInstall: async (
    instance_id: string,
    project_id: string,
    version_id: string,
    project_type: ModrinthType | string = "mod",
  ): Promise<string[]> =>
    asArray<string>(
      await invoke<unknown>("modrinth_install", { instance_id, project_id, version_id, project_type }),
      "installed",
      "files",
    ),
  modrinthModpackInstall: async (instance_id: string, mrpack_path: string): Promise<{ files: number }> => {
    const r = asObject<{ files?: number }>(
      await invoke<unknown>("modrinth_modpack_install", { instance_id, mrpack_path }),
    );
    return { files: typeof r.files === "number" ? r.files : 0 };
  },

  // servers
  serversList: async (): Promise<ServerInfo[]> => asArray<ServerInfo>(await invoke<unknown>("servers_list"), "servers", "items"),
  serversCreate: (payload: {
    name: string;
    mc_version: string;
    server_type: string;
    ram_mb: number;
    max_players: number;
  }) => invoke<void>("servers_create", payload),
  serversAcceptEula: (id: string) => invoke<void>("servers_accept_eula", { id }),
  serversStart: (id: string) => invoke<{ pid: number }>("servers_start", { id }),
  serversStop: (id: string) => invoke<void>("servers_stop", { id }),
  serversCommand: (id: string, command: string) => invoke<void>("servers_command", { id, command }),
  serversBackup: async (id: string, note: string) => ({
    path: asPath(await invoke<unknown>("servers_backup", { id, note })),
  }),

  // performance
  performanceHardware: async (): Promise<PerfHardware | null> => {
    const r = await invoke<unknown>("performance_hardware");
    return r && typeof r === "object" ? (r as PerfHardware) : null;
  },
  performancePresets: async (modded: boolean): Promise<PerfPreset[]> =>
    asArray<PerfPreset>(await invoke<unknown>("performance_presets", { modded }), "presets", "items"),
  performanceApply: async (instance_id: string, mode: string): Promise<Instance | null> => {
    const r = await invoke<unknown>("performance_apply", { instance_id, mode });
    return r && typeof r === "object" ? (r as Instance) : null;
  },

  // diagnostics
  diagnosticsAnalyze: async (instance_id: string): Promise<DiagnosticsResult | null> => {
    const r = await invoke<unknown>("diagnostics_analyze", { instance_id });
    return r && typeof r === "object" ? (r as DiagnosticsResult) : null;
  },
  diagnosticsRepair: async (instance_id: string): Promise<{ fixed: number }> => {
    const r = asObject<{ fixed?: number }>(await invoke<unknown>("diagnostics_repair", { instance_id }));
    return { fixed: typeof r.fixed === "number" ? r.fixed : 0 };
  },

  // store
  storeStatus: async (): Promise<StoreStatus> => asObject<StoreStatus>(await invoke<unknown>("store_status")),
  storeProducts: async (category: string, page: number): Promise<StoreProductsResult> => {
    const r = asObject<Partial<StoreProductsResult>>(await invoke<unknown>("store_products", { category, page }));
    return { items: asArray(r.items), total: typeof r.total === "number" ? r.total : 0 };
  },

  // sdk
  sdkInit: async (id: string, template: string, lang: string): Promise<SdkInitResult> => ({
    path: asPath(await invoke<unknown>("sdk_init", { id, template, lang })),
  }),
  sdkValidate: async (dir: string): Promise<SdkResult> => asObject<SdkResult>(await invoke<unknown>("sdk_validate", { dir })),
  sdkBuild: async (dir: string): Promise<SdkResult> => asObject<SdkResult>(await invoke<unknown>("sdk_build", { dir })),

  // ── ONYX in-game client (modules / HUD / themes), stored per instance ──
  clientStateGet: async (instance_id: string): Promise<ClientState> =>
    asObject<ClientState>(await invoke<unknown>("client_state_get", { instance_id })),
  clientStatePatch: (instance_id: string, patches: ClientPatch[]) =>
    invoke<{ ok: boolean; applied: number }>("client_state_patch", { instance_id, patches }),
  clientThemeSet: (instance_id: string, theme: string) => invoke<void>("client_theme_set", { instance_id, theme }),
  clientModuleToggle: (instance_id: string, module_id: string, enabled: boolean) =>
    invoke<void>("client_module_toggle", { instance_id, module_id, enabled }),
  clientHudElementToggle: (instance_id: string, element_id: string, enabled: boolean) =>
    invoke<void>("client_hud_element_toggle", { instance_id, element_id, enabled }),

  // ── Minecraft launcher sign-in (official launcher app on login.live.com) ──
  msLiveAuthStart: async (): Promise<{ ok: boolean; url: string; verifier: string }> => {
    const r = await invoke<unknown>("ms_live_auth_start");
    const o = asObject<{ ok?: boolean; verifier?: string }>(r);
    return { ok: o.ok ?? true, url: asPath(r), verifier: o.verifier ?? "" };
  },
  msLiveAuthFinish: async (pasted: string, verifier: string): Promise<{ ok: boolean; name: string }> => {
    const r = await invoke<unknown>("ms_live_auth_finish", { pasted, verifier });
    const o = asObject<{ ok?: boolean; name?: string }>(r);
    return { ok: o.ok ?? true, name: o.name ?? "" };
  },
};

/** True when running inside the Tauri webview (commands available). */
export function isTauri(): boolean {
  return typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
}

/** URL of a file shipped in `public/` (works for both "/" and "./" Vite base). */
export function assetUrl(name: string): string {
  return `${import.meta.env.BASE_URL}${name}`;
}
