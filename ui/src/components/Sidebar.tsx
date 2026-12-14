import { useState, type ComponentType } from "react";
import { useT } from "../i18n";
import {
  AcademyIcon,
  AccountIcon,
  CapesIcon,
  CodeIcon,
  DiagnosticsIcon,
  DownloadsIcon,
  InstancesIcon,
  JavaIcon,
  LoadersIcon,
  MarketplaceIcon,
  ModsIcon,
  ModpacksIcon,
  ModrinthIcon,
  MultiplayerIcon,
  HomeIcon,
  PackageIcon,
  PerfIcon,
  PlayIcon,
  ResourcePacksIcon,
  ServersIcon,
  SettingsIcon,
  ShadersIcon,
  SkinsIcon,
  VersionsIcon,
} from "./icons";
import { useRouter } from "../router";
import { assetUrl } from "../lib/api";
import type { IconProps } from "./icons";
import type { DictKey } from "../i18n";

interface NavItem {
  path: string;
  key: DictKey;
  Icon: ComponentType<IconProps>;
}

/** Primary destinations — always visible, never crowded. */
const PRIMARY: NavItem[] = [
  { path: "/home", key: "nav.home", Icon: HomeIcon },
  { path: "/play", key: "nav.play", Icon: PlayIcon },
  { path: "/instances", key: "nav.instances", Icon: InstancesIcon },
  { path: "/mods", key: "nav.mods", Icon: ModsIcon },
  { path: "/catalog", key: "nav.catalog", Icon: PackageIcon },
  { path: "/shaders", key: "nav.shaders", Icon: ShadersIcon },
  { path: "/servers", key: "nav.servers", Icon: ServersIcon },
];

/** Secondary tools. */
const TOOLS: NavItem[] = [
  { path: "/versions", key: "nav.versions", Icon: VersionsIcon },
  { path: "/performance", key: "nav.performance", Icon: PerfIcon },
  { path: "/settings", key: "nav.settings", Icon: SettingsIcon },
];

/** Everything else lives behind one toggle to keep the sidebar calm. */
const MORE: NavItem[] = [
  { path: "/modrinth", key: "nav.modrinth", Icon: ModrinthIcon },
  { path: "/modpacks", key: "nav.modpacks", Icon: ModpacksIcon },
  { path: "/resourcepacks", key: "nav.resourcepacks", Icon: ResourcePacksIcon },
  { path: "/skins", key: "nav.skins", Icon: SkinsIcon },
  { path: "/capes", key: "nav.capes", Icon: CapesIcon },
  { path: "/multiplayer", key: "nav.multiplayer", Icon: MultiplayerIcon },
  { path: "/marketplace", key: "nav.marketplace", Icon: MarketplaceIcon },
  { path: "/modcreator", key: "nav.modcreator", Icon: CodeIcon },
  { path: "/academy", key: "nav.academy", Icon: AcademyIcon },
  { path: "/java", key: "nav.java", Icon: JavaIcon },
  { path: "/diagnostics", key: "nav.diagnostics", Icon: DiagnosticsIcon },
  { path: "/account", key: "nav.account", Icon: AccountIcon },
  { path: "/downloads", key: "nav.downloads", Icon: DownloadsIcon },
  { path: "/loaders", key: "nav.loaders", Icon: LoadersIcon },
  { path: "/about", key: "nav.about", Icon: SettingsIcon },
];

function NavButton({ item, active }: { item: NavItem; active: string }) {
  const t = useT();
  const { navigate } = useRouter();
  const on = active === item.path;
  return (
    <button className={`nav-item ${on ? "on" : ""}`} onClick={() => navigate(item.path)} aria-current={on ? "page" : undefined}>
      <span className="nav-ico">
        <item.Icon size={17} />
      </span>
      <span>{t(item.key)}</span>
    </button>
  );
}

export function Sidebar() {
  const t = useT();
  const { path, navigate } = useRouter();
  const [more, setMore] = useState(false);
  const inMore = MORE.some((m) => m.path === path);

  return (
    <aside className="sidebar">
      <div className="logo" onClick={() => navigate("/home")} role="button" tabIndex={0}>
        <img className="logo-3d" src={assetUrl("onyx-logo.png")} alt="" width={40} height={34} />
        <div className="logo-text">
          <span className="logo-name">ONYX</span>
          <span className="logo-sub">Launcher</span>
        </div>
      </div>
      <nav className="nav">
        {PRIMARY.map((item) => (
          <NavButton key={item.path} item={item} active={path} />
        ))}
        <div className="nav-group">{t("nav.tools")}</div>
        {TOOLS.map((item) => (
          <NavButton key={item.path} item={item} active={path} />
        ))}
        <button className={`nav-item nav-more ${more || inMore ? "open" : ""}`} onClick={() => setMore((v) => !v)} aria-expanded={more}>
          <span className="nav-ico">
            <VersionsIcon size={17} />
          </span>
          <span>{t("nav.more")}</span>
          <span className="nav-caret" aria-hidden />
        </button>
        {(more || inMore) && (
          <div className="nav-more-list">
            {MORE.map((item) => (
              <NavButton key={item.path} item={item} active={path} />
            ))}
          </div>
        )}
      </nav>
    </aside>
  );
}
