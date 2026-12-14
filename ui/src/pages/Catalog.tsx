import { useEffect, useMemo, useState } from "react";
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBox,
  Field,
  Note,
  PageHeader,
  Select,
  Spinner,
  TextInput,
} from "../components/ui";
import { ModsIcon, PackageIcon, RefreshIcon, SearchIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useAction, useInvoke } from "../lib/hooks";
import type { CatalogMod } from "../lib/types";
import { formatBytes } from "../lib/utils";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";

/** Real compatibility reason, localized; the backend still enforces it. */
function incompatibilityReason(item: CatalogMod, instance: { loader: string; mc_version: string } | null, t: ReturnType<typeof useT>): string | null {
  if (!instance) return null;
  if (instance.loader === "vanilla") return t("catalog.reason_vanilla");
  if (item.loaders.length > 0 && !item.loaders.some((l) => l === "*" || l.toLowerCase() === instance.loader.toLowerCase())) {
    return t("catalog.reason_loader", { l: item.loaders.join(", ") });
  }
  if (item.game_versions.length > 0 && !item.game_versions.some((v) => v === "*" || v === instance.mc_version)) {
    return t("catalog.reason_game", { v: item.game_versions.join(", ") });
  }
  if (item.incompatibility) return item.incompatibility;
  return item.compatible ? null : t("catalog.incompatible_generic");
}

export default function Catalog() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const { navigate } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const [instanceId, setInstanceId] = useState("");
  const [query, setQuery] = useState("");
  const [category, setCategory] = useState("");
  const [notice, setNotice] = useState<string | null>(null);
  const [installingId, setInstallingId] = useState<string | null>(null);

  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) setInstanceId(instances.data[0].id);
  }, [instances.data, instanceId]);

  const catalog = useInvoke(async () => {
    // Tag the answer with the instance it was computed for, so a slow response
    // from the previous selection can never drive the new instance's buttons.
    const requestedFor = instanceId;
    return { requestedFor, result: await api.modsCatalog(instanceId || undefined) };
  }, [instanceId]);
  const data = catalog.data?.requestedFor === instanceId ? catalog.data.result : null;
  const installAct = useAction();

  const instance = useMemo(
    () => (instances.data ?? []).find((i) => i.id === instanceId) ?? null,
    [instances.data, instanceId],
  );

  const categories = useMemo(() => {
    const set = new Set<string>();
    for (const m of data?.mods ?? []) for (const c of m.categories) if (c) set.add(c);
    return [...set].sort((a, b) => a.localeCompare(b));
  }, [data]);

  const mods = useMemo(() => {
    const q = query.trim().toLowerCase();
    return (data?.mods ?? []).filter((m) => {
      if (category && !m.categories.includes(category)) return false;
      if (!q) return true;
      return (
        m.name.toLowerCase().includes(q) ||
        m.id.toLowerCase().includes(q) ||
        m.summary.toLowerCase().includes(q) ||
        m.authors.some((a) => a.toLowerCase().includes(q))
      );
    });
  }, [data, category, query]);

  const install = async (item: CatalogMod) => {
    setNotice(null);
    if (!instanceId) {
      setNotice(t("catalog.select_instance_first"));
      return;
    }
    setInstallingId(item.id);
    await installAct.run(
      () => api.modsCatalogInstall(instanceId, item.id),
      () => {
        setNotice(t(item.update_available ? "catalog.update_ok" : "catalog.install_ok", { n: item.name }));
        void catalog.reload();
      },
    );
    setInstallingId(null);
  };

  const setup = (
    <Card className="setup">
      <div className="setup-head">
        <PackageIcon size={20} />
        <Badge tone="warn">{t("common.setup_needed")}</Badge>
      </div>
      <h3>{t("catalog.not_configured_title")}</h3>
      <p className="muted">{t("catalog.not_configured_body")}</p>
      <p style={{ marginBottom: 4 }}>
        <strong>{t("catalog.env_example")}</strong>
      </p>
      <pre dir="ltr">{`$env:ONYX_MODS_CATALOG_URL = "https://cdn.example.com/mods/catalog.json"
# restart ONYX Launcher`}</pre>
      <Note tone="info">{t("catalog.not_configured_note")}</Note>
    </Card>
  );

  return (
    <div className="page">
      <PageHeader
        title={t("nav.catalog")}
        subtitle={t("sub.catalog")}
        actions={
          <div className="row" style={{ gap: 8 }}>
            <Button size="sm" onClick={() => navigate("/mods")} icon={<ModsIcon size={15} />}>
              {t("catalog.manage_mods")}
            </Button>
            <Button size="sm" busy={catalog.loading} onClick={() => catalog.reload()} icon={<RefreshIcon size={15} />}>
              {t("common.refresh")}
            </Button>
          </div>
        }
      />

      {catalog.error && <ErrorBox error={catalog.error} onRetry={catalog.reload} />}

      {catalog.loading && !data ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : !data?.configured ? (
        setup
      ) : (
        <>
          <Card>
            <div className="toolbar">
              <Field label={t("catalog.instance")}>
                <Select
                  value={instanceId}
                  onChange={(e) => setInstanceId(e.target.value)}
                  placeholder={t("catalog.no_instance_option")}
                  options={(instances.data ?? []).map((i) => ({
                    value: i.id,
                    label: `${i.name} — ${i.mc_version} (${i.loader})`,
                  }))}
                  style={{ minWidth: 240 }}
                />
              </Field>
              <Field label={t("catalog.search_label")}>
                <div className="row" style={{ gap: 6 }}>
                  <SearchIcon size={15} />
                  <TextInput
                    value={query}
                    onChange={(e) => setQuery(e.target.value)}
                    placeholder={t("catalog.search_placeholder")}
                    style={{ minWidth: 220 }}
                  />
                </div>
              </Field>
              {!instanceId && <span className="muted">{t("catalog.no_instance_hint")}</span>}
            </div>
            {instanceId && (
              <div className="row" style={{ gap: 8, marginTop: 8 }}>
                <span className="muted" style={{ fontSize: 12.5 }}>{t("catalog.compat_for", { n: instance?.name ?? "?" })}</span>
                <Badge tone="accent">{instance?.mc_version ?? "?"}</Badge>
                <Badge tone="muted">{instance?.loader ?? "?"}</Badge>
              </div>
            )}
            {notice && <Note tone="ok">{notice}</Note>}
            {installingId && <Note tone="info">{t("catalog.installing_note")}</Note>}
            {installAct.error && <ErrorBox error={installAct.error} />}
          </Card>

          {categories.length > 0 && (
            <div className="row" style={{ gap: 6, flexWrap: "wrap" }}>
              <button className={`chip ${category === "" ? "on" : ""}`} onClick={() => setCategory("")}>
                {t("catalog.all_categories")}
              </button>
              {categories.map((c) => (
                <button key={c} className={`chip ${category === c ? "on" : ""}`} onClick={() => setCategory(c)}>
                  {c}
                </button>
              ))}
            </div>
          )}

          {catalog.loading ? (
            <div className="page-loading">
              <Spinner size={22} />
            </div>
          ) : mods.length === 0 ? (
            <EmptyState icon={<PackageIcon size={30} />} title={t("catalog.empty_title")}>
              {t("catalog.empty_hint")}
            </EmptyState>
          ) : (
            <div className="col">
              {mods.map((m) => {
                const reason = incompatibilityReason(m, instance, t);
                const busy = installingId === m.id;
                return (
                  <Card key={m.id} className="hover">
                    <div className="row" style={{ gap: 12, alignItems: "flex-start" }}>
                      {m.icon_url ? (
                        <img
                          src={m.icon_url}
                          alt=""
                          width={48}
                          height={48}
                          style={{ borderRadius: 10, border: "1px solid var(--border)", objectFit: "cover" }}
                          onError={(e) => {
                            (e.target as HTMLImageElement).style.display = "none";
                          }}
                        />
                      ) : (
                        <div className="empty-icon" style={{ width: 48, height: 48, margin: 0 }}>
                          <PackageIcon size={22} />
                        </div>
                      )}
                      <div className="col" style={{ gap: 4, flex: 1, minWidth: 0 }}>
                        <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
                          <strong>{m.name}</strong>
                          <Badge tone="muted">{m.version}</Badge>
                          {m.installed && !m.update_available && <Badge tone="ok">{t("catalog.installed_badge")}</Badge>}
                          {m.update_available && (
                            <Badge tone="warn">{t("catalog.update_badge", { v: m.installed_version ?? "?" })}</Badge>
                          )}
                          {reason ? (
                            <Badge tone="danger">{t("catalog.incompatible_badge")}</Badge>
                          ) : instanceId ? (
                            <Badge tone="primary">{t("catalog.compatible_badge")}</Badge>
                          ) : null}
                        </div>
                        {m.summary && <span className="muted" style={{ fontSize: 12.5 }}>{m.summary}</span>}
                        <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
                          {m.authors.length > 0 && (
                            <span className="muted" style={{ fontSize: 11.5 }}>{t("catalog.by", { a: m.authors.join(", ") })}</span>
                          )}
                          {m.loaders.map((l) => (
                            <span key={l} className="code-inline">{l}</span>
                          ))}
                          {m.game_versions.slice(0, 4).map((v) => (
                            <span key={v} className="code-inline">{v}</span>
                          ))}
                          {m.game_versions.length > 4 && <span className="muted" style={{ fontSize: 11.5 }}>+{m.game_versions.length - 4}</span>}
                        </div>
                        <div className="row" style={{ gap: 12, fontSize: 12 }} dir="ltr">
                          <span className="mono">{m.file_name}</span>
                          <span className="muted">{formatBytes(m.size, lang)}</span>
                          <span className="muted" title={m.sha256}>SHA-256 {m.sha256.slice(0, 12)}…</span>
                        </div>
                        {reason && <span style={{ fontSize: 12, color: "var(--danger, #ff6b6b)" }}>{reason}</span>}
                        {m.description && m.description !== m.summary && (
                          <details>
                            <summary className="muted" style={{ fontSize: 12, cursor: "pointer" }}>{t("catalog.details")}</summary>
                            <p className="muted" style={{ fontSize: 12.5, whiteSpace: "pre-wrap" }}>{m.description}</p>
                          </details>
                        )}
                      </div>
                      <div className="col" style={{ alignItems: "flex-end", gap: 8 }}>
                        {m.installed && !m.update_available ? (
                          <Badge tone="ok">{t("catalog.installed_badge")}</Badge>
                        ) : (
                          <Button
                            size="sm"
                            variant="primary"
                            busy={busy}
                            disabled={Boolean(reason) || !instanceId || installAct.busy}
                            onClick={() => void install(m)}
                          >
                            {t(m.update_available ? "catalog.update" : "catalog.install")}
                          </Button>
                        )}
                      </div>
                    </div>
                  </Card>
                );
              })}
            </div>
          )}
        </>
      )}
    </div>
  );
}
