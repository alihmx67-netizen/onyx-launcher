import { useT } from "../i18n";
import type { DictKey } from "../i18n";
import { useSettings } from "../store/settings";
import { useRouter } from "../router";
import { MoonIcon, SunIcon } from "./icons";

const TITLES: Record<string, DictKey> = {
  "/home": "nav.home",
  "/play": "nav.play",
  "/versions": "nav.versions",
  "/instances": "nav.instances",
  "/loaders": "nav.loaders",
  "/mods": "nav.mods",
  "/modrinth": "nav.modrinth",
  "/modpacks": "nav.modpacks",
  "/resourcepacks": "nav.resourcepacks",
  "/shaders": "nav.shaders",
  "/skins": "nav.skins",
  "/capes": "nav.capes",
  "/multiplayer": "nav.multiplayer",
  "/servers": "nav.servers",
  "/marketplace": "nav.marketplace",
  "/modcreator": "nav.modcreator",
  "/academy": "nav.academy",
  "/performance": "nav.performance",
  "/java": "nav.java",
  "/diagnostics": "nav.diagnostics",
  "/account": "nav.account",
  "/settings": "nav.settings",
  "/about": "nav.about",
  "/downloads": "nav.downloads",
};

export function Topbar() {
  const t = useT();
  const { path } = useRouter();
  const { theme, setTheme, lang, setLang } = useSettings();
  const titleKey = TITLES[path] ?? "nav.home";
  return (
    <header className="topbar">
      <h2 className="topbar-title">{t(titleKey)}</h2>
      <div className="topbar-actions">
        <button
          className="btn btn-soft btn-icon"
          title={t("settings.theme")}
          aria-label={t("settings.theme")}
          onClick={() => setTheme(theme === "dark" ? "light" : "dark")}
        >
          {theme === "dark" ? <SunIcon size={16} /> : <MoonIcon size={16} />}
        </button>
        <button
          className="btn btn-soft btn-sm lang-btn"
          title={t("settings.language")}
          aria-label={t("settings.language")}
          onClick={() => setLang(lang === "ar" ? "en" : "ar")}
        >
          {lang === "ar" ? "EN" : "ع"}
        </button>
      </div>
    </header>
  );
}
