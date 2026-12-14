import { Badge, Button, Card, EmptyState, ErrorBox, Note, PageHeader, Spinner } from "../components/ui";
import { DownloadsIcon, JavaIcon, VersionsIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import { formatNumber } from "../lib/utils";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";

export default function Downloads() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const { navigate } = useRouter();
  const versions = useInvoke(() => api.versionsInstalled(), []);
  const java = useInvoke(() => api.javaList(), []);

  return (
    <div className="page">
      <PageHeader title={t("nav.downloads")} subtitle={t("sub.downloads")} />

      <Card>
        <div className="row" style={{ justifyContent: "space-between" }}>
          <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
            <VersionsIcon size={18} /> {t("downloads.versions_title")}
          </h3>
          <div className="row" style={{ gap: 8 }}>
            {(versions.data ?? []).length > 0 && (
              <Badge tone="primary">{t("downloads.count_title", { n: formatNumber((versions.data ?? []).length, lang) })}</Badge>
            )}
            <Button size="sm" onClick={() => navigate("/versions")}>
              {t("downloads.go_versions")}
            </Button>
          </div>
        </div>
        {versions.error ? (
          <ErrorBox error={versions.error} onRetry={versions.reload} />
        ) : versions.loading ? (
          <div className="page-loading">
            <Spinner size={18} />
          </div>
        ) : (versions.data ?? []).length === 0 ? (
          <EmptyState icon={<VersionsIcon size={26} />} title={t("downloads.empty_versions")} />
        ) : (
          <div className="row" style={{ gap: 8 }}>
            {(versions.data ?? []).map((v) => (
              <span key={v.id} className="row" style={{ gap: 6, border: "1px solid var(--border)", borderRadius: 10, padding: "6px 10px" }}>
                <span className="mono">{v.id}</span>
                {v.java_major != null && <Badge tone="accent">{t("versions.installed_java_badge", { n: v.java_major })}</Badge>}
              </span>
            ))}
          </div>
        )}
      </Card>

      <Card>
        <div className="row" style={{ justifyContent: "space-between" }}>
          <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
            <JavaIcon size={18} /> {t("downloads.runtimes_title")}
          </h3>
          <div className="row" style={{ gap: 8 }}>
            {(java.data ?? []).length > 0 && (
              <Badge tone="primary">{t("downloads.count_title", { n: formatNumber((java.data ?? []).length, lang) })}</Badge>
            )}
            <Button size="sm" onClick={() => navigate("/java")}>
              {t("downloads.go_java")}
            </Button>
          </div>
        </div>
        {java.error ? (
          <ErrorBox error={java.error} onRetry={java.reload} />
        ) : java.loading ? (
          <div className="page-loading">
            <Spinner size={18} />
          </div>
        ) : (java.data ?? []).length === 0 ? (
          <EmptyState icon={<JavaIcon size={26} />} title={t("downloads.empty_runtimes")} />
        ) : (
          <div className="row" style={{ gap: 8 }}>
            {(java.data ?? []).map((r, i) => (
              <span key={`${r.java_exe}-${i}`} className="row" style={{ gap: 6, border: "1px solid var(--border)", borderRadius: 10, padding: "6px 10px" }}>
                <Badge tone="primary">{t("java.major_badge", { n: r.major })}</Badge>
                <span className="muted" style={{ fontSize: 12 }}>{r.full_version}</span>
                {r.managed && <Badge tone="accent">{t("common.managed")}</Badge>}
              </span>
            ))}
          </div>
        )}
      </Card>

      <Note tone="info">{t("about.disclaimer")}</Note>
      <div className="row">
        <DownloadsIcon size={16} />
        <span className="muted" style={{ fontSize: 12.5 }}>{t("sub.downloads")}</span>
      </div>
    </div>
  );
}
