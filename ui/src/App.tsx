import { Suspense, lazy, useEffect, type ComponentType } from "react";
import { Sidebar } from "./components/Sidebar";
import { Topbar } from "./components/Topbar";
import { LaunchOverlay } from "./components/LaunchOverlay";
import { UpdatePrompt } from "./components/UpdatePrompt";
import { ErrorBoundary } from "./components/ErrorBoundary";
import { Spinner } from "./components/ui";
import { useT } from "./i18n";
import { isTauri } from "./lib/api";
import { useRouter } from "./router";
import { bindGameEvents } from "./store/game";
import { applySettingsToDom, useSettings } from "./store/settings";

// Every page is lazily loaded (mandatory deferred loading).
const Home = lazy(() => import("./pages/Home"));
const Play = lazy(() => import("./pages/Play"));
const Versions = lazy(() => import("./pages/Versions"));
const Instances = lazy(() => import("./pages/Instances"));
const Loaders = lazy(() => import("./pages/Loaders"));
const Mods = lazy(() => import("./pages/Mods"));
const Catalog = lazy(() => import("./pages/Catalog"));
const Modrinth = lazy(() => import("./pages/Modrinth"));
const Modpacks = lazy(() => import("./pages/Modpacks"));
const ResourcePacks = lazy(() => import("./pages/ResourcePacks"));
const Shaders = lazy(() => import("./pages/Shaders"));
const Skins = lazy(() => import("./pages/Skins"));
const Capes = lazy(() => import("./pages/Capes"));
const Multiplayer = lazy(() => import("./pages/Multiplayer"));
const Servers = lazy(() => import("./pages/Servers"));
const Marketplace = lazy(() => import("./pages/Marketplace"));
const ModCreator = lazy(() => import("./pages/ModCreator"));
const Academy = lazy(() => import("./pages/Academy"));
const Performance = lazy(() => import("./pages/Performance"));
const Java = lazy(() => import("./pages/Java"));
const Diagnostics = lazy(() => import("./pages/Diagnostics"));
const Account = lazy(() => import("./pages/Account"));
const Settings = lazy(() => import("./pages/Settings"));
const About = lazy(() => import("./pages/About"));
const Downloads = lazy(() => import("./pages/Downloads"));

const ROUTES: Record<string, ComponentType> = {
  "/home": Home,
  "/play": Play,
  "/versions": Versions,
  "/instances": Instances,
  "/loaders": Loaders,
  "/mods": Mods,
  "/catalog": Catalog,
  "/modrinth": Modrinth,
  "/modpacks": Modpacks,
  "/resourcepacks": ResourcePacks,
  "/shaders": Shaders,
  "/skins": Skins,
  "/capes": Capes,
  "/multiplayer": Multiplayer,
  "/servers": Servers,
  "/marketplace": Marketplace,
  "/modcreator": ModCreator,
  "/academy": Academy,
  "/performance": Performance,
  "/java": Java,
  "/diagnostics": Diagnostics,
  "/account": Account,
  "/settings": Settings,
  "/about": About,
  "/downloads": Downloads,
};

function PageFallback() {
  const t = useT();
  return (
    <div className="page-loading">
      <Spinner size={26} />
      <span>{t("common.loading")}</span>
    </div>
  );
}

export default function App() {
  const t = useT();
  const { path, syncFromHash } = useRouter();
  const settings = useSettings();

  // boot: hydrate persisted settings + listen to hash/game events
  useEffect(() => {
    void useSettings.getState().hydrate();
    bindGameEvents();
  }, []);

  useEffect(() => {
    const onHash = () => syncFromHash();
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, [syncFromHash]);

  // apply language/theme/scale/animation settings to the document
  useEffect(() => {
    if (settings.hydrated) applySettingsToDom(settings);
  }, [settings]);

  const Active = ROUTES[path] ?? Home;

  return (
    <div className="app">
      <Sidebar />
      <div className="main">
        <Topbar />
        <div className="content">
          {!isTauri() && (
            <div className="preview-banner" role="note">
              {t("common.browser_preview")}
            </div>
          )}
          <ErrorBoundary>
            <Suspense fallback={<PageFallback />}>
              <Active />
            </Suspense>
          </ErrorBoundary>
        </div>
      </div>
      <LaunchOverlay />
      <UpdatePrompt />
    </div>
  );
}
