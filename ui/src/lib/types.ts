/** Shared types mirroring the ONYX Launcher Tauri command contract. */

export type Lang = "ar" | "en";
export type Theme = "dark" | "light";

export interface AppInfo {
  version: string;
  os: string;
  data_dir: string;
}

export interface UpdateInfo {
  configured: boolean;
  available: boolean;
  current_version: string;
  version?: string | null;
  notes?: string | null;
  date?: number | null;
}

export interface UpdateProgress {
  downloaded: number;
  total: number | null;
}

export interface VersionEntry {
  id: string;
  type: string;
  release_time: string;
}

export interface InstalledVersion {
  id: string;
  java_major: number | null;
}

export interface JavaRuntime {
  java_exe: string;
  home: string;
  major: number;
  full_version: string;
  vendor: string;
  managed: boolean;
}

export interface Instance {
  id: string;
  name: string;
  icon: string;
  mc_version: string;
  /** "fabric" or "vanilla" (legacy "onyx" records are migrated to Fabric). */
  loader: string;
  loader_version: string | null;
  java_override: string | null;
  ram_mb: number;
  width: number;
  height: number;
  fullscreen: boolean;
  extra_game_args: string[] | null;
  env: Record<string, string> | null;
  created_at: string;
  last_played: string | null;
  notes: string | null;
}

export interface Account {
  /** Equals the account UUID (offline UUID or the Microsoft profile id). */
  id: string;
  name: string;
  kind: string;
  skin_url: string | null;
  active: boolean;
}

export interface AccountRefreshResult {
  ok: boolean;
  kind: "microsoft" | "offline";
  name?: string;
  uuid?: string;
  skin_url?: string | null;
  verified?: boolean;
  warning?: string | null;
  needs_login?: boolean;
  error?: string;
}

export interface MsAuthStatus {
  configured: boolean;
  instructions: string | null;
}

export interface MsAuthStart {
  ok: boolean;
  user_code?: string;
  verification_uri_complete?: string;
  message?: string;
  error?: string;
  device_code?: string;
}

export interface MsAuthPoll {
  ok: boolean;
  pending?: boolean;
  error?: string;
}

export interface ModMetadata {
  mod_id: string;
  name: string;
  version: string;
  description: string;
  loader: string;
  file_name: string;
  file_size: number;
  environment: string;
  dependencies_required: string[];
  conflicts: string[];
  valid: boolean;
  validation_errors: string[];
}

export interface ModEntry {
  metadata: ModMetadata;
  enabled: boolean;
  issues: string[];
}

export interface ModConflict {
  kind: string;
  message: string;
  mods: string[];
}

/** One entry of the owner-curated catalog, enriched with per-instance state. */
export interface CatalogMod {
  id: string;
  name: string;
  version: string;
  summary: string;
  description: string;
  authors: string[];
  categories: string[];
  loaders: string[];
  game_versions: string[];
  icon_url: string | null;
  homepage: string | null;
  file_name: string;
  download_url: string;
  sha256: string;
  size: number | null;
  installed: boolean;
  installed_file: string | null;
  installed_version: string | null;
  update_available: boolean;
  compatible: boolean;
  incompatibility: string | null;
}

export interface ModCatalogResult {
  configured: boolean;
  url: string;
  mods: CatalogMod[];
}

export interface ModrinthHit {
  slug: string;
  title: string;
  description: string;
  downloads: number;
  project_id: string;
  author: string;
  icon_url: string | null;
  categories: string[];
  follows: number;
  date_modified: string;
}

export interface ModrinthSearchResult {
  hits: ModrinthHit[];
  total_hits: number;
}

export interface ModrinthProject {
  slug?: string;
  title?: string;
  description?: string;
  body?: string;
  icon_url?: string | null;
  downloads?: number;
  follows?: number;
  categories?: string[];
  loaders?: string[];
  game_versions?: string[];
  date_published?: string;
  license?: string | { name?: string; id?: string };
  project_type?: string;
}

export interface ModrinthVersion {
  id: string;
  name: string;
  version_number: string;
  game_versions: string[];
  loaders: string[];
  version_type: string;
  date_published: string;
  files: Array<{ url?: string; filename?: string; primary?: boolean; size?: number }>;
  dependencies: Array<{ project_id?: string; version_id?: string; dependency_type?: string }>;
}

export type ModrinthType = "resourcepack" | "shader" | "mod" | "modpack";

export interface ServerInfo {
  id: string;
  name: string;
  mc_version: string;
  server_type: string;
  ram_mb: number;
  max_players: number;
  port: number;
  eula_accepted: boolean;
}

export interface StoreStatus {
  configured: boolean;
  base_url: string | null;
  has_api_key?: boolean;
}

export interface StoreProduct {
  id: string;
  title: string;
  description: string;
  category: string;
  price: string | number;
  currency: string;
  author: string;
  image_url: string | null;
  featured: boolean;
  updated_at: string;
}

export interface StoreProductsResult {
  items: StoreProduct[];
  total: number;
}

export interface SdkResult {
  ok: boolean;
  message: string;
}

export interface SdkInitResult {
  path: string;
}

export interface PerfHardware {
  cpu_name: string;
  cpu_cores: number;
  cpu_threads: number;
  ram_total_mb: number;
  ram_available_mb: number;
  gpu_names: string[];
  os_name: string;
}

export interface PerfPreset {
  mode: string;
  name_ar: string;
  name_en: string;
  recommended_ram_mb: number;
  jvm_args: string | string[];
  notes: string | null;
}

export interface DiagnosticsResult {
  summary: string;
  cause: string;
  severity: string;
  culprits: string[];
  suggestions: string[];
  detected_kind: string;
}

// ────────────────────────────── game session ──────────────────────────────

/** Live game event. The backend emits `{type: "log"|"started"|"exited"|"crashed", …}`. */
export interface GameEvent {
  type?: string;
  line?: string;
  code?: number;
  reason?: string;
}

/** `download-progress` payload (per-file snapshot, may arrive without a known total). */
export interface DownloadProgress {
  url?: string;
  downloaded?: number;
  total?: number | null;
  bytes_per_second?: number;
  finished?: boolean;
}

export interface QuickServer {
  name: string;
  address: string;
}

// ────────────────────────────── ONYX in-game client ──────────────────────────────

export interface ClientModuleState {
  enabled?: boolean;
  /** GLFW key code, 0 = unbound. */
  keybind?: number;
  settings?: Record<string, unknown>;
}

export interface ClientStateConfig {
  theme?: string;
  clickGuiKey?: number;
  manualScale?: number | null;
  hudBudgetMillis?: number;
  activeHudProfile?: string;
  /** keyCode (as string) → module id. Values the client reads are strings. */
  keybinds?: Record<string, string | number>;
  modules?: Record<string, ClientModuleState>;
}

export interface HudElementState {
  x?: number;
  y?: number;
  scale?: number;
  opacity?: number;
  color?: string;
  font?: string;
  enabled?: boolean;
  z?: number;
}

export interface ClientState {
  config?: ClientStateConfig | null;
  hud?: {
    active?: string;
    profiles?: Record<string, { elements?: Record<string, HudElementState> } | undefined>;
  } | null;
}

export interface ClientPatch {
  file: "config" | "hud";
  path: string[];
  value: unknown;
}
