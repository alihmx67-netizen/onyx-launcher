import { useEffect, useMemo, useRef, useState } from "react";
import { Badge, Button, Card, EmptyState, ErrorBox, Note, PageHeader, ProgressBar, Spinner } from "../components/ui";
import { SearchIcon as SearchGlyph, VersionsIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke, useTauriEvent } from "../lib/hooks";
import type { VersionEntry } from "../lib/types";
import { formatDate } from "../lib/utils";

type Filter = "all" | "release" | "snapshot";

export default function Versions() {
  const t = useT();
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState<Filter>("all");
  const forceRef = useRef(false);
  const [tick, setTick] = useState(0);
  const list = useInvoke(() => api.versionsList(forceRef.current), [tick]);
  const installed = useInvoke(() => api.versionsInstalled(), []);

  const [installingId, setInstallingId] = useState<string | null>(null);
  const [progress, setProgress] = useState<number | null>(null);
  const [progressLabel, setProgressLabel] = useState<string | null>(null);
  const [doneId, setDoneId] = useState<string | null>(null);
  const [installError, setInstallError] = useState<string | null>(null);

  // progress events (shape is defensive: {progress}|{percent}|{downloaded,total}|{id})
  useTauriEvent<Record<string, unknown>>("download-progress", (p) => {
    if (typeof p?.id === "string" && !installingId) setProgressLabel(p.id);
    if (typeof p?.progress === "number") {
      const v = p.progress <= 1 ? p.progress * 100 : p.progress;
      setProgress(v);
    } else if (typeof p?.percent === "number") {
      setProgress(p.percent);
    } else if (typeof p?.downloaded === "number" && typeof p?.total === "number" && p.total > 0) {
      setProgress((p.downloaded / p.total) * 100);
    }
  });

  const installedIds = useMemo(() => new Set((installed.data ?? []).map((v) => v.id)), [installed.data]);
  const javaByVersion = useMemo(() => {
    const m = new Map<string, number | null>();
    for (const v of installed.data ?? []) m.set(v.id, v.java_major);
    return m;
  }, [installed.data]);

  const filtered = useMemo(() => {
    let rows: VersionEntry[] = list.data ?? [];
    if (filter === "release") rows = rows.filter((r) => r.type === "release");
    if (filter === "snapshot") rows = rows.filter((r) => r.type !== "release");
    if (query.trim()) rows = rows.filter((r) => r.id.toLowerCase().includes(query.trim().toLowerCase()));
    return rows;
  }, [list.data, filter, query]);

  const install = async (id: string) => {
    setInstallingId(id);
    setProgress(null);
    setProgressLabel(null);
    setDoneId(null);
    setInstallError(null);
    try {
      await api.versionsInstall(id);
      setDoneId(id);
      await installed.reload();
    } catch (e) {
      setInstallError(errMsg(e));
    } finally {
      setInstallingId(null);
      setProgress(null);
    }
  };

  useEffect(() => {
    if (!doneId) return;
    const id = window.setTimeout(() => setDoneId(null), 5000);
    return () => window.clearTimeout(id);
  }, [doneId]);

  const badgeForType = (type: string) => {
    switch (type) {
      case "release":
        return <Badge tone="ok">{t("versions.type_release")}</Badge>;
      case "snapshot":
        return <Badge tone="accent">{t("versions.type_snapshot")}</Badge>;
      case "old_beta":
        return <Badge tone="muted">{t("versions.type_old_beta")}</Badge>;
      case "old_alpha":
        return <Badge tone="muted">{t("versions.type_old_alpha")}</Badge>;
      default:
        return <Badge tone="muted">{t("versions.type_other")}</Badge>;
    }
  };

  return (
    <div className="page">
      <PageHeader
        title={t("nav.versions")}
        subtitle={t("sub.versions")}
        actions={
          <Button
            size="sm"
            busy={list.loading}
            onClick={() => {
              forceRef.current = true;
              setTick((v) => v + 1);
            }}
          >
            {t("versions.refresh_force")}
          </Button>
        }
      />

      <Card>
        <div className="toolbar">
          <div className="toolbar" style={{ flex: 1, minWidth: 240 }}>
            <SearchGlyph size={16} />
            <input
              className="input"
              placeholder={t("versions.search_hint")}
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>
          <div className="row">
            {(["all", "release", "snapshot"] as Filter[]).map((f) => (
              <button key={f} className={`chip ${filter === f ? "on" : ""}`} onClick={() => setFilter(f)}>
                {t(f === "all" ? "versions.filter_all" : f === "release" ? "versions.filter_release" : "versions.filter_snapshot")}
              </button>
            ))}
          </div>
        </div>
        {installingId && (
          <div className="col" style={{ marginTop: 12 }}>
            <ProgressBar value={progress} label={progressLabel ? t("versions.progress", { id: progressLabel }) : t("versions.progress_unknown")} />
            {!progress && <span className="muted" style={{ fontSize: 11.5 }}>{t("versions.install_note")}</span>}
          </div>
        )}
        {doneId && (
          <div style={{ marginTop: 12 }}>
            <Note tone="ok">{t("versions.install_done", { id: doneId })}</Note>
          </div>
        )}
        {installError && (
          <div style={{ marginTop: 12 }}>
            <ErrorBox error={installError} />
          </div>
        )}
      </Card>

      {list.error ? (
        <ErrorBox error={list.error} onRetry={() => setTick((v) => v + 1)} />
      ) : list.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : filtered.length === 0 ? (
        <EmptyState icon={<VersionsIcon size={30} />} title={t("versions.no_match")} />
      ) : (
        <>
          <div className="row muted" style={{ fontSize: 12.5 }}>
            <span>{t("versions.count_title", { n: filtered.length })}</span>
            <span>·</span>
            <span>{t("versions.installed_count", { n: (installed.data ?? []).length })}</span>
          </div>
          <div className="grid">
            {filtered.slice(0, 120).map((v) => {
              const isInstalled = installedIds.has(v.id);
              const java = javaByVersion.get(v.id);
              const busy = installingId === v.id;
              return (
                <Card key={v.id} className="hover">
                  <div className="row" style={{ justifyContent: "space-between" }}>
                    <strong className="mono">{v.id}</strong>
                    {badgeForType(v.type)}
                  </div>
                  <div className="kv"><span className="kv-k">{t("common.date")}</span><span className="kv-v">{formatDate(v.release_time, "en")}</span></div>
                  {isInstalled && (
                    <div className="row" style={{ marginTop: 6 }}>
                      <Badge tone="primary">{t("versions.installed_badge")}</Badge>
                      {java != null && <Badge tone="accent">{t("versions.installed_java_badge", { n: java })}</Badge>}
                    </div>
                  )}
                  <div style={{ marginTop: 10 }}>
                    {busy ? (
                      <Button size="sm" busy disabled>
                        {t("common.installing")}
                      </Button>
                    ) : isInstalled ? (
                      <Badge tone="primary">{t("common.installed")}</Badge>
                    ) : (
                      <Button size="sm" variant="primary" onClick={() => void install(v.id)}>
                        {t("common.install")}
                      </Button>
                    )}
                  </div>
                </Card>
              );
            })}
          </div>
          {filtered.length > 120 && (
            <p className="muted" style={{ textAlign: "center" }}>
              … +{filtered.length - 120}
            </p>
          )}
        </>
      )}
    </div>
  );
}
