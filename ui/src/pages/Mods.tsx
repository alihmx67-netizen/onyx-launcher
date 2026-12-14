import { useEffect, useRef, useState } from "react";
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBox,
  Field,
  IconBtn,
  Modal,
  Note,
  PageHeader,
  Select,
  Spinner,
  Tabs,
  Toggle,
} from "../components/ui";
import { ModsIcon, PlusIcon, TrashIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useAction, useInvoke } from "../lib/hooks";
import type { ModEntry } from "../lib/types";
import { formatBytes } from "../lib/utils";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";

export default function Mods() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const { navigate } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const [instanceId, setInstanceId] = useState("");
  const [tab, setTab] = useState("list");
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) setInstanceId(instances.data[0].id);
  }, [instances.data, instanceId]);

  const mods = useInvoke(() => (instanceId ? api.modsList(instanceId) : Promise.resolve([])), [instanceId]);
  const conflicts = useInvoke(() => (instanceId ? api.modsConflicts(instanceId) : Promise.resolve([])), [instanceId]);

  const toggleAct = useAction();
  const removeAct = useAction();
  const installAct = useAction();
  const fileRef = useRef<HTMLInputElement>(null);

  const installFromFile = async (file: File) => {
    setNotice(null);
    if (!instanceId) return;
    if (!file.name.toLowerCase().endsWith(".jar")) {
      setNotice(null);
      installAct.clearError();
      return;
    }
    const buffer = await file.arrayBuffer();
    const bytes = Array.from(new Uint8Array(buffer));
    await installAct.run(
      () => api.modsInstallFile(instanceId, file.name, bytes),
      () => {
        setNotice(t("mods.installed_file", { n: file.name }));
        void mods.reload();
        void conflicts.reload();
      },
    );
  };

  const toggle = async (m: ModEntry, enable: boolean) => {
    setNotice(null);
    await toggleAct.run(
      () => api.modsToggle(instanceId, m.metadata.file_name, enable),
      () => {
        setNotice(t(enable ? "mods.toggled_on" : "mods.toggled_off", { n: m.metadata.name }));
        void mods.reload();
      },
    );
  };

  const remove = (m: ModEntry) => {
    setNotice(null);
    if (!window.confirm(t("mods.remove_confirm", { n: m.metadata.name }))) return;
    void removeAct.run(
      () => api.modsRemove(instanceId, m.metadata.file_name),
      () => {
        setNotice(t("mods.removed_note", { n: m.metadata.name }));
        void mods.reload();
      },
    );
  };

  const envLabel = (env: string) =>
    env === "client" ? t("mods.env_client") : env === "server" ? t("mods.env_server") : env === "both" ? t("mods.env_both") : t("mods.env_other");

  return (
    <div className="page">
      <PageHeader
        title={t("nav.mods")}
        subtitle={t("sub.mods")}
        actions={
          <div className="row" style={{ gap: 8 }}>
            <input
              ref={fileRef}
              type="file"
              accept=".jar"
              style={{ display: "none" }}
              onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) void installFromFile(file);
                e.target.value = "";
              }}
            />
            <Button
              size="sm"
              onClick={() => fileRef.current?.click()}
              busy={installAct.busy}
              disabled={!instanceId}
              icon={<PlusIcon size={15} />}
            >
              {t("mods.install_file")}
            </Button>
            <Button size="sm" onClick={() => navigate("/catalog")}>
              {t("mods.go_catalog")}
            </Button>
            <Button size="sm" variant="primary" onClick={() => navigate("/modrinth")}>
              {t("mods.go_modrinth")}
            </Button>
          </div>
        }
      />

      {instances.error && <ErrorBox error={instances.error} onRetry={instances.reload} />}
      {(instances.data ?? []).length === 0 && !instances.loading ? (
        <EmptyState icon={<ModsIcon size={32} />} title={t("instances.empty_title")}>
          {t("instances.empty_hint")}
        </EmptyState>
      ) : (
        <>
          <Card>
            <div className="toolbar">
              <Field label={t("mods.pick_instance")}>
                <Select
                  value={instanceId}
                  onChange={(e) => setInstanceId(e.target.value)}
                  options={(instances.data ?? []).map((i) => ({
                    value: i.id,
                    label: `${i.name} — ${i.mc_version} (${i.loader})`,
                  }))}
                  style={{ minWidth: 250 }}
                />
              </Field>
              {!instanceId && <span className="muted">{t("mods.no_instance")}</span>}
            </div>
            {notice && <Note tone="ok">{notice}</Note>}
            {installAct.error && <ErrorBox error={installAct.error} onRetry={installAct.clearError} />}
          </Card>

          {instanceId && (
            <>
              <Tabs
                tabs={[
                  { id: "list", label: `${t("mods.tab_list")} (${(mods.data ?? []).length})` },
                  { id: "conflicts", label: t("mods.tab_conflicts") },
                ]}
                active={tab}
                onChange={setTab}
              />

              {tab === "list" ? (
                mods.error ? (
                  <ErrorBox error={mods.error} onRetry={mods.reload} />
                ) : mods.loading ? (
                  <div className="page-loading">
                    <Spinner size={22} />
                  </div>
                ) : (mods.data ?? []).length === 0 ? (
                  <EmptyState icon={<ModsIcon size={30} />} title={t("mods.empty_title")}>
                    {t("mods.empty_hint")}
                  </EmptyState>
                ) : (
                  <div className="col">
                    {(mods.data ?? []).map((m) => (
                      <Card key={m.metadata.file_name} className="hover">
                        <div className="row" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
                          <div className="col" style={{ gap: 4, flex: 1, minWidth: 0 }}>
                            <div className="row" style={{ gap: 8 }}>
                              <strong>{m.metadata.name}</strong>
                              <Badge tone="muted">{m.metadata.version}</Badge>
                              <Badge tone="accent">{envLabel(m.metadata.environment)}</Badge>
                              {m.metadata.valid ? (
                                <Badge tone="ok">{t("mods.valid_badge")}</Badge>
                              ) : (
                                <Badge tone="danger">{t("mods.invalid_badge")}</Badge>
                              )}
                              {m.issues.length > 0 && <Badge tone="warn">{t("mods.issues_badge", { n: m.issues.length })}</Badge>}
                            </div>
                            {m.metadata.description && (
                              <span className="muted" style={{ fontSize: 12.5 }}>{m.metadata.description}</span>
                            )}
                            <div className="row" style={{ gap: 12, fontSize: 12 }} dir="ltr">
                              <span className="mono">{m.metadata.file_name}</span>
                              <span className="muted">{formatBytes(m.metadata.file_size, lang)}</span>
                            </div>
                            {(m.metadata.dependencies_required ?? []).length > 0 && (
                              <div className="row" style={{ gap: 6 }}>
                                <span className="muted" style={{ fontSize: 12 }}>{t("mods.deps_required")}:</span>
                                {m.metadata.dependencies_required.map((d) => (
                                  <span key={d} className="code-inline">{d}</span>
                                ))}
                              </div>
                            )}
                            {(m.metadata.conflicts ?? []).length > 0 && (
                              <div className="row" style={{ gap: 6 }}>
                                <span className="muted" style={{ fontSize: 12 }}>{t("mods.conflicts_with")}:</span>
                                {m.metadata.conflicts.map((d) => (
                                  <span key={d} className="code-inline">{d}</span>
                                ))}
                              </div>
                            )}
                            {(m.metadata.validation_errors ?? []).length > 0 && (
                              <ul className="suggestions muted" style={{ fontSize: 12 }}>
                                {m.metadata.validation_errors.map((e, i) => (
                                  <li key={i}>{e}</li>
                                ))}
                              </ul>
                            )}
                            {m.issues.length > 0 && (
                              <ul className="suggestions muted" style={{ fontSize: 12 }}>
                                {m.issues.map((e, i) => (
                                  <li key={i}>{e}</li>
                                ))}
                              </ul>
                            )}
                          </div>
                          <div className="col" style={{ alignItems: "flex-end", gap: 8 }}>
                            <Toggle checked={m.enabled} onChange={(v) => void toggle(m, v)} label={m.enabled ? t("mods.enabled_on") : t("mods.enabled_off")} />
                            <IconBtn title={t("common.remove")} className="btn-danger" onClick={() => remove(m)}>
                              <TrashIcon size={15} />
                            </IconBtn>
                          </div>
                        </div>
                      </Card>
                    ))}
                  </div>
                )
              ) : conflicts.error ? (
                <ErrorBox error={conflicts.error} onRetry={conflicts.reload} />
              ) : conflicts.loading ? (
                <div className="page-loading">
                  <Spinner size={22} />
                </div>
              ) : (conflicts.data ?? []).length === 0 ? (
                <EmptyState icon={<ModsIcon size={30} />} title={t("mods.conflicts_empty")}>
                  {t("mods.conflicts_hint")}
                </EmptyState>
              ) : (
                <div className="col">
                  {(conflicts.data ?? []).map((c, i) => (
                    <Card key={i}>
                      <div className="row" style={{ gap: 8 }}>
                        <Badge tone="danger">{c.kind}</Badge>
                        <span>{c.message}</span>
                      </div>
                      <div className="row" style={{ gap: 6, marginTop: 8 }}>
                        {c.mods.map((mm) => (
                          <span key={mm} className="code-inline">{mm}</span>
                        ))}
                      </div>
                    </Card>
                  ))}
                </div>
              )}
            </>
          )}
        </>
      )}
    </div>
  );
}
