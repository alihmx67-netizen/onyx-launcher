import { useEffect, useMemo, useState } from "react";
import { Badge, Button, Card, Chip, EmptyState, ErrorBox, Field, Note, PageHeader, Select, Spinner } from "./ui";
import { BackIcon, ExternalIcon, ModrinthIcon } from "./icons";
import { useT } from "../i18n";
import type { DictKey } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import type { Instance, ModEntry, ModrinthHit, ModrinthProject, ModrinthVersion } from "../lib/types";
import { formatNumber, stripHtml, timeAgo } from "../lib/utils";
import { useSettings } from "../store/settings";

export type ProjectType = "mod" | "resourcepack" | "shader";

const PAGE_SIZE = 20;

const GAME_VERSIONS = [
  "1.21.4",
  "1.21.3",
  "1.21.1",
  "1.21",
  "1.20.6",
  "1.20.4",
  "1.20.1",
  "1.19.4",
  "1.19.2",
  "1.18.2",
  "1.17.1",
  "1.16.5",
  "1.12.2",
  "1.8.9",
];

const CATEGORIES: Record<ProjectType, string[]> = {
  mod: ["adventure", "technology", "magic", "utility", "decoration", "worldgen", "library", "performance", "optimization", "equipment", "food", "storage"],
  resourcepack: ["8x", "16x", "32x", "64x", "128x", "256x", "512x", "realistic", "simplistic", "vanilla-like", "font", "gui", "sound", "medieval"],
  shader: ["cartoon", "fantasy", "realistic", "semi-realistic", "pbr", "path-tracing", "potato", "performance", "colored lighting", "stylized"],
};

const LOADERS_FOR: Record<ProjectType, string[]> = {
  mod: ["fabric", "quilt", "forge", "neoforge"],
  resourcepack: [],
  shader: [],
};

function siteUrl(type: ProjectType, slug: string): string {
  if (type === "mod") return `https://modrinth.com/mod/${slug}`;
  if (type === "shader") return `https://modrinth.com/shader/${slug}`;
  return `https://modrinth.com/resourcepack/${slug}`;
}

export function ProjectSearch({
  projectType,
  title,
  subtitle,
  noteKey,
  showSafety,
}: {
  projectType: ProjectType;
  title: string;
  subtitle: string;
  noteKey?: DictKey;
  showSafety?: boolean;
}) {
  const t = useT();
  const lang = useSettings((s) => s.lang);

  const [query, setQuery] = useState("");
  const [selLoaders, setSelLoaders] = useState<string[]>([]);
  const [selGVs, setSelGVs] = useState<string[]>([]);
  const [selCats, setSelCats] = useState<string[]>([]);
  const [page, setPage] = useState(0);
  const [tick, setTick] = useState(0);

  const [hits, setHits] = useState<ModrinthHit[] | null>(null);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [detail, setDetail] = useState<ModrinthHit | null>(null);
  const [detailProject, setDetailProject] = useState<ModrinthProject | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<string | null>(null);

  const [versions, setVersions] = useState<ModrinthVersion[]>([]);
  const [versionsLoading, setVersionsLoading] = useState(false);
  const [versionsError, setVersionsError] = useState<string | null>(null);
  const [selectedVersion, setSelectedVersion] = useState<string>("");

  const instances = useInvoke(() => api.instancesList(), []);
  const [instanceId, setInstanceId] = useState("");
  const installedMods = useInvoke(() => (instanceId ? api.modsList(instanceId) : Promise.resolve([])), [instanceId]);

  const selectedInstance = useMemo<Instance | null>(
    () => (instances.data ?? []).find((i) => i.id === instanceId) ?? null,
    [instances.data, instanceId],
  );
  // Versions must target the selected instance (its Minecraft version and
  // loader), not the optional search filters.
  const targetGameVersion = selectedInstance?.mc_version ?? selGVs[0] ?? "";
  const targetLoader = projectType === "mod" ? (selectedInstance?.loader ?? selLoaders[0] ?? "") : "";
  const vanillaBlocked = projectType === "mod" && selectedInstance?.loader === "vanilla";

  const [installing, setInstalling] = useState(false);
  const [installError, setInstallError] = useState<string | null>(null);
  const [installResult, setInstallResult] = useState<string[] | null>(null);

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const runSearch = async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.modrinthSearch({
        query: query.trim(),
        loaders: projectType === "mod" ? selLoaders : [],
        game_versions: selGVs,
        categories: selCats,
        project_type: projectType,
        limit: PAGE_SIZE,
        offset: page * PAGE_SIZE,
      });
      setHits(res.hits ?? []);
      setTotal(res.total_hits ?? 0);
    } catch (e) {
      setError(String(e instanceof Error ? e.message : e));
      setHits(null);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void runSearch();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tick, page]);

  const applyFilters = () => {
    setPage(0);
    setTick((v) => v + 1);
  };

  const toggleIn = (arr: string[], setArr: (v: string[]) => void, v: string) => {
    setArr(arr.includes(v) ? arr.filter((x) => x !== v) : [...arr, v]);
    applyFilters();
  };

  // ── details ──
  const loadVersions = async (hit: ModrinthHit) => {
    setVersionsLoading(true);
    setVersionsError(null);
    try {
      const list = await api.modrinthVersions({
        project: hit.project_id,
        game_version: targetGameVersion,
        loader: targetLoader,
      });
      const sorted = [...(list ?? [])];
      setVersions(sorted);
      setSelectedVersion(sorted.length > 0 ? sorted[0].id : "");
    } catch (e) {
      setVersions([]);
      setSelectedVersion("");
      setVersionsError(String(e instanceof Error ? e.message : e));
    } finally {
      setVersionsLoading(false);
    }
  };

  const openDetail = async (hit: ModrinthHit) => {
    setDetail(hit);
    setDetailProject(null);
    setDetailError(null);
    setVersions([]);
    setSelectedVersion("");
    setInstallResult(null);
    setInstallError(null);
    setDetailLoading(true);
    try {
      const project = await api.modrinthProject(hit.slug);
      setDetailProject(project ?? null);
    } catch (e) {
      setDetailError(String(e instanceof Error ? e.message : e));
    } finally {
      setDetailLoading(false);
    }
  };

  // Re-query versions whenever the target instance (MC version/loader) changes.
  useEffect(() => {
    if (!detail) return;
    void loadVersions(detail);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [detail?.project_id, instanceId, selectedInstance?.mc_version, selectedInstance?.loader]);

  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) setInstanceId(instances.data[0].id);
  }, [instances.data, instanceId]);

  const installedEntry = useMemo<ModEntry | null>(() => {
    if (!detail) return null;
    for (const m of installedMods.data ?? []) {
      if (m.metadata.mod_id === detail.project_id || m.metadata.mod_id === detail.slug) return m;
    }
    return null;
  }, [detail, installedMods.data]);

  const latestVersion = versions[0] ?? null;

  const install = async () => {
    if (!detail || !selectedVersion || !instanceId) return;
    setInstalling(true);
    setInstallError(null);
    setInstallResult(null);
    try {
      const r = await api.modrinthInstall(instanceId, detail.project_id, selectedVersion, projectType);
      setInstallResult(r ?? []);
      void installedMods.reload();
    } catch (e) {
      setInstallError(String(e instanceof Error ? e.message : e));
    } finally {
      setInstalling(false);
    }
  };

  const depLabel = (dt?: string) => {
    switch (dt) {
      case "optional":
        return <Badge tone="accent">{t("common.dep_optional")}</Badge>;
      case "embedded":
        return <Badge tone="muted">{t("common.dep_embedded")}</Badge>;
      case "incompatible":
        return <Badge tone="danger">{t("common.dep_incompatible")}</Badge>;
      default:
        return <Badge tone="primary">{t("common.dep_required")}</Badge>;
    }
  };

  const versionTypeBadge = (vt: string) =>
    vt === "release" ? (
      <Badge tone="ok">{t("modrinth.version_type_release")}</Badge>
    ) : vt === "beta" ? (
      <Badge tone="warn">{t("modrinth.version_type_beta")}</Badge>
    ) : (
      <Badge tone="muted">{t("modrinth.version_type_alpha")}</Badge>
    );

  // ══════ details view ══════
  if (detail) {
    return (
      <div className="page">
        <PageHeader
          title={detail.title}
          subtitle={detail.description}
          actions={
            <>
              <Button size="sm" onClick={() => setDetail(null)} icon={<BackIcon size={15} />}>
                {t("modrinth.back_to_results")}
              </Button>
              <a href={siteUrl(projectType, detail.slug)} target="_blank" rel="noreferrer" className="btn btn-soft btn-sm" style={{ textDecoration: "none" }}>
                <ExternalIcon size={14} /> {t("modrinth.open_site")}
              </a>
            </>
          }
        />

        {showSafety && (
          <Note tone="warn">
            <strong>{t("modrinth.safety_title")}</strong> — {t("modrinth.safety_body")}
          </Note>
        )}

        <div className="row" style={{ alignItems: "flex-start" }}>
          {detail.icon_url ? (
            <img className="project-icon" src={detail.icon_url} alt="" style={{ width: 72, height: 72 }} />
          ) : (
            <div className="project-icon-fallback" style={{ width: 72, height: 72, fontSize: 22 }}>
              {detail.title.slice(0, 2).toUpperCase()}
            </div>
          )}
          <div className="col" style={{ gap: 6 }}>
            <div className="row" style={{ gap: 8 }}>
              <Badge tone="primary">{t("modrinth.downloads_count", { n: formatNumber(detail.downloads, lang) })}</Badge>
              <Badge tone="accent">{t("common.follows")}: {formatNumber(detail.follows, lang)}</Badge>
              <span className="muted" style={{ fontSize: 12 }}>
                {t("modrinth.updated_at")}: {timeAgo(detail.date_modified, lang)}
              </span>
            </div>
            <div className="row" style={{ gap: 6 }}>
              {(detail.categories ?? []).slice(0, 8).map((c) => (
                <span key={c} className="code-inline">{c}</span>
              ))}
            </div>
          </div>
        </div>

        {detailError && <ErrorBox error={detailError} onRetry={() => void openDetail(detail)} />}

        <Card>
          <h3>{t("modrinth.body_title")}</h3>
          {detailLoading ? (
            <Spinner size={16} />
          ) : detailProject?.body ? (
            <p className="lesson-body muted">{stripHtml(detailProject.body).slice(0, 4000)}</p>
          ) : (
            <p className="muted">{t("modrinth.no_body")}</p>
          )}
        </Card>

        <Card>
          <h3>{t("modrinth.install_to")}</h3>
          {instances.error ? (
            <ErrorBox error={instances.error} onRetry={instances.reload} />
          ) : (instances.data ?? []).length === 0 ? (
            <Note tone="warn">{t("modrinth.select_instance_first")}</Note>
          ) : (
            <>
              {selectedInstance && (
                <Note tone={vanillaBlocked ? "warn" : "info"}>
                  {vanillaBlocked
                    ? t("modrinth.vanilla_blocked")
                    : t("modrinth.target_instance", {
                        name: selectedInstance.name,
                        mc: selectedInstance.mc_version,
                        loader: selectedInstance.loader,
                      })}
                </Note>
              )}
            <div className="row" style={{ alignItems: "flex-end" }}>
              <Field label={t("modrinth.choose_instance")}>
                <Select
                  value={instanceId}
                  onChange={(e) => setInstanceId(e.target.value)}
                  options={(instances.data ?? []).map((i) => ({
                    value: i.id,
                    label: `${i.name} — ${i.mc_version} (${i.loader})`,
                  }))}
                  style={{ minWidth: 230 }}
                />
              </Field>
              <Field label={t("modrinth.choose_version")}>
                {versionsLoading ? (
                  <Spinner size={16} />
                ) : versions.length === 0 ? (
                  <span className="muted">
                    {versionsError
                      ? t("common.error")
                      : selectedInstance
                        ? t("modrinth.no_versions_instance", {
                            mc: selectedInstance.mc_version,
                            loader: selectedInstance.loader,
                          })
                        : t("modrinth.no_versions")}
                  </span>
                ) : (
                  <Select
                    value={selectedVersion}
                    onChange={(e) => setSelectedVersion(e.target.value)}
                    options={versions.map((v) => ({
                      value: v.id,
                      label: `${v.version_number} — ${v.version_type} — ${timeAgo(v.date_published, lang)}`,
                    }))}
                    style={{ minWidth: 260 }}
                  />
                )}
              </Field>
              {installedEntry && (
                <Note tone="ok">
                  {t("modrinth.installed_state", { inst: (instances.data ?? []).find((i) => i.id === instanceId)?.name ?? "?", v: installedEntry.metadata.version })}
                </Note>
              )}
              <div style={{ paddingBottom: 12 }}>
                {installedEntry && latestVersion && latestVersion.version_number !== installedEntry.metadata.version ? (
                  <Button variant="accent" busy={installing} disabled={!instanceId || !selectedVersion || vanillaBlocked} onClick={() => void install()}>
                    {t("modrinth.update_btn", { v: latestVersion.version_number })}
                  </Button>
                ) : installedEntry && latestVersion && latestVersion.version_number === installedEntry.metadata.version ? (
                  <Badge tone="ok">{t("modrinth.up_to_date")}</Badge>
                ) : (
                  <Button variant="primary" busy={installing} disabled={!instanceId || !selectedVersion || vanillaBlocked} onClick={() => void install()}>
                    {installing ? t("modrinth.installing") : t("modrinth.install_btn")}
                  </Button>
                )}
              </div>
            </div>
            </>
          )}

          {installError && <ErrorBox error={installError} onRetry={() => setInstallError(null)} />}
          {installResult && (
            <Note tone="ok">{t("modrinth.installed_note", { files: installResult.map((f) => f.split(/[\\/]/).pop() ?? f).join(", ") })}</Note>
          )}

          <hr className="divider" />
          <h3>{t("modrinth.deps_title")}</h3>
          {versionsError && <ErrorBox error={versionsError} onRetry={() => void loadVersions(detail)} />}
          {versionsLoading ? (
            <Spinner size={16} />
          ) : versions.length === 0 ? (
            <p className="muted">{t("modrinth.no_versions")}</p>
          ) : selectedVersion ? (
            (() => {
              const v = versions.find((x) => x.id === selectedVersion);
              if (!v) return null;
              const deps = v.dependencies ?? [];
              return (
                <div className="col" style={{ gap: 8 }}>
                  <div className="row" style={{ gap: 8 }}>
                    {versionTypeBadge(v.version_type)}
                    <span className="mono">{v.version_number}</span>
                    <span className="muted" style={{ fontSize: 12 }}>
                      {v.loaders?.join(", ") || "—"} · {(v.game_versions ?? []).slice(0, 3).join(", ")}
                      {(v.game_versions ?? []).length > 3 ? "…" : ""}
                    </span>
                  </div>
                  {deps.length === 0 ? (
                    <span className="muted">{t("modrinth.deps_none")}</span>
                  ) : (
                    <div className="col" style={{ gap: 4 }}>
                      {deps.map((d, i) => (
                        <div key={i} className="row" style={{ gap: 8 }}>
                          {depLabel(d.dependency_type)}
                          <span className="code-inline">{d.project_id ?? d.version_id ?? "?"}</span>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              );
            })()
          ) : null}
        </Card>
      </div>
    );
  }

  // ══════ search view ══════
  return (
    <div className="page">
      <PageHeader title={title} subtitle={subtitle} />

      {noteKey && <Note tone="info">{t(noteKey)}</Note>}
      {showSafety && (
        <Card className="setup">
          <div className="setup-head">
            <strong>{t("modrinth.safety_title")}</strong>
          </div>
          <p className="muted" style={{ margin: 0 }}>{t("modrinth.safety_body")}</p>
        </Card>
      )}

      <Card>
        <div className="toolbar">
          <div className="toolbar" style={{ flex: 1, minWidth: 240 }}>
            <ModrinthIcon size={17} />
            <input
              className="input"
              placeholder={t(
                projectType === "mod"
                  ? "modrinth.search_hint_mod"
                  : projectType === "resourcepack"
                    ? "modrinth.search_hint_resourcepack"
                    : "modrinth.search_hint_shader",
              )}
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              onKeyDown={(e) => e.key === "Enter" && applyFilters()}
            />
          </div>
          <Button variant="primary" onClick={applyFilters}>
            {t("common.search")}
          </Button>
        </div>

        {projectType === "mod" && (
          <p className="muted" style={{ fontSize: 12.5, marginTop: 10 }}>
            {t("modrinth.onyx_only_note")}
          </p>
        )}
        <div className="col" style={{ gap: 6, marginTop: 10 }}>
          {projectType === "mod" && (
            <div className="row" style={{ gap: 8, alignItems: "flex-start" }}>
              <span className="muted" style={{ fontSize: 12, minWidth: 110 }}>{t("modrinth.loader_filter")}</span>
              <div className="row" style={{ gap: 6 }}>
                {LOADERS_FOR.mod.map((l) => (
                  <Chip key={l} on={selLoaders.includes(l)} onClick={() => toggleIn(selLoaders, setSelLoaders, l)}>
                    {l}
                  </Chip>
                ))}
              </div>
            </div>
          )}
          <div className="row" style={{ gap: 8, alignItems: "flex-start" }}>
            <span className="muted" style={{ fontSize: 12, minWidth: 110 }}>{t("modrinth.gv_filter")}</span>
            <div className="row" style={{ gap: 6 }}>
              {GAME_VERSIONS.slice(0, 8).map((v) => (
                <Chip key={v} on={selGVs.includes(v)} onClick={() => toggleIn(selGVs, setSelGVs, v)}>
                  {v}
                </Chip>
              ))}
            </div>
          </div>
          <div className="row" style={{ gap: 8, alignItems: "flex-start" }}>
            <span className="muted" style={{ fontSize: 12, minWidth: 110 }}>{t("modrinth.categories_filter")}</span>
            <div className="row" style={{ gap: 6 }}>
              {CATEGORIES[projectType].slice(0, 10).map((c) => (
                <Chip key={c} on={selCats.includes(c)} onClick={() => toggleIn(selCats, setSelCats, c)}>
                  {c}
                </Chip>
              ))}
            </div>
          </div>
        </div>
      </Card>

      {error ? (
        <ErrorBox error={error} onRetry={() => setTick((v) => v + 1)} />
      ) : loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (hits ?? []).length === 0 ? (
        <EmptyState icon={<ModrinthIcon size={30} />} title={t("common.no_results")} />
      ) : (
        <>
          <div className="row muted" style={{ fontSize: 12.5, justifyContent: "space-between" }}>
            <span>{t("modrinth.total_results", { n: formatNumber(total, lang) })}</span>
            <span>
              {t("common.page")} {page + 1} / {totalPages}
            </span>
          </div>
          <div className="modrinth-grid">
            {(hits ?? []).map((h) => (
              <Card key={h.project_id} className="hover" onClick={() => void openDetail(h)}>
                <div className="project-head">
                  {h.icon_url ? (
                    <img className="project-icon" src={h.icon_url} alt="" />
                  ) : (
                    <div className="project-icon-fallback">{h.title.slice(0, 2).toUpperCase()}</div>
                  )}
                  <div style={{ minWidth: 0 }}>
                    <strong style={{ display: "block", overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{h.title}</strong>
                    <span className="muted" style={{ fontSize: 11.5 }}>{h.author}</span>
                  </div>
                </div>
                <p className="muted" style={{ fontSize: 12.5, margin: 0, display: "-webkit-box", WebkitLineClamp: 2, WebkitBoxOrient: "vertical", overflow: "hidden" }}>
                  {h.description}
                </p>
                <div className="row" style={{ gap: 8 }}>
                  <Badge tone="primary">{t("modrinth.downloads_count", { n: formatNumber(h.downloads, lang) })}</Badge>
                  {h.follows > 0 && <Badge tone="accent">{formatNumber(h.follows, lang)} ♥</Badge>}
                </div>
              </Card>
            ))}
          </div>
          <div className="row" style={{ justifyContent: "center", gap: 10 }}>
            <Button size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
              {t("common.prev")}
            </Button>
            <span className="muted" style={{ fontSize: 12.5 }}>
              {t("common.page")} {page + 1} / {totalPages}
            </span>
            <Button size="sm" disabled={page + 1 >= totalPages} onClick={() => setPage((p) => p + 1)}>
              {t("common.next")}
            </Button>
          </div>
        </>
      )}
    </div>
  );
}
