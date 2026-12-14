import { useEffect, useState } from "react";
import {
  Badge,
  Button,
  Card,
  CopyButton,
  EmptyState,
  ErrorBox,
  Field,
  IconBtn,
  Modal,
  Note,
  PageHeader,
  Select,
  Spinner,
  TextArea,
  TextInput,
  Toggle,
} from "../components/ui";
import {
  CopyIcon,
  EditIcon,
  ExternalIcon,
  InstancesIcon,
  PlayOutlineIcon,
  PlusIcon,
  RefreshIcon,
  ShieldIcon,
  TrashIcon,
} from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useAction, useInvoke } from "../lib/hooks";
import { loaderLabel } from "../lib/loaderLabel";
import type { Instance } from "../lib/types";
import { formatMb, timeAgo } from "../lib/utils";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";

const LOADER_OPTIONS = [
  { value: "fabric", label: "Fabric" },
  { value: "vanilla", label: "Vanilla" },
] as const;

export default function Instances() {
  const t = useT();
  const { navigate } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const versions = useInvoke(() => api.versionsList(false), []);
  const [notice, setNotice] = useState<string | null>(null);

  const [createOpen, setCreateOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [editTarget, setEditTarget] = useState<Instance | null>(null);
  const [cloneTarget, setCloneTarget] = useState<Instance | null>(null);
  const [backupTarget, setBackupTarget] = useState<Instance | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<Instance | null>(null);
  const [restoreError, setRestoreError] = useState<string | null>(null);

  const done = (msg: string) => {
    setNotice(msg);
    void instances.reload();
  };

  return (
    <div className="page">
      <PageHeader
        title={t("nav.instances")}
        subtitle={t("sub.instances")}
        actions={
          <>
            <Button size="sm" onClick={() => setImportOpen(true)} icon={<ExternalIcon size={15} />}>
              {t("instances.import_title")}
            </Button>
            <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)} icon={<PlusIcon size={15} />}>
              {t("instances.create_title")}
            </Button>
          </>
        }
      />

      {notice && <Note tone="ok">{notice}</Note>}
      {instances.error && <ErrorBox error={instances.error} onRetry={instances.reload} />}

      {instances.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (instances.data ?? []).length === 0 ? (
        <EmptyState icon={<InstancesIcon size={32} />} title={t("instances.empty_title")}>
          {t("instances.empty_hint")}
        </EmptyState>
      ) : (
        <div className="grid">
          {(instances.data ?? []).map((inst) => (
            <InstanceCard
              key={inst.id}
              inst={inst}
              onPlay={() => navigate("/play", { instance: inst.id })}
              onEdit={() => setEditTarget(inst)}
              onClone={() => setCloneTarget(inst)}
              onBackup={() => setBackupTarget(inst)}
              onDelete={() => setDeleteTarget(inst)}
              onRestore={async () => {
                try {
                  const r = await api.instancesRestore(inst.id);
                  done(t("instances.restored_note", { p: r.path }));
                } catch (e) {
                  setNotice(null);
                  setRestoreError(errMsg(e));
                }
              }}
              onExport={async () => {
                try {
                  const r = await api.instancesExport(inst.id);
                  done(t("instances.exported_note", { p: r.path }));
                } catch (e) {
                  setNotice(null);
                  setRestoreError(errMsg(e));
                }
              }}
            />
          ))}
        </div>
      )}
      {restoreError && <ErrorBox error={restoreError} onRetry={() => setRestoreError(null)} />}

      {createOpen && (
        <CreateModal
          versions={(versions.data ?? []).map((v) => v.id)}
          onClose={() => setCreateOpen(false)}
          onCreated={(inst) => {
            setCreateOpen(false);
            done(t("instances.created_note", { n: inst.name }));
          }}
        />
      )}
      {importOpen && (
        <ImportModal
          onClose={() => setImportOpen(false)}
          onImported={(inst) => {
            setImportOpen(false);
            done(t("instances.imported_note", { n: inst.name }));
          }}
        />
      )}
      {editTarget && (
        <EditModal
          inst={editTarget}
          onClose={() => setEditTarget(null)}
          onSaved={() => {
            setEditTarget(null);
            done(t("instances.updated_note"));
          }}
        />
      )}
      {cloneTarget && (
        <CloneModal
          inst={cloneTarget}
          onClose={() => setCloneTarget(null)}
          onCloned={(inst) => {
            setCloneTarget(null);
            done(t("instances.cloned_note", { n: inst.name }));
          }}
        />
      )}
      {backupTarget && (
        <BackupModal
          inst={backupTarget}
          onClose={() => setBackupTarget(null)}
          onDone={(path) => {
            setBackupTarget(null);
            done(t("instances.backuped_note", { p: path }));
          }}
        />
      )}
      {deleteTarget && (
        <DeleteModal
          inst={deleteTarget}
          onClose={() => setDeleteTarget(null)}
          onDeleted={() => {
            setDeleteTarget(null);
            done(t("instances.deleted_note"));
          }}
        />
      )}
    </div>
  );
}

function InstanceCard({
  inst,
  onPlay,
  onEdit,
  onClone,
  onBackup,
  onRestore,
  onExport,
  onDelete,
}: {
  inst: Instance;
  onPlay: () => void;
  onEdit: () => void;
  onClone: () => void;
  onBackup: () => void;
  onRestore: () => void;
  onExport: () => void;
  onDelete: () => void;
}) {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const [iconOk, setIconOk] = useState(true);
  const showIcon = Boolean(inst.icon) && iconOk;
  return (
    <Card className="hover">
      <div className="row" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
        <div className="row" style={{ gap: 10 }}>
          {showIcon ? (
            <img
              className="project-icon"
              src={inst.icon}
              alt=""
              onError={() => setIconOk(false)}
              style={{ width: 40, height: 40, borderRadius: 10, objectFit: "cover" }}
            />
          ) : (
            <div className="project-icon-fallback" style={{ width: 40, height: 40 }}>
              {inst.name.slice(0, 2).toUpperCase()}
            </div>
          )}
          <div>
            <strong>{inst.name}</strong>
            <div className="muted" style={{ fontSize: 12 }}>
              {inst.mc_version} ·{" "}
              {inst.loader_version
                ? t("instances.loader_badge", { loader: loaderLabel(inst.loader), v: inst.loader_version })
                : `${loaderLabel(inst.loader)} · ${t("instances.loader_vshort")}`}
            </div>
          </div>
        </div>
        <Badge tone="muted">{formatMb(inst.ram_mb, lang)}</Badge>
      </div>
      <hr className="divider" />
      <div className="kv"><span className="kv-k">{t("common.ram")}</span><span className="kv-v">{t("instances.ram_display", { n: inst.ram_mb })}</span></div>
      <div className="kv"><span className="kv-k">{t("common.resolution")}</span><span className="kv-v">{inst.width}×{inst.height}{inst.fullscreen ? " · FS" : ""}</span></div>
      <div className="kv"><span className="kv-k">{t("common.last_played")}</span><span className="kv-v">{timeAgo(inst.last_played, lang)}</span></div>
      {inst.notes && <div className="kv"><span className="kv-k">{t("common.notes")}</span><span className="kv-v">{inst.notes}</span></div>}
      <div className="row" style={{ marginTop: 10, gap: 6 }}>
        <Button size="sm" variant="primary" onClick={onPlay} icon={<PlayOutlineIcon size={14} />}>
          {t("instances.play_btn")}
        </Button>
        <IconBtn title={t("common.edit")} onClick={onEdit}><EditIcon size={15} /></IconBtn>
        <IconBtn title={t("instances.clone_btn")} onClick={onClone}><CopyIcon size={15} /></IconBtn>
        <IconBtn title={t("instances.backup_btn")} onClick={onBackup}><ShieldIcon size={15} /></IconBtn>
        <IconBtn title={t("instances.export_btn")} onClick={onExport}><ExternalIcon size={15} /></IconBtn>
        <IconBtn title={t("instances.restore_btn")} onClick={onRestore}><RefreshIcon size={15} /></IconBtn>
        <span className="spacer" />
        <IconBtn title={t("common.delete")} onClick={onDelete} className="btn-danger"><TrashIcon size={15} /></IconBtn>
      </div>
    </Card>
  );
}

function CreateModal({
  versions,
  onClose,
  onCreated,
}: {
  versions: string[];
  onClose: () => void;
  onCreated: (inst: Instance) => void;
}) {
  const t = useT();
  const act = useAction();
  const [name, setName] = useState("");
  const [mcVersion, setMcVersion] = useState("");
  const [loader, setLoader] = useState<string>("fabric");
  const [loaderVersion, setLoaderVersion] = useState("");
  const [fabricBuilds, setFabricBuilds] = useState<{ version: string; stable: boolean }[]>([]);
  const [fabricBuildsError, setFabricBuildsError] = useState<string | null>(null);
  const releases = versions.filter((v) => /^\d/.test(v) && !v.includes("w"));
  const nameInvalid = name.trim().length === 0;
  const versionInvalid = mcVersion.trim().length === 0;

  useEffect(() => {
    if (loader !== "fabric") {
      setFabricBuilds([]);
      setFabricBuildsError(null);
      return;
    }
    const mc = mcVersion.trim();
    if (!mc) return;
    let alive = true;
    const timer = window.setTimeout(() => {
      api
        .fabricVersionsList(mc)
        .then((list) => {
          if (alive) {
            setFabricBuilds(list);
            setFabricBuildsError(null);
          }
        })
        .catch((e) => {
          if (alive) {
            setFabricBuilds([]);
            setFabricBuildsError(errMsg(e));
          }
        });
    }, 400);
    return () => {
      alive = false;
      window.clearTimeout(timer);
    };
  }, [loader, mcVersion]);

  const latestStable = fabricBuilds.find((b) => b.stable)?.version ?? fabricBuilds[0]?.version ?? "";

  const submit = async () => {
    if (nameInvalid || versionInvalid) return;
    await act.run(
      () =>
        api.instancesCreate({
          name: name.trim(),
          mc_version: mcVersion.trim(),
          loader,
          loader_version: loaderVersion.trim() ? loaderVersion.trim() : undefined,
        }),
      onCreated,
    );
  };

  return (
    <Modal open onClose={onClose} title={t("instances.create_title")}>
      <Field label={t("instances.name_label")}>
        <TextInput value={name} onChange={(e) => setName(e.target.value)} placeholder="My World" />
      </Field>
      <Field label={t("instances.version_label")} hint={releases.length === 0 ? t("instances.no_versions_hint") : t("instances.select_hint")}>
        <TextInput
          value={mcVersion}
          onChange={(e) => setMcVersion(e.target.value)}
          placeholder="1.21.1"
          list="onyx-version-list"
        />
        <datalist id="onyx-version-list">
          {releases.slice(0, 60).map((v) => (
            <option key={v} value={v} />
          ))}
        </datalist>
      </Field>
      <Field label={t("instances.loader_label")}>
        <Select
          value={loader}
          onChange={(e) => {
            setLoader(e.target.value);
            setLoaderVersion("");
          }}
          options={LOADER_OPTIONS.map((l) => ({ value: l.value, label: l.label }))}
        />
      </Field>
      {loader === "fabric" && (
        <>
          <Note tone="info">{t("instances.fabric_optional_note")}</Note>
          <Field
            label={`${t("instances.loader_version_label")} (${t("common.optional")})`}
            hint={latestStable ? t("instances.fabric_latest_hint", { v: latestStable }) : t("instances.fabric_builds_unavailable")}
          >
            <TextInput
              value={loaderVersion}
              onChange={(e) => setLoaderVersion(e.target.value)}
              placeholder={latestStable || "0.20.1"}
              list="onyx-fabric-build-list"
            />
            <datalist id="onyx-fabric-build-list">
              {fabricBuilds.slice(0, 40).map((b) => (
                <option key={b.version} value={b.version} />
              ))}
            </datalist>
          </Field>
          {fabricBuildsError && <ErrorBox error={fabricBuildsError} onRetry={() => setFabricBuildsError(null)} />}
        </>
      )}
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button variant="primary" busy={act.busy} disabled={nameInvalid || versionInvalid} onClick={() => void submit()}>
          {t("common.create")}
        </Button>
      </div>
    </Modal>
  );
}

function ImportModal({ onClose, onImported }: { onClose: () => void; onImported: (inst: Instance) => void }) {
  const t = useT();
  const act = useAction();
  const [path, setPath] = useState("");
  return (
    <Modal open onClose={onClose} title={t("instances.import_title")}>
      <Field label={t("instances.import_path_label")}>
        <TextInput value={path} onChange={(e) => setPath(e.target.value)} dir="ltr" placeholder="C:\\backups\\my-inst.zip" />
      </Field>
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button
          variant="primary"
          busy={act.busy}
          disabled={!path.trim()}
          onClick={() => void act.run(() => api.instancesImport(path.trim()), onImported)}
        >
          {t("common.open")}
        </Button>
      </div>
    </Modal>
  );
}

function EditModal({ inst, onClose, onSaved }: { inst: Instance; onClose: () => void; onSaved: () => void }) {
  const t = useT();
  const act = useAction();
  const [ram, setRam] = useState(String(inst.ram_mb));
  const [width, setWidth] = useState(String(inst.width));
  const [height, setHeight] = useState(String(inst.height));
  const [fullscreen, setFullscreen] = useState(inst.fullscreen);
  const [args, setArgs] = useState((inst.extra_game_args ?? []).join("\n"));
  const [env, setEnv] = useState(
    Object.entries(inst.env ?? {})
      .map(([k, v]) => `${k}=${v}`)
      .join("\n"),
  );
  const [notes, setNotes] = useState(inst.notes ?? "");
  const [javaOverride, setJavaOverride] = useState(inst.java_override ?? "");
  const [icon, setIcon] = useState(inst.icon ?? "");

  const submit = async () => {
    const envObj: Record<string, string> = {};
    for (const line of env.split("\n")) {
      const idx = line.indexOf("=");
      if (idx > 0) envObj[line.slice(0, idx).trim()] = line.slice(idx + 1).trim();
    }
    const argList = args
      .split("\n")
      .map((a) => a.trim())
      .filter(Boolean);
    const patched: Instance = {
      ...inst,
      ram_mb: Math.max(512, Number(ram) || inst.ram_mb),
      width: Math.max(320, Number(width) || inst.width),
      height: Math.max(240, Number(height) || inst.height),
      fullscreen,
      extra_game_args: argList,
      env: envObj,
      notes: notes.trim() || null,
      java_override: javaOverride.trim() || null,
      icon: icon.trim(),
    };
    await act.run(() => api.instancesUpdate(patched), onSaved);
  };

  return (
    <Modal open onClose={onClose} title={t("instances.edit_title")}>
      <div className="row">
        <Field label={t("instances.ram_label")}>
          <TextInput type="number" value={ram} min={512} step={256} onChange={(e) => setRam(e.target.value)} />
        </Field>
        <Field label={t("instances.width_label")}>
          <TextInput type="number" value={width} onChange={(e) => setWidth(e.target.value)} />
        </Field>
        <Field label={t("instances.height_label")}>
          <TextInput type="number" value={height} onChange={(e) => setHeight(e.target.value)} />
        </Field>
      </div>
      <Toggle checked={fullscreen} onChange={setFullscreen} label={t("instances.fullscreen_label")} />
      <Field label={`${t("instances.args_label")} (${t("common.optional")})`} hint={t("instances.args_hint")}>
        <TextArea value={args} onChange={(e) => setArgs(e.target.value)} dir="ltr" rows={3} />
      </Field>
      <Field label={`${t("instances.env_label")} (${t("common.optional")})`} hint={t("instances.env_hint")}>
        <TextArea value={env} onChange={(e) => setEnv(e.target.value)} dir="ltr" rows={2} />
      </Field>
      <Field label={`${t("instances.java_override_label")} (${t("common.optional")})`}>
        <TextInput value={javaOverride} onChange={(e) => setJavaOverride(e.target.value)} dir="ltr" />
      </Field>
      <Field label={`${t("instances.icon_label")} (${t("common.optional")})`} hint={t("instances.icon_hint")}>
        <TextInput value={icon} onChange={(e) => setIcon(e.target.value)} dir="ltr" />
      </Field>
      <Field label={`${t("instances.notes_label")} (${t("common.optional")})`}>
        <TextArea value={notes} onChange={(e) => setNotes(e.target.value)} rows={2} />
      </Field>
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button variant="primary" busy={act.busy} onClick={() => void submit()}>
          {t("common.save")}
        </Button>
      </div>
    </Modal>
  );
}

function CloneModal({ inst, onClose, onCloned }: { inst: Instance; onClose: () => void; onCloned: (i: Instance) => void }) {
  const t = useT();
  const act = useAction();
  const [name, setName] = useState(`${inst.name} (2)`);
  return (
    <Modal open onClose={onClose} title={t("instances.clone_title")}>
      <Field label={t("instances.clone_name_label")}>
        <TextInput value={name} onChange={(e) => setName(e.target.value)} />
      </Field>
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button
          variant="primary"
          busy={act.busy}
          disabled={!name.trim()}
          onClick={() => void act.run(() => api.instancesClone(inst.id, name.trim()), onCloned)}
        >
          {t("instances.clone_btn")}
        </Button>
      </div>
    </Modal>
  );
}

function BackupModal({ inst, onClose, onDone }: { inst: Instance; onClose: () => void; onDone: (path: string) => void }) {
  const t = useT();
  const act = useAction();
  const [note, setNote] = useState("");
  return (
    <Modal open onClose={onClose} title={t("instances.backup_title")}>
      <Field label={`${t("instances.backup_note_label")} (${t("common.optional")})`}>
        <TextInput value={note} onChange={(e) => setNote(e.target.value)} />
      </Field>
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button variant="primary" busy={act.busy} onClick={() => void act.run(() => api.instancesBackup(inst.id, note.trim()), (r) => onDone(r.path))}>
          {t("instances.backup_btn")}
        </Button>
      </div>
    </Modal>
  );
}

function DeleteModal({ inst, onClose, onDeleted }: { inst: Instance; onClose: () => void; onDeleted: () => void }) {
  const t = useT();
  const act = useAction();
  return (
    <Modal open onClose={onClose} title={t("instances.delete_title")}>
      <p>{t("instances.delete_warn", { n: inst.name })}</p>
      {act.error && <ErrorBox error={act.error} onRetry={act.clearError} />}
      <div className="row" style={{ justifyContent: "flex-end" }}>
        <Button onClick={onClose}>{t("common.cancel")}</Button>
        <Button variant="danger" busy={act.busy} onClick={() => void act.run(() => api.instancesDelete(inst.id), onDeleted)}>
          {t("common.delete")}
        </Button>
      </div>
    </Modal>
  );
}
