import { Badge, Card, CopyButton, ErrorBox, KV, Note, PageHeader, Spinner } from "../components/ui";
import { InfoIcon } from "../components/icons";
import { useT } from "../i18n";
import type { DictKey } from "../i18n";
import { api, isTauri } from "../lib/api";
import { useInvoke } from "../lib/hooks";

type FeatureStatus = "integrated" | "pending" | "setup" | "offline";

interface Feature {
  key: DictKey;
  status: FeatureStatus;
}

const FEATURES: Feature[] = [
  { key: "about.f_core", status: "integrated" },
  { key: "about.f_versions", status: "integrated" },
  { key: "about.f_loaders", status: "integrated" },
  { key: "about.f_forge", status: "pending" },
  { key: "about.f_mods", status: "integrated" },
  { key: "about.f_modrinth", status: "integrated" },
  { key: "about.f_msauth", status: "setup" },
  { key: "about.f_store", status: "setup" },
  { key: "about.f_sdk", status: "integrated" },
  { key: "about.f_capes", status: "offline" },
];

export default function About() {
  const t = useT();
  const info = useInvoke(() => (isTauri() ? api.appInfo() : Promise.resolve(null)), []);

  const statusBadge = (st: FeatureStatus) => {
    switch (st) {
      case "integrated":
        return <Badge tone="ok">{t("about.feature_integrated")}</Badge>;
      case "pending":
        return <Badge tone="warn">{t("about.feature_pending")}</Badge>;
      case "setup":
        return <Badge tone="accent">{t("about.feature_setup")}</Badge>;
      default:
        return <Badge tone="muted">{t("about.feature_offline")}</Badge>;
    }
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.about")} subtitle={t("sub.about")} />

      <Card>
        <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
          <InfoIcon size={18} /> ONYX Launcher
        </h3>
        {info.error ? (
          <ErrorBox error={info.error} onRetry={info.reload} />
        ) : info.loading ? (
          <div className="page-loading">
            <Spinner size={18} />
          </div>
        ) : info.data ? (
          <>
            <KV
              k={t("about.version_label")}
              v={
                <span className="row" style={{ gap: 8 }}>
                  <Badge tone="primary">{info.data.version}</Badge>
                  <CopyButton text={info.data.version} />
                </span>
              }
            />
            <KV k={t("about.os_label")} v={info.data.os} />
            <KV k={t("about.data_dir_label")} v={<span className="mono" style={{ wordBreak: "break-all" }}>{info.data.data_dir}</span>} />
          </>
        ) : null}
        <p className="muted" style={{ fontSize: 12 }}>{t("about.disclaimer")}</p>
      </Card>

      <Card>
        <h3>{t("about.license_title")}</h3>
        <p className="muted" style={{ margin: 0 }}>{t("about.license_body")}</p>
      </Card>

      <Card>
        <h3>{t("about.links_title")}</h3>
        <div className="row" style={{ gap: 14 }}>
          <a href="https://tauri.app" target="_blank" rel="noreferrer">{t("about.link_tauri")}</a>
          <a href="https://modrinth.com" target="_blank" rel="noreferrer">{t("about.link_modrinth")}</a>
          <a href="https://www.minecraft.net" target="_blank" rel="noreferrer">{t("about.link_minecraft")}</a>
          <a href="https://aka.ms/MinecraftEULA" target="_blank" rel="noreferrer">{t("about.link_eula")}</a>
        </div>
      </Card>

      <Card>
        <h3>{t("about.features_title")}</h3>
        <div className="col" style={{ gap: 6 }}>
          {FEATURES.map((f) => (
            <div key={f.key} className="row" style={{ justifyContent: "space-between", borderBottom: "1px solid var(--border)", padding: "7px 0" }}>
              <span style={{ fontSize: 13 }}>{t(f.key)}</span>
              {statusBadge(f.status)}
            </div>
          ))}
        </div>
      </Card>
    </div>
  );
}
