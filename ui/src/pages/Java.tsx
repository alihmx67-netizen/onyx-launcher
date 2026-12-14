import { useState } from "react";
import { Badge, Button, Card, CopyButton, EmptyState, ErrorBox, KV, Note, PageHeader, Spinner } from "../components/ui";
import { JavaIcon, PlusIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import { formatNumber } from "../lib/utils";
import { useSettings } from "../store/settings";

export default function Java() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const list = useInvoke(() => api.javaList(), []);
  const [installing, setInstalling] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const install = async (major: number) => {
    setInstalling(major);
    setError(null);
    setNotice(null);
    try {
      await api.javaInstall(major);
      setNotice(t("java.installed_note", { n: major }));
      await list.reload();
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setInstalling(null);
    }
  };

  return (
    <div className="page">
      <PageHeader
        title={t("nav.java")}
        subtitle={t("sub.java")}
        actions={
          <Button size="sm" busy={list.loading} onClick={list.reload}>
            {t("java.check_again")}
          </Button>
        }
      />

      <Card>
        <h3>{t("java.list_title")}</h3>
        {list.error ? (
          <ErrorBox error={list.error} onRetry={list.reload} />
        ) : list.loading ? (
          <div className="page-loading">
            <Spinner size={20} />
          </div>
        ) : (list.data ?? []).length === 0 ? (
          <EmptyState icon={<JavaIcon size={30} />} title={t("java.empty_title")}>
            {t("java.empty_hint")}
          </EmptyState>
        ) : (
          <div className="col" style={{ gap: 8 }}>
            {(list.data ?? []).map((r, i) => (
              <Card key={`${r.java_exe}-${i}`} className="hover">
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <div className="row" style={{ gap: 8 }}>
                    <strong>{t("java.major_badge", { n: r.major })}</strong>
                    <Badge tone="muted">{r.full_version}</Badge>
                    <Badge tone={r.managed ? "primary" : "accent"}>{r.managed ? t("common.managed") : t("common.system")}</Badge>
                  </div>
                  <span className="muted" style={{ fontSize: 12 }}>{r.vendor}</span>
                </div>
                <hr className="divider" />
                <div className="kv">
                  <span className="kv-k">{t("java.exe_path")}</span>
                  <span className="kv-v mono" style={{ display: "flex", gap: 8, alignItems: "center" }}>
                    <span style={{ wordBreak: "break-all" }}>{r.java_exe}</span>
                    <CopyButton text={r.java_exe} label={t("common.copy")} />
                  </span>
                </div>
                <div className="kv">
                  <span className="kv-k">{t("java.home_path")}</span>
                  <span className="kv-v mono">{r.home}</span>
                </div>
              </Card>
            ))}
          </div>
        )}
        <p className="muted" style={{ fontSize: 12 }}>
          {t("java.managed_hint")}
        </p>
      </Card>

      <Card>
        <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
          <PlusIcon size={17} /> {t("java.install_title")}
        </h3>
        <div className="row">
          {[8, 17, 21].map((major) => (
            <Button
              key={major}
              variant="primary"
              busy={installing === major}
              disabled={installing != null && installing !== major}
              onClick={() => void install(major)}
            >
              {t(major === 8 ? "java.install_8" : major === 17 ? "java.install_17" : "java.install_21")}
            </Button>
          ))}
          {list.data && (
            <span className="muted" style={{ fontSize: 12.5 }}>
              {t("downloads.count_title", { n: formatNumber(list.data.length, lang) })}
            </span>
          )}
        </div>
        {error && <ErrorBox error={error} onRetry={() => setError(null)} />}
        {notice && <Note tone="ok">{notice}</Note>}
      </Card>
    </div>
  );
}
